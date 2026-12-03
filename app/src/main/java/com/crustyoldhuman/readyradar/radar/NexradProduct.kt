// Copyright (C) 2026 <Kevin Stanislawski>
// SPDX-License-Identifier: GPL-3.0-only
package com.crustyoldhuman.readyradar.radar

enum class NexradProduct(
    val s3Code: String,
    val productCode: Int,
    val displayName: String,
    val gateSpacingMeters: Float,
    val supportsForecast: Boolean
) {
    N0B("N0B", 153, "Precipitation", 250f, supportsForecast = true),
    N0G("N0G", 154, "Wind", 250f, supportsForecast = true),
    N0C("N0C", 161, "Hail & Debris", 250f, supportsForecast = false);

    companion object {
        fun fromProductCode(code: Int): NexradProduct? = entries.firstOrNull { it.productCode == code }
    }
}