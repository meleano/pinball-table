package com.example.pinballtable

import android.opengl.GLES20
import java.nio.IntBuffer

/**
 * Compiles a single shader stage (vertex or fragment) from GLSL source.
 * Throws RuntimeException on compile failure (fail-fast).
 */
object GLShader {
    fun compile(type: Int, source: String): Int {
        val id = GLES20.glCreateShader(type)
        GLES20.glShaderSource(id, source)
        GLES20.glCompileShader(id)
        val out = IntBuffer.allocate(1)
        GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, out)
        if (out.get() == 0) {
            val log = GLES20.glGetShaderInfoLog(id)
            GLES20.glDeleteShader(id)
            throw RuntimeException("GLES2 shader compile failed: " + log)
        }
        return id
    }

    fun compileProgram(vsSource: String, fsSource: String): Int {
        val vs = compile(GLES20.GL_VERTEX_SHADER, vsSource)
        val fs = compile(GLES20.GL_FRAGMENT_SHADER, fsSource)
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glLinkProgram(prog)
        val out = IntBuffer.allocate(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, out)
        if (out.get() == 0) {
            val log = GLES20.glGetProgramInfoLog(prog)
            GLES20.glDeleteProgram(prog)
            throw RuntimeException("GLES2 program link failed: " + log)
        }
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        return prog
    }
}

/** RAII wrapper around a linked GLES2 program. */
class Program(private val id: Int) {
    fun use() { GLES20.glUseProgram(id) }
    fun setMat4(name: String, m: FloatArray) {
        val loc = GLES20.glGetUniformLocation(id, name)
        if (loc >= 0) GLES20.glUniformMatrix4fv(loc, 1, false, m, 0)
    }
    fun setFloat(name: String, v: Float) {
        val loc = GLES20.glGetUniformLocation(id, name)
        if (loc >= 0) GLES20.glUniform1f(loc, v)
    }
    fun setInt(name: String, v: Int) {
        val loc = GLES20.glGetUniformLocation(id, name)
        if (loc >= 0) GLES20.glUniform1i(loc, v)
    }
    fun setVec3(name: String, x: Float, y: Float, z: Float) {
        val loc = GLES20.glGetUniformLocation(id, name)
        if (loc >= 0) GLES20.glUniform3f(loc, x, y, z)
    }
    fun delete() { GLES20.glDeleteProgram(id) }
    val handle: Int get() = id
}
