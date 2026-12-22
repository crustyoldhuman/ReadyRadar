// Copyright (C) 2026 <Kevin Stanislawski>
// SPDX-License-Identifier: GPL-3.0-only
package com.crustyoldhuman.readyradar

import com.crustyoldhuman.readyradar.radar.NexradColorLut
import com.crustyoldhuman.readyradar.radar.NexradProduct
import com.crustyoldhuman.readyradar.radar.RadarRegionalTile
import com.crustyoldhuman.readyradar.radar.WindGridData
import com.crustyoldhuman.readyradar.radar.WindVectorClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.isActive
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.geometry.LatLngQuad
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.BackgroundLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.PropertyValue
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import androidx.core.graphics.createBitmap
import org.maplibre.android.style.layers.TransitionOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.ImageSource
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.expressions.Expression.all
import org.maplibre.android.style.expressions.Expression.coalesce
import org.maplibre.android.style.expressions.Expression.concat
import org.maplibre.android.style.expressions.Expression.division
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.gte
import org.maplibre.android.style.expressions.Expression.has
import org.maplibre.android.style.expressions.Expression.interpolate
import org.maplibre.android.style.expressions.Expression.linear
import org.maplibre.android.style.expressions.Expression.literal
import org.maplibre.android.style.expressions.Expression.lt
import org.maplibre.android.style.expressions.Expression.match
import org.maplibre.android.style.expressions.Expression.neq
import org.maplibre.android.style.expressions.Expression.stop
import org.maplibre.android.style.expressions.Expression.subtract
import org.maplibre.android.style.expressions.Expression.sum
import org.maplibre.android.style.expressions.Expression.switchCase
import org.maplibre.android.style.expressions.Expression.toNumber
import org.maplibre.android.style.expressions.Expression.zoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import android.graphics.Matrix
import android.util.DisplayMetrics
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.graphics.toColorInt
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.style.layers.Property
import android.Manifest
import android.content.ComponentCallbacks2
import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.OnTrimMemoryProvider
import androidx.core.util.Consumer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.LocationComponentConstants
import org.maplibre.android.location.LocationComponentOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.Arrangement
import org.maplibre.android.location.OnCameraTrackingChangedListener
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.roundToInt

@Composable
fun MapDisplay(
    viewModel: MapDisplayModel = viewModel(),
    radarViewModel: RadarViewModel = viewModel()
) {
    val layerVisibility by viewModel.layerVisibility.collectAsState()
    val mapTheme by viewModel.mapTheme.collectAsState()
    val layerColors by viewModel.layerColors.collectAsState()
    val labelSizes by viewModel.labelSizes.collectAsState()
    val isLocationTrackingEnabled by viewModel.isLocationTrackingEnabled.collectAsState()
    val isCompassTrackingEnabled by viewModel.isCompassTrackingEnabled.collectAsState()
    val sideToolbarVerticalFraction by viewModel.sideToolbarVerticalFraction.collectAsState()
    val sideToolbarSide by viewModel.sideToolbarSide.collectAsState()
    val savedLocations by viewModel.savedLocations.collectAsState()
    val pendingSavedLocation by viewModel.pendingSavedLocation.collectAsState()
    val editingSavedLocation by viewModel.editingSavedLocation.collectAsState()
    val isSavedLocationsHintDismissed by viewModel.isSavedLocationsHintDismissed.collectAsState()
    val showSavedLocationLabels by viewModel.showSavedLocationLabels.collectAsState()
    val availableUpdate by viewModel.availableUpdate.collectAsState()
    val showUpdatePrompt by viewModel.showUpdatePrompt.collectAsState()
    val isGplLicenseDialogVisible by viewModel.isGplLicenseDialogVisible.collectAsState()
    val gplLicenseParagraphs by viewModel.gplLicenseParagraphs.collectAsState()
    val mapAssets by viewModel.mapAssets.collectAsState()
    val radarState by radarViewModel.uiState.collectAsState()
    var menuExpanded by remember { mutableStateOf(false) }
    var isSettingsOpen by remember { mutableStateOf(false) }
    val expandedGroups = remember { mutableStateMapOf<String, Boolean>() }
    var editingStyleKey by remember { mutableStateOf<String?>(null) }
    var editingSizeKey by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val hapticFeedback = LocalHapticFeedback.current
    val uriHandler = LocalUriHandler.current
    var mapBearing by remember { mutableFloatStateOf(0f) }
    var mapZoom by remember { mutableFloatStateOf(4.5f) }
    var rootHeightPx by remember { mutableIntStateOf(0) }
    var sideToolbarHeightPx by remember { mutableIntStateOf(0) }
    var isDraggingSideToolbar by remember { mutableStateOf(false) }
    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true) {
            hasLocationPermission = true
            viewModel.setLocationTracking(true)
        }
    }

    LaunchedEffect(Unit) {
        if (!hasLocationPermission) {
            permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        } else {
            viewModel.setLocationTracking(true)
        }
    }

    val activeAssets = mapAssets ?: return
    val activePmtilesPath = activeAssets.vectorPmtilesPath
    val activeSatPmtilesPath = activeAssets.satellitePmtilesPath

    val mapView = remember { MapView(context).apply { onCreate(null) } }
    val compassEngine = remember(context) { DeadbandCompassEngine(context) }
    var mapInstance by remember { mutableStateOf<MapLibreMap?>(null) }
    var loadedStyle by remember { mutableStateOf<Style?>(null) }
    val appliedStyleCache = remember { AppliedStyleCache() }
    val appliedRadarCache = remember { AppliedRadarCache() }
    val appliedSavedLocationsCache = remember { AppliedSavedLocationsCache() }

    val cameraTrackingListener = remember(viewModel) {
        object : OnCameraTrackingChangedListener {
            override fun onCameraTrackingDismissed() {
                viewModel.setLocationTracking(false)
                viewModel.setCompassTracking(false)
            }
            override fun onCameraTrackingChanged(currentMode: Int) {}
        }
    }

    LaunchedEffect(isLocationTrackingEnabled, isCompassTrackingEnabled, hasLocationPermission, mapInstance, loadedStyle) {
        val map = mapInstance ?: return@LaunchedEffect
        val style = loadedStyle ?: return@LaunchedEffect
        val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) return@LaunchedEffect

        val locationComponent = map.locationComponent
        if (!locationComponent.isLocationComponentActivated) {
            val locationComponentOptions = LocationComponentOptions.builder(context)
                .bearingDrawable(R.drawable.ic_fov_cone)
                .bearingTintColor(null)
                .foregroundTintColor(android.graphics.Color.RED)
                .foregroundStaleTintColor(android.graphics.Color.RED)
                .backgroundTintColor(android.graphics.Color.WHITE)
                .backgroundStaleTintColor(android.graphics.Color.WHITE)
                .compassAnimationEnabled(false)
                .accuracyAnimationEnabled(false)
                .build()
            val options = LocationComponentActivationOptions.builder(context, style)
                .locationComponentOptions(locationComponentOptions)
                .build()
            locationComponent.activateLocationComponent(options)
            moveBearingLayerBelowLocationDot(style)
            locationComponent.applyStyle(locationComponentOptions)
            locationComponent.compassEngine = compassEngine
            locationComponent.setMaxAnimationFps(20)
            locationComponent.addOnCameraTrackingChangedListener(cameraTrackingListener)
        }

        // ALWAYS keep the user's location marked with the target reticle and native FOV cone
        locationComponent.isLocationComponentEnabled = true
        locationComponent.renderMode = RenderMode.COMPASS

        val targetCameraMode = when {
            isCompassTrackingEnabled && isLocationTrackingEnabled -> CameraMode.TRACKING_COMPASS
            isCompassTrackingEnabled -> CameraMode.NONE_COMPASS
            isLocationTrackingEnabled -> CameraMode.TRACKING
            else -> CameraMode.NONE
        }

        val currentCameraMode = locationComponent.cameraMode
        val wasCompassMode = currentCameraMode == CameraMode.TRACKING_COMPASS ||
                currentCameraMode == CameraMode.NONE_COMPASS
        val wasLocationTracking = currentCameraMode == CameraMode.TRACKING ||
                currentCameraMode == CameraMode.TRACKING_COMPASS

        if (isCompassTrackingEnabled && !wasCompassMode) {
            val targetHeading = normalizeBearing(compassEngine.lastHeading.toDouble())
            if (!wasLocationTracking && isLocationTrackingEnabled && locationComponent.lastKnownLocation != null) {
                locationComponent.setCameraMode(
                    targetCameraMode,
                    COMPASS_LOCATION_TRANSITION_MS,
                    null,
                    targetHeading,
                    null,
                    null
                )
                return@LaunchedEffect
            }

            val startBearing = normalizeBearing(map.cameraPosition.bearing)
            var unwrappedTarget = startBearing + shortestBearingDelta(startBearing, targetHeading)
            if (abs(unwrappedTarget - startBearing) >= 0.5) {
                var gestureInterrupted = false
                val gestureListener = MapLibreMap.OnCameraMoveStartedListener { reason ->
                    if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                        gestureInterrupted = true
                    }
                }
                map.addOnCameraMoveStartedListener(gestureListener)
                try {
                    val startNanos = withFrameNanos { it }
                    val durationNanos = COMPASS_BEARING_TRANSITION_MS * 1_000_000L
                    while (isActive && !gestureInterrupted) {
                        val nowNanos = withFrameNanos { it }
                        if (gestureInterrupted) break
                        val fraction = ((nowNanos - startNanos).toFloat() / durationNanos.toFloat())
                            .coerceIn(0f, 1f)
                        val eased = FastOutSlowInEasing.transform(fraction)
                        val liveHeading = normalizeBearing(compassEngine.lastHeading.toDouble())
                        unwrappedTarget += shortestBearingDelta(unwrappedTarget, liveHeading)
                        val nextBearing = normalizeBearing(
                            startBearing + (unwrappedTarget - startBearing) * eased
                        )
                        map.moveCamera(CameraUpdateFactory.bearingTo(nextBearing))
                        if (fraction >= 1f) break
                    }
                } finally {
                    map.removeOnCameraMoveStartedListener(gestureListener)
                }
                if (gestureInterrupted) {
                    viewModel.setCompassTracking(false)
                    return@LaunchedEffect
                }
            }
        }

        // Toggle map rotation and centering based on button states
        locationComponent.cameraMode = targetCameraMode
    }

    LaunchedEffect(layerVisibility, mapTheme, loadedStyle) {
        val style = loadedStyle ?: return@LaunchedEffect
        if (appliedStyleCache.visibilityTheme != mapTheme) {
            syncSatelliteLayers(style, mapTheme, activeSatPmtilesPath, mapView)
        }
        if (appliedStyleCache.visibility != layerVisibility || appliedStyleCache.visibilityTheme != mapTheme) {
            applyLayerVisibility(style, layerVisibility, mapTheme)
            appliedStyleCache.visibility = layerVisibility
            appliedStyleCache.visibilityTheme = mapTheme
        }
    }

    LaunchedEffect(layerColors, mapTheme, loadedStyle) {
        val style = loadedStyle ?: return@LaunchedEffect
        val previousColors = appliedStyleCache.colors
        if (appliedStyleCache.colorsTheme != mapTheme || previousColors == null) {
            applyLayerGroups(style, ALL_STYLE_GROUPS, layerColors, mapTheme)
        } else {
            val changedGroups = layerColors.keys
                .filter { layerColors[it] != previousColors[it] }
                .mapTo(mutableSetOf()) { it.substringBefore(':') }
            if (changedGroups.isNotEmpty()) {
                applyLayerGroups(style, changedGroups, layerColors, mapTheme)
            }
        }
        appliedStyleCache.colors = layerColors
        appliedStyleCache.colorsTheme = mapTheme
    }

    LaunchedEffect(labelSizes, loadedStyle) {
        val style = loadedStyle ?: return@LaunchedEffect
        val previousSizes = appliedStyleCache.labelSizes
        if (previousSizes == null) {
            applyLabelSizeGroups(style, ALL_LABEL_SIZE_GROUPS, labelSizes)
        } else {
            val changedGroups = labelSizes.keys
                .filter { labelSizes[it] != previousSizes[it] }
                .mapTo(mutableSetOf()) { it.substringBefore(':') }
            if (changedGroups.isNotEmpty()) {
                applyLabelSizeGroups(style, changedGroups, labelSizes)
            }
        }
        appliedStyleCache.labelSizes = labelSizes
    }

    LaunchedEffect(
        radarState.product,
        radarState.tier2Product,
        radarState.loopMode,
        radarState.isPlaying,
        radarState.isTier2ZoomBand,
        radarState.frames,
        radarState.forecastFrames,
        radarState.activeFrame?.timestampKey,
        radarState.activeTier2Frame?.s3Key,
        radarState.isActiveFrameForecast,
        radarState.hasTier2Frames,
        radarState.windGeoJson,
        radarState.hasWindVectors,
        mapTheme,
        loadedStyle
    ) {
        val style = loadedStyle ?: return@LaunchedEffect
        syncRadarLayers(style, radarState, mapTheme, appliedRadarCache)
    }

    val latestMapZoom by rememberUpdatedState(mapZoom)
    val animateWindStreaks = loadedStyle != null &&
            radarState.hasWindVectors &&
            !isSettingsOpen &&
            mapZoom >= RADAR_CROSSFADE_START_ZOOM
    LaunchedEffect(loadedStyle, animateWindStreaks) {
        val style = loadedStyle ?: return@LaunchedEffect
        if (!animateWindStreaks) return@LaunchedEffect
        var loopProgress = 0f
        var lastNanos = withFrameNanos { it }
        var lastAppliedNanos = 0L
        while (isActive) {
            withFrameNanos { nowNanos ->
                val dtSec = ((nowNanos - lastNanos).coerceIn(0L, 50_000_000L)) / 1_000_000_000f
                lastNanos = nowNanos
                loopProgress = (loopProgress + dtSec * WIND_STREAK_LOOPS_PER_SECOND) % 1f
                if (appliedRadarCache.windVisible &&
                    (lastAppliedNanos == 0L || nowNanos - lastAppliedNanos >= WIND_STREAK_FRAME_INTERVAL_NANOS)
                ) {
                    lastAppliedNanos = nowNanos
                    applyWindStreakAnimationPhase(style, appliedRadarCache, loopProgress, latestMapZoom)
                }
            }
        }
    }

    LaunchedEffect(savedLocations, pendingSavedLocation, editingSavedLocation, showSavedLocationLabels, loadedStyle) {
        val style = loadedStyle ?: return@LaunchedEffect
        syncSavedLocationPins(
            style = style,
            savedLocations = savedLocations,
            pendingLocation = pendingSavedLocation,
            editingLocation = editingSavedLocation,
            showLabels = showSavedLocationLabels,
            layerColors = viewModel.layerColors.value,
            mapTheme = viewModel.mapTheme.value,
            labelSizes = viewModel.labelSizes.value,
            cache = appliedSavedLocationsCache
        )
    }

    DisposableEffect(lifecycleOwner, mapView, context) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        val trimMemoryProvider = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<OnTrimMemoryProvider>()
            .firstOrNull()
        val trimMemoryListener = Consumer<Int> { level ->
            radarViewModel.onTrimMemory(level)
            if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
                mapView.onLowMemory()
            }
        }
        trimMemoryProvider?.addOnTrimMemoryListener(trimMemoryListener)

        onDispose {
            trimMemoryProvider?.removeOnTrimMemoryListener(trimMemoryListener)
            mapInstance?.locationComponent
                ?.takeIf { it.isLocationComponentActivated }
                ?.let { locationComponent ->
                    locationComponent.removeOnCameraTrackingChangedListener(cameraTrackingListener)
                    locationComponent.compassEngine = null
                }
            compassEngine.release()
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val overlayColors = remember(mapTheme) {
        if (mapTheme == MapTheme.DARK) DARK_MAP_OVERLAY_COLORS else DEFAULT_MAP_OVERLAY_COLORS
    }

    CompositionLocalProvider(LocalMapOverlayColors provides overlayColors) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    if (rootHeightPx != coords.size.height) rootHeightPx = coords.size.height
                }
        ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                mapView.apply {
                    getMapAsync { map ->
                        mapInstance = map
                        map.uiSettings.isCompassEnabled = false // Hide native compass in favor of custom UI
                        map.uiSettings.isLogoEnabled = false
                        map.uiSettings.isAttributionEnabled = false

                        map.addOnCameraMoveListener {
                            val newBearing = map.cameraPosition.bearing.toFloat()
                            val bearingDiff = ((newBearing - mapBearing + 540f) % 360f) - 180f
                            if (abs(bearingDiff) >= 0.5f) {
                                mapBearing = newBearing
                            }

                            val quantizedZoom = round(map.cameraPosition.zoom.toFloat() * 10f) / 10f
                            if (quantizedZoom != mapZoom) {
                                mapZoom = quantizedZoom
                            }
                        }

                        map.addOnCameraIdleListener {
                            val pos = map.cameraPosition
                            val target = pos.target ?: return@addOnCameraIdleListener
                            val bounds = runCatching { map.projection.visibleRegion.latLngBounds }.getOrNull()
                            radarViewModel.onCameraIdle(
                                centerLat = target.latitude,
                                centerLon = target.longitude,
                                zoom = pos.zoom.toFloat(),
                                southLat = bounds?.latitudeSouth,
                                westLon = bounds?.longitudeWest,
                                northLat = bounds?.latitudeNorth,
                                eastLon = bounds?.longitudeEast
                            )
                        }

                        map.addOnMapLongClickListener { point ->
                            mapView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            viewModel.startSavingLocation(
                                latitude = point.latitude,
                                longitude = point.longitude,
                                zoom = map.cameraPosition.zoom
                            )
                            true
                        }

                        // Prevent zooming past configured bounds or panning past US coastline boundaries
                        map.setMinZoomPreference(MAP_MIN_ZOOM)
                        map.setMaxZoomPreference(MAP_MAX_ZOOM)
                        map.setLatLngBoundsForCameraTarget(USA_CAMERA_BOUNDS)
                        map.prefetchZoomDelta = 0
                        mapView.setMaximumFps(60)

                        map.cameraPosition = CameraPosition.Builder()
                            .target(LatLng(39.8283, -98.5795))
                            .zoom(4.5)
                            .build()

                        val popExpr = toNumber(coalesce(get("POP"), literal(0)))
                        val regionClassExpr = coalesce(get("featurecla"), get("FEATURECLA"), literal(""))

                        val styleBuilder = Style.Builder()
                            // Required SDF font glyphs for SymbolLayer text rendering initialized via base JSON
                            .fromJson("""{"version": 8, "sources": {}, "layers": [], "glyphs": "asset://fonts/{fontstack}/{range}.pbf"}""")
                            // MapLibre's native PMTiles C++ reader requires POSIX random file access
                            .withSource(VectorSource("usa-source", "pmtiles://file://$activePmtilesPath"))

                            // Default Base (Oceans/Background)
                            .withLayer(BackgroundLayer("bg").withProperties(PropertyFactory.backgroundColor("#55759A")))

                            // Polygons (Bottom layers)
                            .withLayer(FillLayer("states-fill", "usa-source").withSourceLayer("states").withProperties(
                                PropertyFactory.fillColor("#FFF8EA")
                            ))
                            .withLayer(
                                FillLayer("regions-fill", "usa-source")
                                    .withSourceLayer("regions")
                                    .withFilter(
                                        match(
                                            regionClassExpr,
                                            literal(false),
                                            stop("Plain", true),
                                            stop("Tundra", true),
                                            stop("Basin", true),
                                            stop("Plateau", true),
                                            stop("Desert", true),
                                            stop("Foothills", true),
                                            stop("Range/mtn", true),
                                            stop("Valley", true),
                                            stop("Delta", true),
                                            stop("Gorge", true)
                                        )
                                    )
                                    .withProperties(
                                        PropertyFactory.fillSortKey(
                                            match(
                                                regionClassExpr,
                                                literal(0f),
                                                stop("Plain", 1f),
                                                stop("Tundra", 2f),
                                                stop("Basin", 3f),
                                                stop("Plateau", 4f),
                                                stop("Desert", 5f),
                                                stop("Foothills", 6f),
                                                stop("Range/mtn", 7f),
                                                stop("Valley", 8f),
                                                stop("Delta", 9f),
                                                stop("Gorge", 10f)
                                            )
                                        ),
                                        PropertyFactory.fillColor(
                                            buildRegionsFillColorExpression(
                                                MapDisplayModel.LIGHT_LAYER_COLORS,
                                                MapTheme.LIGHT
                                            )
                                        ),
                                        PropertyFactory.fillOpacity(1.0f)
                                    )
                            )
                            .withLayer(FillLayer("urban-fill", "usa-source").withSourceLayer("urban_areas")
                                .apply { minZoom = 3.8f }
                                .withProperties(
                                    PropertyFactory.fillColor("#9E9E9E"),
                                    PropertyFactory.fillOpacity(
                                        interpolate(
                                            linear(),
                                            zoom(),
                                            stop(3.8f, 0.0f),
                                            stop(4.2f, 1.0f)
                                        )
                                    )
                                )
                            )
                            .withLayer(FillLayer("cities-fill", "usa-source").withSourceLayer("cities")
                                .apply { minZoom = 6.0f }
                                .withProperties(
                                    PropertyFactory.fillColor("#E8E8E8"),
                                    PropertyFactory.fillOpacity(
                                        interpolate(
                                            linear(),
                                            zoom(),
                                            stop(6.0f, 0.0f),
                                            stop(6.4f, 0.5f)
                                        )
                                    )
                                )
                            )
                            .withLayer(FillLayer("lakes-fill", "usa-source").withSourceLayer("lakes").withProperties(
                                PropertyFactory.fillColor("#98B2D9")
                            ))

                            // Lines (Middle layers)
                            .withLayer(LineLayer("rivers-line", "usa-source").withSourceLayer("rivers").withProperties(
                                PropertyFactory.lineColor("#98B2D9"),
                                PropertyFactory.lineWidth(1f)
                            ))
                            .withLayer(LineLayer("counties-line", "usa-source").withSourceLayer("counties")
                                .apply { minZoom = 5.0f }
                                .withProperties(
                                    PropertyFactory.lineColor("#947494"),
                                    PropertyFactory.lineWidth(0.5f),
                                    PropertyFactory.lineDasharray(arrayOf(2f, 2f)),
                                    PropertyFactory.lineOpacity(
                                        interpolate(
                                            linear(),
                                            zoom(),
                                            stop(5.0f, 0.0f),
                                            stop(5.4f, 1.0f)
                                        )
                                    )
                                )
                            )
                            .withLayer(LineLayer("cities-line", "usa-source").withSourceLayer("cities")
                                .apply { minZoom = 6.0f }
                                .withProperties(
                                    PropertyFactory.lineColor("#C0C0C0"),
                                    PropertyFactory.lineWidth(0.5f),
                                    PropertyFactory.lineDasharray(arrayOf(2f, 2f)),
                                    PropertyFactory.lineOpacity(
                                        interpolate(
                                            linear(),
                                            zoom(),
                                            stop(6.0f, 0.0f),
                                            stop(6.4f, 1.0f)
                                        )
                                    )
                                )
                            )
                            .withLayer(LineLayer("states-line", "usa-source").withSourceLayer("states").withProperties(
                                PropertyFactory.lineColor("#4C3C36"),
                                PropertyFactory.lineWidth(1.5f),
                                PropertyFactory.lineOpacity(0.40f)
                            ))
                            .withLayer(LineLayer("roads-casing", "usa-source").withSourceLayer("roads")
                                .apply { minZoom = 6.6f }
                                .withProperties(
                                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                                    PropertyFactory.lineColor(
                                        match(
                                            coalesce(get("class"), literal("")),
                                            literal("#7F7B75"),
                                            stop("Interstate", "#54504C"),
                                            stop("Federal", "#746654"),
                                            stop("State", "#7F7B75")
                                        )
                                    ),
                                    PropertyFactory.lineWidth(
                                        match(
                                            coalesce(get("class"), literal("")),
                                            literal(2.1f),
                                            stop("Interstate", 3.8f),
                                            stop("Federal", 2.8f),
                                            stop("State", 2.1f)
                                        )
                                    ),
                                    PropertyFactory.lineOpacity(
                                        interpolate(
                                            linear(),
                                            zoom(),
                                            stop(6.6f, 0.0f),
                                            stop(7.0f, 1.0f)
                                        )
                                    )
                                )
                            )
                            .withLayer(LineLayer("roads-line", "usa-source").withSourceLayer("roads")
                                .apply { minZoom = 6.6f }
                                .withProperties(
                                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                                    PropertyFactory.lineColor(
                                        match(
                                            coalesce(get("class"), literal("")),
                                            literal("#F2EEC1"),
                                            stop("Interstate", "#D89F9F"),
                                            stop("Federal", "#E6B17D"),
                                            stop("State", "#F2EEC1")
                                        )
                                    ),
                                    PropertyFactory.lineWidth(
                                        match(
                                            coalesce(get("class"), literal("")),
                                            literal(1.1f),
                                            stop("Interstate", 2.4f),
                                            stop("Federal", 1.6f),
                                            stop("State", 1.1f)
                                        )
                                    ),
                                    PropertyFactory.lineOpacity(
                                        interpolate(
                                            linear(),
                                            zoom(),
                                            stop(6.6f, 0.0f),
                                            stop(7.0f, 1.0f)
                                        )
                                    )
                                )
                            )

                            // Symbols (Top layers)
                            .withLayer(SymbolLayer("roads-labels", "usa-source").withSourceLayer("roads")
                                .withFilter(all(has("number"), neq(get("number"), literal(""))))
                                .apply { minZoom = 6.6f }
                                .withProperties(
                                    PropertyFactory.textField(
                                        switchCase(
                                            all(has("prefix"), neq(get("prefix"), literal(""))),
                                            concat(get("prefix"), literal("-"), get("number")),
                                            get("number")
                                        )
                                    ),
                                    PropertyFactory.textFont(arrayOf("Noto Sans Regular")),
                                    PropertyFactory.textSize(
                                        match(
                                            coalesce(get("class"), literal("")),
                                            literal(10f),
                                            stop("Interstate", 12f),
                                            stop("Federal", 11f),
                                            stop("State", 10f)
                                        )
                                    ),
                                    PropertyFactory.textColor(
                                        match(
                                            coalesce(get("class"), literal("")),
                                            literal("#8C7606"),
                                            stop("Interstate", "#AE2A2A"),
                                            stop("Federal", "#9C841A"),
                                            stop("State", "#8C7606")
                                        )
                                    ),
                                    PropertyFactory.textHaloColor("#FFFFFF"),
                                    PropertyFactory.textHaloWidth(1.5f),
                                    PropertyFactory.symbolPlacement(Property.SYMBOL_PLACEMENT_LINE),
                                    PropertyFactory.symbolSpacing(300f),
                                    PropertyFactory.textRotationAlignment(Property.TEXT_ROTATION_ALIGNMENT_VIEWPORT),
                                    PropertyFactory.textOpacity(
                                        interpolate(
                                            linear(),
                                            zoom(),
                                            stop(6.6f, 0.0f),
                                            stop(7.0f, 1.0f)
                                        )
                                    )
                                )
                            )
                            .withLayer(createCityLabelLayer("cities-labels-t5", lt(popExpr, literal(5000)), 8.4f, 9.8f, 10f))
                            .withLayer(createCityLabelLayer("cities-labels-t4", all(gte(popExpr, literal(5000)), lt(popExpr, literal(25000))), 7.2f, 8.6f, 11f))
                            .withLayer(createCityLabelLayer("cities-labels-t3", all(gte(popExpr, literal(25000)), lt(popExpr, literal(100000))), 6.0f, 7.4f, 12f))
                            .withLayer(createCityLabelLayer("cities-labels-t2", all(gte(popExpr, literal(100000)), lt(popExpr, literal(500000))), 4.8f, 6.2f, 13f))
                            .withLayer(createCityLabelLayer("cities-labels-t1", gte(popExpr, literal(500000)), 4.2f, 5.4f, 14f))
                            .withLayer(SymbolLayer("statenames-points", "usa-source").withSourceLayer("states_points")
                                .apply { maxZoom = 7.7f }
                                .withProperties(
                                    PropertyFactory.textField(coalesce(get("name"), get("NAME"))),
                                    PropertyFactory.textFont(arrayOf("Noto Sans Regular")),
                                    PropertyFactory.textSize(14f),
                                    PropertyFactory.textTransform(Property.TEXT_TRANSFORM_UPPERCASE),
                                    PropertyFactory.textLetterSpacing(0.15f),
                                    PropertyFactory.textColor("#4A3B32"),
                                    PropertyFactory.textHaloColor("#FFFFFF"),
                                    PropertyFactory.textHaloWidth(2f),
                                    PropertyFactory.textOpacity(
                                        interpolate(
                                            linear(),
                                            zoom(),
                                            stop(7.2f, 1.0f),
                                            stop(7.7f, 0.0f)
                                        )
                                    ),
                                    PropertyFactory.symbolPlacement(Property.SYMBOL_PLACEMENT_POINT)
                                )
                            )

                        map.setStyle(styleBuilder) { style ->
                            val initialVisibility = viewModel.layerVisibility.value
                            val initialTheme = viewModel.mapTheme.value
                            val initialColors = viewModel.layerColors.value
                            val initialLabelSizes = viewModel.labelSizes.value
                            syncSatelliteLayers(style, initialTheme, activeSatPmtilesPath, mapView)
                            applyLayerVisibility(style, initialVisibility, initialTheme)
                            applyLayerGroups(style, ALL_STYLE_GROUPS, initialColors, initialTheme)
                            applyLabelSizeGroups(style, ALL_LABEL_SIZE_GROUPS, initialLabelSizes)
                            appliedStyleCache.visibility = initialVisibility
                            appliedStyleCache.visibilityTheme = initialTheme
                            appliedStyleCache.colors = initialColors
                            appliedStyleCache.colorsTheme = initialTheme
                            appliedStyleCache.labelSizes = initialLabelSizes
                            loadedStyle = style
                            val camPos = map.cameraPosition
                            camPos.target?.let { target ->
                                val bounds = runCatching { map.projection.visibleRegion.latLngBounds }.getOrNull()
                                radarViewModel.onCameraIdle(
                                    centerLat = target.latitude,
                                    centerLon = target.longitude,
                                    zoom = camPos.zoom.toFloat(),
                                    southLat = bounds?.latitudeSouth,
                                    westLon = bounds?.longitudeWest,
                                    northLat = bounds?.latitudeNorth,
                                    eastLon = bounds?.longitudeEast
                                )
                            }
                        }
                    }
                }
            }
        )

            if (DEV_OVERLAY_CONFIG.showLayersMenu) Box(modifier = Modifier.padding(16.dp)) {
            Button(onClick = {
                editingStyleKey = null
                editingSizeKey = null
                menuExpanded = true
            }) {
                Text("Layers")
            }
                DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                modifier = Modifier.widthIn(min = 280.dp, max = 350.dp)
            ) {
                Text(
                    text = "Theme: ${mapTheme.displayName}",
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
                HorizontalDivider(modifier = Modifier.padding(bottom = 4.dp))
                layerVisibility.forEach { (layerId, isVisible) ->
                    val entries = MapDisplayModel.LAYER_STYLE_DEFINITIONS[layerId].orEmpty()
                    val sizeEntries = MapDisplayModel.LAYER_LABEL_SIZE_DEFINITIONS[layerId].orEmpty()
                    if (entries.size <= 1 && sizeEntries.isEmpty()) {
                        val entry = entries.firstOrNull()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.toggleLayer(layerId) }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = isVisible,
                                onCheckedChange = null
                            )
                            Text(
                                text = layerId,
                                fontSize = 13.sp,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 6.dp, end = 8.dp)
                            )
                            if (entry != null) {
                                val config = layerColors[entry.key]
                                    ?: MapDisplayModel.defaultColorFor(mapTheme, entry.key)
                                ColorCodeChip(
                                    config = config,
                                    onClick = {
                                        menuExpanded = false
                                        editingSizeKey = null
                                        editingStyleKey = entry.key
                                    }
                                )
                            }
                        }
                    } else {
                        val isExpanded = expandedGroups[layerId] == true
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.toggleLayer(layerId) }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = isVisible,
                                onCheckedChange = null
                            )
                            Text(
                                text = layerId,
                                fontSize = 13.sp,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 6.dp)
                            )
                            IconButton(
                                onClick = { expandedGroups[layerId] = !isExpanded },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = if (isExpanded) AppIcons.KeyboardArrowUp else AppIcons.KeyboardArrowDown,
                                    contentDescription = if (isExpanded) "Collapse $layerId" else "Expand $layerId"
                                )
                            }
                        }
                        if (isExpanded) {
                            entries.forEach { entry ->
                                val config = layerColors[entry.key]
                                    ?: MapDisplayModel.defaultColorFor(mapTheme, entry.key)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            menuExpanded = false
                                            editingSizeKey = null
                                            editingStyleKey = entry.key
                                        }
                                        .padding(start = 42.dp, end = 8.dp, top = 3.dp, bottom = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = entry.label,
                                        fontSize = 12.sp,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp)
                                    )
                                    ColorCodeChip(
                                        config = config,
                                        onClick = {
                                            menuExpanded = false
                                            editingSizeKey = null
                                            editingStyleKey = entry.key
                                        }
                                    )
                                }
                            }
                            sizeEntries.forEach { sizeEntry ->
                                val currentSize = labelSizes[sizeEntry.key]
                                    ?: MapDisplayModel.defaultLabelSizeFor(sizeEntry.key)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 42.dp, end = 8.dp, top = 3.dp, bottom = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = sizeEntry.label,
                                        fontSize = 12.sp,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp)
                                    )
                                    LabelSizeStepper(
                                        value = currentSize,
                                        min = sizeEntry.min,
                                        max = sizeEntry.max,
                                        onDecrement = { viewModel.stepLabelSize(sizeEntry.key, -sizeEntry.step) },
                                        onIncrement = { viewModel.stepLabelSize(sizeEntry.key, sizeEntry.step) },
                                        onEditClick = {
                                            menuExpanded = false
                                            editingStyleKey = null
                                            editingSizeKey = sizeEntry.key
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = {
                        val multiKeys = layerVisibility.keys.filter { layerId ->
                            val entries = MapDisplayModel.LAYER_STYLE_DEFINITIONS[layerId].orEmpty()
                            val sizeEntries = MapDisplayModel.LAYER_LABEL_SIZE_DEFINITIONS[layerId].orEmpty()
                            entries.size > 1 || sizeEntries.isNotEmpty()
                        }
                        val allExpanded = multiKeys.all { expandedGroups[it] == true }
                        multiKeys.forEach { expandedGroups[it] = !allExpanded }
                    }) {
                        Text("Expand/Collapse All", fontSize = 12.sp)
                    }
                    TextButton(onClick = { viewModel.resetAllLabelSizes() }) {
                        Text("Reset Sizes", fontSize = 12.sp)
                    }
                }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { viewModel.resetAllLayerColors() }) {
                            Text("Reset ${mapTheme.displayName} Colors", fontSize = 12.sp)
                        }
                    }
                }
        }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(top = 8.dp, start = 16.dp),
                contentAlignment = Alignment.TopStart
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .background(overlayColors.refreshBg, shape = RoundedCornerShape(8.dp))
                        .clickable { isSettingsOpen = true },
                    contentAlignment = Alignment.Center
                ) {
                Icon(
                    imageVector = AppIcons.MoreVert,
                    contentDescription = "Settings",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

            SavedLocationsButton(
                savedLocations = savedLocations,
                isHintDismissed = isSavedLocationsHintDismissed,
                showLabels = showSavedLocationLabels,
                onDismissHint = { viewModel.dismissSavedLocationsHint() },
                onToggleShowLabels = { viewModel.toggleShowSavedLocationLabels() },
                onSelectLocation = { location ->
                val map = mapInstance ?: return@SavedLocationsButton
                if (isLocationTrackingEnabled) {
                    viewModel.setLocationTracking(false)
                    map.locationComponent
                        .takeIf { it.isLocationComponentActivated }
                        ?.let { locationComponent ->
                            locationComponent.cameraMode = if (isCompassTrackingEnabled) {
                                CameraMode.NONE_COMPASS
                            } else {
                                CameraMode.NONE
                            }
                        }
                }
                    val clampedZoom = location.zoom.coerceIn(MAP_MIN_ZOOM, MAP_MAX_ZOOM)
                    if (clampedZoom >= RADAR_LOCAL_MODE_ZOOM) {
                        radarViewModel.onLocalZoomRequested(location.latitude, location.longitude, clampedZoom.toFloat())
                    }
                    val targetPosition = CameraPosition.Builder(map.cameraPosition)
                        .target(LatLng(location.latitude, location.longitude))
                        .zoom(clampedZoom)
                        .build()
                map.animateCamera(
                    CameraUpdateFactory.newCameraPosition(targetPosition),
                    SAVED_LOCATION_CAMERA_DURATION_MS
                )
            },
            onEditLocation = { viewModel.startEditingSavedLocation(it) },
            onDeleteLocation = { viewModel.deleteSavedLocation(it.id) },
            modifier = Modifier
                .fillMaxSize()
                .zIndex(10f)
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = 8.dp, end = 16.dp),
            contentAlignment = Alignment.TopEnd
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (DEV_OVERLAY_CONFIG.showZoomReadout) {
                    ZoomReadout(zoomProvider = { mapZoom })
                }
                RadarLegendButton(
                    zoomProvider = { mapZoom },
                    nationalProduct = radarState.product,
                    localProduct = radarState.tier2Product
                )
            }
        }

        val isLeftToolbar = sideToolbarSide == SideToolbarSide.LEFT
        val statusBarTopPx = WindowInsets.statusBars.getTop(density).toFloat()
        val navBarBottomPx = WindowInsets.navigationBars.getBottom(density).toFloat()
        val clearancePx = with(density) { SIDE_TOOLBAR_VERTICAL_CLEARANCE.toPx() }
        val minToolbarTopY = statusBarTopPx + with(density) { (8.dp + 32.dp).toPx() } + clearancePx
        val bottomDockReservePx = navBarBottomPx + with(density) {
            (48.dp + 60.dp + 6.dp).toPx() + maxOf(38.dp.toPx(), 26.sp.toPx() + 16.dp.toPx())
        }
        val hasMeasuredBounds = rootHeightPx > 0 && sideToolbarHeightPx > 0
        val maxToolbarTopY = if (hasMeasuredBounds) {
            (rootHeightPx - bottomDockReservePx - clearancePx - sideToolbarHeightPx).coerceAtLeast(minToolbarTopY)
        } else {
            minToolbarTopY
        }
        val sideToolbarTopY = if (hasMeasuredBounds) {
            minToolbarTopY + (maxToolbarTopY - minToolbarTopY) * sideToolbarVerticalFraction.coerceIn(0f, 1f)
        } else {
            0f
        }
        val dragScale by animateFloatAsState(
            targetValue = if (isDraggingSideToolbar) 1.03f else 1f,
            animationSpec = tween(durationMillis = 150),
            label = "side_toolbar_drag_scale"
        )
        val latestMinToolbarTopY by rememberUpdatedState(minToolbarTopY)
        val latestMaxToolbarTopY by rememberUpdatedState(maxToolbarTopY)
        val latestSideToolbarTopY by rememberUpdatedState(sideToolbarTopY)
        val toolbarDragModifier = Modifier.sideToolbarVerticalDrag(
            hapticFeedback = hapticFeedback,
            minTopYProvider = { latestMinToolbarTopY },
            maxTopYProvider = { latestMaxToolbarTopY },
            currentTopYProvider = { latestSideToolbarTopY },
            onDragStateChange = { isDraggingSideToolbar = it },
            onFractionChange = { viewModel.updateSideToolbarVerticalFraction(it, persist = false) },
            onFractionCommit = { viewModel.persistSideToolbarVerticalFraction() }
        )

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = if (isLeftToolbar) Alignment.TopStart else Alignment.TopEnd
        ) {
            Column(
                modifier = Modifier
                    .offset { IntOffset(x = 0, y = sideToolbarTopY.roundToInt()) }
                    .padding(
                        start = if (isLeftToolbar) 16.dp else 0.dp,
                        end = if (isLeftToolbar) 0.dp else 16.dp
                    )
                    .onGloballyPositioned { coords ->
                        if (sideToolbarHeightPx != coords.size.height) {
                            sideToolbarHeightPx = coords.size.height
                        }
                    }
                    .graphicsLayer {
                        alpha = if (hasMeasuredBounds || (rootHeightPx > 0 && sideToolbarHeightPx > 0)) 1f else 0f
                        scaleX = dragScale
                        scaleY = dragScale
                        transformOrigin = TransformOrigin(if (isLeftToolbar) 0f else 1f, 0.5f)
                    },
                horizontalAlignment = if (isLeftToolbar) Alignment.Start else Alignment.End,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(
                    modifier = Modifier
                        .then(toolbarDragModifier)
                        .padding(bottom = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SideToolbarDragHandle(isDragging = isDraggingSideToolbar)
                    IconButton(
                        onClick = {
                            editingStyleKey = null
                            viewModel.toggleMapTheme()
                        },
                        modifier = Modifier.background(overlayColors.toolbarBg, shape = RoundedCornerShape(8.dp))
                    ) {
                        Icon(
                            imageVector = when (mapTheme) {
                                MapTheme.LIGHT -> AppIcons.LightMode
                                MapTheme.DARK -> AppIcons.DarkMode
                                MapTheme.SATELLITE -> AppIcons.Satellite
                            },
                            contentDescription = when (mapTheme) {
                                MapTheme.LIGHT -> "Switch to Dark Theme"
                                MapTheme.DARK -> "Switch to Satellite Theme"
                                MapTheme.SATELLITE -> "Switch to Light Theme"
                            },
                            tint = Color.White
                        )
                    }
                    IconButton(
                        onClick = { mapInstance?.animateCamera(CameraUpdateFactory.zoomBy(MAP_ZOOM_BUTTON_STEP)) },
                        modifier = Modifier.background(overlayColors.toolbarBg, shape = RoundedCornerShape(8.dp))
                    ) {
                        Text("+", color = Color.White, style = MaterialTheme.typography.titleLarge)
                    }
                    IconButton(
                        onClick = { mapInstance?.animateCamera(CameraUpdateFactory.zoomBy(-MAP_ZOOM_BUTTON_STEP)) },
                        modifier = Modifier.background(overlayColors.toolbarBg, shape = RoundedCornerShape(8.dp))
                    ) {
                        Text("-", color = Color.White, style = MaterialTheme.typography.titleLarge)
                    }
                    IconButton(
                        onClick = {
                            if (!isLocationTrackingEnabled) {
                                if (hasLocationPermission) {
                                    viewModel.setLocationTracking(true)
                                } else {
                                    permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                                }
                            } else {
                                // Only disable the camera tracking lock, leave icon and compass alone
                                viewModel.setLocationTracking(false)
                            }
                        },
                        modifier = Modifier.background(
                            if (isLocationTrackingEnabled) overlayColors.toolbarActiveBg else overlayColors.toolbarBg,
                            shape = RoundedCornerShape(8.dp)
                        )
                    ) {
                        Icon(
                            imageVector = AppIcons.LocationTarget,
                            contentDescription = "Toggle Location",
                            tint = Color.White
                        )
                    }
                    CompassButton(
                        isCompassTrackingEnabled = isCompassTrackingEnabled,
                        bearingProvider = { mapBearing },
                        onClick = {
                            if (isCompassTrackingEnabled) {
                                viewModel.setCompassTracking(false)
                                mapInstance?.animateCamera(CameraUpdateFactory.bearingTo(0.0))
                            } else {
                                if (hasLocationPermission) {
                                    viewModel.setCompassTracking(true)
                                    viewModel.setLocationTracking(true)
                                } else {
                                    permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                                }
                            }
                        }
                    )
                    RadarScaleToggleButton(
                        zoomProvider = { mapZoom },
                        onSelectNational = {
                            mapInstance?.animateCamera(CameraUpdateFactory.zoomTo(RADAR_NATIONAL_ZOOM_TARGET))
                        },
                        onSelectLocal = {
                            mapInstance?.let { map ->
                                map.cameraPosition.target?.let { target ->
                                    radarViewModel.onLocalZoomRequested(
                                        target.latitude,
                                        target.longitude,
                                        RADAR_LOCAL_ZOOM_TARGET.toFloat()
                                    )
                                }
                                map.animateCamera(CameraUpdateFactory.zoomTo(RADAR_LOCAL_ZOOM_TARGET))
                            }
                        }
                    )
                }
                RadarSourceSelector(
                    zoomProvider = { mapZoom },
                    nationalProduct = radarState.product,
                    localProduct = radarState.tier2Product,
                    onSelectNationalProduct = { radarViewModel.setProduct(it) },
                    onSelectLocalProduct = { radarViewModel.setTier2Product(it) },
                    isLeftAligned = isLeftToolbar,
                    modifier = toolbarDragModifier
                )
            }
        }

        val activeEditKey = editingStyleKey
        val activeEntry = activeEditKey?.let { MapDisplayModel.findStyleEntry(it) }
        if (activeEntry != null) {
            val (parentLayerId, meta) = activeEntry
            val defaultConfig = MapDisplayModel.defaultColorFor(mapTheme, meta.key)
            val currentConfig = layerColors[meta.key] ?: defaultConfig
            DevColorPickerPanel(
                mapTheme = mapTheme,
                parentLayerId = parentLayerId,
                meta = meta,
                defaultConfig = defaultConfig,
                currentConfig = currentConfig,
                onColorChange = { updated, persist -> viewModel.updateLayerColor(meta.key, updated, persist) },
                onColorCommit = { viewModel.persistLayerColor(meta.key) },
                onReset = { viewModel.resetLayerColor(meta.key) },
                onDismiss = { editingStyleKey = null },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(12.dp)
            )
        }

        val activeSizeKey = editingSizeKey
        val activeSizeEntry = activeSizeKey?.let { MapDisplayModel.findLabelSizeEntry(it) }
        if (activeSizeEntry != null) {
            val (parentLayerId, meta) = activeSizeEntry
            val defaultSize = MapDisplayModel.defaultLabelSizeFor(meta.key)
            val currentSize = labelSizes[meta.key] ?: defaultSize
            DevLabelSizePickerPanel(
                parentLayerId = parentLayerId,
                meta = meta,
                currentSize = currentSize,
                onSizeChange = { updated, persist -> viewModel.updateLabelSize(meta.key, updated, persist) },
                onSizeCommit = { viewModel.persistLabelSize(meta.key) },
                onReset = { viewModel.resetLabelSize(meta.key) },
                onDismiss = { editingSizeKey = null },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(12.dp)
            )
        }

        if (activeEntry == null && activeSizeEntry == null) {
            RadarControlDock(
                state = radarState,
                currentZoom = mapZoom,
                isLeftToolbar = isLeftToolbar,
                onTogglePlay = { radarViewModel.togglePlaying() },
                onCycleLoopMode = { radarViewModel.cycleLoopMode() },
                onSeekFrame = { radarViewModel.seekToFrameIndex(it) },
                onRefresh = { radarViewModel.refreshNow() },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 48.dp)
            )
        }

        pendingSavedLocation?.let { pending ->
            key(pending.latitude, pending.longitude) {
                SaveNewLocationDialog(
                    title = "Save New Location",
                    initialName = "",
                    selectedColorHex = pending.colorHex,
                    onSelectColor = { viewModel.updatePendingSavedLocationColor(it) },
                    onSave = { name -> viewModel.commitPendingSavedLocation(name) },
                    onCancel = { viewModel.cancelSavingLocation() }
                )
            }
        }

        editingSavedLocation?.let { editing ->
            key(editing.id) {
                SaveNewLocationDialog(
                    title = "Edit ${editing.name}",
                    initialName = editing.name,
                    selectedColorHex = editing.colorHex,
                    onSelectColor = { viewModel.updateEditingSavedLocationColor(it) },
                    onSave = { name -> viewModel.commitEditingSavedLocation(name) },
                    onCancel = { viewModel.cancelEditingSavedLocation() }
                )
            }
        }

        val updateInfo = availableUpdate
        if (showUpdatePrompt && updateInfo != null) {
            UpdateAvailableDialog(
                onDownload = {
                    viewModel.dismissUpdatePrompt()
                    runCatching { uriHandler.openUri(updateInfo.releaseUrl) }
                },
                onCancel = { viewModel.dismissUpdatePrompt() }
            )
        }

        AnimatedVisibility(
            visible = isSettingsOpen,
            enter = fadeIn(animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)),
            exit = fadeOut(animationSpec = tween(durationMillis = 150, easing = FastOutLinearInEasing)),
            modifier = Modifier
                .fillMaxSize()
                .zIndex(20f)
        ) {
            SettingsScreen(
                sideToolbarSide = sideToolbarSide,
                onSelectSideToolbarSide = { viewModel.setSideToolbarSide(it) },
                pastFrameCount = radarState.pastFrameCount,
                onSelectPastFrameCount = { radarViewModel.setPastFrameCount(it) },
                futureFrameCount = radarState.futureFrameCount,
                onSelectFutureFrameCount = { radarViewModel.setFutureFrameCount(it) },
                availableUpdate = availableUpdate,
                onOpenGplLicense = { viewModel.openGplLicenseDialog() },
                onBack = {
                    viewModel.dismissGplLicenseDialog()
                    isSettingsOpen = false
                }
            )
        }

            if (isGplLicenseDialogVisible) {
                GplLicenseDialog(
                    paragraphs = gplLicenseParagraphs,
                    onDismiss = { viewModel.dismissGplLicenseDialog() }
                )
            }
        }
    }
}

