package com.crustyoldhuman.readyradar.radar

import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.time.Instant
import java.util.zip.Deflater

class NexradL3DecoderTest {

    @Test
    fun decodeSyntheticWmoBzip2AndOuterZlibN0b() {
        val rawUncompressedMessage = buildSyntheticN0bMessage(compressSymbologyBzip2 = false)
        val rawBzipMessage = buildSyntheticN0bMessage(compressSymbologyBzip2 = true)
        val wrappedWithZlib = wrapWmoAndZlib(rawBzipMessage)

        for (payload in listOf(rawUncompressedMessage, rawBzipMessage, wrappedWithZlib)) {
            val scan = NexradLevel3Decoder.decode(payload)
            assertEquals(153, scan.productCode)
            assertEquals(44.849, scan.radarLat, 0.002)
            assertEquals(-93.565, scan.radarLon, 0.002)
            assertEquals(720, scan.numRadials)
            assertEquals(128, scan.numRangeBins)
            assertEquals(250f, scan.gateSpacingMeters, 0.01f)
            assertNull(scan.physicalValue(0))
            assertNull(scan.physicalValue(1))
            assertEquals(-32.0f, scan.physicalValue(2)!!, 0.01f)
            assertEquals(35.0f, scan.physicalValue(136)!!, 0.01f)
            assertEquals(136, scan.gateUnsigned(10, 5))

            val lut = NexradColorLut.buildLut(scan)
            assertEquals(0, lut[0])
            assertEquals(0, lut[2]) // -32 dBZ is below 5 dBZ clear-air cutoff
            assertTrue((lut[136] ushr 24) == 0xFF) // 35 dBZ is opaque
        }
    }

    @Test
    fun decodeRealN0bFixturesIfPresent() {
        val expectedStations = mapOf(
            "MPX" to (44.849 to -93.565),
            "AMX" to (25.611 to -80.413),
            "JUA" to (18.116 to -66.078)
        )
        val resourceDir = File("src/test/resources/nexrad")
        val fixtureFiles = resourceDir.listFiles { f -> f.isFile && f.name.contains("_N0B_") }?.toList().orEmpty()
        if (fixtureFiles.isEmpty()) {
            // Run tools/fetch_phase2_assets.py to download real N0B verification fixtures into src/test/resources/nexrad/
            return
        }

        val nowMs = Instant.now().toEpochMilli()
        val year2020Ms = Instant.parse("2020-01-01T00:00:00Z").toEpochMilli()

        for (file in fixtureFiles) {
            val scan = NexradLevel3Decoder.decode(file.readBytes())
            val s3Id = file.name.substringBefore('_')

            assertEquals("Expected N0B product code 153 for ${file.name}", 153, scan.productCode)
            assertEquals("Expected 720 super-res radials for ${file.name}", 720, scan.numRadials)
            assertTrue("Expected >= 920 range bins for ${file.name}", scan.numRangeBins >= 920)
            assertTrue(
                "Invalid UTC scan timestamp ${scan.volumeScanTimestampMs} for ${file.name}",
                scan.volumeScanTimestampMs in year2020Ms..(nowMs + 86_400_000L)
            )

            expectedStations[s3Id]?.let { (expLat, expLon) ->
                assertEquals("Latitude mismatch for $s3Id", expLat, scan.radarLat, 0.05)
                assertEquals("Longitude mismatch for $s3Id", expLon, scan.radarLon, 0.05)
            }

            var nonZeroCount = 0
            for (b in scan.gates) {
                val u = b.toInt() and 0xFF
                if (u >= 2) {
                    nonZeroCount++
                    val dbz = scan.physicalValue(u)
                    assertNotNull(dbz)
                    assertTrue("dBZ out of physical bounds: $dbz", dbz!! in -32.0f..95.0f)
                }
            }
            assertTrue("Expected non-zero reflectivity gates in ${file.name}", nonZeroCount > 0)
        }
    }

