// Copyright (C) 2026 <Kevin Stanislawski>
// SPDX-License-Identifier: GPL-3.0-only
package com.crustyoldhuman.readyradar

import android.content.Context
import android.util.LruCache
import com.crustyoldhuman.readyradar.radar.RadarTilePostProcessor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Cache
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.File
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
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
        "radar_http_cache_v5",
        "radar_http_cache_v6",
        "radar_http_cache_v7"
    )
    private const val CACHE_DIR_NAME = "radar_http_cache_v8"
    private const val CACHE_SIZE_BYTES = 80L * 1024L * 1024L
    private const val RAW_TILE_CACHE_MAX_BYTES = 6 * 1024 * 1024
    private const val NEIGHBOR_FETCH_TIMEOUT_MS = 4_000L
    private val TRACKED_RADAR_HOSTS = setOf(
        "mesonet.agron.iastate.edu",
        "opengeo.ncep.noaa.gov",
        "unidata-nexrad-level3.s3.amazonaws.com",
        "api.open-meteo.com"
    )

    private val activeRadarRequests = AtomicInteger(0)
    private val _isNetworkLoading = MutableStateFlow(false)
    val isNetworkLoading: StateFlow<Boolean> = _isNetworkLoading.asStateFlow()

    private val rawTileCache = object : LruCache<String, ByteArray>(RAW_TILE_CACHE_MAX_BYTES) {
        override fun sizeOf(key: String, value: ByteArray): Int = value.size.coerceAtLeast(1)
    }
    private val inFlightRawTiles = ConcurrentHashMap<String, CompletableFuture<ByteArray?>>()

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
        val neighborDispatcher = Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 12
        }
        val neighborClient = OkHttpClient.Builder()
            .dispatcher(neighborDispatcher)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header("User-Agent", userAgent)
                    .build()
                chain.proceed(req)
            }
            .build()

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
                val gutterPx = if (RadarTilePostProcessor.shouldProcess(request.url)) {
                    RadarTilePostProcessor.requiredGutterPx(request.url)
                } else {
                    0
                }
                val urlKey = if (gutterPx > 0) request.url.toString() else null
                val ownedInFlight = urlKey?.let { key ->
                    val future = CompletableFuture<ByteArray?>()
                    if (inFlightRawTiles.putIfAbsent(key, future) == null) key to future else null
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
                        ownedInFlight?.let { (key, future) ->
                            future.complete(null)
                            inFlightRawTiles.remove(key, future)
                        }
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
                        if (pngBytes != null && urlKey != null) {
                            rawTileCache.put(urlKey, pngBytes)
                        }
                        ownedInFlight?.let { (key, future) ->
                            future.complete(pngBytes)
                            inFlightRawTiles.remove(key, future)
                        }
                        if (pngBytes == null) {
                            response.newBuilder()
                                .header("Content-Length", rawBodyBytes.size.toString())
                                .body(rawBodyBytes.toResponseBody(contentType))
                                .build()
                        } else {
                            val neighborTiles = if (gutterPx > 0 && !chain.call().isCanceled()) {
                                fetchNeighborRawTiles(neighborClient, request.url, pngBytes)
                            } else {
                                null
                            }
                            val processedBytes = runCatching {
                                RadarTilePostProcessor.processPng(pngBytes, request.url, neighborTiles)
                            }.getOrDefault(pngBytes)
                            response.newBuilder()
                                .removeHeader("Content-Encoding")
                                .header("Content-Length", processedBytes.size.toString())
                                .body(processedBytes.toResponseBody(contentType))
                                .build()
                        }
                    }
                } finally {
                    ownedInFlight?.let { (key, future) ->
                        future.complete(null)
                        inFlightRawTiles.remove(key, future)
                    }
                    if (tracked && activeRadarRequests.decrementAndGet() <= 0) {
                        activeRadarRequests.set(0)
                        _isNetworkLoading.value = false
                    }
                }
            }
            .build()
    }

    private fun fetchNeighborRawTiles(
        neighborClient: OkHttpClient,
        centerUrl: HttpUrl,
        centerBytes: ByteArray
    ): Array<ByteArray?> {
        val neighbors = arrayOfNulls<ByteArray>(9)
        neighbors[4] = centerBytes
        val neighborUrls = RadarTilePostProcessor.buildNeighborUrls(centerUrl) ?: return neighbors
        val pending = ArrayList<Pair<Int, CompletableFuture<ByteArray?>>>(8)

        for (slot in 0 until 9) {
            if (slot == 4) continue
            val nUrl = neighborUrls[slot] ?: continue
            val key = nUrl.toString()
            val cached = rawTileCache.get(key)
            if (cached != null) {
                neighbors[slot] = cached
                continue
            }
            val existingFuture = inFlightRawTiles[key]
            if (existingFuture != null) {
                pending.add(slot to existingFuture)
                continue
            }
            val newFuture = CompletableFuture<ByteArray?>()
            val raced = inFlightRawTiles.putIfAbsent(key, newFuture)
            if (raced != null) {
                pending.add(slot to raced)
                continue
            }
            val cachedAfterPut = rawTileCache.get(key)
            if (cachedAfterPut != null) {
                newFuture.complete(cachedAfterPut)
                inFlightRawTiles.remove(key, newFuture)
                neighbors[slot] = cachedAfterPut
                continue
            }
            val req = Request.Builder().url(nUrl).get().build()
            neighborClient.newCall(req).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    newFuture.complete(null)
                    inFlightRawTiles.remove(key, newFuture)
                }

                override fun onResponse(call: Call, response: Response) {
                    val bytes = response.use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val ct = resp.body.contentType()
                        if (ct?.type != "image" || !ct.subtype.startsWith("png")) return@use null
                        runCatching { resp.body.bytes() }.getOrNull()
                    }
                    if (bytes != null) {
                        rawTileCache.put(key, bytes)
                    }
                    newFuture.complete(bytes)
                    inFlightRawTiles.remove(key, newFuture)
                }
            })
            pending.add(slot to newFuture)
        }

        if (pending.isNotEmpty()) {
            val futures = Array(pending.size) { pending[it].second }
            runCatching {
                CompletableFuture.allOf(*futures).get(NEIGHBOR_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            }
            for ((slot, future) in pending) {
                neighbors[slot] = future.getNow(null)
            }
        }
        return neighbors
    }
}