private data class Tier1LayerSpec(
    val visible: Boolean,
    val baseOpacity: Float,
    val crossfade: Boolean,
    val isPreload: Boolean
)

private data class DesiredTier1Layer(
    val sourceId: String,
    val tile: RadarRegionalTile,
    val isActive: Boolean,
    val isPreload: Boolean,
    val isForecast: Boolean
)

private class AppliedRadarCache {
    val activeLayerIds = LinkedHashMap<String, String>()
    val appliedSpecs = HashMap<String, Tier1LayerSpec>()
    var tier2FrameKey: String? = null
    var tier2Visible: Boolean = false
    var windGeoJson: String? = null
    var windVisible: Boolean = false
    var windIconsRegistered: Boolean = false
    var windStreaksRegistered: Boolean = false
    var windStreaksLightOutline: Boolean? = null
    val windStreakLayers = arrayOfNulls<SymbolLayer>(WIND_STREAK_FRAME_COUNT)
    val windStreakAppliedAlpha = FloatArray(WIND_STREAK_FRAME_COUNT) { -1f }
    val windStreakAppliedZoomExpr = BooleanArray(WIND_STREAK_FRAME_COUNT)
}

private class AppliedSavedLocationsCache {
    val registeredPinImageIds = HashSet<String>()
    var lastGeoJson: String? = null
}

private const val SAVED_LOCATIONS_SOURCE_ID = "saved-locations-src"
private const val SAVED_LOCATIONS_LAYER_ID = "saved-locations-lyr"
private const val SAVED_LOCATION_LABEL_OFFSET_Y_EM = 0.25f
private const val SAVED_LOCATION_CAMERA_DURATION_MS = 900
private const val COMPASS_BEARING_TRANSITION_MS = 300L
private const val COMPASS_LOCATION_TRANSITION_MS = 750L

