// Copyright (C) 2026 <Kevin Stanislawski>
// SPDX-License-Identifier: GPL-3.0-only
package com.crustyoldhuman.readyradar

import android.content.Context
import com.crustyoldhuman.readyradar.radar.RadarTilePostProcessor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Cache
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream

object RadarPrefetchTag

object RadarHttpClient {
    private val LEGACY_CACHE_DIR_NAMES = listOf(
        "radar_http_cache",
        "radar_http_cache_v2",
        "radar_http_cache_v3",
        "radar_http_cache_v4",
        "radar_http_cache_v5"
    )
    private const val CACHE_DIR_NAME = "radar_http_cache_v6"
    private const val CACHE_SIZE_BYTES = 80L * 1024L * 1024L
    private val TRACKED_RADAR_HOSTS = setOf(
        "mesonet.agron.iastate.edu",
        "opengeo.ncep.noaa.gov",
        "unidata-nexrad-level3.s3.amazonaws.com",
        "api.open-meteo.com"
    )

    private val activeRadarRequests = AtomicInteger(0)
    private val _isNetworkLoading = MutableStateFlow(false)
    val isNetworkLoading: StateFlow<Boolean> = _isNetworkLoading.asStateFlow()

    @Volatile
    private var instance: OkHttpClient? = null

    fun get(context: Context): OkHttpClient {
        return instance ?: synchronized(this) {
            instance ?: buildClient(context.applicationContext).also { instance = it }
        }
    }

    private fun buildClient(appContext: Context): OkHttpClient {
        val userAgent = "ReadyRadar/${BuildConfig.VERSION_NAME} (Android)"

        LEGACY_CACHE_DIR_NAMES.forEach { legacyName ->
            val legacyCacheDir = File(appContext.cacheDir, legacyName)
            if (legacyCacheDir.exists()) {
                legacyCacheDir.deleteRecursively()
            }
        }
        val cacheDir = File(appContext.cacheDir, CACHE_DIR_NAME)
        val dispatcher = Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 8
        }
        return OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .cache(Cache(cacheDir, CACHE_SIZE_BYTES))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val original = chain.request()
                val builder = original.newBuilder()
                    .header("User-Agent", userAgent)
                if (RadarTilePostProcessor.shouldProcess(original.url)) {
                    builder.header("Accept-Encoding", "identity")
                }
                chain.proceed(builder.build())
            }
            .addNetworkInterceptor { chain ->
                val request = chain.request()
                val isPrefetch = request.tag(RadarPrefetchTag::class.java) != null
                val tracked = !isPrefetch && request.url.host in TRACKED_RADAR_HOSTS
                if (tracked && activeRadarRequests.incrementAndGet() == 1) {
                    _isNetworkLoading.value = true
                }
                try {
                    val response = chain.proceed(request)
                    val body = response.body
                    val contentType = body.contentType()
                    val contentEncoding = response.header("Content-Encoding")
                    val isSupportedEncoding = contentEncoding == null ||
                            contentEncoding.equals("identity", ignoreCase = true) ||
                            contentEncoding.equals("gzip", ignoreCase = true)
                    val shouldProcessTile = response.isSuccessful &&
                            isSupportedEncoding &&
                            contentType?.type == "image" &&
                            contentType.subtype.startsWith("png") &&
                            RadarTilePostProcessor.shouldProcess(request.url)

                    if (!shouldProcessTile) {
                        response
                    } else {
                        val rawBodyBytes = body.bytes()
                        val isGzipped = contentEncoding.equals("gzip", ignoreCase = true)
                        val pngBytes = if (isGzipped) {
                            runCatching {
                                GZIPInputStream(rawBodyBytes.inputStream()).use { it.readBytes() }
                            }.getOrNull()
                        } else {
                            rawBodyBytes
                        }
                        if (pngBytes == null) {
                            response.newBuilder()
                                .header("Content-Length", rawBodyBytes.size.toString())
                                .body(rawBodyBytes.toResponseBody(contentType))
                                .build()
                        } else {
                            val processedBytes = runCatching {
                                RadarTilePostProcessor.processPng(pngBytes, request.url)
                            }.getOrDefault(pngBytes)
                            response.newBuilder()
                                .removeHeader("Content-Encoding")
                                .header("Content-Length", processedBytes.size.toString())
                                .body(processedBytes.toResponseBody(contentType))
                                .build()
                        }
                    }
                } finally {
                    if (tracked && activeRadarRequests.decrementAndGet() <= 0) {
                        activeRadarRequests.set(0)
                        _isNetworkLoading.value = false
                    }
                }
            }
            .build()
    }
}