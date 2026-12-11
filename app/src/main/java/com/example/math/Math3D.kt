package com.example.math

import kotlin.math.*

data class Vec3(var x: Float = 0f, var y: Float = 0f, var z: Float = 0f) {
    fun set(x: Float, y: Float, z: Float): Vec3 {
        this.x = x; this.y = y; this.z = z; return this
    }
    fun copy(o: Vec3): Vec3 = set(o.x, o.y, o.z)
    fun clone(): Vec3 = Vec3(x, y, z)
    fun add(o: Vec3): Vec3 = set(x + o.x, y + o.y, z + o.z)
    fun addScaled(o: Vec3, s: Float): Vec3 = set(x + o.x * s, y + o.y * s, z + o.z * s)
    fun sub(o: Vec3): Vec3 = set(x - o.x, y - o.y, z - o.z)
    fun scale(s: Float): Vec3 = set(x * s, y * s, z * s)
    fun dot(o: Vec3): Float = x * o.x + y * o.y + z * o.z
    fun lenSq(): Float = x * x + y * y + z * z
    fun len(): Float = sqrt(lenSq())
    fun dist(o: Vec3): Float {
        val dx = x - o.x; val dy = y - o.y; val dz = z - o.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }
    fun distXZ(o: Vec3): Float = hypot(x - o.x, z - o.z)
    fun normalize(): Vec3 {
        val l = len()
        if (l > 1e-6f) scale(1f / l)
        return this
    }
    fun cross(a: Vec3, b: Vec3): Vec3 = set(
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x
    )
    fun lerp(o: Vec3, t: Float): Vec3 = set(
        x + (o.x - x) * t,
        y + (o.y - y) * t,
        z + (o.z - z) * t
    )
}

data class Quat(var x: Float = 0f, var y: Float = 0f, var z: Float = 0f, var w: Float = 1f) {
    fun set(x: Float, y: Float, z: Float, w: Float): Quat {
        this.x = x; this.y = y; this.z = z; this.w = w; return this
    }
    fun identity(): Quat = set(0f, 0f, 0f, 1f)
    fun copy(o: Quat): Quat = set(o.x, o.y, o.z, o.w)
    fun clone(): Quat = Quat(x, y, z, w)
    fun normalize(): Quat {
        val l = sqrt(x * x + y * y + z * z + w * w)
        if (l > 1e-6f) {
            val inv = 1f / l
            x *= inv; y *= inv; z *= inv; w *= inv
        } else {
            identity()
        }
        return this
    }
    fun setFromAxisAngle(ax: Float, ay: Float, az: Float, angle: Float): Quat {
        val half = angle * 0.5f
        val s = sin(half)
        return set(ax * s, ay * s, az * s, cos(half))
    }
    fun setFromEulerYXZ(pitch: Float, yaw: Float, roll: Float = 0f): Quat {
        val c1 = cos(pitch * 0.5f); val s1 = sin(pitch * 0.5f)
        val c2 = cos(yaw * 0.5f); val s2 = sin(yaw * 0.5f)
        val c3 = cos(roll * 0.5f); val s3 = sin(roll * 0.5f)
        return set(
            s1 * c2 * c3 + c1 * s2 * s3,
            c1 * s2 * c3 - s1 * c2 * s3,
            c1 * c2 * s3 - s1 * s2 * c3,
            c1 * c2 * c3 + s1 * s2 * s3
        )
    }
    fun mul(b: Quat): Quat {
        val qax = x; val qay = y; val qaz = z; val qaw = w
        val qbx = b.x; val qby = b.y; val qbz = b.z; val qbw = b.w
        return set(
            qax * qbw + qaw * qbx + qay * qbz - qaz * qby,
            qay * qbw + qaw * qby + qaz * qbx - qax * qbz,
            qaz * qbw + qaw * qbz + qax * qby - qay * qbx,
            qaw * qbw - qax * qbx - qay * qby - qaz * qbz
        )
    }
    fun invert(): Quat = set(-x, -y, -z, w).normalize()
    fun rotateVec(v: Vec3, out: Vec3 = Vec3()): Vec3 {
        val qx = x; val qy = y; val qz = z; val qw = w
        val ix = qw * v.x + qy * v.z - qz * v.y
        val iy = qw * v.y + qz * v.x - qx * v.z
        val iz = qw * v.z + qx * v.y - qy * v.x
        val iw = -qx * v.x - qy * v.y - qz * v.z
        return out.set(
            ix * qw + iw * -qx + iy * -qz - iz * -qy,
            iy * qw + iw * -qy + iz * -qx - ix * -qz,
            iz * qw + iw * -qz + ix * -qy - iy * -qx
        )
    }
    fun setFromUnitVectors(from: Vec3, to: Vec3): Quat {
        var r = from.dot(to) + 1f
        if (r < 1e-5f) {
            r = 0f
            if (abs(from.x) > abs(from.z)) {
                set(-from.y, from.x, 0f, r)
            } else {
                set(0f, -from.z, from.y, r)
            }
        } else {
            set(
                from.y * to.z - from.z * to.y,
                from.z * to.x - from.x * to.z,
                from.x * to.y - from.y * to.x,
                r
            )
        }
        return normalize()
    }
    companion object {
        fun slerp(a: Quat, b: Quat, t: Float, out: Quat = Quat()): Quat {
            var bx = b.x; var by = b.y; var bz = b.z; var bw = b.w
            var dot = a.x * bx + a.y * by + a.z * bz + a.w * bw
            if (dot < 0f) {
                dot = -dot; bx = -bx; by = -by; bz = -bz; bw = -bw
            }
            if (dot > 0.9995f) {
                return out.set(
                    a.x + (bx - a.x) * t,
                    a.y + (by - a.y) * t,
                    a.z + (bz - a.z) * t,
                    a.w + (bw - a.w) * t
                ).normalize()
            }
            val theta0 = acos(dot.coerceIn(-1f, 1f))
            val sinTheta0 = sin(theta0)
            val theta = theta0 * t
            val sinTheta = sin(theta)
            val s0 = cos(theta) - dot * sinTheta / sinTheta0
            val s1 = sinTheta / sinTheta0
            return out.set(
                s0 * a.x + s1 * bx,
                s0 * a.y + s1 * by,
                s0 * a.z + s1 * bz,
                s0 * a.w + s1 * bw
            )
        }
    }
}

