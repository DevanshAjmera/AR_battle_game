package com.arbattle.lansurvival.render

import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Interleaved vertex mesh: [x, y, z, nx, ny, nz, r, g, b] (9 floats per vertex).
 * Drawn with zero heap allocations per frame.
 */
class Mesh(data: FloatArray, val drawMode: Int = GLES20.GL_TRIANGLES) {
    val vertexCount: Int = data.size / FLOATS_PER_VERTEX
    private val buffer: FloatBuffer

    init {
        buffer = ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(data)
        buffer.position(0)
    }

    fun draw(shader: LitShaderProgram) {
        buffer.position(0)
        GLES20.glEnableVertexAttribArray(shader.aPosition)
        GLES20.glVertexAttribPointer(shader.aPosition, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES, buffer)

        buffer.position(3)
        GLES20.glEnableVertexAttribArray(shader.aNormal)
        GLES20.glVertexAttribPointer(shader.aNormal, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES, buffer)

        buffer.position(6)
        GLES20.glEnableVertexAttribArray(shader.aColor)
        GLES20.glVertexAttribPointer(shader.aColor, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES, buffer)

        GLES20.glDrawArrays(drawMode, 0, vertexCount)
    }

    companion object {
        const val FLOATS_PER_VERTEX = 9
        const val STRIDE_BYTES = FLOATS_PER_VERTEX * 4
    }
}

class MeshBuilder {
    private var data = FloatArray(1024)
    private var size = 0

    private fun ensureCapacity(extra: Int) {
        if (size + extra > data.size) {
            var newSize = data.size * 2
            while (newSize < size + extra) newSize *= 2
            data = data.copyOf(newSize)
        }
    }

    fun vert(
        x: Float, y: Float, z: Float,
        nx: Float, ny: Float, nz: Float,
        r: Float, g: Float, b: Float
    ) {
        ensureCapacity(9)
        data[size++] = x
        data[size++] = y
        data[size++] = z
        data[size++] = nx
        data[size++] = ny
        data[size++] = nz
        data[size++] = r
        data[size++] = g
        data[size++] = b
    }

    fun quad(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        x3: Float, y3: Float, z3: Float,
        nx: Float, ny: Float, nz: Float,
        r: Float, g: Float, b: Float
    ) {
        vert(x0, y0, z0, nx, ny, nz, r, g, b)
        vert(x1, y1, z1, nx, ny, nz, r, g, b)
        vert(x2, y2, z2, nx, ny, nz, r, g, b)
        vert(x0, y0, z0, nx, ny, nz, r, g, b)
        vert(x2, y2, z2, nx, ny, nz, r, g, b)
        vert(x3, y3, z3, nx, ny, nz, r, g, b)
    }

    fun addBox(
        cx: Float, cy: Float, cz: Float,
        hx: Float, hy: Float, hz: Float,
        r: Float, g: Float, b: Float,
        topBoost: Float = 1.08f
    ) {
        val x0 = cx - hx; val x1 = cx + hx
        val y0 = cy - hy; val y1 = cy + hy
        val z0 = cz - hz; val z1 = cz + hz

        val tr = (r * topBoost).coerceAtMost(1f)
        val tg = (g * topBoost).coerceAtMost(1f)
        val tb = (b * topBoost).coerceAtMost(1f)
        val br = r * 0.65f; val bg = g * 0.65f; val bb = b * 0.65f

        // Front (+Z)
        quad(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0f, 0f, 1f, r, g, b)
        // Back (-Z)
        quad(x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0f, 0f, -1f, r * 0.92f, g * 0.92f, b * 0.92f)
        // Right (+X)
        quad(x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1f, 0f, 0f, r * 0.95f, g * 0.95f, b * 0.95f)
        // Left (-X)
        quad(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1f, 0f, 0f, r * 0.88f, g * 0.88f, b * 0.88f)
        // Top (+Y)
        quad(x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0f, 1f, 0f, tr, tg, tb)
        // Bottom (-Y)
        quad(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0f, -1f, 0f, br, bg, bb)
    }

    fun addCylinder(
        cx: Float, cyBottom: Float, cz: Float,
        radiusBottom: Float, radiusTop: Float,
        height: Float, segments: Int,
        r: Float, g: Float, b: Float,
        capTop: Boolean = true
    ) {
        val y0 = cyBottom
        val y1 = cyBottom + height
        val step = (Math.PI * 2.0 / segments).toFloat()
        for (i in 0 until segments) {
            val a0 = i * step
            val a1 = (i + 1) * step
            val c0 = kotlin.math.cos(a0); val s0 = kotlin.math.sin(a0)
            val c1 = kotlin.math.cos(a1); val s1 = kotlin.math.sin(a1)
            val x0b = cx + c0 * radiusBottom; val z0b = cz + s0 * radiusBottom
            val x1b = cx + c1 * radiusBottom; val z1b = cz + s1 * radiusBottom
            val x0t = cx + c0 * radiusTop; val z0t = cz + s0 * radiusTop
            val x1t = cx + c1 * radiusTop; val z1t = cz + s1 * radiusTop
            val nx = (c0 + c1) * 0.5f
            val nz = (s0 + s1) * 0.5f
            quad(x0b, y0, z0b, x1b, y0, z1b, x1t, y1, z1t, x0t, y1, z0t, nx, 0.1f, nz, r, g, b)
            if (capTop) {
                vert(cx, y1, cz, 0f, 1f, 0f, (r * 1.08f).coerceAtMost(1f), (g * 1.08f).coerceAtMost(1f), (b * 1.08f).coerceAtMost(1f))
                vert(x0t, y1, z0t, 0f, 1f, 0f, r, g, b)
                vert(x1t, y1, z1t, 0f, 1f, 0f, r, g, b)
            }
        }
    }

    fun addLine(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        r: Float, g: Float, b: Float
    ) {
        vert(x0, y0, z0, 0f, 1f, 0f, r, g, b)
        vert(x1, y1, z1, 0f, 1f, 0f, r, g, b)
    }

    fun build(drawMode: Int = GLES20.GL_TRIANGLES): Mesh = Mesh(data.copyOf(size), drawMode)
}
