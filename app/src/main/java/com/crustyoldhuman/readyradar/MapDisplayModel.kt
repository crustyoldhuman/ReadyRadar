// Copyright (C) 2026 <Kevin Stanislawski>
// SPDX-License-Identifier: GPL-3.0-only
package com.crustyoldhuman.readyradar

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.CacheControl
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.round

enum class MapTheme(val prefKey: String, val displayName: String) {
    LIGHT("light", "Light"),
    DARK("dark", "Dark"),
    SATELLITE("satellite", "Satellite")
}

enum class SideToolbarSide {
    LEFT,
    RIGHT
}

data class MapAssets(
    val vectorPmtilesPath: String,
    val satellitePmtilesPath: String?
)

data class LayerColorConfig(
    val hex: String,
    val opacity: Float = 1.0f
)

data class StyleEntryMeta(
    val key: String,
    val label: String
)

data class LabelSizeEntryMeta(
    val key: String,
    val label: String,
    val min: Float = 4f,
    val max: Float = 32f,
    val step: Float = 0.5f
)

data class SavedLocation(
    val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val zoom: Double,
    val colorHex: String
)

data class PendingSavedLocation(
    val latitude: Double,
    val longitude: Double,
    val zoom: Double,
    val colorHex: String = MapDisplayModel.DEFAULT_SAVED_PIN_COLOR_HEX
)

data class AppUpdateInfo(
    val latestVersion: String,
    val releaseUrl: String
)

class MapDisplayModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("layer_prefs", Context.MODE_PRIVATE)
    private val assetPrefs = application.getSharedPreferences("asset_prefs", Context.MODE_PRIVATE)
    private val colorPrefs = application.getSharedPreferences("dev_color_prefs", Context.MODE_PRIVATE)
    private val sizePrefs = application.getSharedPreferences("dev_size_prefs", Context.MODE_PRIVATE)
    private val savedLocationPrefs = application.getSharedPreferences("saved_location_prefs", Context.MODE_PRIVATE)

    private val defaultLayers = mapOf(
        "bg" to true,
        "states-fill" to true,
        "regions-fill" to true,
        "urban-fill" to true,
        "cities-fill" to true,
        "lakes-fill" to true,
        "rivers-line" to true,
        "counties-line" to true,
        "cities-line" to true,
        "states-line" to true,
        "roads-line" to true,
        "roads-labels" to true,
        "statenames-points" to true,
        "cities-labels" to true
    )

    private val _layerVisibility = MutableStateFlow(
        defaultLayers.mapValues { (key, defaultVal) ->
            prefs.getBoolean(key, defaultVal)
        }
    )
    val layerVisibility = _layerVisibility.asStateFlow()

    private val _isLocationTrackingEnabled = MutableStateFlow(false)
    val isLocationTrackingEnabled = _isLocationTrackingEnabled.asStateFlow()

    private val _isCompassTrackingEnabled = MutableStateFlow(false)
    val isCompassTrackingEnabled = _isCompassTrackingEnabled.asStateFlow()

    private val _mapAssets = MutableStateFlow<MapAssets?>(null)
    val mapAssets = _mapAssets.asStateFlow()

    private val _mapTheme = MutableStateFlow(
        runCatching {
            MapTheme.valueOf(prefs.getString(KEY_MAP_THEME, MapTheme.LIGHT.name) ?: MapTheme.LIGHT.name)
        }.getOrDefault(MapTheme.LIGHT)
    )
    val mapTheme = _mapTheme.asStateFlow()

    private val _layerColors = MutableStateFlow(loadSavedColors(_mapTheme.value))
    val layerColors = _layerColors.asStateFlow()

    private val _labelSizes = MutableStateFlow(loadSavedLabelSizes())
    val labelSizes = _labelSizes.asStateFlow()

    private val _sideToolbarVerticalFraction = MutableStateFlow(
        prefs.getFloat(KEY_SIDE_TOOLBAR_Y_FRACTION, DEFAULT_SIDE_TOOLBAR_Y_FRACTION).coerceIn(0f, 1f)
    )
    val sideToolbarVerticalFraction = _sideToolbarVerticalFraction.asStateFlow()

    private val _sideToolbarSide = MutableStateFlow(
        runCatching {
            SideToolbarSide.valueOf(
                prefs.getString(KEY_SIDE_TOOLBAR_SIDE, SideToolbarSide.RIGHT.name) ?: SideToolbarSide.RIGHT.name
            )
        }.getOrDefault(SideToolbarSide.RIGHT)
    )
    val sideToolbarSide = _sideToolbarSide.asStateFlow()

    private val _savedLocations = MutableStateFlow(loadSavedLocations())
    val savedLocations = _savedLocations.asStateFlow()

    private val _pendingSavedLocation = MutableStateFlow<PendingSavedLocation?>(null)
    val pendingSavedLocation = _pendingSavedLocation.asStateFlow()

    private val _editingSavedLocation = MutableStateFlow<SavedLocation?>(null)
    val editingSavedLocation = _editingSavedLocation.asStateFlow()

    private val _isSavedLocationsHintDismissed = MutableStateFlow(
        savedLocationPrefs.getBoolean(KEY_SAVED_LOCATIONS_HINT_DISMISSED, false)
    )
    val isSavedLocationsHintDismissed = _isSavedLocationsHintDismissed.asStateFlow()

    private val _showSavedLocationLabels = MutableStateFlow(
        savedLocationPrefs.getBoolean(KEY_SHOW_SAVED_LOCATION_LABELS, true)
    )
    val showSavedLocationLabels = _showSavedLocationLabels.asStateFlow()

    private val _availableUpdate = MutableStateFlow<AppUpdateInfo?>(null)
    val availableUpdate = _availableUpdate.asStateFlow()

    private val _showUpdatePrompt = MutableStateFlow(false)
    val showUpdatePrompt = _showUpdatePrompt.asStateFlow()

    private val _isGplLicenseDialogVisible = MutableStateFlow(false)
    val isGplLicenseDialogVisible = _isGplLicenseDialogVisible.asStateFlow()

    private val _gplLicenseParagraphs = MutableStateFlow<List<String>?>(null)
    val gplLicenseParagraphs = _gplLicenseParagraphs.asStateFlow()

    private var gplLicenseLoadStarted = false

    init {
        preparePmtilesAssets()
        checkForAppUpdate()
    }

    fun dismissUpdatePrompt() {
        _showUpdatePrompt.value = false
    }

    fun openGplLicenseDialog() {
        _isGplLicenseDialogVisible.value = true
        if (gplLicenseLoadStarted) return
        gplLicenseLoadStarted = true
        viewModelScope.launch(Dispatchers.IO) {
            val raw = runCatching {
                getApplication<Application>().assets.open(GPL_LICENSE_ASSET_NAME)
                    .bufferedReader()
                    .use { it.readText() }
            }.getOrNull()
            _gplLicenseParagraphs.value = if (raw.isNullOrBlank()) {
                listOf("Unable to load $GPL_LICENSE_ASSET_NAME.")
            } else {
                raw.replace("\r\n", "\n")
                    .split(Regex("\n{2,}"))
                    .map { it.trimEnd() }
                    .filter { it.isNotEmpty() }
            }
        }
    }

    fun dismissGplLicenseDialog() {
        _isGplLicenseDialogVisible.value = false
    }

    private fun checkForAppUpdate() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url(GITHUB_LATEST_RELEASE_API_URL)
                    .header("Accept", "application/vnd.github+json")
                    .cacheControl(CacheControl.FORCE_NETWORK)
                    .build()
                RadarHttpClient.get(getApplication()).newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use
                    val body = response.body.string()
                    if (body.isBlank()) return@use
                    val json = JSONObject(body)
                    if (json.optBoolean("draft", false) || json.optBoolean("prerelease", false)) {
                        return@use
                    }
                    val tagName = json.optString("tag_name", "").trim()
                    val latestVersion = tagName.removePrefix("v").removePrefix("V").trim()
                    if (!isRemoteVersionNewer(latestVersion)) {
                        return@use
                    }
                    val releaseUrl = json.optString("html_url", "")
                        .trim()
                        .ifBlank { GITHUB_LATEST_RELEASE_PAGE_URL }
                    _availableUpdate.value = AppUpdateInfo(
                        latestVersion = latestVersion,
                        releaseUrl = releaseUrl
                    )
                    _showUpdatePrompt.value = true
                }
            }
        }
    }

    private fun parseVersionParts(raw: String): List<Int>? {
        val cleaned = raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
            .trim()
        if (cleaned.isEmpty()) return null
        val parts = cleaned.split('.').map { it.toIntOrNull() ?: return null }
        return parts.ifEmpty { null }
    }

    private fun isRemoteVersionNewer(remote: String): Boolean {
        val remoteParts = parseVersionParts(remote) ?: return false
        val currentParts = parseVersionParts(BuildConfig.VERSION_NAME) ?: return false
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }

    private fun preparePmtilesAssets() {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val apkTimestamp = File(app.applicationInfo.sourceDir).lastModified()
            val vectorPath = extractAssetIfNeeded(
                app = app,
                assetName = PMTILES_ASSET_NAME,
                apkTimestamp = apkTimestamp,
                timestampKey = KEY_PMTILES_APK_TIMESTAMP,
                sizeKey = KEY_PMTILES_ASSET_SIZE,
                required = true
            ) ?: return@launch
            val satPath = extractAssetIfNeeded(
                app = app,
                assetName = SAT_PMTILES_ASSET_NAME,
                apkTimestamp = apkTimestamp,
                timestampKey = KEY_SAT_PMTILES_APK_TIMESTAMP,
                sizeKey = KEY_SAT_PMTILES_ASSET_SIZE,
                required = false
            )
            _mapAssets.value = MapAssets(
                vectorPmtilesPath = vectorPath,
                satellitePmtilesPath = satPath
            )
        }
    }

    private fun extractAssetIfNeeded(
        app: Application,
        assetName: String,
        apkTimestamp: Long,
        timestampKey: String,
        sizeKey: String,
        required: Boolean
    ): String? {
        if (!required && app.assets.list("")?.contains(assetName) != true) {
            return null
        }
        val targetFile = File(app.filesDir, assetName)
        val assetSize = runCatching {
            app.assets.openFd(assetName).use { it.length }
        }.getOrDefault(-1L)

        val cachedTimestamp = assetPrefs.getLong(timestampKey, -1L)
        val cachedSize = assetPrefs.getLong(sizeKey, -1L)

        val isUpToDate = targetFile.exists() &&
                cachedTimestamp == apkTimestamp &&
                (assetSize < 0L || (targetFile.length() == assetSize && cachedSize == assetSize))

        if (!isUpToDate) {
            val tempFile = File(app.filesDir, "$assetName.tmp")
            val copied = runCatching {
                app.assets.open(assetName).use { input ->
                    tempFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
            }.isSuccess
            if (!copied) {
                tempFile.delete()
                return null
            }
            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            assetPrefs.edit {
                putLong(timestampKey, apkTimestamp)
                putLong(sizeKey, targetFile.length())
            }
        }

        return targetFile.absolutePath
    }

    fun setLocationTracking(enabled: Boolean) {
        _isLocationTrackingEnabled.value = enabled
    }

    fun setCompassTracking(enabled: Boolean) {
        _isCompassTrackingEnabled.value = enabled
    }

    fun updateSideToolbarVerticalFraction(fraction: Float, persist: Boolean = false) {
        val clamped = fraction.coerceIn(0f, 1f)
        _sideToolbarVerticalFraction.value = clamped
        if (persist) {
            prefs.edit { putFloat(KEY_SIDE_TOOLBAR_Y_FRACTION, clamped) }
        }
    }

    fun persistSideToolbarVerticalFraction() {
        prefs.edit { putFloat(KEY_SIDE_TOOLBAR_Y_FRACTION, _sideToolbarVerticalFraction.value) }
    }

    fun setSideToolbarSide(side: SideToolbarSide) {
        if (_sideToolbarSide.value != side) {
            _sideToolbarSide.value = side
            prefs.edit { putString(KEY_SIDE_TOOLBAR_SIDE, side.name) }
        }
    }

    fun startSavingLocation(latitude: Double, longitude: Double, zoom: Double) {
        _editingSavedLocation.value = null
        _pendingSavedLocation.value = PendingSavedLocation(
            latitude = latitude,
            longitude = longitude,
            zoom = zoom,
            colorHex = DEFAULT_SAVED_PIN_COLOR_HEX
        )
    }

    fun updatePendingSavedLocationColor(colorHex: String) {
        val current = _pendingSavedLocation.value ?: return
        _pendingSavedLocation.value = current.copy(colorHex = colorHex.uppercase(Locale.US))
    }

    fun cancelSavingLocation() {
        _pendingSavedLocation.value = null
    }

    fun commitPendingSavedLocation(rawName: String) {
        val pending = _pendingSavedLocation.value ?: return
        val trimmedName = rawName.trim().take(MAX_SAVED_LOCATION_NAME_LENGTH).trim()
        if (trimmedName.isEmpty()) return
        val newLocation = SavedLocation(
            id = UUID.randomUUID().toString(),
            name = trimmedName,
            latitude = pending.latitude,
            longitude = pending.longitude,
            zoom = pending.zoom,
            colorHex = pending.colorHex.uppercase(Locale.US)
        )
        val updated = (_savedLocations.value + newLocation)
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        _savedLocations.value = updated
        persistSavedLocations(updated)
        _pendingSavedLocation.value = null
    }

    fun startEditingSavedLocation(location: SavedLocation) {
        _pendingSavedLocation.value = null
        _editingSavedLocation.value = location
    }

    fun updateEditingSavedLocationColor(colorHex: String) {
        val current = _editingSavedLocation.value ?: return
        _editingSavedLocation.value = current.copy(colorHex = colorHex.uppercase(Locale.US))
    }

    fun cancelEditingSavedLocation() {
        _editingSavedLocation.value = null
    }

    fun commitEditingSavedLocation(rawName: String) {
        val editing = _editingSavedLocation.value ?: return
        val trimmedName = rawName.trim().take(MAX_SAVED_LOCATION_NAME_LENGTH).trim()
        if (trimmedName.isEmpty()) return
        val updated = _savedLocations.value
            .map { loc ->
                if (loc.id == editing.id) {
                    loc.copy(
                        name = trimmedName,
                        colorHex = editing.colorHex.uppercase(Locale.US)
                    )
                } else {
                    loc
                }
            }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        _savedLocations.value = updated
        persistSavedLocations(updated)
        _editingSavedLocation.value = null
    }

    fun deleteSavedLocation(id: String) {
        val updated = _savedLocations.value.filterNot { it.id == id }
        _savedLocations.value = updated
        persistSavedLocations(updated)
        if (_editingSavedLocation.value?.id == id) {
            _editingSavedLocation.value = null
        }
    }

    fun dismissSavedLocationsHint() {
        if (!_isSavedLocationsHintDismissed.value) {
            _isSavedLocationsHintDismissed.value = true
            savedLocationPrefs.edit { putBoolean(KEY_SAVED_LOCATIONS_HINT_DISMISSED, true) }
        }
    }

    fun toggleShowSavedLocationLabels() {
        val next = !_showSavedLocationLabels.value
        _showSavedLocationLabels.value = next
        savedLocationPrefs.edit { putBoolean(KEY_SHOW_SAVED_LOCATION_LABELS, next) }
    }

    private fun loadSavedLocations(): List<SavedLocation> {
        val raw = savedLocationPrefs.getString(KEY_SAVED_LOCATIONS_JSON, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val name = obj.optString("name", "").trim().take(MAX_SAVED_LOCATION_NAME_LENGTH).trim()
                    if (name.isEmpty()) continue
                    val id = obj.optString("id", "").ifBlank { UUID.randomUUID().toString() }
                    val lat = obj.optDouble("lat", Double.NaN)
                    val lon = obj.optDouble("lon", Double.NaN)
                    val zoom = obj.optDouble("zoom", Double.NaN)
                    if (lat.isNaN() || lon.isNaN() || zoom.isNaN()) continue
                    val colorHex = obj.optString("colorHex", DEFAULT_SAVED_PIN_COLOR_HEX)
                        .ifBlank { DEFAULT_SAVED_PIN_COLOR_HEX }
                        .uppercase(Locale.US)
                    add(
                        SavedLocation(
                            id = id,
                            name = name,
                            latitude = lat,
                            longitude = lon,
                            zoom = zoom,
                            colorHex = colorHex
                        )
                    )
                }
            }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        }.getOrDefault(emptyList())
    }

    private fun persistSavedLocations(locations: List<SavedLocation>) {
        val array = JSONArray()
        locations.forEach { loc ->
            array.put(
                JSONObject().apply {
                    put("id", loc.id)
                    put("name", loc.name)
                    put("lat", loc.latitude)
                    put("lon", loc.longitude)
                    put("zoom", loc.zoom)
                    put("colorHex", loc.colorHex)
                }
            )
        }
        savedLocationPrefs.edit { putString(KEY_SAVED_LOCATIONS_JSON, array.toString()) }
    }

    fun toggleLayer(layerId: String) {
        val currentMap = _layerVisibility.value.toMutableMap()
        val newState = !(currentMap[layerId] ?: true)
        currentMap[layerId] = newState
        _layerVisibility.value = currentMap
        prefs.edit { putBoolean(layerId, newState) }
    }

    fun toggleMapTheme() {
        val themes = MapTheme.entries
        val nextTheme = themes[(_mapTheme.value.ordinal + 1) % themes.size]
        _mapTheme.value = nextTheme
        prefs.edit { putString(KEY_MAP_THEME, nextTheme.name) }
        _layerColors.value = loadSavedColors(nextTheme)
    }

    private fun loadSavedColors(theme: MapTheme): Map<String, LayerColorConfig> {
        val prefix = "${theme.prefKey}."
        return defaultColorsFor(theme).mapValues { (key, defaultConfig) ->
            val savedHex = colorPrefs.getString("$prefix$key.hex", defaultConfig.hex) ?: defaultConfig.hex
            val savedOpacity = colorPrefs.getFloat("$prefix$key.opacity", defaultConfig.opacity).coerceIn(0f, 1f)
            LayerColorConfig(savedHex, savedOpacity)
        }
    }

    fun updateLayerColor(key: String, config: LayerColorConfig, persist: Boolean = true) {
        val prefix = "${_mapTheme.value.prefKey}."
        val normalizedHex = config.hex.uppercase(Locale.US)
        val clampedOpacity = config.opacity.coerceIn(0f, 1f)
        val updated = LayerColorConfig(normalizedHex, clampedOpacity)
        val currentMap = _layerColors.value.toMutableMap()
        currentMap[key] = updated
        _layerColors.value = currentMap
        if (persist) {
            colorPrefs.edit {
                putString("$prefix$key.hex", normalizedHex)
                putFloat("$prefix$key.opacity", clampedOpacity)
            }
        }
    }

    fun persistLayerColor(key: String) {
        val config = _layerColors.value[key] ?: return
        val prefix = "${_mapTheme.value.prefKey}."
        colorPrefs.edit {
            putString("$prefix$key.hex", config.hex)
            putFloat("$prefix$key.opacity", config.opacity)
        }
    }

    fun resetLayerColor(key: String) {
        val theme = _mapTheme.value
        val prefix = "${theme.prefKey}."
        val defaultConfig = defaultColorsFor(theme)[key] ?: return
        val currentMap = _layerColors.value.toMutableMap()
        currentMap[key] = defaultConfig
        _layerColors.value = currentMap
        colorPrefs.edit {
            remove("$prefix$key.hex")
            remove("$prefix$key.opacity")
        }
    }

    fun resetAllLayerColors() {
        val theme = _mapTheme.value
        val prefix = "${theme.prefKey}."
        _layerColors.value = defaultColorsFor(theme)
        colorPrefs.edit {
            colorPrefs.all.keys
                .filter { it.startsWith(prefix) }
                .forEach { remove(it) }
        }
    }

    private fun loadSavedLabelSizes(): Map<String, Float> {
        return DEFAULT_LABEL_SIZES.mapValues { (key, defaultSize) ->
            val meta = findLabelSizeEntry(key)?.second
            val saved = sizePrefs.getFloat(key, defaultSize)
            if (meta != null) saved.coerceIn(meta.min, meta.max) else saved
        }
    }

    fun updateLabelSize(key: String, size: Float, persist: Boolean = true) {
        val meta = findLabelSizeEntry(key)?.second
        val clamped = if (meta != null) size.coerceIn(meta.min, meta.max) else size
        val quantized = round(clamped * 10f) / 10f
        val currentMap = _labelSizes.value.toMutableMap()
        currentMap[key] = quantized
        _labelSizes.value = currentMap
        if (persist) {
            sizePrefs.edit { putFloat(key, quantized) }
        }
    }

    fun stepLabelSize(key: String, delta: Float) {
        val current = _labelSizes.value[key] ?: defaultLabelSizeFor(key)
        updateLabelSize(key, current + delta, persist = true)
    }

    fun persistLabelSize(key: String) {
        val value = _labelSizes.value[key] ?: return
        sizePrefs.edit { putFloat(key, value) }
    }

    fun resetLabelSize(key: String) {
        val defaultSize = DEFAULT_LABEL_SIZES[key] ?: return
        val currentMap = _labelSizes.value.toMutableMap()
        currentMap[key] = defaultSize
        _labelSizes.value = currentMap
        sizePrefs.edit { remove(key) }
    }

    fun resetAllLabelSizes() {
        _labelSizes.value = DEFAULT_LABEL_SIZES
        sizePrefs.edit { clear() }
    }

    companion object {
        private const val PMTILES_ASSET_NAME = "usa_mapassets.pmtiles"
        private const val KEY_PMTILES_APK_TIMESTAMP = "pmtiles_apk_timestamp"
        private const val KEY_PMTILES_ASSET_SIZE = "pmtiles_asset_size"
        private const val SAT_PMTILES_ASSET_NAME = "usa_sat.pmtiles"
        private const val KEY_SAT_PMTILES_APK_TIMESTAMP = "sat_pmtiles_apk_timestamp"
        private const val KEY_SAT_PMTILES_ASSET_SIZE = "sat_pmtiles_asset_size"
        private const val KEY_MAP_THEME = "map_theme"
        private const val KEY_SIDE_TOOLBAR_Y_FRACTION = "side_toolbar_y_fraction"
        private const val DEFAULT_SIDE_TOOLBAR_Y_FRACTION = 0.5f
        private const val KEY_SIDE_TOOLBAR_SIDE = "side_toolbar_side"
        private const val KEY_SAVED_LOCATIONS_JSON = "saved_locations_json"
        private const val KEY_SAVED_LOCATIONS_HINT_DISMISSED = "saved_locations_hint_dismissed"
        private const val KEY_SHOW_SAVED_LOCATION_LABELS = "show_saved_location_labels"
        private const val GITHUB_LATEST_RELEASE_API_URL =
            "https://api.github.com/repos/crustyoldhuman/ReadyRadar/releases/latest"
        private const val GITHUB_LATEST_RELEASE_PAGE_URL =
            "https://github.com/crustyoldhuman/ReadyRadar/releases/latest"
        private const val GPL_LICENSE_ASSET_NAME = "GPL_3.0_LICENSE.TXT"

        const val DEFAULT_SAVED_PIN_COLOR_HEX = "#EF4444"
        const val MAX_SAVED_LOCATION_NAME_LENGTH = 24

        val SAVED_PIN_COLOR_PRESETS: List<String> = listOf(
            "#EF4444",
            "#F97316",
            "#FACC15",
            "#84CC16",
            "#22C55E",
            "#06B6D4",
            "#3B82F6",
            "#A855F7",
            "#EC4899",
            "#8B5A2B",
            "#FFFFFF",
            "#000000"
        )

        val LAYER_STYLE_DEFINITIONS: Map<String, List<StyleEntryMeta>> = linkedMapOf(
            "bg" to listOf(
                StyleEntryMeta("bg", "bg")
            ),
            "states-fill" to listOf(
                StyleEntryMeta("states-fill", "states-fill")
            ),
            "regions-fill" to listOf(
                StyleEntryMeta("regions-fill:Plain", "Plain"),
                StyleEntryMeta("regions-fill:Tundra", "Tundra"),
                StyleEntryMeta("regions-fill:Basin", "Basin"),
                StyleEntryMeta("regions-fill:Plateau", "Plateau"),
                StyleEntryMeta("regions-fill:Desert", "Desert"),
                StyleEntryMeta("regions-fill:Foothills", "Foothills"),
                StyleEntryMeta("regions-fill:Range/mtn", "Range/mtn"),
                StyleEntryMeta("regions-fill:Valley", "Valley"),
                StyleEntryMeta("regions-fill:Delta", "Delta"),
                StyleEntryMeta("regions-fill:Gorge", "Gorge")
            ),
            "urban-fill" to listOf(
                StyleEntryMeta("urban-fill", "urban-fill")
            ),
            "cities-fill" to listOf(
                StyleEntryMeta("cities-fill", "cities-fill")
            ),
            "lakes-fill" to listOf(
                StyleEntryMeta("lakes-fill", "lakes-fill")
            ),
            "rivers-line" to listOf(
                StyleEntryMeta("rivers-line", "rivers-line")
            ),
            "counties-line" to listOf(
                StyleEntryMeta("counties-line", "counties-line")
            ),
            "cities-line" to listOf(
                StyleEntryMeta("cities-line", "cities-line")
            ),
            "states-line" to listOf(
                StyleEntryMeta("states-line", "states-line")
            ),
            "roads-line" to listOf(
                StyleEntryMeta("roads-line:Interstate", "Interstate Fill"),
                StyleEntryMeta("roads-casing:Interstate", "Interstate Casing"),
                StyleEntryMeta("roads-line:Federal", "Federal Fill"),
                StyleEntryMeta("roads-casing:Federal", "Federal Casing"),
                StyleEntryMeta("roads-line:State", "State Fill"),
                StyleEntryMeta("roads-casing:State", "State Casing")
            ),
            "roads-labels" to listOf(
                StyleEntryMeta("roads-labels:Interstate", "Interstate"),
                StyleEntryMeta("roads-labels:Federal", "Federal"),
                StyleEntryMeta("roads-labels:State", "State"),
                StyleEntryMeta("roads-labels:halo", "Halo")
            ),
            "statenames-points" to listOf(
                StyleEntryMeta("statenames-points:text", "Text"),
                StyleEntryMeta("statenames-points:halo", "Halo")
            ),
            "cities-labels" to listOf(
                StyleEntryMeta("cities-labels:text", "Text"),
                StyleEntryMeta("cities-labels:halo", "Halo")
            )
        )

        val LIGHT_LAYER_COLORS: Map<String, LayerColorConfig> = mapOf(
            "bg" to LayerColorConfig("#55759A", 1.0f),
            "states-fill" to LayerColorConfig("#FFF8EA", 1.0f),
            "regions-fill:Plain" to LayerColorConfig("#B7C19A", 0.90f),
            "regions-fill:Tundra" to LayerColorConfig("#DDDDDD", 0.75f),
            "regions-fill:Basin" to LayerColorConfig("#CDDFA5", 0.85f),
            "regions-fill:Plateau" to LayerColorConfig("#D8BF97", 0.90f),
            "regions-fill:Desert" to LayerColorConfig("#B2A27C", 0.75f),
            "regions-fill:Foothills" to LayerColorConfig("#D2C4AC", 0.90f),
            "regions-fill:Range/mtn" to LayerColorConfig("#A59986", 0.90f),
            "regions-fill:Valley" to LayerColorConfig("#D7DEB1", 0.90f),
            "regions-fill:Delta" to LayerColorConfig("#C9D9C0", 0.90f),
            "regions-fill:Gorge" to LayerColorConfig("#BDB28E", 0.90f),
            "urban-fill" to LayerColorConfig("#9E9E9E", 1.0f),
            "cities-fill" to LayerColorConfig("#E8E8E8", 0.50f),
            "lakes-fill" to LayerColorConfig("#98B2D9", 1.0f),
            "rivers-line" to LayerColorConfig("#98B2D9", 1.0f),
            "counties-line" to LayerColorConfig("#947494", 1.0f),
            "cities-line" to LayerColorConfig("#C0C0C0", 1.0f),
            "states-line" to LayerColorConfig("#4C3C36", 0.20f),
            "roads-line:Interstate" to LayerColorConfig("#D89F9F", 1.0f),
            "roads-casing:Interstate" to LayerColorConfig("#54504C", 1.0f),
            "roads-line:Federal" to LayerColorConfig("#E6B17D", 1.0f),
            "roads-casing:Federal" to LayerColorConfig("#746654", 1.0f),
            "roads-line:State" to LayerColorConfig("#F2EEC1", 1.0f),
            "roads-casing:State" to LayerColorConfig("#7F7B75", 1.0f),
            "roads-labels:Interstate" to LayerColorConfig("#AE2A2A", 1.0f),
            "roads-labels:Federal" to LayerColorConfig("#9C841A", 1.0f),
            "roads-labels:State" to LayerColorConfig("#8C7606", 1.0f),
            "roads-labels:halo" to LayerColorConfig("#FFFFFF", 1.0f),
            "statenames-points:text" to LayerColorConfig("#4A3B32", 1.0f),
            "statenames-points:halo" to LayerColorConfig("#FFFFFF", 1.0f),
            "cities-labels:text" to LayerColorConfig("#1A1A1A", 1.0f),
            "cities-labels:halo" to LayerColorConfig("#FFFFFF", 1.0f)
        )

        val DARK_LAYER_COLORS: Map<String, LayerColorConfig> = mapOf(
            "bg" to LayerColorConfig("#060D1D", 1.0f),
            "states-fill" to LayerColorConfig("#1C2128", 1.0f),
            "regions-fill:Plain" to LayerColorConfig("#202723", 0.90f),
            "regions-fill:Tundra" to LayerColorConfig("#282E35", 0.75f),
            "regions-fill:Basin" to LayerColorConfig("#232924", 0.85f),
            "regions-fill:Plateau" to LayerColorConfig("#2A2622", 0.90f),
            "regions-fill:Desert" to LayerColorConfig("#2E2921", 0.75f),
            "regions-fill:Foothills" to LayerColorConfig("#292725", 0.90f),
            "regions-fill:Range/mtn" to LayerColorConfig("#33302D", 0.90f),
            "regions-fill:Valley" to LayerColorConfig("#222A25", 0.90f),
            "regions-fill:Delta" to LayerColorConfig("#1F2A28", 0.90f),
            "regions-fill:Gorge" to LayerColorConfig("#3B352E", 0.90f),
            "urban-fill" to LayerColorConfig("#2E333B", 1.0f),
            "cities-fill" to LayerColorConfig("#FFE100", 0.10f),
            "lakes-fill" to LayerColorConfig("#14253D", 1.0f),
            "rivers-line" to LayerColorConfig("#1D3554", 1.0f),
            "counties-line" to LayerColorConfig("#4A3F52", 0.80f),
            "cities-line" to LayerColorConfig("#434A54", 0.75f),
            "states-line" to LayerColorConfig("#000000", 0.45f),
            "roads-line:Interstate" to LayerColorConfig("#451E1E", 1.0f),
            "roads-casing:Interstate" to LayerColorConfig("#0F1115", 1.0f),
            "roads-line:Federal" to LayerColorConfig("#57311A", 1.0f),
            "roads-casing:Federal" to LayerColorConfig("#0F1115", 1.0f),
            "roads-line:State" to LayerColorConfig("#4D4D46", 1.0f),
            "roads-casing:State" to LayerColorConfig("#111419", 1.0f),
            "roads-labels:Interstate" to LayerColorConfig("#A84343", 1.0f),
            "roads-labels:Federal" to LayerColorConfig("#9E5635", 1.0f),
            "roads-labels:State" to LayerColorConfig("#8F8C72", 1.0f),
            "roads-labels:halo" to LayerColorConfig("#12161C", 1.0f),
            "statenames-points:text" to LayerColorConfig("#C9D1D9", 1.0f),
            "statenames-points:halo" to LayerColorConfig("#12161C", 1.0f),
            "cities-labels:text" to LayerColorConfig("#E2E8F0", 1.0f),
            "cities-labels:halo" to LayerColorConfig("#12161C", 1.0f)
        )

        val SATELLITE_LAYER_COLORS: Map<String, LayerColorConfig> = mapOf(
            "bg" to LayerColorConfig("#273860", 1.0f),
            "states-fill" to LayerColorConfig("#1C2128", 1.0f),
            "regions-fill:Plain" to LayerColorConfig("#202723", 0.90f),
            "regions-fill:Tundra" to LayerColorConfig("#282E35", 0.75f),
            "regions-fill:Basin" to LayerColorConfig("#232924", 0.85f),
            "regions-fill:Plateau" to LayerColorConfig("#2A2622", 0.90f),
            "regions-fill:Desert" to LayerColorConfig("#2E2921", 0.75f),
            "regions-fill:Foothills" to LayerColorConfig("#292725", 0.90f),
            "regions-fill:Range/mtn" to LayerColorConfig("#33302D", 0.90f),
            "regions-fill:Valley" to LayerColorConfig("#222A25", 0.90f),
            "regions-fill:Delta" to LayerColorConfig("#1F2A28", 0.90f),
            "regions-fill:Gorge" to LayerColorConfig("#3B352E", 0.90f),
            "urban-fill" to LayerColorConfig("#2E333B", 1.0f),
            "cities-fill" to LayerColorConfig("#363C45", 0.45f),
            "lakes-fill" to LayerColorConfig("#14253D", 1.0f),
            "rivers-line" to LayerColorConfig("#0048A5", 0.59f),
            "counties-line" to LayerColorConfig("#A8BEFF", 0.60f),
            "cities-line" to LayerColorConfig("#FFED00", 0.51f),
            "states-line" to LayerColorConfig("#000000", 0.35f),
            "roads-line:Interstate" to LayerColorConfig("#9C4242", 1.0f),
            "roads-casing:Interstate" to LayerColorConfig("#1A1A1A", 0.90f),
            "roads-line:Federal" to LayerColorConfig("#91561F", 1.0f),
            "roads-casing:Federal" to LayerColorConfig("#1A1A1A", 0.85f),
            "roads-line:State" to LayerColorConfig("#828282", 1.0f),
            "roads-casing:State" to LayerColorConfig("#000000", 0.80f),
            "roads-labels:Interstate" to LayerColorConfig("#FF8B8B", 1.0f),
            "roads-labels:Federal" to LayerColorConfig("#FFA44E", 1.0f),
            "roads-labels:State" to LayerColorConfig("#FFFFFF", 1.0f),
            "roads-labels:halo" to LayerColorConfig("#000000", 1.0f),
            "statenames-points:text" to LayerColorConfig("#FFFFFF", 0.90f),
            "statenames-points:halo" to LayerColorConfig("#000000", 0.90f),
            "cities-labels:text" to LayerColorConfig("#FFFFFF", 1.0f),
            "cities-labels:halo" to LayerColorConfig("#000000", 1.0f)
        )

        fun defaultColorsFor(theme: MapTheme): Map<String, LayerColorConfig> = when (theme) {
            MapTheme.LIGHT -> LIGHT_LAYER_COLORS
            MapTheme.DARK -> DARK_LAYER_COLORS
            MapTheme.SATELLITE -> SATELLITE_LAYER_COLORS
        }

        fun defaultColorFor(theme: MapTheme, key: String): LayerColorConfig =
            defaultColorsFor(theme).getValue(key)

        fun findStyleEntry(key: String): Pair<String, StyleEntryMeta>? {
            LAYER_STYLE_DEFINITIONS.forEach { (layerId, entries) ->
                entries.firstOrNull { it.key == key }?.let { return layerId to it }
            }
            return null
        }

        val LAYER_LABEL_SIZE_DEFINITIONS: Map<String, List<LabelSizeEntryMeta>> = linkedMapOf(
            "roads-labels" to listOf(
                LabelSizeEntryMeta("roads-labels:Interstate", "Interstate Size", min = 6f, max = 24f, step = 0.5f),
                LabelSizeEntryMeta("roads-labels:Federal", "Federal Size", min = 6f, max = 24f, step = 0.5f),
                LabelSizeEntryMeta("roads-labels:State", "State Size", min = 6f, max = 24f, step = 0.5f),
                LabelSizeEntryMeta("roads-labels:halo", "Halo Width", min = 0f, max = 6f, step = 0.5f)
            ),
            "statenames-points" to listOf(
                LabelSizeEntryMeta("statenames-points:text", "Text Size", min = 8f, max = 32f, step = 0.5f),
                LabelSizeEntryMeta("statenames-points:halo", "Halo Width", min = 0f, max = 6f, step = 0.5f)
            ),
            "cities-labels" to listOf(
                LabelSizeEntryMeta("cities-labels:t1", "T1 (>=500k) Size", min = 6f, max = 28f, step = 0.5f),
                LabelSizeEntryMeta("cities-labels:t2", "T2 (100k+) Size", min = 6f, max = 28f, step = 0.5f),
                LabelSizeEntryMeta("cities-labels:t3", "T3 (25k+) Size", min = 6f, max = 28f, step = 0.5f),
                LabelSizeEntryMeta("cities-labels:t4", "T4 (5k+) Size", min = 6f, max = 28f, step = 0.5f),
                LabelSizeEntryMeta("cities-labels:t5", "T5 (<5k) Size", min = 6f, max = 28f, step = 0.5f),
                LabelSizeEntryMeta("cities-labels:halo", "Halo Width", min = 0f, max = 6f, step = 0.5f)
            )
        )

        val DEFAULT_LABEL_SIZES: Map<String, Float> = mapOf(
            "roads-labels:Interstate" to 12f,
            "roads-labels:Federal" to 11f,
            "roads-labels:State" to 10f,
            "roads-labels:halo" to 1.5f,
            "statenames-points:text" to 14f,
            "statenames-points:halo" to 2f,
            "cities-labels:t1" to 14f,
            "cities-labels:t2" to 13f,
            "cities-labels:t3" to 12f,
            "cities-labels:t4" to 11f,
            "cities-labels:t5" to 10f,
            "cities-labels:halo" to 1.5f
        )

        fun defaultLabelSizeFor(key: String): Float =
            DEFAULT_LABEL_SIZES.getValue(key)

        fun findLabelSizeEntry(key: String): Pair<String, LabelSizeEntryMeta>? {
            LAYER_LABEL_SIZE_DEFINITIONS.forEach { (layerId, entries) ->
                entries.firstOrNull { it.key == key }?.let { return layerId to it }
            }
            return null
        }
    }
}