package dev.iris.stab

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Lightweight unit quaternion and 3x3 homography math for real-time 3D gyro stabilization.
 */
data class Quat(val w: Float = 1f, val x: Float = 0f, val y: Float = 0f, val z: Float = 0f) {

    fun normalized(): Quat {
        val n = sqrt(w * w + x * x + y * y + z * z)
        return if (n > 1e-8f) Quat(w / n, x / n, y / n, z / n) else IDENTITY
    }

    fun conjugate(): Quat = Quat(w, -x, -y, -z)

    operator fun times(o: Quat): Quat = Quat(
        w * o.w - x * o.x - y * o.y - z * o.z,
        w * o.x + x * o.w + y * o.z - z * o.y,
        w * o.y - x * o.z + y * o.w + z * o.x,
        w * o.z + x * o.y - y * o.x + z * o.w,
    )

    fun dot(o: Quat): Float = w * o.w + x * o.x + y * o.y + z * o.z

    fun angleRad(): Float = 2f * acos(abs(w).coerceIn(0f, 1f))

    fun slerp(to: Quat, t: Float): Quat {
        val tc = t.coerceIn(0f, 1f)
        var bw = to.w
        var bx = to.x
        var by = to.y
        var bz = to.z
        var d = w * bw + x * bx + y * by + z * bz
        if (d < 0f) {
            d = -d; bw = -bw; bx = -bx; by = -by; bz = -bz
        }
        if (d > 0.9995f) {
            return Quat(
                w + (bw - w) * tc,
                x + (bx - x) * tc,
                y + (by - y) * tc,
                z + (bz - z) * tc,
            ).normalized()
        }
        val theta = acos(d.coerceIn(-1f, 1f))
        val sinT = sin(theta)
        val wa = sin((1f - tc) * theta) / sinT
        val wb = sin(tc * theta) / sinT
        return Quat(
            w * wa + bw * wb,
            x * wa + bx * wb,
            y * wa + by * wb,
            z * wa + bz * wb,
        ).normalized()
    }

    fun toRotMat3(out: FloatArray, offset: Int = 0) {
        val xx = x * x; val yy = y * y; val zz = z * z
        val xy = x * y; val xz = x * z; val yz = y * z
        val wx = w * x; val wy = w * y; val wz = w * z
        out[offset + 0] = 1f - 2f * (yy + zz)
        out[offset + 1] = 2f * (xy - wz)
        out[offset + 2] = 2f * (xz + wy)
        out[offset + 3] = 2f * (xy + wz)
        out[offset + 4] = 1f - 2f * (xx + zz)
        out[offset + 5] = 2f * (yz - wx)
        out[offset + 6] = 2f * (xz - wy)
        out[offset + 7] = 2f * (yz + wx)
        out[offset + 8] = 1f - 2f * (xx + yy)
    }

    companion object {
        val IDENTITY = Quat(1f, 0f, 0f, 0f)

        fun fromOmegaDt(wx: Float, wy: Float, wz: Float, dtSec: Float): Quat {
            val mag = sqrt(wx * wx + wy * wy + wz * wz)
            val angle = mag * dtSec
            if (angle < 1e-7f) return IDENTITY
            val half = angle * 0.5f
            val s = sin(half) / mag
            return Quat(cos(half), wx * s, wy * s, wz * s).normalized()
        }

        fun fromAxisAngle(ax: Float, ay: Float, az: Float, angleRad: Float): Quat {
            val half = angleRad * 0.5f
            val s = sin(half)
            return Quat(cos(half), ax * s, ay * s, az * s).normalized()
        }

        /**
         * Maps Android device angular velocity (rad/s) into camera sensor optical coordinates.
         */
        fun mapImuToSensor(wx: Float, wy: Float, wz: Float, sensorOrientDeg: Int, out: FloatArray) {
            when ((sensorOrientDeg % 360 + 360) % 360) {
                90 -> { out[0] = -wy; out[1] = -wx; out[2] = -wz }
                270 -> { out[0] = wy; out[1] = wx; out[2] = -wz }
                180 -> { out[0] = -wx; out[1] = wy; out[2] = -wz }
                else -> { out[0] = wx; out[1] = -wy; out[2] = -wz }
            }
        }
    }
}

