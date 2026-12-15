package com.example.engine3d

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class SimpleMesh(
    val positions: FloatArray,
    val normals: FloatArray,
    val indices: IntArray
) {
    var vao = 0
    var vbo = 0
    var ibo = 0
    var uploadedGeneration = 0

    fun ensureUploaded(generation: Int = 1) {
        if (vao != 0 && uploadedGeneration == generation) return
        uploadedGeneration = generation
        val ids = IntArray(3)
        GLES30.glGenVertexArrays(1, ids, 0)
        GLES30.glGenBuffers(2, ids, 1)
        vao = ids[0]; vbo = ids[1]; ibo = ids[2]

        val vCount = positions.size / 3
        val stride = 16 // pos(3)+norm(3)+uv(2)+col(4)+joints(4) => packed cleanly, wait: use standard pos+norm+default attrs
        val packed = FloatArray(vCount * 16)
        for (i in 0 until vCount) {
            val base = i * 16
            packed[base + 0] = positions[i * 3 + 0]
            packed[base + 1] = positions[i * 3 + 1]
            packed[base + 2] = positions[i * 3 + 2]
            packed[base + 3] = normals[i * 3 + 0]
            packed[base + 4] = normals[i * 3 + 1]
            packed[base + 5] = normals[i * 3 + 2]
            packed[base + 6] = 0f; packed[base + 7] = 0f
            packed[base + 8] = 1f; packed[base + 9] = 1f; packed[base + 10] = 1f; packed[base + 11] = 1f
            packed[base + 12] = 0f; packed[base + 13] = 0f; packed[base + 14] = 0f; packed[base + 15] = 0f
        }
        val fb: FloatBuffer = ByteBuffer.allocateDirect(packed.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        fb.put(packed).position(0)
        val ib: IntBuffer = ByteBuffer.allocateDirect(indices.size * 4).order(ByteOrder.nativeOrder()).asIntBuffer()
        ib.put(indices).position(0)

        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, packed.size * 4, fb, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, indices.size * 4, ib, GLES30.GL_STATIC_DRAW)

        val bStride = stride * 4
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, bStride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, bStride, 12)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, bStride, 24)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 4, GLES30.GL_FLOAT, false, bStride, 32)
        GLES30.glEnableVertexAttribArray(4)
        GLES30.glVertexAttribPointer(4, 4, GLES30.GL_FLOAT, false, bStride, 48)
        GLES30.glDisableVertexAttribArray(5)
        GLES30.glVertexAttrib4f(5, 0f, 0f, 0f, 0f)
        GLES30.glBindVertexArray(0)
    }

    fun draw(generation: Int = 1) {
        ensureUploaded(generation)
        GLES30.glBindVertexArray(vao)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, indices.size, GLES30.GL_UNSIGNED_INT, 0)
        GLES30.glBindVertexArray(0)
    }
}

object PrimitiveFactory {
    fun createBox(w: Float = 1f, h: Float = 1f, d: Float = 1f): SimpleMesh {
        val hw = w * 0.5f; val hh = h * 0.5f; val hd = d * 0.5f
        val pos = floatArrayOf(
            // front +z
            -hw, -hh, hd, hw, -hh, hd, hw, hh, hd, -hw, hh, hd,
            // back -z
            hw, -hh, -hd, -hw, -hh, -hd, -hw, hh, -hd, hw, hh, -hd,
            // top +y
            -hw, hh, hd, hw, hh, hd, hw, hh, -hd, -hw, hh, -hd,
            // bottom -y
            -hw, -hh, -hd, hw, -hh, -hd, hw, -hh, hd, -hw, -hh, hd,
            // right +x
            hw, -hh, hd, hw, -hh, -hd, hw, hh, -hd, hw, hh, hd,
            // left -x
            -hw, -hh, -hd, -hw, -hh, hd, -hw, hh, hd, -hw, hh, -hd
        )
        val norm = floatArrayOf(
            0f,0f,1f, 0f,0f,1f, 0f,0f,1f, 0f,0f,1f,
            0f,0f,-1f, 0f,0f,-1f, 0f,0f,-1f, 0f,0f,-1f,
            0f,1f,0f, 0f,1f,0f, 0f,1f,0f, 0f,1f,0f,
            0f,-1f,0f, 0f,-1f,0f, 0f,-1f,0f, 0f,-1f,0f,
            1f,0f,0f, 1f,0f,0f, 1f,0f,0f, 1f,0f,0f,
            -1f,0f,0f, -1f,0f,0f, -1f,0f,0f, -1f,0f,0f
        )
        val idx = IntArray(36)
        for (f in 0 until 6) {
            val v = f * 4
            val o = f * 6
            idx[o] = v; idx[o + 1] = v + 1; idx[o + 2] = v + 2
            idx[o + 3] = v; idx[o + 4] = v + 2; idx[o + 5] = v + 3
        }
        return SimpleMesh(pos, norm, idx)
    }

