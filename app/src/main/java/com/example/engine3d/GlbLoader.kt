package com.example.engine3d

import android.content.res.AssetManager
import com.example.math.Mat4Util
import com.example.math.Quat
import com.example.math.Vec3
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap

class GlbLoader(private val assets: AssetManager) {
    private val cache = ConcurrentHashMap<String, GlbModel>()
    private val pathLocks = ConcurrentHashMap<String, Any>()

    fun getCached(assetPath: String): GlbModel? = cache[assetPath]

    fun load(assetPath: String): GlbModel {
        cache[assetPath]?.let { return it }
        val lock = pathLocks[assetPath] ?: Any().let { candidate ->
            pathLocks.putIfAbsent(assetPath, candidate) ?: candidate
        }
        synchronized(lock) {
            cache[assetPath]?.let { return it }
            val bytes = assets.open(assetPath).use { it.readBytes() }
            val model = parseGlb(assetPath, bytes)
            cache[assetPath] = model
            return model
        }
    }

    private fun parseGlb(path: String, bytes: ByteArray): GlbModel {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = bb.int
        val version = bb.int
        val totalLen = bb.int
        require(magic == 0x46546C67 && version == 2 && totalLen <= bytes.size) {
            "Invalid GLB header for $path"
        }

        var jsonText = ""
        var binStart = 0
        var binLen = 0
        while (bb.remaining() >= 8) {
            val chunkLen = bb.int
            val chunkType = bb.int
            val chunkPos = bb.position()
            if (chunkType == 0x4E4F534A) { // JSON
                jsonText = String(bytes, chunkPos, chunkLen, Charsets.UTF_8)
            } else if (chunkType == 0x004E4942) { // BIN
                binStart = chunkPos
                binLen = chunkLen
            }
            bb.position(chunkPos + chunkLen)
        }

        val root = JSONObject(jsonText)
        val binBuf = ByteBuffer.wrap(bytes, binStart, binLen).order(ByteOrder.LITTLE_ENDIAN)
        val bufferViews = root.optJSONArray("bufferViews") ?: JSONArray()
        val accessors = root.optJSONArray("accessors") ?: JSONArray()
        val images = root.optJSONArray("images") ?: JSONArray()
        val textures = root.optJSONArray("textures") ?: JSONArray()

        val imageBytesList = Array<ByteArray?>(images.length()) { i ->
            val img = images.getJSONObject(i)
            val bvIdx = img.optInt("bufferView", -1)
            if (bvIdx >= 0) {
                val bv = bufferViews.getJSONObject(bvIdx)
                val off = binStart + bv.optInt("byteOffset", 0)
                val len = bv.getInt("byteLength")
                bytes.copyOfRange(off, off + len)
            } else null
        }

        val matsJson = root.optJSONArray("materials") ?: JSONArray()
        val materials = if (matsJson.length() == 0) {
            arrayOf(GlbMaterial("Default"))
        } else {
            Array(matsJson.length()) { i ->
                val m = matsJson.getJSONObject(i)
                val name = m.optString("name", "Mat$i")
                val pbr = m.optJSONObject("pbrMetallicRoughness")
                val bcf = pbr?.optJSONArray("baseColorFactor")
                val baseColor = if (bcf != null) {
                    floatArrayOf(
                        bcf.optDouble(0, 1.0).toFloat(),
                        bcf.optDouble(1, 1.0).toFloat(),
                        bcf.optDouble(2, 1.0).toFloat(),
                        bcf.optDouble(3, 1.0).toFloat()
                    )
                } else floatArrayOf(1f, 1f, 1f, 1f)
                val emArr = m.optJSONArray("emissiveFactor")
                val emissive = if (emArr != null) {
                    floatArrayOf(
                        emArr.optDouble(0, 0.0).toFloat(),
                        emArr.optDouble(1, 0.0).toFloat(),
                        emArr.optDouble(2, 0.0).toFloat()
                    )
                } else floatArrayOf(0f, 0f, 0f)
                val extEm = m.optJSONObject("extensions")
                    ?.optJSONObject("KHR_materials_emissive_strength")
                    ?.optDouble("emissiveStrength", 1.0)?.toFloat() ?: 1f

                val texIdx = pbr?.optJSONObject("baseColorTexture")?.optInt("index", -1) ?: -1
                val imgIdx = if (texIdx >= 0 && texIdx < textures.length()) {
                    textures.getJSONObject(texIdx).optInt("source", -1)
                } else -1
                val imgData = if (imgIdx >= 0 && imgIdx < imageBytesList.size) imageBytesList[imgIdx] else null

                val lookMode = when {
                    name.equals("Skin", ignoreCase = true) -> 1
                    name.contains("Hair", true) || name.contains("Eyebrow", true) || name.contains("Moustache", true) -> 2
                    name.equals("Eye", true) || name.equals("Visor", true) || name.equals("Earrings", true) -> 0
                    else -> 3
                }
                GlbMaterial(
                    name = name,
                    baseColor = baseColor,
                    emissive = emissive,
                    emissiveIntensity = extEm,
                    imageBytes = imgData,
                    doubleSided = m.optBoolean("doubleSided", true),
                    lookMode = lookMode,
                    isWater = name.contains("water", ignoreCase = true)
                )
            }
        }

        val meshesJson = root.optJSONArray("meshes") ?: JSONArray()
        val meshes = Array(meshesJson.length()) { mi ->
            val m = meshesJson.getJSONObject(mi)
            val primsJson = m.getJSONArray("primitives")
            val prims = ArrayList<GlbPrimitive>(primsJson.length())
            for (pi in 0 until primsJson.length()) {
                val p = primsJson.getJSONObject(pi)
                val attrs = p.getJSONObject("attributes")
                val pos = readFloatAccessor(accessors, bufferViews, binBuf, binStart, attrs.getInt("POSITION"))
                val count = pos.size / 3
                val norm = if (attrs.has("NORMAL")) {
                    readFloatAccessor(accessors, bufferViews, binBuf, binStart, attrs.getInt("NORMAL"))
                } else FloatArray(count * 3)
                val uv = if (attrs.has("TEXCOORD_0")) {
                    readFloatAccessor(accessors, bufferViews, binBuf, binStart, attrs.getInt("TEXCOORD_0"))
                } else null
                val col = if (attrs.has("COLOR_0")) {
                    readColorAccessor(accessors, bufferViews, binBuf, binStart, attrs.getInt("COLOR_0"))
                } else null
                val joints = if (attrs.has("JOINTS_0")) {
                    readJointsAccessor(accessors, bufferViews, binBuf, binStart, attrs.getInt("JOINTS_0"))
                } else null
                val weights = if (attrs.has("WEIGHTS_0")) {
                    readFloatAccessor(accessors, bufferViews, binBuf, binStart, attrs.getInt("WEIGHTS_0"))
                } else null
                val indices = if (p.has("indices")) {
                    readIndexAccessor(accessors, bufferViews, binBuf, binStart, p.getInt("indices"))
                } else IntArray(count) { it }
                val matIdx = p.optInt("material", 0).coerceIn(0, materials.lastIndex)
                prims.add(GlbPrimitive(pos, norm, uv, col, joints, weights, indices, matIdx))
            }
            GlbMesh(m.optString("name", "Mesh$mi"), prims)
        }

        val nodesJson = root.optJSONArray("nodes") ?: JSONArray()
        val nodes = Array(nodesJson.length()) { ni ->
            val n = nodesJson.getJSONObject(ni)
            val chArr = n.optJSONArray("children")
            val children = if (chArr != null) IntArray(chArr.length()) { chArr.getInt(it) } else IntArray(0)
            val tArr = n.optJSONArray("translation")
            val rArr = n.optJSONArray("rotation")
            val sArr = n.optJSONArray("scale")
            val mArr = n.optJSONArray("matrix")
            val localMat = if (mArr != null) FloatArray(16) { mArr.getDouble(it).toFloat() } else null
            GlbNode(
                index = ni,
                name = n.optString("name", "Node$ni"),
                meshIndex = n.optInt("mesh", -1),
                skinIndex = n.optInt("skin", -1),
                children = children,
                localT = if (tArr != null) Vec3(tArr.getDouble(0).toFloat(), tArr.getDouble(1).toFloat(), tArr.getDouble(2).toFloat()) else Vec3(),
                localR = if (rArr != null) Quat(rArr.getDouble(0).toFloat(), rArr.getDouble(1).toFloat(), rArr.getDouble(2).toFloat(), rArr.getDouble(3).toFloat()) else Quat(),
                localS = if (sArr != null) Vec3(sArr.getDouble(0).toFloat(), sArr.getDouble(1).toFloat(), sArr.getDouble(2).toFloat()) else Vec3(1f, 1f, 1f),
                hasMatrix = localMat != null,
                localMatrix = localMat
            )
        }

        val scenes = root.optJSONArray("scenes")
        val sceneIdx = root.optInt("scene", 0)
        val rootNodesArr = if (scenes != null && sceneIdx < scenes.length()) {
            scenes.getJSONObject(sceneIdx).optJSONArray("nodes")
        } else null
        val rootNodes = if (rootNodesArr != null) IntArray(rootNodesArr.length()) { rootNodesArr.getInt(it) } else intArrayOf(0)

        val skinsJson = root.optJSONArray("skins") ?: JSONArray()
        val skins = Array(skinsJson.length()) { si ->
            val s = skinsJson.getJSONObject(si)
            val jArr = s.getJSONArray("joints")
            val joints = IntArray(jArr.length()) { jArr.getInt(it) }
            val jNames = Array(joints.size) { nodes[joints[it]].name }
            val ibmIdx = s.optInt("inverseBindMatrices", -1)
            val ibms = if (ibmIdx >= 0) {
                readFloatAccessor(accessors, bufferViews, binBuf, binStart, ibmIdx)
            } else {
                FloatArray(joints.size * 16).also { arr ->
                    for (j in joints.indices) Mat4Util.identity(arr, j * 16)
                }
            }
            GlbSkin(joints, jNames, ibms)
        }

        return GlbModel(path, nodes, rootNodes, meshes, materials, skins)
    }