private fun moveBearingLayerBelowLocationDot(style: Style) {
    val existingBearingLayer = style.getLayer(LocationComponentConstants.BEARING_LAYER) as? SymbolLayer
        ?: return
    val anchorLayerId = when {
        style.getLayer(LocationComponentConstants.SHADOW_LAYER) != null -> LocationComponentConstants.SHADOW_LAYER
        style.getLayer(LocationComponentConstants.BACKGROUND_LAYER) != null -> LocationComponentConstants.BACKGROUND_LAYER
        style.getLayer(LocationComponentConstants.FOREGROUND_LAYER) != null -> LocationComponentConstants.FOREGROUND_LAYER
        else -> return
    }

    val sourceId = existingBearingLayer.sourceId
    val properties = mutableListOf<PropertyValue<*>>(
        PropertyFactory.iconAllowOverlap(existingBearingLayer.iconAllowOverlap.value ?: true),
        PropertyFactory.iconIgnorePlacement(existingBearingLayer.iconIgnorePlacement.value ?: true),
        PropertyFactory.iconRotationAlignment(
            existingBearingLayer.iconRotationAlignment.value ?: Property.ICON_ROTATION_ALIGNMENT_MAP
        ),
        PropertyFactory.visibility(existingBearingLayer.visibility.value ?: Property.NONE)
    )

    existingBearingLayer.iconPitchAlignment.value?.let {
        properties.add(PropertyFactory.iconPitchAlignment(it))
    }

    val iconImageProp = existingBearingLayer.iconImage
    val iconImageExpr = iconImageProp.expression
    when {
        iconImageExpr != null -> properties.add(PropertyFactory.iconImage(iconImageExpr))
        iconImageProp.isValue && iconImageProp.value != null ->
            properties.add(PropertyFactory.iconImage(iconImageProp.value))
        else -> properties.add(PropertyFactory.iconImage(get("mapbox-property-bearing-icon")))
    }

    val iconRotateProp = existingBearingLayer.iconRotate
    val iconRotateExpr = iconRotateProp.expression
    when {
        iconRotateExpr != null -> properties.add(PropertyFactory.iconRotate(iconRotateExpr))
        iconRotateProp.isValue && iconRotateProp.value != null ->
            properties.add(PropertyFactory.iconRotate(iconRotateProp.value))
        else -> properties.add(PropertyFactory.iconRotate(get("mapbox-property-compass-bearing")))
    }

    val iconSizeProp = existingBearingLayer.iconSize
    val iconSizeExpr = iconSizeProp.expression
    when {
        iconSizeExpr != null -> properties.add(PropertyFactory.iconSize(iconSizeExpr))
        iconSizeProp.isValue && iconSizeProp.value != null ->
            properties.add(PropertyFactory.iconSize(iconSizeProp.value))
    }

    if (!style.removeLayer(LocationComponentConstants.BEARING_LAYER)) return
    val reorderedBearingLayer = SymbolLayer(LocationComponentConstants.BEARING_LAYER, sourceId)
        .withProperties(*properties.toTypedArray())
    style.addLayerBelow(reorderedBearingLayer, anchorLayerId)
}

private fun normalizeBearing(bearing: Double): Double = ((bearing % 360.0) + 360.0) % 360.0

private fun shortestBearingDelta(from: Double, to: Double): Double =
    ((normalizeBearing(to) - normalizeBearing(from) + 540.0) % 360.0) - 180.0
private const val LOCATION_PIN_PATH_DATA =
    "M12,2 C8.13,2 5,5.13 5,9 c0,5.25 7,13 7,13 s7,-7.75 7,-13 c0,-3.87 -3.13,-7 -7,-7 z " +
            "M12,11.5 c-1.38,0 -2.5,-1.12 -2.5,-2.5 s1.12,-2.5 2.5,-2.5 s2.5,1.12 2.5,2.5 s-1.12,2.5 -2.5,2.5 z"

private const val RADAR_ANCHOR_LAYER_ID = "rivers-line"
private const val RADAR_WIND_ANCHOR_LAYER_ID = "roads-labels"
private const val RADAR_TIER2_SOURCE_ID = "radar-t2-src"
private const val RADAR_TIER2_LAYER_ID = "radar-t2-lyr"
private const val RADAR_WIND_SOURCE_ID = "radar-wind-src"
private const val RADAR_WIND_LAYER_ID = "radar-wind-lyr"
private const val RADAR_WIND_STREAK_LAYER_PREFIX = "radar-wind-streak-lyr-"
private const val WIND_STREAK_FRAME_COUNT = WindVectorClient.PHASE_SLOT_COUNT
private const val WIND_STREAK_PEAK_OPACITY = 1.0f
private const val WIND_STREAK_LOOPS_PER_SECOND = 0.68f
private const val WIND_STREAK_FRAME_INTERVAL_NANOS = 10_000_000L
private val ZERO_ICON_OPACITY_PROP = PropertyFactory.iconOpacity(0.0f)
private const val RADAR_FULL_OPACITY = 1.0f
private const val RADAR_PRELOAD_OPACITY = 0.001f
private const val RADAR_CROSSFADE_START_ZOOM = 7.4f
private const val RADAR_CROSSFADE_END_ZOOM = 8.0f
private const val RADAR_LOCAL_MODE_ZOOM = 8.0f
private const val RADAR_NATIONAL_ZOOM_TARGET = 4.2
private const val RADAR_LOCAL_ZOOM_TARGET = 8.4
private const val HRRR_FORECAST_MAX_ZOOM = 7.0f
private const val TIER1_PLAYING_LOOKAHEAD = 3
private const val MAX_RETAINED_TIER1_LAYERS = 84

private data class DevOverlayConfig(
    val showLayersMenu: Boolean = false,
    val showZoomReadout: Boolean = false
)

private val DEV_OVERLAY_CONFIG = DevOverlayConfig()

private val SIDE_TOOLBAR_VERTICAL_CLEARANCE = 12.dp
private val RADAR_TOOLBAR_BG = Color(0xE61A1E24)
private val RADAR_TOOLBAR_ACTIVE_BG = Color(0xE637414D)
private val RADAR_REFRESH_BG = Color(0x731A1E24)

private data class MapOverlayColors(
    val toolbarBg: Color,
    val toolbarActiveBg: Color,
    val refreshBg: Color,
    val dragHandleIdleBg: Color,
    val cardFrontBg: Color,
    val cardMidBg: Color,
    val cardBackBg: Color
)

private val DEFAULT_MAP_OVERLAY_COLORS = MapOverlayColors(
    toolbarBg = RADAR_TOOLBAR_BG,
    toolbarActiveBg = RADAR_TOOLBAR_ACTIVE_BG,
    refreshBg = RADAR_REFRESH_BG,
    dragHandleIdleBg = Color(0x4D1A1E24),
    cardFrontBg = Color(0xF01C2229),
    cardMidBg = Color(0x8011151A),
    cardBackBg = Color(0x520A0D11)
)

private val DARK_MAP_OVERLAY_COLORS = MapOverlayColors(
    toolbarBg = Color(0xE62E353F),
    toolbarActiveBg = Color(0xE6485361),
    refreshBg = Color(0x732E353F),
    dragHandleIdleBg = Color(0x4D2E353F),
    cardFrontBg = Color(0xF0313944),
    cardMidBg = Color(0x80252B33),
    cardBackBg = Color(0x521C2128)
)

private val LocalMapOverlayColors = compositionLocalOf { DEFAULT_MAP_OVERLAY_COLORS }

private val ZERO_TRANSITION = TransitionOptions(0L, 0L)
private val HIDDEN_TIER1_SPEC = Tier1LayerSpec(visible = false, baseOpacity = 0.0f, crossfade = false, isPreload = false)

private val RADAR_LOCAL_TIME_FORMAT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("h:mm a", Locale.US)

private fun syncRadarLayers(
    style: Style,
    radarState: RadarUiState,
    mapTheme: MapTheme,
    cache: AppliedRadarCache
) {
    val tier2Frame = radarState.activeTier2Frame
    val hasTier2 = radarState.hasTier2Frames && tier2Frame != null && !radarState.isActiveFrameForecast
    val windGeoJson = radarState.windGeoJson
    val hasWind = radarState.hasWindVectors && !windGeoJson.isNullOrEmpty()
    val hasLocalOverlay = hasTier2 || hasWind

    if (hasTier2) {
        val q = tier2Frame.quad
        val latLngQuad = LatLngQuad(
            LatLng(q.nwLat, q.nwLon),
            LatLng(q.neLat, q.neLon),
            LatLng(q.seLat, q.seLon),
            LatLng(q.swLat, q.swLon)
        )
        val existingSource = style.getSource(RADAR_TIER2_SOURCE_ID) as? ImageSource
        if (existingSource == null) {
            style.addSource(ImageSource(RADAR_TIER2_SOURCE_ID, latLngQuad, tier2Frame.bitmap))
            cache.tier2FrameKey = tier2Frame.s3Key
        } else if (cache.tier2FrameKey != tier2Frame.s3Key) {
            existingSource.setCoordinates(latLngQuad)
            existingSource.setImage(tier2Frame.bitmap)
            cache.tier2FrameKey = tier2Frame.s3Key
        }

        val existingLayer = style.getLayer(RADAR_TIER2_LAYER_ID) as? RasterLayer
        if (existingLayer == null) {
            val t2Layer = RasterLayer(RADAR_TIER2_LAYER_ID, RADAR_TIER2_SOURCE_ID)
                .withProperties(
                    PropertyFactory.visibility(Property.VISIBLE),
                    PropertyFactory.rasterFadeDuration(0f),
                    PropertyFactory.rasterOpacity(
                        interpolate(
                            linear(),
                            zoom(),
                            stop(RADAR_CROSSFADE_START_ZOOM, 0.0f),
                            stop(RADAR_CROSSFADE_END_ZOOM, RADAR_FULL_OPACITY)
                        )
                    )
                )
            if (style.getLayer(RADAR_ANCHOR_LAYER_ID) != null) {
                style.addLayerBelow(t2Layer, RADAR_ANCHOR_LAYER_ID)
            } else {
                style.addLayer(t2Layer)
            }
            t2Layer.rasterOpacityTransition = ZERO_TRANSITION
            cache.tier2Visible = true
        } else if (!cache.tier2Visible) {
            existingLayer.setProperties(PropertyFactory.visibility(Property.VISIBLE))
            cache.tier2Visible = true
        }
    } else {
        hideTier2RadarLayer(style, cache)
    }

    if (hasWind) {
        ensureWindArrowImages(style, cache)
        ensureWindStreakImages(style, isLightOutline = mapTheme == MapTheme.LIGHT, cache = cache)
        val existingWindSource = style.getSource(RADAR_WIND_SOURCE_ID) as? GeoJsonSource
        if (existingWindSource == null) {
            style.addSource(GeoJsonSource(RADAR_WIND_SOURCE_ID, windGeoJson))
            cache.windGeoJson = windGeoJson
        } else if (cache.windGeoJson != windGeoJson) {
            existingWindSource.setGeoJson(windGeoJson)
            cache.windGeoJson = windGeoJson
        }

        val existingWindLayer = style.getLayer(RADAR_WIND_LAYER_ID) as? SymbolLayer
        if (existingWindLayer == null) {
            val windLayer = SymbolLayer(RADAR_WIND_LAYER_ID, RADAR_WIND_SOURCE_ID)
                .withProperties(
                    PropertyFactory.visibility(Property.VISIBLE),
                    PropertyFactory.iconImage(get("icon")),
                    PropertyFactory.iconRotate(get("bearing")),
                    PropertyFactory.iconSize(get("scale")),
                    PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                    PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true),
                    PropertyFactory.iconOpacity(
                        interpolate(
                            linear(),
                            zoom(),
                            stop(RADAR_CROSSFADE_START_ZOOM, 0.0f),
                            stop(RADAR_CROSSFADE_END_ZOOM, 0.85f)
                        )
                    )
                )
            if (style.getLayer(RADAR_WIND_ANCHOR_LAYER_ID) != null) {
                style.addLayerBelow(windLayer, RADAR_WIND_ANCHOR_LAYER_ID)
            } else {
                style.addLayer(windLayer)
            }
        } else if (!cache.windVisible) {
            existingWindLayer.setProperties(PropertyFactory.visibility(Property.VISIBLE))
        }

        ensureWindStreakLayers(style, cache)
        cache.windVisible = true
    } else {
        hideWindVectorLayer(style, cache)
    }

    val frames = radarState.tier1LayerFrames
    val activeKey = radarState.activeFrame?.timestampKey
    val activeIdx = frames.indexOfFirst { it.timestampKey == activeKey }.takeIf { it >= 0 } ?: 0
    val suppressAllTier1Preload = radarState.isTier2ZoomBand && hasWind
    val suppressHistoricalTier1Preload = radarState.isTier2ZoomBand && hasLocalOverlay
    val preloadKeys = HashSet<String>(6)
    if (!suppressAllTier1Preload && frames.size > 1) {
        val loopRange = radarState.activeLoopRange
        val timeline = radarState.timelineTimestamps
        if (radarState.isPlaying && !loopRange.isEmpty() && timeline.isNotEmpty()) {
            val rangeSize = loopRange.last - loopRange.first + 1
            val lookahead = minOf(TIER1_PLAYING_LOOKAHEAD, (rangeSize - 1).coerceAtLeast(0))
            val curIdx = radarState.activeFrameIndex.coerceIn(loopRange.first, loopRange.last)
            for (step in 1..lookahead) {
                val nextTimelineIdx = loopRange.first + ((curIdx - loopRange.first + step) % rangeSize)
                val nextTs = timeline[nextTimelineIdx]
                val candidate = frames.lastOrNull { it.timestampMs <= nextTs } ?: frames.first()
                if (candidate.timestampKey != activeKey && (!suppressHistoricalTier1Preload || candidate.isForecast)) {
                    preloadKeys.add(candidate.timestampKey)
                }
            }
        } else if (!suppressHistoricalTier1Preload) {
            preloadKeys.add(frames[(activeIdx + 1) % frames.size].timestampKey)
            preloadKeys.add(frames[(activeIdx - 1 + frames.size) % frames.size].timestampKey)
        } else {
            val nextFrame = frames[(activeIdx + 1) % frames.size]
            val prevFrame = frames[(activeIdx - 1 + frames.size) % frames.size]
            if (nextFrame.isForecast && nextFrame.timestampKey != activeKey) preloadKeys.add(nextFrame.timestampKey)
            if (prevFrame.isForecast && prevFrame.timestampKey != activeKey) preloadKeys.add(prevFrame.timestampKey)
        }
    }
    val orderedFrames = if (frames.size <= 1) {
        frames
    } else {
        List(frames.size) { offset -> frames[(activeIdx + offset) % frames.size] }
    }
    val desired = LinkedHashMap<String, DesiredTier1Layer>(orderedFrames.size * 3)
    orderedFrames.forEach { frame ->
        val isActive = frame.timestampKey == activeKey
        val isPreload = !isActive && frame.timestampKey in preloadKeys
        val productPrefix = if (frame.isForecast) "fcst" else radarState.product.id
        frame.regionalTiles.forEach { tile ->
            val suffix = "$productPrefix-${tile.region.id}-${frame.timestampKey}-${tile.tileKey}"
            val layerId = "radar-t1-lyr-$suffix"
            val sourceId = "radar-t1-src-$suffix"
            desired[layerId] = DesiredTier1Layer(
                sourceId = sourceId,
                tile = tile,
                isActive = isActive,
                isPreload = isPreload,
                isForecast = frame.isForecast
            )
        }
    }

    // Hide inactive-product or rolled-over layers without tearing down active RasterSources mid-flight
    val inactiveLayerIds = cache.activeLayerIds.keys.filter { it !in desired }
    val prunableHidden = ArrayList<String>()
    inactiveLayerIds.forEach { layerId ->
        val prevSpec = cache.appliedSpecs[layerId]
        if (prevSpec?.visible != false) {
            style.getLayer(layerId)?.setProperties(PropertyFactory.visibility(Property.NONE))
            cache.appliedSpecs[layerId] = HIDDEN_TIER1_SPEC
        } else {
            prunableHidden.add(layerId)
        }
    }

    // Prune already-hidden expired Tier 1 layers only once total retained layers exceeds cap
    var excess = (cache.activeLayerIds.size + desired.keys.count { it !in cache.activeLayerIds }) - MAX_RETAINED_TIER1_LAYERS
    for (layerId in prunableHidden) {
        if (excess <= 0) break
        val sourceId = cache.activeLayerIds.remove(layerId)
        cache.appliedSpecs.remove(layerId)
        if (style.getLayer(layerId) != null) style.removeLayer(layerId)
        if (sourceId != null && style.getSource(sourceId) != null) style.removeSource(sourceId)
        excess--
    }

    val tier1AnchorId = if (style.getLayer(RADAR_TIER2_LAYER_ID) != null) {
        RADAR_TIER2_LAYER_ID
    } else {
        RADAR_ANCHOR_LAYER_ID
    }

    desired.forEach { (layerId, entry) ->
        val (sourceId, tile, isActive, isPreload, isForecast) = entry
        val shouldCrossfade = hasWind || (hasTier2 && !isForecast)
        val spec = when {
            isActive -> Tier1LayerSpec(visible = true, baseOpacity = RADAR_FULL_OPACITY, crossfade = shouldCrossfade, isPreload = false)
            isPreload -> Tier1LayerSpec(visible = true, baseOpacity = RADAR_PRELOAD_OPACITY, crossfade = shouldCrossfade, isPreload = true)
            else -> HIDDEN_TIER1_SPEC
        }

        if (style.getSource(sourceId) == null) {
            val tileSet = TileSet("2.2.0", tile.tileUrl).apply {
                minZoom = 2.0f
                maxZoom = if (isForecast) HRRR_FORECAST_MAX_ZOOM else 8.0f
                setBounds(
                    tile.region.west,
                    tile.region.south,
                    tile.region.east,
                    tile.region.north
                )
            }
            style.addSource(RasterSource(sourceId, tileSet, tile.tileSizePx))
        }

        val visibilityProp = PropertyFactory.visibility(if (spec.visible) Property.VISIBLE else Property.NONE)
        val opacityProp = buildTier1OpacityProperty(spec)
        val existingLayer = style.getLayer(layerId) as? RasterLayer
        if (existingLayer == null) {
            val layer = RasterLayer(layerId, sourceId)
                .withProperties(
                    visibilityProp,
                    PropertyFactory.rasterFadeDuration(0f),
                    opacityProp
                )
            if (style.getLayer(tier1AnchorId) != null) {
                style.addLayerBelow(layer, tier1AnchorId)
            } else {
                style.addLayer(layer)
            }
            layer.rasterOpacityTransition = ZERO_TRANSITION
            cache.activeLayerIds[layerId] = sourceId
            cache.appliedSpecs[layerId] = spec
        } else if (cache.appliedSpecs[layerId] != spec) {
            existingLayer.setProperties(visibilityProp, opacityProp)
            cache.appliedSpecs[layerId] = spec
        }
    }
}

private fun buildTier1OpacityProperty(spec: Tier1LayerSpec) = when {
    !spec.visible -> PropertyFactory.rasterOpacity(0.0f)
    !spec.crossfade -> PropertyFactory.rasterOpacity(spec.baseOpacity)
    spec.isPreload -> PropertyFactory.rasterOpacity(
        interpolate(
            linear(),
            zoom(),
            stop(RADAR_CROSSFADE_END_ZOOM - 0.1f, spec.baseOpacity),
            stop(RADAR_CROSSFADE_END_ZOOM, 0.0f)
        )
    )
    else -> PropertyFactory.rasterOpacity(
        interpolate(
            linear(),
            zoom(),
            stop(RADAR_CROSSFADE_START_ZOOM, spec.baseOpacity),
            stop(RADAR_CROSSFADE_END_ZOOM, 0.0f)
        )
    )
}

private fun hideTier2RadarLayer(style: Style, cache: AppliedRadarCache) {
    if (cache.tier2Visible) {
        style.getLayer(RADAR_TIER2_LAYER_ID)?.setProperties(PropertyFactory.visibility(Property.NONE))
        cache.tier2Visible = false
    }
}

private fun hideWindVectorLayer(style: Style, cache: AppliedRadarCache) {
    if (cache.windVisible) {
        style.getLayer(RADAR_WIND_LAYER_ID)?.setProperties(PropertyFactory.visibility(Property.NONE))
        for (frameIdx in 0 until WIND_STREAK_FRAME_COUNT) {
            val layer = cache.windStreakLayers[frameIdx]
                ?: (style.getLayer(windStreakLayerId(frameIdx)) as? SymbolLayer)
            layer?.setProperties(
                PropertyFactory.visibility(Property.NONE),
                ZERO_ICON_OPACITY_PROP
            )
            cache.windStreakAppliedAlpha[frameIdx] = 0f
            cache.windStreakAppliedZoomExpr[frameIdx] = false
        }
        cache.windVisible = false
    }
}

private data class WindArrowTierSpec(
    val id: String,
    val shaftLengthPx: Float,
    val headSizePx: Float,
    val strokeWidthPx: Float,
    val colorArgb: Int
)

private val WIND_ARROW_TIERS = listOf(
    WindArrowTierSpec("wind-arrow-0", shaftLengthPx = 32f, headSizePx = 14f, strokeWidthPx = 6.5f, colorArgb = 0xFF7DD3FC.toInt()),
    WindArrowTierSpec("wind-arrow-1", shaftLengthPx = 64f, headSizePx = 19f, strokeWidthPx = 7.5f, colorArgb = 0xFF34D399.toInt()),
    WindArrowTierSpec("wind-arrow-2", shaftLengthPx = 96f, headSizePx = 24f, strokeWidthPx = 8.5f, colorArgb = 0xFFFACC15.toInt()),
    WindArrowTierSpec("wind-arrow-3", shaftLengthPx = 128f, headSizePx = 29f, strokeWidthPx = 9.5f, colorArgb = 0xFFFB923C.toInt()),
    WindArrowTierSpec("wind-arrow-4", shaftLengthPx = 160f, headSizePx = 34f, strokeWidthPx = 11.0f, colorArgb = 0xFFF43F5E.toInt())
)

private fun ensureWindArrowImages(style: Style, cache: AppliedRadarCache) {
    if (cache.windIconsRegistered && style.getImage(WIND_ARROW_TIERS.first().id) != null) return
    WIND_ARROW_TIERS.forEach { spec ->
        if (style.getImage(spec.id) == null) {
            style.addImage(spec.id, createWindArrowBitmap(spec))
        }
    }
    cache.windIconsRegistered = true
}

private fun savedPinImageId(colorHex: String): String =
    "saved-pin-${colorHex.uppercase(Locale.US)}"

private fun savedLocationLabelSize(labelSizes: Map<String, Float>): Float {
    val cityT1Size = labelSizes["cities-labels:t1"]
        ?: MapDisplayModel.DEFAULT_LABEL_SIZES.getValue("cities-labels:t1")
    val stateSize = labelSizes["statenames-points:text"]
        ?: MapDisplayModel.DEFAULT_LABEL_SIZES.getValue("statenames-points:text")
    return if (stateSize > cityT1Size) {
        cityT1Size + (stateSize - cityT1Size) * 0.5f
    } else {
        cityT1Size + 1.0f
    }
}

private fun syncSavedLocationPins(
    style: Style,
    savedLocations: List<SavedLocation>,
    pendingLocation: PendingSavedLocation?,
    editingLocation: SavedLocation?,
    showLabels: Boolean,
    layerColors: Map<String, LayerColorConfig>,
    mapTheme: MapTheme,
    labelSizes: Map<String, Float>,
    cache: AppliedSavedLocationsCache
) {
    val colorHexes = HashSet<String>(savedLocations.size + 1)
    savedLocations.forEach { loc ->
        val effectiveHex = if (editingLocation?.id == loc.id) editingLocation.colorHex else loc.colorHex
        colorHexes.add(effectiveHex.uppercase(Locale.US))
    }
    pendingLocation?.let { colorHexes.add(it.colorHex.uppercase(Locale.US)) }

    colorHexes.forEach { hex ->
        val imageId = savedPinImageId(hex)
        if (imageId !in cache.registeredPinImageIds || style.getImage(imageId) == null) {
            val colorArgb = runCatching { hex.toColorInt() }.getOrDefault(android.graphics.Color.RED)
            style.addImage(imageId, createLocationPinBitmap(colorArgb))
            cache.registeredPinImageIds.add(imageId)
        }
    }

    val geoJson = buildSavedLocationsGeoJson(savedLocations, pendingLocation, editingLocation, showLabels)
    val existingSource = style.getSource(SAVED_LOCATIONS_SOURCE_ID) as? GeoJsonSource
    if (existingSource == null) {
        style.addSource(GeoJsonSource(SAVED_LOCATIONS_SOURCE_ID, geoJson))
        cache.lastGeoJson = geoJson
    } else if (cache.lastGeoJson != geoJson) {
        existingSource.setGeoJson(geoJson)
        cache.lastGeoJson = geoJson
    }

    if (style.getLayer(SAVED_LOCATIONS_LAYER_ID) == null) {
        val defaults = MapDisplayModel.defaultColorsFor(mapTheme)
        val cityTextRgba = (layerColors["cities-labels:text"] ?: defaults.getValue("cities-labels:text")).toMapLibreRgba()
        val cityHaloRgba = (layerColors["cities-labels:halo"] ?: defaults.getValue("cities-labels:halo")).toMapLibreRgba()
        val cityHaloWidth = labelSizes["cities-labels:halo"]
            ?: MapDisplayModel.DEFAULT_LABEL_SIZES.getValue("cities-labels:halo")
        val pinLayer = SymbolLayer(SAVED_LOCATIONS_LAYER_ID, SAVED_LOCATIONS_SOURCE_ID)
            .withProperties(
                PropertyFactory.iconImage(get("icon")),
                PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_VIEWPORT),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
                PropertyFactory.textField(get("name")),
                PropertyFactory.textFont(arrayOf("Noto Sans Regular")),
                PropertyFactory.textSize(savedLocationLabelSize(labelSizes)),
                PropertyFactory.textColor(cityTextRgba),
                PropertyFactory.textHaloColor(cityHaloRgba),
                PropertyFactory.textHaloWidth(cityHaloWidth),
                PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
                PropertyFactory.textOffset(arrayOf(0f, SAVED_LOCATION_LABEL_OFFSET_Y_EM)),
                PropertyFactory.textRotationAlignment(Property.TEXT_ROTATION_ALIGNMENT_VIEWPORT),
                PropertyFactory.textMaxWidth(12f),
                PropertyFactory.textOptional(true)
            )
        style.addLayer(pinLayer)
    }
}

