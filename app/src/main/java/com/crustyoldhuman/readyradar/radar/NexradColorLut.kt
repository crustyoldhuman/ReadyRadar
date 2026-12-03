// Copyright (C) 2026 <Kevin Stanislawski>
// SPDX-License-Identifier: GPL-3.0-only
package com.crustyoldhuman.readyradar.radar

object NexradColorLut {
    private data class ColorStop(val value: Float, val r: Int, val g: Int, val b: Int, val a: Int = 255)

    const val MIN_REFLECTIVITY_DBZ = 8.0f
    const val FINE_LUT_SIZE = 1024
    const val REFLECTIVITY_FINE_MIN = 0.0f
    const val REFLECTIVITY_FINE_MAX = 80.0f
    const val VELOCITY_FINE_MIN = -64.0f
    const val VELOCITY_FINE_MAX = 64.0f
    const val CC_FINE_MIN = 0.20f
    const val CC_FINE_MAX = 1.05f

    private val REFLECTIVITY_STOPS = listOf(
        ColorStop(8.0f, 0x3A, 0x8C, 0xA8, 24),
        ColorStop(13.0f, 0x2B, 0xA8, 0xC4, 145),
        ColorStop(18.0f, 0x2B, 0xC4, 0x8A, 215),
        ColorStop(23.0f, 0x22, 0xB8, 0x4A, 248),
        ColorStop(28.0f, 0x14, 0x96, 0x35, 255),
        ColorStop(33.0f, 0xB8, 0xDC, 0x24, 255),
        ColorStop(38.0f, 0xF5, 0xD0, 0x18, 255),
        ColorStop(43.0f, 0xFA, 0x9B, 0x0F, 255),
        ColorStop(48.0f, 0xF0, 0x4E, 0x14, 255),
        ColorStop(53.0f, 0xD9, 0x14, 0x18, 255),
        ColorStop(58.0f, 0xA8, 0x08, 0x28, 255),
        ColorStop(63.0f, 0xD9, 0x20, 0xC8, 255),
        ColorStop(68.0f, 0x9E, 0x4C, 0xE0, 255),
        ColorStop(73.0f, 0xF4, 0xEC, 0xFF, 255)
    )

    private val VELOCITY_STOPS = listOf(
        ColorStop(-50.0f, 0x90, 0x00, 0xA0, 245),
        ColorStop(-30.0f, 0x00, 0xD8, 0xF5, 245),
        ColorStop(-15.0f, 0x1E, 0xE0, 0x48, 245),
        ColorStop(-2.0f, 0x1A, 0x6E, 0x38, 225),
        ColorStop(0.0f, 0x5C, 0x64, 0x6E, 185),
        ColorStop(2.0f, 0x7A, 0x24, 0x24, 225),
        ColorStop(15.0f, 0xEB, 0x24, 0x24, 245),
        ColorStop(30.0f, 0xFA, 0x96, 0x14, 245),
        ColorStop(50.0f, 0xFF, 0xEC, 0x38, 245)
    )

    private val CORRELATION_COEFF_STOPS = listOf(
        ColorStop(0.20f, 0x12, 0x1E, 0x66, 245),
        ColorStop(0.50f, 0x1C, 0x72, 0xF0, 245),
        ColorStop(0.70f, 0x18, 0xD6, 0xC4, 245),
        ColorStop(0.85f, 0xF5, 0xD4, 0x1E, 245),
        ColorStop(0.95f, 0xE8, 0x32, 0x32, 245),
        ColorStop(0.99f, 0xAD, 0x14, 0x6E, 245),
        ColorStop(1.05f, 0xDC, 0xA8, 0xF5, 245)
    )

    private const val RANGE_FOLDED_ARGB = 0xCC7B1FA2.toInt()