    private fun typeComponents(type: String): Int = when (type) {
        "SCALAR" -> 1
        "VEC2" -> 2
        "VEC3" -> 3
        "VEC4", "MAT2" -> 4
        "MAT3" -> 9
        "MAT4" -> 16
        else -> 1
    }

    private fun compByteSize(componentType: Int): Int = when (componentType) {
        5120, 5121 -> 1
        5122, 5123 -> 2
        5125, 5126 -> 4
        else -> 4
    }

    private fun readFloatAccessor(
        accessors: JSONArray,
        bufferViews: JSONArray,
        binBuf: ByteBuffer,
        binStart: Int,
        accIdx: Int
    ): FloatArray {
        val acc = accessors.getJSONObject(accIdx)
        val bv = bufferViews.getJSONObject(acc.getInt("bufferView"))
        val count = acc.getInt("count")
        val comps = typeComponents(acc.getString("type"))
        val compType = acc.getInt("componentType")
        val normalized = acc.optBoolean("normalized", false)
        val baseOff = binStart + bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
        val stride = bv.optInt("byteStride", comps * compByteSize(compType))
        val out = FloatArray(count * comps)
        for (i in 0 until count) {
            val rowOff = baseOff + i * stride
            for (c in 0 until comps) {
                val p = rowOff + c * compByteSize(compType)
                out[i * comps + c] = when (compType) {
                    5126 -> binBuf.getFloat(p)
                    5121 -> {
                        val v = (binBuf.get(p).toInt() and 0xFF).toFloat()
                        if (normalized) v / 255f else v
                    }
                    5123 -> {
                        val v = (binBuf.getShort(p).toInt() and 0xFFFF).toFloat()
                        if (normalized) v / 65535f else v
                    }
                    5120 -> {
                        val v = binBuf.get(p).toFloat()
                        if (normalized) (v / 127f).coerceAtLeast(-1f) else v
                    }
                    5122 -> {
                        val v = binBuf.getShort(p).toFloat()
                        if (normalized) (v / 32767f).coerceAtLeast(-1f) else v
                    }
                    else -> binBuf.getFloat(p)
                }
            }
        }
        return out
    }

