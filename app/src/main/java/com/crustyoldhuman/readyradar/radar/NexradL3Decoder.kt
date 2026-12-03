// Copyright (C) 2026 <Kevin Stanislawski>
// SPDX-License-Identifier: GPL-3.0-only
package com.crustyoldhuman.readyradar.radar

import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.Inflater

sealed class NexradDataScaling {
    data class LinearMinIncrement(
        val minValue: Float,
        val increment: Float,
        val numLevels: Int
    ) : NexradDataScaling()

    data class DualPolScaleOffset(
        val scale: Float,
        val offset: Float
    ) : NexradDataScaling()
}

class NexradRadialScan(
    val productCode: Int,
    val radarLat: Double,
    val radarLon: Double,
    val volumeScanTimestampMs: Long,
    val firstRangeBin: Int,
    val numRangeBins: Int,
    val numRadials: Int,
    val gateSpacingMeters: Float,
    val scaling: NexradDataScaling,
    val radialStartAngles: FloatArray,
    val radialDeltaAngles: FloatArray,
    val gates: ByteArray
) {
    fun gateUnsigned(radialIndex: Int, rangeBin: Int): Int {
        return gates[radialIndex * numRangeBins + rangeBin].toInt() and 0xFF
    }

    fun physicalValue(rawUnsigned: Int): Float? {
        if (rawUnsigned <= 1) return null
        return when (val s = scaling) {
            is NexradDataScaling.LinearMinIncrement -> s.minValue + (rawUnsigned - 2) * s.increment
            is NexradDataScaling.DualPolScaleOffset -> (rawUnsigned - s.offset) / s.scale
        }
    }
}

object NexradLevel3Decoder {
    const val CODE_N0Q = 94
    const val CODE_N0U = 99
    const val CODE_N0B = 153
    const val CODE_N0G = 154
    const val CODE_N0C = 161

    private val SUPPORTED_PRODUCT_CODES = setOf(CODE_N0Q, CODE_N0U, CODE_N0B, CODE_N0G, CODE_N0C)
    private const val PACKET_CODE_DIGITAL_RADIAL = 16
    private const val MHB_AND_PDB_BYTES = 120

    fun decode(rawBytes: ByteArray): NexradRadialScan {
        require(rawBytes.size >= MHB_AND_PDB_BYTES) {
            "Input too short for NEXRAD Level 3 message (${rawBytes.size} bytes)"
        }

        val messageBytes = unpackOuterZlibIfPresent(rawBytes)
        val mhbOffset = findMessageHeaderOffset(messageBytes)
        require(mhbOffset >= 0 && mhbOffset + MHB_AND_PDB_BYTES <= messageBytes.size) {
            "Unable to locate valid NEXRAD Level 3 Message Header Block"
        }

        val messageCode = readInt16(messageBytes, mhbOffset)
        val messageDate = readUInt16(messageBytes, mhbOffset + 2)
        val messageTimeSec = readInt32(messageBytes, mhbOffset + 4)

        val radarLat = readInt32(messageBytes, mhbOffset + 20) / 1000.0
        val radarLon = readInt32(messageBytes, mhbOffset + 24) / 1000.0
        val volumeScanDate = readUInt16(messageBytes, mhbOffset + 40)
        val volumeScanTimeSec = readInt32(messageBytes, mhbOffset + 42)

        val scaling = when (messageCode) {
            CODE_N0C -> {
                val scale = Float.fromBits(readInt32(messageBytes, mhbOffset + 60))
                val offset = Float.fromBits(readInt32(messageBytes, mhbOffset + 64))
                NexradDataScaling.DualPolScaleOffset(scale = scale, offset = offset)
            }
            else -> {
                val minVal = readInt16(messageBytes, mhbOffset + 60) / 10.0f
                val increment = readInt16(messageBytes, mhbOffset + 62) / 10.0f
                val levels = readUInt16(messageBytes, mhbOffset + 64)
                NexradDataScaling.LinearMinIncrement(minValue = minVal, increment = increment, numLevels = levels)
            }
        }

        val compressionMethod = readInt16(messageBytes, mhbOffset + 100)
        val symbologyOffsetHalfwords = readInt32(messageBytes, mhbOffset + 108)
        val symbologyStart = mhbOffset + symbologyOffsetHalfwords * 2
        require(symbologyStart in (mhbOffset + MHB_AND_PDB_BYTES)..messageBytes.size) {
            "Invalid symbology offset: halfwords=$symbologyOffsetHalfwords, start=$symbologyStart, size=${messageBytes.size}"
        }

        val symbologyBytes = decompressSymbologyIfNeeded(messageBytes, symbologyStart, compressionMethod)
        val packet = parseSymbologyPacket16(symbologyBytes)

        val scanTimestampMs = if (volumeScanDate > 0) {
            icdDateTimeToEpochMs(volumeScanDate, volumeScanTimeSec)
        } else {
            icdDateTimeToEpochMs(messageDate, messageTimeSec)
        }

        val gateSpacingMeters = NexradProduct.fromProductCode(messageCode)?.gateSpacingMeters ?: 1000f

        return NexradRadialScan(
            productCode = messageCode,
            radarLat = radarLat,
            radarLon = radarLon,
            volumeScanTimestampMs = scanTimestampMs,
            firstRangeBin = packet.firstRangeBin,
            numRangeBins = packet.numRangeBins,
            numRadials = packet.numRadials,
            gateSpacingMeters = gateSpacingMeters,
            scaling = scaling,
            radialStartAngles = packet.startAngles,
            radialDeltaAngles = packet.deltaAngles,
            gates = packet.gates
        )
    }

