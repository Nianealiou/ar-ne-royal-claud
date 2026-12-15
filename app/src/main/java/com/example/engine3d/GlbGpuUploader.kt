package com.example.engine3d

import android.graphics.BitmapFactory
import android.opengl.GLES30
import android.opengl.GLUtils
import com.example.data.LookConfig
import com.example.math.Mat4Util
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer

class GlbRendererHelper {
    var programId = 0
    var currentGeneration = 0
        private set
    private var uModelLoc = -1
    private var uViewProjLoc = -1
    private var uSkinnedLoc = -1
    private var uBonesLoc = -1
    private var uBaseColorLoc = -1
    private var uEmissiveLoc = -1
    private var uHasTexLoc = -1
    private var uTexLoc = -1
    private var uSunDirLoc = -1
    private var uSkyColorLoc = -1
    private var uGroundColorLoc = -1
    private var uCamPosLoc = -1
    private var uFogColorLoc = -1
    private var uFogNearLoc = -1
    private var uFogFarLoc = -1
    private var uUseFogLoc = -1
    private var uTimeLoc = -1
    private var uIsWaterLoc = -1

    private var uLookModeLoc = -1
    private var uLookSkinLoc = -1
    private var uLookHairLoc = -1
    private var uLookHeadLoc = -1
    private var uLookTopLoc = -1
    private var uLookBottomLoc = -1
    private var uLookShoesLoc = -1
    private var uUseSkinLoc = -1
    private var uUseHairLoc = -1
    private var uUseHeadLoc = -1
    private var uUseTopLoc = -1
    private var uUseBottomLoc = -1
    private var uUseShoesLoc = -1

    private val ident = FloatArray(16).also { Mat4Util.identity(it) }

    private data class DeferredWaterPrim(
        val mat: FloatArray,
        val prim: GlbPrimitive,
        val material: GlbMaterial
    )

    fun initProgram() {
        currentGeneration++
        programId = GlesShaders.compileProgram(GlesShaders.MESH_VERT, GlesShaders.MESH_FRAG)
        uModelLoc = GLES30.glGetUniformLocation(programId, "uModel")
        uViewProjLoc = GLES30.glGetUniformLocation(programId, "uViewProj")
        uSkinnedLoc = GLES30.glGetUniformLocation(programId, "uSkinned")
        uBonesLoc = GLES30.glGetUniformLocation(programId, "uBones")
        uBaseColorLoc = GLES30.glGetUniformLocation(programId, "uBaseColor")
        uEmissiveLoc = GLES30.glGetUniformLocation(programId, "uEmissive")
        uHasTexLoc = GLES30.glGetUniformLocation(programId, "uHasTex")
        uTexLoc = GLES30.glGetUniformLocation(programId, "uTex")
        uSunDirLoc = GLES30.glGetUniformLocation(programId, "uSunDir")
        uSkyColorLoc = GLES30.glGetUniformLocation(programId, "uSkyColor")
        uGroundColorLoc = GLES30.glGetUniformLocation(programId, "uGroundColor")
        uCamPosLoc = GLES30.glGetUniformLocation(programId, "uCamPos")
        uFogColorLoc = GLES30.glGetUniformLocation(programId, "uFogColor")
        uFogNearLoc = GLES30.glGetUniformLocation(programId, "uFogNear")
        uFogFarLoc = GLES30.glGetUniformLocation(programId, "uFogFar")
        uUseFogLoc = GLES30.glGetUniformLocation(programId, "uUseFog")
        uTimeLoc = GLES30.glGetUniformLocation(programId, "uTime")
        uIsWaterLoc = GLES30.glGetUniformLocation(programId, "uIsWater")

        uLookModeLoc = GLES30.glGetUniformLocation(programId, "uLookMode")
        uLookSkinLoc = GLES30.glGetUniformLocation(programId, "uLookSkin")
        uLookHairLoc = GLES30.glGetUniformLocation(programId, "uLookHair")
        uLookHeadLoc = GLES30.glGetUniformLocation(programId, "uLookHead")
        uLookTopLoc = GLES30.glGetUniformLocation(programId, "uLookTop")
        uLookBottomLoc = GLES30.glGetUniformLocation(programId, "uLookBottom")
        uLookShoesLoc = GLES30.glGetUniformLocation(programId, "uLookShoes")
        uUseSkinLoc = GLES30.glGetUniformLocation(programId, "uUseSkin")
        uUseHairLoc = GLES30.glGetUniformLocation(programId, "uUseHair")
        uUseHeadLoc = GLES30.glGetUniformLocation(programId, "uUseHead")
        uUseTopLoc = GLES30.glGetUniformLocation(programId, "uUseTop")
        uUseBottomLoc = GLES30.glGetUniformLocation(programId, "uUseBottom")
        uUseShoesLoc = GLES30.glGetUniformLocation(programId, "uUseShoes")
    }

