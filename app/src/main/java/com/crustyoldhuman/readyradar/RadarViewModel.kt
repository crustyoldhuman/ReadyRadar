// Copyright (C) 2026 <Kevin Stanislawski>
// SPDX-License-Identifier: GPL-3.0-only
package com.crustyoldhuman.readyradar

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.util.LruCache
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.crustyoldhuman.readyradar.radar.NexradColorLut
import com.crustyoldhuman.readyradar.radar.NexradLevel3Decoder
import com.crustyoldhuman.readyradar.radar.NexradProduct
import com.crustyoldhuman.readyradar.radar.NexradS3Client
import com.crustyoldhuman.readyradar.radar.NexradStation
import com.crustyoldhuman.readyradar.radar.NexradStationRegistry
import com.crustyoldhuman.readyradar.radar.OpenGeoWmsClient
import com.crustyoldhuman.readyradar.radar.PolarBitmapRadarRenderer
import com.crustyoldhuman.readyradar.radar.RadarRegion
import com.crustyoldhuman.readyradar.radar.RadarRegionalTile
import com.crustyoldhuman.readyradar.radar.RadarRenderer
import com.crustyoldhuman.readyradar.radar.RenderedRadarFrame
import com.crustyoldhuman.readyradar.radar.WindGridData
import com.crustyoldhuman.readyradar.radar.WindVectorClient
import com.crustyoldhuman.readyradar.radar.WindViewportBounds
import com.crustyoldhuman.readyradar.radar.WmsTimeSlot
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

enum class RadarMosaicProduct(
    val id: String,
    val shortLabel: String,
    val cadenceMinutes: Int,
    val lagBufferMinutes: Int,
    val isLiveSingleFrame: Boolean,
    val supportsForecast: Boolean,
    val liveIemLayer: String?
) {
    IEM_N0Q(
        id = "qcd",
        shortLabel = "Precipitation",
        cadenceMinutes = 5,
        lagBufferMinutes = 5,
        isLiveSingleFrame = false,
        supportsForecast = true,
        liveIemLayer = null
    ),
    IEM_MRMS(
        id = "mrms",
        shortLabel = "Live Frame",
        cadenceMinutes = 2,
        lagBufferMinutes = 2,
        isLiveSingleFrame = true,
        supportsForecast = false,
        liveIemLayer = "q2-hsr-900913"
    )
}

enum class RadarLoopMode(val twoLineLabel: String) {
    PAST("Loop\nPast"),
    FUTURE("Loop\nFuture"),
    ALL("Loop\nAll");

    fun next(): RadarLoopMode = when (this) {
        PAST -> FUTURE
        FUTURE -> ALL
        ALL -> PAST
    }
}

data class RadarFrame(
    val timestampMs: Long,
    val timestampKey: String,
    val regionalTiles: List<RadarRegionalTile>,
    val isForecast: Boolean = false
)

data class RadarUiState(
    val product: RadarMosaicProduct = RadarMosaicProduct.IEM_N0Q,
    val tier2Product: NexradProduct = NexradProduct.N0B,
    val loopMode: RadarLoopMode = RadarLoopMode.ALL,
    val pastFrameCount: Int = RadarViewModel.DEFAULT_PAST_FRAME_COUNT,
    val futureFrameCount: Int = RadarViewModel.DEFAULT_FUTURE_FRAME_COUNT,
    val frames: List<RadarFrame> = emptyList(),
    val forecastFrames: List<RadarFrame> = emptyList(),
    val windPastTimestamps: List<Long> = emptyList(),
    val activeStation: NexradStation? = null,
    val tier2Frames: List<RenderedRadarFrame> = emptyList(),
    val windGeoJson: String? = null,
    val isTier2ZoomBand: Boolean = false,
    val currentTimeMs: Long = 0L,
    val isPlaying: Boolean = false,
    val isNetworkLoading: Boolean = false,
    val isTier2Loading: Boolean = false,
    val isLoading: Boolean = false,
    val stationCount: Int = 0,
    val liveNextFrameCountdownSec: Int? = null
) {

    val hasWindVectors: Boolean
        get() = tier2Product == NexradProduct.N0G && !windGeoJson.isNullOrEmpty()

    val hasTier2Frames: Boolean
        get() = tier2Product != NexradProduct.N0G && activeStation != null && tier2Frames.isNotEmpty()

    val isTier2Primary: Boolean
        get() = isTier2ZoomBand && hasTier2Frames

    private val activeModelSupportsForecast: Boolean
        get() = when {
            isTier2ZoomBand && tier2Product == NexradProduct.N0G -> tier2Product.supportsForecast
            isTier2Primary -> tier2Product.supportsForecast
            isTier2ZoomBand && tier2Product == NexradProduct.N0C -> false
            else -> product.supportsForecast
        }

    private val historicalTimelineTimestamps: List<Long>
        get() = when {
            isTier2Primary -> tier2Frames.map { it.timestampMs }
            isTier2ZoomBand && tier2Product == NexradProduct.N0G && product.isLiveSingleFrame -> windPastTimestamps
            else -> frames.map { it.timestampMs }
        }

    private val activeForecastTimestamps: List<Long>
        get() {
            if (!activeModelSupportsForecast || forecastFrames.isEmpty()) return emptyList()
            val lastHistMs = historicalTimelineTimestamps.lastOrNull() ?: Long.MIN_VALUE
            return forecastFrames.asSequence()
                .filter { it.timestampMs > lastHistMs }
                .map { it.timestampMs }
                .toList()
        }

    val historicalFrameCount: Int
        get() {
            val hist = historicalTimelineTimestamps
            val future = activeForecastTimestamps
            if (future.isEmpty()) return hist.size
            return when (loopMode) {
                RadarLoopMode.PAST -> hist.size
                RadarLoopMode.FUTURE -> 0
                RadarLoopMode.ALL -> hist.size
            }
        }

    val hasForecastFrames: Boolean
        get() = activeForecastTimestamps.isNotEmpty()

    val timelineTimestamps: List<Long>
        get() {
            val hist = historicalTimelineTimestamps
            val future = activeForecastTimestamps
            if (future.isEmpty()) return hist
            return when (loopMode) {
                RadarLoopMode.PAST -> hist
                RadarLoopMode.FUTURE -> future
                RadarLoopMode.ALL -> hist + future
            }
        }

    val activeFrameIndex: Int
        get() {
            val timeline = timelineTimestamps
            if (timeline.isEmpty()) return 0
            val idx = timeline.indexOfLast { it <= currentTimeMs }
            return if (idx >= 0) idx else 0
        }

    val isActiveFrameForecast: Boolean
        get() {
            if (!hasForecastFrames) return false
            val timeline = timelineTimestamps
            return timeline.isNotEmpty() && activeFrameIndex >= historicalFrameCount
        }

    val activeLoopRange: IntRange
        get() {
            val total = timelineTimestamps.size
            return if (total <= 0) IntRange.EMPTY else 0 until total
        }

    val tier1LayerFrames: List<RadarFrame>
        get() {
            val includeForecast = when {
                isTier2ZoomBand && tier2Product == NexradProduct.N0C -> false
                isTier2ZoomBand && tier2Product == NexradProduct.N0B -> true
                else -> product.supportsForecast
            }
            if (!includeForecast || forecastFrames.isEmpty()) return frames
            val lastHistMs = frames.lastOrNull()?.timestampMs ?: Long.MIN_VALUE
            val validForecast = forecastFrames.filter { it.timestampMs > lastHistMs }
            return if (validForecast.isEmpty()) frames else frames + validForecast
        }

    val activeFrame: RadarFrame?
        get() {
            val available = tier1LayerFrames
            if (available.isEmpty()) return null
            return available.lastOrNull { it.timestampMs <= currentTimeMs } ?: available.first()
        }

    val activeTier2Frame: RenderedRadarFrame?
        get() {
            if (tier2Frames.isEmpty()) return null
            return tier2Frames.lastOrNull { it.timestampMs <= currentTimeMs } ?: tier2Frames.first()
        }

    val activeDisplayTimestampMs: Long?
        get() = timelineTimestamps.getOrNull(activeFrameIndex)
}

class RadarViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("radar_prefs", Context.MODE_PRIVATE)

    private val initialProduct = RadarMosaicProduct.IEM_N0Q
    private val initialTier2Product = runCatching {
        NexradProduct.valueOf(
            prefs.getString(KEY_TIER2_PRODUCT, NexradProduct.N0B.name) ?: NexradProduct.N0B.name
        )
    }.getOrDefault(NexradProduct.N0B)
    private val initialLoopMode = runCatching {
        RadarLoopMode.valueOf(
            prefs.getString(KEY_LOOP_MODE, RadarLoopMode.ALL.name) ?: RadarLoopMode.ALL.name
        )
    }.getOrDefault(RadarLoopMode.ALL)
    private val initialPastFrameCount = prefs
        .getInt(KEY_PAST_FRAME_COUNT, DEFAULT_PAST_FRAME_COUNT)
        .coerceIn(MIN_PAST_FRAME_COUNT, MAX_PAST_FRAME_COUNT)
    private val initialFutureFrameCount = prefs
        .getInt(KEY_FUTURE_FRAME_COUNT, DEFAULT_FUTURE_FRAME_COUNT)
        .coerceIn(MIN_FUTURE_FRAME_COUNT, MAX_FUTURE_FRAME_COUNT)
    private val initialNow = Instant.now()
    private val initialFrames = buildTier1Frames(
        product = initialProduct,
        frameCount = initialPastFrameCount,
        nowUtc = initialNow
    )
    private val initialWindPastTimestamps = buildWindPastTimestamps(
        frameCount = initialPastFrameCount,
        nowUtc = initialNow
    )
    private val initialForecastFrames = buildForecastFrames(
        frameCount = initialFutureFrameCount,
        nowUtc = initialNow,
        hrrrInitEpochMs = OpenGeoWmsClient.fallbackHrrrInitEpochMs(initialNow)
    )
    private val initialStartMs = if (initialLoopMode == RadarLoopMode.FUTURE && initialForecastFrames.isNotEmpty()) {
        initialForecastFrames.first().timestampMs
    } else {
        initialFrames.lastOrNull()?.timestampMs ?: 0L
    }
    private val initialAutoPlay = (initialFrames.size + initialForecastFrames.size) >= 2

    private val _uiState = MutableStateFlow(
        RadarUiState(
            product = initialProduct,
            tier2Product = initialTier2Product,
            loopMode = initialLoopMode,
            pastFrameCount = initialPastFrameCount,
            futureFrameCount = initialFutureFrameCount,
            frames = initialFrames,
            forecastFrames = initialForecastFrames,
            windPastTimestamps = initialWindPastTimestamps,
            currentTimeMs = initialStartMs,
            isPlaying = initialAutoPlay
        )
    )
    val uiState = _uiState.asStateFlow()

    private val s3Client = NexradS3Client(
        httpClient = RadarHttpClient.get(application),
        cacheDir = File(application.cacheDir, TIER2_CACHE_DIR_NAME)
    )
    private val openGeoClient = OpenGeoWmsClient(RadarHttpClient.get(application))
    private val windClient = WindVectorClient(RadarHttpClient.get(application))
    private val radarRenderer: RadarRenderer = PolarBitmapRadarRenderer()
    private val renderConcurrency = Semaphore(TIER2_RENDER_CONCURRENCY)
    private val renderedFrameCache: LruCache<String, RenderedRadarFrame> = run {
        val maxHeapKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
        val budgetKb = (maxHeapKb / 4).coerceIn(MIN_RENDER_CACHE_KB, MAX_RENDER_CACHE_KB)
        object : LruCache<String, RenderedRadarFrame>(budgetKb) {
            override fun sizeOf(key: String, value: RenderedRadarFrame): Int {
                return (value.bitmap.allocationByteCount / 1024).coerceAtLeast(1)
            }
        }
    }

    private var playbackJob: Job? = null
    private var liveCountdownJob: Job? = null
    private var openGeoCapabilitiesJob: Job? = null
    private var cameraIdleJob: Job? = null
    private var tier2FetchJob: Job? = null
    private var windFetchJob: Job? = null
    private var backgroundPrefetchJob: Job? = null
    private var userPaused: Boolean = false
    private var prevCameraLat: Double? = null
    private var prevCameraLon: Double? = null
    private var lastCameraLat: Double = 39.8283
    private var lastCameraLon: Double = -98.5795
    private var lastCameraZoom: Float = 4.5f
    private var lastViewportBounds: WindViewportBounds? = null

    @Volatile
    private var activeWindGrid: WindGridData? = null

    @Volatile
    private var conusAvailableTimes: List<WmsTimeSlot> = emptyList()

    @Volatile
    private var alaskaAvailableTimes: List<WmsTimeSlot> = emptyList()

    @Volatile
    private var hawaiiAvailableTimes: List<WmsTimeSlot> = emptyList()

    @Volatile
    private var hrrrInitEpochMs: Long? = null

    @Volatile
    var stations: List<NexradStation> = emptyList()
        private set

    init {
        observeRadarNetworkLoading()
        observeLoadingIndicator()
        loadStationRegistry()
        refreshOpenGeoTimes()
        startAutoRefreshLoop()
        syncLiveCountdownLoop()
        if (initialAutoPlay) {
            startPlaybackLoop()
        }
    }

    private fun refreshOpenGeoTimes() {
        openGeoCapabilitiesJob?.cancel()
        openGeoCapabilitiesJob = viewModelScope.launch {
            val (conusTimes, akTimes, hiTimes, hrrrInit) = coroutineScope {
                val conusDeferred = async { openGeoClient.fetchAvailableTimes(RadarRegion.CONUS) }
                val akDeferred = async { openGeoClient.fetchAvailableTimes(RadarRegion.ALASKA) }
                val hiDeferred = async { openGeoClient.fetchAvailableTimes(RadarRegion.HAWAII) }
                val hrrrDeferred = async { openGeoClient.fetchLatestHrrrInitEpochMs() }
                Quad(conusDeferred.await(), akDeferred.await(), hiDeferred.await(), hrrrDeferred.await())
            }
            if (conusTimes.isNotEmpty()) conusAvailableTimes = conusTimes
            if (akTimes.isNotEmpty()) alaskaAvailableTimes = akTimes
            if (hiTimes.isNotEmpty()) hawaiiAvailableTimes = hiTimes
            val hrrrChanged = hrrrInit != null && hrrrInit != hrrrInitEpochMs
            if (hrrrInit != null) hrrrInitEpochMs = hrrrInit

            if (hrrrChanged ||
                (!_uiState.value.product.isLiveSingleFrame &&
                        (conusTimes.isNotEmpty() || akTimes.isNotEmpty() || hiTimes.isNotEmpty()))
            ) {
                applyTier1Frames(forceLatest = false, allowSameSlotUpdate = true)
            }
        }
    }

    private fun observeRadarNetworkLoading() {
        viewModelScope.launch {
            RadarHttpClient.isNetworkLoading.collect { loading ->
                _uiState.update { state ->
                    if (state.isNetworkLoading == loading) state else state.copy(isNetworkLoading = loading)
                }
            }
        }
    }

    private fun observeLoadingIndicator() {
        viewModelScope.launch {
            _uiState
                .map { it.isNetworkLoading || it.isTier2Loading }
                .distinctUntilChanged()
                .collectLatest { rawLoading ->
                    if (rawLoading) {
                        _uiState.update { state ->
                            if (state.isLoading) state else state.copy(isLoading = true)
                        }
                    } else {
                        delay(LOADING_SETTLE_DELAY)
                        _uiState.update { state ->
                            if (!state.isLoading) state else state.copy(isLoading = false)
                        }
                    }
                }
        }
    }

    private fun loadStationRegistry() {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val loaded = NexradStationRegistry.loadOrFetch(app, RadarHttpClient.get(app))
            stations = loaded
            _uiState.update { it.copy(stationCount = loaded.size) }
            if (loaded.isNotEmpty() && lastCameraZoom >= TIER2_PREWARM_ZOOM) {
                evaluateTier2ForViewport(lastCameraLat, lastCameraLon, lastCameraZoom)
            }
        }
    }

    private fun startAutoRefreshLoop() {
        viewModelScope.launch {
            while (isActive) {
                delay(AUTO_REFRESH_INTERVAL)
                refreshFrames(forceLatest = false)
                val state = _uiState.value
                if (lastCameraZoom >= TIER2_PREFETCH_ZOOM) {
                    if (state.tier2Product == NexradProduct.N0G) {
                        val grid = activeWindGrid
                        val stale = grid == null || (System.currentTimeMillis() - grid.fetchedAtMs) >= WIND_REFRESH_INTERVAL_MS
                        if (stale) {
                            loadWindGridForViewport(force = true)
                        } else if (backgroundPrefetchJob?.isActive != true) {
                            scheduleLocalBackgroundPrefetch(
                                activeStation = null,
                                activeProduct = NexradProduct.N0G,
                                forceRefreshSiblings = true
                            )
                        }
                    } else {
                        val station = state.activeStation
                        if (station != null) {
                            loadTier2Station(station, state.tier2Product, incremental = true, forceRefresh = true)
                        }
                    }
                }
            }
        }
    }

    fun onLocalZoomRequested(
        centerLat: Double,
        centerLon: Double,
        targetZoom: Float = TIER2_LOCAL_TARGET_ZOOM
    ) {
        val effectiveZoom = targetZoom.coerceAtLeast(TIER2_TIMELINE_ZOOM)
        val projectedBounds = projectBoundsForCamera(centerLat, centerLon, effectiveZoom)
        if (abs(centerLat - lastCameraLat) > 0.01 || abs(centerLon - lastCameraLon) > 0.01) {
            prevCameraLat = lastCameraLat
            prevCameraLon = lastCameraLon
        }
        lastCameraLat = centerLat
        lastCameraLon = centerLon
        cameraIdleJob?.cancel()
        backgroundPrefetchJob?.cancel()

        val currentState = _uiState.value
        if (currentState.tier2Product == NexradProduct.N0G) {
            loadWindGridForViewport(
                force = false,
                overrideBounds = projectedBounds,
                overrideZoom = effectiveZoom
            )
            return
        }

        val stationList = stations
        if (stationList.isEmpty()) return
        val selected = NexradStationRegistry.selectActiveStation(
            centerLat = centerLat,
            centerLon = centerLon,
            stations = stationList,
            currentStation = currentState.activeStation
        ) ?: return

        val stationChanged = currentState.activeStation?.icao != selected.icao
        if (stationChanged || (currentState.tier2Frames.isEmpty() && !currentState.isTier2Loading)) {
            loadTier2Station(selected, currentState.tier2Product, incremental = !stationChanged)
        }
    }

    fun onTrimMemory(level: Int) {
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> renderedFrameCache.evictAll()
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                renderedFrameCache.trimToSize(renderedFrameCache.maxSize() / 2)
            }
        }
    }

    fun onCameraIdle(
        centerLat: Double,
        centerLon: Double,
        zoom: Float,
        southLat: Double? = null,
        westLon: Double? = null,
        northLat: Double? = null,
        eastLon: Double? = null
    ) {
        if (abs(centerLat - lastCameraLat) > 0.01 || abs(centerLon - lastCameraLon) > 0.01) {
            prevCameraLat = lastCameraLat
            prevCameraLon = lastCameraLon
        }
        lastCameraLat = centerLat
        lastCameraLon = centerLon
        lastCameraZoom = zoom
        if (southLat != null && westLon != null && northLat != null && eastLon != null &&
            northLat > southLat && eastLon > westLon
        ) {
            lastViewportBounds = WindViewportBounds(southLat, westLon, northLat, eastLon)
        }

        val isZoomBand = zoom >= TIER2_TIMELINE_ZOOM
        val prevZoomBand = _uiState.value.isTier2ZoomBand
        if (prevZoomBand != isZoomBand) {
            _uiState.update { state ->
                val updated = state.copy(isTier2ZoomBand = isZoomBand)
                val nextTime = clampTimeToTimeline(updated, updated.currentTimeMs)
                updated.copy(
                    currentTimeMs = nextTime,
                    windGeoJson = computeWindGeoJson(updated.tier2Product, nextTime)
                )
            }
            syncAutoPlaybackState()
        }

        backgroundPrefetchJob?.cancel()
        cameraIdleJob?.cancel()
        cameraIdleJob = viewModelScope.launch {
            delay(CAMERA_IDLE_DEBOUNCE)
            evaluateTier2ForViewport(centerLat, centerLon, zoom)
        }
    }

    private fun evaluateTier2ForViewport(centerLat: Double, centerLon: Double, zoom: Float) {
        if (zoom < TIER2_UNLOAD_ZOOM) {
            clearTier2State(keepWindCache = zoom >= TIER2_PREWARM_ZOOM)
            if (zoom >= TIER2_PREWARM_ZOOM) {
                schedulePrewarmForCamera(centerLat, centerLon)
            }
            return
        }
        if (zoom < TIER2_PREFETCH_ZOOM) {
            val state = _uiState.value
            val nearest = NexradStationRegistry.selectActiveStation(
                centerLat = centerLat,
                centerLon = centerLon,
                stations = stations,
                currentStation = state.activeStation
            )
            val stationDrifted = nearest != null && nearest.icao != state.activeStation?.icao
            if ((state.tier2Frames.isEmpty() && state.windGeoJson == null && !state.isTier2Loading) || stationDrifted) {
                schedulePrewarmForCamera(centerLat, centerLon)
            }
            return
        }

        val currentState = _uiState.value
        if (currentState.tier2Product == NexradProduct.N0G) {
            tier2FetchJob?.cancel()
            tier2FetchJob = null
            if (currentState.activeStation != null || currentState.tier2Frames.isNotEmpty()) {
                _uiState.update { it.copy(activeStation = null, tier2Frames = emptyList()) }
            }
            loadWindGridForViewport(force = false)
            return
        }

        val stationList = stations
        if (stationList.isEmpty()) return

        val selected = NexradStationRegistry.selectActiveStation(
            centerLat = centerLat,
            centerLon = centerLon,
            stations = stationList,
            currentStation = currentState.activeStation
        )

        if (selected == null) {
            clearTier2State(keepWindCache = false)
            return
        }

        val stationChanged = currentState.activeStation?.icao != selected.icao
        if (stationChanged || (currentState.tier2Frames.isEmpty() && !currentState.isTier2Loading)) {
            loadTier2Station(selected, currentState.tier2Product, incremental = !stationChanged)
        } else if (!currentState.isTier2Loading) {
            scheduleLocalBackgroundPrefetch(selected, currentState.tier2Product)
        }
    }

    private fun clearTier2State(keepWindCache: Boolean = false) {
        tier2FetchJob?.cancel()
        tier2FetchJob = null
        windFetchJob?.cancel()
        windFetchJob = null
        backgroundPrefetchJob?.cancel()
        backgroundPrefetchJob = null
        if (!keepWindCache) {
            activeWindGrid = null
        }
        val state = _uiState.value
        if (state.activeStation == null &&
            state.tier2Frames.isEmpty() &&
            state.windGeoJson == null &&
            !state.isTier2Loading
        ) return
        _uiState.update { current ->
            val cleared = current.copy(
                activeStation = null,
                tier2Frames = emptyList(),
                windGeoJson = null,
                isTier2Loading = false
            )
            val fallbackTime = clampTimeToTimeline(cleared, current.currentTimeMs)
            cleared.copy(currentTimeMs = fallbackTime)
        }
        syncAutoPlaybackState()
    }

    private fun loadWindGridForViewport(
        force: Boolean,
        overrideBounds: WindViewportBounds? = null,
        overrideZoom: Float? = null
    ) {
        val targetZoom = overrideZoom ?: lastCameraZoom
        val bounds = overrideBounds ?: lastViewportBounds ?: projectBoundsForCamera(lastCameraLat, lastCameraLon, targetZoom)
        val existing = activeWindGrid
        val ageMs = if (existing != null) System.currentTimeMillis() - existing.fetchedAtMs else Long.MAX_VALUE
        val coversViewport = existing != null &&
                ageMs < WIND_REFRESH_INTERVAL_MS &&
                existing.bounds.contains(bounds)
        val zoomMatches = existing != null && abs(existing.zoom - targetZoom) < WIND_ZOOM_REFETCH_DELTA

        if (!force && coversViewport && zoomMatches) {
            val geoJson = existing.toGeoJson(_uiState.value.currentTimeMs)
            _uiState.update { state ->
                if (state.tier2Product != NexradProduct.N0G) state
                else state.copy(windGeoJson = geoJson, isTier2Loading = false)
            }
            scheduleLocalBackgroundPrefetch(activeStation = null, activeProduct = NexradProduct.N0G)
            return
        }

        val silentDensityRefinement = !force && coversViewport
        windFetchJob?.cancel()
        backgroundPrefetchJob?.cancel()
        if (silentDensityRefinement) {
            val immediateGeoJson = existing.toGeoJson(_uiState.value.currentTimeMs)
            _uiState.update { state ->
                if (state.tier2Product != NexradProduct.N0G) state
                else state.copy(windGeoJson = immediateGeoJson, isTier2Loading = false)
            }
        } else {
            _uiState.update { state ->
                if (state.tier2Product != NexradProduct.N0G) state
                else state.copy(isTier2Loading = true)
            }
        }
        windFetchJob = viewModelScope.launch {
            try {
                val grid = windClient.fetchGrid(bounds, targetZoom, isPrefetch = silentDensityRefinement)
                if (_uiState.value.tier2Product != NexradProduct.N0G) return@launch
                activeWindGrid = grid
                val geoJson = grid.toGeoJson(_uiState.value.currentTimeMs)
                _uiState.update { state ->
                    if (state.tier2Product != NexradProduct.N0G) state
                    else state.copy(windGeoJson = geoJson, isTier2Loading = false)
                }
                scheduleLocalBackgroundPrefetch(activeStation = null, activeProduct = NexradProduct.N0G)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update { state ->
                    if (state.tier2Product != NexradProduct.N0G) state
                    else state.copy(isTier2Loading = false)
                }
            }
        }
    }

    private fun computeWindGeoJson(product: NexradProduct, timestampMs: Long): String? {
        if (product != NexradProduct.N0G) return null
        return activeWindGrid?.toGeoJson(timestampMs)
    }

    private fun projectBoundsForCamera(lat: Double, lon: Double, targetZoom: Float): WindViewportBounds {
        val refBounds = lastViewportBounds
        if (refBounds != null) {
            val refLatSpan = (refBounds.north - refBounds.south).coerceAtLeast(0.05)
            val refLonSpan = (refBounds.east - refBounds.west).coerceAtLeast(0.05)
            val zoomScale = 2.0.pow((lastCameraZoom - targetZoom).toDouble())
            val refCos = cos(Math.toRadians(lastCameraLat.coerceIn(-70.0, 70.0))).coerceAtLeast(0.25)
            val targetCos = cos(Math.toRadians(lat.coerceIn(-70.0, 70.0))).coerceAtLeast(0.25)
            val halfLat = (refLatSpan * zoomScale * (targetCos / refCos) * 0.5).coerceIn(0.12, 4.5)
            val halfLon = (refLonSpan * zoomScale * 0.5).coerceIn(0.12, 4.5)
            return WindViewportBounds(
                south = (lat - halfLat).coerceIn(18.0, 71.5),
                west = (lon - halfLon).coerceIn(-179.9, -65.0),
                north = (lat + halfLat).coerceIn(18.5, 72.0),
                east = (lon + halfLon).coerceIn(-179.5, -64.5)
            )
        }
        val halfSpanDeg = (180.0 / 2.0.pow(targetZoom.toDouble().coerceIn(4.0, 14.0))).coerceIn(0.15, 4.0)
        return WindViewportBounds(
            south = (lat - halfSpanDeg * 1.35).coerceIn(18.0, 71.5),
            west = (lon - halfSpanDeg).coerceIn(-179.9, -65.0),
            north = (lat + halfSpanDeg * 1.35).coerceIn(18.5, 72.0),
            east = (lon + halfSpanDeg).coerceIn(-179.5, -64.5)
        )
    }

    private fun loadTier2Station(
        station: NexradStation,
        product: NexradProduct,
        incremental: Boolean,
        forceRefresh: Boolean = false
    ) {
        tier2FetchJob?.cancel()
        backgroundPrefetchJob?.cancel()
        val existingByKey = if (incremental && _uiState.value.activeStation?.icao == station.icao) {
            _uiState.value.tier2Frames.associateBy { it.s3Key }
        } else {
            emptyMap()
        }

        val targetFrameCount = _uiState.value.pastFrameCount
        val lookbackHours = maxOf(2, (targetFrameCount / 4) + 1)

        val cachedKeys = if (!forceRefresh) {
            s3Client.peekCachedScanKeys(
                s3Id = station.s3Id,
                product = product,
                frameCount = targetFrameCount,
                maxHoursLookback = lookbackHours
            )
        } else {
            null
        }
        val cachedMaskKeys = if (!forceRefresh && cachedKeys != null && product == NexradProduct.N0C) {
            s3Client.peekCachedScanKeys(
                s3Id = station.s3Id,
                product = NexradProduct.N0B,
                frameCount = targetFrameCount + 2,
                maxHoursLookback = lookbackHours
            )
        } else {
            emptyList()
        }

        val initialCachedFrames = if (!cachedKeys.isNullOrEmpty() && (product != NexradProduct.N0C || cachedMaskKeys != null)) {
            val maskList = cachedMaskKeys.orEmpty()
            val maskKeyTimes = maskList.mapNotNull { key -> parseS3KeyTimestampMs(key)?.let { key to it } }
            cachedKeys.mapNotNull { key ->
                val maskKey = matchMaskKey(key, maskList, maskKeyTimes)
                existingByKey[key] ?: renderedFrameCache.get(renderCacheKey(key, maskKey))
            }.sortedBy { it.timestampMs }
        } else {
            emptyList()
        }

        val fullCacheHit = !cachedKeys.isNullOrEmpty() && initialCachedFrames.size == cachedKeys.size

        if (fullCacheHit) {
            _uiState.update { state ->
                if (state.tier2Product != product) state
                else state.copy(activeStation = station)
            }
            publishTier2Frames(station.icao, product, initialCachedFrames, stillLoading = false)
            scheduleLocalBackgroundPrefetch(station, product)
            return
        }

        if (initialCachedFrames.isNotEmpty()) {
            _uiState.update { state ->
                if (state.tier2Product != product) state
                else state.copy(activeStation = station)
            }
            publishTier2Frames(station.icao, product, initialCachedFrames, stillLoading = true)
        } else {
            _uiState.update { state ->
                state.copy(
                    activeStation = station,
                    tier2Frames = if (incremental && state.activeStation?.icao == station.icao) state.tier2Frames else emptyList(),
                    isTier2Loading = true
                )
            }
        }

        tier2FetchJob = viewModelScope.launch {
            try {
                val (keys, maskKeys) = coroutineScope {
                    val primaryDeferred = async {
                        s3Client.listLatestScanKeys(
                            s3Id = station.s3Id,
                            product = product,
                            frameCount = targetFrameCount,
                            maxHoursLookback = lookbackHours,
                            isPrefetch = false,
                            forceRefresh = forceRefresh
                        )
                    }
                    val maskDeferred = if (product == NexradProduct.N0C) {
                        async {
                            try {
                                s3Client.listLatestScanKeys(
                                    s3Id = station.s3Id,
                                    product = NexradProduct.N0B,
                                    frameCount = targetFrameCount + 2,
                                    maxHoursLookback = lookbackHours,
                                    isPrefetch = false,
                                    forceRefresh = forceRefresh
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                emptyList()
                            }
                        }
                    } else {
                        null
                    }
                    primaryDeferred.await() to (maskDeferred?.await() ?: emptyList())
                }

                if (keys.isEmpty()) {
                    _uiState.update { state ->
                        if (state.activeStation?.icao != station.icao || state.tier2Product != product) state
                        else state.copy(tier2Frames = emptyList(), isTier2Loading = false)
                    }
                    return@launch
                }

                val maskKeyTimes = maskKeys.mapNotNull { key ->
                    parseS3KeyTimestampMs(key)?.let { key to it }
                }

                val mergedByKey = HashMap<String, RenderedRadarFrame>(keys.size)
                for (key in keys) {
                    val maskKey = matchMaskKey(key, maskKeys, maskKeyTimes)
                    val cached = existingByKey[key] ?: renderedFrameCache.get(renderCacheKey(key, maskKey))
                    if (cached != null) {
                        mergedByKey[key] = cached
                    }
                }

                // Render newest scan first so the z7.4-z8.0 crossfade activates immediately
                val newestKey = keys.last()
                val newestMaskKey = matchMaskKey(newestKey, maskKeys, maskKeyTimes)
                val newestFrame = mergedByKey[newestKey]
                    ?: fetchAndRenderScan(newestKey, newestMaskKey, isPrefetch = false)
                if (newestFrame != null) {
                    mergedByKey[newestKey] = newestFrame
                    val seeded = mergedByKey.values.sortedBy { it.timestampMs }
                    publishTier2Frames(station.icao, product, seeded, stillLoading = keys.size > seeded.size)
                }

                val remainingKeys = keys.dropLast(1)
                    .asReversed()
                    .filter { it !in mergedByKey }
                    .sortedByDescending { s3Client.isCachedOnDisk(it) }
                if (remainingKeys.isNotEmpty()) {
                    val concurrency = Semaphore(TIER2_FETCH_CONCURRENCY)
                    val mergeMutex = Mutex()
                    var lastPublishedCount = mergedByKey.size
                    coroutineScope {
                        remainingKeys.map { key ->
                            async {
                                val frame = concurrency.withPermit {
                                    fetchAndRenderScan(
                                        s3Key = key,
                                        maskKey = matchMaskKey(key, maskKeys, maskKeyTimes),
                                        isPrefetch = false
                                    )
                                }
                                if (frame != null) {
                                    val progressiveSnapshot = mergeMutex.withLock {
                                        mergedByKey[frame.s3Key] = frame
                                        val count = mergedByKey.size
                                        val shouldPublish = count < keys.size && (
                                                (lastPublishedCount < 2 && count >= 2) ||
                                                        (count - lastPublishedCount >= TIER2_PROGRESSIVE_PUBLISH_STEP)
                                                )
                                        if (shouldPublish) {
                                            lastPublishedCount = count
                                            mergedByKey.values.sortedBy { it.timestampMs }
                                        } else {
                                            null
                                        }
                                    }
                                    if (progressiveSnapshot != null) {
                                        publishTier2Frames(station.icao, product, progressiveSnapshot, stillLoading = true)
                                    }
                                }
                            }
                        }.awaitAll()
                    }
                }

                val finalFrames = mergedByKey.values.sortedBy { it.timestampMs }
                publishTier2Frames(station.icao, product, finalFrames, stillLoading = false)
                scheduleLocalBackgroundPrefetch(station, product)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update { state ->
                    if (state.activeStation?.icao != station.icao || state.tier2Product != product) state
                    else state.copy(isTier2Loading = false)
                }
            }
        }
    }

    private fun computePrefetchRenderCount(
        activeProduct: NexradProduct,
        activeFrameCount: Int,
        targetFrameCount: Int,
        isNeighbor: Boolean
    ): Int {
        val maxCacheFrames = (renderedFrameCache.maxSize() / ESTIMATED_RENDERED_FRAME_KB).coerceAtLeast(1)
        if (isNeighbor) {
            return if (maxCacheFrames - activeFrameCount >= 2) 1 else 0
        }
        if (activeProduct == NexradProduct.N0G) {
            return ((maxCacheFrames - 1) / 2).coerceIn(MIN_SIBLING_PREFETCH_RENDER_COUNT, targetFrameCount)
        }
        val freeSlots = (maxCacheFrames - activeFrameCount - 1).coerceAtLeast(0)
        return freeSlots.coerceIn(MIN_SIBLING_PREFETCH_RENDER_COUNT, targetFrameCount)
    }

    private fun schedulePrewarmForCamera(centerLat: Double, centerLon: Double) {
        backgroundPrefetchJob?.cancel()
        val state = _uiState.value
        val targetProduct = state.tier2Product
        val targetFrameCount = state.pastFrameCount
        val projectedBounds = projectBoundsForCamera(centerLat, centerLon, TIER2_LOCAL_TARGET_ZOOM)
        val stationList = stations
        val currentStation = state.activeStation
        val maxCacheFrames = (renderedFrameCache.maxSize() / ESTIMATED_RENDERED_FRAME_KB).coerceAtLeast(1)
        val perProductRenderCount = (maxCacheFrames / 2).coerceIn(MIN_SIBLING_PREFETCH_RENDER_COUNT, targetFrameCount)

        backgroundPrefetchJob = viewModelScope.launch {
            delay(PREWARM_SETTLE_DELAY)
            yieldIfForegroundBusy()
            val station = NexradStationRegistry.selectActiveStation(
                centerLat = centerLat,
                centerLon = centerLon,
                stations = stationList,
                currentStation = currentStation
            )

            // Prioritize currently selected local product, then prewarm all remaining local view types
            when (targetProduct) {
                NexradProduct.N0G -> {
                    prefetchWindForBounds(projectedBounds, TIER2_LOCAL_TARGET_ZOOM)
                    yieldIfForegroundBusy()
                    if (station != null) {
                        prefetchStationProduct(
                            station = station,
                            product = NexradProduct.N0B,
                            diskScanCount = targetFrameCount,
                            renderCount = perProductRenderCount
                        )
                        yieldIfForegroundBusy()
                        prefetchStationProduct(
                            station = station,
                            product = NexradProduct.N0C,
                            diskScanCount = targetFrameCount,
                            renderCount = perProductRenderCount
                        )
                    }
                }
                NexradProduct.N0B -> {
                    if (station != null) {
                        prefetchStationProduct(
                            station = station,
                            product = NexradProduct.N0B,
                            diskScanCount = targetFrameCount,
                            renderCount = perProductRenderCount
                        )
                    }
                    yieldIfForegroundBusy()
                    coroutineScope {
                        launch { prefetchWindForBounds(projectedBounds, TIER2_LOCAL_TARGET_ZOOM) }
                        if (station != null) {
                            launch {
                                prefetchStationProduct(
                                    station = station,
                                    product = NexradProduct.N0C,
                                    diskScanCount = targetFrameCount,
                                    renderCount = perProductRenderCount
                                )
                            }
                        }
                    }
                }
                NexradProduct.N0C -> {
                    if (station != null) {
                        prefetchStationProduct(
                            station = station,
                            product = NexradProduct.N0C,
                            diskScanCount = targetFrameCount,
                            renderCount = perProductRenderCount
                        )
                    }
                    yieldIfForegroundBusy()
                    coroutineScope {
                        launch { prefetchWindForBounds(projectedBounds, TIER2_LOCAL_TARGET_ZOOM) }
                        if (station != null) {
                            launch {
                                prefetchStationProduct(
                                    station = station,
                                    product = NexradProduct.N0B,
                                    diskScanCount = targetFrameCount,
                                    renderCount = perProductRenderCount
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun scheduleLocalBackgroundPrefetch(
        activeStation: NexradStation?,
        activeProduct: NexradProduct,
        forceRefreshSiblings: Boolean = false
    ) {
        backgroundPrefetchJob?.cancel()
        val centerLat = lastCameraLat
        val centerLon = lastCameraLon
        val prevLat = prevCameraLat
        val prevLon = prevCameraLon
        val zoom = lastCameraZoom
        val bounds = lastViewportBounds ?: projectBoundsForCamera(centerLat, centerLon, zoom.coerceAtLeast(TIER2_TIMELINE_ZOOM))
        val stationList = stations
        val state = _uiState.value
        val targetFrameCount = state.pastFrameCount
        val activeFrameCount = if (activeProduct == NexradProduct.N0G) 0 else state.tier2Frames.size.coerceAtLeast(targetFrameCount)
        val siblingRenderCount = computePrefetchRenderCount(
            activeProduct = activeProduct,
            activeFrameCount = activeFrameCount,
            targetFrameCount = targetFrameCount,
            isNeighbor = false
        )
        val neighborRenderCount = computePrefetchRenderCount(
            activeProduct = activeProduct,
            activeFrameCount = activeFrameCount,
            targetFrameCount = targetFrameCount,
            isNeighbor = true
        )
        val neighborDiskScanCount = minOf(targetFrameCount, NEIGHBOR_PREFETCH_SCAN_COUNT)

        backgroundPrefetchJob = viewModelScope.launch {
            delay(BACKGROUND_PREFETCH_DELAY)
            yieldIfForegroundBusy()

            val primaryStation = activeStation ?: NexradStationRegistry.selectActiveStation(
                centerLat = centerLat,
                centerLon = centerLon,
                stations = stationList,
                currentStation = null
            )

            // Priority 1: All sibling local products for instant card-stack switching
            when (activeProduct) {
                NexradProduct.N0B -> {
                    coroutineScope {
                        launch { prefetchWindForBounds(bounds, zoom) }
                        if (primaryStation != null) {
                            launch {
                                prefetchStationProduct(
                                    station = primaryStation,
                                    product = NexradProduct.N0C,
                                    diskScanCount = targetFrameCount,
                                    renderCount = siblingRenderCount,
                                    forceRefreshList = forceRefreshSiblings
                                )
                            }
                        }
                    }
                }
                NexradProduct.N0C -> {
                    coroutineScope {
                        launch { prefetchWindForBounds(bounds, zoom) }
                        if (primaryStation != null) {
                            launch {
                                prefetchStationProduct(
                                    station = primaryStation,
                                    product = NexradProduct.N0B,
                                    diskScanCount = targetFrameCount,
                                    renderCount = siblingRenderCount,
                                    forceRefreshList = forceRefreshSiblings
                                )
                            }
                        }
                    }
                }
                NexradProduct.N0G -> {
                    if (primaryStation != null) {
                        prefetchStationProduct(
                            station = primaryStation,
                            product = NexradProduct.N0B,
                            diskScanCount = targetFrameCount,
                            renderCount = siblingRenderCount,
                            forceRefreshList = forceRefreshSiblings
                        )
                        yieldIfForegroundBusy()
                        prefetchStationProduct(
                            station = primaryStation,
                            product = NexradProduct.N0C,
                            diskScanCount = targetFrameCount,
                            renderCount = siblingRenderCount,
                            forceRefreshList = forceRefreshSiblings
                        )
                    }
                }
            }

            // Priority 2: Predicted neighbor station along pan vector for seamless station handoff
            yieldIfForegroundBusy()
            val neighbor = NexradStationRegistry.findPrefetchCandidateStations(
                centerLat = centerLat,
                centerLon = centerLon,
                prevLat = prevLat,
                prevLon = prevLon,
                stations = stationList,
                activeStation = primaryStation,
                maxCandidates = 1
            ).firstOrNull() ?: return@launch

            val neighborPrimaryProduct = if (activeProduct == NexradProduct.N0G) NexradProduct.N0B else activeProduct
            val neighborSecondaryProduct = if (neighborPrimaryProduct == NexradProduct.N0B) NexradProduct.N0C else NexradProduct.N0B
            prefetchStationProduct(
                station = neighbor,
                product = neighborPrimaryProduct,
                diskScanCount = neighborDiskScanCount,
                renderCount = neighborRenderCount
            )
            yieldIfForegroundBusy()
            prefetchStationProduct(
                station = neighbor,
                product = neighborSecondaryProduct,
                diskScanCount = neighborDiskScanCount,
                renderCount = 0
            )
        }
    }

    private suspend fun prefetchWindForBounds(bounds: WindViewportBounds, zoom: Float) {
        val existing = activeWindGrid
        val ageMs = if (existing != null) System.currentTimeMillis() - existing.fetchedAtMs else Long.MAX_VALUE
        if (existing != null &&
            ageMs < WIND_REFRESH_INTERVAL_MS &&
            existing.bounds.contains(bounds) &&
            abs(existing.zoom - zoom) < WIND_ZOOM_REFETCH_DELTA
        ) {
            return
        }
        try {
            val grid = windClient.fetchGrid(bounds, zoom, isPrefetch = true)
            if (activeWindGrid == null || grid.fetchedAtMs >= (activeWindGrid?.fetchedAtMs ?: 0L)) {
                activeWindGrid = grid
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private suspend fun prefetchStationProduct(
        station: NexradStation,
        product: NexradProduct,
        diskScanCount: Int,
        renderCount: Int,
        forceRefreshList: Boolean = false
    ) {
        if (product == NexradProduct.N0G) return
        val targetFrameCount = _uiState.value.pastFrameCount
        val lookbackHours = maxOf(2, (targetFrameCount / 4) + 1)

        val (keys, maskKeys) = coroutineScope {
            val primaryDeferred = async {
                try {
                    s3Client.listLatestScanKeys(
                        s3Id = station.s3Id,
                        product = product,
                        frameCount = targetFrameCount,
                        maxHoursLookback = lookbackHours,
                        isPrefetch = true,
                        forceRefresh = forceRefreshList
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
            }
            val maskDeferred = if (product == NexradProduct.N0C) {
                async {
                    try {
                        s3Client.listLatestScanKeys(
                            s3Id = station.s3Id,
                            product = NexradProduct.N0B,
                            frameCount = targetFrameCount + 2,
                            maxHoursLookback = lookbackHours,
                            isPrefetch = true,
                            forceRefresh = forceRefreshList
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            } else {
                null
            }
            primaryDeferred.await() to (maskDeferred?.await() ?: emptyList())
        }
        if (keys.isEmpty()) return

        val maskKeyTimes = maskKeys.mapNotNull { key ->
            parseS3KeyTimestampMs(key)?.let { key to it }
        }

        val targetKeys = keys.takeLast(diskScanCount.coerceAtLeast(1)).asReversed()
        val effectiveRenderCount = renderCount.coerceIn(0, targetKeys.size)

        for (key in targetKeys.take(effectiveRenderCount)) {
            val maskKey = matchMaskKey(key, maskKeys, maskKeyTimes)
            if (renderedFrameCache.get(renderCacheKey(key, maskKey)) != null) continue
            yieldIfForegroundBusy()
            fetchAndRenderScan(key, maskKey, isPrefetch = true)
        }

        val remainingDownloads = LinkedHashSet<String>()
        for (key in targetKeys.drop(effectiveRenderCount)) {
            if (!s3Client.isCachedOnDisk(key)) {
                remainingDownloads.add(key)
            }
            val maskKey = matchMaskKey(key, maskKeys, maskKeyTimes)
            if (maskKey != null && !s3Client.isCachedOnDisk(maskKey)) {
                remainingDownloads.add(maskKey)
            }
        }

        if (remainingDownloads.isNotEmpty()) {
            val downloadConcurrency = Semaphore(PREFETCH_DOWNLOAD_CONCURRENCY)
            coroutineScope {
                remainingDownloads.map { s3Key ->
                    async {
                        downloadConcurrency.withPermit {
                            yieldIfForegroundBusy()
                            if (!s3Client.isCachedOnDisk(s3Key)) {
                                try {
                                    s3Client.fetchScanBytes(s3Key, isPrefetch = true)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                }
                            }
                        }
                    }
                }.awaitAll()
            }
        }
    }

    private suspend fun yieldIfForegroundBusy() {
        var waited = 0.milliseconds
        while (currentCoroutineContext().isActive && waited < MAX_PREFETCH_YIELD) {
            val foregroundBusy = RadarHttpClient.isNetworkLoading.value || _uiState.value.isTier2Loading
            if (!foregroundBusy) return
            delay(PREFETCH_YIELD_POLL)
            waited += PREFETCH_YIELD_POLL
        }
    }

    private fun renderCacheKey(s3Key: String, maskKey: String?): String {
        return if (maskKey.isNullOrEmpty()) s3Key else "$s3Key|$maskKey"
    }

    private fun matchMaskKey(
        primaryKey: String,
        maskKeys: List<String>,
        maskKeyTimes: List<Pair<String, Long>>
    ): String? {
        if (maskKeyTimes.isEmpty()) return null
        val targetMs = parseS3KeyTimestampMs(primaryKey) ?: return maskKeys.lastOrNull()
        var bestKey: String? = null
        var bestDiff = Long.MAX_VALUE
        for ((mKey, mMs) in maskKeyTimes) {
            val diff = abs(mMs - targetMs)
            if (diff < bestDiff) {
                bestDiff = diff
                bestKey = mKey
            }
        }
        return if (bestDiff <= N0C_MASK_MAX_TIME_DIFF_MS) bestKey else null
    }

    private suspend fun fetchAndRenderScan(
        s3Key: String,
        maskKey: String?,
        isPrefetch: Boolean = false
    ): RenderedRadarFrame? {
        val cacheKey = renderCacheKey(s3Key, maskKey)
        renderedFrameCache.get(cacheKey)?.let { return it }

        return try {
            val (rawBytes, maskBytes) = if (maskKey != null) {
                coroutineScope {
                    val primaryDeferred = async { s3Client.fetchScanBytes(s3Key, isPrefetch = isPrefetch) }
                    val maskDeferred = async {
                        try {
                            s3Client.fetchScanBytes(maskKey, isPrefetch = isPrefetch)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                    }
                    primaryDeferred.await() to maskDeferred.await()
                }
            } else {
                s3Client.fetchScanBytes(s3Key, isPrefetch = isPrefetch) to null
            }
            if (isPrefetch) {
                yieldIfForegroundBusy()
            }
            val rendered = renderConcurrency.withPermit {
                withContext(Dispatchers.Default) {
                    val scan = NexradLevel3Decoder.decode(rawBytes)
                    val maskScan = maskBytes?.let { bytes ->
                        runCatching { NexradLevel3Decoder.decode(bytes) }.getOrNull()
                    }
                    val lut = NexradColorLut.buildLut(scan)
                    radarRenderer.render(s3Key, scan, lut, maskScan)
                }
            }
            renderedFrameCache.put(cacheKey, rendered)
            rendered
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun publishTier2Frames(
        stationIcao: String,
        product: NexradProduct,
        frames: List<RenderedRadarFrame>,
        stillLoading: Boolean
    ) {
        _uiState.update { state ->
            if (state.activeStation?.icao != stationIcao || state.tier2Product != product) return@update state
            val trimmed = if (frames.size > state.pastFrameCount) {
                frames.takeLast(state.pastFrameCount)
            } else {
                frames
            }
            val updated = state.copy(
                tier2Frames = trimmed,
                isTier2Loading = stillLoading
            )
            val timeline = updated.timelineTimestamps
            val nextTime = if (updated.isTier2Primary && timeline.isNotEmpty()) {
                when {
                    updated.currentTimeMs < timeline.first() -> frames.lastOrNull()?.timestampMs ?: timeline.first()
                    updated.currentTimeMs > timeline.last() -> timeline.last()
                    !updated.isPlaying && !updated.isActiveFrameForecast && state.tier2Frames.isEmpty() ->
                        frames.lastOrNull()?.timestampMs ?: updated.currentTimeMs
                    else -> updated.currentTimeMs
                }
            } else {
                updated.currentTimeMs
            }
            updated.copy(currentTimeMs = nextTime)
        }
        syncAutoPlaybackState()
    }

    private fun clampTimeToTimeline(state: RadarUiState, preferredTimeMs: Long): Long {
        val timeline = state.timelineTimestamps
        if (timeline.isEmpty()) return 0L
        if (preferredTimeMs < timeline.first()) return timeline.first()
        if (preferredTimeMs > timeline.last()) {
            return if (state.isPlaying) timeline.first() else timeline.last()
        }
        return timeline.lastOrNull { it <= preferredTimeMs } ?: timeline.first()
    }

    private fun syncAutoPlaybackState() {
        val state = _uiState.value
        val range = state.activeLoopRange
        val canPlay = !range.isEmpty() && range.first < range.last
        if (!canPlay) {
            if (state.isPlaying) {
                stopPlaybackLoop()
                _uiState.update { it.copy(isPlaying = false) }
            }
        } else if (!userPaused && !state.isPlaying) {
            _uiState.update { current ->
                val targetTime = clampTimeToTimeline(current, current.currentTimeMs)
                current.copy(
                    isPlaying = true,
                    currentTimeMs = targetTime,
                    windGeoJson = computeWindGeoJson(current.tier2Product, targetTime)
                )
            }
            startPlaybackLoop()
        }
    }

    fun cycleLoopMode() {
        val state = _uiState.value
        if (!state.hasForecastFrames) return
        val nextMode = state.loopMode.next()
        prefs.edit { putString(KEY_LOOP_MODE, nextMode.name) }
        _uiState.update { current ->
            val updated = current.copy(loopMode = nextMode)
            val targetTime = clampTimeToTimeline(updated, current.currentTimeMs)
            updated.copy(
                currentTimeMs = targetTime,
                windGeoJson = computeWindGeoJson(updated.tier2Product, targetTime)
            )
        }
        syncAutoPlaybackState()
    }

    fun setPastFrameCount(count: Int) {
        val clamped = count.coerceIn(MIN_PAST_FRAME_COUNT, MAX_PAST_FRAME_COUNT)
        val currentState = _uiState.value
        if (currentState.pastFrameCount == clamped) return
        prefs.edit { putInt(KEY_PAST_FRAME_COUNT, clamped) }

        val now = Instant.now()
        val updatedFrames = buildTier1Frames(
            product = currentState.product,
            frameCount = clamped,
            nowUtc = now,
            conusTimes = conusAvailableTimes,
            alaskaTimes = alaskaAvailableTimes,
            hawaiiTimes = hawaiiAvailableTimes
        )
        val updatedWindPastTimestamps = buildWindPastTimestamps(
            frameCount = clamped,
            nowUtc = now
        )

        _uiState.update { state ->
            val trimmedTier2 = if (state.tier2Frames.size > clamped) {
                state.tier2Frames.takeLast(clamped)
            } else {
                state.tier2Frames
            }
            val updated = state.copy(
                pastFrameCount = clamped,
                frames = updatedFrames,
                windPastTimestamps = updatedWindPastTimestamps,
                tier2Frames = trimmedTier2
            )
            val targetTime = clampTimeToTimeline(updated, state.currentTimeMs)
            updated.copy(
                currentTimeMs = targetTime,
                windGeoJson = computeWindGeoJson(updated.tier2Product, targetTime)
            )
        }
        syncAutoPlaybackState()

        val afterState = _uiState.value
        if (lastCameraZoom >= TIER2_PREFETCH_ZOOM) {
            if (afterState.tier2Product == NexradProduct.N0G) {
                scheduleLocalBackgroundPrefetch(activeStation = null, activeProduct = NexradProduct.N0G)
            } else {
                val station = afterState.activeStation
                if (station != null && afterState.tier2Frames.size < clamped) {
                    loadTier2Station(station, afterState.tier2Product, incremental = true, forceRefresh = false)
                } else if (station != null) {
                    scheduleLocalBackgroundPrefetch(station, afterState.tier2Product)
                }
            }
        }
    }

    fun setFutureFrameCount(count: Int) {
        val clamped = count.coerceIn(MIN_FUTURE_FRAME_COUNT, MAX_FUTURE_FRAME_COUNT)
        if (_uiState.value.futureFrameCount == clamped) return
        prefs.edit { putInt(KEY_FUTURE_FRAME_COUNT, clamped) }

        val now = Instant.now()
        val updatedForecastFrames = buildForecastFrames(
            frameCount = clamped,
            nowUtc = now,
            hrrrInitEpochMs = hrrrInitEpochMs ?: OpenGeoWmsClient.fallbackHrrrInitEpochMs(now)
        )

        _uiState.update { state ->
            val updated = state.copy(
                futureFrameCount = clamped,
                forecastFrames = updatedForecastFrames
            )
            val targetTime = clampTimeToTimeline(updated, state.currentTimeMs)
            updated.copy(
                currentTimeMs = targetTime,
                windGeoJson = computeWindGeoJson(updated.tier2Product, targetTime)
            )
        }
        syncAutoPlaybackState()
    }

    fun setTier2Product(product: NexradProduct) {
        val state = _uiState.value
        if (state.tier2Product == product) return
        prefs.edit { putString(KEY_TIER2_PRODUCT, product.name) }
        tier2FetchJob?.cancel()
        tier2FetchJob = null
        backgroundPrefetchJob?.cancel()
        backgroundPrefetchJob = null
        if (product == NexradProduct.N0G) {
            _uiState.update { current ->
                val updated = current.copy(
                    tier2Product = product,
                    activeStation = null,
                    tier2Frames = emptyList(),
                    isTier2Loading = false
                )
                val nextTime = clampTimeToTimeline(updated, current.currentTimeMs)
                updated.copy(
                    currentTimeMs = nextTime,
                    windGeoJson = computeWindGeoJson(product, nextTime)
                )
            }
            syncAutoPlaybackState()
            if (lastCameraZoom >= TIER2_PREFETCH_ZOOM) {
                loadWindGridForViewport(force = false)
            } else if (lastCameraZoom >= TIER2_PREWARM_ZOOM) {
                schedulePrewarmForCamera(lastCameraLat, lastCameraLon)
            }
        } else {
            windFetchJob?.cancel()
            windFetchJob = null
            _uiState.update { current ->
                val updated = current.copy(
                    tier2Product = product,
                    tier2Frames = emptyList(),
                    windGeoJson = null,
                    isTier2Loading = false
                )
                val nextTime = clampTimeToTimeline(updated, current.currentTimeMs)
                updated.copy(currentTimeMs = nextTime)
            }
            if (lastCameraZoom >= TIER2_PREFETCH_ZOOM) {
                evaluateTier2ForViewport(lastCameraLat, lastCameraLon, lastCameraZoom)
            } else {
                syncAutoPlaybackState()
                if (lastCameraZoom >= TIER2_PREWARM_ZOOM) {
                    schedulePrewarmForCamera(lastCameraLat, lastCameraLon)
                }
            }
        }
    }

    fun setProduct(product: RadarMosaicProduct) {
        if (_uiState.value.product == product) return
        val now = Instant.now()
        val pastCount = _uiState.value.pastFrameCount
        val futureCount = _uiState.value.futureFrameCount
        val newFrames = buildTier1Frames(
            product = product,
            frameCount = pastCount,
            nowUtc = now,
            conusTimes = conusAvailableTimes,
            alaskaTimes = alaskaAvailableTimes,
            hawaiiTimes = hawaiiAvailableTimes
        )
        val newForecastFrames = buildForecastFrames(
            frameCount = futureCount,
            nowUtc = now,
            hrrrInitEpochMs = hrrrInitEpochMs ?: OpenGeoWmsClient.fallbackHrrrInitEpochMs(now)
        )
        val newWindPastTimestamps = buildWindPastTimestamps(
            frameCount = pastCount,
            nowUtc = now
        )
        val initialCountdownSec = if (product.isLiveSingleFrame) {
            val remainingMs = (nextTier1SlotBoundaryMs(product, now) - now.toEpochMilli()).coerceAtLeast(0L)
            ((remainingMs + 999L) / 1000L).toInt()
        } else {
            null
        }
        _uiState.update { state ->
            val updated = state.copy(
                product = product,
                frames = newFrames,
                forecastFrames = newForecastFrames,
                windPastTimestamps = newWindPastTimestamps,
                liveNextFrameCountdownSec = initialCountdownSec
            )
            val targetTime = clampTimeToTimeline(updated, state.currentTimeMs)
            updated.copy(
                currentTimeMs = targetTime,
                windGeoJson = computeWindGeoJson(updated.tier2Product, targetTime)
            )
        }
        prefs.edit { putString(KEY_PRODUCT, product.name) }
        syncAutoPlaybackState()
        syncLiveCountdownLoop()
        if (!product.isLiveSingleFrame &&
            conusAvailableTimes.isEmpty() &&
            alaskaAvailableTimes.isEmpty() &&
            hawaiiAvailableTimes.isEmpty()
        ) {
            refreshOpenGeoTimes()
        }
    }

    private fun syncLiveCountdownLoop() {
        val product = _uiState.value.product
        if (!product.isLiveSingleFrame) {
            stopLiveCountdownLoop()
            _uiState.update { state ->
                if (state.liveNextFrameCountdownSec == null) state
                else state.copy(liveNextFrameCountdownSec = null)
            }
            return
        }
        if (liveCountdownJob?.isActive == true) return
        liveCountdownJob = viewModelScope.launch {
            var nextBoundaryMs = nextTier1SlotBoundaryMs(product)
            while (isActive) {
                val currentProduct = _uiState.value.product
                if (!currentProduct.isLiveSingleFrame) break
                val nowMs = System.currentTimeMillis()
                if (nowMs >= nextBoundaryMs) {
                    refreshFrames(forceLatest = true)
                    nextBoundaryMs = nextTier1SlotBoundaryMs(currentProduct, Instant.ofEpochMilli(nowMs))
                }
                val remainingMs = (nextBoundaryMs - nowMs).coerceAtLeast(0L)
                val remainingSec = ((remainingMs + 999L) / 1000L).toInt()
                _uiState.update { state ->
                    if (state.liveNextFrameCountdownSec == remainingSec) state
                    else state.copy(liveNextFrameCountdownSec = remainingSec)
                }
                val sleepMs = (remainingMs % 1000L).let { if (it == 0L) 1000L else it }
                delay(sleepMs.milliseconds)
            }
        }
    }

    private fun stopLiveCountdownLoop() {
        liveCountdownJob?.cancel()
        liveCountdownJob = null
    }

    fun togglePlaying() {
        val current = _uiState.value
        val range = current.activeLoopRange
        if (range.isEmpty() || range.first >= range.last) return
        if (current.isPlaying) {
            userPaused = true
            stopPlaybackLoop()
            _uiState.update { it.copy(isPlaying = false) }
        } else {
            userPaused = false
            _uiState.update { state ->
                val targetTime = clampTimeToTimeline(state, state.currentTimeMs)
                state.copy(
                    isPlaying = true,
                    currentTimeMs = targetTime,
                    windGeoJson = computeWindGeoJson(state.tier2Product, targetTime)
                )
            }
            startPlaybackLoop()
        }
    }

    fun seekToFrameIndex(index: Int) {
        val timeline = _uiState.value.timelineTimestamps
        if (timeline.isEmpty()) return
        val clampedIndex = index.coerceIn(0, timeline.lastIndex)
        val targetMs = timeline[clampedIndex]
        userPaused = true
        stopPlaybackLoop()
        _uiState.update { state ->
            state.copy(
                isPlaying = false,
                currentTimeMs = targetMs,
                windGeoJson = computeWindGeoJson(state.tier2Product, targetMs)
            )
        }
    }

    fun refreshNow() {
        backgroundPrefetchJob?.cancel()
        refreshFrames(forceLatest = !_uiState.value.isPlaying)
        val state = _uiState.value
        refreshOpenGeoTimes()
        if (lastCameraZoom >= TIER2_PREFETCH_ZOOM) {
            if (state.tier2Product == NexradProduct.N0G) {
                loadWindGridForViewport(force = true)
            } else {
                val station = state.activeStation
                if (station != null) {
                    loadTier2Station(station, state.tier2Product, incremental = true, forceRefresh = true)
                }
            }
        }
    }

    private fun refreshFrames(forceLatest: Boolean) {
        val slotChanged = applyTier1Frames(forceLatest = forceLatest, allowSameSlotUpdate = false)
        if (slotChanged) {
            refreshOpenGeoTimes()
        }
    }

    private fun applyTier1Frames(forceLatest: Boolean, allowSameSlotUpdate: Boolean): Boolean {
        val state = _uiState.value
        val now = Instant.now()
        val updatedFrames = buildTier1Frames(
            product = state.product,
            frameCount = state.pastFrameCount,
            nowUtc = now,
            conusTimes = conusAvailableTimes,
            alaskaTimes = alaskaAvailableTimes,
            hawaiiTimes = hawaiiAvailableTimes
        )
        val updatedForecastFrames = buildForecastFrames(
            frameCount = state.futureFrameCount,
            nowUtc = now,
            hrrrInitEpochMs = hrrrInitEpochMs ?: OpenGeoWmsClient.fallbackHrrrInitEpochMs(now)
        )
        val updatedWindPastTimestamps = buildWindPastTimestamps(
            frameCount = state.pastFrameCount,
            nowUtc = now
        )
        val previousLatestKey = state.frames.lastOrNull()?.timestampKey
        val updatedLatestKey = updatedFrames.lastOrNull()?.timestampKey
        val previousForecastFirstKey = state.forecastFrames.firstOrNull()?.timestampKey
        val updatedForecastFirstKey = updatedForecastFrames.firstOrNull()?.timestampKey
        val slotChanged = previousLatestKey != updatedLatestKey || previousForecastFirstKey != updatedForecastFirstKey
        if (!slotChanged && !forceLatest && !allowSameSlotUpdate) return false
        if (!slotChanged &&
            !forceLatest &&
            updatedFrames == state.frames &&
            updatedForecastFrames == state.forecastFrames &&
            updatedWindPastTimestamps == state.windPastTimestamps
        ) {
            return false
        }

        val wasAtLatestHistorical = state.frames.isEmpty() ||
                state.activeFrameIndex == (state.historicalFrameCount - 1).coerceAtLeast(0)
        _uiState.update { current ->
            val updated = current.copy(
                frames = updatedFrames,
                forecastFrames = updatedForecastFrames,
                windPastTimestamps = updatedWindPastTimestamps
            )
            val nextTimeMs = when {
                forceLatest || (!current.isPlaying && wasAtLatestHistorical && !current.isActiveFrameForecast) -> {
                    val histLast = (updated.historicalFrameCount - 1).coerceAtLeast(0)
                    val timeline = updated.timelineTimestamps
                    if (updated.loopMode == RadarLoopMode.FUTURE && updated.hasForecastFrames && !updated.activeLoopRange.isEmpty()) {
                        timeline[updated.activeLoopRange.first]
                    } else {
                        timeline.getOrNull(histLast) ?: updatedFrames.lastOrNull()?.timestampMs ?: 0L
                    }
                }
                else -> clampTimeToTimeline(updated, current.currentTimeMs)
            }
            updated.copy(
                currentTimeMs = nextTimeMs,
                windGeoJson = computeWindGeoJson(updated.tier2Product, nextTimeMs)
            )
        }
        return slotChanged
    }

    private fun startPlaybackLoop() {
        stopPlaybackLoop()
        playbackJob = viewModelScope.launch {
            var isFirstTick = true
            while (isActive) {
                val state = _uiState.value
                val range = state.activeLoopRange
                if (!state.isPlaying || range.isEmpty() || range.first >= range.last) break

                val currentIdx = state.activeFrameIndex
                val isLastInRange = currentIdx >= range.last
                val stepDelay = if (isFirstTick) {
                    isFirstTick = false
                    FRAME_STEP
                } else if (isLastInRange) {
                    END_FRAME_DWELL
                } else {
                    FRAME_STEP
                }
                delay(stepDelay)

                val latestState = _uiState.value
                val latestTimeline = latestState.timelineTimestamps
                val latestRange = latestState.activeLoopRange
                if (!latestState.isPlaying || latestRange.isEmpty() || latestRange.first >= latestRange.last) break
                val curIdx = latestState.activeFrameIndex
                val nextIdx = if (curIdx < latestRange.first || curIdx >= latestRange.last) {
                    latestRange.first
                } else {
                    curIdx + 1
                }
                val nextTimeMs = latestTimeline[nextIdx]
                _uiState.update { current ->
                    current.copy(
                        currentTimeMs = nextTimeMs,
                        windGeoJson = computeWindGeoJson(current.tier2Product, nextTimeMs)
                    )
                }
            }
        }
    }

    private fun stopPlaybackLoop() {
        playbackJob?.cancel()
        playbackJob = null
    }

    override fun onCleared() {
        stopPlaybackLoop()
        stopLiveCountdownLoop()
        openGeoCapabilitiesJob?.cancel()
        cameraIdleJob?.cancel()
        tier2FetchJob?.cancel()
        windFetchJob?.cancel()
        backgroundPrefetchJob?.cancel()
        renderedFrameCache.evictAll()
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    companion object {
        private const val KEY_PRODUCT = "radar_product"
        private const val KEY_TIER2_PRODUCT = "radar_tier2_product"
        private const val KEY_LOOP_MODE = "radar_loop_mode"
        private const val KEY_PAST_FRAME_COUNT = "radar_past_frame_count"
        private const val KEY_FUTURE_FRAME_COUNT = "radar_future_frame_count"
        private const val TIER2_CACHE_DIR_NAME = "nexrad_l3_cache"
        const val MIN_PAST_FRAME_COUNT = 4
        const val MAX_PAST_FRAME_COUNT = 16
        const val DEFAULT_PAST_FRAME_COUNT = 10
        const val MIN_FUTURE_FRAME_COUNT = 2
        const val MAX_FUTURE_FRAME_COUNT = 12
        const val DEFAULT_FUTURE_FRAME_COUNT = 10
        const val PAST_CADENCE_MINUTES = 5
        const val FORECAST_CADENCE_MINUTES = 15
        private const val TIER2_FETCH_CONCURRENCY = 4
        private const val TIER2_RENDER_CONCURRENCY = 2
        private const val TIER2_PROGRESSIVE_PUBLISH_STEP = 3
        private const val PREFETCH_DOWNLOAD_CONCURRENCY = 2
        private const val TIER2_PREWARM_ZOOM = 6.0f
        private const val TIER2_UNLOAD_ZOOM = 6.8f
        private const val TIER2_PREFETCH_ZOOM = 7.2f
        private const val TIER2_TIMELINE_ZOOM = 8.0f
        private const val TIER2_LOCAL_TARGET_ZOOM = 8.4f
        private const val NEIGHBOR_PREFETCH_SCAN_COUNT = 6
        private const val MIN_SIBLING_PREFETCH_RENDER_COUNT = 2
        private const val ESTIMATED_RENDERED_FRAME_KB = 9216
        private const val MIN_RENDER_CACHE_KB = 48 * 1024
        private const val MAX_RENDER_CACHE_KB = 160 * 1024
        private val PREWARM_SETTLE_DELAY = 250.milliseconds
        private val BACKGROUND_PREFETCH_DELAY = 200.milliseconds
        private val PREFETCH_YIELD_POLL = 150.milliseconds
        private val MAX_PREFETCH_YIELD = 4.seconds
        private const val N0C_MASK_MAX_TIME_DIFF_MS = 10L * 60L * 1000L
        private const val WIND_REFRESH_INTERVAL_MS = 15L * 60L * 1000L
        private const val WIND_ZOOM_REFETCH_DELTA = 0.7f
        private val CAMERA_IDLE_DEBOUNCE = 350.milliseconds
        private val LOADING_SETTLE_DELAY = 800.milliseconds
        private val FRAME_STEP = 500.milliseconds
        private val END_FRAME_DWELL = 1200.milliseconds
        private val AUTO_REFRESH_INTERVAL = 60.seconds

        private fun parseS3KeyTimestampMs(s3Key: String): Long? {
            val parts = s3Key.split('_')
            if (parts.size < 8) return null
            val base = parts.size - 6
            return runCatching {
                ZonedDateTime.of(
                    parts[base].toInt(),
                    parts[base + 1].toInt(),
                    parts[base + 2].toInt(),
                    parts[base + 3].toInt(),
                    parts[base + 4].toInt(),
                    parts[base + 5].toInt(),
                    0,
                    ZoneOffset.UTC
                ).toInstant().toEpochMilli()
            }.getOrNull()
        }

        private val IEM_UTC_KEY_FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMddHHmm", Locale.US)

        fun nextTier1SlotBoundaryMs(
            product: RadarMosaicProduct,
            nowUtc: Instant = Instant.now()
        ): Long {
            val buffered = ZonedDateTime.ofInstant(nowUtc, ZoneOffset.UTC)
                .minusMinutes(product.lagBufferMinutes.toLong())
            val flooredMinute = (buffered.minute / product.cadenceMinutes) * product.cadenceMinutes
            val latestSlot = buffered
                .withMinute(flooredMinute)
                .withSecond(0)
                .withNano(0)
            return latestSlot
                .plusMinutes((product.lagBufferMinutes + product.cadenceMinutes).toLong())
                .toInstant()
                .toEpochMilli()
        }

        private const val IEM_NATIVE_TILE_SIZE_PX = 256

        fun buildWindPastTimestamps(
            frameCount: Int = DEFAULT_PAST_FRAME_COUNT,
            nowUtc: Instant = Instant.now()
        ): List<Long> {
            val base = RadarMosaicProduct.IEM_N0Q
            val buffered = ZonedDateTime.ofInstant(nowUtc, ZoneOffset.UTC)
                .minusMinutes(base.lagBufferMinutes.toLong())
            val flooredMinute = (buffered.minute / base.cadenceMinutes) * base.cadenceMinutes
            val latestSlot = buffered
                .withMinute(flooredMinute)
                .withSecond(0)
                .withNano(0)
            return (frameCount - 1 downTo 0).map { stepsBack ->
                latestSlot.minusMinutes((stepsBack * base.cadenceMinutes).toLong())
                    .toInstant()
                    .toEpochMilli()
            }
        }

        fun buildForecastFrames(
            frameCount: Int = DEFAULT_FUTURE_FRAME_COUNT,
            nowUtc: Instant = Instant.now(),
            hrrrInitEpochMs: Long = OpenGeoWmsClient.fallbackHrrrInitEpochMs(nowUtc)
        ): List<RadarFrame> {
            val utcNow = ZonedDateTime.ofInstant(nowUtc, ZoneOffset.UTC)
            val flooredMinute = (utcNow.minute / FORECAST_CADENCE_MINUTES) * FORECAST_CADENCE_MINUTES
            val firstForecastSlot = utcNow
                .withMinute(flooredMinute)
                .withSecond(0)
                .withNano(0)
                .plusMinutes(FORECAST_CADENCE_MINUTES.toLong())

            return (0 until frameCount).mapNotNull { step ->
                val slotTime = firstForecastSlot.plusMinutes((step * FORECAST_CADENCE_MINUTES).toLong())
                val slotMs = slotTime.toInstant().toEpochMilli()
                val tile = OpenGeoWmsClient.buildHrrrForecastTile(
                    initEpochMs = hrrrInitEpochMs,
                    validTimestampMs = slotMs
                ) ?: return@mapNotNull null
                RadarFrame(
                    timestampMs = slotMs,
                    timestampKey = "fcst-${IEM_UTC_KEY_FORMAT.format(slotTime)}",
                    regionalTiles = listOf(tile),
                    isForecast = true
                )
            }
        }

        fun buildTier1Frames(
            product: RadarMosaicProduct,
            frameCount: Int = DEFAULT_PAST_FRAME_COUNT,
            nowUtc: Instant = Instant.now(),
            conusTimes: List<WmsTimeSlot> = emptyList(),
            alaskaTimes: List<WmsTimeSlot> = emptyList(),
            hawaiiTimes: List<WmsTimeSlot> = emptyList()
        ): List<RadarFrame> {
            val buffered = ZonedDateTime.ofInstant(nowUtc, ZoneOffset.UTC)
                .minusMinutes(product.lagBufferMinutes.toLong())
            val flooredMinute = (buffered.minute / product.cadenceMinutes) * product.cadenceMinutes
            val latestSlot = buffered
                .withMinute(flooredMinute)
                .withSecond(0)
                .withNano(0)

            if (product.isLiveSingleFrame) {
                val slotMs = latestSlot.toInstant().toEpochMilli()
                val key = "live-${IEM_UTC_KEY_FORMAT.format(latestSlot)}"
                val conusTile = product.liveIemLayer?.let { layer ->
                    RadarRegionalTile(
                        region = RadarRegion.CONUS,
                        tileKey = "live",
                        tileUrl = "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/$layer/{z}/{x}/{y}.png",
                        tileSizePx = IEM_NATIVE_TILE_SIZE_PX
                    )
                } ?: OpenGeoWmsClient.buildRegionalTile(
                    region = RadarRegion.CONUS,
                    slotTimestampMs = slotMs,
                    isLiveSingleFrame = true,
                    availableTimes = emptyList()
                )
                return listOf(
                    RadarFrame(
                        timestampMs = slotMs,
                        timestampKey = key,
                        regionalTiles = listOf(
                            conusTile,
                            OpenGeoWmsClient.buildRegionalTile(
                                region = RadarRegion.ALASKA,
                                slotTimestampMs = slotMs,
                                isLiveSingleFrame = true,
                                availableTimes = emptyList()
                            ),
                            OpenGeoWmsClient.buildRegionalTile(
                                region = RadarRegion.HAWAII,
                                slotTimestampMs = slotMs,
                                isLiveSingleFrame = true,
                                availableTimes = emptyList()
                            )
                        )
                    )
                )
            }

            return (frameCount - 1 downTo 0).map { stepsBack ->
                val slotTime = latestSlot.minusMinutes((stepsBack * product.cadenceMinutes).toLong())
                val slotMs = slotTime.toInstant().toEpochMilli()
                val key = IEM_UTC_KEY_FORMAT.format(slotTime)
                RadarFrame(
                    timestampMs = slotMs,
                    timestampKey = key,
                    regionalTiles = listOf(
                        OpenGeoWmsClient.buildRegionalTile(
                            region = RadarRegion.CONUS,
                            slotTimestampMs = slotMs,
                            isLiveSingleFrame = false,
                            availableTimes = conusTimes
                        ),
                        OpenGeoWmsClient.buildRegionalTile(
                            region = RadarRegion.ALASKA,
                            slotTimestampMs = slotMs,
                            isLiveSingleFrame = false,
                            availableTimes = alaskaTimes
                        ),
                        OpenGeoWmsClient.buildRegionalTile(
                            region = RadarRegion.HAWAII,
                            slotTimestampMs = slotMs,
                            isLiveSingleFrame = false,
                            availableTimes = hawaiiTimes
                        )
                    )
                )
            }
        }
    }
}