private fun buildSavedLocationsGeoJson(
    savedLocations: List<SavedLocation>,
    pendingLocation: PendingSavedLocation?,
    editingLocation: SavedLocation?,
    showLabels: Boolean
): String {
    val features = JSONArray()

    fun addPinFeature(latitude: Double, longitude: Double, colorHex: String, name: String) {
        val coords = JSONArray().apply {
            put(longitude)
            put(latitude)
        }
        val geometry = JSONObject().apply {
            put("type", "Point")
            put("coordinates", coords)
        }
        val properties = JSONObject().apply {
            put("icon", savedPinImageId(colorHex))
            put("name", name)
        }
        features.put(
            JSONObject().apply {
                put("type", "Feature")
                put("geometry", geometry)
                put("properties", properties)
            }
        )
    }

    savedLocations.forEach { loc ->
        val effectiveHex = if (editingLocation?.id == loc.id) editingLocation.colorHex else loc.colorHex
        addPinFeature(loc.latitude, loc.longitude, effectiveHex, if (showLabels) loc.name else "")
    }
    pendingLocation?.let { pending ->
        addPinFeature(pending.latitude, pending.longitude, pending.colorHex, "")
    }

    return JSONObject().apply {
        put("type", "FeatureCollection")
        put("features", features)
    }.toString()
}

private fun createLocationPinBitmap(colorArgb: Int): android.graphics.Bitmap {
    val width = 76
    val height = 104
    val scale = 4.8f
    val bmp = createBitmap(width, height).apply {
        density = DisplayMetrics.DENSITY_XXXHIGH
    }
    val canvas = android.graphics.Canvas(bmp)
    val pinPath = PathParser()
        .parsePathString(LOCATION_PIN_PATH_DATA)
        .toPath()
        .asAndroidPath()
        .apply {
            fillType = android.graphics.Path.FillType.EVEN_ODD
            transform(
                Matrix().apply {
                    setScale(scale, scale)
                    postTranslate(width * 0.5f - 12f * scale, 4f - 2f * scale)
                }
            )
        }

    val luminance = 0.299f * android.graphics.Color.red(colorArgb) +
            0.587f * android.graphics.Color.green(colorArgb) +
            0.114f * android.graphics.Color.blue(colorArgb)
    val outlinePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = 3.5f
        strokeJoin = android.graphics.Paint.Join.ROUND
        color = if (luminance < 50f) 0xD9FFFFFF.toInt() else 0xCC0B1016.toInt()
    }
    val fillPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.FILL
        color = colorArgb or 0xFF000000.toInt()
    }

    canvas.drawPath(pinPath, outlinePaint)
    canvas.drawPath(pinPath, fillPaint)
    return bmp
}

private fun createWindArrowBitmap(spec: WindArrowTierSpec): android.graphics.Bitmap {
    val size = 192
    val bmp = createBitmap(size, size)
    val canvas = android.graphics.Canvas(bmp)
    val cx = size * 0.5f
    val cy = size * 0.5f
    val halfShaft = spec.shaftLengthPx * 0.5f
    val tipY = cy - halfShaft
    val tailY = cy + halfShaft
    val headW = spec.headSizePx * 0.72f
    val headY = tipY + spec.headSizePx

    val arrowPath = android.graphics.Path().apply {
        moveTo(cx, tailY)
        lineTo(cx, tipY)
        moveTo(cx - headW, headY)
        lineTo(cx, tipY)
        lineTo(cx + headW, headY)
    }

    val outlinePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeCap = android.graphics.Paint.Cap.ROUND
        strokeJoin = android.graphics.Paint.Join.ROUND
        strokeWidth = spec.strokeWidthPx + 7.5f
        color = 0xD90B1016.toInt()
    }
    val fillPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeCap = android.graphics.Paint.Cap.ROUND
        strokeJoin = android.graphics.Paint.Join.ROUND
        strokeWidth = spec.strokeWidthPx
        color = spec.colorArgb
    }

    canvas.drawPath(arrowPath, outlinePaint)
    canvas.drawPath(arrowPath, fillPaint)
    return bmp
}

private data class WindStreakTierSpec(
    val travelSpanPx: Float,
    val streakLengthPx: Float,
    val laneGapPx: Float,
    val strokeWidthPx: Float,
    val bitmapWidthPx: Int,
    val bitmapHeightPx: Int
)

private val WIND_STREAK_TIERS = listOf(
    WindStreakTierSpec(travelSpanPx = 68f, streakLengthPx = 28f, laneGapPx = 18f, strokeWidthPx = 4.0f, bitmapWidthPx = 44, bitmapHeightPx = 60),
    WindStreakTierSpec(travelSpanPx = 96f, streakLengthPx = 38f, laneGapPx = 22f, strokeWidthPx = 4.7f, bitmapWidthPx = 52, bitmapHeightPx = 80),
    WindStreakTierSpec(travelSpanPx = 124f, streakLengthPx = 48f, laneGapPx = 26f, strokeWidthPx = 5.4f, bitmapWidthPx = 60, bitmapHeightPx = 100),
    WindStreakTierSpec(travelSpanPx = 152f, streakLengthPx = 56f, laneGapPx = 30f, strokeWidthPx = 6.1f, bitmapWidthPx = 68, bitmapHeightPx = 120),
    WindStreakTierSpec(travelSpanPx = 176f, streakLengthPx = 60f, laneGapPx = 34f, strokeWidthPx = 6.8f, bitmapWidthPx = 74, bitmapHeightPx = 134)
)

private data class WindStreakLane(
    val lateralMul: Float,
    val phaseOffset: Float,
    val lengthMul: Float,
    val travelMul: Float,
    val curveAmpPx: Float,
    val alphaMul: Float
)

private val WIND_STREAK_LANES = listOf(
    WindStreakLane(lateralMul = -0.88f, phaseOffset = 0.00f, lengthMul = 1.00f, travelMul = 1.05f, curveAmpPx = -5.0f, alphaMul = 1.00f),
    WindStreakLane(lateralMul = +0.88f, phaseOffset = 0.50f, lengthMul = 0.94f, travelMul = 1.00f, curveAmpPx = +5.0f, alphaMul = 0.96f),
    WindStreakLane(lateralMul = -1.72f, phaseOffset = 0.27f, lengthMul = 0.82f, travelMul = 0.92f, curveAmpPx = -3.2f, alphaMul = 0.80f),
    WindStreakLane(lateralMul = +1.72f, phaseOffset = 0.74f, lengthMul = 0.86f, travelMul = 0.96f, curveAmpPx = +3.2f, alphaMul = 0.80f)
)

private const val WIND_STREAK_DRAW_SCALE = 0.5f
private const val WIND_STREAK_DARK_HALO_RGB = 0x000B1016
private const val WIND_STREAK_LIGHT_HALO_SHADE = 0.22f
private const val WIND_STREAK_DARK_HALO_ALPHA = 0.45f
private const val WIND_STREAK_LIGHT_HALO_ALPHA = 0.70f

private fun windStreakLayerId(frameIdx: Int): String = "$RADAR_WIND_STREAK_LAYER_PREFIX$frameIdx"

private fun windStreakImageId(tierIdx: Int, frameIdx: Int): String = "wind-streak-$tierIdx-$frameIdx"

private fun darkenWindStreakColor(argb: Int): Int {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(argb, hsv)
    hsv[1] = (hsv[1] * 1.12f).coerceIn(0f, 1f)
    hsv[2] = (hsv[2] * 0.78f).coerceIn(0f, 1f)
    return android.graphics.Color.HSVToColor(hsv)
}

private fun darkenWindStreakHaloRgb(argb: Int, shadeFraction: Float = WIND_STREAK_LIGHT_HALO_SHADE): Int {
    val scale = 1f - shadeFraction.coerceIn(0f, 1f)
    val r = (android.graphics.Color.red(argb) * scale).roundToInt().coerceIn(0, 255)
    val g = (android.graphics.Color.green(argb) * scale).roundToInt().coerceIn(0, 255)
    val b = (android.graphics.Color.blue(argb) * scale).roundToInt().coerceIn(0, 255)
    return (r shl 16) or (g shl 8) or b
}

private fun ensureWindStreakImages(style: Style, isLightOutline: Boolean, cache: AppliedRadarCache) {
    val outlineMatches = cache.windStreaksLightOutline == isLightOutline
    if (cache.windStreaksRegistered && outlineMatches && style.getImage(windStreakImageId(0, 0)) != null) return
    val haloAlphaScale = if (isLightOutline) WIND_STREAK_LIGHT_HALO_ALPHA else WIND_STREAK_DARK_HALO_ALPHA
    val batch = HashMap<String, android.graphics.Bitmap>(WIND_ARROW_TIERS.size * WIND_STREAK_FRAME_COUNT)
    for (tierIdx in WIND_ARROW_TIERS.indices) {
        val arrowArgb = WIND_ARROW_TIERS[tierIdx].colorArgb
        val darkerArgb = darkenWindStreakColor(arrowArgb)
        val haloRgb = if (isLightOutline) darkenWindStreakHaloRgb(darkerArgb) else WIND_STREAK_DARK_HALO_RGB
        val tierSpec = WIND_STREAK_TIERS[tierIdx]
        for (frameIdx in 0 until WIND_STREAK_FRAME_COUNT) {
            val id = windStreakImageId(tierIdx, frameIdx)
            if (!outlineMatches || style.getImage(id) == null) {
                batch[id] = createWindStreakBitmap(tierSpec, darkerArgb, haloRgb, haloAlphaScale, frameIdx)
            }
        }
    }
    if (batch.isNotEmpty()) {
        style.addImages(batch)
    }
    cache.windStreaksRegistered = true
    cache.windStreaksLightOutline = isLightOutline
}

private fun ensureWindStreakLayers(style: Style, cache: AppliedRadarCache) {
    for (frameIdx in 0 until WIND_STREAK_FRAME_COUNT) {
        val layerId = windStreakLayerId(frameIdx)
        val existing = cache.windStreakLayers[frameIdx] ?: (style.getLayer(layerId) as? SymbolLayer)
        if (existing == null) {
            val frameIndexExpr = match(
                toNumber(coalesce(get("phaseSlot"), literal(0))),
                literal(frameIdx.toString()),
                *Array(WIND_STREAK_FRAME_COUNT) { slot ->
                    stop(slot, ((slot + frameIdx) % WIND_STREAK_FRAME_COUNT).toString())
                }
            )
            val iconImageExpr = concat(
                literal("wind-streak-"),
                coalesce(get("tier"), literal("0")),
                literal("-"),
                frameIndexExpr
            )
            val streakLayer = SymbolLayer(layerId, RADAR_WIND_SOURCE_ID)
                .withProperties(
                    PropertyFactory.visibility(Property.VISIBLE),
                    PropertyFactory.iconImage(iconImageExpr),
                    PropertyFactory.iconRotate(get("bearing")),
                    PropertyFactory.iconSize(get("scale")),
                    PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                    PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true),
                    ZERO_ICON_OPACITY_PROP
                )
            if (style.getLayer(RADAR_WIND_LAYER_ID) != null) {
                style.addLayerBelow(streakLayer, RADAR_WIND_LAYER_ID)
            } else if (style.getLayer(RADAR_WIND_ANCHOR_LAYER_ID) != null) {
                style.addLayerBelow(streakLayer, RADAR_WIND_ANCHOR_LAYER_ID)
            } else {
                style.addLayer(streakLayer)
            }
            streakLayer.iconOpacityTransition = ZERO_TRANSITION
            cache.windStreakLayers[frameIdx] = streakLayer
            cache.windStreakAppliedAlpha[frameIdx] = 0f
            cache.windStreakAppliedZoomExpr[frameIdx] = false
        } else {
            cache.windStreakLayers[frameIdx] = existing
            if (!cache.windVisible) {
                existing.setProperties(PropertyFactory.visibility(Property.VISIBLE))
            }
        }
    }
}

private fun crossfadeWindStreakAlpha(weight: Float): Float {
    val t = weight.coerceIn(0f, 1f)
    if (t <= 0.001f) return 0f
    return ((t / (1f - 0.685f * (1f - t))) * WIND_STREAK_PEAK_OPACITY).coerceIn(0f, WIND_STREAK_PEAK_OPACITY)
}

private fun applyWindStreakAnimationPhase(
    style: Style,
    cache: AppliedRadarCache,
    loopProgress: Float,
    currentZoom: Float
) {
    val scaled = loopProgress * WIND_STREAK_FRAME_COUNT
    val idxA = scaled.toInt() % WIND_STREAK_FRAME_COUNT
    val idxB = (idxA + 1) % WIND_STREAK_FRAME_COUNT
    val frac = scaled - scaled.toInt().toFloat()
    val alphaA = crossfadeWindStreakAlpha(1f - frac)
    val alphaB = crossfadeWindStreakAlpha(frac)
    val useZoomExpr = currentZoom < RADAR_CROSSFADE_END_ZOOM

    for (k in 0 until WIND_STREAK_FRAME_COUNT) {
        val target = when (k) {
            idxA -> alphaA
            idxB -> alphaB
            else -> 0f
        }
        val prev = cache.windStreakAppliedAlpha[k]
        val prevUsesZoomExpr = cache.windStreakAppliedZoomExpr[k]
        if (abs(prev - target) < 0.005f && (target <= 0.005f || prevUsesZoomExpr == useZoomExpr)) continue
        val layer = cache.windStreakLayers[k]
            ?: (style.getLayer(windStreakLayerId(k)) as? SymbolLayer)?.also { cache.windStreakLayers[k] = it }
            ?: continue
        if (target <= 0.005f) {
            layer.setProperties(ZERO_ICON_OPACITY_PROP)
            cache.windStreakAppliedAlpha[k] = 0f
            cache.windStreakAppliedZoomExpr[k] = false
        } else if (!useZoomExpr) {
            layer.setProperties(PropertyFactory.iconOpacity(target))
            cache.windStreakAppliedAlpha[k] = target
            cache.windStreakAppliedZoomExpr[k] = false
        } else {
            layer.setProperties(
                PropertyFactory.iconOpacity(
                    interpolate(
                        linear(),
                        zoom(),
                        stop(RADAR_CROSSFADE_START_ZOOM, 0.0f),
                        stop(RADAR_CROSSFADE_END_ZOOM, target)
                    )
                )
            )
            cache.windStreakAppliedAlpha[k] = target
            cache.windStreakAppliedZoomExpr[k] = true
        }
    }
}

private fun createWindStreakBitmap(
    spec: WindStreakTierSpec,
    streakColorArgb: Int,
    haloRgb: Int,
    haloAlphaScale: Float,
    frameIdx: Int
): android.graphics.Bitmap {
    val bmp = createBitmap(spec.bitmapWidthPx, spec.bitmapHeightPx)
    val defaultDensity = bmp.density
    if (defaultDensity >= 2) {
        bmp.density = (defaultDensity / 2f).roundToInt().coerceAtLeast(1)
    }

    val canvas = android.graphics.Canvas(bmp)
    canvas.scale(WIND_STREAK_DRAW_SCALE, WIND_STREAK_DRAW_SCALE)

    val cx = spec.bitmapWidthPx.toFloat()
    val cy = spec.bitmapHeightPx.toFloat()
    val baseLoopPhase = frameIdx.toFloat() / WIND_STREAK_FRAME_COUNT.toFloat()
    val coreRgb = streakColorArgb and 0x00FFFFFF
    val haloExtraPx = 3.2f

    val haloPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeCap = android.graphics.Paint.Cap.ROUND
    }
    val corePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeCap = android.graphics.Paint.Cap.ROUND
    }

    for ((lateralMul, phaseOffset, lengthMul, travelMul, curveAmpPx, alphaMul) in WIND_STREAK_LANES) {
        var phase = baseLoopPhase + phaseOffset
        phase -= phase.toInt().toFloat()
        if (phase < 0f) phase += 1f

        val fadeIn = (phase / 0.24f).coerceIn(0f, 1f)
        val fadeOut = ((1f - phase) / 0.28f).coerceIn(0f, 1f)
        val smoothIn = fadeIn * fadeIn * (3f - 2f * fadeIn)
        val smoothOut = fadeOut * fadeOut * (3f - 2f * fadeOut)
        val streakAlpha = smoothIn * smoothOut * alphaMul
        if (streakAlpha <= 0.01f) continue

        val travelSpan = spec.travelSpanPx * travelMul
        val streakLen = spec.streakLengthPx * lengthMul
        val baseX = cx + spec.laneGapPx * lateralMul
        val centerAlong = (phase - 0.5f) * travelSpan
        val halfStreak = streakLen * 0.5f

        val a0 = centerAlong - halfStreak
        val a1 = centerAlong - halfStreak * 0.30f
        val a2 = centerAlong + halfStreak * 0.35f
        val a3 = centerAlong + halfStreak

        val invHalfTravel = 1f / (travelSpan * 0.55f).coerceAtLeast(1f)
        val n0 = (a0 * invHalfTravel).coerceIn(-1f, 1f)
        val n1 = (a1 * invHalfTravel).coerceIn(-1f, 1f)
        val n2 = (a2 * invHalfTravel).coerceIn(-1f, 1f)
        val n3 = (a3 * invHalfTravel).coerceIn(-1f, 1f)

        val b0 = (1f - n0 * n0).let { it * it }
        val b1 = (1f - n1 * n1).let { it * it }
        val b2 = (1f - n2 * n2).let { it * it }
        val b3 = (1f - n3 * n3).let { it * it }

        val x0 = baseX + curveAmpPx * b0
        val x1 = baseX + curveAmpPx * b1
        val x2 = baseX + curveAmpPx * b2
        val x3 = baseX + curveAmpPx * b3

        // Arrow points North (-Y); streak travels from tail (+Y) toward tip (-Y)
        val y0 = cy - a0
        val y1 = cy - a1
        val y2 = cy - a2
        val y3 = cy - a3

        val haloBaseAlpha = streakAlpha * haloAlphaScale
        haloPaint.strokeWidth = spec.strokeWidthPx * 0.82f + haloExtraPx
        haloPaint.color = haloRgb or (((haloBaseAlpha * 0.62f * 255f).roundToInt().coerceIn(0, 255)) shl 24)
        canvas.drawLine(x1, y1, x2, y2, haloPaint)

        haloPaint.strokeWidth = spec.strokeWidthPx + haloExtraPx
        haloPaint.color = haloRgb or (((haloBaseAlpha * 255f).roundToInt().coerceIn(0, 255)) shl 24)
        canvas.drawLine(x2, y2, x3, y3, haloPaint)

        corePaint.strokeWidth = spec.strokeWidthPx * 0.52f
        corePaint.color = coreRgb or (((streakAlpha * 0.24f * 255f).roundToInt().coerceIn(0, 255)) shl 24)
        canvas.drawLine(x0, y0, x1, y1, corePaint)

        corePaint.strokeWidth = spec.strokeWidthPx * 0.82f
        corePaint.color = coreRgb or (((streakAlpha * 0.62f * 255f).roundToInt().coerceIn(0, 255)) shl 24)
        canvas.drawLine(x1, y1, x2, y2, corePaint)

        corePaint.strokeWidth = spec.strokeWidthPx
        corePaint.color = coreRgb or (((streakAlpha * 255f).roundToInt().coerceIn(0, 255)) shl 24)
        canvas.drawLine(x2, y2, x3, y3, corePaint)
    }

    return bmp
}

@Composable
private fun RadarScaleToggleButton(
    zoomProvider: () -> Float,
    onSelectNational: () -> Unit,
    onSelectLocal: () -> Unit
) {
    val isLocalMode = zoomProvider() >= RADAR_LOCAL_MODE_ZOOM
    val overlayColors = LocalMapOverlayColors.current
    IconButton(
        onClick = {
            if (isLocalMode) onSelectNational() else onSelectLocal()
        },
        modifier = Modifier.background(overlayColors.toolbarBg, shape = RoundedCornerShape(8.dp))
    ) {
        Icon(
            imageVector = if (isLocalMode) AppIcons.CitySkyline else AppIcons.UsaOutline,
            contentDescription = if (isLocalMode) "Local View (Switch to National)" else "National View (Switch to Local)",
            tint = Color.White,
            modifier = Modifier.size(if (isLocalMode) 24.dp else 28.dp)
        )
    }
}

private data class RadarSourceOption(
    val id: Any,
    val label: String
)

private class CardSlotTracker(val slotCount: Int) {
    var lastModeKey: Any? = null
    val slotToItemId = arrayOfNulls<Any>(slotCount)
    val slotLastLabel = Array(slotCount) { "" }
    val slotLastDepth = IntArray(slotCount) { it }

    fun sync(modeKey: Any, items: List<RadarSourceOption>, selectedIndex: Int) {
        val count = items.size
        if (count == 0) return
        val allBound = lastModeKey == modeKey && items.all { opt -> slotToItemId.any { it == opt.id } }
        if (!allBound) {
            val orderedSlots = if (lastModeKey == null) {
                (0 until slotCount).toList()
            } else {
                (0 until slotCount).sortedWith(
                    compareBy<Int> { if (slotToItemId[it] != null) 0 else 1 }
                        .thenBy { slotLastDepth[it] }
                )
            }
            for (depth in 0 until count) {
                val slot = orderedSlots[depth]
                val item = items[(selectedIndex + depth) % count]
                slotToItemId[slot] = item.id
                slotLastLabel[slot] = item.label
                slotLastDepth[slot] = depth
            }
            for (extra in count until orderedSlots.size) {
                val slot = orderedSlots[extra]
                slotToItemId[slot] = null
                slotLastDepth[slot] = extra
            }
            lastModeKey = modeKey
        } else {
            for (slot in 0 until slotCount) {
                val id = slotToItemId[slot] ?: continue
                val idx = items.indexOfFirst { it.id == id }
                if (idx >= 0) {
                    slotLastLabel[slot] = items[idx].label
                    slotLastDepth[slot] = (idx - selectedIndex + count) % count
                }
            }
        }
    }
}

private fun Modifier.sideToolbarVerticalDrag(
    hapticFeedback: HapticFeedback,
    minTopYProvider: () -> Float,
    maxTopYProvider: () -> Float,
    currentTopYProvider: () -> Float,
    onDragStateChange: (Boolean) -> Unit,
    onFractionChange: (Float) -> Unit,
    onFractionCommit: () -> Unit
): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(
            requireUnconsumed = false,
            pass = PointerEventPass.Initial
        )
        val touchSlop = viewConfiguration.touchSlop
        val cancelledEarly = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            var keepWaiting = true
            while (keepWaiting) {
                val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id }
                if (change == null || !change.pressed || (change.position - down.position).getDistance() > touchSlop) {
                    keepWaiting = false
                }
            }
            true
        }
        if (cancelledEarly == true) return@awaitEachGesture

        hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
        onDragStateChange(true)
        var activeTopY = currentTopYProvider()
        var pointerId = down.id
        try {
            while (true) {
                val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == pointerId }
                    ?: event.changes.firstOrNull()
                    ?: break
                pointerId = change.id
                val dy = change.position.y - change.previousPosition.y
                change.consume()
                if (!change.pressed) {
                    break
                }
                if (dy != 0f) {
                    val minY = minTopYProvider()
                    val maxY = maxTopYProvider()
                    val range = maxY - minY
                    if (range > 0.5f) {
                        activeTopY = (activeTopY + dy).coerceIn(minY, maxY)
                        onFractionChange(((activeTopY - minY) / range).coerceIn(0f, 1f))
                    }
                }
            }
        } finally {
            onDragStateChange(false)
            onFractionCommit()
        }
    }
}

@Composable
private fun SideToolbarDragHandle(
    isDragging: Boolean,
    modifier: Modifier = Modifier
) {
    val overlayColors = LocalMapOverlayColors.current
    val bgColor by animateColorAsState(
        targetValue = if (isDragging) overlayColors.toolbarActiveBg else overlayColors.dragHandleIdleBg,
        animationSpec = tween(durationMillis = 150),
        label = "toolbar_handle_bg"
    )
    val barColor by animateColorAsState(
        targetValue = if (isDragging) Color.White else Color(0x66FFFFFF),
        animationSpec = tween(durationMillis = 150),
        label = "toolbar_handle_bar"
    )
    Column(
        modifier = modifier
            .width(24.dp)
            .background(bgColor, shape = RoundedCornerShape(5.dp))
            .padding(vertical = 3.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(barColor, shape = RoundedCornerShape(1.dp))
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(barColor, shape = RoundedCornerShape(1.dp))
        )
    }
}

@Composable
private fun RadarSourceSelector(
    zoomProvider: () -> Float,
    nationalProduct: RadarMosaicProduct,
    localProduct: NexradProduct,
    onSelectNationalProduct: (RadarMosaicProduct) -> Unit,
    onSelectLocalProduct: (NexradProduct) -> Unit,
    modifier: Modifier = Modifier,
    isLeftAligned: Boolean = false
) {
    val isLocalMode = zoomProvider() >= RADAR_LOCAL_MODE_ZOOM
    val clampedSlotCount = maxOf(NexradProduct.entries.size, RadarMosaicProduct.entries.size)
    val options = remember(isLocalMode) {
        if (isLocalMode) {
            NexradProduct.entries.map { RadarSourceOption(it, it.displayName) }
        } else {
            RadarMosaicProduct.entries.map { RadarSourceOption(it, it.shortLabel) }
        }
    }
    val selectedId: Any = if (isLocalMode) localProduct else nationalProduct
    Column(
        modifier = modifier,
        horizontalAlignment = if (isLeftAligned) Alignment.Start else Alignment.End,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        OutlinedRadarModeLabel(
            text = if (isLocalMode) "Local" else "National",
            modifier = Modifier.padding(
                start = if (isLeftAligned) 2.dp else 0.dp,
                end = if (isLeftAligned) 0.dp else 2.dp
            )
        )
        RadarSourceCardStack(
            modeKey = isLocalMode,
            items = options,
            selectedId = selectedId,
            onSelect = { id ->
                when (id) {
                    is NexradProduct -> onSelectLocalProduct(id)
                    is RadarMosaicProduct -> onSelectNationalProduct(id)
                }
            },
            isLeftAligned = isLeftAligned,
            minSlotCount = clampedSlotCount
        )
    }
}

