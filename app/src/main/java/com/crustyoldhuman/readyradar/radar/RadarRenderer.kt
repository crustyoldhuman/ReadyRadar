// Copyright (C) 2026 <Kevin Stanislawski>
// SPDX-License-Identifier: GPL-3.0-only
package com.crustyoldhuman.readyradar.radar

import android.graphics.Bitmap

data class RadarGeoQuad(
    val nwLat: Double,
    val nwLon: Double,
    val neLat: Double,
    val neLon: Double,
    val seLat: Double,
    val seLon: Double,
    val swLat: Double,
    val swLon: Double
)

class RenderedRadarFrame(
    val s3Key: String,
    val timestampMs: Long,
    val bitmap: Bitmap,
    val quad: RadarGeoQuad
)

interface RadarRenderer {
    fun render(
        s3Key: String,
        scan: NexradRadialScan,
        lut: IntArray,
        maskScan: NexradRadialScan? = null
    ): RenderedRadarFrame
}