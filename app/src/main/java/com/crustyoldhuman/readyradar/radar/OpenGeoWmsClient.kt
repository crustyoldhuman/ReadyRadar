// Copyright (C) 2026 <Kevin Stanislawski>
// SPDX-License-Identifier: GPL-3.0-only
package com.crustyoldhuman.readyradar.radar

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

enum class RadarRegion(
    val id: String,
    val west: Float,
    val south: Float,
    val east: Float,
    val north: Float
) {
    CONUS("conus", -130.0f, 20.0f, -60.0f, 55.0f),
    ALASKA("ak", -179.9f, 51.0f, -129.5f, 72.0f),
    HAWAII("hi", -161.5f, 18.0f, -154.0f, 23.0f)
}

data class RadarRegionalTile(
    val region: RadarRegion,
    val tileKey: String,
    val tileUrl: String,
    val tileSizePx: Int
)

data class WmsTimeSlot(
    val epochMs: Long,
    val rawToken: String
)

class OpenGeoWmsClient(private val httpClient: OkHttpClient) {

    suspend fun fetchAvailableTimes(region: RadarRegion): List<WmsTimeSlot> = withContext(Dispatchers.IO) {
        val layerConfig = layerConfigFor(region)
        val url = "${layerConfig.owsBaseUrl}?SERVICE=WMS&VERSION=1.1.1&REQUEST=GetCapabilities"
        runCatching {
            val request = Request.Builder().url(url).get().build()
            val xmlBytes = httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use ByteArray(0)
                response.body.bytes()
            }
            parseCapabilitiesTimeSlots(xmlBytes)
        }.getOrDefault(emptyList())
    }

    suspend fun fetchLatestHrrrInitEpochMs(): Long? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder().url(IEM_HRRR_METADATA_URL).get().build()
            val bodyText = httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use ""
                response.body.string()
            }
            if (bodyText.isBlank()) return@runCatching null
            val rawInit = JSONObject(bodyText).optString("model_init_utc", "").trim()
            parseHrrrInitUtcMs(rawInit)
        }.getOrNull()
    }

    companion object {
        private data class OwsLayerConfig(
            val owsBaseUrl: String,
            val layerName: String
        )

        private const val IEM_HRRR_METADATA_URL =
            "https://mesonet.agron.iastate.edu/data/gis/images/4326/hrrr/refd_1080.json"
        private const val IEM_TMS_TILE_SIZE_PX = 256
        private const val HRRR_STEP_MINUTES = 15
        private const val HRRR_MAX_FORECAST_MINUTES = 1080
        private const val HRRR_AVAILABILITY_LAG_MINUTES = 110L
        private const val WMS_TILE_SIZE_PX = 512
        private const val MAX_PARSED_TIMES = 64
        private const val MAX_TIME_MATCH_LAG_MS = 25L * 60L * 1000L
        private const val MAX_TIME_MATCH_LEAD_MS = 5L * 60L * 1000L
        private const val FALLBACK_WINDOW_MINUTES = 4L

        private val COMPACT_UTC_FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMddHHmm", Locale.US).withZone(ZoneOffset.UTC)

        private val ISO_UTC_FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).withZone(ZoneOffset.UTC)

        private val HRRR_SPACE_UTC_FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)

        private val HRRR_ISO_LOCAL_FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss", Locale.US)

        fun fallbackHrrrInitEpochMs(nowUtc: Instant = Instant.now()): Long {
            return ZonedDateTime.ofInstant(nowUtc, ZoneOffset.UTC)
                .minusMinutes(HRRR_AVAILABILITY_LAG_MINUTES)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
                .toInstant()
                .toEpochMilli()
        }

        fun buildHrrrForecastTile(
            initEpochMs: Long,
            validTimestampMs: Long
        ): RadarRegionalTile? {
            val diffMinutes = (validTimestampMs - initEpochMs) / 60_000L
            val snappedMinutes = (((diffMinutes + (HRRR_STEP_MINUTES / 2L)) / HRRR_STEP_MINUTES) * HRRR_STEP_MINUTES).toInt()
            if (snappedMinutes !in 0..HRRR_MAX_FORECAST_MINUTES) return null
            val forecastTag = String.format(Locale.US, "F%04d", snappedMinutes)
            val initToken = COMPACT_UTC_FORMAT.format(Instant.ofEpochMilli(initEpochMs))
            val layer = "hrrr::REFD-$forecastTag-$initToken"
            return RadarRegionalTile(
                region = RadarRegion.CONUS,
                tileKey = "hrrr-$forecastTag-$initToken",
                tileUrl = "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/$layer/{z}/{x}/{y}.png",
                tileSizePx = IEM_TMS_TILE_SIZE_PX
            )
        }

        private fun parseHrrrInitUtcMs(raw: String): Long? {
            if (raw.isEmpty()) return null
            runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()?.let { return it }
            runCatching {
                LocalDateTime.parse(raw, HRRR_ISO_LOCAL_FORMAT).toInstant(ZoneOffset.UTC).toEpochMilli()
            }.getOrNull()?.let { return it }
            runCatching {
                LocalDateTime.parse(raw, HRRR_SPACE_UTC_FORMAT).toInstant(ZoneOffset.UTC).toEpochMilli()
            }.getOrNull()?.let { return it }
            if (raw.length == 12 && raw.all { it.isDigit() }) {
                return runCatching {
                    LocalDateTime.parse(raw, DateTimeFormatter.ofPattern("yyyyMMddHHmm", Locale.US))
                        .toInstant(ZoneOffset.UTC)
                        .toEpochMilli()
                }.getOrNull()
            }
            return null
        }

        private fun layerConfigFor(region: RadarRegion): OwsLayerConfig = when (region) {
            RadarRegion.CONUS -> OwsLayerConfig(
                owsBaseUrl = "https://opengeo.ncep.noaa.gov/geoserver/conus/conus_bref_qcd/ows",
                layerName = "conus_bref_qcd"
            )
            RadarRegion.ALASKA -> OwsLayerConfig(
                owsBaseUrl = "https://opengeo.ncep.noaa.gov/geoserver/alaska/alaska_bref_qcd/ows",
                layerName = "alaska_bref_qcd"
            )
            RadarRegion.HAWAII -> OwsLayerConfig(
                owsBaseUrl = "https://opengeo.ncep.noaa.gov/geoserver/hawaii/hawaii_bref_qcd/ows",
                layerName = "hawaii_bref_qcd"
            )
        }

        fun buildRegionalTile(
            region: RadarRegion,
            slotTimestampMs: Long,
            isLiveSingleFrame: Boolean,
            availableTimes: List<WmsTimeSlot>
        ): RadarRegionalTile {
            if (isLiveSingleFrame) {
                return RadarRegionalTile(
                    region = region,
                    tileKey = "live",
                    tileUrl = buildGetMapUrl(region, timeParam = null),
                    tileSizePx = WMS_TILE_SIZE_PX
                )
            }

            val (tileKey, timeParam) = resolveTimeForSlot(slotTimestampMs, availableTimes)
            return RadarRegionalTile(
                region = region,
                tileKey = tileKey,
                tileUrl = buildGetMapUrl(region, timeParam = timeParam),
                tileSizePx = WMS_TILE_SIZE_PX
            )
        }

        private fun resolveTimeForSlot(
            slotTimestampMs: Long,
            availableTimes: List<WmsTimeSlot>
        ): Pair<String, String> {
            if (availableTimes.isNotEmpty()) {
                val matched = availableTimes.lastOrNull {
                    it.epochMs <= slotTimestampMs && (slotTimestampMs - it.epochMs) <= MAX_TIME_MATCH_LAG_MS
                } ?: availableTimes.firstOrNull {
                    it.epochMs > slotTimestampMs && (it.epochMs - slotTimestampMs) <= MAX_TIME_MATCH_LEAD_MS
                } ?: availableTimes.last()

                val key = COMPACT_UTC_FORMAT.format(Instant.ofEpochMilli(matched.epochMs))
                return key to matched.rawToken
            }

            val endInstant = Instant.ofEpochMilli(slotTimestampMs)
            val startInstant = endInstant.minusSeconds(FALLBACK_WINDOW_MINUTES * 60L)
            val key = "win-${COMPACT_UTC_FORMAT.format(endInstant)}"
            val interval = "${ISO_UTC_FORMAT.format(startInstant)}/${ISO_UTC_FORMAT.format(endInstant)}"
            return key to interval
        }

        private fun buildGetMapUrl(region: RadarRegion, timeParam: String?): String {
            val cfg = layerConfigFor(region)
            val base = "${cfg.owsBaseUrl}?SERVICE=WMS&VERSION=1.1.1&REQUEST=GetMap" +
                    "&LAYERS=${cfg.layerName}&STYLES=&FORMAT=image/png&TRANSPARENT=true" +
                    "&SRS=EPSG:3857&WIDTH=$WMS_TILE_SIZE_PX&HEIGHT=$WMS_TILE_SIZE_PX&BBOX={bbox-epsg-3857}"
            return if (timeParam.isNullOrBlank()) base else "$base&TIME=$timeParam"
        }

        fun parseCapabilitiesTimeSlots(xmlBytes: ByteArray): List<WmsTimeSlot> {
            if (xmlBytes.isEmpty()) return emptyList()
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            }
            val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(xmlBytes))
            val byEpoch = LinkedHashMap<Long, WmsTimeSlot>()

            for (tagName in listOf("Extent", "Dimension")) {
                val nodes = doc.getElementsByTagName(tagName)
                for (i in 0 until nodes.length) {
                    val el = nodes.item(i) as? Element ?: continue
                    if (!el.getAttribute("name").equals("time", ignoreCase = true)) continue
                    val rawText = el.textContent?.trim().orEmpty()
                    if (rawText.isEmpty()) continue
                    parseTimeExpression(rawText, byEpoch)
                }
            }

            return byEpoch.values.sortedBy { it.epochMs }.takeLast(MAX_PARSED_TIMES)
        }

        private fun parseTimeExpression(rawText: String, out: MutableMap<Long, WmsTimeSlot>) {
            rawText.split(',').forEach { part ->
                val token = part.trim()
                if (token.isEmpty()) return@forEach
                if ('/' in token) {
                    val segments = token.split('/')
                    if (segments.size == 3) {
                        val start = runCatching { Instant.parse(segments[0].trim()) }.getOrNull() ?: return@forEach
                        val end = runCatching { Instant.parse(segments[1].trim()) }.getOrNull() ?: return@forEach
                        val step = runCatching { Duration.parse(segments[2].trim()) }.getOrNull() ?: return@forEach
                        if (step.isZero || step.isNegative) return@forEach

                        var cursor = end
                        var count = 0
                        while (!cursor.isBefore(start) && count < MAX_PARSED_TIMES) {
                            val ms = cursor.toEpochMilli()
                            out.putIfAbsent(ms, WmsTimeSlot(ms, ISO_UTC_FORMAT.format(cursor)))
                            cursor = cursor.minus(step)
                            count++
                        }
                    }
                } else {
                    val instant = runCatching { Instant.parse(token) }.getOrNull() ?: return@forEach
                    val ms = instant.toEpochMilli()
                    out.putIfAbsent(ms, WmsTimeSlot(ms, token))
                }
            }
        }
    }
}