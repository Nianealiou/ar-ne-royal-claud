package com.example.engine3d

import android.content.res.AssetManager
import com.example.math.Mat4Util
import com.example.math.Quat
import com.example.math.Vec3
import com.example.math.lerpF
import com.example.math.wrapAngle
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

class AnimClip(
    val name: String,
    val dur: Float,
    val n: Int,
    val fps: Float,
    val qTracks: Map<String, FloatArray>,
    val bodyTrack: FloatArray?
) {
    fun sampleQuat(jointName: String, timeSec: Float, out: Quat): Boolean {
        val arr = qTracks[jointName] ?: return false
        if (n <= 0 || arr.size < 4) return false
        val tNorm = if (dur > 0f) ((timeSec % dur) + dur) % dur / dur else 0f
        val f = tNorm * (n - 1)
        val i0 = f.toInt().coerceIn(0, n - 1)
        val i1 = (i0 + 1).coerceAtMost(n - 1)
        val alpha = f - i0
        val o0 = i0 * 4
        val o1 = i1 * 4
        val qa = Quat(arr[o0], arr[o0 + 1], arr[o0 + 2], arr[o0 + 3])
        val qb = Quat(arr[o1], arr[o1 + 1], arr[o1 + 2], arr[o1 + 3])
        Quat.slerp(qa, qb, alpha, out)
        return true
    }

    fun sampleBodyPos(timeSec: Float, out: Vec3): Boolean {
        val arr = bodyTrack ?: return false
        if (n <= 0 || arr.size < 3) return false
        val tNorm = if (dur > 0f) ((timeSec % dur) + dur) % dur / dur else 0f
        val f = tNorm * (n - 1)
        val i0 = f.toInt().coerceIn(0, n - 1)
        val i1 = (i0 + 1).coerceAtMost(n - 1)
        val alpha = f - i0
        val o0 = i0 * 3
        val o1 = i1 * 3
        out.set(
            lerpF(arr[o0], arr[o1], alpha),
            lerpF(arr[o0 + 1], arr[o1 + 1], alpha),
            lerpF(arr[o0 + 2], arr[o1 + 2], alpha)
        )
        return true
    }
}

class AnimLibrary(assets: AssetManager) {
    val maleClips: Map<String, AnimClip> = loadAnimJson(assets, "models/anims/anims.json")
    val femaleClips: Map<String, AnimClip> = loadAnimJson(assets, "models/anims/anims_f.json")

    fun getClip(isFemale: Boolean, name: String): AnimClip? {
        val map = if (isFemale) femaleClips else maleClips
        return map[name] ?: maleClips[name]
    }

    private fun loadAnimJson(assets: AssetManager, path: String): Map<String, AnimClip> {
        val text = assets.open(path).bufferedReader().use { it.readText() }
        val root = JSONObject(text)
        val out = HashMap<String, AnimClip>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val obj = root.getJSONObject(k)
            val dur = obj.optDouble("dur", 1.0).toFloat()
            val n = obj.optInt("n", 1)
            val fps = obj.optDouble("fps", 24.0).toFloat()
            val qObj = obj.optJSONObject("q")
            val qMap = HashMap<String, FloatArray>()
            if (qObj != null) {
                val jKeys = qObj.keys()
                while (jKeys.hasNext()) {
                    val jn = jKeys.next()
                    val jArr = qObj.getJSONArray(jn)
                    val floats = FloatArray(jArr.length()) { jArr.getDouble(it).toFloat() }
                    qMap[jn] = floats
                }
            }
            val bArr = obj.optJSONArray("body")
            val body = if (bArr != null) FloatArray(bArr.length()) { bArr.getDouble(it).toFloat() } else null
            out[k] = AnimClip(k, dur, n, fps, qMap, body)
        }
        return out
    }
}