@Composable
private fun RadarControlDock(
    state: RadarUiState,
    currentZoom: Float,
    isLeftToolbar: Boolean,
    onTogglePlay: () -> Unit,
    onCycleLoopMode: () -> Unit,
    onSeekFrame: (Int) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isLocalMode = currentZoom >= RADAR_LOCAL_MODE_ZOOM
    val isNationalLiveFrame = !isLocalMode && state.product.isLiveSingleFrame
    val displayTimestampMs = state.activeDisplayTimestampMs ?: state.activeFrame?.timestampMs
    val formattedTime = remember(displayTimestampMs) {
        displayTimestampMs?.let {
            RADAR_LOCAL_TIME_FORMAT.format(
                Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())
            )
        } ?: "--:--"
    }
    val headerTimeText = if (isNationalLiveFrame) {
        val totalSec = (state.liveNextFrameCountdownSec ?: 0).coerceAtLeast(0)
        String.format(Locale.US, "%d:%02d", totalSec / 60, totalSec % 60)
    } else {
        formattedTime
    }
    val timelineSize = state.timelineTimestamps.size
    val showLoopModeButton = !isNationalLiveFrame && state.hasForecastFrames

    val refreshAndTimeContent: @Composable () -> Unit = {
        Column(
            horizontalAlignment = if (isLeftToolbar) Alignment.End else Alignment.Start,
            modifier = Modifier.padding(
                start = if (isLeftToolbar) 0.dp else 2.dp,
                end = if (isLeftToolbar) 2.dp else 0.dp
            )
        ) {
            RadarRefreshButton(
                isLoading = state.isLoading,
                onClick = onRefresh,
                modifier = Modifier.padding(bottom = 12.dp)
            )
            OutlinedRadarTime(text = headerTimeText)
            if (isNationalLiveFrame) {
                OutlinedRadarTimeSubtitle()
            }
        }
    }

    val loopModeContent: @Composable () -> Unit = {
        Box(
            modifier = Modifier.heightIn(min = 38.dp),
            contentAlignment = if (isLeftToolbar) Alignment.BottomStart else Alignment.BottomEnd
        ) {
            if (showLoopModeButton) {
                RadarLoopModeButton(
                    loopMode = state.loopMode,
                    onClick = onCycleLoopMode,
                    modifier = Modifier.padding(bottom = 2.dp)
                )
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            if (isLeftToolbar) {
                loopModeContent()
                refreshAndTimeContent()
            } else {
                refreshAndTimeContent()
                loopModeContent()
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            contentAlignment = if (isLeftToolbar) Alignment.TopEnd else Alignment.TopStart
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                shadowElevation = 6.dp,
                color = LocalMapOverlayColors.current.toolbarBg
            ) {
                Box(
                    modifier = Modifier.animateContentSize(animationSpec = tween(durationMillis = 200))
                ) {
                    if (isNationalLiveFrame) {
                        Text(
                            text = "LIVE",
                            color = Color(0xFF81C784),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val loopRange = state.activeLoopRange
                            val canLoop = timelineSize >= 2 && !loopRange.isEmpty() && loopRange.first < loopRange.last

                            val playPauseButton: @Composable () -> Unit = {
                                IconButton(
                                    onClick = onTogglePlay,
                                    enabled = canLoop,
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = if (state.isPlaying) AppIcons.Pause else AppIcons.PlayArrow,
                                        contentDescription = if (state.isPlaying) "Pause Radar" else "Play Radar",
                                        tint = if (canLoop) Color.White else Color.Gray,
                                        modifier = Modifier.size(36.dp)
                                    )
                                }
                            }

                            if (isLeftToolbar) {
                                playPauseButton()
                            }

                            if (timelineSize >= 2) {
                                RadarTimelineScrubber(
                                    activeIndex = state.activeFrameIndex,
                                    frameCount = timelineSize,
                                    historicalFrameCount = state.historicalFrameCount,
                                    onSeekFrame = onSeekFrame,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(
                                            start = if (isLeftToolbar) 0.dp else 4.dp,
                                            end = if (isLeftToolbar) 4.dp else 0.dp
                                        )
                                )
                            } else {
                                if (isLeftToolbar) {
                                    Spacer(modifier = Modifier.weight(1f))
                                    Text(
                                        text = "LIVE",
                                        color = Color(0xFF81C784),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier.padding(end = 4.dp)
                                    )
                                } else {
                                    Text(
                                        text = "LIVE",
                                        color = Color(0xFF81C784),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier.padding(start = 4.dp)
                                    )
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }

                            if (!isLeftToolbar) {
                                playPauseButton()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RadarLoopModeButton(
    loopMode: RadarLoopMode,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        shadowElevation = 6.dp,
        color = LocalMapOverlayColors.current.toolbarBg,
        modifier = modifier
            .widthIn(min = 60.dp)
            .clickable(onClick = onClick)
    ) {
        Text(
            text = loopMode.twoLineLabel,
            color = Color.White,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun RadarTimelineScrubber(
    activeIndex: Int,
    frameCount: Int,
    historicalFrameCount: Int,
    onSeekFrame: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val maxIndex = (frameCount - 1).coerceAtLeast(1)
    val clampedIndex = activeIndex.coerceIn(0, maxIndex)
    val clampedHistCount = historicalFrameCount.coerceIn(0, frameCount)
    val currentMaxIndex by rememberUpdatedState(maxIndex)
    val currentOnSeek by rememberUpdatedState(onSeekFrame)
    val trackHeight = 6.dp
    val handleWidth = 3.dp
    val handleHeight = 26.dp
    val edgePadding = 4.dp

    Canvas(
        modifier = modifier
            .height(28.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    fun seekForX(x: Float) {
                        val pad = edgePadding.toPx()
                        val trackWidth = (size.width.toFloat() - pad * 2f).coerceAtLeast(1f)
                        val fraction = ((x - pad) / trackWidth).coerceIn(0f, 1f)
                        val index = (fraction * currentMaxIndex).roundToInt().coerceIn(0, currentMaxIndex)
                        currentOnSeek(index)
                    }
                    down.consume()
                    seekForX(down.position.x)
                    var pointerId = down.id
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId }
                            ?: event.changes.firstOrNull()
                            ?: break
                        pointerId = change.id
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        change.consume()
                        seekForX(change.position.x)
                    }
                }
            }
    ) {
        val trackHeightPx = trackHeight.toPx()
        val halfTrackPx = trackHeightPx / 2f
        val handleWidthPx = handleWidth.toPx()
        val edgePaddingPx = edgePadding.toPx()
        val endX = (size.width - edgePaddingPx).coerceAtLeast(edgePaddingPx + 1f)
        val trackWidth = endX - edgePaddingPx
        val centerY = size.height / 2f
        val fraction = clampedIndex.toFloat() / maxIndex.toFloat()
        val thumbX = edgePaddingPx + fraction * trackWidth

        val trackLeft = edgePaddingPx - halfTrackPx
        val trackRight = endX + halfTrackPx
        val trackTop = centerY - halfTrackPx
        val trackBottom = centerY + halfTrackPx
        val trackPath = Path().apply {
            addRoundRect(
                RoundRect(
                    rect = Rect(trackLeft, trackTop, trackRight, trackBottom),
                    cornerRadius = CornerRadius(halfTrackPx, halfTrackPx)
                )
            )
        }

        val isAllHistorical = clampedHistCount >= frameCount
        val isAllForecast = clampedHistCount == 0
        clipPath(trackPath) {
            when {
                isAllHistorical -> {
                    drawRect(
                        color = Color.Black,
                        topLeft = Offset(trackLeft, trackTop),
                        size = androidx.compose.ui.geometry.Size(trackRight - trackLeft, trackHeightPx)
                    )
                    if (clampedIndex > 0) {
                        val playedEnd = if (clampedIndex >= maxIndex) trackRight else thumbX
                        drawRect(
                            color = Color.White,
                            topLeft = Offset(trackLeft, trackTop),
                            size = androidx.compose.ui.geometry.Size((playedEnd - trackLeft).coerceAtLeast(0f), trackHeightPx)
                        )
                    }
                }
                isAllForecast -> {
                    drawRect(
                        color = Color.White,
                        topLeft = Offset(trackLeft, trackTop),
                        size = androidx.compose.ui.geometry.Size(trackRight - trackLeft, trackHeightPx)
                    )
                    if (clampedIndex > 0) {
                        val playedEnd = if (clampedIndex >= maxIndex) trackRight else thumbX
                        drawRect(
                            color = Color.Gray,
                            topLeft = Offset(trackLeft, trackTop),
                            size = androidx.compose.ui.geometry.Size((playedEnd - trackLeft).coerceAtLeast(0f), trackHeightPx)
                        )
                    }
                }
                else -> {
                    val lastHistX = edgePaddingPx + ((clampedHistCount - 1).toFloat() / maxIndex.toFloat()) * trackWidth
                    val firstFcstX = edgePaddingPx + (clampedHistCount.toFloat() / maxIndex.toFloat()) * trackWidth
                    val splitX = (lastHistX + firstFcstX) * 0.5f

                    // Historical segment: PRE fill = Black, POST fill = White
                    drawRect(
                        color = Color.Black,
                        topLeft = Offset(trackLeft, trackTop),
                        size = androidx.compose.ui.geometry.Size((splitX - trackLeft).coerceAtLeast(0f), trackHeightPx)
                    )
                    if (clampedIndex > 0) {
                        val histPlayedEnd = minOf(thumbX, splitX)
                        drawRect(
                            color = Color.White,
                            topLeft = Offset(trackLeft, trackTop),
                            size = androidx.compose.ui.geometry.Size((histPlayedEnd - trackLeft).coerceAtLeast(0f), trackHeightPx)
                        )
                    }

                    // Forecast segment: PRE fill = White, POST fill = Gray
                    drawRect(
                        color = Color.White,
                        topLeft = Offset(splitX, trackTop),
                        size = androidx.compose.ui.geometry.Size((trackRight - splitX).coerceAtLeast(0f), trackHeightPx)
                    )
                    if (thumbX > splitX) {
                        val fcstPlayedEnd = if (clampedIndex >= maxIndex) trackRight else thumbX
                        drawRect(
                            color = Color.Gray,
                            topLeft = Offset(splitX, trackTop),
                            size = androidx.compose.ui.geometry.Size((fcstPlayedEnd - splitX).coerceAtLeast(0f), trackHeightPx)
                        )
                    }
                }
            }
        }

        for (i in 0..maxIndex) {
            val dotX = edgePaddingPx + (i.toFloat() / maxIndex.toFloat()) * trackWidth
            val isForecastDot = i >= clampedHistCount
            val isPlayed = i <= clampedIndex
            val dotColor = if (!isForecastDot) {
                if (isPlayed) Color.Black else Color.Gray
            } else {
                Color.Black
            }
            drawCircle(
                color = dotColor,
                radius = halfTrackPx,
                center = Offset(dotX, centerY)
            )
        }

        val handleHalfSpanPx = (handleHeight.toPx() - handleWidthPx) / 2f
        drawLine(
            color = Color(0x99000000),
            start = Offset(thumbX, centerY - handleHalfSpanPx),
            end = Offset(thumbX, centerY + handleHalfSpanPx),
            strokeWidth = handleWidthPx + 2.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawLine(
            color = Color.White,
            start = Offset(thumbX, centerY - handleHalfSpanPx),
            end = Offset(thumbX, centerY + handleHalfSpanPx),
            strokeWidth = handleWidthPx,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun OutlinedRadarModeLabel(
    text: String,
    modifier: Modifier = Modifier
) {
    val strokeWidthPx = with(LocalDensity.current) { 2.5.dp.toPx() }
    val baseStyle = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold
    )
    Box(modifier = modifier.padding(horizontal = 2.dp)) {
        Text(
            text = text,
            color = Color(0xE6000000),
            style = baseStyle.copy(
                drawStyle = Stroke(
                    width = strokeWidthPx,
                    join = StrokeJoin.Round
                ),
                shadow = Shadow(
                    color = Color(0xCC000000),
                    offset = Offset(0f, 2f),
                    blurRadius = 4f
                )
            )
        )
        Text(
            text = text,
            color = Color.White,
            style = baseStyle
        )
    }
}

@Composable
private fun OutlinedRadarTime(
    text: String,
    modifier: Modifier = Modifier
) {
    val strokeWidthPx = with(LocalDensity.current) { 4.dp.toPx() }
    val baseStyle = TextStyle(
        fontSize = 24.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.Monospace
    )
    val strokeStyle = baseStyle.copy(
        drawStyle = Stroke(
            width = strokeWidthPx,
            join = StrokeJoin.Round
        ),
        shadow = Shadow(
            color = Color(0xCC000000),
            offset = Offset(0f, 3f),
            blurRadius = 6f
        )
    )
    val parts = text.split(' ', limit = 2)
    val timePart = parts[0]
    val periodPart = parts.getOrNull(1)

    Box(modifier = modifier.padding(horizontal = 2.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = timePart, color = Color(0xE6000000), style = strokeStyle)
            if (periodPart != null) {
                Text(text = periodPart, color = Color(0xE6000000), style = strokeStyle)
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = timePart, color = Color.White, style = baseStyle)
            if (periodPart != null) {
                Text(text = periodPart, color = Color.White, style = baseStyle)
            }
        }
    }
}

@Composable
private fun OutlinedRadarTimeSubtitle(
    modifier: Modifier = Modifier
) {
    val text = "Time until next frame"
    val strokeWidthPx = with(LocalDensity.current) { 2.dp.toPx() }
    val baseStyle = TextStyle(
        fontSize = 10.sp,
        lineHeight = 12.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.Monospace
    )
    Box(modifier = modifier.padding(horizontal = 2.dp)) {
        Text(
            text = text,
            color = Color(0xE6000000),
            style = baseStyle.copy(
                drawStyle = Stroke(
                    width = strokeWidthPx,
                    join = StrokeJoin.Round
                ),
                shadow = Shadow(
                    color = Color(0xCC000000),
                    offset = Offset(0f, 1.5f),
                    blurRadius = 3f
                )
            )
        )
        Text(
            text = text,
            color = Color.White,
            style = baseStyle
        )
    }
}

@Composable
private fun RadarSourceCardStack(
    modeKey: Any,
    items: List<RadarSourceOption>,
    selectedId: Any,
    onSelect: (Any) -> Unit,
    modifier: Modifier = Modifier,
    isLeftAligned: Boolean = false,
    minSlotCount: Int = items.size
) {
    if (items.isEmpty()) return
    val selectedIndex = items.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
    val cardWidth = 132.dp
    val cardHeight = 30.dp
    val peekStep = 18.dp
    val clampedSlots = maxOf(items.size, minSlotCount)
    val stackHeight = cardHeight + peekStep * (clampedSlots - 1)
    val tracker = remember(clampedSlots) { CardSlotTracker(clampedSlots) }
    tracker.sync(modeKey, items, selectedIndex)
    val overlayColors = LocalMapOverlayColors.current

    Box(
        modifier = modifier
            .width(cardWidth)
            .height(stackHeight),
        contentAlignment = if (isLeftAligned) Alignment.TopStart else Alignment.TopEnd
    ) {
        for (slot in 0 until clampedSlots) {
            key(slot) {
                val boundId = tracker.slotToItemId[slot]
                val boundItem = boundId?.let { id -> items.firstOrNull { it.id == id } }
                val isActive = boundItem != null
                val depth = tracker.slotLastDepth[slot]
                val isFront = isActive && depth == 0
                val targetOffsetY = if (isActive) peekStep * (items.size - 1 - depth) else peekStep
                val targetScale = (1f - depth * 0.07f).coerceAtLeast(0.82f)
                val targetAlpha = if (isActive) 1f else 0f
                val targetBgColor = when (depth) {
                    0 -> overlayColors.cardFrontBg
                    1 -> overlayColors.cardMidBg
                    else -> overlayColors.cardBackBg
                }
                val targetTextColor = when (depth) {
                    0 -> Color.White
                    1 -> Color(0x99FFFFFF)
                    else -> Color(0x66FFFFFF)
                }
                val targetTopPadding = if (isFront) 8.dp else 2.dp

                val offsetY by animateDpAsState(
                    targetValue = targetOffsetY,
                    animationSpec = tween(durationMillis = 220),
                    label = "card_offset_y"
                )
                val scale by animateFloatAsState(
                    targetValue = targetScale,
                    animationSpec = tween(durationMillis = 220),
                    label = "card_scale"
                )
                val cardAlpha by animateFloatAsState(
                    targetValue = targetAlpha,
                    animationSpec = tween(durationMillis = 220),
                    label = "card_alpha"
                )
                val bgColor by animateColorAsState(
                    targetValue = targetBgColor,
                    animationSpec = tween(durationMillis = 220),
                    label = "card_bg"
                )
                val textColor by animateColorAsState(
                    targetValue = targetTextColor,
                    animationSpec = tween(durationMillis = 220),
                    label = "card_text"
                )
                val topPadding by animateDpAsState(
                    targetValue = targetTopPadding,
                    animationSpec = tween(durationMillis = 220),
                    label = "card_top_pad"
                )
                val clickModifier = if (boundItem != null) {
                    Modifier.clickable {
                        if (isFront) {
                            val nextIndex = (selectedIndex + 1) % items.size
                            onSelect(items[nextIndex].id)
                        } else {
                            onSelect(boundItem.id)
                        }
                    }
                } else {
                    Modifier
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    shadowElevation = if (isFront) 6.dp else 0.dp,
                    color = bgColor,
                    modifier = Modifier
                        .zIndex(if (isActive) (clampedSlots - depth).toFloat() else 0f)
                        .offset { IntOffset(x = 0, y = offsetY.roundToPx()) }
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            alpha = cardAlpha
                            transformOrigin = TransformOrigin(if (isLeftAligned) 0f else 1f, 0f)
                        }
                        .width(cardWidth)
                        .height(cardHeight)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(clickModifier)
                            .padding(top = topPadding, start = 10.dp, end = 10.dp),
                        contentAlignment = if (isLeftAligned) Alignment.TopStart else Alignment.TopEnd
                    ) {
                        Text(
                            text = tracker.slotLastLabel[slot],
                            color = textColor,
                            fontSize = 12.sp,
                            lineHeight = 14.sp,
                            fontWeight = if (isFront) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

private class AppliedStyleCache {
    var visibility: Map<String, Boolean>? = null
    var visibilityTheme: MapTheme? = null
    var colors: Map<String, LayerColorConfig>? = null
    var colorsTheme: MapTheme? = null
    var labelSizes: Map<String, Float>? = null
}

private const val MAP_MIN_ZOOM = 3.5
private const val MAP_MAX_ZOOM = 12.0

private const val MAP_ZOOM_BUTTON_STEP = 0.5

private val USA_CAMERA_BOUNDS: LatLngBounds = LatLngBounds.Builder()
    .include(LatLng(18.9, -179.2))
    .include(LatLng(71.4, -66.9))
    .build()

private val ALL_LABEL_SIZE_GROUPS = setOf(
    "roads-labels",
    "statenames-points",
    "cities-labels"
)

private val CITY_LABEL_LAYERS = listOf(
    "cities-labels-t5",
    "cities-labels-t4",
    "cities-labels-t3",
    "cities-labels-t2",
    "cities-labels-t1"
)

private val ALL_STYLE_GROUPS = setOf(
    "bg",
    "states-fill",
    "regions-fill",
    "urban-fill",
    "cities-fill",
    "lakes-fill",
    "rivers-line",
    "counties-line",
    "cities-line",
    "states-line",
    "roads-casing",
    "roads-line",
    "roads-labels",
    "statenames-points",
    "cities-labels"
)

private const val USGS_IMAGERY_TILE_URL =
    "https://basemap.nationalmap.gov/arcgis/rest/services/USGSImageryOnly/MapServer/tile/{z}/{y}/{x}"

private val SATELLITE_HIDDEN_FILL_LAYERS = setOf(
    "states-fill",
    "regions-fill",
    "urban-fill",
    "cities-fill",
    "lakes-fill"
)

private fun syncSatelliteLayers(
    style: Style,
    mapTheme: MapTheme,
    activeSatPmtilesPath: String?,
    mapView: MapView
) {
    if (mapTheme == MapTheme.SATELLITE) {
        if (activeSatPmtilesPath != null) {
            if (style.getSource("satellite-local") == null) {
                style.addSource(RasterSource("satellite-local", "pmtiles://file://$activeSatPmtilesPath", 256))
            }
            if (style.getLayer("satellite-local") == null) {
                style.addLayerAbove(
                    RasterLayer("satellite-local", "satellite-local")
                        .apply { maxZoom = 9.0f },
                    "bg"
                )
            }
        }
        if (style.getSource("satellite-remote") == null) {
            val remoteSatTileSet = TileSet(
                "2.2.0",
                USGS_IMAGERY_TILE_URL
            ).apply {
                minZoom = if (activeSatPmtilesPath != null) 8.0f else 0.0f
                maxZoom = 16.0f
                setBounds(-179.9f, 18.0f, -65.5f, 72.0f)
            }
            style.addSource(RasterSource("satellite-remote", remoteSatTileSet, 256))
        }
        if (style.getLayer("satellite-remote") == null) {
            val anchorLayerId = if (activeSatPmtilesPath != null) "satellite-local" else "bg"
            val remoteLayer = if (activeSatPmtilesPath != null) {
                RasterLayer("satellite-remote", "satellite-remote")
                    .apply { minZoom = 7.4f }
                    .withProperties(
                        PropertyFactory.rasterFadeDuration(500f),
                        PropertyFactory.rasterBrightnessMax(0.60f),
                        PropertyFactory.rasterContrast(0.25f),
                        PropertyFactory.rasterSaturation(0.40f),
                        PropertyFactory.rasterOpacity(
                            interpolate(
                                linear(),
                                zoom(),
                                stop(7.4f, 0.0f),
                                stop(8.8f, 1.0f)
                            )
                        )
                    )
            } else {
                RasterLayer("satellite-remote", "satellite-remote")
                    .withProperties(
                        PropertyFactory.rasterBrightnessMax(0.75f),
                        PropertyFactory.rasterContrast(0.20f),
                        PropertyFactory.rasterSaturation(0.15f),
                        PropertyFactory.rasterOpacity(1.0f)
                    )
            }
            style.addLayerAbove(remoteLayer, anchorLayerId)
        }
        if (style.getLayer("satellite-ocean-mask") == null) {
            style.addLayerAbove(
                FillLayer("satellite-ocean-mask", "usa-source")
                    .withSourceLayer("ocean_mask")
                    .withProperties(
                        PropertyFactory.fillColor("#273860"),
                        PropertyFactory.fillOpacity(1.0f)
                    ),
                "satellite-remote"
            )
        }
    } else {
        var removedAny = false
        if (style.getLayer("satellite-ocean-mask") != null) {
            style.removeLayer("satellite-ocean-mask")
            removedAny = true
        }
        if (style.getLayer("satellite-remote") != null) {
            style.removeLayer("satellite-remote")
            removedAny = true
        }
        if (style.getSource("satellite-remote") != null) {
            style.removeSource("satellite-remote")
            removedAny = true
        }
        if (style.getLayer("satellite-local") != null) {
            style.removeLayer("satellite-local")
            removedAny = true
        }
        if (style.getSource("satellite-local") != null) {
            style.removeSource("satellite-local")
            removedAny = true
        }
        if (removedAny) {
            mapView.onLowMemory()
        }
    }
}

private fun applyLayerVisibility(
    style: Style,
    layerVisibility: Map<String, Boolean>,
    mapTheme: MapTheme
) {
    val isSatellite = mapTheme == MapTheme.SATELLITE
    layerVisibility.forEach { (layerId, isVisible) ->
        val effectiveVisible = isVisible && !(isSatellite && layerId in SATELLITE_HIDDEN_FILL_LAYERS)
        val visibilityValue = if (effectiveVisible) Property.VISIBLE else Property.NONE
        when (layerId) {
            "cities-labels" -> {
                CITY_LABEL_LAYERS.forEach { subLayerId ->
                    style.getLayer(subLayerId)?.setProperties(PropertyFactory.visibility(visibilityValue))
                }
            }
            "roads-line" -> {
                style.getLayer("roads-casing")?.setProperties(PropertyFactory.visibility(visibilityValue))
                style.getLayer("roads-line")?.setProperties(PropertyFactory.visibility(visibilityValue))
            }
            else -> {
                style.getLayer(layerId)?.setProperties(PropertyFactory.visibility(visibilityValue))
            }
        }
    }
}

private fun createCityLabelLayer(
    id: String,
    filter: Expression,
    startZoom: Float,
    fullZoom: Float,
    textSize: Float
): SymbolLayer {
    val prioritySortKey = subtract(
        literal(0),
        sum(
            toNumber(coalesce(get("POP"), literal(0))),
            division(toNumber(coalesce(get("ALAND"), literal(0))), literal(10000000.0))
        )
    )
    return SymbolLayer(id, "usa-source")
        .withSourceLayer("cities_points")
        .withFilter(filter)
        .apply { minZoom = startZoom }
        .withProperties(
            PropertyFactory.textField(coalesce(get("name"), get("NAME"), get("NAMELSAD"))),
            PropertyFactory.textFont(arrayOf("Noto Sans Regular")),
            PropertyFactory.textSize(textSize),
            PropertyFactory.textColor("#1A1A1A"),
            PropertyFactory.textHaloColor("#FFFFFF"),
            PropertyFactory.textHaloWidth(1.5f),
            PropertyFactory.symbolSortKey(prioritySortKey),
            PropertyFactory.textOpacity(
                interpolate(
                    linear(),
                    zoom(),
                    stop(startZoom, 0.0f),
                    stop(fullZoom, 1.0f)
                )
            )
        )
}

@Composable
private fun RadarRefreshButton(
    isLoading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val rotation = remember { mutableFloatStateOf(0f) }
    val isSpinning = remember { mutableStateOf(false) }
    val iconTint by animateColorAsState(
        targetValue = if (isLoading || isSpinning.value) Color(0xFF4FC3F7) else Color.White,
        animationSpec = tween(durationMillis = 200),
        label = "refresh_icon_tint"
    )

    LaunchedEffect(isLoading) {
        if (isLoading) {
            isSpinning.value = true
            var lastFrameNanos = withFrameNanos { it }
            while (isActive) {
                withFrameNanos { frameNanos ->
                    val deltaNanos = (frameNanos - lastFrameNanos).coerceIn(0L, 100_000_000L)
                    lastFrameNanos = frameNanos
                    rotation.floatValue = (rotation.floatValue + (deltaNanos / 1_000_000_000f) * 400f) % 360f
                }
            }
        } else if (rotation.floatValue > 0.5f) {
            var lastFrameNanos = withFrameNanos { it }
            while (isActive && rotation.floatValue > 0f) {
                withFrameNanos { frameNanos ->
                    val deltaNanos = (frameNanos - lastFrameNanos).coerceIn(0L, 100_000_000L)
                    lastFrameNanos = frameNanos
                    val next = rotation.floatValue + (deltaNanos / 1_000_000_000f) * 400f
                    rotation.floatValue = if (next >= 360f) 0f else next
                }
            }
            isSpinning.value = false
        } else {
            rotation.floatValue = 0f
            isSpinning.value = false
        }
    }

    IconButton(
        onClick = onClick,
        modifier = modifier
            .size(40.dp)
            .background(LocalMapOverlayColors.current.refreshBg, shape = CircleShape)
    ) {
        Icon(
            imageVector = AppIcons.Refresh,
            contentDescription = if (isLoading || isSpinning.value) "Loading Radar" else "Refresh Radar",
            tint = iconTint,
            modifier = Modifier
                .size(22.dp)
                .graphicsLayer { rotationZ = rotation.floatValue }
        )
    }
}

@Composable
private fun ZoomReadout(
    zoomProvider: () -> Float,
    modifier: Modifier = Modifier
) {
    Text(
        text = String.format(Locale.US, "Z: %.1f", zoomProvider()),
        color = Color.Black,
        fontWeight = FontWeight.Bold,
        modifier = modifier
            .background(Color.White.copy(alpha = 0.8f), RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    )
}

@Composable
private fun SavedLocationsButton(
    savedLocations: List<SavedLocation>,
    isHintDismissed: Boolean,
    showLabels: Boolean,
    onDismissHint: () -> Unit,
    onToggleShowLabels: () -> Unit,
    onSelectLocation: (SavedLocation) -> Unit,
    onEditLocation: (SavedLocation) -> Unit,
    onDeleteLocation: (SavedLocation) -> Unit,
    modifier: Modifier = Modifier
) {
    val hasSavedLocations = savedLocations.isNotEmpty()
    val visibleState = remember { MutableTransitionState(false) }
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    val hapticFeedback = LocalHapticFeedback.current
    val horizontalSlopPx = with(density) { 24.dp.toPx() }
    val latestSavedLocations by rememberUpdatedState(savedLocations)
    val latestOnSelectLocation by rememberUpdatedState(onSelectLocation)
    val latestOnToggleShowLabels by rememberUpdatedState(onToggleShowLabels)

    var buttonTopLeftInRoot by remember { mutableStateOf(Offset.Zero) }
    var dropdownBoundsInRoot by remember { mutableStateOf<Rect?>(null) }
    val itemBoundsInRoot = remember { mutableStateMapOf<Int, Rect>() }
    var isSlideSelecting by remember { mutableStateOf(false) }
    var isEditMode by remember { mutableStateOf(false) }
    var hoveredIndex by remember { mutableStateOf<Int?>(null) }
    var dragPointerRootOffset by remember { mutableStateOf<Offset?>(null) }
    val latestIsEditMode by rememberUpdatedState(isEditMode)

    LaunchedEffect(hasSavedLocations) {
        if (!hasSavedLocations) {
            visibleState.targetState = false
            isSlideSelecting = false
            isEditMode = false
            hoveredIndex = null
        }
    }

    LaunchedEffect(savedLocations, isEditMode) {
        itemBoundsInRoot.clear()
    }

    LaunchedEffect(visibleState.targetState) {
        if (visibleState.targetState) {
            scrollState.scrollTo(0)
        } else {
            isEditMode = false
        }
    }

    LaunchedEffect(isSlideSelecting) {
        if (!isSlideSelecting) return@LaunchedEffect
        val edgeZonePx = with(density) { 28.dp.toPx() }
        val maxSpeedPxPerSec = with(density) { 240.dp.toPx() }
        var lastNanos = withFrameNanos { it }
        while (isActive) {
            withFrameNanos { now ->
                val dtSec = ((now - lastNanos).coerceIn(0L, 50_000_000L)) / 1_000_000_000f
                lastNanos = now
                val pointer = dragPointerRootOffset
                val container = dropdownBoundsInRoot
                if (pointer != null && container != null) {
                    if (pointer.x >= container.left - horizontalSlopPx &&
                        pointer.x <= container.right + horizontalSlopPx
                    ) {
                        val bottomOverlap = pointer.y - (container.bottom - edgeZonePx)
                        val topOverlap = (container.top + edgeZonePx) - pointer.y
                        val delta = when {
                            bottomOverlap > 0f && pointer.y <= container.bottom + edgeZonePx && scrollState.canScrollForward ->
                                (bottomOverlap / edgeZonePx).coerceIn(0.2f, 1.5f) * maxSpeedPxPerSec * dtSec
                            topOverlap > 0f && pointer.y >= container.top - edgeZonePx && scrollState.canScrollBackward ->
                                -(topOverlap / edgeZonePx).coerceIn(0.2f, 1.5f) * maxSpeedPxPerSec * dtSec
                            else -> 0f
                        }
                        if (delta != 0f) {
                            scrollState.dispatchRawDelta(delta)
                        }
                    }
                    val hitIdx = resolveHoveredLocationIndex(
                        pointerRoot = pointer,
                        dropdownRect = container,
                        itemRects = itemBoundsInRoot,
                        itemCount = latestSavedLocations.size + 2,
                        horizontalSlopPx = horizontalSlopPx
                    )
                    if (hitIdx != hoveredIndex) {
                        hoveredIndex = hitIdx
                        if (hitIdx != null) {
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    }
                }
            }
        }
    }

    BackHandler(enabled = hasSavedLocations && visibleState.targetState) {
        visibleState.targetState = false
    }

    Box(modifier = modifier) {
        if (hasSavedLocations && visibleState.targetState && !isSlideSelecting) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            visibleState.targetState = false
                        }
                    }
            )
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 8.dp, start = 84.dp, end = 84.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            AnimatedVisibility(
                visible = !hasSavedLocations && !isHintDismissed,
                enter = fadeIn(
                    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
                ),
                exit = fadeOut(
                    animationSpec = tween(durationMillis = 220, easing = FastOutLinearInEasing)
                )
            ) {
                Box(
                    modifier = Modifier
                        .heightIn(min = 32.dp)
                        .background(LocalMapOverlayColors.current.toolbarBg, shape = RoundedCornerShape(8.dp))
                        .clickable(enabled = !hasSavedLocations && !isHintDismissed, onClick = onDismissHint)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Long press anywhere to save\na location & zoom level.\nTo clear this, tap here.",
                        color = Color.White,
                        fontSize = 11.sp,
                        lineHeight = 13.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 3
                    )
                }
            }

            AnimatedVisibility(
                visible = hasSavedLocations,
                enter = fadeIn(
                    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
                ),
                exit = fadeOut(
                    animationSpec = tween(durationMillis = 220, easing = FastOutLinearInEasing)
                )
            ) {
                val overlayColors = LocalMapOverlayColors.current
                Row(
                    modifier = Modifier
                        .height(32.dp)
                        .background(
                            if (visibleState.targetState) overlayColors.toolbarActiveBg else overlayColors.toolbarBg,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .onGloballyPositioned { coords ->
                            buttonTopLeftInRoot = coords.boundsInRoot().topLeft
                        }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                if (latestSavedLocations.isEmpty()) return@awaitEachGesture
                                down.consume()
                                val startPos = down.position
                                val touchSlop = viewConfiguration.touchSlop
                                val wasOpenAtDown = visibleState.targetState
                                var slideActive = false
                                var pointerId = down.id
                                var selectedLocationOnRelease: SavedLocation? = null

                                try {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == pointerId }
                                            ?: event.changes.firstOrNull()
                                            ?: break
                                        pointerId = change.id

                                        if (!change.pressed) {
                                            change.consume()
                                            if (slideActive) {
                                                val selectedIdx = hoveredIndex
                                                when {
                                                    selectedIdx == latestSavedLocations.size -> {
                                                        isEditMode = true
                                                        visibleState.targetState = true
                                                    }
                                                    selectedIdx == latestSavedLocations.size + 1 -> {
                                                        latestOnToggleShowLabels()
                                                        visibleState.targetState = true
                                                    }
                                                    selectedIdx != null && selectedIdx in latestSavedLocations.indices -> {
                                                        visibleState.targetState = false
                                                        selectedLocationOnRelease = latestSavedLocations[selectedIdx]
                                                    }
                                                    else -> {
                                                        visibleState.targetState = false
                                                    }
                                                }
                                            } else {
                                                val movedDist = (change.position - startPos).getDistance()
                                                if (movedDist <= touchSlop) {
                                                    visibleState.targetState = !wasOpenAtDown
                                                }
                                            }
                                            break
                                        }

                                        change.consume()
                                        val dy = change.position.y - startPos.y
                                        val dx = change.position.x - startPos.x
                                        if (!slideActive && !latestIsEditMode) {
                                            val crossedBottomEdge = change.position.y > size.height.toFloat()
                                            val draggedDown = dy > touchSlop * 0.5f && dy > abs(dx)
                                            if (crossedBottomEdge || draggedDown) {
                                                slideActive = true
                                                isSlideSelecting = true
                                                visibleState.targetState = true
                                            }
                                        }

                                        if (slideActive) {
                                            val rootPos = buttonTopLeftInRoot + change.position
                                            dragPointerRootOffset = rootPos
                                            val hitIdx = resolveHoveredLocationIndex(
                                                pointerRoot = rootPos,
                                                dropdownRect = dropdownBoundsInRoot,
                                                itemRects = itemBoundsInRoot,
                                                itemCount = latestSavedLocations.size + 2,
                                                horizontalSlopPx = horizontalSlopPx
                                            )
                                            if (hitIdx != hoveredIndex) {
                                                hoveredIndex = hitIdx
                                                if (hitIdx != null) {
                                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                            }
                                        }
                                    }
                                } finally {
                                    isSlideSelecting = false
                                    hoveredIndex = null
                                    dragPointerRootOffset = null
                                }

                                selectedLocationOnRelease?.let { latestOnSelectLocation(it) }
                            }
                        }
                        .padding(start = 12.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Saved Locations",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Icon(
                        imageVector = AppIcons.KeyboardArrowDown,
                        contentDescription = "Toggle Saved Locations",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (visibleState.currentState || visibleState.targetState) {
            DisposableEffect(Unit) {
                onDispose {
                    dropdownBoundsInRoot = null
                    itemBoundsInRoot.clear()
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 46.dp, start = 16.dp, end = 16.dp)
            ) {
                AnimatedVisibility(
                    visibleState = visibleState,
                    enter = scaleIn(
                        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                        initialScale = 0.85f,
                        transformOrigin = TransformOrigin(0.5f, 0f)
                    ) + fadeIn(
                        animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing)
                    ),
                    exit = scaleOut(
                        animationSpec = tween(durationMillis = 140, easing = FastOutLinearInEasing),
                        targetScale = 0.85f,
                        transformOrigin = TransformOrigin(0.5f, 0f)
                    ) + fadeOut(
                        animationSpec = tween(durationMillis = 120, easing = FastOutLinearInEasing)
                    )
                ) {
                    SavedLocationsDropdownCard(
                        savedLocations = savedLocations,
                        isEditMode = isEditMode,
                        showLabels = showLabels,
                        hoveredIndex = hoveredIndex,
                        scrollState = scrollState,
                        onDropdownBoundsChanged = { dropdownBoundsInRoot = it },
                        onItemBoundsChanged = { index, rect -> itemBoundsInRoot[index] = rect },
                        onSelectLocation = { location ->
                            visibleState.targetState = false
                            onSelectLocation(location)
                        },
                        onToggleEditMode = { isEditMode = !isEditMode },
                        onToggleShowLabels = onToggleShowLabels,
                        onEditLocation = onEditLocation,
                        onDeleteLocation = onDeleteLocation
                    )
                }
            }
        }
    }
}

private fun resolveHoveredLocationIndex(
    pointerRoot: Offset,
    dropdownRect: Rect?,
    itemRects: Map<Int, Rect>,
    itemCount: Int,
    horizontalSlopPx: Float
): Int? {
    val container = dropdownRect ?: return null
    if (pointerRoot.x < container.left - horizontalSlopPx ||
        pointerRoot.x > container.right + horizontalSlopPx ||
        pointerRoot.y < container.top ||
        pointerRoot.y > container.bottom
    ) {
        return null
    }
    var bestIndex: Int? = null
    var bestDistance = Float.MAX_VALUE
    for (i in 0 until itemCount) {
        val rect = itemRects[i] ?: continue
        if (rect.bottom < container.top || rect.top > container.bottom) continue
        val dist = when {
            pointerRoot.y < rect.top -> rect.top - pointerRoot.y
            pointerRoot.y > rect.bottom -> pointerRoot.y - rect.bottom
            else -> 0f
        }
        if (dist < bestDistance) {
            bestDistance = dist
            bestIndex = i
            if (dist == 0f) break
        }
    }
    return bestIndex
}

@Composable
private fun SavedLocationsDropdownCard(
    savedLocations: List<SavedLocation>,
    isEditMode: Boolean,
    showLabels: Boolean,
    hoveredIndex: Int?,
    scrollState: ScrollState,
    onDropdownBoundsChanged: (Rect) -> Unit,
    onItemBoundsChanged: (Int, Rect) -> Unit,
    onSelectLocation: (SavedLocation) -> Unit,
    onToggleEditMode: () -> Unit,
    onToggleShowLabels: () -> Unit,
    onEditLocation: (SavedLocation) -> Unit,
    onDeleteLocation: (SavedLocation) -> Unit
) {
    val overlayColors = LocalMapOverlayColors.current
    val topIndicatorAlpha by animateFloatAsState(
        targetValue = if (scrollState.canScrollBackward) 1f else 0f,
        animationSpec = tween(durationMillis = 150),
        label = "saved_locations_top_scroll_indicator"
    )
    val bottomIndicatorAlpha by animateFloatAsState(
        targetValue = if (scrollState.canScrollForward) 1f else 0f,
        animationSpec = tween(durationMillis = 150),
        label = "saved_locations_bottom_scroll_indicator"
    )
    Surface(
        shape = RoundedCornerShape(12.dp),
        shadowElevation = 6.dp,
        color = overlayColors.toolbarBg,
        modifier = Modifier.onGloballyPositioned { coords ->
            onDropdownBoundsChanged(coords.boundsInRoot())
        }
    ) {
        Box(modifier = Modifier.width(IntrinsicSize.Max)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        val fadeHeightPx = 28.dp.toPx().coerceAtMost(size.height * 0.35f)
                        val topRemainingPx = scrollState.value.toFloat()
                        if (topRemainingPx > 0.5f) {
                            val topFadeStrength = (topRemainingPx / fadeHeightPx).coerceIn(0f, 1f)
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Black.copy(alpha = 1f - topFadeStrength),
                                        Color.Black
                                    ),
                                    startY = 0f,
                                    endY = fadeHeightPx
                                ),
                                topLeft = Offset.Zero,
                                size = androidx.compose.ui.geometry.Size(size.width, fadeHeightPx),
                                blendMode = BlendMode.DstIn
                            )
                        }
                        val bottomRemainingPx = (scrollState.maxValue - scrollState.value).toFloat()
                        if (bottomRemainingPx > 0.5f) {
                            val bottomFadeStrength = (bottomRemainingPx / fadeHeightPx).coerceIn(0f, 1f)
                            val startY = size.height - fadeHeightPx
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Black,
                                        Color.Black.copy(alpha = 1f - bottomFadeStrength)
                                    ),
                                    startY = startY,
                                    endY = size.height
                                ),
                                topLeft = Offset(0f, startY),
                                size = androidx.compose.ui.geometry.Size(size.width, fadeHeightPx),
                                blendMode = BlendMode.DstIn
                            )
                        }
                    }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 416.dp)
                        .verticalScroll(scrollState)
                        .padding(vertical = 6.dp)
                ) {
            savedLocations.forEachIndexed { index, location ->
                val pinColor = remember(location.colorHex) {
                    Color(runCatching { location.colorHex.toColorInt() }.getOrDefault(android.graphics.Color.RED))
                }
                val isHovered = hoveredIndex == index
                val rowClickModifier = if (isEditMode) {
                    Modifier
                } else {
                    Modifier.clickable { onSelectLocation(location) }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isHovered) overlayColors.toolbarActiveBg else Color.Transparent)
                        .onGloballyPositioned { coords ->
                            onItemBoundsChanged(index, coords.boundsInRoot())
                        }
                        .then(rowClickModifier)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                    ) {
                        Icon(
                            imageVector = AppIcons.LocationPin,
                            contentDescription = null,
                            tint = pinColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = location.name,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                    if (isEditMode) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clickable { onEditLocation(location) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = AppIcons.Edit,
                                contentDescription = "Edit ${location.name}",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clickable { onDeleteLocation(location) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = AppIcons.Close,
                                contentDescription = "Delete ${location.name}",
                                tint = Color(0xFFEF4444),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
                if (index < savedLocations.lastIndex) {
                    HorizontalDivider(
                        color = Color(0x1AFFFFFF),
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                }
            }

            HorizontalDivider(
                color = Color(0x26FFFFFF),
                modifier = Modifier.padding(horizontal = 12.dp)
            )

                    val editRowIndex = savedLocations.size
                    val isEditRowHovered = hoveredIndex == editRowIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isEditRowHovered) overlayColors.toolbarActiveBg else Color.Transparent)
                            .onGloballyPositioned { coords ->
                                onItemBoundsChanged(editRowIndex, coords.boundsInRoot())
                            }
                            .clickable(onClick = onToggleEditMode)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
                    ) {
                        if (!isEditMode) {
                            Icon(
                                imageVector = AppIcons.Edit,
                                contentDescription = null,
                                tint = Color(0xCCFFFFFF),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = if (isEditMode) "Done Editing" else "Edit Locations",
                            color = Color(0xCCFFFFFF),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    HorizontalDivider(
                        color = Color(0x26FFFFFF),
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )

            val showLabelsRowIndex = savedLocations.size + 1
            val isShowLabelsRowHovered = hoveredIndex == showLabelsRowIndex
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (isShowLabelsRowHovered) overlayColors.toolbarActiveBg else Color.Transparent)
                    .onGloballyPositioned { coords ->
                        onItemBoundsChanged(showLabelsRowIndex, coords.boundsInRoot())
                    }
                    .clickable(onClick = onToggleShowLabels)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
            ) {
                Checkbox(
                    checked = showLabels,
                    onCheckedChange = null,
                    colors = CheckboxDefaults.colors(
                        checkedColor = Color.White,
                        uncheckedColor = Color(0x99FFFFFF),
                        checkmarkColor = Color(0xFF1A1E24)
                    )
                )
                Text(
                    text = "Show Labels",
                    color = Color(0xCCFFFFFF),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                )
            }
                }
            }
            if (topIndicatorAlpha > 0.01f) {
                Icon(
                    imageVector = AppIcons.KeyboardArrowUp,
                    contentDescription = null,
                    tint = Color(0xCCFFFFFF),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 1.dp)
                        .size(16.dp)
                        .graphicsLayer { alpha = topIndicatorAlpha }
                )
            }
            if (bottomIndicatorAlpha > 0.01f) {
                Icon(
                    imageVector = AppIcons.KeyboardArrowDown,
                    contentDescription = null,
                    tint = Color(0xCCFFFFFF),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 1.dp)
                        .size(16.dp)
                        .graphicsLayer { alpha = bottomIndicatorAlpha }
                )
            }
        }
    }
}

@Composable
private fun SaveNewLocationDialog(
    title: String,
    initialName: String,
    selectedColorHex: String,
    onSelectColor: (String) -> Unit,
    onSave: (String) -> Unit,
    onCancel: () -> Unit
) {
    var locationName by remember(initialName) {
        mutableStateOf(initialName.take(MapDisplayModel.MAX_SAVED_LOCATION_NAME_LENGTH))
    }
    val canSave = locationName.isNotBlank()
    val selectedColor = remember(selectedColorHex) {
        Color(runCatching { selectedColorHex.toColorInt() }.getOrDefault(android.graphics.Color.RED))
    }
    val overlayColors = LocalMapOverlayColors.current

    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            shadowElevation = 6.dp,
            color = overlayColors.toolbarBg,
            modifier = Modifier.width(280.dp)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                HorizontalDivider(color = Color(0x26FFFFFF))

                OutlinedTextField(
                    value = locationName,
                    onValueChange = { locationName = it.take(MapDisplayModel.MAX_SAVED_LOCATION_NAME_LENGTH) },
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "Location name",
                            color = Color(0x80FFFFFF),
                            fontSize = 13.sp
                        )
                    },
                    textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        cursorColor = Color.White,
                        focusedBorderColor = Color(0xCCFFFFFF),
                        unfocusedBorderColor = Color(0x4DFFFFFF),
                        focusedContainerColor = Color(0x33000000),
                        unfocusedContainerColor = Color(0x33000000)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = AppIcons.LocationPin,
                            contentDescription = null,
                            tint = selectedColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Pin Color",
                            color = Color(0xCCFFFFFF),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MapDisplayModel.SAVED_PIN_COLOR_PRESETS.chunked(6).forEach { rowHexes ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                rowHexes.forEach { hex ->
                                    val swatchColor = remember(hex) {
                                        Color(runCatching { hex.toColorInt() }.getOrDefault(android.graphics.Color.RED))
                                    }
                                    val isSelected = hex.equals(selectedColorHex, ignoreCase = true)
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .then(
                                                if (isSelected) {
                                                    Modifier.border(2.dp, Color.White, CircleShape)
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .padding(3.dp)
                                            .background(swatchColor, CircleShape)
                                            .border(
                                                width = 1.dp,
                                                color = Color(0x4DFFFFFF),
                                                shape = CircleShape
                                            )
                                            .clickable { onSelectColor(hex) }
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .background(Color(0x26FFFFFF), RoundedCornerShape(8.dp))
                            .clickable(onClick = onCancel),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Cancel",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .background(
                                color = if (canSave) overlayColors.toolbarActiveBg else Color(0x1AFFFFFF),
                                shape = RoundedCornerShape(8.dp)
                            )
                            .border(
                                width = 1.dp,
                                color = if (canSave) Color(0x66FFFFFF) else Color.Transparent,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .clickable(enabled = canSave) { onSave(locationName) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Save",
                            color = if (canSave) Color.White else Color(0x66FFFFFF),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateAvailableDialog(
    onDownload: () -> Unit,
    onCancel: () -> Unit
) {
    val overlayColors = LocalMapOverlayColors.current
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            shadowElevation = 6.dp,
            color = overlayColors.toolbarBg,
            modifier = Modifier.width(300.dp)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "New version available!",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                HorizontalDivider(color = Color(0x26FFFFFF))
                Text(
                    text = "Click \"Download\" to go directly to the download page to get the .apk installer. Otherwise, click \"Cancel\" to update later. Click the 3-dot icon to access this link again.",
                    color = Color(0xCCFFFFFF),
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .background(Color(0x26FFFFFF), RoundedCornerShape(8.dp))
                            .clickable(onClick = onCancel),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Cancel",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .background(overlayColors.toolbarActiveBg, RoundedCornerShape(8.dp))
                            .border(
                                width = 1.dp,
                                color = Color(0x66FFFFFF),
                                shape = RoundedCornerShape(8.dp)
                            )
                            .clickable(onClick = onDownload),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Download",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PulsingUpdateAvailableNotice(
    releaseUrl: String,
    modifier: Modifier = Modifier
) {
    val uriHandler = LocalUriHandler.current
    val infiniteTransition = rememberInfiniteTransition(label = "update_pulse_transition")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "update_pulse_alpha"
    )
    val annotatedText = buildAnnotatedString {
        withStyle(
            SpanStyle(
                color = Color(0xFF4ADE80).copy(alpha = pulseAlpha),
                fontWeight = FontWeight.Bold
            )
        ) {
            append("Update available!")
        }
        append(" ")
        withLink(
            LinkAnnotation.Clickable(
                tag = "update_download",
                styles = TextLinkStyles(
                    style = SpanStyle(
                        color = Color(0xFF7DD3FC),
                        textDecoration = TextDecoration.Underline
                    )
                ),
                linkInteractionListener = {
                    runCatching { uriHandler.openUri(releaseUrl) }
                }
            )
        ) {
            append("Click here to be taken to the download page.")
        }
    }

    Text(
        text = annotatedText,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        textAlign = TextAlign.Center,
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
    )
}

@Composable
private fun SettingsScreen(
    sideToolbarSide: SideToolbarSide,
    onSelectSideToolbarSide: (SideToolbarSide) -> Unit,
    pastFrameCount: Int,
    onSelectPastFrameCount: (Int) -> Unit,
    futureFrameCount: Int,
    onSelectFutureFrameCount: (Int) -> Unit,
    availableUpdate: AppUpdateInfo?,
    onOpenGplLicense: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val isRight = sideToolbarSide == SideToolbarSide.RIGHT
    val uriHandler = LocalUriHandler.current
    val scrollState = rememberScrollState()

    Surface(
        color = Color(0xFF14181E),
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {}
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = AppIcons.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White
                    )
                }
                Text(
                    text = "Settings & Info",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            HorizontalDivider(color = Color(0x26FFFFFF))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        val remainingPx = (scrollState.maxValue - scrollState.value).toFloat()
                        if (remainingPx > 0.5f) {
                            val fadeHeightPx = 48.dp.toPx().coerceAtMost(size.height)
                            val fadeStrength = (remainingPx / fadeHeightPx).coerceIn(0f, 1f)
                            val startY = size.height - fadeHeightPx
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Black,
                                        Color.Black.copy(alpha = 1f - fadeStrength)
                                    ),
                                    startY = startY,
                                    endY = size.height
                                ),
                                topLeft = Offset(0f, startY),
                                size = androidx.compose.ui.geometry.Size(size.width, fadeHeightPx),
                                blendMode = BlendMode.DstIn
                            )
                        }
                    }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Toolbar side",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Left",
                                color = if (!isRight) Color.White else Color(0x80FFFFFF),
                                fontSize = 13.sp,
                                fontWeight = if (!isRight) FontWeight.Bold else FontWeight.Medium,
                                modifier = Modifier
                                    .clickable { onSelectSideToolbarSide(SideToolbarSide.LEFT) }
                                    .padding(vertical = 4.dp)
                            )
                            Switch(
                                checked = isRight,
                                onCheckedChange = { checked ->
                                    onSelectSideToolbarSide(
                                        if (checked) SideToolbarSide.RIGHT else SideToolbarSide.LEFT
                                    )
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = RADAR_TOOLBAR_ACTIVE_BG,
                                    checkedBorderColor = Color(0x66FFFFFF),
                                    uncheckedThumbColor = Color.White,
                                    uncheckedTrackColor = RADAR_TOOLBAR_ACTIVE_BG,
                                    uncheckedBorderColor = Color(0x66FFFFFF)
                                )
                            )
                            Text(
                                text = "Right",
                                color = if (isRight) Color.White else Color(0x80FFFFFF),
                                fontSize = 13.sp,
                                fontWeight = if (isRight) FontWeight.Bold else FontWeight.Medium,
                                modifier = Modifier
                                    .clickable { onSelectSideToolbarSide(SideToolbarSide.RIGHT) }
                                    .padding(vertical = 4.dp)
                            )
                        }
                    }

                    FrameCountSettingRow(
                        title = "Past frame count",
                        value = pastFrameCount,
                        min = RadarViewModel.MIN_PAST_FRAME_COUNT,
                        max = RadarViewModel.MAX_PAST_FRAME_COUNT,
                        subtextProvider = { count ->
                            "${RadarViewModel.PAST_CADENCE_MINUTES} min per frame (~5 min/scan local) • ${formatFrameDuration(count * RadarViewModel.PAST_CADENCE_MINUTES)}"
                        },
                        onCommit = onSelectPastFrameCount
                    )

                    FrameCountSettingRow(
                        title = "Future frame count",
                        value = futureFrameCount,
                        min = RadarViewModel.MIN_FUTURE_FRAME_COUNT,
                        max = RadarViewModel.MAX_FUTURE_FRAME_COUNT,
                        subtextProvider = { count ->
                            "${RadarViewModel.FORECAST_CADENCE_MINUTES} min per frame • ${formatFrameDuration(count * RadarViewModel.FORECAST_CADENCE_MINUTES)}"
                        },
                        onCommit = onSelectFutureFrameCount
                    )

                    HorizontalDivider(color = Color(0x26FFFFFF))

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "ReadyRadar v${BuildConfig.VERSION_NAME}",
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            if (availableUpdate != null) {
                                PulsingUpdateAvailableNotice(releaseUrl = availableUpdate.releaseUrl)
                            }
                            Row(
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Project Homepage: ",
                                    color = Color(0xCCFFFFFF),
                                    fontSize = 12.sp
                                )
                                Text(
                                    text = "ReadyRadar on GitHub",
                                    color = Color(0xFF7DD3FC),
                                    fontSize = 12.sp,
                                    textDecoration = TextDecoration.Underline,
                                    modifier = Modifier
                                        .clickable {
                                            runCatching {
                                                uriHandler.openUri("https://github.com/crustyoldhuman/ReadyRadar")
                                            }
                                        }
                                        .padding(vertical = 2.dp)
                                )
                            }
                        }

                        Text(
                            text = "Sources Information",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp)
                        )

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = RADAR_TOOLBAR_BG,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(0.5.dp, Color(0x26FFFFFF), RoundedCornerShape(12.dp))
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                READY_RADAR_SERVICE_CREDITS.forEachIndexed { index, credit ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Text(
                                            text = credit.name,
                                            color = Color.White,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = credit.description,
                                            color = Color(0xCCFFFFFF),
                                            fontSize = 12.sp,
                                            lineHeight = 16.sp
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            credit.links.forEachIndexed { linkIdx, link ->
                                                if (linkIdx > 0) {
                                                    Text(
                                                        text = "•",
                                                        color = Color(0x80FFFFFF),
                                                        fontSize = 11.sp
                                                    )
                                                }
                                                Text(
                                                    text = link.label,
                                                    color = Color(0xFF7DD3FC),
                                                    fontSize = 11.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    textDecoration = TextDecoration.Underline,
                                                    modifier = Modifier
                                                        .clickable {
                                                            runCatching { uriHandler.openUri(link.url) }
                                                        }
                                                        .padding(vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                    if (index < READY_RADAR_SERVICE_CREDITS.lastIndex) {
                                        HorizontalDivider(
                                            color = Color(0x1AFFFFFF),
                                            modifier = Modifier.padding(horizontal = 14.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Made with love by crustyoldhuman",
                                color = Color(0xCCFFFFFF),
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "For other programs by them, check out:",
                                color = Color(0x99FFFFFF),
                                fontSize = 11.sp,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "https://github.com/crustyoldhuman",
                                color = Color(0xFF7DD3FC),
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                textDecoration = TextDecoration.Underline,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .clickable {
                                        runCatching { uriHandler.openUri("https://github.com/crustyoldhuman") }
                                    }
                                    .padding(vertical = 2.dp)
                            )
                        }

                        HorizontalDivider(
                            color = Color(0x1AFFFFFF),
                            modifier = Modifier.padding(top = 6.dp)
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Licensed under GNU General Public License v3.0",
                                color = Color(0x99FFFFFF),
                                fontSize = 11.sp,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "View GNU GPL v3.0 License",
                                color = Color(0xFF7DD3FC),
                                fontSize = 12.sp,
                                textDecoration = TextDecoration.Underline,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .clickable(onClick = onOpenGplLicense)
                                    .padding(vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GplLicenseDialog(
    paragraphs: List<String>?,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false
        )
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            shadowElevation = 6.dp,
            color = Color(0xFF1A1E24),
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.82f)
                .border(0.5.dp, Color(0x26FFFFFF), RoundedCornerShape(12.dp))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "GNU GPL v3.0 License",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = AppIcons.Close,
                            contentDescription = "Close License",
                            tint = Color(0xCCFFFFFF),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                HorizontalDivider(color = Color(0x26FFFFFF))

                if (paragraphs == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Loading license...",
                            color = Color(0x99FFFFFF),
                            fontSize = 12.sp
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(paragraphs) { paragraph ->
                            Text(
                                text = paragraph,
                                color = Color(0xD9FFFFFF),
                                fontSize = 12.sp,
                                lineHeight = 18.sp
                            )
                        }
                    }
                }

                HorizontalDivider(color = Color(0x26FFFFFF))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .background(RADAR_TOOLBAR_ACTIVE_BG, RoundedCornerShape(8.dp))
                        .border(1.dp, Color(0x66FFFFFF), RoundedCornerShape(8.dp))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Close",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun FrameCountSettingRow(
    title: String,
    value: Int,
    min: Int,
    max: Int,
    subtextProvider: (Int) -> String,
    onCommit: (Int) -> Unit
) {
    val sliderState = remember(min, max) {
        SliderState(
            value = value.coerceIn(min, max).toFloat(),
            steps = (max - min - 1).coerceAtLeast(0),
            trackRange = min.toFloat()..max.toFloat()
        )
    }
    LaunchedEffect(sliderState, value) {
        val clamped = value.coerceIn(min, max).toFloat()
        if (sliderState.value != clamped) {
            sliderState.value = clamped
        }
    }
    val draftValue = sliderState.value.roundToInt().coerceIn(min, max)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = draftValue.toString(),
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }
        Text(
            text = subtextProvider(draftValue),
            color = Color(0x99FFFFFF),
            fontSize = 11.sp,
            lineHeight = 14.sp
        )
        Slider(
            state = sliderState,
            onValueChange = { raw ->
                sliderState.value = raw.roundToInt().coerceIn(min, max).toFloat()
            },
            onValueChangeFinished = {
                onCommit(sliderState.value.roundToInt().coerceIn(min, max))
            },
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color(0xFF7DD3FC),
                inactiveTrackColor = Color(0x33FFFFFF),
                activeTickColor = Color(0x9914181E),
                inactiveTickColor = Color(0x4DFFFFFF)
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .offset(y = (-6).dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = min.toString(),
                color = Color(0x80FFFFFF),
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace
            )
            Text(
                text = max.toString(),
                color = Color(0x80FFFFFF),
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

private fun formatFrameDuration(totalMinutes: Int): String {
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    val hourLabel = if (hours == 1) "hour" else "hours"
    val minuteLabel = if (minutes == 1) "minute" else "minutes"
    return when {
        hours > 0 && minutes > 0 -> "$hours $hourLabel $minutes $minuteLabel"
        hours > 0 -> "$hours $hourLabel"
        else -> "$minutes $minuteLabel"
    }
}

private data class ServiceLink(
    val label: String,
    val url: String
)

private data class ServiceCredit(
    val name: String,
    val description: String,
    val links: List<ServiceLink>
)

private val READY_RADAR_SERVICE_CREDITS: List<ServiceCredit> = listOf(
    ServiceCredit(
        name = "NOAA / NWS OpenGeo WMS",
        description = "Powers National \"Precipitation\" past radar loops (CONUS, Alaska, and Hawaii) and Alaska/Hawaii \"Live Frame\" views using quality-controlled composite reflectivity.",
        links = listOf(ServiceLink("opengeo.ncep.noaa.gov", "https://opengeo.ncep.noaa.gov"))
    ),
    ServiceCredit(
        name = "Iowa Environmental Mesonet (IEM)",
        description = "Powers National \"Live Frame\" (CONUS MRMS SeamlessHSR mosaic), future forecast frames (\"Loop Future\" / \"Loop All\") for National and Local \"Precipitation\" (NCEP HRRR simulated reflectivity), and WSR-88D station metadata.",
        links = listOf(ServiceLink("mesonet.agron.iastate.edu", "https://mesonet.agron.iastate.edu"))
    ),
    ServiceCredit(
        name = "AWS Open Data — Unidata NEXRAD Level 3",
        description = "Powers Local \"Precipitation\" (past scans) and Local \"Hail & Debris\" using 250 m super-resolution WSR-88D Level 3 radar scans.",
        links = listOf(ServiceLink("registry.opendata.aws/noaa-nexrad", "https://registry.opendata.aws/noaa-nexrad/"))
    ),
    ServiceCredit(
        name = "Open-Meteo (NOAA GFS / HRRR Seamless)",
        description = "Powers Local \"Wind\" (past and future frames) using a 10 m surface wind speed and direction vector grid.",
        links = listOf(ServiceLink("open-meteo.com", "https://open-meteo.com"))
    ),
    ServiceCredit(
        name = "USGS — The National Map",
        description = "Powers the \"Satellite\" map theme with public-domain imagery tiles (USGSImageryOnly) for both offline national and online local views.",
        links = listOf(ServiceLink("basemap.nationalmap.gov", "https://basemap.nationalmap.gov/arcgis/rest/services/USGSImageryOnly/MapServer"))
    ),
    ServiceCredit(
        name = "Natural Earth",
        description = "Powers offline vector basemap geography across \"Light\", \"Dark\", and \"Satellite\" themes, including states, counties, physiographic regions, highways, rivers, lakes, and urban areas.",
        links = listOf(ServiceLink("naturalearthdata.com", "https://www.naturalearthdata.com"))
    ),
    ServiceCredit(
        name = "U.S. Census Bureau",
        description = "Powers municipal boundaries and city label prioritization across all map themes via TIGER/Line 2026 place boundaries and 2024 ACS 5-Year population estimates.",
        links = listOf(ServiceLink("census.gov", "https://www.census.gov"))
    ),
    ServiceCredit(
        name = "MapLibre Native & PMTiles",
        description = "Open-source GPU vector/raster map rendering engine and single-file offline tile archive format powering the map display.",
        links = listOf(
            ServiceLink("maplibre.org", "https://maplibre.org"),
            ServiceLink("protomaps.com", "https://protomaps.com")
        )
    )
)

private enum class RadarLegendMode {
    PRECIPITATION,
    WIND,
    HAIL_DEBRIS
}

@Composable
private fun RadarLegendButton(
    zoomProvider: () -> Float,
    nationalProduct: RadarMosaicProduct,
    localProduct: NexradProduct
) {
    val visibleState = remember { MutableTransitionState(false) }
    val popupOffsetY = with(LocalDensity.current) { 38.dp.roundToPx() }
    val overlayColors = LocalMapOverlayColors.current

    Box {
        Box(
            modifier = Modifier
                .height(32.dp)
                .background(
                    if (visibleState.targetState) overlayColors.toolbarActiveBg else overlayColors.refreshBg,
                    shape = RoundedCornerShape(8.dp)
                )
                .clickable { visibleState.targetState = !visibleState.targetState }
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Legend",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }

        if (visibleState.currentState || visibleState.targetState) {
            val isLocalMode = zoomProvider() >= RADAR_LOCAL_MODE_ZOOM
            val mode = when {
                !isLocalMode -> RadarLegendMode.PRECIPITATION
                localProduct == NexradProduct.N0G -> RadarLegendMode.WIND
                localProduct == NexradProduct.N0C -> RadarLegendMode.HAIL_DEBRIS
                else -> RadarLegendMode.PRECIPITATION
            }
            val title = when {
                !isLocalMode && nationalProduct.isLiveSingleFrame -> "Live Precipitation"
                mode == RadarLegendMode.PRECIPITATION -> "Precipitation"
                mode == RadarLegendMode.WIND -> "Surface Wind"
                else -> "Hail & Debris"
            }

            Popup(
                alignment = Alignment.TopEnd,
                offset = IntOffset(x = 0, y = popupOffsetY),
                onDismissRequest = { visibleState.targetState = false },
                properties = PopupProperties(
                    focusable = true,
                    dismissOnBackPress = true,
                    dismissOnClickOutside = true
                )
            ) {
                AnimatedVisibility(
                    visibleState = visibleState,
                    enter = scaleIn(
                        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                        initialScale = 0.85f,
                        transformOrigin = TransformOrigin(1f, 0f)
                    ) + fadeIn(
                        animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing)
                    ),
                    exit = scaleOut(
                        animationSpec = tween(durationMillis = 140, easing = FastOutLinearInEasing),
                        targetScale = 0.85f,
                        transformOrigin = TransformOrigin(1f, 0f)
                    ) + fadeOut(
                        animationSpec = tween(durationMillis = 120, easing = FastOutLinearInEasing)
                    )
                ) {
                    RadarLegendCard(
                        mode = mode,
                        title = title
                    )
                }
            }
        }
    }
}

@Composable
private fun RadarLegendCard(
    mode: RadarLegendMode,
    title: String
) {
    val subtitle = when (mode) {
        RadarLegendMode.PRECIPITATION -> "Rain & storm intensity"
        RadarLegendMode.WIND -> "Arrows point downwind; longer = faster"
        RadarLegendMode.HAIL_DEBRIS -> "Uniform rain vs. hail & debris"
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        shadowElevation = 6.dp,
        color = LocalMapOverlayColors.current.toolbarBg,
        modifier = Modifier.width(236.dp)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = subtitle,
                    color = Color(0xB3FFFFFF),
                    fontSize = 11.sp
                )
            }
            HorizontalDivider(color = Color(0x26FFFFFF))
            when (mode) {
                RadarLegendMode.PRECIPITATION -> PrecipitationLegendContent()
                RadarLegendMode.WIND -> WindLegendContent()
                RadarLegendMode.HAIL_DEBRIS -> HailDebrisLegendContent()
            }
        }
    }
}

@Composable
private fun PrecipitationLegendContent() {
    val gradientColors = remember {
        val steps = 16
        List(steps) { i ->
            val dbz = 10f + (i.toFloat() / (steps - 1)) * 63f
            Color(NexradColorLut.reflectivityArgb(dbz) or 0xFF000000.toInt())
        }
    }
    val rows = remember {
        listOf(
            (NexradColorLut.reflectivityArgb(18f) or 0xFF000000.toInt()) to "Light rain / mist",
            (NexradColorLut.reflectivityArgb(28f) or 0xFF000000.toInt()) to "Steady rain",
            (NexradColorLut.reflectivityArgb(38f) or 0xFF000000.toInt()) to "Moderate–heavy rain",
            (NexradColorLut.reflectivityArgb(50f) or 0xFF000000.toInt()) to "Heavy storm",
            (NexradColorLut.reflectivityArgb(64f) or 0xFF000000.toInt()) to "Severe / possible hail"
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LegendColorBar(
            colors = gradientColors,
            startLabel = "Light",
            endLabel = "Extreme"
        )
        rows.forEach { (argb, label) ->
            LegendSwatchRow(color = Color(argb), label = label)
        }
    }
}

@Composable
private fun WindLegendContent() {
    val labels = remember { listOf("Light", "Breezy", "Windy", "Strong", "Severe") }
    val maxShaft = remember { WIND_ARROW_TIERS.maxOf { it.shaftLengthPx }.coerceAtLeast(1f) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        WIND_ARROW_TIERS.forEachIndexed { idx, spec ->
            val speedRange = WindGridData.SPEED_TIER_LABELS.getOrElse(idx) { "" }
            val descriptor = labels.getOrElse(idx) { "" }
            val ratio = (spec.shaftLengthPx / maxShaft).coerceIn(0f, 1f)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Canvas(
                    modifier = Modifier
                        .width(42.dp)
                        .height(14.dp)
                ) {
                    val cy = size.height / 2f
                    val pad = 2.dp.toPx()
                    val maxLen = (size.width - pad * 2f).coerceAtLeast(6f)
                    val arrowLen = maxLen * ratio
                    val tipX = pad + arrowLen
                    val headLen = (2.6.dp.toPx() + 3.0.dp.toPx() * ratio).coerceAtMost(arrowLen * 0.65f)
                    val headHalfH = headLen * 0.65f
                    val strokeW = 1.5.dp.toPx() + 1.2.dp.toPx() * ratio

                    val arrowPath = Path().apply {
                        moveTo(pad, cy)
                        lineTo(tipX, cy)
                        moveTo(tipX - headLen, cy - headHalfH)
                        lineTo(tipX, cy)
                        lineTo(tipX - headLen, cy + headHalfH)
                    }
                    drawPath(
                        path = arrowPath,
                        color = Color(spec.colorArgb),
                        style = Stroke(
                            width = strokeW,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }
                Text(
                    text = descriptor,
                    color = Color.White,
                    fontSize = 11.sp,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = speedRange,
                    color = Color(0xCCFFFFFF),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

@Composable
private fun HailDebrisLegendContent() {
    val gradientColors = remember {
        val steps = 16
        List(steps) { i ->
            val cc = 0.20f + (i.toFloat() / (steps - 1)) * 0.85f
            Color(NexradColorLut.correlationArgb(cc) or 0xFF000000.toInt())
        }
    }
    val rows = remember {
        listOf(
            (NexradColorLut.correlationArgb(0.98f) or 0xFF000000.toInt()) to "Uniform rain or snow",
            (NexradColorLut.correlationArgb(0.85f) or 0xFF000000.toInt()) to "Mixed rain, sleet, or small hail",
            (NexradColorLut.correlationArgb(0.70f) or 0xFF000000.toInt()) to "Large hail or mixed targets",
            (NexradColorLut.correlationArgb(0.45f) or 0xFF000000.toInt()) to "Debris or non-weather"
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LegendColorBar(
            colors = gradientColors,
            startLabel = "Debris / Hail",
            endLabel = "Uniform Rain"
        )
        rows.forEach { (argb, label) ->
            LegendSwatchRow(color = Color(argb), label = label)
        }
    }
}

@Composable
private fun LegendColorBar(
    colors: List<Color>,
    startLabel: String,
    endLabel: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .background(
                    brush = Brush.horizontalGradient(colors),
                    shape = RoundedCornerShape(5.dp)
                )
                .border(0.5.dp, Color(0x4DFFFFFF), RoundedCornerShape(5.dp))
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = startLabel, color = Color(0x99FFFFFF), fontSize = 10.sp)
            Text(text = endLabel, color = Color(0x99FFFFFF), fontSize = 10.sp)
        }
    }
}

@Composable
private fun LegendSwatchRow(
    color: Color,
    label: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color, RoundedCornerShape(3.dp))
                .border(0.5.dp, Color(0x4DFFFFFF), RoundedCornerShape(3.dp))
        )
        Text(
            text = label,
            color = Color.White,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun CompassButton(
    isCompassTrackingEnabled: Boolean,
    bearingProvider: () -> Float,
    onClick: () -> Unit
) {
    val overlayColors = LocalMapOverlayColors.current
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(60.dp) // TUNE HERE: Adjust overall circle size
            .background(if (isCompassTrackingEnabled) overlayColors.toolbarActiveBg else overlayColors.toolbarBg, shape = CircleShape)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { rotationZ = -bearingProvider() },
            contentAlignment = Alignment.Center
        ) {
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val centerX = size.width / 2f
                        val triangleHeight = 28.dp.toPx() // TUNE HERE: Adjust triangle height
                        val halfWidth = 5.dp.toPx() // TUNE HERE: Adjust triangle width

                        val redPath = Path().apply {
                            moveTo(centerX, 0f)
                            lineTo(centerX + halfWidth, triangleHeight)
                            lineTo(centerX - halfWidth, triangleHeight)
                            close()
                        }
                        onDrawBehind {
                            drawPath(path = redPath, color = Color.Red)
                        }
                    }
            )
            // TUNE HERE: Adjust fontSize, padding, and offsets below to fine-tune letter positioning
            Text("N", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp))
            Text("S", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomCenter).offset(y = 2.dp))
            Text("E", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterEnd).padding(end = 6.dp))
            Text("W", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterStart).padding(start = 6.dp))
        }
    }
}

private val HEX_COLOR_REGEX = Regex("^#[0-9A-Fa-f]{6}$")

private fun LayerColorConfig.toMapLibreRgba(): String {
    val colorInt = runCatching { hex.toColorInt() }.getOrDefault(android.graphics.Color.GRAY)
    val r = android.graphics.Color.red(colorInt)
    val g = android.graphics.Color.green(colorInt)
    val b = android.graphics.Color.blue(colorInt)
    val a = opacity.coerceIn(0f, 1f)
    return String.format(Locale.US, "rgba(%d, %d, %d, %.3f)", r, g, b, a)
}

private fun hexToHsv(hex: String): FloatArray {
    val hsv = FloatArray(3)
    val colorInt = runCatching { hex.toColorInt() }.getOrDefault(android.graphics.Color.GRAY)
    android.graphics.Color.colorToHSV(colorInt, hsv)
    return hsv
}

private fun hsvToHex(h: Float, s: Float, v: Float): String {
    val colorInt = android.graphics.Color.HSVToColor(
        floatArrayOf(h.coerceIn(0f, 360f), s.coerceIn(0f, 1f), v.coerceIn(0f, 1f))
    )
    return String.format(Locale.US, "#%06X", 0xFFFFFF and colorInt)
}

private fun buildRegionsFillColorExpression(
    layerColors: Map<String, LayerColorConfig>,
    mapTheme: MapTheme
): Expression {
    val defaults = MapDisplayModel.defaultColorsFor(mapTheme)
    fun rgba(featureClass: String): String =
        (layerColors["regions-fill:$featureClass"] ?: defaults.getValue("regions-fill:$featureClass")).toMapLibreRgba()

    return match(
        coalesce(get("featurecla"), get("FEATURECLA"), literal("")),
        literal("rgba(0, 0, 0, 0)"),
        stop("Plain", rgba("Plain")),
        stop("Tundra", rgba("Tundra")),
        stop("Basin", rgba("Basin")),
        stop("Plateau", rgba("Plateau")),
        stop("Desert", rgba("Desert")),
        stop("Foothills", rgba("Foothills")),
        stop("Range/mtn", rgba("Range/mtn")),
        stop("Valley", rgba("Valley")),
        stop("Delta", rgba("Delta")),
        stop("Gorge", rgba("Gorge"))
    )
}

private fun applyLayerGroups(
    style: Style,
    groups: Set<String>,
    layerColors: Map<String, LayerColorConfig>,
    mapTheme: MapTheme
) {
    val defaults = MapDisplayModel.defaultColorsFor(mapTheme)
    fun cfg(key: String): LayerColorConfig =
        layerColors[key] ?: defaults.getValue(key)

    groups.forEach { group ->
        when (group) {
            "bg" -> {
                val bg = cfg("bg")
                style.getLayer("bg")?.setProperties(
                    PropertyFactory.backgroundColor(bg.hex),
                    PropertyFactory.backgroundOpacity(bg.opacity)
                )
                style.getLayer("satellite-ocean-mask")?.setProperties(
                    PropertyFactory.fillColor(bg.hex),
                    PropertyFactory.fillOpacity(bg.opacity)
                )
            }
            "states-fill" -> {
                val statesFill = cfg("states-fill")
                style.getLayer("states-fill")?.setProperties(
                    PropertyFactory.fillColor(statesFill.hex),
                    PropertyFactory.fillOpacity(statesFill.opacity)
                )
            }
            "regions-fill" -> {
                style.getLayer("regions-fill")?.setProperties(
                    PropertyFactory.fillColor(buildRegionsFillColorExpression(layerColors, mapTheme)),
                    PropertyFactory.fillOpacity(1.0f)
                )
            }
            "urban-fill" -> {
                val urbanFill = cfg("urban-fill")
                style.getLayer("urban-fill")?.setProperties(
                    PropertyFactory.fillColor(urbanFill.hex),
                    PropertyFactory.fillOpacity(
                        interpolate(
                            linear(),
                            zoom(),
                            stop(3.8f, 0.0f),
                            stop(4.2f, urbanFill.opacity)
                        )
                    )
                )
            }
            "cities-fill" -> {
                val citiesFill = cfg("cities-fill")
                style.getLayer("cities-fill")?.setProperties(
                    PropertyFactory.fillColor(citiesFill.hex),
                    PropertyFactory.fillOpacity(
                        interpolate(
                            linear(),
                            zoom(),
                            stop(6.0f, 0.0f),
                            stop(6.4f, citiesFill.opacity)
                        )
                    )
                )
            }
            "lakes-fill" -> {
                val lakesFill = cfg("lakes-fill")
                style.getLayer("lakes-fill")?.setProperties(
                    PropertyFactory.fillColor(lakesFill.hex),
                    PropertyFactory.fillOpacity(lakesFill.opacity)
                )
            }
            "rivers-line" -> {
                val riversLine = cfg("rivers-line")
                style.getLayer("rivers-line")?.setProperties(
                    PropertyFactory.lineColor(riversLine.hex),
                    PropertyFactory.lineOpacity(riversLine.opacity)
                )
            }
            "counties-line" -> {
                val countiesLine = cfg("counties-line")
                style.getLayer("counties-line")?.setProperties(
                    PropertyFactory.lineColor(countiesLine.hex),
                    PropertyFactory.lineOpacity(
                        interpolate(
                            linear(),
                            zoom(),
                            stop(5.0f, 0.0f),
                            stop(5.4f, countiesLine.opacity)
                        )
                    )
                )
            }
            "cities-line" -> {
                val citiesLine = cfg("cities-line")
                style.getLayer("cities-line")?.setProperties(
                    PropertyFactory.lineColor(citiesLine.hex),
                    PropertyFactory.lineOpacity(
                        interpolate(
                            linear(),
                            zoom(),
                            stop(6.0f, 0.0f),
                            stop(6.4f, citiesLine.opacity)
                        )
                    )
                )
            }
            "states-line" -> {
                val statesLine = cfg("states-line")
                style.getLayer("states-line")?.setProperties(
                    PropertyFactory.lineColor(statesLine.hex),
                    PropertyFactory.lineOpacity(statesLine.opacity)
                )
            }
            "roads-casing" -> {
                val stateCasingRgba = cfg("roads-casing:State").toMapLibreRgba()
                style.getLayer("roads-casing")?.setProperties(
                    PropertyFactory.lineColor(
                        match(
                            coalesce(get("class"), literal("")),
                            literal(stateCasingRgba),
                            stop("Interstate", cfg("roads-casing:Interstate").toMapLibreRgba()),
                            stop("Federal", cfg("roads-casing:Federal").toMapLibreRgba()),
                            stop("State", stateCasingRgba)
                        )
                    )
                )
            }
            "roads-line" -> {
                val stateLineRgba = cfg("roads-line:State").toMapLibreRgba()
                style.getLayer("roads-line")?.setProperties(
                    PropertyFactory.lineColor(
                        match(
                            coalesce(get("class"), literal("")),
                            literal(stateLineRgba),
                            stop("Interstate", cfg("roads-line:Interstate").toMapLibreRgba()),
                            stop("Federal", cfg("roads-line:Federal").toMapLibreRgba()),
                            stop("State", stateLineRgba)
                        )
                    )
                )
            }
            "roads-labels" -> {
                val stateLabelRgba = cfg("roads-labels:State").toMapLibreRgba()
                style.getLayer("roads-labels")?.setProperties(
                    PropertyFactory.textColor(
                        match(
                            coalesce(get("class"), literal("")),
                            literal(stateLabelRgba),
                            stop("Interstate", cfg("roads-labels:Interstate").toMapLibreRgba()),
                            stop("Federal", cfg("roads-labels:Federal").toMapLibreRgba()),
                            stop("State", stateLabelRgba)
                        )
                    ),
                    PropertyFactory.textHaloColor(cfg("roads-labels:halo").toMapLibreRgba())
                )
            }
            "statenames-points" -> {
                style.getLayer("statenames-points")?.setProperties(
                    PropertyFactory.textColor(cfg("statenames-points:text").toMapLibreRgba()),
                    PropertyFactory.textHaloColor(cfg("statenames-points:halo").toMapLibreRgba())
                )
            }
            "cities-labels" -> {
                val cityLabelTextRgba = cfg("cities-labels:text").toMapLibreRgba()
                val cityLabelHaloRgba = cfg("cities-labels:halo").toMapLibreRgba()
                CITY_LABEL_LAYERS.forEach { subLayerId ->
                    style.getLayer(subLayerId)?.setProperties(
                        PropertyFactory.textColor(cityLabelTextRgba),
                        PropertyFactory.textHaloColor(cityLabelHaloRgba)
                    )
                }
                style.getLayer(SAVED_LOCATIONS_LAYER_ID)?.setProperties(
                    PropertyFactory.textColor(cityLabelTextRgba),
                    PropertyFactory.textHaloColor(cityLabelHaloRgba)
                )
            }
        }
    }
}

private fun applyLabelSizeGroups(
    style: Style,
    groups: Set<String>,
    labelSizes: Map<String, Float>
) {
    fun sz(key: String): Float = labelSizes[key] ?: MapDisplayModel.DEFAULT_LABEL_SIZES.getValue(key)

    groups.forEach { group ->
        when (group) {
            "roads-labels" -> {
                val stateSize = sz("roads-labels:State")
                style.getLayer("roads-labels")?.setProperties(
                    PropertyFactory.textSize(
                        match(
                            coalesce(get("class"), literal("")),
                            literal(stateSize),
                            stop("Interstate", sz("roads-labels:Interstate")),
                            stop("Federal", sz("roads-labels:Federal")),
                            stop("State", stateSize)
                        )
                    ),
                    PropertyFactory.textHaloWidth(sz("roads-labels:halo"))
                )
            }
            "statenames-points" -> {
                style.getLayer("statenames-points")?.setProperties(
                    PropertyFactory.textSize(sz("statenames-points:text")),
                    PropertyFactory.textHaloWidth(sz("statenames-points:halo"))
                )
                style.getLayer(SAVED_LOCATIONS_LAYER_ID)?.setProperties(
                    PropertyFactory.textSize(savedLocationLabelSize(labelSizes))
                )
            }
            "cities-labels" -> {
                val haloWidth = sz("cities-labels:halo")
                style.getLayer("cities-labels-t1")?.setProperties(
                    PropertyFactory.textSize(sz("cities-labels:t1")),
                    PropertyFactory.textHaloWidth(haloWidth)
                )
                style.getLayer("cities-labels-t2")?.setProperties(
                    PropertyFactory.textSize(sz("cities-labels:t2")),
                    PropertyFactory.textHaloWidth(haloWidth)
                )
                style.getLayer("cities-labels-t3")?.setProperties(
                    PropertyFactory.textSize(sz("cities-labels:t3")),
                    PropertyFactory.textHaloWidth(haloWidth)
                )
                style.getLayer("cities-labels-t4")?.setProperties(
                    PropertyFactory.textSize(sz("cities-labels:t4")),
                    PropertyFactory.textHaloWidth(haloWidth)
                )
                style.getLayer("cities-labels-t5")?.setProperties(
                    PropertyFactory.textSize(sz("cities-labels:t5")),
                    PropertyFactory.textHaloWidth(haloWidth)
                )
                style.getLayer(SAVED_LOCATIONS_LAYER_ID)?.setProperties(
                    PropertyFactory.textSize(savedLocationLabelSize(labelSizes)),
                    PropertyFactory.textHaloWidth(haloWidth)
                )
            }
        }
    }
}

@Composable
private fun ColorCodeChip(
    config: LayerColorConfig,
    onClick: () -> Unit
) {
    val swatchColor = remember(config.hex, config.opacity) {
        val colorInt = runCatching { config.hex.toColorInt() }.getOrDefault(android.graphics.Color.GRAY)
        Color(colorInt).copy(alpha = config.opacity.coerceIn(0f, 1f))
    }
    val opacityPct = (config.opacity.coerceIn(0f, 1f) * 100f).roundToInt()
    Row(
        modifier = Modifier
            .background(Color(0xFFEFEFEF), RoundedCornerShape(4.dp))
            .border(1.dp, Color(0xFFBDBDBD), RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .background(Color.White, RoundedCornerShape(2.dp))
                .background(swatchColor, RoundedCornerShape(2.dp))
                .border(0.5.dp, Color.DarkGray, RoundedCornerShape(2.dp))
        )
        Text(
            text = "${config.hex} ${opacityPct}%",
            color = Color.Black,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.padding(start = 5.dp)
        )
    }
}

@Composable
private fun DevColorPickerPanel(
    mapTheme: MapTheme,
    parentLayerId: String,
    meta: StyleEntryMeta,
    defaultConfig: LayerColorConfig,
    currentConfig: LayerColorConfig,
    onColorChange: (LayerColorConfig, Boolean) -> Unit,
    onColorCommit: () -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val initialHsv = remember(meta.key, mapTheme) { hexToHsv(currentConfig.hex) }
    var hue by remember(meta.key, mapTheme) { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember(meta.key, mapTheme) { mutableFloatStateOf(initialHsv[1]) }
    var brightness by remember(meta.key, mapTheme) { mutableFloatStateOf(initialHsv[2]) }
    var opacity by remember(meta.key, mapTheme) { mutableFloatStateOf(currentConfig.opacity) }
    var hexText by remember(meta.key, mapTheme) { mutableStateOf(currentConfig.hex) }

    val previewColor = remember(currentConfig.hex, currentConfig.opacity) {
        val colorInt = runCatching { currentConfig.hex.toColorInt() }.getOrDefault(android.graphics.Color.GRAY)
        Color(colorInt).copy(alpha = currentConfig.opacity.coerceIn(0f, 1f))
    }

    val baseTitle = if (meta.label == parentLayerId) parentLayerId else "$parentLayerId - ${meta.label}"
    val title = "[${mapTheme.displayName}] $baseTitle"

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        shadowElevation = 8.dp,
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .background(Color.White, RoundedCornerShape(4.dp))
                        .background(previewColor, RoundedCornerShape(4.dp))
                        .border(1.dp, Color.DarkGray, RoundedCornerShape(4.dp))
                )
                Text(
                    text = title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp)
                )
                TextButton(onClick = {
                    val defHsv = hexToHsv(defaultConfig.hex)
                    hue = defHsv[0]
                    saturation = defHsv[1]
                    brightness = defHsv[2]
                    opacity = defaultConfig.opacity
                    hexText = defaultConfig.hex
                    onReset()
                }) {
                    Text("Reset", fontSize = 12.sp)
                }
                TextButton(onClick = onDismiss) {
                    Text("Done", fontSize = 12.sp)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = hexText,
                    onValueChange = { raw ->
                        val filtered = raw.uppercase(Locale.US)
                            .filter { it == '#' || it in '0'..'9' || it in 'A'..'F' }
                            .take(7)
                        hexText = filtered
                        if (HEX_COLOR_REGEX.matches(filtered)) {
                            val parsed = hexToHsv(filtered)
                            hue = parsed[0]
                            saturation = parsed[1]
                            brightness = parsed[2]
                            onColorChange(LayerColorConfig(filtered, opacity), true)
                        }
                    },
                    singleLine = true,
                    label = { Text("Hex", fontSize = 11.sp) },
                    modifier = Modifier.width(125.dp)
                )
                Text(
                    text = "${currentConfig.hex}  ${(currentConfig.opacity * 100f).roundToInt()}%",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }

            ColorSliderRow(
                label = "H",
                value = hue,
                valueRange = 0f..360f,
                displayValue = "${hue.roundToInt()}°",
                onValueChange = { newH ->
                    hue = newH
                    val newHex = hsvToHex(hue, saturation, brightness)
                    hexText = newHex
                    onColorChange(LayerColorConfig(newHex, opacity), false)
                },
                onValueChangeFinished = onColorCommit
            )
            ColorSliderRow(
                label = "S",
                value = saturation,
                valueRange = 0f..1f,
                displayValue = "${(saturation * 100f).roundToInt()}%",
                onValueChange = { newS ->
                    saturation = newS
                    val newHex = hsvToHex(hue, saturation, brightness)
                    hexText = newHex
                    onColorChange(LayerColorConfig(newHex, opacity), false)
                },
                onValueChangeFinished = onColorCommit
            )
            ColorSliderRow(
                label = "V",
                value = brightness,
                valueRange = 0f..1f,
                displayValue = "${(brightness * 100f).roundToInt()}%",
                onValueChange = { newV ->
                    brightness = newV
                    val newHex = hsvToHex(hue, saturation, brightness)
                    hexText = newHex
                    onColorChange(LayerColorConfig(newHex, opacity), false)
                },
                onValueChangeFinished = onColorCommit
            )
            ColorSliderRow(
                label = "A",
                value = opacity,
                valueRange = 0f..1f,
                displayValue = "${(opacity * 100f).roundToInt()}%",
                onValueChange = { newA ->
                    opacity = newA
                    onColorChange(LayerColorConfig(currentConfig.hex, opacity), false)
                },
                onValueChangeFinished = onColorCommit
            )
        }
    }
}

