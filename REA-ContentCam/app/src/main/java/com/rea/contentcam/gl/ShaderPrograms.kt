package com.rea.contentcam.gl

import android.opengl.GLES11Ext
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * OpenGL ES 3.0 shaders for:
 * 1) Drawing CameraX OES external textures into the master 1:1 composition FBO
 *    with aspect-fill center cropping + optional rounded-rect PiP border.
 * 2) Blitting the composed master FBO texture twice into Portrait (9:16) and
 *    Landscape (16:9) encoder surfaces with independent horizontal/vertical crop offsets.
 */
object ShaderPrograms {

    const val FULLSCREEN_VERTEX = """
        #version 300 es
        layout(location = 0) in vec4 aPosition;
        layout(location = 1) in vec2 aTexCoord;
        uniform mat4 uTexMatrix;
        uniform mat4 uCropMatrix;
        out vec2 vTexCoord;
        out vec2 vQuadCoord;
        void main() {
            gl_Position = aPosition;
            vQuadCoord = aTexCoord;
            vec4 tc = uCropMatrix * vec4(aTexCoord, 0.0, 1.0);
            vTexCoord = (uTexMatrix * vec4(tc.xy, 0.0, 1.0)).xy;
        }
    """

    const val OES_FRAGMENT = """
        #version 300 es
        #extension GL_OES_EGL_image_external_essl3 : require
        precision mediump float;
        in vec2 vTexCoord;
        in vec2 vQuadCoord;
        uniform samplerExternalOES uTexture;
        uniform float uIsPip;
        uniform vec2 uPipSizePx;
        uniform float uCornerRadiusPx;
        out vec4 fragColor;

        float roundedBoxSdf(vec2 p, vec2 b, float r) {
            vec2 q = abs(p) - b + vec2(r);
            return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
        }

        void main() {
            vec4 sampleColor = texture(uTexture, vTexCoord);
            if (uIsPip > 0.5) {
                vec2 center = (vQuadCoord - 0.5) * uPipSizePx;
                float dist = roundedBoxSdf(center, uPipSizePx * 0.5 - vec2(2.0), uCornerRadiusPx);
                if (dist > 0.0) {
                    discard;
                }
                // Crisp 2px border on PiP inset
                if (dist > -3.0) {
                    fragColor = mix(sampleColor, vec4(1.0, 1.0, 1.0, 0.92), 0.85);
                    return;
                }
            }
            fragColor = sampleColor;
        }
    """

    const val TEXTURE_2D_FRAGMENT = """
        #version 300 es
        precision mediump float;
        in vec2 vTexCoord;
        uniform sampler2D uTexture;
        out vec4 fragColor;
        void main() {
            fragColor = texture(uTexture, vTexCoord);
        }
    """

    fun compileProgram(vertexSrc: String, fragmentSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertexSrc.trimIndent())
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentSrc.trimIndent())
        val program = GLES30.glCreateProgram()
        GLES30.glAttachShader(program, vs)
        GLES30.glAttachShader(program, fs)
        GLES30.glLinkProgram(program)
        val linkStatus = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] != GLES30.GL_TRUE) {
            val log = GLES30.glGetProgramInfoLog(program)
            GLES30.glDeleteProgram(program)
            throw RuntimeException("Program link error: $log")
        }
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        return program
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, src)
        GLES30.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            throw RuntimeException("Shader compile error: $log")
        }
        return shader
    }

    fun createExternalOesTexture(): Int {
        val textures = IntArray(1)
        GLES30.glGenTextures(1, textures, 0)
        val id = textures[0]
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, id)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        return id
    }

    fun createQuadBuffer(): FloatBuffer {
        // Interleaved: X, Y, U, V
        val quad = floatArrayOf(
            -1f, -1f, 0f, 0f,
             1f, -1f, 1f, 0f,
            -1f,  1f, 0f, 1f,
             1f,  1f, 1f, 1f
        )
        return ByteBuffer.allocateDirect(quad.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(quad)
                position(0)
            }
    }
}