    private fun readColorAccessor(
        accessors: JSONArray,
        bufferViews: JSONArray,
        binBuf: ByteBuffer,
        binStart: Int,
        accIdx: Int
    ): FloatArray {
        val acc = accessors.getJSONObject(accIdx)
        val comps = typeComponents(acc.getString("type"))
        val raw = readFloatAccessor(accessors, bufferViews, binBuf, binStart, accIdx)
        if (comps == 4) return raw
        val count = acc.getInt("count")
        val rgba = FloatArray(count * 4)
        for (i in 0 until count) {
            rgba[i * 4 + 0] = raw[i * comps + 0]
            rgba[i * 4 + 1] = raw[i * comps + 1]
            rgba[i * 4 + 2] = raw[i * comps + 2]
            rgba[i * 4 + 3] = 1f
        }
        return rgba
    }

    private fun readJointsAccessor(
        accessors: JSONArray,
        bufferViews: JSONArray,
        binBuf: ByteBuffer,
        binStart: Int,
        accIdx: Int
    ): ByteArray {
        val acc = accessors.getJSONObject(accIdx)
        val bv = bufferViews.getJSONObject(acc.getInt("bufferView"))
        val count = acc.getInt("count")
        val compType = acc.getInt("componentType")
        val baseOff = binStart + bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
        val stride = bv.optInt("byteStride", 4 * compByteSize(compType))
        val out = ByteArray(count * 4)
        for (i in 0 until count) {
            val rowOff = baseOff + i * stride
            for (c in 0..3) {
                val v = if (compType == 5123) {
                    binBuf.getShort(rowOff + c * 2).toInt() and 0xFF
                } else {
                    binBuf.get(rowOff + c).toInt() and 0xFF
                }
                out[i * 4 + c] = v.toByte()
            }
        }
        return out
    }