    fun createCylinder(rTop: Float, rBot: Float, h: Float, segs: Int = 24, openEnded: Boolean = true): SimpleMesh {
        val pos = ArrayList<Float>()
        val norm = ArrayList<Float>()
        val idx = ArrayList<Int>()
        val hh = h * 0.5f
        for (i in 0..segs) {
            val a = (i.toFloat() / segs) * 2f * PI.toFloat()
            val ca = cos(a); val sa = sin(a)
            pos.add(ca * rTop); pos.add(hh); pos.add(sa * rTop)
            norm.add(ca); norm.add(0f); norm.add(sa)
            pos.add(ca * rBot); pos.add(-hh); pos.add(sa * rBot)
            norm.add(ca); norm.add(0f); norm.add(sa)
        }
        for (i in 0 until segs) {
            val b = i * 2
            idx.add(b); idx.add(b + 1); idx.add(b + 2)
            idx.add(b + 2); idx.add(b + 1); idx.add(b + 3)
        }
        if (!openEnded) {
            val topCenter = pos.size / 3
            pos.add(0f); pos.add(hh); pos.add(0f); norm.add(0f); norm.add(1f); norm.add(0f)
            val topStart = pos.size / 3
            for (i in 0..segs) {
                val a = (i.toFloat() / segs) * 2f * PI.toFloat()
                pos.add(cos(a) * rTop); pos.add(hh); pos.add(sin(a) * rTop)
                norm.add(0f); norm.add(1f); norm.add(0f)
            }
            for (i in 0 until segs) {
                idx.add(topCenter); idx.add(topStart + i); idx.add(topStart + i + 1)
            }
        }
        return SimpleMesh(pos.toFloatArray(), norm.toFloatArray(), idx.toIntArray())
    }

    fun createRing(innerR: Float, outerR: Float, segs: Int = 28): SimpleMesh {
        val pos = ArrayList<Float>()
        val norm = ArrayList<Float>()
        val idx = ArrayList<Int>()
        for (i in 0..segs) {
            val a = (i.toFloat() / segs) * 2f * PI.toFloat()
            val ca = cos(a); val sa = sin(a)
            pos.add(ca * innerR); pos.add(0f); pos.add(sa * innerR)
            norm.add(0f); norm.add(1f); norm.add(0f)
            pos.add(ca * outerR); pos.add(0f); pos.add(sa * outerR)
            norm.add(0f); norm.add(1f); norm.add(0f)
        }
        for (i in 0 until segs) {
            val b = i * 2
            idx.add(b); idx.add(b + 1); idx.add(b + 2)
            idx.add(b + 2); idx.add(b + 1); idx.add(b + 3)
        }
        return SimpleMesh(pos.toFloatArray(), norm.toFloatArray(), idx.toIntArray())
    }

    fun createSphere(r: Float = 1f, stacks: Int = 10, slices: Int = 14): SimpleMesh {
        val pos = ArrayList<Float>()
        val norm = ArrayList<Float>()
        val idx = ArrayList<Int>()
        for (i in 0..stacks) {
            val phi = PI.toFloat() * i / stacks
            val y = cos(phi)
            val sinPhi = sin(phi)
            for (j in 0..slices) {
                val th = 2f * PI.toFloat() * j / slices
                val x = cos(th) * sinPhi
                val z = sin(th) * sinPhi
                pos.add(x * r); pos.add(y * r); pos.add(z * r)
                norm.add(x); norm.add(y); norm.add(z)
            }
        }
        val ring = slices + 1
        for (i in 0 until stacks) {
            for (j in 0 until slices) {
                val a = i * ring + j
                val b = (i + 1) * ring + j
                idx.add(a); idx.add(b); idx.add(a + 1)
                idx.add(a + 1); idx.add(b); idx.add(b + 1)
            }
        }
        return SimpleMesh(pos.toFloatArray(), norm.toFloatArray(), idx.toIntArray())
    }
}