@Composable
private fun LabelSizeStepper(
    value: Float,
    min: Float,
    max: Float,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    onEditClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .background(Color(0xFFEFEFEF), RoundedCornerShape(4.dp))
            .border(1.dp, Color(0xFFBDBDBD), RoundedCornerShape(4.dp)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .clickable(enabled = value > min, onClick = onDecrement)
                .padding(horizontal = 8.dp, vertical = 3.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "-",
                color = if (value > min) Color.Black else Color.Gray,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }
        Text(
            text = String.format(Locale.US, "%.1f", value),
            color = Color.Black,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier
                .clickable(onClick = onEditClick)
                .padding(horizontal = 6.dp, vertical = 3.dp)
        )
        Box(
            modifier = Modifier
                .clickable(enabled = value < max, onClick = onIncrement)
                .padding(horizontal = 8.dp, vertical = 3.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "+",
                color = if (value < max) Color.Black else Color.Gray,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
private fun DevLabelSizePickerPanel(
    parentLayerId: String,
    meta: LabelSizeEntryMeta,
    currentSize: Float,
    onSizeChange: (Float, Boolean) -> Unit,
    onSizeCommit: () -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val title = "[All Themes] $parentLayerId - ${meta.label}"
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        shadowElevation = 8.dp,
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onReset) {
                    Text("Reset", fontSize = 12.sp)
                }
                TextButton(onClick = onDismiss) {
                    Text("Done", fontSize = 12.sp)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Size: ${String.format(Locale.US, "%.1f", currentSize)}",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
                LabelSizeStepper(
                    value = currentSize,
                    min = meta.min,
                    max = meta.max,
                    onDecrement = { onSizeChange((currentSize - meta.step).coerceIn(meta.min, meta.max), true) },
                    onIncrement = { onSizeChange((currentSize + meta.step).coerceIn(meta.min, meta.max), true) },
                    onEditClick = {}
                )
            }
            ColorSliderRow(
                label = "S",
                value = currentSize,
                valueRange = meta.min..meta.max,
                displayValue = String.format(Locale.US, "%.1f", currentSize),
                onValueChange = { raw ->
                    val snapped = round(raw / meta.step) * meta.step
                    onSizeChange(snapped, false)
                },
                onValueChangeFinished = onSizeCommit
            )
        }
    }
}

@Composable
private fun ColorSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    displayValue: String,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (() -> Unit)? = null
) {
    val sliderState = remember(valueRange) {
        SliderState(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            trackRange = valueRange
        )
    }
    LaunchedEffect(sliderState, value) {
        val clamped = value.coerceIn(valueRange.start, valueRange.endInclusive)
        if (sliderState.value != clamped) {
            sliderState.value = clamped
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            modifier = Modifier.width(20.dp)
        )
        Slider(
            state = sliderState,
            onValueChange = { newValue ->
                sliderState.value = newValue
                onValueChange(newValue)
            },
            onValueChangeFinished = onValueChangeFinished,
            modifier = Modifier
                .weight(1f)
                .height(30.dp)
        )
        Text(
            text = displayValue,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            modifier = Modifier
                .width(40.dp)
                .padding(start = 6.dp)
        )
    }
}

