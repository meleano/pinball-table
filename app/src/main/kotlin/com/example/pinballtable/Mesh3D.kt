package com.example.pinballtable

import android.opengl.GLES20
import java.nio.FloatBuffer

/**
 * An OpenGL ES 2.0 draw call: an interleaved [pos, normal, color] buffer and a program.
 * Reuses a single VAO if available, otherwise binds a VBO per draw.
 */
class Mesh3D {
    var vertices: FloatBuffer = java.nio.ByteBuffer.allocateDirect(0)
        .order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer()
    var vertexCount: Int = 0
        private set
    var program: Program? = null
        private set
    private var vbo = 0
    private var vboDirty = true

    fun setVertexBuffer(buf: FloatBuffer, count: Int) {
        vertices = buf
        vertexCount = count
        vboDirty = true
    }

    fun setProgram(p: Program) { program = p }

    fun draw() {
        val prog = program ?: return
        prog.use()
        if (vertices.capacity() == 0 || vertexCount <= 0) return

        // VBO is created once and only re-uploaded when vertex data changes.
        if (vbo == 0) {
            val buf = java.nio.IntBuffer.allocate(1)
            GLES20.glGenBuffers(1, buf)
            vbo = buf.get(0)
            vboDirty = true
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        if (vboDirty) {
            vertices.position(0)
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, vertices.capacity() * 4, vertices, GLES20.GL_STATIC_DRAW)
            vboDirty = false
        }

        val posLoc = GLES20.glGetAttribLocation(prog.handle, "a_Position")
        val nrmLoc = GLES20.glGetAttribLocation(prog.handle, "a_Normal")
        val colLoc = GLES20.glGetAttribLocation(prog.handle, "a_Color")
        if (posLoc >= 0) {
            GLES20.glEnableVertexAttribArray(posLoc)
            GLES20.glVertexAttribPointer(posLoc, 3, GLES20.GL_FLOAT, false, 9 * 4, 0)
        }
        val offset = 3 * 4
        if (nrmLoc >= 0) {
            GLES20.glEnableVertexAttribArray(nrmLoc)
            GLES20.glVertexAttribPointer(nrmLoc, 3, GLES20.GL_FLOAT, false, 9 * 4, offset)
        }
        val coloffset = 6 * 4
        if (colLoc >= 0) {
            GLES20.glEnableVertexAttribArray(colLoc)
            GLES20.glVertexAttribPointer(colLoc, 3, GLES20.GL_FLOAT, false, 9 * 4, coloffset)
        }

        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)

        if (posLoc >= 0) GLES20.glDisableVertexAttribArray(posLoc)
        if (nrmLoc >= 0) GLES20.glDisableVertexAttribArray(nrmLoc)
        if (colLoc >= 0) GLES20.glDisableVertexAttribArray(colLoc)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }
}