    private fun readIndexAccessor(
        accessors: JSONArray,
        bufferViews: JSONArray,
        binBuf: ByteBuffer,
        binStart: Int,
        accIdx: Int
    ): IntArray {
        val acc = accessors.getJSONObject(accIdx)
        val bv = bufferViews.getJSONObject(acc.getInt("bufferView"))
        val count = acc.getInt("count")
        val compType = acc.getInt("componentType")
        val baseOff = binStart + bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
        val stride = bv.optInt("byteStride", compByteSize(compType))
        val out = IntArray(count)
        for (i in 0 until count) {
            val p = baseOff + i * stride
            out[i] = when (compType) {
                5121 -> binBuf.get(p).toInt() and 0xFF
                5123 -> binBuf.getShort(p).toInt() and 0xFFFF
                5125 -> binBuf.getInt(p)
                else -> binBuf.getShort(p).toInt() and 0xFFFF
            }
        }
        return out
    }

    data class ExtractedMapGeometry(
        val solidTriangles: FloatArray,
        val waterTriangles: FloatArray
    )

    fun extractMapGeometry(model: GlbModel): ExtractedMapGeometry {
        val solidTris = ArrayList<Float>(60000)
        val waterTris = ArrayList<Float>(1024)
        val worldMats = Array(model.nodes.size) { FloatArray(16) }
        val ident = FloatArray(16).also { Mat4Util.identity(it) }

        fun traverse(nodeIdx: Int, parentMat: FloatArray) {
            val node = model.nodes[nodeIdx]
            val local = FloatArray(16)
            if (node.hasMatrix && node.localMatrix != null) {
                node.localMatrix.copyInto(local)
            } else {
                Mat4Util.composeTRS(
                    node.localT.x, node.localT.y, node.localT.z,
                    node.localR.x, node.localR.y, node.localR.z, node.localR.w,
                    node.localS.x, node.localS.y, node.localS.z,
                    local
                )
            }
            Mat4Util.mul(worldMats[nodeIdx], 0, parentMat, 0, local, 0)
            if (node.meshIndex >= 0) {
                val wm = worldMats[nodeIdx]
                val mesh = model.meshes[node.meshIndex]
                val v0 = Vec3(); val v1 = Vec3(); val v2 = Vec3()
                for (prim in mesh.primitives) {
                    val isWater = model.materials.getOrNull(prim.materialIndex)?.isWater == true
                    val target = if (isWater) waterTris else solidTris
                    val pos = prim.positions
                    val idx = prim.indices
                    var t = 0
                    while (t + 2 < idx.size) {
                        val i0 = idx[t] * 3
                        val i1 = idx[t + 1] * 3
                        val i2 = idx[t + 2] * 3
                        Mat4Util.transformPoint(wm, 0, pos[i0], pos[i0 + 1], pos[i0 + 2], v0)
                        Mat4Util.transformPoint(wm, 0, pos[i1], pos[i1 + 1], pos[i1 + 2], v1)
                        Mat4Util.transformPoint(wm, 0, pos[i2], pos[i2 + 1], pos[i2 + 2], v2)
                        target.add(v0.x); target.add(v0.y); target.add(v0.z)
                        target.add(v1.x); target.add(v1.y); target.add(v1.z)
                        target.add(v2.x); target.add(v2.y); target.add(v2.z)
                        t += 3
                    }
                }
            }
            for (c in node.children) traverse(c, worldMats[nodeIdx])
        }

        for (r in model.rootNodes) {
            if (r in model.nodes.indices) traverse(r, ident)
        }
        return ExtractedMapGeometry(solidTris.toFloatArray(), waterTris.toFloatArray())
    }

    fun extractWorldTriangles(model: GlbModel): FloatArray = extractMapGeometry(model).solidTriangles
}