    val fineReflectivityLut: IntArray by lazy {
        IntArray(FINE_LUT_SIZE) { i ->
            val dbz = REFLECTIVITY_FINE_MIN + (i.toFloat() / (FINE_LUT_SIZE - 1)) * (REFLECTIVITY_FINE_MAX - REFLECTIVITY_FINE_MIN)
            reflectivityArgb(dbz)
        }
    }

    val fineVelocityLut: IntArray by lazy {
        IntArray(FINE_LUT_SIZE) { i ->
            val v = VELOCITY_FINE_MIN + (i.toFloat() / (FINE_LUT_SIZE - 1)) * (VELOCITY_FINE_MAX - VELOCITY_FINE_MIN)
            interpolateArgb(v, VELOCITY_STOPS)
        }
    }

    val fineCorrelationLut: IntArray by lazy {
        IntArray(FINE_LUT_SIZE) { i ->
            val cc = CC_FINE_MIN + (i.toFloat() / (FINE_LUT_SIZE - 1)) * (CC_FINE_MAX - CC_FINE_MIN)
            interpolateArgb(cc, CORRELATION_COEFF_STOPS)
        }
    }

    fun reflectivityArgb(dbz: Float, minReflectivityDbz: Float = MIN_REFLECTIVITY_DBZ): Int {
        if (dbz < minReflectivityDbz) return 0x00000000
        return interpolateArgb(dbz, REFLECTIVITY_STOPS)
    }

    fun correlationArgb(cc: Float): Int = interpolateArgb(cc, CORRELATION_COEFF_STOPS)

    fun rangeFoldedArgb(productCode: Int): Int = when (productCode) {
        NexradLevel3Decoder.CODE_N0G, NexradLevel3Decoder.CODE_N0U -> RANGE_FOLDED_ARGB
        else -> 0x00000000
    }

    fun buildLut(scan: NexradRadialScan, minReflectivityDbz: Float = MIN_REFLECTIVITY_DBZ): IntArray {
        val lut = IntArray(256)
        lut[0] = 0x00000000
        lut[1] = rangeFoldedArgb(scan.productCode)

        val stops = when (scan.productCode) {
            NexradLevel3Decoder.CODE_N0G, NexradLevel3Decoder.CODE_N0U -> VELOCITY_STOPS
            NexradLevel3Decoder.CODE_N0C -> CORRELATION_COEFF_STOPS
            else -> REFLECTIVITY_STOPS
        }

        for (v in 2..255) {
            val physical = scan.physicalValue(v) ?: continue
            if ((scan.productCode == NexradLevel3Decoder.CODE_N0B || scan.productCode == NexradLevel3Decoder.CODE_N0Q) &&
                physical < minReflectivityDbz
            ) {
                lut[v] = 0x00000000
            } else {
                lut[v] = interpolateArgb(physical, stops)
            }
        }
        return lut
    }

    private fun interpolateArgb(value: Float, stops: List<ColorStop>): Int {
        val first = stops.first()
        if (value <= first.value) return argb(first.a, first.r, first.g, first.b)
        val last = stops.last()
        if (value >= last.value) return argb(last.a, last.r, last.g, last.b)

        for (i in 0 until stops.lastIndex) {
            val lo = stops[i]
            val hi = stops[i + 1]
            if (value in lo.value..hi.value) {
                val t = (value - lo.value) / (hi.value - lo.value)
                val r = (lo.r + (hi.r - lo.r) * t).toInt().coerceIn(0, 255)
                val g = (lo.g + (hi.g - lo.g) * t).toInt().coerceIn(0, 255)
                val b = (lo.b + (hi.b - lo.b) * t).toInt().coerceIn(0, 255)
                val a = (lo.a + (hi.a - lo.a) * t).toInt().coerceIn(0, 255)
                return argb(a, r, g, b)
            }
        }
        return argb(last.a, last.r, last.g, last.b)
    }

    private fun argb(a: Int, r: Int, g: Int, b: Int): Int {
        return ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
    }
}