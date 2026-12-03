// Copyright (C) 2026 <Kevin Stanislawski>
// SPDX-License-Identifier: GPL-3.0-only
package com.crustyoldhuman.readyradar.radar

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.createBitmap
import okhttp3.HttpUrl
import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object RadarTilePostProcessor {
    private const val NO_ECHO_TENTHS: Short = Short.MIN_VALUE
    private const val MIN_SOURCE_ALPHA = 24
    private const val MIN_VISIBLE_DBZ_TENTHS = 80
    private const val DESPECKLE_PROTECT_DBZ_TENTHS = 220
    private const val HAIL_VERIFY_DBZ_TENTHS = 630
    private const val HAIL_COLLAR_MIN_DBZ_TENTHS = 450
    private const val HAIL_COLLAR_MAX_DBZ_TENTHS = 625
    private const val UNVERIFIED_HAIL_FALLBACK_DBZ_TENTHS: Short = 105
    private const val EDGE_ALPHA_MIN_COV = 0.14f
    private const val EDGE_ALPHA_FULL_COV = 0.82f
    private const val DOWNSAMPLED_NEIGHBOR_MIN_COV = 0.60f
    private const val EARTH_RADIUS_M = 6378137.0

    private data class TileFilterConfig(
        val downsample2x: Boolean,
        val despeckleStride: Int,
        val blurPasses: Int
    )

    private val rgb5ToDbzTenths: ShortArray by lazy { buildRgb5LookupTable() }

    fun shouldProcess(url: HttpUrl): Boolean {
        val host = url.host
        if (host == "opengeo.ncep.noaa.gov") {
            return queryParamIgnoreCase(url, "REQUEST").equals("GetMap", ignoreCase = true)
        }
        if (host == "mesonet.agron.iastate.edu") {
            return url.encodedPath.contains("/tile.py/")
        }
        return false
    }

    fun processPng(pngBytes: ByteArray, url: HttpUrl? = null): ByteArray {
        if (pngBytes.size < 32) return pngBytes
        val decoded = BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size) ?: return pngBytes
        val width = decoded.width
        val height = decoded.height
        if (width <= 0 || height <= 0) {
            decoded.recycle()
            return pngBytes
        }

        val count = width * height
        val pixels = IntArray(count)
        decoded.getPixels(pixels, 0, width, 0, 0, width, height)
        decoded.recycle()

        var anyOpaque = false
        for (i in 0 until count) {
            if ((pixels[i] ushr 24) >= MIN_SOURCE_ALPHA) {
                anyOpaque = true
                break
            }
        }
        if (!anyOpaque) return pngBytes

        val lookup = rgb5ToDbzTenths
        val srcDbzGrid = ShortArray(count) { NO_ECHO_TENTHS }
        val srcAlpha = ByteArray(count)

        for (i in 0 until count) {
            val px = pixels[i]
            val a = px ushr 24
            if (a < MIN_SOURCE_ALPHA) continue
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            val dbzTenths = lookup[((r ushr 3) shl 10) or ((g ushr 3) shl 5) or (b ushr 3)]
            if (dbzTenths >= MIN_VISIBLE_DBZ_TENTHS) {
                srcDbzGrid[i] = dbzTenths
                srcAlpha[i] = a.toByte()
            }
        }

        val filterConfig = resolveFilterConfig(url, width, height)
        val workW: Int
        val workH: Int
        val workDbz: ShortArray
        val workCov: FloatArray

        if (filterConfig.downsample2x) {
            workW = width / 2
            workH = height / 2
            val workCount = workW * workH
            workDbz = ShortArray(workCount) { NO_ECHO_TENTHS }
            workCov = FloatArray(workCount)
            for (wy in 0 until workH) {
                val sy0 = (wy shl 1) * width
                val sy1 = sy0 + width
                val wRow = wy * workW
                for (wx in 0 until workW) {
                    val sx0 = wx shl 1
                    var sumCov = 0f
                    var sumWeighted = 0f

                    val d00 = srcDbzGrid[sy0 + sx0].toInt()
                    if (d00 >= MIN_VISIBLE_DBZ_TENTHS) {
                        val c = (srcAlpha[sy0 + sx0].toInt() and 0xFF) / 255f
                        sumCov += c
                        sumWeighted += (d00 * 0.1f) * c
                    }
                    val d01 = srcDbzGrid[sy0 + sx0 + 1].toInt()
                    if (d01 >= MIN_VISIBLE_DBZ_TENTHS) {
                        val c = (srcAlpha[sy0 + sx0 + 1].toInt() and 0xFF) / 255f
                        sumCov += c
                        sumWeighted += (d01 * 0.1f) * c
                    }
                    val d10 = srcDbzGrid[sy1 + sx0].toInt()
                    if (d10 >= MIN_VISIBLE_DBZ_TENTHS) {
                        val c = (srcAlpha[sy1 + sx0].toInt() and 0xFF) / 255f
                        sumCov += c
                        sumWeighted += (d10 * 0.1f) * c
                    }
                    val d11 = srcDbzGrid[sy1 + sx0 + 1].toInt()
                    if (d11 >= MIN_VISIBLE_DBZ_TENTHS) {
                        val c = (srcAlpha[sy1 + sx0 + 1].toInt() and 0xFF) / 255f
                        sumCov += c
                        sumWeighted += (d11 * 0.1f) * c
                    }

                    if (sumCov > 0f) {
                        val wIdx = wRow + wx
                        workCov[wIdx] = sumCov * 0.25f
                        workDbz[wIdx] = ((sumWeighted / sumCov) * 10f).roundToInt().toShort()
                    }
                }
            }
        } else {
            workW = width
            workH = height
            workDbz = srcDbzGrid
            workCov = FloatArray(count) { i ->
                if (srcDbzGrid[i] >= MIN_VISIBLE_DBZ_TENTHS) (srcAlpha[i].toInt() and 0xFF) / 255f else 0f
            }
        }

        val stride = filterConfig.despeckleStride
        verifyCandidateHailRegions(workDbz, workW, workH, stride)

        val workCount = workW * workH
        val curVal = FloatArray(workCount)
        val curCov = FloatArray(workCount)
        var minX = workW
        var maxX = -1
        var minY = workH
        var maxY = -1
        val neighborMinCov = if (filterConfig.downsample2x) DOWNSAMPLED_NEIGHBOR_MIN_COV else 0f

        for (y in 0 until workH) {
            val rowOff = y * workW
            for (x in 0 until workW) {
                val idx = rowOff + x
                val d = workDbz[idx].toInt()
                if (d < MIN_VISIBLE_DBZ_TENTHS) continue

                if (d < DESPECKLE_PROTECT_DBZ_TENTHS) {
                    if (countEchoNeighbors(workDbz, workCov, workW, workH, x, y, 1, 0f) < 2) continue
                    if (stride > 1 && countEchoNeighbors(workDbz, workCov, workW, workH, x, y, stride, neighborMinCov) < 2) continue
                }

                val cov = workCov[idx]
                curCov[idx] = cov
                curVal[idx] = (d * 0.1f) * cov
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
        }

        val outPixels = IntArray(workCount)
        if (maxX >= minX && maxY >= minY) {
            val passes = filterConfig.blurPasses
            val pad = passes * 2
            val padMinX = max(0, minX - pad)
            val padMaxX = min(workW - 1, maxX + pad)
            val padMinY = max(0, minY - pad)
            val padMaxY = min(workH - 1, maxY + pad)

            val hVal = FloatArray(workCount)
            val hCov = FloatArray(workCount)
            val lastX = workW - 1
            val lastY = workH - 1

            for (pass in 0 until passes) {
                for (y in padMinY..padMaxY) {
                    val row = y * workW
                    for (x in padMinX..padMaxX) {
                        val xm2 = max(0, x - 2)
                        val xm1 = max(0, x - 1)
                        val xp1 = min(lastX, x + 1)
                        val xp2 = min(lastX, x + 2)
                        hVal[row + x] =
                            curVal[row + xm2] * 0.0625f +
                                    curVal[row + xm1] * 0.25f +
                                    curVal[row + x] * 0.375f +
                                    curVal[row + xp1] * 0.25f +
                                    curVal[row + xp2] * 0.0625f
                        hCov[row + x] =
                            curCov[row + xm2] * 0.0625f +
                                    curCov[row + xm1] * 0.25f +
                                    curCov[row + x] * 0.375f +
                                    curCov[row + xp1] * 0.25f +
                                    curCov[row + xp2] * 0.0625f
                    }
                }

                if (pass < passes - 1) {
                    for (y in padMinY..padMaxY) {
                        val rM2 = max(0, y - 2) * workW
                        val rM1 = max(0, y - 1) * workW
                        val r0 = y * workW
                        val rP1 = min(lastY, y + 1) * workW
                        val rP2 = min(lastY, y + 2) * workW
                        for (x in padMinX..padMaxX) {
                            curVal[r0 + x] =
                                hVal[rM2 + x] * 0.0625f +
                                        hVal[rM1 + x] * 0.25f +
                                        hVal[r0 + x] * 0.375f +
                                        hVal[rP1 + x] * 0.25f +
                                        hVal[rP2 + x] * 0.0625f
                            curCov[r0 + x] =
                                hCov[rM2 + x] * 0.0625f +
                                        hCov[rM1 + x] * 0.25f +
                                        hCov[r0 + x] * 0.375f +
                                        hCov[rP1 + x] * 0.25f +
                                        hCov[rP2 + x] * 0.0625f
                        }
                    }
                }
            }

            val fineLut = NexradColorLut.fineReflectivityLut
            val lutScale = (NexradColorLut.FINE_LUT_SIZE - 1) / (NexradColorLut.REFLECTIVITY_FINE_MAX - NexradColorLut.REFLECTIVITY_FINE_MIN)
            val lutMaxIdx = NexradColorLut.FINE_LUT_SIZE - 1

            for (y in padMinY..padMaxY) {
                val rM2 = max(0, y - 2) * workW
                val rM1 = max(0, y - 1) * workW
                val r0 = y * workW
                val rP1 = min(lastY, y + 1) * workW
                val rP2 = min(lastY, y + 2) * workW
                for (x in padMinX..padMaxX) {
                    val blurCov =
                        hCov[rM2 + x] * 0.0625f +
                                hCov[rM1 + x] * 0.25f +
                                hCov[r0 + x] * 0.375f +
                                hCov[rP1 + x] * 0.25f +
                                hCov[rP2 + x] * 0.0625f
                    if (blurCov <= EDGE_ALPHA_MIN_COV) continue

                    val blurVal =
                        hVal[rM2 + x] * 0.0625f +
                                hVal[rM1 + x] * 0.25f +
                                hVal[r0 + x] * 0.375f +
                                hVal[rP1 + x] * 0.25f +
                                hVal[rP2 + x] * 0.0625f
                    val dbz = blurVal / blurCov
                    if (dbz < NexradColorLut.MIN_REFLECTIVITY_DBZ) continue

                    val lutIdx = ((dbz - NexradColorLut.REFLECTIVITY_FINE_MIN) * lutScale).toInt().coerceIn(0, lutMaxIdx)
                    val mapped = fineLut[lutIdx]
                    val mappedA = mapped ushr 24
                    if (mappedA == 0) continue

                    val edgeFactor = smoothstepEdge(blurCov)
                    val finalA = (mappedA * edgeFactor).roundToInt().coerceIn(0, 255)
                    if (finalA > 0) {
                        outPixels[r0 + x] = (finalA shl 24) or (mapped and 0x00FFFFFF)
                    }
                }
            }
        }

        val outBitmap = createBitmap(workW, workH)
        outBitmap.setPixels(outPixels, 0, workW, 0, 0, workW, workH)
        val outStream = ByteArrayOutputStream(pngBytes.size)
        outBitmap.compress(Bitmap.CompressFormat.PNG, 100, outStream)
        outBitmap.recycle()
        return outStream.toByteArray()
    }

    private fun resolveFilterConfig(url: HttpUrl?, width: Int, height: Int): TileFilterConfig {
        if (url != null && url.host == "mesonet.agron.iastate.edu" && url.encodedPath.contains("hrrr::REFD")) {
            val z = parseIemTileZoom(url)
            return when {
                z != null && z >= 8 -> TileFilterConfig(downsample2x = false, despeckleStride = 2, blurPasses = 3)
                z != null && z == 7 -> TileFilterConfig(downsample2x = false, despeckleStride = 2, blurPasses = 2)
                else -> TileFilterConfig(downsample2x = false, despeckleStride = 1, blurPasses = 1)
            }
        }
        if (width < 512 || height < 512 || (url != null && url.host != "opengeo.ncep.noaa.gov")) {
            return TileFilterConfig(downsample2x = false, despeckleStride = 1, blurPasses = 1)
        }
        val canDownsample = (width and 1) == 0 && (height and 1) == 0
        val groundMetersPerPx = parseOpenGeoGroundMetersPerPx(url, width)
            ?: return TileFilterConfig(downsample2x = false, despeckleStride = 2, blurPasses = 2)

        return when {
            groundMetersPerPx < 340f -> TileFilterConfig(downsample2x = canDownsample, despeckleStride = 3, blurPasses = 4)
            groundMetersPerPx < 700f -> TileFilterConfig(downsample2x = canDownsample, despeckleStride = 2, blurPasses = 2)
            groundMetersPerPx < 1400f -> TileFilterConfig(downsample2x = false, despeckleStride = 2, blurPasses = 2)
            else -> TileFilterConfig(downsample2x = false, despeckleStride = 1, blurPasses = 1)
        }
    }

    private fun parseIemTileZoom(url: HttpUrl): Int? {
        val segments = url.pathSegments
        if (segments.size < 3) return null
        return segments[segments.size - 3].toIntOrNull()
    }

    private fun parseOpenGeoGroundMetersPerPx(url: HttpUrl?, width: Int): Float? {
        if (url == null || width <= 0) return null
        val bbox = queryParamIgnoreCase(url, "BBOX") ?: return null
        val parts = bbox.split(',')
        if (parts.size != 4) return null
        val minX = parts[0].trim().toDoubleOrNull() ?: return null
        val minY = parts[1].trim().toDoubleOrNull() ?: return null
        val maxX = parts[2].trim().toDoubleOrNull() ?: return null
        val maxY = parts[3].trim().toDoubleOrNull() ?: return null
        val spanX = abs(maxX - minX)
        if (spanX <= 0.0) return null
        val midY = 0.5 * (minY + maxY)
        val latRad = 2.0 * atan(exp(midY / EARTH_RADIUS_M)) - (PI / 2.0)
        val cosLat = cos(latRad).coerceIn(0.15, 1.0)
        return ((spanX / width.toDouble()) * cosLat).toFloat()
    }

    private fun queryParamIgnoreCase(url: HttpUrl, name: String): String? {
        url.queryParameter(name)?.let { return it }
        for (paramName in url.queryParameterNames) {
            if (paramName.equals(name, ignoreCase = true)) {
                return url.queryParameter(paramName)
            }
        }
        return null
    }

    private fun countEchoNeighbors(
        dbzGrid: ShortArray,
        covGrid: FloatArray,
        width: Int,
        height: Int,
        x: Int,
        y: Int,
        stride: Int,
        minCov: Float
    ): Int {
        var neighbors = 0
        for (dy in -1..1) {
            val ny = y + dy * stride
            if (ny !in 0..<height) continue
            val nRow = ny * width
            for (dx in -1..1) {
                if (dx == 0 && dy == 0) continue
                val nx = x + dx * stride
                if (nx !in 0..<width) continue
                val nIdx = nRow + nx
                if (dbzGrid[nIdx] >= MIN_VISIBLE_DBZ_TENTHS && covGrid[nIdx] >= minCov) {
                    neighbors++
                }
            }
        }
        return neighbors
    }

    private fun verifyCandidateHailRegions(
        dbzGrid: ShortArray,
        width: Int,
        height: Int,
        stride: Int
    ) {
        val count = width * height
        var hasCandidate = false
        for (i in 0 until count) {
            if (dbzGrid[i] >= HAIL_VERIFY_DBZ_TENTHS) {
                hasCandidate = true
                break
            }
        }
        if (!hasCandidate) return

        val visited = BooleanArray(count)
        val queue = IntArray(count)
        val collarRadius = max(2, stride * 2)

        for (startIdx in 0 until count) {
            if (visited[startIdx] || dbzGrid[startIdx] < HAIL_VERIFY_DBZ_TENTHS) continue

            var head = 0
            var tail = 0
            queue[tail++] = startIdx
            visited[startIdx] = true
            var touchesSevereCore = false

            while (head < tail) {
                val idx = queue[head++]
                val x = idx % width
                val y = idx / width

                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny !in 0..<height) continue
                    val nRow = ny * width
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = x + dx
                        if (nx !in 0..<width) continue
                        val nIdx = nRow + nx
                        if (!visited[nIdx] && dbzGrid[nIdx] >= HAIL_VERIFY_DBZ_TENTHS) {
                            visited[nIdx] = true
                            queue[tail++] = nIdx
                        }
                    }
                }

                if (!touchesSevereCore) {
                    val yMin = max(0, y - collarRadius)
                    val yMax = min(height - 1, y + collarRadius)
                    val xMin = max(0, x - collarRadius)
                    val xMax = min(width - 1, x + collarRadius)
                    collar@ for (cy in yMin..yMax) {
                        val cRow = cy * width
                        for (cx in xMin..xMax) {
                            val cd = dbzGrid[cRow + cx].toInt()
                            if (cd in HAIL_COLLAR_MIN_DBZ_TENTHS..HAIL_COLLAR_MAX_DBZ_TENTHS) {
                                touchesSevereCore = true
                                break@collar
                            }
                        }
                    }
                }
            }

            if (!touchesSevereCore) {
                for (i in 0 until tail) {
                    dbzGrid[queue[i]] = UNVERIFIED_HAIL_FALLBACK_DBZ_TENTHS
                }
            }
        }
    }

    private fun smoothstepEdge(x: Float): Float {
        val t = ((x - EDGE_ALPHA_MIN_COV) / (EDGE_ALPHA_FULL_COV - EDGE_ALPHA_MIN_COV)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun buildRgb5LookupTable(): ShortArray {
        val table = ShortArray(32 * 32 * 32) { NO_ECHO_TENTHS }

        for (r5 in 0 until 32) {
            val r = (r5 shl 3) + 4f
            for (g5 in 0 until 32) {
                val g = (g5 shl 3) + 4f
                for (b5 in 0 until 32) {
                    val b = (b5 shl 3) + 4f
                    val maxC = max(r, max(g, b))
                    val minC = min(r, min(g, b))
                    val delta = maxC - minC
                    val v = maxC / 255f
                    if (v < 0.16f) continue
                    val s = if (maxC <= 0f) 0f else delta / maxC

                    val dbz: Float = if (s < 0.18f) {
                        if (v >= 0.88f) 75.0f else continue
                    } else {
                        var h = when (maxC) {
                            r -> 60f * (((g - b) / delta) % 6f)
                            g -> 60f * (((b - r) / delta) + 2f)
                            else -> 60f * (((r - g) / delta) + 4f)
                        }
                        if (h < 0f) h += 360f

                        when {
                            h !in 18f..<340f -> {
                                if (s < 0.30f) {
                                    if (v >= 0.80f) 10.5f else continue
                                } else if (h in 340f..<350f && v > 0.72f) {
                                    63.5f
                                } else if (h in 8f..<18f) {
                                    50.0f - (h - 8f) * 0.2f
                                } else {
                                    50.0f + ((0.99f - v) / 0.34f).coerceIn(0f, 1f) * 11.5f
                                }
                            }
                            h < 72f -> {
                                if (s < 0.28f) {
                                    if (v >= 0.85f) 10.5f else continue
                                } else if (h < 35f) {
                                    48.0f - (h - 18f) * (3.0f / 17.0f)
                                } else if (h < 49f) {
                                    45.0f - (h - 35f) * (5.0f / 14.0f)
                                } else if (h < 59f) {
                                    40.0f - (h - 49f) * (5.0f / 10.0f)
                                } else {
                                    35.0f - (h - 59f) * (2.0f / 13.0f)
                                }
                            }
                            h < 162f -> {
                                val greenDbz = 20.0f + ((0.99f - v) / 0.44f).coerceIn(0f, 1.2f) * 10.0f
                                when {
                                    h < 95f -> {
                                        val t = (h - 72f) / 23f
                                        33.0f + (greenDbz - 33.0f) * t
                                    }
                                    h < 145f -> greenDbz
                                    else -> {
                                        val t = (h - 145f) / 17f
                                        greenDbz + (18.5f - greenDbz) * t
                                    }
                                }
                            }
                            h < 255f -> {
                                when {
                                    h < 192f -> if (v >= 0.72f) 10.5f else 15.0f
                                    h < 222f -> 13.5f
                                    else -> 16.5f
                                }
                            }
                            else -> {
                                if (s >= 0.35f && v >= 0.45f) {
                                    if (h >= 288f) 65.5f else 70.0f
                                } else if (v >= 0.72f) {
                                    71.0f
                                } else {
                                    continue
                                }
                            }
                        }
                    }

                    if (dbz >= NexradColorLut.MIN_REFLECTIVITY_DBZ) {
                        val idx = (r5 shl 10) or (g5 shl 5) or b5
                        table[idx] = (dbz * 10f).roundToInt().toShort()
                    }
                }
            }
        }
        return table
    }
}