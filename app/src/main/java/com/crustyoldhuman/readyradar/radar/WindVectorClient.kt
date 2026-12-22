// Copyright (C) 2026 <Kevin Stanislawski>
// SPDX-License-Identifier: GPL-3.0-only
package com.crustyoldhuman.readyradar.radar

import com.crustyoldhuman.readyradar.RadarPrefetchTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

data class WindViewportBounds(
    val south: Double,
    val west: Double,
    val north: Double,
    val east: Double
) {
    fun contains(other: WindViewportBounds): Boolean {
        return other.south >= south &&
                other.north <= north &&
                other.west >= west &&
                other.east <= east
    }

    fun padded(fraction: Double): WindViewportBounds {
        val latPad = (north - south).coerceAtLeast(0.05) * fraction
        val lonPad = (east - west).coerceAtLeast(0.05) * fraction
        return WindViewportBounds(
            south = (south - latPad).coerceIn(18.0, 71.5),
            west = (west - lonPad).coerceIn(-179.9, -65.0),
            north = (north + latPad).coerceIn(18.5, 72.0),
            east = (east + lonPad).coerceIn(-179.5, -64.5)
        )
    }
}

class WindGridPoint(
    val lat: Double,
    val lon: Double,
    val timesMs: LongArray,
    val speedsMph: FloatArray,
    val dirsDeg: FloatArray,
    val phaseSlot: Int = 0
)

class WindGridData(
    val bounds: WindViewportBounds,
    val zoom: Float,
    val fetchedAtMs: Long,
    val points: List<WindGridPoint>
) {
    fun toGeoJson(timestampMs: Long): String {
        val features = JSONArray()
        for (pt in points) {
            val times = pt.timesMs
            if (times.isEmpty()) continue

            val (u, v) = sampleUv(pt, timestampMs)
            val speedMph = hypot(u.toDouble(), v.toDouble()).toFloat()
            if (!speedMph.isFinite() || speedMph < MIN_VISIBLE_WIND_MPH) continue

            var bearing = Math.toDegrees(atan2(u.toDouble(), v.toDouble()))
            if (bearing < 0.0) bearing += 360.0

            val tier = speedTierFor(speedMph)
            val iconId = "wind-arrow-$tier"
            val scale = 1.0f
            val coords = JSONArray().apply {
                put(pt.lon)
                put(pt.lat)
            }
            val geometry = JSONObject().apply {
                put("type", "Point")
                put("coordinates", coords)
            }
            val props = JSONObject().apply {
                put("icon", iconId)
                put("tier", tier.toString())
                put("phaseSlot", pt.phaseSlot)
                put("bearing", bearing)
                put("scale", scale.toDouble())
                put("speedMph", speedMph.toDouble())
            }
            features.put(
                JSONObject().apply {
                    put("type", "Feature")
                    put("geometry", geometry)
                    put("properties", props)
                }
            )
        }
        return JSONObject().apply {
            put("type", "FeatureCollection")
            put("features", features)
        }.toString()
    }

    private fun sampleUv(pt: WindGridPoint, timestampMs: Long): Pair<Float, Float> {
        val times = pt.timesMs
        val lastIdx = times.lastIndex
        if (lastIdx == 0 || timestampMs <= times[0]) {
            return windToUv(pt.speedsMph[0], pt.dirsDeg[0])
        }
        if (timestampMs >= times[lastIdx]) {
            return windToUv(pt.speedsMph[lastIdx], pt.dirsDeg[lastIdx])
        }

        var hi = 1
        while (hi < lastIdx && times[hi] < timestampMs) {
            hi++
        }
        val lo = hi - 1
        val span = (times[hi] - times[lo]).coerceAtLeast(1L)
        val t = ((timestampMs - times[lo]).toDouble() / span.toDouble()).toFloat().coerceIn(0f, 1f)

        val (u0, v0) = windToUv(pt.speedsMph[lo], pt.dirsDeg[lo])
        val (u1, v1) = windToUv(pt.speedsMph[hi], pt.dirsDeg[hi])
        return (u0 + (u1 - u0) * t) to (v0 + (v1 - v0) * t)
    }

    private fun windToUv(speedMph: Float, fromDirDeg: Float): Pair<Float, Float> {
        val rad = fromDirDeg * DEG_TO_RAD
        val u = (-speedMph * sin(rad)).toFloat()
        val v = (-speedMph * cos(rad)).toFloat()
        return u to v
    }

    private fun speedTierFor(speedMph: Float): Int = when {
        speedMph < 6f -> 0
        speedMph < 14f -> 1
        speedMph < 24f -> 2
        speedMph < 38f -> 3
        else -> 4
    }

    companion object {
        private const val MIN_VISIBLE_WIND_MPH = 0.5f
        private const val DEG_TO_RAD = PI / 180.0

        val SPEED_TIER_LABELS: List<String> = listOf(
            "< 6 mph",
            "6–13 mph",
            "14–23 mph",
            "24–37 mph",
            "38+ mph"
        )
    }
}

class WindVectorClient(private val httpClient: OkHttpClient) {