object Mat4Util {
    fun identity(m: FloatArray, offset: Int = 0) {
        m[offset + 0] = 1f; m[offset + 1] = 0f; m[offset + 2] = 0f; m[offset + 3] = 0f
        m[offset + 4] = 0f; m[offset + 5] = 1f; m[offset + 6] = 0f; m[offset + 7] = 0f
        m[offset + 8] = 0f; m[offset + 9] = 0f; m[offset + 10] = 1f; m[offset + 11] = 0f
        m[offset + 12] = 0f; m[offset + 13] = 0f; m[offset + 14] = 0f; m[offset + 15] = 1f
    }

    fun composeTRS(
        tx: Float, ty: Float, tz: Float,
        qx: Float, qy: Float, qz: Float, qw: Float,
        sx: Float, sy: Float, sz: Float,
        out: FloatArray, offset: Int = 0
    ) {
        val x2 = qx + qx; val y2 = qy + qy; val z2 = qz + qz
        val xx = qx * x2; val xy = qx * y2; val xz = qx * z2
        val yy = qy * y2; val yz = qy * z2; val zz = qz * z2
        val wx = qw * x2; val wy = qw * y2; val wz = qw * z2
        out[offset + 0] = (1f - (yy + zz)) * sx
        out[offset + 1] = (xy + wz) * sx
        out[offset + 2] = (xz - wy) * sx
        out[offset + 3] = 0f
        out[offset + 4] = (xy - wz) * sy
        out[offset + 5] = (1f - (xx + zz)) * sy
        out[offset + 6] = (yz + wx) * sy
        out[offset + 7] = 0f
        out[offset + 8] = (xz + wy) * sz
        out[offset + 9] = (yz - wx) * sz
        out[offset + 10] = (1f - (xx + yy)) * sz
        out[offset + 11] = 0f
        out[offset + 12] = tx
        out[offset + 13] = ty
        out[offset + 14] = tz
        out[offset + 15] = 1f
    }

