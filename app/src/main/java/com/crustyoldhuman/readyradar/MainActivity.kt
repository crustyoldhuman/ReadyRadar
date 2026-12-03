// Copyright (C) 2026 <Kevin Stanislawski>
// SPDX-License-Identifier: GPL-3.0-only
package com.crustyoldhuman.readyradar

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil
import com.crustyoldhuman.readyradar.ui.theme.ReadyRadarTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        MapLibre.getInstance(this)
        HttpRequestUtil.setOkHttpClient(RadarHttpClient.get(applicationContext))

        enableEdgeToEdge()
        setContent {
            ReadyRadarTheme {
                MapDisplay()
            }
        }
    }
}