    suspend fun fetchGrid(
        viewportBounds: WindViewportBounds,
        zoom: Float,
        isPrefetch: Boolean = false
    ): WindGridData = withContext(Dispatchers.IO) {
        val padded = viewportBounds.padded(VIEWPORT_PAD_FRACTION)
        val expectedCount = ((GRID_ROWS + 1) / 2) * GRID_COLS + (GRID_ROWS / 2) * (GRID_COLS - 1)
        val lats = ArrayList<Double>(expectedCount)
        val lons = ArrayList<Double>(expectedCount)
        val phaseSlots = ArrayList<Int>(expectedCount)

        val latStep = (padded.north - padded.south) / GRID_ROWS
        val lonStep = (padded.east - padded.west) / GRID_COLS
        for (r in 0 until GRID_ROWS) {
            val lat = padded.south + (r + 0.5) * latStep
            val isOffsetRow = (r and 1) == 1
            val colsInRow = if (isOffsetRow) GRID_COLS - 1 else GRID_COLS
            val colStartOffset = if (isOffsetRow) 1.0 else 0.5
            for (c in 0 until colsInRow) {
                val lon = padded.west + (c + colStartOffset) * lonStep
                lats.add(lat)
                lons.add(lon)
                val hash = (r * 317 + c * 613 + r * c * 97) and 0x7FFFFFFF
                phaseSlots.add(hash % PHASE_SLOT_COUNT)
            }
        }

        val latParam = lats.joinToString(",") { String.format(Locale.US, "%.3f", it) }
        val lonParam = lons.joinToString(",") { String.format(Locale.US, "%.3f", it) }
        val url = "$OPEN_METEO_BASE_URL?latitude=$latParam&longitude=$lonParam" +
                "&hourly=wind_speed_10m,wind_direction_10m&wind_speed_unit=mph" +
                "&past_hours=2&forecast_hours=4&timeformat=unixtime&models=gfs_seamless"

        val requestBuilder = Request.Builder().url(url).get()
        if (isPrefetch) {
            requestBuilder.tag(RadarPrefetchTag::class.java, RadarPrefetchTag)
        }
        val bodyText = executeString(requestBuilder.build())
        if (bodyText.isBlank()) {
            throw IOException("Empty Open-Meteo wind response")
        }

        val points = parseGridResponse(bodyText, lats, lons, phaseSlots)
        WindGridData(
            bounds = padded,
            zoom = zoom,
            fetchedAtMs = System.currentTimeMillis(),
            points = points
        )
    }

    private suspend fun executeString(request: Request): String =
        suspendCancellableCoroutine { cont ->
            val call = httpClient.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val text = response.use { res ->
                            if (!res.isSuccessful) {
                                throw IOException("Open-Meteo wind request failed with HTTP ${res.code}")
                            }
                            res.body.string()
                        }
                        if (cont.isActive) cont.resume(text)
                    } catch (t: Throwable) {
                        if (cont.isActive) cont.resumeWithException(t)
                    }
                }
            })
        }

    private fun parseGridResponse(
        bodyText: String,
        gridLats: List<Double>,
        gridLons: List<Double>,
        gridPhaseSlots: List<Int>
    ): List<WindGridPoint> {
        val trimmed = bodyText.trim()
        val items = if (trimmed.startsWith("[")) {
            JSONArray(trimmed)
        } else {
            JSONArray().put(JSONObject(trimmed))
        }

        val result = ArrayList<WindGridPoint>(items.length())
        for (i in 0 until items.length()) {
            val obj = items.optJSONObject(i) ?: continue
            val hourly = obj.optJSONObject("hourly") ?: continue
            val timeArr = hourly.optJSONArray("time") ?: continue
            val speedArr = hourly.optJSONArray("wind_speed_10m") ?: continue
            val dirArr = hourly.optJSONArray("wind_direction_10m") ?: continue

            val n = minOf(timeArr.length(), speedArr.length(), dirArr.length())
            if (n <= 0) continue

            val validTimes = LongArray(n)
            val validSpeeds = FloatArray(n)
            val validDirs = FloatArray(n)
            var count = 0
            for (k in 0 until n) {
                if (timeArr.isNull(k) || speedArr.isNull(k) || dirArr.isNull(k)) continue
                val tSec = timeArr.optLong(k, Long.MIN_VALUE)
                val spd = speedArr.optDouble(k, Double.NaN)
                val dir = dirArr.optDouble(k, Double.NaN)
                if (tSec == Long.MIN_VALUE || spd.isNaN() || dir.isNaN()) continue
                validTimes[count] = tSec * 1000L
                validSpeeds[count] = spd.toFloat()
                validDirs[count] = dir.toFloat()
                count++
            }
            if (count == 0) continue

            val lat = gridLats.getOrElse(i) { obj.optDouble("latitude", 0.0) }
            val lon = gridLons.getOrElse(i) { obj.optDouble("longitude", 0.0) }
            val phaseSlot = gridPhaseSlots.getOrElse(i) { 0 }
            result.add(
                WindGridPoint(
                    lat = lat,
                    lon = lon,
                    timesMs = validTimes.copyOf(count),
                    speedsMph = validSpeeds.copyOf(count),
                    dirsDeg = validDirs.copyOf(count),
                    phaseSlot = phaseSlot
                )
            )
        }
        return result
    }

    companion object {
        private const val OPEN_METEO_BASE_URL = "https://api.open-meteo.com/v1/forecast"
        private const val GRID_COLS = 6
        private const val GRID_ROWS = 11
        private const val VIEWPORT_PAD_FRACTION = 0.30
        const val PHASE_SLOT_COUNT = 24
    }
}