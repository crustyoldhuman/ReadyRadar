// Copyright (C) 2026 <Kevin Stanislawski>
// SPDX-License-Identifier: GPL-3.0-only
package com.crustyoldhuman.readyradar.radar

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class NexradStation(
    val icao: String,
    val s3Id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val elevationM: Int
)

object NexradStationRegistry {
    const val ASSET_FILENAME = "nexrad_stations.json"
    const val MAX_COVERAGE_KM = 350.0
    const val SWITCH_HYSTERESIS_KM = 25.0
    private const val EARTH_RADIUS_KM = 6371.0088

    private const val IEM_NEXRAD_GEOJSON_URL = "https://mesonet.agron.iastate.edu/geojson/network/NEXRAD.geojson"

    fun loadFromAssets(context: Context): List<NexradStation> {
        return runCatching {
            val raw = context.assets.open(ASSET_FILENAME).bufferedReader().use { it.readText() }
            parseJson(raw)
        }.getOrDefault(emptyList())
    }

    fun loadOrFetch(context: Context, httpClient: OkHttpClient): List<NexradStation> {
        val fromAssets = loadFromAssets(context)
        if (fromAssets.isNotEmpty()) return fromAssets

        val cachedFile = File(context.filesDir, ASSET_FILENAME)
        if (cachedFile.isFile && cachedFile.length() > 0L) {
            val fromDisk = runCatching { parseJson(cachedFile.readText()) }.getOrDefault(emptyList())
            if (fromDisk.isNotEmpty()) return fromDisk
        }

        val fetched = runCatching {
            val request = Request.Builder().url(IEM_NEXRAD_GEOJSON_URL).get().build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use emptyList()
                val body = response.body.string()
                parseIemGeoJson(body)
            }
        }.getOrDefault(emptyList())

