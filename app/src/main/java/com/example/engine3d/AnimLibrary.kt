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

class AnimLibrary(private val assets: AssetManager) {
    @Volatile var maleClips: Map<String, AnimClip> = emptyMap()
        private set
    @Volatile var femaleClips: Map<String, AnimClip> = emptyMap()
        private set
    @Volatile private var loaded = false
    private val loadLock = Any()

    fun isLoaded(): Boolean = loaded

    fun preloadAll() {
        if (loaded) return
        synchronized(loadLock) {
            if (loaded) return
            val male = runCatching { loadAnimJson(assets, "models/anims/anims.json") }.getOrDefault(emptyMap())
            val female = runCatching { loadAnimJson(assets, "models/anims/anims_f.json") }.getOrDefault(emptyMap())
            maleClips = male
            femaleClips = female
            loaded = true
        }
    }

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
    val isDualPistol: Boolean = false,
    val dodgeTilt: Float = 0f,
    val timeSec: Float = 0f,
    val deadTimeSec: Float = 0f,
    val meleeSwing: Float = 0f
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
    private val tmpQ2 = Quat()
    private val tmpV = Vec3()
    private val upperBones = setOf(
        "Abdomen", "Torso", "Chest", "Neck", "Head",
        "Shoulder.L", "UpperArm.L", "LowerArm.L", "Wrist.L",
        "Shoulder.R", "UpperArm.R", "LowerArm.R", "Wrist.R"
    )

    var leanPitch: Float = 0f
    var proneS: Float = 0f
    var animTime: Float = (Math.random() * 2.0).toFloat()
    private val thighLenL: Float
    private val legLenL: Float
    private val legLenR: Float
    private val ibmMat3 = HashMap<String, FloatArray>()
    private val restMat3 = HashMap<String, FloatArray>()

    init {
        for (i in model.nodes.indices) {
            nodeByName[model.nodes[i].name] = i
        }
        val bindWorld = Array(model.nodes.size) { FloatArray(16) }
        val ident = FloatArray(16).also { Mat4Util.identity(it) }
        val locM = FloatArray(16)
        fun visitBind(idx: Int, parentMat: FloatArray) {
            val n = model.nodes[idx]
            Mat4Util.composeTRS(
                n.localT.x, n.localT.y, n.localT.z,
                n.localR.x, n.localR.y, n.localR.z, n.localR.w,
                n.localS.x, n.localS.y, n.localS.z, locM
            )
            Mat4Util.mul(bindWorld[idx], 0, parentMat, 0, locM, 0)
            for (c in n.children) visitBind(c, bindWorld[idx])
        }
        for (r in model.rootNodes) {
            if (r in model.nodes.indices) visitBind(r, ident)
        }
        val defaultShin = if (isFemale) 0.5348f else 0.5111f
        val defaultThigh = if (isFemale) 0.450f else 0.433f
        fun measureDist(a: String, b: String, fallback: Float): Float {
            val ia = nodeByName[a] ?: return fallback
            val ib = nodeByName[b] ?: return fallback
            val ma = bindWorld[ia]; val mb = bindWorld[ib]
            val dx = mb[12] - ma[12]; val dy = mb[13] - ma[13]; val dz = mb[14] - ma[14]
            val d = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
            return if (d in 0.25f..0.85f) d else fallback
        }
        thighLenL = measureDist("UpperLeg.L", "LowerLeg.L", defaultThigh)
        legLenL = measureDist("LowerLeg.L", "Foot.L", defaultShin)
        legLenR = measureDist("LowerLeg.R", "Foot.R", defaultShin)

        if (model.skins.isNotEmpty()) {
            val skin = model.skins[0]
            val legNames = setOf("UpperLeg.L", "LowerLeg.L", "Foot.L", "UpperLeg.R", "LowerLeg.R", "Foot.R")
            for (j in skin.joints.indices) {
                val bName = model.nodes[skin.joints[j]].name
                if (bName in legNames) {
                    val m3 = extractMat3(skin.inverseBindMatrices, j * 16)
                    ibmMat3[bName] = m3
                    restMat3[bName] = invertMat3(m3)
                }
            }
        }
    }