    fun beginPass(
        viewProj: FloatArray,
        camPos: FloatArray,
        sunDir: FloatArray,
        skyRgb: FloatArray,
        groundRgb: FloatArray,
        fogRgb: FloatArray,
        fogNear: Float,
        fogFar: Float,
        useFog: Boolean,
        timeSec: Float = 0f
    ) {
        GLES30.glUseProgram(programId)
        GLES30.glUniformMatrix4fv(uViewProjLoc, 1, false, viewProj, 0)
        GLES30.glUniform3fv(uCamPosLoc, 1, camPos, 0)
        GLES30.glUniform3fv(uSunDirLoc, 1, sunDir, 0)
        GLES30.glUniform3fv(uSkyColorLoc, 1, skyRgb, 0)
        GLES30.glUniform3fv(uGroundColorLoc, 1, groundRgb, 0)
        GLES30.glUniform3fv(uFogColorLoc, 1, fogRgb, 0)
        GLES30.glUniform1f(uFogNearLoc, fogNear)
        GLES30.glUniform1f(uFogFarLoc, fogFar)
        GLES30.glUniform1f(uUseFogLoc, if (useFog) 1f else 0f)
        GLES30.glUniform1f(uTimeLoc, timeSec)
        GLES30.glUniform1i(uIsWaterLoc, 0)
        clearLookUniforms()
    }

    fun clearLookUniforms() {
        GLES30.glUniform1i(uLookModeLoc, 0)
        GLES30.glUniform1f(uUseSkinLoc, 0f)
        GLES30.glUniform1f(uUseHairLoc, 0f)
        GLES30.glUniform1f(uUseHeadLoc, 0f)
        GLES30.glUniform1f(uUseTopLoc, 0f)
        GLES30.glUniform1f(uUseBottomLoc, 0f)
        GLES30.glUniform1f(uUseShoesLoc, 0f)
    }

    fun setLookUniforms(look: LookConfig?) {
        if (look == null) {
            clearLookUniforms(); return
        }
        fun setCol(c: Int?, colLoc: Int, useLoc: Int) {
            if (c != null) {
                val r = ((c shr 16) and 0xFF) / 255f
                val g = ((c shr 8) and 0xFF) / 255f
                val b = (c and 0xFF) / 255f
                GLES30.glUniform3f(colLoc, r, g, b)
                GLES30.glUniform1f(useLoc, 1f)
            } else {
                GLES30.glUniform1f(useLoc, 0f)
            }
        }
        setCol(look.skin, uLookSkinLoc, uUseSkinLoc)
        setCol(look.hair, uLookHairLoc, uUseHairLoc)
        setCol(look.head, uLookHeadLoc, uUseHeadLoc)
        setCol(look.top, uLookTopLoc, uUseTopLoc)
        setCol(look.bottom, uLookBottomLoc, uUseBottomLoc)
        setCol(look.shoes, uLookShoesLoc, uUseShoesLoc)
    }

