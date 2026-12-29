package com.arbattle.lansurvival.ui.widgets

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import com.arbattle.lansurvival.core.ArenaMapData
import com.arbattle.lansurvival.core.GrenadeEntity
import com.arbattle.lansurvival.core.PlayerState
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Circular tactical Battle Royale minimap showing arena cover, shrinking safe zone,
 * target zone ring, player facing cone, enemy gunfire pings, and live grenades.
 */
class MinimapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var arena: ArenaMapData? = null
    private var localPlayerId = 0
    private var localX = 0f
    private var localZ = 0f
    private var localYaw = 0f
    private var zoneCenterX = 0f
    private var zoneCenterZ = 0f
    private var zoneRadius = 24f
    private var targetZoneRadius = 18f
    private var players: List<PlayerState> = emptyList()
    private var grenades: List<GrenadeEntity> = emptyList()

    private val clipPath = Path()
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xBB0B1220.toInt() }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCCFFB300.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
    }
    private val coverPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xAA475569.toInt() }
    private val zonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xEE00E5FF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val nextZonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x99FFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
    }
    private val selfPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00E676.toInt() }
    private val enemyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF3B30.toInt() }
    private val grenadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF9500.toInt() }
    private val conePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x4400E676 }
    private val conePath = Path()

    fun updateState(
        arena: ArenaMapData,
        localId: Int,
        x: Float, z: Float, yaw: Float,
        zcx: Float, zcz: Float, zr: Float, tzr: Float,
        players: List<PlayerState>,
        grenades: List<GrenadeEntity>
    ) {
        this.arena = arena
        this.localPlayerId = localId
        this.localX = x; this.localZ = z; this.localYaw = yaw
        this.zoneCenterX = zcx; this.zoneCenterZ = zcz
        this.zoneRadius = zr; this.targetZoneRadius = tzr
        this.players = players
        this.grenades = grenades
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w * 0.5f
        val cy = h * 0.5f
        val r = min(w, h) * 0.46f

        canvas.save()
        clipPath.reset()
        clipPath.addCircle(cx, cy, r, Path.Direction.CW)
        canvas.clipPath(clipPath)
        canvas.drawColor(bgPaint.color)

        val map = arena
        val scale = if (map != null) (r * 0.94f) / map.radius else 1f

        // Arena cover blocks
        if (map != null) {
            for (c in map.covers) {
                canvas.drawRect(
                    cx + c.minX * scale,
                    cy + c.minZ * scale,
                    cx + c.maxX * scale,
                    cy + c.maxZ * scale,
                    coverPaint
                )
            }
        }

        // Next safe zone & current zone wall
        canvas.drawCircle(cx + zoneCenterX * scale, cy + zoneCenterZ * scale, targetZoneRadius * scale, nextZonePaint)
        canvas.drawCircle(cx + zoneCenterX * scale, cy + zoneCenterZ * scale, zoneRadius * scale, zonePaint)

        // Live grenades
        for (g in grenades) {
            if (!g.active) continue
            canvas.drawCircle(cx + g.x * scale, cy + g.z * scale, 4f, grenadePaint)
        }

        // Enemies (always faintly visible if firing or close — classic BGMI/Free Fire awareness!)
        for (p in players) {
            if (!p.alive || p.id == localPlayerId) continue
            val dx = p.x - localX
            val dz = p.z - localZ
            val dist = kotlin.math.sqrt(dx * dx + dz * dz)
            if (p.firingFlag || dist < 16f) {
                val px = cx + p.x * scale
                val py = cy + p.z * scale
                canvas.drawCircle(px, py, if (p.firingFlag) 6.5f else 4.5f, enemyPaint)
            }
        }

        // Local player view cone + dot
        val sx = cx + localX * scale
        val sy = cy + localZ * scale
        val fwdX = -sin(localYaw)
        val fwdZ = -cos(localYaw)
        val leftX = -sin(localYaw + 0.55f)
        val leftZ = -cos(localYaw + 0.55f)
        val rightX = -sin(localYaw - 0.55f)
        val rightZ = -cos(localYaw - 0.55f)
        conePath.reset()
        conePath.moveTo(sx, sy)
        conePath.lineTo(sx + leftX * 22f, sy + leftZ * 22f)
        conePath.lineTo(sx + fwdX * 26f, sy + fwdZ * 26f)
        conePath.lineTo(sx + rightX * 22f, sy + rightZ * 22f)
        conePath.close()
        canvas.drawPath(conePath, conePaint)
        canvas.drawCircle(sx, sy, 5.5f, selfPaint)

        canvas.restore()
        canvas.drawCircle(cx, cy, r, borderPaint)
    }
}
