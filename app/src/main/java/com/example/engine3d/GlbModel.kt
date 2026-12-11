package com.example.engine3d

import com.example.math.Quat
import com.example.math.Vec3

data class GlbMaterial(
    val name: String,
    val baseColor: FloatArray = floatArrayOf(1f, 1f, 1f, 1f),
    val emissive: FloatArray = floatArrayOf(0f, 0f, 0f),
    val emissiveIntensity: Float = 1f,
    val imageBytes: ByteArray? = null,
    val doubleSided: Boolean = true,
    val lookMode: Int = 3, // 0=untinted, 1=skin, 2=hair, 3=cloth/parts
    val isWater: Boolean = false
)

class GlbPrimitive(
    val positions: FloatArray,
    val normals: FloatArray,
    val uvs: FloatArray?,
    val colors: FloatArray?,
    val joints: ByteArray?,
    val weights: FloatArray?,
    val indices: IntArray,
    val materialIndex: Int
) {
    // GPU buffer handles populated lazily on GL thread
    var vaoId: Int = 0
    var vboId: Int = 0
    var iboId: Int = 0
    var textureId: Int = 0
    var gpuUploaded: Boolean = false
}

class GlbMesh(
    val name: String,
    val primitives: List<GlbPrimitive>
)

class GlbNode(
    val index: Int,
    val name: String,
    val meshIndex: Int,
    val skinIndex: Int,
    val children: IntArray,
    val localT: Vec3,
    val localR: Quat,
    val localS: Vec3,
    val hasMatrix: Boolean,
    val localMatrix: FloatArray?
)

class GlbSkin(
    val joints: IntArray, // node indices
    val jointNames: Array<String>,
    val inverseBindMatrices: FloatArray // 16 floats per joint
)

class GlbModel(
    val assetPath: String,
    val nodes: Array<GlbNode>,
    val rootNodes: IntArray,
    val meshes: Array<GlbMesh>,
    val materials: Array<GlbMaterial>,
    val skins: Array<GlbSkin>
)