    fun mul(out: FloatArray, outOff: Int, a: FloatArray, aOff: Int, b: FloatArray, bOff: Int) {
        for (c in 0..3) {
            val b0 = b[bOff + c * 4 + 0]
            val b1 = b[bOff + c * 4 + 1]
            val b2 = b[bOff + c * 4 + 2]
            val b3 = b[bOff + c * 4 + 3]
            out[outOff + c * 4 + 0] = a[aOff + 0] * b0 + a[aOff + 4] * b1 + a[aOff + 8] * b2 + a[aOff + 12] * b3
            out[outOff + c * 4 + 1] = a[aOff + 1] * b0 + a[aOff + 5] * b1 + a[aOff + 9] * b2 + a[aOff + 13] * b3
            out[outOff + c * 4 + 2] = a[aOff + 2] * b0 + a[aOff + 6] * b1 + a[aOff + 10] * b2 + a[aOff + 14] * b3
            out[outOff + c * 4 + 3] = a[aOff + 3] * b0 + a[aOff + 7] * b1 + a[aOff + 11] * b2 + a[aOff + 15] * b3
        }
    }

    fun transformPoint(m: FloatArray, offset: Int, px: Float, py: Float, pz: Float, out: Vec3): Vec3 {
        out.set(
            m[offset + 0] * px + m[offset + 4] * py + m[offset + 8] * pz + m[offset + 12],
            m[offset + 1] * px + m[offset + 5] * py + m[offset + 9] * pz + m[offset + 13],
            m[offset + 2] * px + m[offset + 6] * py + m[offset + 10] * pz + m[offset + 14]
        )
        return out
    }

    fun perspective(fovDeg: Float, aspect: Float, near: Float, far: Float, out: FloatArray) {
        val f = 1f / tan(Math.toRadians(fovDeg.toDouble()).toFloat() * 0.5f)
        val nf = 1f / (near - far)
        out.fill(0f)
        out[0] = f / aspect.coerceAtLeast(0.1f)
        out[5] = f
        out[10] = (far + near) * nf
        out[11] = -1f
        out[14] = 2f * far * near * nf
    }

    fun lookAt(eyeX: Float, eyeY: Float, eyeZ: Float, cx: Float, cy: Float, cz: Float, upX: Float, upY: Float, upZ: Float, out: FloatArray) {
        var fx = cx - eyeX; var fy = cy - eyeY; var fz = cz - eyeZ
        val fl = sqrt(fx * fx + fy * fy + fz * fz).coerceAtLeast(1e-6f)
        fx /= fl; fy /= fl; fz /= fl
        var sx = fy * upZ - fz * upY
        var sy = fz * upX - fx * upZ
        var sz = fx * upY - fy * upX
        val sl = sqrt(sx * sx + sy * sy + sz * sz).coerceAtLeast(1e-6f)
        sx /= sl; sy /= sl; sz /= sl
        val ux = sy * fz - sz * fy
        val uy = sz * fx - sx * fz
        val uz = sx * fy - sy * fx
        out[0] = sx; out[1] = ux; out[2] = -fx; out[3] = 0f
        out[4] = sy; out[5] = uy; out[6] = -fy; out[7] = 0f
        out[8] = sz; out[9] = uz; out[10] = -fz; out[11] = 0f
        out[12] = -(sx * eyeX + sy * eyeY + sz * eyeZ)
        out[13] = -(ux * eyeX + uy * eyeY + uz * eyeZ)
        out[14] = (fx * eyeX + fy * eyeY + fz * eyeZ)
        out[15] = 1f
    }
}

fun wrapAngle(a: Float): Float {
    var r = (a + PI.toFloat()) % (2f * PI.toFloat())
    if (r < 0f) r += 2f * PI.toFloat()
    return r - PI.toFloat()
}

fun forwardDir(yaw: Float, pitch: Float = 0f, out: Vec3 = Vec3()): Vec3 {
    val cp = cos(pitch)
    return out.set(-sin(yaw) * cp, sin(pitch), -cos(yaw) * cp)
}

fun lerpF(a: Float, b: Float, t: Float): Float = a + (b - a) * t
fun clampF(v: Float, lo: Float, hi: Float): Float = max(lo, min(hi, v))