private object AppIcons {
    val KeyboardArrowUp: ImageVector by lazy {
        vectorIcon(
            name = "KeyboardArrowUp",
            pathData = "M7.41,15.41 L12,10.83 l4.59,4.58 L18,14 l-6,-6 l-6,6 z"
        )
    }

    val KeyboardArrowDown: ImageVector by lazy {
        vectorIcon(
            name = "KeyboardArrowDown",
            pathData = "M7.41,8.59 L12,13.17 l4.59,-4.58 L18,10 l-6,6 l-6,-6 l1.41,-1.41 z"
        )
    }

    val LightMode: ImageVector by lazy {
        vectorIcon(
            name = "LightMode",
            pathData = "M12,7 c-2.76,0 -5,2.24 -5,5 s2.24,5 5,5 s5,-2.24 5,-5 S14.76,7 12,7 z " +
                    "M2,13 h2 c0.55,0 1,-0.45 1,-1 s-0.45,-1 -1,-1 H2 c-0.55,0 -1,0.45 -1,1 s0.45,1 1,1 z " +
                    "M20,13 h2 c0.55,0 1,-0.45 1,-1 s-0.45,-1 -1,-1 h-2 c-0.55,0 -1,0.45 -1,1 s0.45,1 1,1 z " +
                    "M11,2 v2 c0,0.55 0.45,1 1,1 s1,-0.45 1,-1 V2 c0,-0.55 -0.45,-1 -1,-1 s-1,0.45 -1,1 z " +
                    "M11,20 v2 c0,0.55 0.45,1 1,1 s1,-0.45 1,-1 v-2 c0,-0.55 -0.45,-1 -1,-1 s-1,0.45 -1,1 z " +
                    "M5.99,4.58 c-0.39,-0.39 -1.03,-0.39 -1.41,0 c-0.39,0.39 -0.39,1.03 0,1.41 l1.06,1.06 c0.39,0.39 1.03,0.39 1.41,0 s0.39,-1.03 0,-1.41 L5.99,4.58 z " +
                    "M18.36,16.95 c-0.39,-0.39 -1.03,-0.39 -1.41,0 c-0.39,0.39 -0.39,1.03 0,1.41 l1.06,1.06 c0.39,0.39 1.03,0.39 1.41,0 c0.39,-0.39 0.39,-1.03 0,-1.41 L18.36,16.95 z " +
                    "M19.42,5.99 c0.39,-0.39 0.39,-1.03 0,-1.41 c-0.39,-0.39 -1.03,-0.39 -1.41,0 l-1.06,1.06 c-0.39,0.39 -0.39,1.03 0,1.41 s1.03,0.39 1.41,0 L19.42,5.99 z " +
                    "M7.05,18.36 c0.39,-0.39 0.39,-1.03 0,-1.41 c-0.39,-0.39 -1.03,-0.39 -1.41,0 l-1.06,1.06 c-0.39,0.39 -0.39,1.03 0,1.41 s1.03,0.39 1.41,0 L7.05,18.36 z"
        )
    }