    private fun isFingerBone(name: String): Boolean =
        name.startsWith("Index") || name.startsWith("Thumb") ||
            name.startsWith("Pinky") || name.startsWith("Middle") || name.startsWith("Ring")

    fun update(dt: Float, input: PoseInput, rootMatrix: FloatArray) {
        animTime += dt
        val isDropOrProne = input.mode == "drop" || (input.stance == 2 && input.mode == "normal")
        proneS = lerpF(proneS, if (isDropOrProne) 1f else 0f, min(1f, dt * 6f))
        val targetLean = when (input.mode) {
            "drop" -> (if (input.dive) 1.55f else 1.25f) * proneS
            "jet" -> (0.35f * min(1f, input.speed / 4f) + 0.12f)
            "chute" -> 0.08f
            "dead" -> 0f // "death" clip already collapses character onto ground y~0.02..0.12
            "lobby" -> 0f
            else -> 1.45f * proneS
        }
        leanPitch = if (input.mode == "dead" || input.mode == "lobby") {
            targetLean
        } else {
            lerpF(leanPitch, targetLean, min(1f, dt * 8f))
        }

        val isMeleeSwinging = input.holdType == "melee" && input.meleeSwing > 0.01f
        val (lowClipName, upClipName) = when (input.mode) {
            "dead" -> "death" to "death"
            "plane" -> (if (input.speed > 0.2f) "walk" else "idle") to (if (input.holdType == "melee") "knifeIdle" else "pistolIdle")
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
                    input.sprint && input.speed > 2.5f -> "sprint"
                    input.speed > 5.8f -> "sprint"
                    input.speed > 2.2f -> "jog"
                    input.speed > 0.2f -> "walk"
                    else -> "idle"
                }
                val up = when {
                    input.reloadFrac >= 0f -> "pistolReload"
                    isMeleeSwinging -> "knifeAttack"
                    input.holdType == "melee" -> "knifeIdle"
                    input.ads || input.recoil > 0.05f -> "pistolAim"
                    input.sprint && input.speed > 2.5f -> "sprint"
                    input.holdType == "rifle" || input.holdType == "long" || input.holdType == "heavy" || input.holdType == "launcher" -> "pistolAim"
                    else -> "pistolIdle"
                }
                low to up
            }
        }

        val lowClip = animLib.getClip(isFemale, lowClipName)
        val upClip = animLib.getClip(isFemale, upClipName)
        val canAimPitchBlend = input.mode != "dead" && input.mode != "lobby" && input.mode != "drop" &&
            (upClipName == "pistolAim" || upClipName == "pistolIdle" || upClipName == "railIdle" || upClipName == "pistolReload" || upClipName == "knifeIdle" || upClipName == "knifeAttack")
        val pitchDelta = (input.pitch + input.recoil * 0.14f).coerceIn(-1.2f, 1.2f)
        val pitchClip = if (canAimPitchBlend && abs(pitchDelta) > 0.02f) {
            animLib.getClip(isFemale, if (pitchDelta > 0f) "pistolAimUp" else "pistolAimDown")
        } else null
        val pitchBlend = (abs(pitchDelta) / 1.1f).coerceIn(0f, 1f)

        // When dual-pistol aiming/idling, copy right arm into left arm before propagating
        val mirrorLeftArm = input.isDualPistol && input.mode != "dead" && input.mode != "drop" && input.holdType == "pistol"

        // Reset nodes to rest TRS and apply clip rotations cleanly on exact bone names
        for (i in model.nodes.indices) {
            val n = model.nodes[i]
            nodeLocalT[i].copy(n.localT)
            nodeLocalR[i].copy(n.localR)
            nodeLocalS[i].copy(n.localS)

            val isUpper = upperBones.contains(n.name) || isFingerBone(n.name)
            val clip = if (isUpper) upClip else lowClip
            if (clip != null) {
                val sampleT = when {
                    input.mode == "dead" -> min(input.deadTimeSec.coerceAtLeast(0f), clip.dur * 0.995f)
                    isUpper && isMeleeSwinging -> ((1f - input.meleeSwing).coerceIn(0f, 1f)) * clip.dur * 0.96f
                    else -> animTime
                }
                if (clip.sampleQuat(n.name, sampleT, tmpQ)) {
                    nodeLocalR[i].copy(tmpQ)
                    if (isUpper && pitchClip != null && pitchBlend > 0.01f && pitchClip.sampleQuat(n.name, sampleT, tmpQ2)) {
                        Quat.slerp(nodeLocalR[i], tmpQ2, pitchBlend, nodeLocalR[i])
                    }
                }
                // Quaternius anims.json "body" track encodes Body's local translation, NEVER Hips!
                if (n.name == "Body" && clip.sampleBodyPos(sampleT, tmpV)) {
                    nodeLocalT[i].copy(tmpV)
                }
            }
        }

        if (mirrorLeftArm) {
            // Un-twist chest slightly and raise left shoulder/arm forward to match right-hand aim
            nodeByName["UpperArm.L"]?.let { idx ->
                val clipSrc = pitchClip ?: upClip
                clipSrc?.let {
                    if (upClip != null && upClip.sampleQuat("UpperArm.R", animTime, tmpQ)) {
                        nodeLocalR[idx].set(tmpQ.x, tmpQ.y, -tmpQ.z, tmpQ.w).normalize()
                    }
                }
            }
            nodeByName["LowerArm.L"]?.let { idx ->
                upClip?.sampleQuat("LowerArm.R", animTime, tmpQ)?.let {
                    nodeLocalR[idx].set(tmpQ.x, -tmpQ.y, -tmpQ.z, tmpQ.w).normalize()
                }
            }
            nodeByName["Wrist.L"]?.let { idx ->
                upClip?.sampleQuat("Wrist.R", animTime, tmpQ)?.let {
                    nodeLocalR[idx].set(tmpQ.x, -tmpQ.y, -tmpQ.z, tmpQ.w).normalize()
                }
            }
        }

        // Propagate hierarchy (apply leanPitch + dodgeTilt)
        val torsoTilt = Quat().setFromEulerYXZ(leanPitch, 0f, input.dodgeTilt)
        val rootWithLean = FloatArray(16)
        val leanMat = FloatArray(16)
        val yLift = when {
            input.mode == "dead" || input.mode == "lobby" -> 0f
            input.mode == "drop" -> 0.9f
            else -> lerpF(0f, 0.25f, proneS)
        }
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

        // Mirror Right Leg articulation onto Left Leg half-cycle out of phase during locomotion
        // (anims.json Left Leg keeps ~60deg idle twist & stiff knee frames while Right Leg is clean)
        if (lowClip != null && (lowClipName == "walk" || lowClipName == "jog" || lowClipName == "sprint" || lowClipName == "crouchWalk")) {
            applyMirroredLeftLeg(lowClip, rootWithLean)
        }

        // Foot.L & Foot.R are IK root-children in Quaternius GLBs with no translation tracks in anims.json.
        // Pin them to the distal tips of LowerLeg.L / LowerLeg.R so feet never stretch during animations.
        anchorFootToLowerLeg("LowerLeg.L", "Foot.L", legLenL)
        anchorFootToLowerLeg("LowerLeg.R", "Foot.R", legLenR)

        // Keep shoe soles flush with ground/pedestal on standing/walking poses
        if (input.mode == "lobby" || input.mode == "plane" || (input.mode == "normal" && input.ground && input.stance < 2)) {
            val flY = nodeByName["Foot.L"]?.let { nodeWorld[it][13] } ?: Float.MAX_VALUE
            val frY = nodeByName["Foot.R"]?.let { nodeWorld[it][13] } ?: Float.MAX_VALUE
            val minAnkle = min(flY, frY)
            if (minAnkle < Float.MAX_VALUE * 0.5f) {
                val ankleRelY = minAnkle - rootMatrix[13]
                val soleLift = (0.026f - ankleRelY).coerceIn(0f, 0.08f)
                if (soleLift > 0.001f) {
                    for (m in nodeWorld) m[13] += soleLift
                }
            }
        }

        // If dual pistol is active, re-orient LowerArm.L & Wrist.L in world space so left pistol aims straight forward alongside right pistol
        if (mirrorLeftArm) {
            alignDualLeftHandToRight(rootMatrix)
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

    private fun applyMirroredLeftLeg(clip: AnimClip, rootWithLean: FloatArray) {
        val ulIdx = nodeByName["UpperLeg.L"] ?: return
        val llIdx = nodeByName["LowerLeg.L"] ?: return
        val flIdx = nodeByName["Foot.L"] ?: return
        val ibmUR = ibmMat3["UpperLeg.R"] ?: return
        val ibmLR = ibmMat3["LowerLeg.R"] ?: return
        val ibmFR = ibmMat3["Foot.R"] ?: return
        val restUL = restMat3["UpperLeg.L"] ?: return
        val restLL = restMat3["LowerLeg.L"] ?: return
        val restFL = restMat3["Foot.L"] ?: return

        val tOpp = animTime + clip.dur * 0.5f
        val qUR = Quat(); val qLR = Quat(); val qFR = Quat()
        if (!clip.sampleQuat("UpperLeg.R", tOpp, qUR)) return
        if (!clip.sampleQuat("LowerLeg.R", tOpp, qLR)) return
        if (!clip.sampleQuat("Foot.R", tOpp, qFR)) return

        val cRoot = nodeByName["Root"]?.let { quatToMat3(nodeLocalR[it]) } ?: identMat3()
        val cBody = nodeByName["Body"]?.let { quatToMat3(nodeLocalR[it]) } ?: identMat3()
        val cUR = mulMat3(mulMat3(cRoot, cBody), quatToMat3(qUR))
        val cLR = mulMat3(cUR, quatToMat3(qLR))
        val cFR = mulMat3(cRoot, quatToMat3(qFR))
        val rootLean3 = extractMat3(rootWithLean, 0)

        fun applySide(cR: FloatArray, ibmR: FloatArray, restL: FloatArray, targetNodeIdx: Int) {
            val bmR = mulMat3(cR, ibmR)
            val bmL = floatArrayOf(
                bmR[0], -bmR[1], -bmR[2],
                -bmR[3], bmR[4], bmR[5],
                -bmR[6], bmR[7], bmR[8]
            )
            val wL = mulMat3(rootLean3, mulMat3(bmL, restL))
            val dst = nodeWorld[targetNodeIdx]
            dst[0] = wL[0]; dst[1] = wL[1]; dst[2] = wL[2]
            dst[4] = wL[3]; dst[5] = wL[4]; dst[6] = wL[5]
            dst[8] = wL[6]; dst[9] = wL[7]; dst[10] = wL[8]
        }

        applySide(cUR, ibmUR, restUL, ulIdx)
        applySide(cLR, ibmLR, restLL, llIdx)
        applySide(cFR, ibmFR, restFL, flIdx)

        val ulM = nodeWorld[ulIdx]
        val llM = nodeWorld[llIdx]
        llM[12] = ulM[12] + ulM[4] * thighLenL
        llM[13] = ulM[13] + ulM[5] * thighLenL
        llM[14] = ulM[14] + ulM[6] * thighLenL
    }

    private fun extractMat3(m4: FloatArray, off: Int): FloatArray = floatArrayOf(
        m4[off + 0], m4[off + 1], m4[off + 2],
        m4[off + 4], m4[off + 5], m4[off + 6],
        m4[off + 8], m4[off + 9], m4[off + 10]
    )

    private fun identMat3(): FloatArray = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

    private fun quatToMat3(q: Quat): FloatArray {
        val x2 = q.x + q.x; val y2 = q.y + q.y; val z2 = q.z + q.z
        val xx = q.x * x2; val xy = q.x * y2; val xz = q.x * z2
        val yy = q.y * y2; val yz = q.y * z2; val zz = q.z * z2
        val wx = q.w * x2; val wy = q.w * y2; val wz = q.w * z2
        return floatArrayOf(
            1f - (yy + zz), xy + wz, xz - wy,
            xy - wz, 1f - (xx + zz), yz + wx,
            xz + wy, yz - wx, 1f - (xx + yy)
        )
    }

    private fun mulMat3(a: FloatArray, b: FloatArray): FloatArray = floatArrayOf(
        a[0] * b[0] + a[3] * b[1] + a[6] * b[2],
        a[1] * b[0] + a[4] * b[1] + a[7] * b[2],
        a[2] * b[0] + a[5] * b[1] + a[8] * b[2],
        a[0] * b[3] + a[3] * b[4] + a[6] * b[5],
        a[1] * b[3] + a[4] * b[4] + a[7] * b[5],
        a[2] * b[3] + a[5] * b[4] + a[8] * b[5],
        a[0] * b[6] + a[3] * b[7] + a[6] * b[8],
        a[1] * b[6] + a[4] * b[7] + a[7] * b[8],
        a[2] * b[6] + a[5] * b[7] + a[8] * b[8]
    )

    private fun invertMat3(m: FloatArray): FloatArray {
        val c00 = m[4] * m[8] - m[7] * m[5]
        val c01 = -(m[3] * m[8] - m[6] * m[5])
        val c02 = m[3] * m[7] - m[6] * m[4]
        val det = m[0] * c00 + m[1] * c01 + m[2] * c02
        if (abs(det) < 1e-6f) return identMat3()
        val inv = 1f / det
        return floatArrayOf(
            c00 * inv,
            -(m[1] * m[8] - m[7] * m[2]) * inv,
            (m[1] * m[5] - m[4] * m[2]) * inv,
            c01 * inv,
            (m[0] * m[8] - m[6] * m[2]) * inv,
            -(m[0] * m[5] - m[3] * m[2]) * inv,
            c02 * inv,
            -(m[0] * m[7] - m[6] * m[1]) * inv,
            (m[0] * m[4] - m[3] * m[1]) * inv
        )
    }

    private fun anchorFootToLowerLeg(legName: String, footName: String, shinLen: Float) {
        val legIdx = nodeByName[legName] ?: return
        val footIdx = nodeByName[footName] ?: return
        val legM = nodeWorld[legIdx]
        val footM = nodeWorld[footIdx]
        footM[12] = legM[12] + legM[4] * shinLen
        footM[13] = legM[13] + legM[5] * shinLen
        footM[14] = legM[14] + legM[6] * shinLen
    }

    private fun alignDualLeftHandToRight(rootMatrix: FloatArray) {
        val wlIdx = nodeByName["Wrist.L"] ?: return
        val wrIdx = nodeByName["Wrist.R"] ?: return
        val ualIdx = nodeByName["UpperArm.L"] ?: return
        val lalIdx = nodeByName["LowerArm.L"] ?: return

        val wrMat = nodeWorld[wrIdx]
        val ualMat = nodeWorld[ualIdx]
        val lalMat = nodeWorld[lalIdx]
        val wlMat = nodeWorld[wlIdx]

        val sx = ualMat[12]; val sy = ualMat[13]; val sz = ualMat[14]
        val charFwdX = rootMatrix[8]; val charFwdY = rootMatrix[9]; val charFwdZ = rootMatrix[10]
        val charLeftX = rootMatrix[0]; val charLeftY = rootMatrix[1]; val charLeftZ = rootMatrix[2]

        // Target left wrist at same forward/vertical aim reach as right wrist, offset to left shoulder line
        val wx = sx + charFwdX * 0.34f + charLeftX * 0.02f
        val wy = wrMat[13]
        val wz = sz + charFwdZ * 0.34f + charLeftZ * 0.02f

        // 2-bone geometric elbow placement
        val dx = wx - sx; val dy = wy - sy; val dz = wz - sz
        val d = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz).coerceIn(0.05f, 0.43f)
        val l1 = 0.217f; val l2 = 0.236f
        val along = ((l1 * l1 - l2 * l2 + d * d) / (2f * d)).coerceIn(0.02f, l1)
        val perp = kotlin.math.sqrt((l1 * l1 - along * along).coerceAtLeast(0.001f))
        val dirX = dx / d; val dirY = dy / d; val dirZ = dz / d
        // Elbow bends downward (-Y) and slightly outward (+charLeft)
        var bX = charLeftX * 0.35f; var bY = -0.94f; var bZ = charLeftZ * 0.35f
        val proj = bX * dirX + bY * dirY + bZ * dirZ
        bX -= dirX * proj; bY -= dirY * proj; bZ -= dirZ * proj
        val bLen = kotlin.math.sqrt(bX * bX + bY * bY + bZ * bZ).coerceAtLeast(1e-4f)
        val ex = sx + dirX * along + (bX / bLen) * perp
        val ey = sy + dirY * along + (bY / bLen) * perp
        val ez = sz + dirZ * along + (bZ / bLen) * perp

        fun orientAlongY(mat: FloatArray, px: Float, py: Float, pz: Float, tx: Float, ty: Float, tz: Float, hintX: Float, hintY: Float, hintZ: Float) {
            var yx = tx - px; var yy = ty - py; var yz = tz - pz
            val yl = kotlin.math.sqrt(yx * yx + yy * yy + yz * yz).coerceAtLeast(1e-4f)
            yx /= yl; yy /= yl; yz /= yl
            // x = y cross hint
            var xx = yy * hintZ - yz * hintY
            var xy = yz * hintX - yx * hintZ
            var xz = yx * hintY - yy * hintX
            val xl = kotlin.math.sqrt(xx * xx + xy * xy + xz * xz).coerceAtLeast(1e-4f)
            xx /= xl; xy /= xl; xz /= xl
            val zx = xx * yy - xy * yx
            val zy = xy * yz - xz * yy
            val zz = xz * yx - xx * yz
            mat[0] = xx; mat[1] = xy; mat[2] = xz; mat[3] = 0f
            mat[4] = yx; mat[5] = yy; mat[6] = yz; mat[7] = 0f
            mat[8] = zx; mat[9] = zy; mat[10] = zz; mat[11] = 0f
            mat[12] = px; mat[13] = py; mat[14] = pz; mat[15] = 1f
        }

        orientAlongY(ualMat, sx, sy, sz, ex, ey, ez, charFwdX, charFwdY, charFwdZ)
        orientAlongY(lalMat, ex, ey, ez, wx, wy, wz, charFwdX, charFwdY, charFwdZ)

        // Mirror Wrist.R's world aim axes onto Wrist.L so qPalmL aligns gun straight forward & upright
        wlMat[0] = -wrMat[0]; wlMat[1] = -wrMat[1]; wlMat[2] = -wrMat[2]; wlMat[3] = 0f
        wlMat[4] = wrMat[4];  wlMat[5] = wrMat[5];  wlMat[6] = wrMat[6];  wlMat[7] = 0f
        wlMat[8] = -wrMat[8]; wlMat[9] = -wrMat[9]; wlMat[10] = -wrMat[10]; wlMat[11] = 0f
        wlMat[12] = wx; wlMat[13] = wy; wlMat[14] = wz; wlMat[15] = 1f

        // Re-propagate finger children of Wrist.L
        val localMat = FloatArray(16)
        fun visitChild(idx: Int, parentMat: FloatArray) {
            val t = nodeLocalT[idx]; val r = nodeLocalR[idx]; val s = nodeLocalS[idx]
            Mat4Util.composeTRS(t.x, t.y, t.z, r.x, r.y, r.z, r.w, s.x, s.y, s.z, localMat)
            Mat4Util.mul(nodeWorld[idx], 0, parentMat, 0, localMat, 0)
            for (c in model.nodes[idx].children) visitChild(c, nodeWorld[idx])
        }
        for (c in model.nodes[wlIdx].children) visitChild(c, wlMat)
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

    companion object {
        // Exact Quaternius Wrist.R -> weapon frame:
        // R_x(+90°) * R_z(+90°) maps Gun(-Z barrel, +Y up, +X right) onto Wrist.R(+Y fingers, -X thumbUp, +Z backOfHandRight)
        val PALM_QUAT_RIGHT = Quat(0.5f, -0.5f, 0.5f, 0.5f)
        // Mirrors onto Wrist.L (+Y fingers, +X thumbUp, -Z backOfHandLeft)
        val PALM_QUAT_LEFT = Quat(0.5f, 0.5f, -0.5f, 0.5f)

        fun computeHandAttachMatrix(
            wristMatrix: FloatArray,
            isLeftHand: Boolean,
            outAttachMat: FloatArray
        ) {
            val qPalm = if (isLeftHand) PALM_QUAT_LEFT else PALM_QUAT_RIGHT
            val localAttach = FloatArray(16)
            Mat4Util.composeTRS(0f, 0.045f, 0f, qPalm.x, qPalm.y, qPalm.z, qPalm.w, 1f, 1f, 1f, localAttach)
            Mat4Util.mul(outAttachMat, 0, wristMatrix, 0, localAttach, 0)
        }
    }
}