        if (fetched.isNotEmpty()) {
            runCatching {
                val tmp = File(context.filesDir, "$ASSET_FILENAME.tmp")
                tmp.writeText(serializeJson(fetched))
                if (cachedFile.exists()) cachedFile.delete()
                if (!tmp.renameTo(cachedFile)) {
                    tmp.copyTo(cachedFile, overwrite = true)
                    tmp.delete()
                }
            }
        }
        return fetched
    }

    private fun parseIemGeoJson(geoJsonText: String): List<NexradStation> {
        if (geoJsonText.isBlank()) return emptyList()
        val root = JSONObject(geoJsonText)
        val features = root.optJSONArray("features") ?: return emptyList()
        val stations = ArrayList<NexradStation>(features.length())
        val seenS3Ids = HashSet<String>(features.length())

        for (i in 0 until features.length()) {
            val feat = features.optJSONObject(i) ?: continue
            val props = feat.optJSONObject("properties") ?: continue
            val coords = feat.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
            if (coords.length() < 2) continue

            val rawId = (props.optString("sid").ifBlank { feat.optString("id") })
                .trim()
                .uppercase(Locale.US)
            val state = props.optString("state").trim().uppercase(Locale.US)
            val (icao, s3Id) = when (rawId.length) {
                3 -> {
                    val prefix = when (state) {
                        "AK", "HI", "GU" -> "P"
                        "PR" -> "T"
                        else -> "K"
                    }
                    "$prefix$rawId" to rawId
                }
                4 -> rawId to rawId.substring(1)
                else -> continue
            }

            if (!seenS3Ids.add(s3Id)) continue

            val lon = coords.optDouble(0, Double.NaN)
            val lat = coords.optDouble(1, Double.NaN)
            if (lat.isNaN() || lon.isNaN()) continue

            val sname = props.optString("sname").trim().ifBlank { s3Id }
            val displayName = if (state.isNotEmpty() && !sname.contains(state)) "$sname, $state" else sname
            val elevM = props.optDouble("elevation", 0.0).takeIf { !it.isNaN() }?.roundToInt() ?: 0

            stations.add(
                NexradStation(
                    icao = icao,
                    s3Id = s3Id,
                    name = displayName,
                    lat = lat,
                    lon = lon,
                    elevationM = elevM
                )
            )
        }
        stations.sortBy { it.icao }
        return stations
    }

    private fun serializeJson(stations: List<NexradStation>): String {
        val array = JSONArray()
        for ((icao, s3Id, name, lat, lon, elevationM) in stations) {
            array.put(
                JSONObject().apply {
                    put("icao", icao)
                    put("s3Id", s3Id)
                    put("name", name)
                    put("lat", lat)
                    put("lon", lon)
                    put("elevationM", elevationM)
                }
            )
        }
        return array.toString()
    }

    fun parseJson(jsonText: String): List<NexradStation> {
        val array = JSONArray(jsonText)
        val result = ArrayList<NexradStation>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            result.add(
                NexradStation(
                    icao = obj.getString("icao"),
                    s3Id = obj.getString("s3Id"),
                    name = obj.getString("name"),
                    lat = obj.getDouble("lat"),
                    lon = obj.getDouble("lon"),
                    elevationM = obj.optInt("elevationM", 0)
                )
            )
        }
        return result
    }

    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)
        val sinLat = sin(dLat / 2.0)
        val sinLon = sin(dLon / 2.0)
        val a = sinLat * sinLat + cos(rLat1) * cos(rLat2) * sinLon * sinLon
        return 2.0 * EARTH_RADIUS_KM * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    fun selectActiveStation(
        centerLat: Double,
        centerLon: Double,
        stations: List<NexradStation>,
        currentStation: NexradStation?,
        maxCoverageKm: Double = MAX_COVERAGE_KM,
        hysteresisKm: Double = SWITCH_HYSTERESIS_KM
    ): NexradStation? {
        if (stations.isEmpty()) return null

        var nearest: NexradStation? = null
        var nearestDist = Double.POSITIVE_INFINITY
        var currentDist = Double.POSITIVE_INFINITY

        for (station in stations) {
            val dist = haversineKm(centerLat, centerLon, station.lat, station.lon)
            if (dist < nearestDist) {
                nearestDist = dist
                nearest = station
            }
            if (currentStation != null && station.icao == currentStation.icao) {
                currentDist = dist
            }
        }

        if (nearest == null || nearestDist > maxCoverageKm) {
            return null
        }

        if (currentStation != null && currentDist <= maxCoverageKm) {
            if (currentDist - nearestDist < hysteresisKm) {
                return currentStation
            }
        }

        return nearest
    }

    fun findPrefetchCandidateStations(
        centerLat: Double,
        centerLon: Double,
        prevLat: Double?,
        prevLon: Double?,
        stations: List<NexradStation>,
        activeStation: NexradStation?,
        maxCandidates: Int = 2,
        maxDistanceKm: Double = MAX_COVERAGE_KM + 120.0
    ): List<NexradStation> {
        if (stations.isEmpty() || maxCandidates <= 0) return emptyList()

        val targetLat: Double
        val targetLon: Double
        if (prevLat != null && prevLon != null) {
            val dLat = (centerLat - prevLat).coerceIn(-2.5, 2.5)
            val dLon = (centerLon - prevLon).coerceIn(-3.5, 3.5)
            targetLat = (centerLat + dLat * 0.6).coerceIn(18.0, 72.0)
            targetLon = (centerLon + dLon * 0.6).coerceIn(-179.9, -65.0)
        } else {
            targetLat = centerLat
            targetLon = centerLon
        }

        return stations
            .asSequence()
            .filter { activeStation == null || it.icao != activeStation.icao }
            .map { station ->
                val distFromCenter = haversineKm(centerLat, centerLon, station.lat, station.lon)
                val distFromProjected = haversineKm(targetLat, targetLon, station.lat, station.lon)
                Triple(station, distFromCenter, distFromProjected)
            }
            .filter { (_, distFromCenter, distFromProjected) ->
                distFromCenter <= maxDistanceKm || distFromProjected <= maxDistanceKm
            }
            .sortedBy { (_, _, distFromProjected) -> distFromProjected }
            .take(maxCandidates)
            .map { it.first }
            .toList()
    }
}