    private fun buildSyntheticN0bMessage(compressSymbologyBzip2: Boolean): ByteArray {
        val latDeg = 44.849
        val lonDeg = -93.565
        val numRadials = 720
        val numBins = 128
        val symRaw = ByteArrayOutputStream().apply {
            DataOutputStream(this).use { d ->
                val packetBytes = 2 + 12 + numRadials * (6 + numBins)
                val blockBytes = 16 + packetBytes
                d.writeShort(-1) // block divider
                d.writeShort(1) // block ID
                d.writeInt(blockBytes)
                d.writeShort(1) // num layers
                d.writeShort(-1) // layer divider
                d.writeInt(packetBytes)
                d.writeShort(16) // packet code 16
                d.writeShort(0) // first range bin
                d.writeShort(numBins)
                d.writeShort(256) // iCenter
                d.writeShort(256) // jCenter
                d.writeShort(1000) // scale factor
                d.writeShort(numRadials)
                val radialData = ByteArray(numBins)
                for (r in 0 until numRadials) {
                    d.writeShort(numBins)
                    d.writeShort((r * 5) % 3600) // 0.5 deg steps in tenths
                    d.writeShort(5) // delta 0.5 deg
                    radialData.fill(0)
                    if (r == 10) radialData[5] = 136.toByte() // 35.0 dBZ
                    d.write(radialData)
                }
            }
        }.toByteArray()

        val symPayload = if (compressSymbologyBzip2) {
            ByteArrayOutputStream().apply {
                BZip2CompressorOutputStream(this).use { it.write(symRaw) }
            }.toByteArray()
        } else {
            symRaw
        }

        return ByteArrayOutputStream().apply {
            write("SDUS53 KMPX 272100\r\r\nN0BMPX\r\r\n".toByteArray(Charsets.US_ASCII))
            DataOutputStream(this).use { d ->
                // MHB (18 bytes)
                d.writeShort(153) // hw1: N0B
                d.writeShort(20785) // hw2: Julian date
                d.writeInt(75600) // hw3-4: 21:00:00 UTC
                d.writeInt(120 + symPayload.size) // hw5-6: length
                d.writeShort(0) // hw7
                d.writeShort(0) // hw8
                d.writeShort(3) // hw9: numBlocks

                // PDB (102 bytes, hw10..60)
                d.writeShort(-1) // hw10: divider
                d.writeInt((latDeg * 1000.0).toInt()) // hw11-12
                d.writeInt((lonDeg * 1000.0).toInt()) // hw13-14
                d.writeShort(980) // hw15: height ft
                d.writeShort(153) // hw16: product code
                d.writeShort(2) // hw17: precip mode
                d.writeShort(215) // hw18: VCP 215
                d.writeShort(1) // hw19
                d.writeShort(1) // hw20
                d.writeShort(20785) // hw21: volume scan date
                d.writeInt(75600) // hw22-23: volume scan time
                d.writeShort(20785) // hw24: prod gen date
                d.writeInt(75605) // hw25-26: prod gen time
                d.writeShort(0) // hw27
                d.writeShort(0) // hw28
                d.writeShort(1) // hw29: elev number
                d.writeShort(5) // hw30: 0.5 deg
                d.writeShort(-320) // hw31: -32.0 dBZ
                d.writeShort(5) // hw32: +0.5 dBZ
                d.writeShort(256) // hw33: 256 levels
                repeat(17) { d.writeShort(0) } // hw34..50
                d.writeShort(if (compressSymbologyBzip2) 1 else 0) // hw51: compression
                d.writeInt(symRaw.size) // hw52-53: uncompressed size
                d.writeShort(0) // hw54: version/spot blank
                d.writeInt(60) // hw55-56: symbology offset (60 halfwords = 120 bytes)
                d.writeInt(0) // hw57-58: graphic offset
                d.writeInt(0) // hw59-60: tabular offset
            }
            write(symPayload)
        }.toByteArray()
    }

    private fun wrapWmoAndZlib(innerMessage: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("SDUS53 KMPX 272100\r\r\n".toByteArray(Charsets.US_ASCII))
        val chunkSize = 4000
        var pos = 0
        val scratch = ByteArray(8192)
        while (pos < innerMessage.size) {
            val len = minOf(chunkSize, innerMessage.size - pos)
            val deflater = Deflater()
            deflater.setInput(innerMessage, pos, len)
            deflater.finish()
            while (!deflater.finished()) {
                val n = deflater.deflate(scratch)
                if (n > 0) out.write(scratch, 0, n)
            }
            deflater.end()
            pos += len
        }
        return out.toByteArray()
    }
}