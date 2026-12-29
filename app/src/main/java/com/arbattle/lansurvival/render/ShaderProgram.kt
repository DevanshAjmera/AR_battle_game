package com.arbattle.lansurvival.render

import android.opengl.GLES20

/**
 * Compact, fast OpenGL ES 2.0 lit shader program (directional sun + ambient + rim light + hit flash)
 * tuned for IMG PowerVR GE8320 (Redmi A2) — zero heavy branching or texture fetches required.
 */
class LitShaderProgram {
    val programId: Int
    val uMvpMatrix: Int
    val uModelMatrix: Int
    val uLightDir: Int
    val uTintColor: Int
    val uHitFlash: Int
    val uAlpha: Int
    val uUnlit: Int
    val aPosition: Int
    val aNormal: Int
    val aColor: Int

    init {
        val vertexSrc = """
            uniform mat4 uMvpMatrix;
            uniform mat4 uModelMatrix;
            attribute vec3 aPosition;
            attribute vec3 aNormal;
            attribute vec3 aColor;
            varying vec3 vNormal;
            varying vec3 vColor;
            varying float vHeight;
            void main() {
                gl_Position = uMvpMatrix * vec4(aPosition, 1.0);
                vNormal = (uModelMatrix * vec4(aNormal, 0.0)).xyz;
                vColor = aColor;
                vHeight = aPosition.y;
            }
        """.trimIndent()

        val fragmentSrc = """
            precision mediump float;
            uniform vec3 uLightDir;
            uniform vec3 uTintColor;
            uniform float uHitFlash;
            uniform float uAlpha;
            uniform float uUnlit;
            varying vec3 vNormal;
            varying vec3 vColor;
            varying float vHeight;
            void main() {
                vec3 base = vColor * uTintColor;
                if (uUnlit > 0.5) {
                    gl_FragColor = vec4(base, uAlpha);
                    return;
                }
                vec3 n = normalize(vNormal);
                float diff = max(dot(n, normalize(uLightDir)), 0.0);
                float hemi = clamp(n.y * 0.5 + 0.5, 0.0, 1.0);
                float ambient = mix(0.28, 0.52, hemi);
                vec3 lit = base * (ambient + diff * 0.62);
                // Crisp subtle tactical flash when hit
                lit = mix(lit, vec3(1.0, 0.35, 0.25), uHitFlash);
                gl_FragColor = vec4(lit, uAlpha);
            }
        """.trimIndent()

        val vs = compile(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val fs = compile(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        programId = GLES20.glCreateProgram().also {
            GLES20.glAttachShader(it, vs)
            GLES20.glAttachShader(it, fs)
            GLES20.glLinkProgram(it)
            val status = IntArray(1)
            GLES20.glGetProgramiv(it, GLES20.GL_LINK_STATUS, status, 0)
            if (status[0] == 0) {
                val log = GLES20.glGetProgramInfoLog(it)
                GLES20.glDeleteProgram(it)
                throw RuntimeException("Shader link error: $log")
            }
        }
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)

        uMvpMatrix = GLES20.glGetUniformLocation(programId, "uMvpMatrix")
        uModelMatrix = GLES20.glGetUniformLocation(programId, "uModelMatrix")
        uLightDir = GLES20.glGetUniformLocation(programId, "uLightDir")
        uTintColor = GLES20.glGetUniformLocation(programId, "uTintColor")
        uHitFlash = GLES20.glGetUniformLocation(programId, "uHitFlash")
        uAlpha = GLES20.glGetUniformLocation(programId, "uAlpha")
        uUnlit = GLES20.glGetUniformLocation(programId, "uUnlit")

        aPosition = GLES20.glGetAttribLocation(programId, "aPosition")
        aNormal = GLES20.glGetAttribLocation(programId, "aNormal")
        aColor = GLES20.glGetAttribLocation(programId, "aColor")
    }

    fun use() {
        GLES20.glUseProgram(programId)
    }

    private fun compile(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw RuntimeException("Shader compile error: $log")
        }
        return shader
    }
}