    private class Packet16Data(
        val firstRangeBin: Int,
        val numRangeBins: Int,
        val numRadials: Int,
        val startAngles: FloatArray,
        val deltaAngles: FloatArray,
        val gates: ByteArray
    )

    private fun unpackOuterZlibIfPresent(raw: ByteArray): ByteArray {
        val headerScanLimit = minOf(raw.size - 2, 128)
        var zlibStart = -1

        if (isZlibHeader(raw, 0)) {
            zlibStart = 0
        } else {
            for (i in 0 until headerScanLimit) {
                if (raw[i] == '\n'.code.toByte() && isZlibHeader(raw, i + 1)) {
                    zlibStart = i + 1
                    break
                }
            }
        }

        if (zlibStart < 0) return raw

        val inflated = inflateAllZlibFrames(raw, zlibStart)
        return if (inflated.size >= MHB_AND_PDB_BYTES) inflated else raw
    }

    private fun inflateAllZlibFrames(data: ByteArray, startOffset: Int): ByteArray {
        val out = ByteArrayOutputStream(data.size * 2)
        val scratch = ByteArray(16384)
        var pos = startOffset

        while (pos + 2 <= data.size && isZlibHeader(data, pos)) {
            val inflater = Inflater()
            try {
                inflater.setInput(data, pos, data.size - pos)
                while (!inflater.finished()) {
                    val count = inflater.inflate(scratch)
                    if (count > 0) {
                        out.write(scratch, 0, count)
                    } else if (inflater.needsInput() || inflater.needsDictionary()) {
                        break
                    }
                }
                val consumed = inflater.totalIn
                if (consumed <= 0) break
                pos += consumed
            } finally {
                inflater.end()
            }
        }
        return out.toByteArray()
    }

    private fun isZlibHeader(data: ByteArray, offset: Int): Boolean {
        if (offset + 2 > data.size) return false
        val cmf = data[offset].toInt() and 0xFF
        val flg = data[offset + 1].toInt() and 0xFF
        val cm = cmf and 0x0F
        val cinfo = (cmf ushr 4) and 0x0F
        return cm == 8 && cinfo <= 7 && (((cmf shl 8) or flg) % 31 == 0)
    }

    private fun findMessageHeaderOffset(data: ByteArray): Int {
        val maxScan = minOf(data.size - MHB_AND_PDB_BYTES, 512)
        for (offset in 0..maxScan) {
            val msgCode = readInt16(data, offset)
            if (msgCode !in SUPPORTED_PRODUCT_CODES) continue
            val pdbDivider = readInt16(data, offset + 18)
            if (pdbDivider != -1) continue
            val pdbProductCode = readInt16(data, offset + 30)
            if (pdbProductCode != msgCode) continue
            val msgDate = readUInt16(data, offset + 2)
            if (msgDate !in 1..50000) continue
            return offset
        }
        return -1
    }

