// Copyright (C) 2026 <Kevin Stanislawski>
// SPDX-License-Identifier: GPL-3.0-only
package com.crustyoldhuman.readyradar

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.view.Display
import android.view.Surface
import org.maplibre.android.location.CompassEngine
import org.maplibre.android.location.CompassListener
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs

class DeadbandCompassEngine(context: Context) : CompassEngine, SensorEventListener {
    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val displayManager = appContext.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager

    private val rotationVectorSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val accelerometerSensor: Sensor? =
        if (rotationVectorSensor == null) sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) else null
    private val magneticFieldSensor: Sensor? =
        if (rotationVectorSensor == null) sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) else null

    private val listeners = CopyOnWriteArrayList<CompassListener>()

    private val rotationMatrix = FloatArray(9)
    private val adjustedRotationMatrix = FloatArray(9)
    private val orientation = FloatArray(3)
    private val gravity = FloatArray(3)
    private val geomagnetic = FloatArray(3)

    private var hasGravity = false
    private var hasGeomagnetic = false
    private var isRegistered = false
    private var hasEmittedHeading = false
    private var lastHeading = 0f
    private var lastAccuracy = SensorManager.SENSOR_STATUS_UNRELIABLE
    private var lastUpdateTimeMs = 0L

    override fun addCompassListener(compassListener: CompassListener) {
        if (listeners.isEmpty()) {
            registerSensors()
        }
        if (!listeners.contains(compassListener)) {
            listeners.add(compassListener)
        }
    }

    override fun removeCompassListener(compassListener: CompassListener) {
        listeners.remove(compassListener)
        if (listeners.isEmpty()) {
            unregisterSensors()
        }
    }

    override fun getLastHeading(): Float = lastHeading

    override fun getLastAccuracySensorStatus(): Int = lastAccuracy

    fun release() {
        listeners.clear()
        unregisterSensors()
    }

    private fun registerSensors() {
        if (isRegistered) return
        if (rotationVectorSensor != null) {
            isRegistered = sensorManager.registerListener(this, rotationVectorSensor, SAMPLING_PERIOD_US)
        } else if (accelerometerSensor != null && magneticFieldSensor != null) {
            val accOk = sensorManager.registerListener(this, accelerometerSensor, SAMPLING_PERIOD_US)
            val magOk = sensorManager.registerListener(this, magneticFieldSensor, SAMPLING_PERIOD_US)
            isRegistered = accOk && magOk
            if (!isRegistered) {
                sensorManager.unregisterListener(this)
            }
        }
    }

    private fun unregisterSensors() {
        if (!isRegistered) return
        sensorManager.unregisterListener(this)
        isRegistered = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        val now = SystemClock.elapsedRealtime()
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                if (now - lastUpdateTimeMs < MIN_UPDATE_INTERVAL_MS) return
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
            }
            Sensor.TYPE_ACCELEROMETER -> {
                lowPass(event.values, gravity, hasGravity)
                hasGravity = true
                if (!hasGeomagnetic || now - lastUpdateTimeMs < MIN_UPDATE_INTERVAL_MS) return
                if (!SensorManager.getRotationMatrix(rotationMatrix, null, gravity, geomagnetic)) return
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                lowPass(event.values, geomagnetic, hasGeomagnetic)
                hasGeomagnetic = true
                if (!hasGravity || now - lastUpdateTimeMs < MIN_UPDATE_INTERVAL_MS) return
                if (!SensorManager.getRotationMatrix(rotationMatrix, null, gravity, geomagnetic)) return
            }
            else -> return
        }

        SensorManager.getOrientation(rotationMatrix, orientation)
        val displayRotation =
            displayManager.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0

        val worldAxisX: Int
        val worldAxisY: Int
        when {
            orientation[1] < -Math.PI / 4.0 -> {
                when (displayRotation) {
                    Surface.ROTATION_90 -> {
                        worldAxisX = SensorManager.AXIS_Z
                        worldAxisY = SensorManager.AXIS_MINUS_X
                    }
                    Surface.ROTATION_180 -> {
                        worldAxisX = SensorManager.AXIS_MINUS_X
                        worldAxisY = SensorManager.AXIS_MINUS_Z
                    }
                    Surface.ROTATION_270 -> {
                        worldAxisX = SensorManager.AXIS_MINUS_Z
                        worldAxisY = SensorManager.AXIS_X
                    }
                    else -> {
                        worldAxisX = SensorManager.AXIS_X
                        worldAxisY = SensorManager.AXIS_Z
                    }
                }
            }
            orientation[1] > Math.PI / 4.0 -> {
                when (displayRotation) {
                    Surface.ROTATION_90 -> {
                        worldAxisX = SensorManager.AXIS_MINUS_Z
                        worldAxisY = SensorManager.AXIS_MINUS_X
                    }
                    Surface.ROTATION_180 -> {
                        worldAxisX = SensorManager.AXIS_MINUS_X
                        worldAxisY = SensorManager.AXIS_Z
                    }
                    Surface.ROTATION_270 -> {
                        worldAxisX = SensorManager.AXIS_Z
                        worldAxisY = SensorManager.AXIS_X
                    }
                    else -> {
                        worldAxisX = SensorManager.AXIS_X
                        worldAxisY = SensorManager.AXIS_MINUS_Z
                    }
                }
            }
            abs(orientation[2]) > Math.PI / 4.0 -> {
                when (displayRotation) {
                    Surface.ROTATION_90 -> {
                        worldAxisX = SensorManager.AXIS_Y
                        worldAxisY = SensorManager.AXIS_MINUS_Z
                    }
                    Surface.ROTATION_180 -> {
                        worldAxisX = SensorManager.AXIS_MINUS_Z
                        worldAxisY = SensorManager.AXIS_MINUS_Y
                    }
                    Surface.ROTATION_270 -> {
                        worldAxisX = SensorManager.AXIS_MINUS_Y
                        worldAxisY = SensorManager.AXIS_Z
                    }
                    else -> {
                        worldAxisX = SensorManager.AXIS_Z
                        worldAxisY = SensorManager.AXIS_Y
                    }
                }
            }
            else -> {
                when (displayRotation) {
                    Surface.ROTATION_90 -> {
                        worldAxisX = SensorManager.AXIS_Y
                        worldAxisY = SensorManager.AXIS_MINUS_X
                    }
                    Surface.ROTATION_180 -> {
                        worldAxisX = SensorManager.AXIS_MINUS_X
                        worldAxisY = SensorManager.AXIS_MINUS_Y
                    }
                    Surface.ROTATION_270 -> {
                        worldAxisX = SensorManager.AXIS_MINUS_Y
                        worldAxisY = SensorManager.AXIS_X
                    }
                    else -> {
                        worldAxisX = SensorManager.AXIS_X
                        worldAxisY = SensorManager.AXIS_Y
                    }
                }
            }
        }

        SensorManager.remapCoordinateSystem(rotationMatrix, worldAxisX, worldAxisY, adjustedRotationMatrix)
        SensorManager.getOrientation(adjustedRotationMatrix, orientation)

        var heading = Math.toDegrees(orientation[0].toDouble()).toFloat()
        if (heading < 0f) heading += 360f

        val delta = abs(((heading - lastHeading + 540f) % 360f) - 180f)
        if (!hasEmittedHeading || delta >= MIN_HEADING_DELTA_DEG) {
            hasEmittedHeading = true
            lastHeading = heading
            lastUpdateTimeMs = now
            for (listener in listeners) {
                listener.onCompassChanged(heading)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        if (accuracy != lastAccuracy) {
            lastAccuracy = accuracy
            for (listener in listeners) {
                listener.onCompassAccuracyChange(accuracy)
            }
        }
    }

    private fun lowPass(input: FloatArray, output: FloatArray, initialized: Boolean) {
        if (!initialized) {
            output[0] = input[0]
            output[1] = input[1]
            output[2] = input[2]
            return
        }
        output[0] += FALLBACK_ALPHA * (input[0] - output[0])
        output[1] += FALLBACK_ALPHA * (input[1] - output[1])
        output[2] += FALLBACK_ALPHA * (input[2] - output[2])
    }

    companion object {
        private const val SAMPLING_PERIOD_US = 33_333
        private const val MIN_UPDATE_INTERVAL_MS = 33L
        private const val MIN_HEADING_DELTA_DEG = 1.0f
        private const val FALLBACK_ALPHA = 0.25f
    }
}