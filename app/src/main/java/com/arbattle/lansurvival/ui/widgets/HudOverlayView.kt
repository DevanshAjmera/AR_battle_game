package com.arbattle.lansurvival.ui.widgets

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import com.arbattle.lansurvival.core.CameraTargetBox
import com.arbattle.lansurvival.core.FloatingDamageText
import com.arbattle.lansurvival.core.ScreenTag
import com.arbattle.lansurvival.core.ScreenWarning
import kotlin.math.min

/**
 * Crisp 2D tactical HUD overlay drawn above the 3D scene:
 *  - Dynamic crosshair (expands on movement/recoil)
 *  - Full AWM sniper scope reticle when ADS
 *  - Hitmarker X (white bodyshot / gold headshot)
 *  - Damage vignette & low-HP heartbeat border
 *  - Projected enemy nameplates, health bars & distance labels
 *  - Live grenade warning indicators
 */
class HudOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    @Volatile var crosshairSpreadPx = 14f
    @Volatile var hitmarkerTimer = 0f
    @Volatile var hitmarkerHeadshot = false
    @Volatile var damageFlash = 0f
    @Volatile var lowHpFraction = 1f
    @Volatile var isSniperScoped = false
    @Volatile var isAds = false
    @Volatile var outsideZone = false
    @Volatile var tags: List<ScreenTag> = emptyList()
    @Volatile var grenadeWarnings: List<ScreenWarning> = emptyList()
    @Volatile var cameraTargets: List<CameraTargetBox> = emptyList()
    @Volatile var floatingDamages: List<FloatingDamageText> = emptyList()

    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeWidth = 3f
        strokeCap = Paint.Cap.ROUND
    }
    private val crossShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xAA000000.toInt()
        strokeWidth = 5.5f
        strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00E5FF.toInt() }
    private val hitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeWidth = 4.5f
        strokeCap = Paint.Cap.ROUND
    }
    private val scopeDarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xEE05080F.toInt() }
    private val scopeRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF00E5FF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
    }
    private val scopeLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCC000000.toInt()
        strokeWidth = 2.5f
    }
    private val tagBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xBB0B1220.toInt() }
    private val tagTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 24f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val hpBarBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xAA1E293B.toInt() }
    private val hpBarFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00E676.toInt() }
    private val hpBarLow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF3B30.toInt() }
    private val warnBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xDDFF3B30.toInt() }
    private val warnText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 22f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val lockBracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND
    }
    private val lockHeadLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x99FFB300.toInt()
        strokeWidth = 2f
    }
    private val lockFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x22FF3B30
    }
    private val dmgTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 36f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setShadowLayer(4f, 2f, 2f, Color.BLACK)
    }
    private val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var lastW = 0
    private var lastH = 0

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w * 0.5f
        val cy = h * 0.5f

        if (width != lastW || height != lastH) {
            lastW = width; lastH = height
        }

        // Low-HP / Damage / Outside-Zone edge vignette
        val dangerAlpha = when {
            damageFlash > 0.05f -> (damageFlash * 165f).toInt().coerceIn(0, 175)
            outsideZone -> 95
            lowHpFraction < 0.35f -> ((0.35f - lowHpFraction) / 0.35f * 120f).toInt()
            else -> 0
        }
        if (dangerAlpha > 0) {
            val col = if (outsideZone && damageFlash <= 0.05f) {
                Color.argb(dangerAlpha, 0, 195, 255)
            } else {
                Color.argb(dangerAlpha, 255, 30, 30)
            }
            vignettePaint.shader = RadialGradient(
                cx, cy, min(w, h) * 0.85f,
                intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, col),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, vignettePaint)
        }

        // Floating enemy nameplates + health bars
        for (t in tags) {
            if (!t.visible) continue
            val tx = t.screenX
            val ty = t.screenY - 12f
            if (tx < -40f || tx > w + 40f || ty < -40f || ty > h + 40f) continue
            val barW = 92f
            val barH = 10f
            canvas.drawRoundRect(tx - barW * 0.5f - 6f, ty - 34f, tx + barW * 0.5f + 6f, ty + 6f, 6f, 6f, tagBgPaint)
            tagTextPaint.color = if (t.firing) 0xFFFFB300.toInt() else Color.WHITE
            canvas.drawText("${t.name} ${t.distanceM.toInt()}m", tx, ty - 14f, tagTextPaint)
            canvas.drawRect(tx - barW * 0.5f, ty - 8f, tx + barW * 0.5f, ty - 8f + barH, hpBarBg)
            val fillPaint = if (t.hpFraction < 0.35f) hpBarLow else hpBarFill
            canvas.drawRect(
                tx - barW * 0.5f,
                ty - 8f,
                tx - barW * 0.5f + barW * t.hpFraction,
                ty - 8f + barH,
                fillPaint
            )
        }

        // Live grenade warning markers
        for (g in grenadeWarnings) {
            canvas.drawCircle(g.screenX, g.screenY, 26f, warnBg)
            canvas.drawText("FRAG", g.screenX, g.screenY - 2f, warnText)
            canvas.drawText("${g.distanceM.toInt()}m", g.screenX, g.screenY + 18f, warnText)
        }

        // AWM Sniper Scope overlay
        if (isSniperScoped) {
            val sr = min(w, h) * 0.42f
            val ringLeft = cx - sr
            val ringRight = cx + sr
            val ringTop = cy - sr
            val ringBottom = cy + sr
            // Mask outer bars cleanly
            canvas.drawRect(0f, 0f, ringLeft, h, scopeDarkPaint)
            canvas.drawRect(ringRight, 0f, w, h, scopeDarkPaint)
            canvas.drawRect(ringLeft, 0f, ringRight, ringTop, scopeDarkPaint)
            canvas.drawRect(ringLeft, ringBottom, ringRight, h, scopeDarkPaint)
            canvas.drawCircle(cx, cy, sr, scopeRingPaint)
            canvas.drawLine(ringLeft, cy, ringRight, cy, scopeLinePaint)
            canvas.drawLine(cx, ringTop, cx, ringBottom, scopeLinePaint)
            // Mildot ticks
            for (i in -3..3) {
                if (i == 0) continue
                val off = i * (sr * 0.22f)
                canvas.drawLine(cx + off, cy - 8f, cx + off, cy + 8f, scopeLinePaint)
                canvas.drawLine(cx - 8f, cy + off, cx + 8f, cy + off, scopeLinePaint)
            }
            canvas.drawCircle(cx, cy, 4f, dotPaint)
        } else {
            // Dynamic tactical crosshair
            val g = if (isAds) 7f else crosshairSpreadPx.coerceIn(9f, 36f)
            val len = if (isAds) 12f else 15f
            drawCrossLine(canvas, cx - g - len, cy, cx - g, cy)
            drawCrossLine(canvas, cx + g, cy, cx + g + len, cy)
            drawCrossLine(canvas, cx, cy - g - len, cx, cy - g)
            drawCrossLine(canvas, cx, cy + g, cx, cy + g + len)
            canvas.drawCircle(cx, cy, 3.2f, dotPaint)
        }

        // Live Camera AR Target Lock Boxes (real players detected in the rear camera!)
        var anyLocked = false
        for (ct in cameraTargets) {
            val l = ct.normLeft * w
            val t = ct.normTop * h
            val r = ct.normRight * w
            val b = ct.normBottom * h
            val bw = r - l
            val bh = b - t
            val corner = min(bw, bh) * 0.24f

            if (ct.lockedOnCrosshair) {
                anyLocked = true
                lockBracketPaint.color = if (ct.isHeadZoneInCrosshair) 0xFFFFB300.toInt() else 0xFFFF3B30.toInt()
                canvas.drawRect(l, t, r, b, lockFillPaint)
            } else {
                lockBracketPaint.color = ct.skinArgb
            }

            // 4 crisp tactical corner brackets
            canvas.drawLine(l, t, l + corner, t, lockBracketPaint)
            canvas.drawLine(l, t, l, t + corner, lockBracketPaint)
            canvas.drawLine(r, t, r - corner, t, lockBracketPaint)
            canvas.drawLine(r, t, r, t + corner, lockBracketPaint)
            canvas.drawLine(l, b, l + corner, b, lockBracketPaint)
            canvas.drawLine(l, b, l, b - corner, lockBracketPaint)
            canvas.drawLine(r, b, r - corner, b, lockBracketPaint)
            canvas.drawLine(r, b, r, b - corner, lockBracketPaint)

            // Headshot zone indicator line (upper 32% of box)
            val headY = t + bh * 0.32f
            canvas.drawLine(l + 8f, headY, r - 8f, headY, lockHeadLinePaint)

            // Player label + live HP bar above lock box
            val midX = (l + r) * 0.5f
            val labelText = if (ct.lockedOnCrosshair) {
                if (ct.isHeadZoneInCrosshair) "HEAD LOCK • ${ct.label}" else "LOCKED • ${ct.label} ${ct.distanceM.toInt()}m"
            } else {
                "${ct.label} • ${ct.distanceM.toInt()}m"
            }
            val barW = bw.coerceIn(96f, 200f)
            val badgeTop = (t - 44f).coerceAtLeast(10f)
            canvas.drawRoundRect(midX - barW * 0.5f - 8f, badgeTop, midX + barW * 0.5f + 8f, badgeTop + 38f, 6f, 6f, tagBgPaint)
            tagTextPaint.color = if (ct.lockedOnCrosshair) 0xFFFFB300.toInt() else Color.WHITE
            canvas.drawText(labelText, midX, badgeTop + 20f, tagTextPaint)
            canvas.drawRect(midX - barW * 0.5f, badgeTop + 25f, midX + barW * 0.5f, badgeTop + 33f, hpBarBg)
            val fillP = if (ct.hpFraction < 0.35f) hpBarLow else hpBarFill
            canvas.drawRect(midX - barW * 0.5f, badgeTop + 25f, midX - barW * 0.5f + barW * ct.hpFraction, badgeTop + 33f, fillP)
        }

        // Crosshair turns crimson when locked onto a real player in camera
        dotPaint.color = if (anyLocked) 0xFFFF3B30.toInt() else 0xFF00E5FF.toInt()

        // Hitmarker X (white body / gold headshot)
        if (hitmarkerTimer > 0f) {
            hitPaint.color = if (hitmarkerHeadshot) 0xFFFFB300.toInt() else Color.WHITE
            hitPaint.alpha = (hitmarkerTimer * 255f).toInt().coerceIn(0, 255)
            val d1 = 9f
            val d2 = 22f
            canvas.drawLine(cx - d2, cy - d2, cx - d1, cy - d1, hitPaint)
            canvas.drawLine(cx + d2, cy - d2, cx + d1, cy - d1, hitPaint)
            canvas.drawLine(cx - d2, cy + d2, cx - d1, cy + d1, hitPaint)
            canvas.drawLine(cx + d2, cy + d2, cx + d1, cy + d1, hitPaint)
        }

        // Floating damage popups ("-22", "HEADSHOT -40!")
        for (fd in floatingDamages) {
            val p = (fd.age / fd.duration).coerceIn(0f, 1f)
            dmgTextPaint.color = fd.colorArgb
            dmgTextPaint.alpha = ((1f - p) * 255f).toInt().coerceIn(0, 255)
            canvas.drawText(fd.text, cx + 48f, cy - 36f - p * 54f, dmgTextPaint)
        }
    }

    private fun drawCrossLine(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float) {
        canvas.drawLine(x1, y1, x2, y2, crossShadow)
        canvas.drawLine(x1, y1, x2, y2, crossPaint)
    }
}