data class PoseInput(
    val yaw: Float = 0f,
    val pitch: Float = 0f,
    val speed: Float = 0f,
    val vx: Float = 0f,
    val vz: Float = 0f,
    val stance: Int = 0, // 0 stand, 1 crouch, 2 prone
    val ground: Boolean = true,
    val vy: Float = 0f,
    val sprint: Boolean = false,
    val ads: Boolean = false,
    val reloadFrac: Float = -1f,
    val mode: String = "normal", // normal, jet, drop, chute, plane, dead, lobby
    val dive: Boolean = false,
    val jet: Boolean = false,
    val recoil: Float = 0f,
    val holdType: String = "rifle", // pistol, smg, rifle, long, heavy, launcher, melee
    val timeSec: Float = 0f
)

class ActorPose(
    private val model: GlbModel,
    private val animLib: AnimLibrary,
    private val isFemale: Boolean
) {
    private val nodeLocalT: Array<Vec3> = Array(model.nodes.size) { model.nodes[it].localT.clone() }
    private val nodeLocalR: Array<Quat> = Array(model.nodes.size) { model.nodes[it].localR.clone() }
    private val nodeLocalS: Array<Vec3> = Array(model.nodes.size) { model.nodes[it].localS.clone() }
    private val nodeWorld = Array(model.nodes.size) { FloatArray(16) }
    val boneMatrices = FloatArray(64 * 16).apply {
        for (i in 0 until 64) Mat4Util.identity(this, i * 16)
    }

    private val nodeByName = HashMap<String, Int>()
    private val tmpQ = Quat()
    private val tmpV = Vec3()
    private val upperBones = setOf(
        "Abdomen", "Torso", "Chest", "Neck", "Head",
        "Shoulder.L", "UpperArm.L", "LowerArm.L", "Wrist.L",
        "Shoulder.R", "UpperArm.R", "LowerArm.R", "Wrist.R"
    )

    var leanPitch: Float = 0f
    var proneS: Float = 0f
    var animTime: Float = (Math.random() * 2.0).toFloat()

    init {
        for (i in model.nodes.indices) {
            nodeByName[model.nodes[i].name] = i
        }
    }

    fun update(dt: Float, input: PoseInput, rootMatrix: FloatArray) {
        animTime += dt
        val isDropOrProne = input.mode == "drop" || (input.stance == 2 && input.mode == "normal")
        proneS = lerpF(proneS, if (isDropOrProne) 1f else 0f, min(1f, dt * 6f))
        val targetLean = when (input.mode) {
            "drop" -> (if (input.dive) 1.55f else 1.25f) * proneS
            "jet" -> (0.35f * min(1f, input.speed / 4f) + 0.12f)
            "chute" -> 0.08f
            "dead" -> -1.55f
            else -> 1.45f * proneS
        }
        leanPitch = lerpF(leanPitch, targetLean, min(1f, dt * 8f))

        val (lowClipName, upClipName) = when (input.mode) {
            "dead" -> "death" to "death"
            "drop" -> "airLoop" to "airLoop"
            "chute" -> "jumpLoop" to "railIdle"
            "jet" -> "idle" to "pistolAim"
            "lobby" -> "idle" to (if (input.holdType == "melee") "knifeIdle" else "pistolIdle")
            else -> {
                val low = when {
                    !input.ground && input.vy > 1f -> "jumpStart"
                    !input.ground -> "jumpLoop"
                    input.stance == 1 -> if (input.speed > 0.3f) "crouchWalk" else "crouchIdle"
                    input.stance == 2 -> "crouchIdle"
                    input.speed > 5.2f || input.sprint -> "sprint"
                    input.speed > 2.2f -> "jog"
                    input.speed > 0.2f -> "walk"
                    else -> "idle"
                }
                val up = when {
                    input.reloadFrac >= 0f -> "pistolReload"
                    input.holdType == "melee" -> "knifeIdle"
                    input.ads || input.recoil > 0.05f -> "pistolAim"
                    input.speed > 5.2f && input.sprint -> "sprint"
                    else -> "pistolIdle"
                }
                low to up
            }
        }

        val lowClip = animLib.getClip(isFemale, lowClipName)
        val upClip = animLib.getClip(isFemale, upClipName)

        // Reset nodes to rest TRS and apply clip rotations
        for (i in model.nodes.indices) {
            val n = model.nodes[i]
            nodeLocalT[i].copy(n.localT)
            nodeLocalR[i].copy(n.localR)
            nodeLocalS[i].copy(n.localS)

            val clip = if (upperBones.contains(n.name) || n.name.startsWith("Index") || n.name.startsWith("Thumb") || n.name.startsWith("Pinky") || n.name.startsWith("Middle") || n.name.startsWith("Ring")) {
                upClip
            } else {
                lowClip
            }
            if (clip != null) {
                val sampleT = if (input.mode == "dead") min(animTime, clip.dur) else animTime
                if (clip.sampleQuat(n.name, sampleT, tmpQ)) {
                    nodeLocalR[i].copy(tmpQ)
                }
                if (n.name == "Hips" && clip.sampleBodyPos(sampleT, tmpV)) {
                    nodeLocalT[i].copy(tmpV)
                }
            }
        }

        // Aim pitch & recoil offset on upper spine/arms for combat readiness
        if (input.mode != "dead" && input.mode != "lobby") {
            applyTorsoPitch(input.pitch * 0.45f - input.recoil * 0.18f)
        }

        // Propagate hierarchy
        val torsoTilt = Quat().setFromAxisAngle(1f, 0f, 0f, leanPitch)
        val rootWithLean = FloatArray(16)
        val leanMat = FloatArray(16)
        val yLift = if (input.mode == "dead") 0.16f else if (input.mode == "drop") 0.9f else lerpF(0f, 0.25f, proneS)
        Mat4Util.composeTRS(0f, yLift, 0f, torsoTilt.x, torsoTilt.y, torsoTilt.z, torsoTilt.w, 1f, 1f, 1f, leanMat)
        Mat4Util.mul(rootWithLean, 0, rootMatrix, 0, leanMat, 0)

        val localMat = FloatArray(16)
        fun visit(idx: Int, parentMat: FloatArray) {
            val t = nodeLocalT[idx]; val r = nodeLocalR[idx]; val s = nodeLocalS[idx]
            Mat4Util.composeTRS(t.x, t.y, t.z, r.x, r.y, r.z, r.w, s.x, s.y, s.z, localMat)
            Mat4Util.mul(nodeWorld[idx], 0, parentMat, 0, localMat, 0)
            for (c in model.nodes[idx].children) visit(c, nodeWorld[idx])
        }
        for (r in model.rootNodes) {
            if (r in model.nodes.indices) visit(r, rootWithLean)
        }

        // Populate skin matrices for shader
        if (model.skins.isNotEmpty()) {
            val skin = model.skins[0]
            val count = min(skin.joints.size, 64)
            for (j in 0 until count) {
                val jNode = skin.joints[j]
                Mat4Util.mul(boneMatrices, j * 16, nodeWorld[jNode], 0, skin.inverseBindMatrices, j * 16)
            }
        }
    }

    private fun applyTorsoPitch(angle: Float) {
        if (abs(angle) < 0.005f) return
        val qAdd = Quat().setFromAxisAngle(1f, 0f, 0f, angle * 0.5f)
        nodeByName["Chest"]?.let { nodeLocalR[it].mul(qAdd).normalize() }
        nodeByName["UpperArm.R"]?.let { nodeLocalR[it].mul(qAdd).normalize() }
        nodeByName["UpperArm.L"]?.let { nodeLocalR[it].mul(qAdd).normalize() }
    }

    fun getBoneWorldMatrix(name: String): FloatArray? {
        val idx = nodeByName[name] ?: return null
        return nodeWorld[idx]
    }

    fun getBoneWorldPos(name: String, out: Vec3): Boolean {
        val m = getBoneWorldMatrix(name) ?: return false
        out.set(m[12], m[13], m[14])
        return true
    }
}
