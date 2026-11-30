package com.example.pinballtable

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.PI as kotlinPI

/**
 * Compact, dependency-free 3D math for OpenGL ES 2.0.
 * Column-major 4x4 matrices stored as FloatArray(16); index i -> m[i*4+j] (column j).
 */

data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    operator fun div(s: Float) = Vec3(x / s, y / s, z / s)
    fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    fun len() = sqrt(x * x + y * y + z * z)
    fun normalized(): Vec3 {
        val l = len()
        return if (l > 1e-6f) Vec3(x / l, y / l, z / l) else Vec3(0f, 1f, 0f)
    }
    fun cross(o: Vec3) = Vec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x
    )
}

data class Vec4(val x: Float, val y: Float, val z: Float, val w: Float) {
    operator fun plus(o: Vec4) = Vec4(x + o.x, y + o.y, z + o.z, w + o.w)
    operator fun times(s: Float) = Vec4(x * s, y * s, z * s, w * s)
}

class Mat4(private val m: FloatArray) { // column-major
    init { require(m.size == 16) }

    operator fun get(r: Int, c: Int): Float {
        require(r in 0..3 && c in 0..3)
        return m[c * 4 + r]
    }
    operator fun set(r: Int, c: Int, v: Float) {
        require(r in 0..3 && c in 0..3)
        m[c * 4 + r] = v
    }

    fun identity() {
        m.fill(0f)
        m[0] = 1f; m[5] = 1f; m[10] = 1f; m[15] = 1f
    }

    fun copy(): FloatArray = m.copyOf()

    // --- column-major multiplication (this = this * o) ---
    fun mul(o: Mat4) {
        val a = m
        val b = o.m
        val r = FloatArray(16)
        for (col in 0..3) {
            for (row in 0..3) {
                var s = 0f
                for (k in 0..3) s += a[k * 4 + row] * b[col * 4 + k]
                r[col * 4 + row] = s
            }
        }
        System.arraycopy(r, 0, a, 0, 16)
    }

    /** Non-mutating multiplication: returns this * o (a new Mat4). */
    fun times(o: Mat4): Mat4 = Mat4(copy()).apply { mul(o) }

    fun transpose() {
        val t = FloatArray(16)
        for (i in 0..3) for (j in 0..3) t[i * 4 + j] = m[j * 4 + i]
        System.arraycopy(t, 0, m, 0, 16)
    }

    fun inverse() {
        val a = FloatArray(16)
        System.arraycopy(m, 0, a, 0, 16)
        val inv = FloatArray(16)
        for (i in 0..15) inv[i] = if (i % 5 == 0) 1f else 0f
        for (col in 0..3) {
            var pivot = col
            var maxAbs = abs(a[col * 4 + col])
            for (r in col + 1..3) {
                val v = abs(a[r * 4 + col])
                if (v > maxAbs) { maxAbs = v; pivot = r }
            }
            if (pivot != col) {
                for (j in 0..3) {
                    val ti = col * 4 + j
                    val pi = pivot * 4 + j
                    val t = a[ti]; a[ti] = a[pi]; a[pi] = t
                    val t2 = inv[ti]; inv[ti] = inv[pi]; inv[pi] = t2
                }
            }
            if (maxAbs < 1e-9f) return // singular
            val pv = 1f / a[col * 4 + col]
            for (j in 0..3) { a[col * 4 + j] *= pv; inv[col * 4 + j] *= pv }
            for (r in 0..3) {
                if (r == col) continue
                val factor = a[r * 4 + col]
                if (factor == 0f) continue
                for (j in 0..3) {
                    a[r * 4 + j] -= factor * a[col * 4 + j]
                    inv[r * 4 + j] -= factor * inv[col * 4 + j]
                }
            }
        }
        System.arraycopy(inv, 0, m, 0, 16)
    }

    // --- static builders ---
    companion object {
        fun identity() = Mat4(floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f
        ))

        fun perspective(fovY: Float, aspect: Float, near: Float, far: Float): Mat4 {
            val f = 1f / tan(fovY / 2f)
            val nf = 1f / (near - far)
            return Mat4(floatArrayOf(
                f / aspect, 0f, 0f, 0f,
                0f, f, 0f, 0f,
                0f, 0f, (far + near) * nf, -1f,
                0f, 0f, 2f * far * near * nf, 0f
            ))
        }

        fun lookAt(pos: Vec3, target: Vec3, up: Vec3): Mat4 {
            val f = target - pos
            val fLen = f.len()
            if (fLen < 1e-6f) return identity()
            val forward = f / fLen
            val right = forward.cross(up).normalized()
            val trueUp = right.cross(forward)
            return Mat4(floatArrayOf(
                right.x, trueUp.x, -forward.x, 0f,
                right.y, trueUp.y, -forward.y, 0f,
                right.z, trueUp.z, -forward.z, 0f,
                -(right.dot(pos)), -(trueUp.dot(pos)), forward.dot(pos), 1f
            ))
        }

        fun translate(v: Vec3): Mat4 {
            val m = floatArrayOf(
                1f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f,
                0f, 0f, 1f, 0f,
                v.x, v.y, v.z, 1f
            )
            return Mat4(m)
        }

        fun scale(s: Float): Mat4 = scale(s, s, s)

        fun scale(sx: Float, sy: Float, sz: Float): Mat4 {
            val m = floatArrayOf(
                sx, 0f, 0f, 0f,
                0f, sy, 0f, 0f,
                0f, 0f, sz, 0f,
                0f, 0f, 0f, 1f
            )
            return Mat4(m)
        }

        fun rotateX(angle: Float): Mat4 {
            val c = cos(angle)
            val s = sin(angle)
            val m = floatArrayOf(
                1f, 0f, 0f, 0f,
                0f, c, -s, 0f,
                0f, s, c, 0f,
                0f, 0f, 0f, 1f
            )
            return Mat4(m)
        }

        fun rotateY(angle: Float): Mat4 {
            val c = cos(angle)
            val s = sin(angle)
            val m = floatArrayOf(
                c, 0f, s, 0f,
                0f, 1f, 0f, 0f,
                -s, 0f, c, 0f,
                0f, 0f, 0f, 1f
            )
            return Mat4(m)
        }

        fun rotateZ(angle: Float): Mat4 {
            val c = cos(angle)
            val s = sin(angle)
            val m = floatArrayOf(
                c, -s, 0f, 0f,
                s, c, 0f, 0f,
                0f, 0f, 1f, 0f,
                0f, 0f, 0f, 1f
            )
            return Mat4(m)
        }
    }
}
