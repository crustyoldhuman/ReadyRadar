// Copyright (C) 2026 <Kevin Stanislawski>
// SPDX-License-Identifier: GPL-3.0-only
package com.crustyoldhuman.readyradar.radar

import com.crustyoldhuman.readyradar.RadarPrefetchTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs

class NexradS3Client(
    private val httpClient: OkHttpClient,
    private val cacheDir: File,
    private val maxCacheBytes: Long = DEFAULT_MAX_CACHE_BYTES
) {
    private data class CachedKeyList(
        val fetchedAtMs: Long,
        val keys: List<String>
    )

    private val listCache = ConcurrentHashMap<String, CachedKeyList>()

    init {
        if (!cacheDir.exists()) {
            cacheDir.mkdirs()
        }
    }

    fun isCachedOnDisk(s3Key: String): Boolean {
        val cachedFile = File(cacheDir, s3Key.replace('/', '_'))
        return cachedFile.isFile && cachedFile.length() > 0L
    }

    suspend fun listLatestScanKeys(
        s3Id: String,
        product: NexradProduct,
        frameCount: Int = 8,
        nowUtc: Instant = Instant.now(),
        maxHoursLookback: Int = 2,
        isPrefetch: Boolean = false,
        forceRefresh: Boolean = false
    ): List<String> = withContext(Dispatchers.IO) {
        val baseHour = ZonedDateTime.ofInstant(nowUtc, ZoneOffset.UTC)
        val nowSystemMs = System.currentTimeMillis()
        val eligibleForCache = abs(nowSystemMs - nowUtc.toEpochMilli()) <= LIST_CACHE_NOW_TOLERANCE_MS
        val cacheKey = "${s3Id.uppercase(Locale.US)}:${product.s3Code.uppercase(Locale.US)}:${HOUR_PREFIX_FORMAT.format(baseHour)}:$frameCount"

        if (eligibleForCache && !forceRefresh) {
            val cached = listCache[cacheKey]
            if (cached != null && (nowSystemMs - cached.fetchedAtMs) < LIST_CACHE_TTL_MS) {
                return@withContext cached.keys
            }
        }

        val collected = LinkedHashSet<String>()
        for (hourOffset in 0..maxHoursLookback) {
            val prefix = buildHourPrefix(s3Id, product.s3Code, baseHour.minusHours(hourOffset.toLong()))
            val keys = fetchKeysForPrefix(prefix, isPrefetch)
            collected.addAll(keys)
            if (collected.size >= frameCount) break
        }

        val result = collected.sorted().takeLast(frameCount)
        if (eligibleForCache && result.isNotEmpty()) {
            listCache[cacheKey] = CachedKeyList(System.currentTimeMillis(), result)
        }
        result
    }

    suspend fun fetchScanBytes(
        s3Key: String,
        isPrefetch: Boolean = false
    ): ByteArray = withContext(Dispatchers.IO) {
        val safeName = s3Key.replace('/', '_')
        val cachedFile = File(cacheDir, safeName)
        if (cachedFile.isFile && cachedFile.length() > 0L) {
            cachedFile.setLastModified(System.currentTimeMillis())
            return@withContext cachedFile.readBytes()
        }

        val url = "$BUCKET_BASE_URL$s3Key"
        val requestBuilder = Request.Builder().url(url).get()
        if (isPrefetch) {
            requestBuilder.tag(RadarPrefetchTag::class.java, RadarPrefetchTag)
        }
        val bytes = httpClient.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("S3 GET $s3Key failed with HTTP ${response.code}")
            }
            val bodyBytes = response.body.bytes()
            if (bodyBytes.isEmpty()) {
                throw IOException("Empty response body for $s3Key")
            }
            bodyBytes
        }

        writeAtomically(cachedFile, bytes)
        trimCacheIfNeeded()
        bytes
    }

    private fun fetchKeysForPrefix(prefix: String, isPrefetch: Boolean): List<String> {
        val url = "$BUCKET_BASE_URL?list-type=2&prefix=$prefix"
        val requestBuilder = Request.Builder().url(url).get()
        if (isPrefetch) {
            requestBuilder.tag(RadarPrefetchTag::class.java, RadarPrefetchTag)
        }
        val xmlBytes = httpClient.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("S3 ListObjectsV2 ($prefix) failed with HTTP ${response.code}")
            }
            response.body.bytes()
        }
        return parseS3ListKeysXml(xmlBytes)
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        val temp = File(cacheDir, "${target.name}.${TEMP_FILE_COUNTER.incrementAndGet()}.${System.nanoTime()}.tmp")
        runCatching {
            temp.writeBytes(bytes)
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        }.onFailure {
            temp.delete()
        }
    }

    private fun trimCacheIfNeeded() {
        val files = cacheDir.listFiles { file -> file.isFile && !file.name.endsWith(".tmp") } ?: return
        var totalSize = files.sumOf { it.length() }
        if (totalSize <= maxCacheBytes) return

        val oldestFirst = files.sortedBy { it.lastModified() }
        for (file in oldestFirst) {
            if (totalSize <= maxCacheBytes) break
            val len = file.length()
            if (file.delete()) {
                totalSize -= len
            }
        }
    }

    companion object {
        const val BUCKET_BASE_URL = "https://unidata-nexrad-level3.s3.amazonaws.com/"
        private val TEMP_FILE_COUNTER = AtomicLong(0L)
        private const val DEFAULT_MAX_CACHE_BYTES = 48L * 1024L * 1024L
        private const val LIST_CACHE_TTL_MS = 45_000L
        private const val LIST_CACHE_NOW_TOLERANCE_MS = 5L * 60L * 1000L

        private val HOUR_PREFIX_FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy_MM_dd_HH", Locale.US)

        fun buildHourPrefix(s3Id: String, productCode: String, utcDateTime: ZonedDateTime): String {
            val utc = utcDateTime.withZoneSameInstant(ZoneOffset.UTC)
            return "${s3Id.uppercase(Locale.US)}_${productCode.uppercase(Locale.US)}_${HOUR_PREFIX_FORMAT.format(utc)}_"
        }

        fun parseS3ListKeysXml(xmlBytes: ByteArray): List<String> {
            if (xmlBytes.isEmpty()) return emptyList()
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            }
            val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(xmlBytes))
            val keyNodes = doc.getElementsByTagName("Key")
            val result = ArrayList<String>(keyNodes.length)
            for (i in 0 until keyNodes.length) {
                val node = keyNodes.item(i) as? Element ?: continue
                val key = node.textContent?.trim()
                if (!key.isNullOrEmpty()) {
                    result.add(key)
                }
            }
            return result
        }
    }
}