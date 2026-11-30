package com.example.pinballtable

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.cos

/**
 * Geometry builders producing interleaved [pos(3), normal(3), color(3)] float buffers.
 * Each generator emits a triangle list (no index buffers) so a single VBO + glDrawArrays works.
 */

object Geometry {

    fun sphere(radius: Float, slices: Int, stacks: Int): FloatBuffer {
        val nstack = stacks
        val nslice = slices
        val posList = arrayListOf<FloatArray>()
        val nrmList = arrayListOf<FloatArray>()
        for (i in 0..nstack) {
            val phi = i * PI / nstack
            val sinPhi = sin(phi)
            val cosPhi = cos(phi)
            for (j in 0..nslice) {
                val theta = j * 2f * PI / nslice
                val sinTheta = sin(theta)
                val cosTheta = cos(theta)
                val x = sinPhi * cosTheta * radius
                val y = cosPhi * radius
                val z = sinPhi * sinTheta * radius
                posList.add(floatArrayOf(x.toFloat(), y.toFloat(), z.toFloat()))
                nrmList.add(floatArrayOf((x / radius).toFloat(), (y / radius).toFloat(), (z / radius).toFloat()))
            }
        }
        val colList = arrayListOf<FloatArray>()
        for (i in 0 until (nstack + 1) * (nslice + 1)) colList.add(floatArrayOf(1f, 1f, 1f))
        var tlist = arrayListOf<Float>()
        for (i in 0 until nstack) {
            for (j in 0 until nslice) {
                val a = i * (nslice + 1) + j
                val b = a + 1
                val c = a + (nslice + 1)
                val d = c + 1
                addTriangle(tlist, posList, nrmList, colList, a, b, c)
                addTriangle(tlist, posList, nrmList, colList, b, d, c)
            }
        }
        return toBuffer(tlist)
    }

    fun box(w: Float, h: Float, d: Float): FloatBuffer {
        val corners = listOf(
            floatArrayOf(-w / 2, -h / 2, -d / 2), floatArrayOf(w / 2, -h / 2, -d / 2),
            floatArrayOf(w / 2, -h / 2, d / 2), floatArrayOf(-w / 2, -h / 2, d / 2),
            floatArrayOf(-w / 2, h / 2, -d / 2), floatArrayOf(w / 2, h / 2, -d / 2),
            floatArrayOf(w / 2, h / 2, d / 2), floatArrayOf(-w / 2, h / 2, d / 2)
        )
        val faces = listOf(
            intArrayOf(0, 1, 2, 3), intArrayOf(5, 4, 7, 6),
            intArrayOf(1, 5, 6, 2), intArrayOf(0, 4, 7, 3),
            intArrayOf(3, 2, 6, 7), intArrayOf(4, 0, 1, 5)
        )
        val normals = listOf(
            floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 0f, -1f),
            floatArrayOf(1f, 0f, 0f), floatArrayOf(-1f, 0f, 0f),
            floatArrayOf(0f, 1f, 0f), floatArrayOf(0f, -1f, 0f)
        )
        var tlist = arrayListOf<Float>()
        val colFace = listOf(
            floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 1f, 0f),
            floatArrayOf(0f, 0f, 1f), floatArrayOf(1f, 1f, 0f),
            floatArrayOf(1f, 0f, 1f), floatArrayOf(0f, 1f, 1f)
        )
        for (fi in faces.indices) {
            val im = faces[fi]
            val n = normals[fi]
            val c = colFace[fi]
            val a = im[0]; val b = im[1]; val cc = im[2]; val d = im[3]
            val nList = List(corners.size) { n }
            val cList = List(corners.size) { c }
            addTriangle(tlist, corners, nList, cList, a, b, cc)
            addTriangle(tlist, corners, nList, cList, b, d, cc)
        }
        return toBuffer(tlist)
    }

    private fun addTriangle(tlist: ArrayList<Float>, pos: List<FloatArray>, nrm: List<FloatArray>, col: List<FloatArray>, a: Int, b: Int, c: Int) {
        addVertex(tlist, pos, nrm, col, a)
        addVertex(tlist, pos, nrm, col, b)
        addVertex(tlist, pos, nrm, col, c)
    }

    private fun addVertex(tlist: ArrayList<Float>, pos: List<FloatArray>, nrm: List<FloatArray>, col: List<FloatArray>, idx: Int) {
        val p = pos[idx]; val n = nrm[idx]; val c = col[idx]
        tlist.add(p[0]); tlist.add(p[1]); tlist.add(p[2])
        tlist.add(n[0]); tlist.add(n[1]); tlist.add(n[2])
        tlist.add(c[0]); tlist.add(c[1]); tlist.add(c[2])
    }

    private fun toBuffer(tlist: List<Float>): FloatBuffer {
        val buf = ByteBuffer.allocateDirect(tlist.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val arr = tlist.toFloatArray()
        buf.put(arr)
        return buf.apply { position(0) }
    }
}