    val DarkMode: ImageVector by lazy {
        vectorIcon(
            name = "DarkMode",
            pathData = "M12,3 c-4.97,0 -9,4.03 -9,9 s4.03,9 9,9 s9,-4.03 9,-9 c0,-0.46 -0.04,-0.92 -0.1,-1.36 c-0.98,1.37 -2.58,2.26 -4.4,2.26 c-2.98,0 -5.4,-2.42 -5.4,-5.4 c0,-1.81 0.89,-3.42 2.26,-4.4 C12.92,3.04 12.46,3 12,3 z"
        )
    }

    val Satellite: ImageVector by lazy {
        vectorIcon(
            name = "Satellite",
            pathData = "M17.1,10.3 L13.7,6.9 L9.3,11.3 L12.7,14.7 Z " +
                    "M19.15,15.85 L8.15,4.85 L7.25,5.75 L18.25,16.75 Z " +
                    "M12.5,6.5 L10.8,4.8 L7.2,8.4 L8.9,10.1 Z " +
                    "M10.1,4.1 L8.4,2.4 L4.8,6.0 L6.5,7.7 Z " +
                    "M19.2,13.2 L17.5,11.5 L13.9,15.1 L15.6,16.8 Z " +
                    "M21.6,15.6 L19.9,13.9 L16.3,17.5 L18.0,19.2 Z " +
                    "M6.2,12.8 C6.2,15.56 8.44,17.8 11.2,17.8 L11.2,16.2 C9.32,16.2 7.8,14.68 7.8,12.8 Z " +
                    "M2.8,12.8 C2.8,17.44 6.56,21.2 11.2,21.2 L11.2,19.6 C7.44,19.6 4.4,16.56 4.4,12.8 Z"
        )
    }

    val MoreVert: ImageVector by lazy {
        vectorIcon(
            name = "MoreVert",
            pathData = "M12,8 c1.1,0 2,-0.9 2,-2 s-0.9,-2 -2,-2 s-2,0.9 -2,2 s0.9,2 2,2 z " +
                    "M12,10 c-1.1,0 -2,0.9 -2,2 s0.9,2 2,2 s2,-0.9 2,-2 s-0.9,-2 -2,-2 z " +
                    "M12,16 c-1.1,0 -2,0.9 -2,2 s0.9,2 2,2 s2,-0.9 2,-2 s-0.9,-2 -2,-2 z"
        )
    }

    val ArrowBack: ImageVector by lazy {
        vectorIcon(
            name = "ArrowBack",
            pathData = "M20,11 H7.83 l5.59,-5.59 L12,4 l-8,8 l8,8 l1.41,-1.41 L7.83,13 H20 v-2 z"
        )
    }

    val Edit: ImageVector by lazy {
        vectorIcon(
            name = "Edit",
            pathData = "M3,17.25 V21 h3.75 L17.81,9.94 l-3.75,-3.75 L3,17.25 z " +
                    "M20.71,7.04 c0.39,-0.39 0.39,-1.02 0,-1.41 l-2.34,-2.34 " +
                    "c-0.39,-0.39 -1.02,-0.39 -1.41,0 l-1.83,1.83 l3.75,3.75 l1.83,-1.83 z"
        )
    }

    val Close: ImageVector by lazy {
        vectorIcon(
            name = "Close",
            pathData = "M19,6.41 L17.59,5 L12,10.59 L6.41,5 L5,6.41 L10.59,12 " +
                    "L5,17.59 L6.41,19 L12,13.41 L17.59,19 L19,17.59 L13.41,12 z"
        )
    }

    val LocationPin: ImageVector by lazy {
        vectorIcon(
            name = "LocationPin",
            pathData = LOCATION_PIN_PATH_DATA,
            pathFillType = PathFillType.EvenOdd
        )
    }

    val LocationTarget: ImageVector by lazy {
        vectorIcon(
            name = "LocationTarget",
            pathData = "M12,9 c-1.66,0 -3,1.34 -3,3 s1.34,3 3,3 s3,-1.34 3,-3 s-1.34,-3 -3,-3 z " +
                    "M20.94,11 c-0.46,-4.17 -3.77,-7.48 -7.94,-7.94 V1 h-2 v2.06 " +
                    "C6.83,3.52 3.52,6.83 3.06,11 H1 v2 h2.06 c0.46,4.17 3.77,7.48 7.94,7.94 " +
                    "V23 h2 v-2.06 c4.17,-0.46 7.48,-3.77 7.94,-7.94 H23 v-2 h-2.06 z " +
                    "M12,19 c-3.87,0 -7,-3.13 -7,-7 s3.13,-7 7,-7 s7,3.13 7,7 s-3.13,7 -7,7 z"
        )
    }

    val PlayArrow: ImageVector by lazy {
        vectorIcon(
            name = "PlayArrow",
            pathData = "M8,5 v14 l11,-7 z"
        )
    }

    val Pause: ImageVector by lazy {
        vectorIcon(
            name = "Pause",
            pathData = "M6,19 h4 V5 H6 v14 z M14,5 v14 h4 V5 h-4 z"
        )
    }

    val Refresh: ImageVector by lazy {
        vectorIcon(
            name = "Refresh",
            pathData = "M17.65,6.35 C16.2,4.9 14.21,4 12,4 c-4.42,0 -7.99,3.58 -7.99,8 s3.57,8 7.99,8 " +
                    "c3.73,0 6.84,-2.55 7.73,-6 h-2.08 c-0.82,2.33 -3.04,4 -5.65,4 c-3.31,0 -6,-2.69 -6,-6 " +
                    "s2.69,-6 6,-6 c1.66,0 3.14,0.69 4.22,1.78 L13,11 h7 V4 l-2.35,2.35 z"
        )
    }

    val UsaOutline: ImageVector by lazy {
        vectorIcon(
            name = "UsaOutline",
            pathData = "M2,6.5 L12.8,6.5 L13.2,6.2 L14.5,7.5 L15.3,7.3 L15.8,8.6 L16.6,8.5 L17.2,9.2 " +
                    "L18.5,8.4 L19.6,8 L20.8,6 L22,6.5 L22.4,7.6 L21.2,9 L21.4,9.5 L20.4,10 L20,11.3 " +
                    "L19.5,11.9 L19.6,12.8 L18.2,14.6 L18.1,15.2 L19.2,17.9 L18.5,18.4 L17.6,17.2 " +
                    "L17.2,15.5 L15.8,15.3 L14.8,15.8 L13.4,15.7 L12.2,16.7 L11.8,18.7 L10.8,18.5 " +
                    "L9.9,16.7 L8.8,16.8 L7.8,15.3 L5.8,15.2 L4.2,14.3 L3.3,14.1 L2.4,12.6 L1.7,10.6 " +
                    "L1.8,8.5 Z"
        )
    }

    val CitySkyline: ImageVector by lazy {
        vectorIcon(
            name = "CitySkyline",
            pathData = "M2,21 V11 H8 V21 Z M4,13 H6 V15 H4 Z M4,17 H6 V19 H4 Z " +
                    "M9,21 V5 H11 V3 H13 V5 H15 V21 Z M11,7 H13 V9 H11 Z M11,11 H13 V13 H11 Z M11,15 H13 V17 H11 Z " +
                    "M16,21 V8 H22 V21 Z M18,10 H20 V12 H18 Z M18,14 H20 V16 H18 Z",
            pathFillType = PathFillType.EvenOdd
        )
    }

    private fun vectorIcon(
        name: String,
        pathData: String,
        pathFillType: PathFillType = PathFillType.NonZero
    ): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = PathParser().parsePathString(pathData).toNodes(),
            pathFillType = pathFillType,
            fill = SolidColor(Color.Black)
        ).build()
}