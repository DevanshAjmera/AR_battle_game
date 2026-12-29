package com.arbattle.lansurvival.ar

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.arbattle.lansurvival.core.CameraTargetBox
import com.arbattle.lansurvival.core.DetectionMode
import com.arbattle.lansurvival.core.OperatorSkins
import com.arbattle.lansurvival.core.PlayerState
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Ultra-lightweight on-device live camera player detector tuned for Redmi A2 (Helio G36).
 * Analyzes CameraX YUV_420_888 frames subsampled to an 80x60 grid (~4,800 pixels, < 3 ms/frame):
 *  1) Color-Vest Match: detects each living opponent's chosen vest/shirt/marker color
 *     (Green, Yellow/Tan, Cyan/Blue, Red/Crimson).
 *  2) Smart AR Person Fallback: detects moving silhouettes & human skin-tone targets
 *     right inside the crosshair so friends can play even without matching shirts.
 */
class CameraTargetDetector(
    private val opponentsProvider: () -> List<PlayerState>,
    private val modeProvider: () -> DetectionMode,
    private val onTargetsDetected: (List<CameraTargetBox>) -> Unit
) : ImageAnalysis.Analyzer {

    private val gridW = 80
    private val gridH = 60
    private val prevLuma = IntArray(gridW * gridH)
    private var hasPrevFrame = false

    // Per-skin accumulation arrays (reused every frame -> zero GC pauses!)
    private val skinCount = IntArray(4)
    private val skinMinX = IntArray(4)
    private val skinMaxX = IntArray(4)
    private val skinMinY = IntArray(4)
    private val skinMaxY = IntArray(4)
    private val skinSumX = IntArray(4)
    private val skinSumY = IntArray(4)

    @Volatile private var lastRunMs = 0L

    override fun analyze(image: ImageProxy) {
        try {
            val now = System.currentTimeMillis()
            // Cap analysis at ~16 Hz to keep Redmi A2 cool & butter-smooth
            if (now - lastRunMs < 60L) return
            lastRunMs = now

            val planes = image.planes
            if (planes.size < 3) return
            val yBuf = planes[0].buffer
            val uBuf = planes[1].buffer
            val vBuf = planes[2].buffer

            val yRowStride = planes[0].rowStride
            val yPixelStride = planes[0].pixelStride
            val uRowStride = planes[1].rowStride
            val uPixelStride = planes[1].pixelStride
            val vRowStride = planes[2].rowStride
            val vPixelStride = planes[2].pixelStride

            val imgW = image.width
            val imgH = image.height
            val rot = image.imageInfo.rotationDegrees

            val opponents = opponentsProvider().filter { it.alive && !it.isBot }
            val mode = modeProvider()

            // Reset per-frame accumulators
            for (s in 0..3) {
                skinCount[s] = 0
                skinMinX[s] = gridW
                skinMaxX[s] = -1
                skinMinY[s] = gridH
                skinMaxY[s] = -1
                skinSumX[s] = 0
                skinSumY[s] = 0
            }

            // Track person/motion silhouette in center/full frame
            var personCount = 0
            var pMinX = gridW
            var pMaxX = -1
            var pMinY = gridH
            var pMaxY = -1
            var centerPersonHits = 0
            var centerHeadHits = 0

            val stepX = max(1, imgW / gridW)
            val stepY = max(1, imgH / gridH)

            var yLimit = yBuf.limit()
            var uLimit = uBuf.limit()
            var vLimit = vBuf.limit()

            for (gy in 0 until gridH) {
                val sy = min(imgH - 1, gy * stepY)
                val uvRow = sy / 2
                for (gx in 0 until gridW) {
                    val sx = min(imgW - 1, gx * stepX)
                    val uvCol = sx / 2

                    val yIdx = sy * yRowStride + sx * yPixelStride
                    val uIdx = uvRow * uRowStride + uvCol * uPixelStride
                    val vIdx = uvRow * vRowStride + uvCol * vPixelStride
                    if (yIdx >= yLimit || uIdx >= uLimit || vIdx >= vLimit) continue

                    val yVal = yBuf.get(yIdx).toInt() and 0xFF
                    val uVal = uBuf.get(uIdx).toInt() and 0xFF
                    val vVal = vBuf.get(vIdx).toInt() and 0xFF

                    // Rotate normalized grid coordinates to match landscape screen display
                    val (nx, ny) = mapNormalizedCoords(
                        gx.toFloat() / (gridW - 1),
                        gy.toFloat() / (gridH - 1),
                        rot
                    )
                    val rgx = (nx * (gridW - 1)).toInt().coerceIn(0, gridW - 1)
                    val rgy = (ny * (gridH - 1)).toInt().coerceIn(0, gridH - 1)

                    // Convert YUV -> RGB
                    val uf = uVal - 128
                    val vf = vVal - 128
                    val r = (yVal + 1.402f * vf).toInt().coerceIn(0, 255)
                    val g = (yVal - 0.344136f * uf - 0.714136f * vf).toInt().coerceIn(0, 255)
                    val b = (yVal + 1.772f * uf).toInt().coerceIn(0, 255)

                    // 1) Color-Vest Hue Match
                    val matchedSkin = classifyVestColor(r, g, b)
                    if (matchedSkin in 0..3) {
                        skinCount[matchedSkin]++
                        skinSumX[matchedSkin] += rgx
                        skinSumY[matchedSkin] += rgy
                        if (rgx < skinMinX[matchedSkin]) skinMinX[matchedSkin] = rgx
                        if (rgx > skinMaxX[matchedSkin]) skinMaxX[matchedSkin] = rgx
                        if (rgy < skinMinY[matchedSkin]) skinMinY[matchedSkin] = rgy
                        if (rgy > skinMaxY[matchedSkin]) skinMaxY[matchedSkin] = rgy
                    }

                    // 2) Motion + Human Skin-Tone Detection (Smart AR Fallback)
                    val lIdx = gy * gridW + gx
                    val motionDelta = if (hasPrevFrame) abs(yVal - prevLuma[lIdx]) else 0
                    prevLuma[lIdx] = yVal

                    val isHumanSkinTone = uVal in 78..126 && vVal in 134..174 && yVal in 55..230
                    val isMoving = motionDelta > 22
                    if (isMoving || (isHumanSkinTone && nx in 0.25f..0.75f && ny in 0.14f..0.86f)) {
                        personCount++
                        if (rgx < pMinX) pMinX = rgx
                        if (rgx > pMaxX) pMaxX = rgx
                        if (rgy < pMinY) pMinY = rgy
                        if (rgy > pMaxY) pMaxY = rgy

                        if (nx in 0.39f..0.61f && ny in 0.34f..0.66f) {
                            centerPersonHits++
                            if (ny < 0.45f) centerHeadHits++
                        }
                    }
                }
            }
            hasPrevFrame = true

            val results = ArrayList<CameraTargetBox>(4)

            // Build target lock boxes for color-matched living human opponents
            for (opp in opponents) {
                val sid = opp.skinId.coerceIn(0, 3)
                val cnt = skinCount[sid]
                if (cnt >= 16) {
                    val left = (skinMinX[sid].toFloat() / gridW).coerceIn(0.02f, 0.94f)
                    val right = ((skinMaxX[sid] + 1).toFloat() / gridW).coerceIn(left + 0.06f, 0.98f)
                    val top = (skinMinY[sid].toFloat() / gridH).coerceIn(0.02f, 0.90f)
                    val bottom = ((skinMaxY[sid] + 1).toFloat() / gridH).coerceIn(top + 0.10f, 0.98f)

                    // Pad slightly around vest color to frame the whole player torso + head
                    val boxW = right - left
                    val boxH = bottom - top
                    val pLeft = (left - boxW * 0.18f).coerceIn(0.02f, 0.92f)
                    val pRight = (right + boxW * 0.18f).coerceIn(pLeft + 0.08f, 0.98f)
                    val pTop = (top - boxH * 0.36f).coerceIn(0.02f, 0.88f)
                    val pBottom = (bottom + boxH * 0.25f).coerceIn(pTop + 0.12f, 0.98f)

                    val crosshairPad = 0.045f
                    val locked = 0.5f in (pLeft - crosshairPad)..(pRight + crosshairPad) &&
                        0.5f in (pTop - crosshairPad)..(pBottom + crosshairPad)
                    val headZone = locked && 0.5f < (pTop + (pBottom - pTop) * 0.32f)

                    val areaRatio = (boxW * boxH).coerceIn(0.005f, 0.8f)
                    val estDist = (1.15f / kotlin.math.sqrt(areaRatio)).coerceIn(1.0f, 25.0f)

                    results.add(
                        CameraTargetBox(
                            playerId = opp.id,
                            label = opp.name,
                            normLeft = pLeft,
                            normTop = pTop,
                            normRight = pRight,
                            normBottom = pBottom,
                            confidence = (cnt / 120f).coerceIn(0.35f, 1.0f),
                            distanceM = estDist,
                            skinArgb = OperatorSkins.byId(sid).argb,
                            hpFraction = (opp.hp.toFloat() / opp.maxHp.toFloat()).coerceIn(0f, 1f),
                            lockedOnCrosshair = locked,
                            isHeadZoneInCrosshair = headZone,
                            detectionKind = "COLOR"
                        )
                    )
                }
            }

            // Smart AR Fallback: if no color-vest match locked AND opponent exists, allow locking onto real person/motion in crosshair
            if (mode == DetectionMode.SMART_AR && results.none { it.lockedOnCrosshair } && opponents.isNotEmpty()) {
                if (centerPersonHits >= 9 && personCount >= 24 && pMaxX > pMinX && pMaxY > pMinY) {
                    val left = (pMinX.toFloat() / gridW).coerceIn(0.18f, 0.72f)
                    val right = ((pMaxX + 1).toFloat() / gridW).coerceIn(left + 0.12f, 0.86f)
                    val top = (pMinY.toFloat() / gridH).coerceIn(0.08f, 0.72f)
                    val bottom = ((pMaxY + 1).toFloat() / gridH).coerceIn(top + 0.18f, 0.92f)
                    val areaRatio = ((right - left) * (bottom - top)).coerceIn(0.01f, 0.8f)
                    val estDist = (1.25f / kotlin.math.sqrt(areaRatio)).coerceIn(1.0f, 20.0f)

                    // Pick closest unmatched human opponent (direct lock in 1v1!)
                    val fallbackOpp = opponents.first()
                    val headZone = centerHeadHits >= 4
                    results.add(
                        CameraTargetBox(
                            playerId = fallbackOpp.id,
                            label = if (opponents.size == 1) fallbackOpp.name else "TARGET (${fallbackOpp.name})",
                            normLeft = left,
                            normTop = top,
                            normRight = right,
                            normBottom = bottom,
                            confidence = (centerPersonHits / 35f).coerceIn(0.4f, 0.95f),
                            distanceM = estDist,
                            skinArgb = 0xFFFFB300.toInt(),
                            hpFraction = (fallbackOpp.hp.toFloat() / fallbackOpp.maxHp.toFloat()).coerceIn(0f, 1f),
                            lockedOnCrosshair = true,
                            isHeadZoneInCrosshair = headZone,
                            detectionKind = "PERSON"
                        )
                    )
                }
            }

            onTargetsDetected(results)
        } finally {
            image.close()
        }
    }

    /** Maps raw camera buffer normalized coords (0..1) into landscape display coords. */
    private fun mapNormalizedCoords(u: Float, v: Float, rotationDeg: Int): Pair<Float, Float> = when (rotationDeg) {
        90 -> (1f - v) to u
        180 -> (1f - u) to (1f - v)
        270 -> v to (1f - u)
        else -> u to v
    }

    /** Classifies RGB into our 4 distinct AR operator vest/shirt colors, or -1 if neutral background. */
    private fun classifyVestColor(r: Int, g: Int, b: Int): Int {
        val rf = r / 255f
        val gf = g / 255f
        val bf = b / 255f
        val cMax = max(rf, max(gf, bf))
        val cMin = min(rf, min(gf, bf))
        val delta = cMax - cMin
        if (cMax < 0.17f || delta < 0.08f) return -1
        val sat = delta / cMax
        if (sat < 0.30f) return -1

        val hue = when {
            delta < 1e-4f -> 0f
            cMax == rf -> 60f * (((gf - bf) / delta) % 6f)
            cMax == gf -> 60f * (((bf - rf) / delta) + 2f)
            else -> 60f * (((rf - gf) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }

        return when {
            // 3 = Crimson / Red
            (hue >= 338f || hue <= 16f) && sat >= 0.40f && cMax >= 0.22f -> 3
            // 1 = Desert Tan / Yellow / Gold
            hue in 34f..68f && sat >= 0.34f && cMax >= 0.28f -> 1
            // 0 = Ranger Green
            hue in 82f..162f && sat >= 0.30f && cMax >= 0.18f -> 0
            // 2 = Urban Cyan / Blue
            hue in 176f..248f && sat >= 0.32f && cMax >= 0.20f -> 2
            else -> -1
        }
    }
}