    private fun decompressSymbologyIfNeeded(
        data: ByteArray,
        symbologyStart: Int,
        compressionMethod: Int
    ): ByteArray {
        val hasBzipMagic = symbologyStart + 3 <= data.size &&
                data[symbologyStart] == 'B'.code.toByte() &&
                data[symbologyStart + 1] == 'Z'.code.toByte() &&
                data[symbologyStart + 2] == 'h'.code.toByte()

        if (compressionMethod != 1 && !hasBzipMagic) {
            return data.copyOfRange(symbologyStart, data.size)
        }

        val input = ByteArrayInputStream(data, symbologyStart, data.size - symbologyStart)
        return BZip2CompressorInputStream(input, true).use { bz2 ->
            bz2.readBytes()
        }
    }

    private fun parseSymbologyPacket16(sym: ByteArray): Packet16Data {
        require(sym.size >= 28) { "Symbology block too short (${sym.size} bytes)" }

        val blockDivider = readInt16(sym, 0)
        val blockId = readInt16(sym, 2)
        require(blockDivider == -1 && blockId == 1) {
            "Unexpected symbology header: divider=$blockDivider, blockId=$blockId"
        }

        val numLayers = readUInt16(sym, 8)
        var cursor = 10

        for (layerIdx in 0 until numLayers) {
            require(cursor + 6 <= sym.size) { "Truncated symbology layer $layerIdx header" }
            val layerDivider = readInt16(sym, cursor)
            require(layerDivider == -1) { "Invalid layer divider $layerDivider at layer $layerIdx" }
            val layerLength = readInt32(sym, cursor + 2)
            val layerStart = cursor + 6
            require(layerStart + 2 <= sym.size) { "Truncated layer $layerIdx payload" }

            val packetCode = readUInt16(sym, layerStart)
            if (packetCode == PACKET_CODE_DIGITAL_RADIAL) {
                return parsePacket16(sym, layerStart + 2)
            }
            cursor = layerStart + layerLength
        }

        throw IllegalArgumentException("Packet Code 16 (Digital Radial Data Array) not found in symbology block")
    }

    private fun parsePacket16(sym: ByteArray, offset: Int): Packet16Data {
        require(offset + 12 <= sym.size) { "Truncated Packet 16 header" }

        val firstRangeBin = readUInt16(sym, offset)
        val numRangeBins = readUInt16(sym, offset + 2)
        val numRadials = readUInt16(sym, offset + 10)
        require(numRangeBins > 0 && numRadials > 0) {
            "Invalid Packet 16 dimensions: radials=$numRadials, bins=$numRangeBins"
        }

        val startAngles = FloatArray(numRadials)
        val deltaAngles = FloatArray(numRadials)
        val gates = ByteArray(numRadials * numRangeBins)

        var cursor = offset + 12
        for (r in 0 until numRadials) {
            require(cursor + 6 <= sym.size) { "Truncated radial $r header at offset $cursor" }
            val numBytes = readUInt16(sym, cursor)
            startAngles[r] = readUInt16(sym, cursor + 2) / 10.0f
            deltaAngles[r] = readUInt16(sym, cursor + 4) / 10.0f
            cursor += 6

            require(cursor + numBytes <= sym.size) {
                "Truncated radial $r gate payload: need $numBytes at $cursor (size=${sym.size})"
            }
            val copyLen = minOf(numBytes, numRangeBins)
            System.arraycopy(sym, cursor, gates, r * numRangeBins, copyLen)
            cursor += numBytes + (numBytes and 1)
        }

        return Packet16Data(
            firstRangeBin = firstRangeBin,
            numRangeBins = numRangeBins,
            numRadials = numRadials,
            startAngles = startAngles,
            deltaAngles = deltaAngles,
            gates = gates
        )
    }

    private fun icdDateTimeToEpochMs(julianDate: Int, secondsSinceMidnight: Int): Long {
        val epochSeconds = (julianDate.toLong() - 1L) * 86_400L + secondsSinceMidnight.toLong()
        return epochSeconds * 1000L
    }

    private fun readInt16(buf: ByteArray, offset: Int): Int {
        return (buf[offset].toInt() shl 8) or (buf[offset + 1].toInt() and 0xFF)
    }

    private fun readUInt16(buf: ByteArray, offset: Int): Int {
        return ((buf[offset].toInt() and 0xFF) shl 8) or (buf[offset + 1].toInt() and 0xFF)
    }

    private fun readInt32(buf: ByteArray, offset: Int): Int {
        return ((buf[offset].toInt() and 0xFF) shl 24) or
                ((buf[offset + 1].toInt() and 0xFF) shl 16) or
                ((buf[offset + 2].toInt() and 0xFF) shl 8) or
                (buf[offset + 3].toInt() and 0xFF)
    }
}