    fun drawModel(
        model: GlbModel,
        rootTransform: FloatArray,
        boneMatrices: FloatArray? = null,
        applyLookTint: Boolean = false,
        overrideBaseColor: FloatArray? = null,
        chestOpenAngle: Float = 0f,
        openCargoDoor: Boolean = false,
        alphaScale: Float = 1f
    ) {
        val nodeMats = Array(model.nodes.size) { FloatArray(16) }
        val local = FloatArray(16)
        val tmpRot = FloatArray(16)
        val waterQueue = ArrayList<DeferredWaterPrim>()

        fun drawPrimitive(prim: GlbPrimitive, mat: GlbMaterial) {
            val srcCol = overrideBaseColor ?: mat.baseColor
            if (alphaScale < 0.999f) {
                val tinted = floatArrayOf(srcCol[0], srcCol[1], srcCol[2], (srcCol[3] * alphaScale).coerceIn(0f, 1f))
                GLES30.glUniform4fv(uBaseColorLoc, 1, tinted, 0)
            } else {
                GLES30.glUniform4fv(uBaseColorLoc, 1, srcCol, 0)
            }
            GLES30.glUniform3f(
                uEmissiveLoc,
                mat.emissive[0] * mat.emissiveIntensity,
                mat.emissive[1] * mat.emissiveIntensity,
                mat.emissive[2] * mat.emissiveIntensity
            )
            if (applyLookTint) {
                GLES30.glUniform1i(uLookModeLoc, mat.lookMode)
            } else {
                GLES30.glUniform1i(uLookModeLoc, 0)
            }
            if (prim.textureId != 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, prim.textureId)
                GLES30.glUniform1i(uTexLoc, 0)
                GLES30.glUniform1i(uHasTexLoc, 1)
            } else {
                GLES30.glUniform1i(uHasTexLoc, 0)
            }
            if (mat.doubleSided) GLES30.glDisable(GLES30.GL_CULL_FACE) else GLES30.glEnable(GLES30.GL_CULL_FACE)
            GLES30.glBindVertexArray(prim.vaoId)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, prim.indices.size, GLES30.GL_UNSIGNED_INT, 0)
            GLES30.glBindVertexArray(0)
        }

        fun visit(idx: Int, parent: FloatArray) {
            val n = model.nodes[idx]
            if (n.name == "Pistol") return
            if (n.hasMatrix && n.localMatrix != null) {
                n.localMatrix.copyInto(local)
            } else {
                Mat4Util.composeTRS(
                    n.localT.x, n.localT.y, n.localT.z,
                    n.localR.x, n.localR.y, n.localR.z, n.localR.w,
                    n.localS.x, n.localS.y, n.localS.z, local
                )
            }
            if (chestOpenAngle != 0f && n.name == "Chest_Top") {
                val qx = com.example.math.Quat().setFromAxisAngle(1f, 0f, 0f, -chestOpenAngle)
                Mat4Util.composeTRS(0f, 0f, 0f, qx.x, qx.y, qx.z, qx.w, 1f, 1f, 1f, tmpRot)
                val combined = FloatArray(16)
                Mat4Util.mul(combined, 0, local, 0, tmpRot, 0)
                combined.copyInto(local)
            }
            if (openCargoDoor && n.name == "door-hold-aft-pivot") {
                val qz = com.example.math.Quat().setFromAxisAngle(0f, 0f, 1f, -1.45f)
                Mat4Util.composeTRS(0f, 0f, 0f, qz.x, qz.y, qz.z, qz.w, 1f, 1f, 1f, tmpRot)
                val combined = FloatArray(16)
                Mat4Util.mul(combined, 0, local, 0, tmpRot, 0)
                combined.copyInto(local)
            }
            Mat4Util.mul(nodeMats[idx], 0, parent, 0, local, 0)
            if (n.meshIndex >= 0) {
                val mesh = model.meshes[n.meshIndex]
                val skinned = boneMatrices != null && n.skinIndex >= 0
                if (skinned) {
                    GLES30.glUniformMatrix4fv(uModelLoc, 1, false, ident, 0)
                    GLES30.glUniform1i(uSkinnedLoc, 1)
                    GLES30.glUniformMatrix4fv(uBonesLoc, 64, false, boneMatrices, 0)
                } else {
                    GLES30.glUniformMatrix4fv(uModelLoc, 1, false, nodeMats[idx], 0)
                    GLES30.glUniform1i(uSkinnedLoc, 0)
                }
                for (prim in mesh.primitives) {
                    val mat = model.materials[prim.materialIndex]
                    ensureUploaded(prim, mat)
                    if (mat.isWater && !skinned) {
                        waterQueue.add(DeferredWaterPrim(nodeMats[idx].copyOf(), prim, mat))
                    } else {
                        drawPrimitive(prim, mat)
                    }
                }
            }
            for (c in n.children) visit(c, nodeMats[idx])
        }
        for (r in model.rootNodes) {
            if (r in model.nodes.indices) visit(r, rootTransform)
        }
        if (waterQueue.isNotEmpty()) {
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            GLES30.glDepthMask(false)
            GLES30.glUniform1i(uIsWaterLoc, 1)
            GLES30.glUniform1i(uSkinnedLoc, 0)
            for (wp in waterQueue) {
                GLES30.glUniformMatrix4fv(uModelLoc, 1, false, wp.mat, 0)
                drawPrimitive(wp.prim, wp.material)
            }
            GLES30.glUniform1i(uIsWaterLoc, 0)
            GLES30.glDepthMask(true)
            GLES30.glDisable(GLES30.GL_BLEND)
        }
        GLES30.glUniform1i(uSkinnedLoc, 0)
        GLES30.glUniform1i(uLookModeLoc, 0)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
    }

    fun drawSimpleMesh(mesh: SimpleMesh, modelMat: FloatArray, rgba: FloatArray, emissiveRgb: FloatArray = floatArrayOf(0f, 0f, 0f), doubleSided: Boolean = false) {
        GLES30.glUniformMatrix4fv(uModelLoc, 1, false, modelMat, 0)
        GLES30.glUniform1i(uSkinnedLoc, 0)
        GLES30.glUniform1i(uLookModeLoc, 0)
        GLES30.glUniform1i(uHasTexLoc, 0)
        GLES30.glUniform1i(uIsWaterLoc, 0)
        GLES30.glUniform4fv(uBaseColorLoc, 1, rgba, 0)
        GLES30.glUniform3fv(uEmissiveLoc, 1, emissiveRgb, 0)
        if (doubleSided) GLES30.glDisable(GLES30.GL_CULL_FACE) else GLES30.glEnable(GLES30.GL_CULL_FACE)
        mesh.draw(currentGeneration)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
    }

    private fun ensureUploaded(prim: GlbPrimitive, mat: GlbMaterial) {
        if (prim.uploadedGeneration == currentGeneration && prim.vaoId != 0) return
        prim.uploadedGeneration = currentGeneration
        prim.textureId = 0

        val ids = IntArray(3)
        GLES30.glGenVertexArrays(1, ids, 0)
        GLES30.glGenBuffers(2, ids, 1)
        prim.vaoId = ids[0]; prim.vboId = ids[1]; prim.iboId = ids[2]

        val vCount = prim.positions.size / 3
        val strideFloats = 20
        val data = FloatArray(vCount * strideFloats)
        val uvs = prim.uvs
        val cols = prim.colors
        val jnts = prim.joints
        val wgts = prim.weights

        for (i in 0 until vCount) {
            val o = i * strideFloats
            data[o + 0] = prim.positions[i * 3 + 0]
            data[o + 1] = prim.positions[i * 3 + 1]
            data[o + 2] = prim.positions[i * 3 + 2]
            data[o + 3] = prim.normals[i * 3 + 0]
            data[o + 4] = prim.normals[i * 3 + 1]
            data[o + 5] = prim.normals[i * 3 + 2]
            if (uvs != null) {
                data[o + 6] = uvs[i * 2 + 0]
                data[o + 7] = uvs[i * 2 + 1]
            }
            if (cols != null) {
                data[o + 8] = cols[i * 4 + 0]
                data[o + 9] = cols[i * 4 + 1]
                data[o + 10] = cols[i * 4 + 2]
                data[o + 11] = cols[i * 4 + 3]
            } else {
                data[o + 8] = 1f; data[o + 9] = 1f; data[o + 10] = 1f; data[o + 11] = 1f
            }
            if (jnts != null && wgts != null) {
                data[o + 12] = (jnts[i * 4 + 0].toInt() and 0xFF).coerceIn(0, 63).toFloat()
                data[o + 13] = (jnts[i * 4 + 1].toInt() and 0xFF).coerceIn(0, 63).toFloat()
                data[o + 14] = (jnts[i * 4 + 2].toInt() and 0xFF).coerceIn(0, 63).toFloat()
                data[o + 15] = (jnts[i * 4 + 3].toInt() and 0xFF).coerceIn(0, 63).toFloat()
                data[o + 16] = wgts[i * 4 + 0]
                data[o + 17] = wgts[i * 4 + 1]
                data[o + 18] = wgts[i * 4 + 2]
                data[o + 19] = wgts[i * 4 + 3]
            }
        }

        val fb: FloatBuffer = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        fb.put(data).position(0)
        val ib: IntBuffer = ByteBuffer.allocateDirect(prim.indices.size * 4).order(ByteOrder.nativeOrder()).asIntBuffer()
        ib.put(prim.indices).position(0)

        GLES30.glBindVertexArray(prim.vaoId)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, prim.vboId)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, fb, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, prim.iboId)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, prim.indices.size * 4, ib, GLES30.GL_STATIC_DRAW)

        val bStride = strideFloats * 4
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, bStride, 0)
        GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, bStride, 12)
        GLES30.glEnableVertexAttribArray(2); GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, bStride, 24)
        GLES30.glEnableVertexAttribArray(3); GLES30.glVertexAttribPointer(3, 4, GLES30.GL_FLOAT, false, bStride, 32)
        GLES30.glEnableVertexAttribArray(4); GLES30.glVertexAttribPointer(4, 4, GLES30.GL_FLOAT, false, bStride, 48)
        GLES30.glEnableVertexAttribArray(5); GLES30.glVertexAttribPointer(5, 4, GLES30.GL_FLOAT, false, bStride, 64)
        GLES30.glBindVertexArray(0)

        mat.imageBytes?.let { bytes ->
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            if (bmp != null) {
                val tex = IntArray(1)
                GLES30.glGenTextures(1, tex, 0)
                prim.textureId = tex[0]
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
                GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
                GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
                bmp.recycle()
            }
        }
    }
}
