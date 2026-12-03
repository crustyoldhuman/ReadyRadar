// Copyright (C) 2026 <Kevin Stanislawski>
// SPDX-License-Identifier: GPL-3.0-only
package com.crustyoldhuman.readyradar.radar

import androidx.core.graphics.createBitmap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

class PolarBitmapRadarRenderer(
    private val bitmapSizePx: Int = DEFAULT_BITMAP_SIZE_PX,
    private val maxHalfWidthMeters: Double = DEFAULT_MAX_HALF_WIDTH_M,
    private val minHalfWidthMeters: Double = DEFAULT_MIN_HALF_WIDTH_M
) : RadarRenderer {

    private class MaskLookupContext(
        val scan: NexradRadialScan,
        val polar: SortedPolarIndex,
        val field: FloatArray,
        val activeBins: Int,
        val invGateSpacing: Float
    )

    override fun render(
        s3Key: String,
        scan: NexradRadialScan,
        lut: IntArray,
        maskScan: NexradRadialScan?
    ): RenderedRadarFrame {
        val isReflectivity = scan.productCode == NexradLevel3Decoder.CODE_N0B ||
                scan.productCode == NexradLevel3Decoder.CODE_N0Q
        val isVelocity = scan.productCode == NexradLevel3Decoder.CODE_N0G ||
                scan.productCode == NexradLevel3Decoder.CODE_N0U
        val isCorrelation = scan.productCode == NexradLevel3Decoder.CODE_N0C

        val maskContext = if (isCorrelation && maskScan != null) {
            buildMaskContext(maskScan)
        } else {
            null
        }

        val maxActiveBin = if (maskContext != null) {
            minOf(findMaxVisibleBin(scan, lut), maskContext.activeBins - 1)
        } else {
            findMaxVisibleBin(scan, lut)
        }
        if (maxActiveBin < 0) {
            val emptyBitmap = createBitmap(1, 1)
            val quad = computeMercatorQuad(scan.radarLat, scan.radarLon, minHalfWidthMeters)
            return RenderedRadarFrame(
                s3Key = s3Key,
                timestampMs = scan.volumeScanTimestampMs,
                bitmap = emptyBitmap,
                quad = quad
            )
        }

        val activeRangeMeters = (scan.firstRangeBin + maxActiveBin + 8) * scan.gateSpacingMeters.toDouble()
        val halfWidthMeters = activeRangeMeters.coerceIn(minHalfWidthMeters, maxHalfWidthMeters)
        val maxScanRangeMeters = (scan.firstRangeBin + scan.numRangeBins) * scan.gateSpacingMeters.toDouble()
        val effectiveRangeMeters = minOf(halfWidthMeters, maxScanRangeMeters).toFloat()
        val effectiveRangeSq = effectiveRangeMeters * effectiveRangeMeters

        val size = bitmapSizePx
        val radarLatRad = Math.toRadians(scan.radarLat)
        val radarLonRad = Math.toRadians(scan.radarLon)
        val radarMx = WGS84_SEMI_MAJOR_M * radarLonRad
        val radarMy = latRadToMercY(radarLatRad)
        val mercHalfWidth = halfWidthMeters / cos(radarLatRad).coerceAtLeast(0.1)

        val minMx = radarMx - mercHalfWidth
        val maxMx = radarMx + mercHalfWidth
        val minMy = radarMy - mercHalfWidth
        val maxMy = radarMy + mercHalfWidth

        val quad = RadarGeoQuad(
            nwLat = Math.toDegrees(mercYToLatRad(maxMy)),
            nwLon = Math.toDegrees(minMx / WGS84_SEMI_MAJOR_M),
            neLat = Math.toDegrees(mercYToLatRad(maxMy)),
            neLon = Math.toDegrees(maxMx / WGS84_SEMI_MAJOR_M),
            seLat = Math.toDegrees(mercYToLatRad(minMy)),
            seLon = Math.toDegrees(maxMx / WGS84_SEMI_MAJOR_M),
            swLat = Math.toDegrees(mercYToLatRad(minMy)),
            swLon = Math.toDegrees(minMx / WGS84_SEMI_MAJOR_M)
        )

        val numRadials = scan.numRadials
        val activeBins = minOf(scan.numRangeBins, maxActiveBin + 2)
        val sortedPolar = buildSortedPolarIndex(scan)
        val sortedRadials = sortedPolar.sortedRadials
        val sortedCenters = sortedPolar.sortedCentersDeg
        val azimuthLookup = sortedPolar.azimuthLookup
        val rangeFoldedColor = NexradColorLut.rangeFoldedArgb(scan.productCode)

        val field = when {
            isReflectivity -> buildDespeckledReflectivityField(scan, sortedRadials, activeBins)
            isCorrelation -> buildDespeckledCorrelationField(
                scan = scan,
                sortedRadials = sortedRadials,
                activeBins = activeBins,
                minNeighbors = if (maskContext != null) 2 else 4
            )
            else -> buildGeneralPhysicalField(scan, sortedRadials, activeBins, isVelocity)
        }

        val fineLut = when {
            isReflectivity -> NexradColorLut.fineReflectivityLut
            isVelocity -> NexradColorLut.fineVelocityLut
            else -> NexradColorLut.fineCorrelationLut
        }
        val fineMin = when {
            isReflectivity -> NexradColorLut.REFLECTIVITY_FINE_MIN
            isVelocity -> NexradColorLut.VELOCITY_FINE_MIN
            else -> NexradColorLut.CC_FINE_MIN
        }
        val fineMax = when {
            isReflectivity -> NexradColorLut.REFLECTIVITY_FINE_MAX
            isVelocity -> NexradColorLut.VELOCITY_FINE_MAX
            else -> NexradColorLut.CC_FINE_MAX
        }
        val fineScale = (NexradColorLut.FINE_LUT_SIZE - 1) / (fineMax - fineMin)
        val fineMaxIdx = NexradColorLut.FINE_LUT_SIZE - 1

        val dLonRadByCol = FloatArray(size)
        val mercWidth = maxMx - minMx
        for (px in 0 until size) {
            val mx = minMx + ((px + 0.5) / size) * mercWidth
            dLonRadByCol[px] = (mx / WGS84_SEMI_MAJOR_M - radarLonRad).toFloat()
        }

        val totalPx = size * size
        val weightedVal = FloatArray(totalPx)
        val covGrid = FloatArray(totalPx)
        val rangeGrid = FloatArray(totalPx)
        val foldMask = if (isVelocity) BooleanArray(totalPx) else null

        var minPx = size
        var maxPx = -1
        var minPy = size
        var maxPy = -1

        val firstRangeBin = scan.firstRangeBin
        val invGateSpacing = 1.0f / scan.gateSpacingMeters
        val mercHeight = maxMy - minMy

        for (py in 0 until size) {
            val my = maxMy - ((py + 0.5) / size) * mercHeight
            val latRad = mercYToLatRad(my)
            val dy = ((latRad - radarLatRad) * MEAN_EARTH_RADIUS_M).toFloat()
            val dy2 = dy * dy
            if (dy2 > effectiveRangeSq) continue

            val lonScale = (cos((latRad + radarLatRad) * 0.5) * MEAN_EARTH_RADIUS_M).toFloat()
            val rowOffset = py * size

            for (px in 0 until size) {
                val dx = dLonRadByCol[px] * lonScale
                val r2 = dx * dx + dy2
                if (r2 > effectiveRangeSq) continue

                val rMeters = sqrt(r2)
                val binF = rMeters * invGateSpacing - firstRangeBin - 0.5f
                val b0 = floor(binF).toInt()
                val b1 = b0 + 1
                if (b1 < 0 || b0 >= activeBins) continue
                val wb = binF - b0

                var azDeg = fastAtan2(dx, dy) * RAD_TO_DEG
                if (azDeg < 0f) azDeg += 360f
                if (azDeg >= 360f) azDeg -= 360f

                var bucket = (azDeg * 2f).toInt()
                if (bucket >= 720) bucket = 0
                val si0 = azimuthLookup[bucket]
                if (si0 < 0) continue

                var dAz = azDeg - sortedCenters[si0]
                if (dAz > 180f) dAz -= 360f else if (dAz < -180f) dAz += 360f

                val siL: Int
                val siR: Int
                if (dAz >= 0f) {
                    siL = si0
                    siR = if (si0 + 1 < numRadials) si0 + 1 else 0
                } else {
                    siR = si0
                    siL = if (si0 > 0) si0 - 1 else numRadials - 1
                }

                var span = sortedCenters[siR] - sortedCenters[siL]
                if (span < 0f) span += 360f
                var dFromL = azDeg - sortedCenters[siL]
                if (dFromL < -180f) dFromL += 360f else if (dFromL > 180f) dFromL -= 360f
                val wa = if (span in 0.05f..2.5f) (dFromL / span).coerceIn(0f, 1f) else 0f

                val baseL = siL * activeBins
                val baseR = siR * activeBins

                if (isReflectivity) {
                    val v00 = if (b0 >= 0) field[baseL + b0] else 0f
                    val v01 = if (b1 < activeBins) field[baseL + b1] else 0f
                    val v10 = if (b0 >= 0) field[baseR + b0] else 0f
                    val v11 = if (b1 < activeBins) field[baseR + b1] else 0f
                    if (v00 == 0f && v01 == 0f && v10 == 0f && v11 == 0f) continue

                    val siM1 = if (siL > 0) siL - 1 else numRadials - 1
                    val siP2 = if (siR + 1 < numRadials) siR + 1 else 0
                    val bM1 = b0 - 1
                    val bP2 = b1 + 1

                    val cov = sampleMaskBicubicZero(field, siM1, siL, siR, siP2, bM1, b0, b1, bP2, activeBins, wa, wb)
                    if (cov <= 0.02f) continue

                    val dbz = if (v00 > 0f && v01 > 0f && v10 > 0f && v11 > 0f) {
                        sampleReflectivityBicubic(
                            field, siM1, siL, siR, siP2, bM1, b0, b1, bP2, activeBins, wa, wb,
                            v00, v01, v10, v11
                        )
                    } else {
                        val oneMinusWa = 1f - wa
                        val oneMinusWb = 1f - wb
                        var sumV = 0f
                        var sumW = 0f
                        if (v00 > 0f) { val w = oneMinusWa * oneMinusWb; sumV += v00 * w; sumW += w }
                        if (v01 > 0f) { val w = oneMinusWa * wb; sumV += v01 * w; sumW += w }
                        if (v10 > 0f) { val w = wa * oneMinusWb; sumV += v10 * w; sumW += w }
                        if (v11 > 0f) { val w = wa * wb; sumV += v11 * w; sumW += w }
                        if (sumW > 0f) sumV / sumW else 0f
                    }
                    if (dbz < NexradColorLut.MIN_REFLECTIVITY_DBZ) continue

                    val idx = rowOffset + px
                    covGrid[idx] = cov
                    weightedVal[idx] = dbz * cov
                    rangeGrid[idx] = rMeters
                    if (px < minPx) minPx = px
                    if (px > maxPx) maxPx = px
                    if (py < minPy) minPy = py
                    if (py > maxPy) maxPy = py
                } else if (isCorrelation) {
                    val v00 = if (b0 >= 0) field[baseL + b0] else Float.NaN
                    val v01 = if (b1 < activeBins) field[baseL + b1] else Float.NaN
                    val v10 = if (b0 >= 0) field[baseR + b0] else Float.NaN
                    val v11 = if (b1 < activeBins) field[baseR + b1] else Float.NaN
                    if (!v00.isFinite() && !v01.isFinite() && !v10.isFinite() && !v11.isFinite()) continue

                    var maskFactor = 1f
                    if (maskContext != null) {
                        val maskDbz = sampleMaskDbz(maskContext, rMeters, azDeg)
                        maskFactor = smoothstep(N0C_MASK_MIN_DBZ, N0C_MASK_FULL_DBZ, maskDbz)
                        if (maskFactor <= 0.02f) continue
                    }

                    val siM1 = if (siL > 0) siL - 1 else numRadials - 1
                    val siP2 = if (siR + 1 < numRadials) siR + 1 else 0
                    val bM1 = b0 - 1
                    val bP2 = b1 + 1

                    val rawCov = sampleMaskBicubicFinite(field, siM1, siL, siR, siP2, bM1, b0, b1, bP2, activeBins, wa, wb)
                    val cov = rawCov * maskFactor
                    if (cov <= 0.02f) continue

                    val cc = if (v00.isFinite() && v01.isFinite() && v10.isFinite() && v11.isFinite()) {
                        sampleFiniteBicubic(
                            field, siM1, siL, siR, siP2, bM1, b0, b1, bP2, activeBins, wa, wb,
                            v00, v01, v10, v11
                        )
                    } else {
                        val oneMinusWa = 1f - wa
                        val oneMinusWb = 1f - wb
                        var sumV = 0f
                        var sumW = 0f
                        if (v00.isFinite()) { val w = oneMinusWa * oneMinusWb; sumV += v00 * w; sumW += w }
                        if (v01.isFinite()) { val w = oneMinusWa * wb; sumV += v01 * w; sumW += w }
                        if (v10.isFinite()) { val w = wa * oneMinusWb; sumV += v10 * w; sumW += w }
                        if (v11.isFinite()) { val w = wa * wb; sumV += v11 * w; sumW += w }
                        if (sumW > 0f) sumV / sumW else Float.NaN
                    }
                    if (!cc.isFinite()) continue

                    val idx = rowOffset + px
                    covGrid[idx] = cov
                    weightedVal[idx] = cc * cov
                    rangeGrid[idx] = rMeters
                    if (px < minPx) minPx = px
                    if (px > maxPx) maxPx = px
                    if (py < minPy) minPy = py
                    if (py > maxPy) maxPy = py
                } else {
                    val nearSi = if (wa <= 0.5f) siL else siR
                    val nearB = (if (wb <= 0.5f) b0 else b1).coerceIn(0, activeBins - 1)
                    val refVal = field[nearSi * activeBins + nearB]
                    val idx = rowOffset + px
                    if (refVal == Float.POSITIVE_INFINITY) {
                        if (foldMask != null) foldMask[idx] = true
                        if (px < minPx) minPx = px
                        if (px > maxPx) maxPx = px
                        if (py < minPy) minPy = py
                        if (py > maxPy) maxPy = py
                        continue
                    }

                    val v00 = if (b0 >= 0) field[baseL + b0] else Float.NaN
                    val v01 = if (b1 < activeBins) field[baseL + b1] else Float.NaN
                    val v10 = if (b0 >= 0) field[baseR + b0] else Float.NaN
                    val v11 = if (b1 < activeBins) field[baseR + b1] else Float.NaN

                    val oneMinusWa = 1f - wa
                    val oneMinusWb = 1f - wb
                    var sumV = 0f
                    var sumW = 0f

                    if (v00.isFinite() && (!refVal.isFinite() || abs(v00 - refVal) < VELOCITY_FOLD_GUARD_MS)) {
                        val w = oneMinusWa * oneMinusWb; sumV += v00 * w; sumW += w
                    }
                    if (v01.isFinite() && (!refVal.isFinite() || abs(v01 - refVal) < VELOCITY_FOLD_GUARD_MS)) {
                        val w = oneMinusWa * wb; sumV += v01 * w; sumW += w
                    }
                    if (v10.isFinite() && (!refVal.isFinite() || abs(v10 - refVal) < VELOCITY_FOLD_GUARD_MS)) {
                        val w = wa * oneMinusWb; sumV += v10 * w; sumW += w
                    }
                    if (v11.isFinite() && (!refVal.isFinite() || abs(v11 - refVal) < VELOCITY_FOLD_GUARD_MS)) {
                        val w = wa * wb; sumV += v11 * w; sumW += w
                    }

                    if (sumW > 0.05f) {
                        covGrid[idx] = sumW
                        weightedVal[idx] = sumV
                        rangeGrid[idx] = rMeters
                        if (px < minPx) minPx = px
                        if (px > maxPx) maxPx = px
                        if (py < minPy) minPy = py
                        if (py > maxPy) maxPy = py
                    }
                }
            }
        }

        val pixels = IntArray(totalPx)
        if (maxPx >= minPx && maxPy >= minPy) {
            val padMinX = max(0, minPx - 4)
            val padMaxX = min(size - 1, maxPx + 4)
            val padMinY = max(0, minPy - 4)
            val padMaxY = min(size - 1, maxPy + 4)

            val pass1Val = FloatArray(totalPx)
            val pass1Cov = FloatArray(totalPx)
            separableGaussian5(weightedVal, covGrid, pass1Val, pass1Cov, size, padMinX, padMaxX, padMinY, padMaxY)

            val pass2Val: FloatArray?
            val pass2Cov: FloatArray?
            if (!isVelocity) {
                pass2Val = FloatArray(totalPx)
                pass2Cov = FloatArray(totalPx)
                separableGaussian5(pass1Val, pass1Cov, pass2Val, pass2Cov, size, padMinX, padMaxX, padMinY, padMaxY)
            } else {
                pass2Val = null
                pass2Cov = null
            }

            for (py in padMinY..padMaxY) {
                val rowOff = py * size
                for (px in padMinX..padMaxX) {
                    val idx = rowOff + px
                    if (foldMask != null && foldMask[idx]) {
                        if (rangeFoldedColor != 0) pixels[idx] = rangeFoldedColor
                        continue
                    }

                    val c1 = pass1Cov[idx]
                    val v1 = pass1Val[idx]
                    val finalCov: Float
                    val finalWeighted: Float
                    if (pass2Val != null && pass2Cov != null) {
                        val r = rangeGrid[idx]
                        val farBlend = if (r > FAR_RANGE_SMOOTH_START_M) {
                            smoothstep(FAR_RANGE_SMOOTH_START_M, FAR_RANGE_SMOOTH_FULL_M, r)
                        } else {
                            0f
                        }
                        if (farBlend > 0f) {
                            finalCov = c1 + (pass2Cov[idx] - c1) * farBlend
                            finalWeighted = v1 + (pass2Val[idx] - v1) * farBlend
                        } else {
                            finalCov = c1
                            finalWeighted = v1
                        }
                    } else {
                        finalCov = c1
                        finalWeighted = v1
                    }

                    if (finalCov <= 0.14f) continue
                    val physVal = finalWeighted / finalCov
                    if (isReflectivity && physVal < NexradColorLut.MIN_REFLECTIVITY_DBZ) continue

                    val lutIdx = ((physVal - fineMin) * fineScale).toInt().coerceIn(0, fineMaxIdx)
                    val argb = fineLut[lutIdx]
                    val baseA = argb ushr 24
                    if (baseA == 0) continue

                    val edgeFactor = smoothstep(0.14f, 0.78f, finalCov)
                    val finalA = (baseA * edgeFactor).toInt().coerceIn(0, 255)
                    if (finalA > 0) {
                        pixels[idx] = (finalA shl 24) or (argb and 0x00FFFFFF)
                    }
                }
            }
        }

        val bitmap = createBitmap(size, size)
        bitmap.setPixels(pixels, 0, size, 0, 0, size, size)
        return RenderedRadarFrame(
            s3Key = s3Key,
            timestampMs = scan.volumeScanTimestampMs,
            bitmap = bitmap,
            quad = quad
        )
    }

    private fun buildMaskContext(maskScan: NexradRadialScan): MaskLookupContext? {
        val lut = NexradColorLut.buildLut(maskScan)
        val maxBin = findMaxVisibleBin(maskScan, lut)
        if (maxBin < 0) return null
        val activeBins = minOf(maskScan.numRangeBins, maxBin + 2)
        val polar = buildSortedPolarIndex(maskScan)
        val field = buildDespeckledReflectivityField(maskScan, polar.sortedRadials, activeBins)
        return MaskLookupContext(
            scan = maskScan,
            polar = polar,
            field = field,
            activeBins = activeBins,
            invGateSpacing = 1.0f / maskScan.gateSpacingMeters
        )
    }

    private fun sampleMaskDbz(ctx: MaskLookupContext, rMeters: Float, azDeg: Float): Float {
        val binF = rMeters * ctx.invGateSpacing - ctx.scan.firstRangeBin - 0.5f
        val b0 = floor(binF).toInt()
        val b1 = b0 + 1
        if (b1 < 0 || b0 >= ctx.activeBins) return 0f
        val wb = binF - b0

        var bucket = (azDeg * 2f).toInt()
        if (bucket >= 720) bucket = 0
        val si0 = ctx.polar.azimuthLookup[bucket]
        if (si0 < 0) return 0f

        val centers = ctx.polar.sortedCentersDeg
        val numRadials = ctx.scan.numRadials
        var dAz = azDeg - centers[si0]
        if (dAz > 180f) dAz -= 360f else if (dAz < -180f) dAz += 360f

        val siL: Int
        val siR: Int
        if (dAz >= 0f) {
            siL = si0
            siR = if (si0 + 1 < numRadials) si0 + 1 else 0
        } else {
            siR = si0
            siL = if (si0 > 0) si0 - 1 else numRadials - 1
        }
        var span = centers[siR] - centers[siL]
        if (span < 0f) span += 360f
        var dFromL = azDeg - centers[siL]
        if (dFromL < -180f) dFromL += 360f else if (dFromL > 180f) dFromL -= 360f
        val wa = if (span in 0.05f..2.5f) (dFromL / span).coerceIn(0f, 1f) else 0f

        val baseL = siL * ctx.activeBins
        val baseR = siR * ctx.activeBins
        val v00 = if (b0 >= 0) ctx.field[baseL + b0] else 0f
        val v01 = if (b1 < ctx.activeBins) ctx.field[baseL + b1] else 0f
        val v10 = if (b0 >= 0) ctx.field[baseR + b0] else 0f
        val v11 = if (b1 < ctx.activeBins) ctx.field[baseR + b1] else 0f
        val top = v00 + (v01 - v00) * wb
        val bot = v10 + (v11 - v10) * wb
        return top + (bot - top) * wa
    }

    private fun buildDespeckledCorrelationField(
        scan: NexradRadialScan,
        sortedRadials: IntArray,
        activeBins: Int,
        minNeighbors: Int
    ): FloatArray {
        val raw = buildGeneralPhysicalField(scan, sortedRadials, activeBins, isVelocity = false)
        val numRadials = scan.numRadials
        val cleaned = FloatArray(numRadials * activeBins) { Float.NaN }
        for (si in 0 until numRadials) {
            val prevBase = (if (si == 0) numRadials - 1 else si - 1) * activeBins
            val curBase = si * activeBins
            val nextBase = (if (si == numRadials - 1) 0 else si + 1) * activeBins
            for (b in 0 until activeBins) {
                val v = raw[curBase + b]
                if (!v.isFinite()) continue
                var neighbors = 0
                val bPrev = b - 1
                val bNext = b + 1
                if (raw[prevBase + b].isFinite()) neighbors++
                if (raw[nextBase + b].isFinite()) neighbors++
                if (bPrev >= 0) {
                    if (raw[prevBase + bPrev].isFinite()) neighbors++
                    if (raw[curBase + bPrev].isFinite()) neighbors++
                    if (raw[nextBase + bPrev].isFinite()) neighbors++
                }
                if (bNext < activeBins) {
                    if (raw[prevBase + bNext].isFinite()) neighbors++
                    if (raw[curBase + bNext].isFinite()) neighbors++
                    if (raw[nextBase + bNext].isFinite()) neighbors++
                }
                if (neighbors >= minNeighbors) {
                    cleaned[curBase + b] = v
                }
            }
        }
        return cleaned
    }

    private fun sampleMaskBicubicZero(
        field: FloatArray,
        siM1: Int, si0: Int, si1: Int, si2: Int,
        bM1: Int, b0: Int, b1: Int, b2: Int,
        activeBins: Int,
        wa: Float,
        wb: Float
    ): Float {
        fun m(si: Int, b: Int): Float =
            if (b in 0..<activeBins && field[si * activeBins + b] > 0f) 1f else 0f

        val rM1 = catmullRomClamped01(m(siM1, bM1), m(siM1, b0), m(siM1, b1), m(siM1, b2), wb)
        val r0 = catmullRomClamped01(m(si0, bM1), m(si0, b0), m(si0, b1), m(si0, b2), wb)
        val r1 = catmullRomClamped01(m(si1, bM1), m(si1, b0), m(si1, b1), m(si1, b2), wb)
        val r2 = catmullRomClamped01(m(si2, bM1), m(si2, b0), m(si2, b1), m(si2, b2), wb)
        return catmullRomClamped01(rM1, r0, r1, r2, wa)
    }

    private fun sampleMaskBicubicFinite(
        field: FloatArray,
        siM1: Int, si0: Int, si1: Int, si2: Int,
        bM1: Int, b0: Int, b1: Int, b2: Int,
        activeBins: Int,
        wa: Float,
        wb: Float
    ): Float {
        fun m(si: Int, b: Int): Float =
            if (b in 0..<activeBins && field[si * activeBins + b].isFinite()) 1f else 0f

        val rM1 = catmullRomClamped01(m(siM1, bM1), m(siM1, b0), m(siM1, b1), m(siM1, b2), wb)
        val r0 = catmullRomClamped01(m(si0, bM1), m(si0, b0), m(si0, b1), m(si0, b2), wb)
        val r1 = catmullRomClamped01(m(si1, bM1), m(si1, b0), m(si1, b1), m(si1, b2), wb)
        val r2 = catmullRomClamped01(m(si2, bM1), m(si2, b0), m(si2, b1), m(si2, b2), wb)
        return catmullRomClamped01(rM1, r0, r1, r2, wa)
    }

    private fun sampleReflectivityBicubic(
        field: FloatArray,
        siM1: Int, si0: Int, si1: Int, si2: Int,
        bM1: Int, b0: Int, b1: Int, b2: Int,
        activeBins: Int,
        wa: Float,
        wb: Float,
        v00: Float, v01: Float, v10: Float, v11: Float
    ): Float {
        fun g(si: Int, b: Int, fallback: Float): Float {
            if (b !in 0..<activeBins) return fallback
            val v = field[si * activeBins + b]
            return if (v > 0f) v else fallback
        }

        val rM1 = catmullRomClamped(g(siM1, bM1, v00), g(siM1, b0, v00), g(siM1, b1, v01), g(siM1, b2, v01), wb)
        val r0 = catmullRomClamped(g(si0, bM1, v00), v00, v01, g(si0, b2, v01), wb)
        val r1 = catmullRomClamped(g(si1, bM1, v10), v10, v11, g(si1, b2, v11), wb)
        val r2 = catmullRomClamped(g(si2, bM1, v10), g(si2, b0, v10), g(si2, b1, v11), g(si2, b2, v11), wb)
        return catmullRomClamped(rM1, r0, r1, r2, wa)
    }

    private fun sampleFiniteBicubic(
        field: FloatArray,
        siM1: Int, si0: Int, si1: Int, si2: Int,
        bM1: Int, b0: Int, b1: Int, b2: Int,
        activeBins: Int,
        wa: Float,
        wb: Float,
        v00: Float, v01: Float, v10: Float, v11: Float
    ): Float {
        fun g(si: Int, b: Int, fallback: Float): Float {
            if (b !in 0..<activeBins) return fallback
            val v = field[si * activeBins + b]
            return if (v.isFinite()) v else fallback
        }

        val rM1 = catmullRomClamped(g(siM1, bM1, v00), g(siM1, b0, v00), g(siM1, b1, v01), g(siM1, b2, v01), wb)
        val r0 = catmullRomClamped(g(si0, bM1, v00), v00, v01, g(si0, b2, v01), wb)
        val r1 = catmullRomClamped(g(si1, bM1, v10), v10, v11, g(si1, b2, v11), wb)
        val r2 = catmullRomClamped(g(si2, bM1, v10), g(si2, b0, v10), g(si2, b1, v11), g(si2, b2, v11), wb)
        return catmullRomClamped(rM1, r0, r1, r2, wa)
    }

    private fun catmullRomClamped(p0: Float, p1: Float, p2: Float, p3: Float, t: Float): Float {
        val t2 = t * t
        val t3 = t2 * t
        val v = 0.5f * (
                2f * p1 +
                        (-p0 + p2) * t +
                        (2f * p0 - 5f * p1 + 4f * p2 - p3) * t2 +
                        (-p0 + 3f * p1 - 3f * p2 + p3) * t3
                )
        val lo = min(min(p0, p1), min(p2, p3))
        val hi = max(max(p0, p1), max(p2, p3))
        return v.coerceIn(lo, hi)
    }

    private fun catmullRomClamped01(p0: Float, p1: Float, p2: Float, p3: Float, t: Float): Float {
        val t2 = t * t
        val t3 = t2 * t
        val v = 0.5f * (
                2f * p1 +
                        (-p0 + p2) * t +
                        (2f * p0 - 5f * p1 + 4f * p2 - p3) * t2 +
                        (-p0 + 3f * p1 - 3f * p2 + p3) * t3
                )
        return v.coerceIn(0f, 1f)
    }

    private fun separableGaussian5(
        srcVal: FloatArray,
        srcCov: FloatArray,
        dstVal: FloatArray,
        dstCov: FloatArray,
        size: Int,
        minX: Int,
        maxX: Int,
        minY: Int,
        maxY: Int
    ) {
        val tmpVal = FloatArray(size * size)
        val tmpCov = FloatArray(size * size)
        val last = size - 1

        for (y in minY..maxY) {
            val row = y * size
            for (x in minX..maxX) {
                val xm2 = max(0, x - 2)
                val xm1 = max(0, x - 1)
                val xp1 = min(last, x + 1)
                val xp2 = min(last, x + 2)
                tmpVal[row + x] =
                    srcVal[row + xm2] * 0.0625f +
                            srcVal[row + xm1] * 0.25f +
                            srcVal[row + x] * 0.375f +
                            srcVal[row + xp1] * 0.25f +
                            srcVal[row + xp2] * 0.0625f
                tmpCov[row + x] =
                    srcCov[row + xm2] * 0.0625f +
                            srcCov[row + xm1] * 0.25f +
                            srcCov[row + x] * 0.375f +
                            srcCov[row + xp1] * 0.25f +
                            srcCov[row + xp2] * 0.0625f
            }
        }

        for (y in minY..maxY) {
            val rM2 = max(0, y - 2) * size
            val rM1 = max(0, y - 1) * size
            val r0 = y * size
            val rP1 = min(last, y + 1) * size
            val rP2 = min(last, y + 2) * size
            for (x in minX..maxX) {
                dstVal[r0 + x] =
                    tmpVal[rM2 + x] * 0.0625f +
                            tmpVal[rM1 + x] * 0.25f +
                            tmpVal[r0 + x] * 0.375f +
                            tmpVal[rP1 + x] * 0.25f +
                            tmpVal[rP2 + x] * 0.0625f
                dstCov[r0 + x] =
                    tmpCov[rM2 + x] * 0.0625f +
                            tmpCov[rM1 + x] * 0.25f +
                            tmpCov[r0 + x] * 0.375f +
                            tmpCov[rP1 + x] * 0.25f +
                            tmpCov[rP2 + x] * 0.0625f
            }
        }
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun findMaxVisibleBin(scan: NexradRadialScan, lut: IntArray): Int {
        val numRadials = scan.numRadials
        val numBins = scan.numRangeBins
        val gates = scan.gates
        var maxBin = -1
        for (r in 0 until numRadials) {
            val base = r * numBins
            for (b in numBins - 1 downTo (maxBin + 1)) {
                val u = gates[base + b].toInt() and 0xFF
                if (u != 0 && lut[u] != 0) {
                    maxBin = b
                    break
                }
            }
            if (maxBin == numBins - 1) break
        }
        return maxBin
    }

    private class SortedPolarIndex(
        val sortedRadials: IntArray,
        val sortedCentersDeg: FloatArray,
        val azimuthLookup: IntArray
    )

    private fun buildSortedPolarIndex(scan: NexradRadialScan): SortedPolarIndex {
        val numRadials = scan.numRadials
        val starts = scan.radialStartAngles
        val deltas = scan.radialDeltaAngles

        val centers = FloatArray(numRadials) { r ->
            val delta = deltas[r].coerceIn(0.25f, 2.0f)
            var c = (starts[r] + delta * 0.5f) % 360f
            if (c < 0f) c += 360f
            c
        }

        val sortedOrder = Array(numRadials) { it }
        sortedOrder.sortBy { centers[it] }

        val sortedRadials = IntArray(numRadials) { sortedOrder[it] }
        val sortedCenters = FloatArray(numRadials) { centers[sortedRadials[it]] }
        val lookup = IntArray(720) { -1 }

        for (si in 0 until numRadials) {
            val r = sortedRadials[si]
            var startDeg = starts[r] % 360f
            if (startDeg < 0f) startDeg += 360f
            val deltaDeg = deltas[r].coerceIn(0.25f, 2.0f)

            val firstBucket = (startDeg * 2f).toInt() % 720
            val spanBuckets = ((deltaDeg * 2f).toInt()).coerceAtLeast(1)
            for (step in 0 until spanBuckets) {
                lookup[(firstBucket + step) % 720] = si
            }
        }

        for (i in 0 until 720) {
            if (lookup[i] == -1) {
                val prev = lookup[(i + 719) % 720]
                if (prev != -1) {
                    lookup[i] = prev
                } else {
                    val next = lookup[(i + 1) % 720]
                    if (next != -1) lookup[i] = next
                }
            }
        }
        return SortedPolarIndex(sortedRadials, sortedCenters, lookup)
    }

    private fun buildDespeckledReflectivityField(
        scan: NexradRadialScan,
        sortedRadials: IntArray,
        activeBins: Int
    ): FloatArray {
        val numRadials = scan.numRadials
        val numRangeBins = scan.numRangeBins
        val gates = scan.gates

        val gateToDbz = FloatArray(256)
        for (v in 2..255) {
            val phys = scan.physicalValue(v)
            if (phys != null && phys >= NexradColorLut.MIN_REFLECTIVITY_DBZ) {
                gateToDbz[v] = phys
            }
        }

        val raw = FloatArray(numRadials * activeBins)
        for (si in 0 until numRadials) {
            val srcBase = sortedRadials[si] * numRangeBins
            val dstBase = si * activeBins
            for (b in 0 until activeBins) {
                val u = gates[srcBase + b].toInt() and 0xFF
                if (u >= 2) {
                    val dbz = gateToDbz[u]
                    if (dbz > 0f) raw[dstBase + b] = dbz
                }
            }
        }

        val cleaned = FloatArray(numRadials * activeBins)
        for (si in 0 until numRadials) {
            val prevBase = (if (si == 0) numRadials - 1 else si - 1) * activeBins
            val curBase = si * activeBins
            val nextBase = (if (si == numRadials - 1) 0 else si + 1) * activeBins
            for (b in 0 until activeBins) {
                val v = raw[curBase + b]
                if (v == 0f) continue
                if (v >= DESPECKLE_PROTECT_DBZ) {
                    cleaned[curBase + b] = v
                    continue
                }

                var neighbors = 0
                val bPrev = b - 1
                val bNext = b + 1
                if (raw[prevBase + b] > 0f) neighbors++
                if (raw[nextBase + b] > 0f) neighbors++
                if (bPrev >= 0) {
                    if (raw[prevBase + bPrev] > 0f) neighbors++
                    if (raw[curBase + bPrev] > 0f) neighbors++
                    if (raw[nextBase + bPrev] > 0f) neighbors++
                }
                if (bNext < activeBins) {
                    if (raw[prevBase + bNext] > 0f) neighbors++
                    if (raw[curBase + bNext] > 0f) neighbors++
                    if (raw[nextBase + bNext] > 0f) neighbors++
                }
                if (neighbors >= DESPECKLE_MIN_NEIGHBORS) {
                    cleaned[curBase + b] = v
                }
            }
        }
        return cleaned
    }

    private fun buildGeneralPhysicalField(
        scan: NexradRadialScan,
        sortedRadials: IntArray,
        activeBins: Int,
        isVelocity: Boolean
    ): FloatArray {
        val numRadials = scan.numRadials
        val numRangeBins = scan.numRangeBins
        val gates = scan.gates

        val gateToPhys = FloatArray(256) { Float.NaN }
        if (isVelocity) {
            gateToPhys[1] = Float.POSITIVE_INFINITY
        }
        for (v in 2..255) {
            val phys = scan.physicalValue(v)
            if (phys != null && phys.isFinite()) {
                gateToPhys[v] = phys
            }
        }

        val field = FloatArray(numRadials * activeBins) { Float.NaN }
        for (si in 0 until numRadials) {
            val srcBase = sortedRadials[si] * numRangeBins
            val dstBase = si * activeBins
            for (b in 0 until activeBins) {
                val u = gates[srcBase + b].toInt() and 0xFF
                if (u > 0) {
                    field[dstBase + b] = gateToPhys[u]
                }
            }
        }
        return field
    }

    private fun computeMercatorQuad(latDeg: Double, lonDeg: Double, halfWidthMeters: Double): RadarGeoQuad {
        val latRad = Math.toRadians(latDeg)
        val lonRad = Math.toRadians(lonDeg)
        val mx = WGS84_SEMI_MAJOR_M * lonRad
        val my = latRadToMercY(latRad)
        val mercHalfWidth = halfWidthMeters / cos(latRad).coerceAtLeast(0.1)
        val north = Math.toDegrees(mercYToLatRad(my + mercHalfWidth))
        val south = Math.toDegrees(mercYToLatRad(my - mercHalfWidth))
        val west = Math.toDegrees((mx - mercHalfWidth) / WGS84_SEMI_MAJOR_M)
        val east = Math.toDegrees((mx + mercHalfWidth) / WGS84_SEMI_MAJOR_M)
        return RadarGeoQuad(north, west, north, east, south, east, south, west)
    }

    private fun latRadToMercY(latRad: Double): Double {
        return WGS84_SEMI_MAJOR_M * ln(tan(PI * 0.25 + latRad * 0.5))
    }

    private fun mercYToLatRad(mercY: Double): Double {
        return 2.0 * atan(exp(mercY / WGS84_SEMI_MAJOR_M)) - PI * 0.5
    }

    private fun fastAtan2(y: Float, x: Float): Float {
        val ax = abs(x)
        val ay = abs(y)
        if (ax == 0f && ay == 0f) return 0f
        val minVal = if (ax < ay) ax else ay
        val maxVal = if (ax < ay) ay else ax
        val z = minVal / maxVal
        val z2 = z * z
        var r = z * (0.9998660f + z2 * (-0.3302995f + z2 * (0.1801410f + z2 * (-0.0851330f + z2 * 0.0208351f))))
        if (ay > ax) r = HALF_PI_F - r
        if (x < 0f) r = PI_F - r
        if (y < 0f) r = -r
        return r
    }

    companion object {
        private const val DEFAULT_BITMAP_SIZE_PX = 1536
        private const val DEFAULT_MAX_HALF_WIDTH_M = 250_000.0
        private const val DEFAULT_MIN_HALF_WIDTH_M = 100_000.0
        private const val DESPECKLE_PROTECT_DBZ = 20.0f
        private const val DESPECKLE_MIN_NEIGHBORS = 3
        private const val N0C_MASK_MIN_DBZ = 16.0f
        private const val N0C_MASK_FULL_DBZ = 22.0f
        private const val FAR_RANGE_SMOOTH_START_M = 70_000f
        private const val FAR_RANGE_SMOOTH_FULL_M = 150_000f
        private const val VELOCITY_FOLD_GUARD_MS = 25.0f
        private const val WGS84_SEMI_MAJOR_M = 6_378_137.0
        private const val MEAN_EARTH_RADIUS_M = 6_371_008.8
        private const val PI_F = PI.toFloat()
        private const val HALF_PI_F = (PI * 0.5).toFloat()
        private const val RAD_TO_DEG = (180.0 / PI).toFloat()
    }
}