object Mat3 {
    fun mul(a: FloatArray, b: FloatArray, dst: FloatArray, dstOff: Int = 0) {
        val a00 = a[0]; val a01 = a[1]; val a02 = a[2]
        val a10 = a[3]; val a11 = a[4]; val a12 = a[5]
        val a20 = a[6]; val a21 = a[7]; val a22 = a[8]
        val b00 = b[0]; val b01 = b[1]; val b02 = b[2]
        val b10 = b[3]; val b11 = b[4]; val b12 = b[5]
        val b20 = b[6]; val b21 = b[7]; val b22 = b[8]
        dst[dstOff + 0] = a00 * b00 + a01 * b10 + a02 * b20
        dst[dstOff + 1] = a00 * b01 + a01 * b11 + a02 * b21
        dst[dstOff + 2] = a00 * b02 + a01 * b12 + a02 * b22
        dst[dstOff + 3] = a10 * b00 + a11 * b10 + a12 * b20
        dst[dstOff + 4] = a10 * b01 + a11 * b11 + a12 * b21
        dst[dstOff + 5] = a10 * b02 + a11 * b12 + a12 * b22
        dst[dstOff + 6] = a20 * b00 + a21 * b10 + a22 * b20
        dst[dstOff + 7] = a20 * b01 + a21 * b11 + a22 * b21
        dst[dstOff + 8] = a20 * b02 + a21 * b12 + a22 * b22
    }

    fun toGlColumnMajor(rowMaj: FloatArray, dst: FloatArray, dstOff: Int = 0) {
        dst[dstOff + 0] = rowMaj[0]; dst[dstOff + 1] = rowMaj[3]; dst[dstOff + 2] = rowMaj[6]
        dst[dstOff + 3] = rowMaj[1]; dst[dstOff + 4] = rowMaj[4]; dst[dstOff + 5] = rowMaj[7]
        dst[dstOff + 6] = rowMaj[2]; dst[dstOff + 7] = rowMaj[5]; dst[dstOff + 8] = rowMaj[8]
    }

    fun buildUvHomography(
        rotRowMaj: FloatArray,
        fxNorm: Float,
        fyNorm: Float,
        cxNorm: Float,
        cyNorm: Float,
        stabCrop: Float,
        dstGlColMaj: FloatArray,
        dstOff: Int = 0,
    ) {
        val invC = 1f / stabCrop.coerceAtLeast(1f)
        val fx = fxNorm.coerceAtLeast(0.15f)
        val fy = fyNorm.coerceAtLeast(0.15f)
        val invFx = invC / fx
        val invFy = invC / fy
        val r = rotRowMaj

        val m00 = (fx * r[0] + cxNorm * r[6]) * invFx
        val m01 = (fx * r[1] + cxNorm * r[7]) * invFy
        val m02 = (fx * r[2] + cxNorm * r[8]) - m00 * (cxNorm * stabCrop) - m01 * (cyNorm * stabCrop)
        val m10 = (fy * r[3] + cyNorm * r[6]) * invFx
        val m11 = (fy * r[4] + cyNorm * r[7]) * invFy
        val m12 = (fy * r[5] + cyNorm * r[8]) - m10 * (cxNorm * stabCrop) - m11 * (cyNorm * stabCrop)
        val m20 = r[6] * invFx
        val m21 = r[7] * invFy
        val m22 = r[8] - m20 * (cxNorm * stabCrop) - m21 * (cyNorm * stabCrop)

        dstGlColMaj[dstOff + 0] = m00; dstGlColMaj[dstOff + 1] = m10; dstGlColMaj[dstOff + 2] = m20
        dstGlColMaj[dstOff + 3] = m01; dstGlColMaj[dstOff + 4] = m11; dstGlColMaj[dstOff + 5] = m21
        dstGlColMaj[dstOff + 6] = m02; dstGlColMaj[dstOff + 7] = m12; dstGlColMaj[dstOff + 8] = m22
    }

    fun projectInside(glMat: FloatArray, off: Int, u: Float, v: Float, minM: Float, maxM: Float): Boolean {
        val x = glMat[off + 0] * u + glMat[off + 3] * v + glMat[off + 6]
        val y = glMat[off + 1] * u + glMat[off + 4] * v + glMat[off + 7]
        val w = glMat[off + 2] * u + glMat[off + 5] * v + glMat[off + 8]
        if (w <= 1e-4f) return false
        val pu = x / w
        val pv = y / w
        return pu in minM..maxM && pv in minM..maxM
    }
}
