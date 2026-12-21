package com.example.engine3d

import android.content.res.AssetManager
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import com.example.data.GameCatalog
import com.example.data.LookConfig
import com.example.game.RenderSceneSnapshot
import com.example.math.Mat4Util
import com.example.math.Quat
import com.example.math.Vec3
import com.example.math.lerpF
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.*

class GlesRenderer(
    private val assets: AssetManager,
    private val glbLoader: GlbLoader,
    val animLibrary: AnimLibrary
) : GLSurfaceView.Renderer {

    @Volatile
    var snapshotProvider: () -> RenderSceneSnapshot? = { null }

    @Volatile
    var onRequestAssetPreload: ((String) -> Unit)? = null

    @Volatile
    var loadedMapModel: GlbModel? = null
    @Volatile
    var loadedMapIndex: Int = -1

    private val meshRenderer = GlbRendererHelper()
    private var skyProg = 0
    private var uSkyProj = -1
    private var uSkyViewRot = -1
    private var uSkyTop = -1
    private var uSkyHorizon = -1
    private var uSkyGround = -1
    private var uSkySun = -1
    private var uSkyTime = -1

    private var width = 1280
    private var height = 720

    // Cached GLB models loaded lazily on background thread (non-blocking in lobby)
    private val charModels = HashMap<Int, GlbModel>()
    private val weaponModels = HashMap<Int, GlbModel>()
    private val pendingAssetRequests = java.util.Collections.synchronizedSet(HashSet<String>())
    @Volatile private var chestModel: GlbModel? = null
    @Volatile private var jetpackModel: GlbModel? = null
    @Volatile private var cargoModel: GlbModel? = null
    @Volatile private var parachuteModel: GlbModel? = null
    @Volatile private var firstFrameReady = false

    private var lobbyPose: ActorPose? = null
    private var lobbyCharLoaded = -1
    private val fighterPoses = HashMap<Int, ActorPose>()
    private val poseCharIndex = HashMap<Int, Int>()
    private var lastTimeNs = System.nanoTime()

    // Procedural meshes
    private val boxMesh = PrimitiveFactory.createBox(1f, 1f, 1f)
    private val cylMesh = PrimitiveFactory.createCylinder(1f, 1f, 1f, 32, true)
    private val closedCylMesh = PrimitiveFactory.createCylinder(1f, 1f, 1f, 20, false)
    private val ringMesh = PrimitiveFactory.createRing(0.84f, 1.0f, 32)
    private val sphereMesh = PrimitiveFactory.createSphere(1f, 10, 14)

    private val projMat = FloatArray(16)
    private val viewMat = FloatArray(16)
    private val viewRotMat = FloatArray(16)
    private val viewProjMat = FloatArray(16)
    private val modelMat = FloatArray(16)
    private val tmpM1 = FloatArray(16)
    private val tmpM2 = FloatArray(16)

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glClearColor(0.08f, 0.04f, 0.22f, 1f)

        meshRenderer.initProgram()
        skyProg = GlesShaders.compileProgram(GlesShaders.SKY_VERT, GlesShaders.SKY_FRAG)
        uSkyProj = GLES30.glGetUniformLocation(skyProg, "uProj")
        uSkyViewRot = GLES30.glGetUniformLocation(skyProg, "uViewRot")
        uSkyTop = GLES30.glGetUniformLocation(skyProg, "uTop")
        uSkyHorizon = GLES30.glGetUniformLocation(skyProg, "uHorizon")
        uSkyGround = GLES30.glGetUniformLocation(skyProg, "uGround")
        uSkySun = GLES30.glGetUniformLocation(skyProg, "uSunDir")
        uSkyTime = GLES30.glGetUniformLocation(skyProg, "uTime")

        // Never block onSurfaceCreated with synchronous GLB file I/O;
        // props are preloaded on Dispatchers.IO and resolved lazily when ready.
        firstFrameReady = false
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        this.width = width.coerceAtLeast(1)
        this.height = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, this.width, this.height)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        val dt = ((now - lastTimeNs) / 1e9f).coerceIn(0.001f, 0.05f)
        lastTimeNs = now

        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        // Swap the very first frame immediately so SurfaceSyncGroup(SurfaceView) completes well under 1000ms.
        if (!firstFrameReady) {
            firstFrameReady = true
            return
        }
        val snap = snapshotProvider() ?: return

        val mapDef = GameCatalog.MAPS.getOrElse(snap.mapIndex) { GameCatalog.MAPS[0] }
        val skyRgb = hexToRgb(mapDef.skyColor)
        val topRgb = hexToRgb(mapDef.topColor)
        val grRgb = hexToRgb(mapDef.groundColor)
        val fogRgb = hexToRgb(mapDef.fogColor)
        val sunDir = Vec3(mapDef.sunDir[0], mapDef.sunDir[1], mapDef.sunDir[2]).normalize()
        val sunArr = floatArrayOf(sunDir.x, sunDir.y, sunDir.z)

        val aspect = width.toFloat() / height.toFloat()
        if (snap.isLobby) {
            if (fighterPoses.isNotEmpty()) {
                fighterPoses.clear()
                poseCharIndex.clear()
            }
            renderLobbyShowcase(snap, dt, aspect, skyRgb, topRgb, grRgb, fogRgb, sunArr)
        } else {
            renderWorldMatch(snap, dt, aspect, skyRgb, topRgb, grRgb, fogRgb, sunArr)
        }
    }

    private fun renderLobbyShowcase(
        snap: RenderSceneSnapshot,
        dt: Float,
        aspect: Float,
        skyRgb: FloatArray,
        topRgb: FloatArray,
        grRgb: FloatArray,
        fogRgb: FloatArray,
        sunArr: FloatArray
    ) {
        val camDist = snap.lobbyOrbitZoom.coerceIn(2.6f, 6.5f)
        val sinY = sin(snap.lobbyOrbitYaw)
        val cosY = cos(snap.lobbyOrbitYaw)
        val shiftX = cosY * snap.lobbyOffsetRight
        val shiftZ = -sinY * snap.lobbyOffsetRight
        val camX = sinY * camDist + shiftX
        val camZ = cosY * camDist + shiftZ
        val camY = 1.45f
        Mat4Util.perspective(38f, aspect, 0.1f, 160f, projMat)
        Mat4Util.lookAt(camX, camY, camZ, shiftX, 1.0f, shiftZ, 0f, 1f, 0f, viewMat)
        Mat4Util.mul(viewProjMat, 0, projMat, 0, viewMat, 0)

        drawSky(topRgb, skyRgb, grRgb, sunArr, snap.timeSec)

        meshRenderer.beginPass(
            viewProjMat,
            floatArrayOf(camX, camY, camZ),
            sunArr, skyRgb, grRgb, fogRgb,
            40f, 140f, false,
            timeSec = snap.timeSec
        )

        // Rotating lobby pedestal + spokes + neon ring
        val pedSpin = snap.timeSec * 0.45f
        val qPed = Quat().setFromAxisAngle(0f, 1f, 0f, pedSpin)
        Mat4Util.composeTRS(0f, -0.15f, 0f, qPed.x, qPed.y, qPed.z, qPed.w, 1.45f, 0.3f, 1.45f, modelMat)
        meshRenderer.drawSimpleMesh(closedCylMesh, modelMat, floatArrayOf(0.14f, 0.10f, 0.38f, 1f))
        Mat4Util.composeTRS(0f, -0.02f, 0f, qPed.x, qPed.y, qPed.z, qPed.w, 1.12f, 0.08f, 1.12f, modelMat)
        meshRenderer.drawSimpleMesh(closedCylMesh, modelMat, floatArrayOf(0.20f, 0.16f, 0.48f, 1f))
        for (i in 0 until 4) {
            val qSpoke = Quat().setFromAxisAngle(0f, 1f, 0f, pedSpin + i * (PI.toFloat() * 0.5f))
            Mat4Util.composeTRS(0f, 0.01f, 0f, qSpoke.x, qSpoke.y, qSpoke.z, qSpoke.w, 2.55f, 0.025f, 0.06f, modelMat)
            meshRenderer.drawSimpleMesh(boxMesh, modelMat, floatArrayOf(0.22f, 0.88f, 1f, 1f), floatArrayOf(0.08f, 0.38f, 0.52f))
        }
        Mat4Util.composeTRS(0f, 0.018f, 0f, qPed.x, qPed.y, qPed.z, qPed.w, 1.38f, 1f, 1.38f, modelMat)
        meshRenderer.drawSimpleMesh(ringMesh, modelMat, floatArrayOf(0.21f, 0.88f, 1f, 1f), floatArrayOf(0.1f, 0.45f, 0.6f), doubleSided = true)

        // Draw character on pedestal (non-blocking cache lookup so GL thread never stalls SurfaceSyncGroup)
        val charIdx = snap.lobbyCharIndex.coerceIn(0, GameCatalog.CHAR_MODELS.lastIndex)
        val cModel = getOrLoadChar(charIdx, allowBlockingLoad = false)
        if (cModel != null) {
            if (lobbyPose == null || lobbyCharLoaded != charIdx) {
                lobbyCharLoaded = charIdx
                lobbyPose = ActorPose(cModel, animLibrary, GameCatalog.CHAR_MODELS[charIdx].isFemale)
            }
            val pose = lobbyPose!!
            val charRoot = FloatArray(16)
            Mat4Util.composeTRS(0f, 0f, 0f, qPed.x, qPed.y, qPed.z, qPed.w, 1f, 1f, 1f, charRoot)
            val wInfo = if (snap.lobbyWeaponId >= 0) GameCatalog.WEAPON_MODELS[snap.lobbyWeaponId] else null
            val hold = if (snap.lobbyWeaponId < 0) "idle" else wInfo?.hold ?: if (snap.lobbyWeaponId in 14..15) "melee" else "rifle"
            val showDual = snap.lobbyDualPistol && hold == "pistol"
            pose.update(
                dt,
                PoseInput(
                    yaw = pedSpin,
                    pitch = 0f,
                    mode = "lobby",
                    holdType = hold,
                    isDualPistol = showDual,
                    recoil = snap.lobbyFirePulse,
                    timeSec = snap.timeSec
                ),
                charRoot
            )
            meshRenderer.setLookUniforms(snap.lobbyLook)
            meshRenderer.drawModel(cModel, charRoot, pose.boneMatrices, applyLookTint = true)
            meshRenderer.clearLookUniforms()

            if (snap.lobbyWeaponId >= 0) {
                // Attach equipped weapon to right hand (and left hand if dual pistol)
                pose.getBoneWorldMatrix("Wrist.R")?.let { wristMat ->
                    drawEquippedWeaponInHand(snap.lobbyWeaponId, wristMat, isLeftHand = false, allowBlockingLoad = false)
                }
                if (showDual) {
                    pose.getBoneWorldMatrix("Wrist.L")?.let { wristLMat ->
                        drawEquippedWeaponInHand(snap.lobbyWeaponId, wristLMat, isLeftHand = true, allowBlockingLoad = false)
                    }
                }
            }
        }
    }

    private fun renderWorldMatch(
        snap: RenderSceneSnapshot,
        dt: Float,
        aspect: Float,
        skyRgb: FloatArray,
        topRgb: FloatArray,
        grRgb: FloatArray,
        fogRgb: FloatArray,
        sunArr: FloatArray
    ) {
        val fwdX = -sin(snap.camYaw) * cos(snap.camPitch)
        val fwdY = sin(snap.camPitch)
        val fwdZ = -cos(snap.camYaw) * cos(snap.camPitch)
        Mat4Util.perspective(snap.camFov, aspect, 0.12f, max(980f, snap.drawDistance + 680f), projMat)
        Mat4Util.lookAt(
            snap.camPos.x, snap.camPos.y, snap.camPos.z,
            snap.camPos.x + fwdX, snap.camPos.y + fwdY, snap.camPos.z + fwdZ,
            0f, 1f, 0f, viewMat
        )
        Mat4Util.mul(viewProjMat, 0, projMat, 0, viewMat, 0)

        drawSky(topRgb, skyRgb, grRgb, sunArr, snap.timeSec)

        val horizonFogRgb = floatArrayOf(
            lerpF(fogRgb[0], skyRgb[0], 0.72f),
            lerpF(fogRgb[1], skyRgb[1], 0.72f),
            lerpF(fogRgb[2], skyRgb[2], 0.72f)
        )
        meshRenderer.beginPass(
            viewProjMat,
            floatArrayOf(snap.camPos.x, snap.camPos.y, snap.camPos.z),
            sunArr, skyRgb, grRgb, horizonFogRgb,
            snap.drawDistance * 0.55f, snap.drawDistance * 1.18f, true,
            timeSec = snap.timeSec
        )

        // Extended horizon ground disc
        Mat4Util.composeTRS(0f, -0.35f, 0f, 0f, 0f, 0f, 1f, 560f, 0.2f, 560f, modelMat)
        meshRenderer.drawSimpleMesh(closedCylMesh, modelMat, floatArrayOf(grRgb[0], grRgb[1], grRgb[2], 1f))

        // Map geometry (includes animated translucent water pass)
        loadedMapModel?.let { mapM ->
            Mat4Util.identity(tmpM1)
            meshRenderer.drawModel(mapM, tmpM1)
        }

        // Cargo plane & cabin interior when local player is aboard
        if (snap.plane.active) {
            val pq = Quat().setFromAxisAngle(0f, 1f, 0f, snap.plane.yaw)
            Mat4Util.composeTRS(
                snap.plane.pos.x, snap.plane.pos.y, snap.plane.pos.z,
                pq.x, pq.y, pq.z, pq.w,
                1.5f, 1.5f, 1.5f, modelMat
            )
            (cargoModel ?: resolveProp("models/vehicles/cargo.glb") { cargoModel = it })
                ?.let { meshRenderer.drawModel(it, modelMat, openCargoDoor = true) }
                ?: meshRenderer.drawSimpleMesh(boxMesh, modelMat, floatArrayOf(0.45f, 0.5f, 0.55f, 1f))

            val localInPlane = snap.fighters.any { it.id == snap.localPlayerId && it.mode == "plane" }
            if (localInPlane) {
                drawCargoBayInterior(snap.plane, pq)
            }
        }

        // Chests
        val activeChestModel = chestModel ?: resolveProp("models/props/chest.glb") { chestModel = it }
        for (c in snap.chests) {
            val cq = Quat().setFromAxisAngle(0f, 1f, 0f, c.yaw)
            Mat4Util.composeTRS(c.pos.x, c.pos.y, c.pos.z, cq.x, cq.y, cq.z, cq.w, 1f, 1f, 1f, modelMat)
            activeChestModel?.let { meshRenderer.drawModel(it, modelMat, chestOpenAngle = c.openAnim * 1.45f) }
                ?: run {
                    Mat4Util.composeTRS(c.pos.x, c.pos.y + 0.35f, c.pos.z, cq.x, cq.y, cq.z, cq.w, 0.9f, 0.65f, 0.6f, modelMat)
                    meshRenderer.drawSimpleMesh(boxMesh, modelMat, if (c.open) floatArrayOf(0.35f, 0.24f, 0.14f, 1f) else floatArrayOf(0.75f, 0.55f, 0.16f, 1f))
                }
        }

        // Team Bases & Flags
        for (b in snap.bases) {
            val rgb = hexToRgb(GameCatalog.TEAM_COLORS[b.team % 3])
            Mat4Util.composeTRS(b.pos.x, b.pos.y + 0.06f, b.pos.z, 0f, 0f, 0f, 1f, 3.6f, 1f, 3.6f, modelMat)
            meshRenderer.drawSimpleMesh(ringMesh, modelMat, floatArrayOf(rgb[0], rgb[1], rgb[2], 0.8f), floatArrayOf(rgb[0] * 0.4f, rgb[1] * 0.4f, rgb[2] * 0.4f), doubleSided = true)
        }
        for (fl in snap.flags) {
            if (fl.state == "scored" || fl.state == "stolen_scored") continue
            val col = if (fl.homeTeam >= 0) GameCatalog.TEAM_COLORS[fl.homeTeam % 3] else 0xFACA15
            val rgb = hexToRgb(col)
            Mat4Util.composeTRS(fl.pos.x, fl.pos.y + 1.4f, fl.pos.z, 0f, 0f, 0f, 1f, 0.08f, 2.8f, 0.08f, modelMat)
            meshRenderer.drawSimpleMesh(closedCylMesh, modelMat, floatArrayOf(0.9f, 0.9f, 0.9f, 1f))
            Mat4Util.composeTRS(fl.pos.x + 0.45f, fl.pos.y + 2.35f, fl.pos.z, 0f, 0f, 0f, 1f, 0.9f, 0.58f, 0.06f, modelMat)
            meshRenderer.drawSimpleMesh(boxMesh, modelMat, floatArrayOf(rgb[0], rgb[1], rgb[2], 1f), floatArrayOf(rgb[0] * 0.35f, rgb[1] * 0.35f, rgb[2] * 0.35f))
        }

        // Fighters (Bots + Other players + Local player in TPS/Plane/Drop/Chute/Dead)
        for (f in snap.fighters) {
            if (f.id == snap.localPlayerId && !snap.isThirdPerson && f.mode == "normal" && f.alive) continue
            val cm = getOrLoadChar(f.charIndex) ?: continue
            var pose = fighterPoses[f.id]
            if (pose == null || poseCharIndex[f.id] != f.charIndex) {
                pose = ActorPose(cm, animLibrary, GameCatalog.CHAR_MODELS[f.charIndex].isFemale)
                fighterPoses[f.id] = pose
                poseCharIndex[f.id] = f.charIndex
            }
            val rq = Quat().setFromAxisAngle(0f, 1f, 0f, f.yaw + PI.toFloat())
            Mat4Util.composeTRS(f.pos.x, f.pos.y, f.pos.z, rq.x, rq.y, rq.z, rq.w, 1f, 1f, 1f, tmpM1)
            val wId = f.activeWeaponId
            val wModel = if (wId >= 0) GameCatalog.WEAPON_MODELS[wId] else null
            val holdStr = wModel?.hold ?: if (f.activeWeaponIsMelee) "melee" else "rifle"
            val isDual = f.dualId > 0 && wId == f.dualId && holdStr == "pistol"
            val isDodging = f.dodgeActiveT > 0f && f.alive
            val dodgeTilt = if (isDodging) sin(f.dodgeOscT) * f.dodgeDir * 0.34f else 0f
            pose.update(
                dt,
                PoseInput(
                    yaw = f.yaw,
                    pitch = f.pitch,
                    speed = hypot(f.vel.x, f.vel.z),
                    stance = f.stance,
                    ground = f.ground,
                    vy = f.vel.y,
                    sprint = f.sprint,
                    ads = f.ads > 0.5f,
                    reloadFrac = f.reloadFrac,
                    mode = if (!f.alive) "dead" else if (f.mode == "normal" && f.jet) "jet" else f.mode,
                    dive = f.dive,
                    jet = f.jet,
                    recoil = if (snap.timeSec - f.lastFireT < 0.14f) 1f else 0f,
                    holdType = holdStr,
                    isDualPistol = isDual,
                    timeSec = snap.timeSec,
                    dodgeTilt = dodgeTilt,
                    deadTimeSec = f.deadT,
                    meleeSwing = f.meleeSwingT
                ),
                tmpM1
            )
            meshRenderer.setLookUniforms(f.look)
            if (isDodging) {
                val blinkAlpha = if (((f.dodgeOscT * 2.2f).toInt() and 1) == 0) 0.22f else 0.72f
                GLES30.glEnable(GLES30.GL_BLEND)
                GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
                meshRenderer.drawModel(cm, tmpM1, pose.boneMatrices, applyLookTint = true, alphaScale = blinkAlpha)
                GLES30.glDisable(GLES30.GL_BLEND)
            } else {
                meshRenderer.drawModel(cm, tmpM1, pose.boneMatrices, applyLookTint = true)
            }
            meshRenderer.clearLookUniforms()

            if (f.alive) {
                if (wId >= 0) {
                    pose.getBoneWorldMatrix("Wrist.R")?.let { wristM ->
                        drawEquippedWeaponInHand(wId, wristM, isLeftHand = false)
                    }
                }
                if (isDual) {
                    pose.getBoneWorldMatrix("Wrist.L")?.let { wristLM ->
                        drawEquippedWeaponInHand(f.dualId, wristLM, isLeftHand = true)
                    }
                }
                if (f.mode == "chute") {
                    (parachuteModel ?: resolveProp("models/vehicles/parachute.glb") { parachuteModel = it })?.let { pm ->
                        Mat4Util.composeTRS(f.pos.x, f.pos.y + 1.25f, f.pos.z, rq.x, rq.y, rq.z, rq.w, 0.58f, 0.58f, 0.58f, modelMat)
                        meshRenderer.drawModel(pm, modelMat)
                    }
                }
                if (f.jet) {
                    (jetpackModel ?: resolveProp("models/props/jetpack.glb") { jetpackModel = it })?.let { jm ->
                        Mat4Util.composeTRS(f.pos.x, f.pos.y + 0.65f, f.pos.z, rq.x, rq.y, rq.z, rq.w, 0.64f, 0.64f, 0.64f, modelMat)
                        meshRenderer.drawModel(jm, modelMat)
                    }
                }
                if (snap.teamMode == 1 && f.mode != "plane") {
                    val tRgb = hexToRgb(GameCatalog.TEAM_COLORS[f.team % GameCatalog.TEAM_COLORS.size])
                    val headBaseY = when (f.stance) {
                        1 -> 1.54f
                        2 -> 0.94f
                        else -> 2.12f
                    }
                    val markerY = f.pos.y + headBaseY + sin(snap.timeSec * 4.5f + f.id) * 0.05f
                    val qMarker = Quat().setFromEulerYXZ(snap.timeSec * 2.2f, 0.785398f, 0.785398f)
                    val mCol = floatArrayOf(tRgb[0], tRgb[1], tRgb[2], 1f)
                    val mEm = floatArrayOf(tRgb[0] * 0.85f, tRgb[1] * 0.85f, tRgb[2] * 0.85f)
                    Mat4Util.composeTRS(f.pos.x, markerY, f.pos.z, qMarker.x, qMarker.y, qMarker.z, qMarker.w, 0.22f, 0.22f, 0.22f, modelMat)
                    meshRenderer.drawSimpleMesh(boxMesh, modelMat, mCol, mEm)
                    Mat4Util.composeTRS(f.pos.x, markerY - 0.16f, f.pos.z, 0f, 0f, 0f, 1f, 0.26f, 1f, 0.26f, modelMat)
                    meshRenderer.drawSimpleMesh(ringMesh, modelMat, floatArrayOf(tRgb[0], tRgb[1], tRgb[2], 0.9f), mEm, doubleSided = true)
                }
            }
        }

        // Translucent / Unlit Dynamic World Objects (Loot, Rockets, Nades, Tracers, Particles, Storm Zone)
        renderDynamicEffects(snap)

        // FPS Viewmodel second depth-cleared pass
        if (!snap.isThirdPerson && !snap.isScopeActive) {
            val localP = snap.fighters.firstOrNull { it.id == snap.localPlayerId }
            if (localP != null && localP.alive && localP.mode == "normal" && snap.fpsWeaponId >= 0) {
                renderFpsViewModel(snap, localP, aspect, sunArr, skyRgb, grRgb, fogRgb)
            }
        }
    }

    private fun renderDynamicEffects(snap: RenderSceneSnapshot) {
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        // Loot pickups
        for (l in snap.loot) {
            val col = when (l.kind) {
                "w" -> GameCatalog.WEAPON_STATS.getOrNull(l.weaponId)?.rarityColorHex ?: 0xFFFFFF
                "ammo" -> 0xFFA500
                "hp" -> 0x4BE06B
                "sh" -> 0x3FA7FF
                else -> 0x5CC6FF
            }
            val rgb = hexToRgb(col)
            val bobY = l.pos.y + sin(snap.timeSec * 3f + l.age) * 0.08f
            val lq = Quat().setFromAxisAngle(0f, 1f, 0f, snap.timeSec * 1.8f + l.age)
            if (l.kind == "w") {
                val wm = GameCatalog.WEAPON_MODELS[l.weaponId]
                val g = wm?.let { getOrLoadWeapon(it.id) }
                if (g != null) {
                    val sf = wm.scaleFactor * 1.25f
                    Mat4Util.composeTRS(l.pos.x, bobY, l.pos.z, lq.x, lq.y, lq.z, lq.w, sf, sf, sf, modelMat)
                    meshRenderer.drawModel(g, modelMat)
                } else {
                    Mat4Util.composeTRS(l.pos.x, bobY, l.pos.z, lq.x, lq.y, lq.z, lq.w, 0.45f, 0.16f, 0.14f, modelMat)
                    meshRenderer.drawSimpleMesh(boxMesh, modelMat, floatArrayOf(rgb[0], rgb[1], rgb[2], 1f))
                }
            } else {
                Mat4Util.composeTRS(l.pos.x, bobY, l.pos.z, lq.x, lq.y, lq.z, lq.w, 0.28f, 0.22f, 0.22f, modelMat)
                meshRenderer.drawSimpleMesh(boxMesh, modelMat, floatArrayOf(rgb[0], rgb[1], rgb[2], 1f), floatArrayOf(rgb[0] * 0.4f, rgb[1] * 0.4f, rgb[2] * 0.4f))
            }
            // Glow beam & ground ring
            GLES30.glDepthMask(false)
            Mat4Util.composeTRS(l.pos.x, l.pos.y - 0.4f, l.pos.z, 0f, 0f, 0f, 1f, 0.44f, 1f, 0.44f, modelMat)
            meshRenderer.drawSimpleMesh(ringMesh, modelMat, floatArrayOf(rgb[0], rgb[1], rgb[2], 0.72f), doubleSided = true)
            Mat4Util.composeTRS(l.pos.x, l.pos.y + 0.5f, l.pos.z, 0f, 0f, 0f, 1f, 0.025f, 1.6f, 0.025f, modelMat)
            meshRenderer.drawSimpleMesh(cylMesh, modelMat, floatArrayOf(rgb[0], rgb[1], rgb[2], 0.22f), doubleSided = true)
            GLES30.glDepthMask(true)
        }

        // Chest beams
        GLES30.glDepthMask(false)
        for (c in snap.chests) {
            if (c.open) continue
            Mat4Util.composeTRS(c.pos.x, c.pos.y + 1.6f, c.pos.z, 0f, 0f, 0f, 1f, 0.09f, 3.2f, 0.09f, modelMat)
            meshRenderer.drawSimpleMesh(cylMesh, modelMat, floatArrayOf(1f, 0.84f, 0.25f, 0.4f), floatArrayOf(0.8f, 0.65f, 0.1f), doubleSided = true)
        }
        GLES30.glDepthMask(true)

        // Rockets, Flares & Grenades
        for (r in snap.rockets) {
            if (r.isFlare) {
                val pulse = 0.18f + 0.05f * sin(snap.timeSec * 24f)
                Mat4Util.composeTRS(r.pos.x, r.pos.y, r.pos.z, 0f, 0f, 0f, 1f, pulse, pulse, pulse, modelMat)
                meshRenderer.drawSimpleMesh(sphereMesh, modelMat, floatArrayOf(1f, 0.28f, 0.12f, 1f), floatArrayOf(1f, 0.55f, 0.12f))
            } else {
                Mat4Util.composeTRS(r.pos.x, r.pos.y, r.pos.z, 0f, 0f, 0f, 1f, 0.14f, 0.14f, 0.14f, modelMat)
                meshRenderer.drawSimpleMesh(sphereMesh, modelMat, floatArrayOf(1f, 0.65f, 0.2f, 1f), floatArrayOf(1f, 0.5f, 0.1f))
            }
        }
        for (g in snap.nades) {
            val rgb = hexToRgb(GameCatalog.GRENADES.getOrElse(g.typeId) { GameCatalog.GRENADES[0] }.colorHex)
            Mat4Util.composeTRS(g.pos.x, g.pos.y, g.pos.z, 0f, 0f, 0f, 1f, 0.11f, 0.11f, 0.11f, modelMat)
            meshRenderer.drawSimpleMesh(sphereMesh, modelMat, floatArrayOf(rgb[0], rgb[1], rgb[2], 1f), floatArrayOf(rgb[0] * 0.5f, rgb[1] * 0.5f, rgb[2] * 0.5f))
        }

        // Tracers
        GLES30.glDepthMask(false)
        val up = Vec3(0f, 1f, 0f)
        val dir = Vec3()
        val mid = Vec3()
        val qSeg = Quat()
        for (t in snap.tracers) {
            dir.copy(t.end).sub(t.start)
            val len = dir.len()
            if (len < 0.05f) continue
            dir.scale(1f / len)
            mid.copy(t.start).add(t.end).scale(0.5f)
            qSeg.setFromUnitVectors(up, dir)
            val rgb = hexToRgb(t.colorHex)
            val alpha = (t.life / t.maxLife).coerceIn(0f, 1f)
            Mat4Util.composeTRS(mid.x, mid.y, mid.z, qSeg.x, qSeg.y, qSeg.z, qSeg.w, 0.022f, len, 0.022f, modelMat)
            meshRenderer.drawSimpleMesh(cylMesh, modelMat, floatArrayOf(rgb[0], rgb[1], rgb[2], alpha), floatArrayOf(rgb[0], rgb[1], rgb[2]), doubleSided = true)
        }

        // 5 Distinct Grenade VFX Clouds (0=Explosive, 1=Smoke, 2=Toxic Gas, 3=Shield Dome, 4=Incendiary Fire)
        for (cl in snap.clouds) {
            val lifeFrac = (cl.life / cl.maxLife).coerceIn(0f, 1f)
            val ageFrac = 1f - lifeFrac
            when (cl.typeId) {
                0 -> { // Explosive fireball + expanding shockwave ring
                    val waveR = cl.radius * (0.25f + ageFrac * 0.95f)
                    Mat4Util.composeTRS(cl.pos.x, cl.pos.y + 0.12f, cl.pos.z, 0f, 0f, 0f, 1f, waveR, 1f, waveR, modelMat)
                    meshRenderer.drawSimpleMesh(ringMesh, modelMat, floatArrayOf(1f, 0.65f, 0.18f, lifeFrac * 0.92f), floatArrayOf(1f, 0.45f, 0.08f), doubleSided = true)
                    val coreR = cl.radius * (0.28f + sin(ageFrac * PI.toFloat()) * 0.55f)
                    Mat4Util.composeTRS(cl.pos.x, cl.pos.y + coreR * 0.38f, cl.pos.z, 0f, 0f, 0f, 1f, coreR, coreR * 0.85f, coreR, modelMat)
                    meshRenderer.drawSimpleMesh(sphereMesh, modelMat, floatArrayOf(1f, 0.48f, 0.10f, lifeFrac * 0.85f), floatArrayOf(1f, 0.42f, 0.06f), doubleSided = true)
                    val hotR = coreR * 0.58f
                    Mat4Util.composeTRS(cl.pos.x, cl.pos.y + hotR * 0.45f, cl.pos.z, 0f, 0f, 0f, 1f, hotR, hotR, hotR, modelMat)
                    meshRenderer.drawSimpleMesh(sphereMesh, modelMat, floatArrayOf(1f, 0.94f, 0.65f, lifeFrac * 0.95f), floatArrayOf(1f, 0.85f, 0.38f), doubleSided = true)
                }
                1 -> { // Dense opaque billowing tactical smoke screen
                    val fade = min(1f, lifeFrac * 2.4f)
                    val sR = cl.radius * 0.58f
                    for (k in 0 until 7) {
                        val a = k * 0.9f + snap.timeSec * 0.18f
                        val ox = if (k == 0) 0f else cos(a) * cl.radius * 0.42f
                        val oz = if (k == 0) 0f else sin(a) * cl.radius * 0.42f
                        val oy = 0.7f + (k % 3) * 0.55f + sin(snap.timeSec * 1.1f + k) * 0.12f
                        val sc = sR * (if (k == 0) 1.25f else 0.88f)
                        Mat4Util.composeTRS(cl.pos.x + ox, cl.pos.y + oy, cl.pos.z + oz, 0f, 0f, 0f, 1f, sc, sc * 0.82f, sc, modelMat)
                        meshRenderer.drawSimpleMesh(sphereMesh, modelMat, floatArrayOf(0.76f, 0.80f, 0.84f, fade * 0.88f), floatArrayOf(0.18f, 0.20f, 0.22f), doubleSided = true)
                    }
                }
                2 -> { // Swirling green toxic gas cloud + rising poison bubbles
                    val fade = min(1f, lifeFrac * 2f)
                    Mat4Util.composeTRS(cl.pos.x, cl.pos.y + cl.radius * 0.28f, cl.pos.z, 0f, 0f, 0f, 1f, cl.radius, cl.radius * 0.55f, cl.radius, modelMat)
                    meshRenderer.drawSimpleMesh(sphereMesh, modelMat, floatArrayOf(0.28f, 0.88f, 0.24f, fade * 0.36f), floatArrayOf(0.12f, 0.55f, 0.10f), doubleSided = true)
                    for (k in 0 until 6) {
                        val a = k * 1.047f + snap.timeSec * 1.2f
                        val r = cl.radius * 0.52f
                        val oy = 0.4f + ((snap.timeSec * 0.8f + k * 0.31f) % 1.4f) * 1.1f
                        Mat4Util.composeTRS(cl.pos.x + cos(a) * r, cl.pos.y + oy, cl.pos.z + sin(a) * r, 0f, 0f, 0f, 1f, 0.55f, 0.55f, 0.55f, modelMat)
                        meshRenderer.drawSimpleMesh(sphereMesh, modelMat, floatArrayOf(0.55f, 1f, 0.32f, fade * 0.58f), floatArrayOf(0.3f, 0.85f, 0.15f), doubleSided = true)
                    }
                }
                3 -> { // Cyan energy Shield dome + pulsing protective ring
                    val expand = (0.35f + ageFrac * 0.65f).coerceAtMost(1f)
                    val pulse = 1f + 0.04f * sin(snap.timeSec * 9f)
                    val dR = cl.radius * expand * pulse
                    Mat4Util.composeTRS(cl.pos.x, cl.pos.y + 0.08f, cl.pos.z, 0f, 0f, 0f, 1f, dR * 0.85f, 1f, dR * 0.85f, modelMat)
                    meshRenderer.drawSimpleMesh(ringMesh, modelMat, floatArrayOf(0.22f, 0.90f, 1f, lifeFrac * 0.92f), floatArrayOf(0.15f, 0.75f, 1f), doubleSided = true)
                    Mat4Util.composeTRS(cl.pos.x, cl.pos.y + 0.4f, cl.pos.z, 0f, 0f, 0f, 1f, dR * 0.55f, dR * 0.52f, dR * 0.55f, modelMat)
                    meshRenderer.drawSimpleMesh(sphereMesh, modelMat, floatArrayOf(0.22f, 0.84f, 1f, lifeFrac * 0.38f), floatArrayOf(0.18f, 0.65f, 1f), doubleSided = true)
                }
                else -> { // Incendiary blazing fire ring + flickering rising flames
                    val fade = min(1f, lifeFrac * 2.2f)
                    Mat4Util.composeTRS(cl.pos.x, cl.pos.y + 0.06f, cl.pos.z, 0f, 0f, 0f, 1f, cl.radius * 0.92f, 1f, cl.radius * 0.92f, modelMat)
                    meshRenderer.drawSimpleMesh(ringMesh, modelMat, floatArrayOf(1f, 0.35f, 0.08f, fade * 0.85f), floatArrayOf(1f, 0.28f, 0.04f), doubleSided = true)
                    for (k in 0 until 9) {
                        val a = k * 0.698f + sin(snap.timeSec * 2.1f + k) * 0.15f
                        val dist = if (k == 0) 0f else cl.radius * (0.42f + (k % 2) * 0.25f)
                        val flick = 0.8f + 0.55f * abs(sin(snap.timeSec * 9.5f + k * 1.7f))
                        val qF = Quat().setFromAxisAngle(0f, 1f, 0f, snap.timeSec * 3f + k)
                        Mat4Util.composeTRS(cl.pos.x + cos(a) * dist, cl.pos.y + 0.55f * flick, cl.pos.z + sin(a) * dist, qF.x, qF.y, qF.z, qF.w, 0.42f, 1.15f * flick, 0.42f, modelMat)
                        meshRenderer.drawSimpleMesh(boxMesh, modelMat, floatArrayOf(1f, 0.46f + (k % 2) * 0.24f, 0.08f, fade * 0.82f), floatArrayOf(1f, 0.42f, 0.05f))
                    }
                }
            }
        }

        // Particles
        for (p in snap.particles) {
            val rgb = hexToRgb(p.colorHex)
            val alpha = (p.life / p.maxLife).coerceIn(0f, 1f)
            val sc = p.size * (0.4f + 0.6f * alpha)
            Mat4Util.composeTRS(p.pos.x, p.pos.y, p.pos.z, 0f, 0f, 0f, 1f, sc, sc, sc, modelMat)
            meshRenderer.drawSimpleMesh(boxMesh, modelMat, floatArrayOf(rgb[0], rgb[1], rgb[2], alpha), floatArrayOf(rgb[0] * 0.5f, rgb[1] * 0.5f, rgb[2] * 0.5f))
        }

        // Shattered Headshot Skulls
        for (sk in snap.skullBreaks) {
            val lifeFrac = (sk.life / sk.maxLife).coerceIn(0f, 1f)
            val ageFrac = 1f - lifeFrac
            val alpha = (lifeFrac * 1.45f).coerceIn(0f, 1f)
            val crackSep = 0.06f + ageFrac * 0.26f
            val spinYaw = snap.timeSec * 2.8f + sk.pos.x
            val boneCol = floatArrayOf(0.97f, 0.94f, 0.88f, alpha)
            val boneEmissive = floatArrayOf(0.45f * alpha, 0.15f * alpha, 0.10f * alpha)
            val redCore = floatArrayOf(1f, 0.18f, 0.18f, alpha)
            val redEmissive = floatArrayOf(1f * alpha, 0.12f * alpha, 0.12f * alpha)

            // Left & right skull halves splitting apart
            for (side in floatArrayOf(-1f, 1f)) {
                val qHalf = Quat().setFromEulerYXZ(spinYaw + side * ageFrac * 0.5f, 0f, side * (0.28f + ageFrac * 0.45f))
                val sx = sk.pos.x + cos(spinYaw) * side * crackSep
                val sz = sk.pos.z - sin(spinYaw) * side * crackSep
                Mat4Util.composeTRS(sx, sk.pos.y + 0.06f, sz, qHalf.x, qHalf.y, qHalf.z, qHalf.w, 0.17f, 0.25f, 0.22f, modelMat)
                meshRenderer.drawSimpleMesh(sphereMesh, modelMat, boneCol, boneEmissive)

                // Crimson eye socket orb
                val qEye = Quat().setFromAxisAngle(0f, 1f, 0f, spinYaw)
                val ex = sx + cos(spinYaw) * side * 0.03f
                val ez = sz - sin(spinYaw) * side * 0.03f
                Mat4Util.composeTRS(ex, sk.pos.y + 0.05f, ez, qEye.x, qEye.y, qEye.z, qEye.w, 0.055f, 0.055f, 0.055f, modelMat)
                meshRenderer.drawSimpleMesh(sphereMesh, modelMat, redCore, redEmissive)
            }

            // Dropping lower jaw piece
            val qJaw = Quat().setFromEulerYXZ(spinYaw, 0.35f + ageFrac * 0.5f, 0f)
            Mat4Util.composeTRS(sk.pos.x, sk.pos.y - 0.12f - ageFrac * 0.18f, sk.pos.z, qJaw.x, qJaw.y, qJaw.z, qJaw.w, 0.18f, 0.11f, 0.16f, modelMat)
            meshRenderer.drawSimpleMesh(boxMesh, modelMat, boneCol, boneEmissive)

            // Bursting bone fracture shards
            for (k in 0 until 4) {
                val a = spinYaw * 1.4f + k * (PI.toFloat() * 0.5f)
                val dist = 0.18f + ageFrac * 0.55f
                val bx = sk.pos.x + cos(a) * dist
                val bz = sk.pos.z + sin(a) * dist
                val by = sk.pos.y + 0.16f + sin(ageFrac * PI.toFloat()) * 0.25f
                val qShard = Quat().setFromEulerYXZ(a, ageFrac * 4f, ageFrac * 3f)
                Mat4Util.composeTRS(bx, by, bz, qShard.x, qShard.y, qShard.z, qShard.w, 0.075f, 0.055f, 0.075f, modelMat)
                meshRenderer.drawSimpleMesh(boxMesh, modelMat, boneCol, redEmissive)
            }
        }

        // Grenade Throw Arc Preview (connected curve + glowing landing ring)
        val arc = snap.throwArcPoints
        if (arc.size >= 2) {
            for (i in 0 until arc.size - 1) {
                val p0 = arc[i]; val p1 = arc[i + 1]
                dir.copy(p1).sub(p0)
                val segLen = dir.len()
                if (segLen < 0.02f) continue
                dir.scale(1f / segLen)
                mid.copy(p0).add(p1).scale(0.5f)
                qSeg.setFromUnitVectors(up, dir)
                val alpha = 0.88f - (i.toFloat() / arc.size) * 0.28f
                Mat4Util.composeTRS(mid.x, mid.y, mid.z, qSeg.x, qSeg.y, qSeg.z, qSeg.w, 0.032f, segLen, 0.032f, modelMat)
                meshRenderer.drawSimpleMesh(
                    cylMesh,
                    modelMat,
                    floatArrayOf(0.22f, 0.92f, 1f, alpha),
                    floatArrayOf(0.15f, 0.75f, 0.95f),
                    doubleSided = true
                )
            }
        }
        snap.throwArcEnd?.let { endPt ->
            val n = snap.throwArcNormal ?: up
            val qRing = Quat().setFromUnitVectors(up, n)
            val rx = endPt.x + n.x * 0.05f
            val ry = endPt.y + n.y * 0.05f
            val rz = endPt.z + n.z * 0.05f
            val pulse = 1f + 0.1f * sin(snap.timeSec * 8f)
            Mat4Util.composeTRS(rx, ry, rz, qRing.x, qRing.y, qRing.z, qRing.w, 1.15f * pulse, 1f, 1.15f * pulse, modelMat)
            meshRenderer.drawSimpleMesh(ringMesh, modelMat, floatArrayOf(1f, 0.82f, 0.25f, 0.92f), floatArrayOf(1f, 0.65f, 0.1f), doubleSided = true)
            Mat4Util.composeTRS(rx, ry, rz, qRing.x, qRing.y, qRing.z, qRing.w, 0.52f * pulse, 1f, 0.52f * pulse, modelMat)
            meshRenderer.drawSimpleMesh(ringMesh, modelMat, floatArrayOf(0.22f, 0.92f, 1f, 0.85f), floatArrayOf(0.22f, 0.92f, 1f), doubleSided = true)
            Mat4Util.composeTRS(rx, ry, rz, 0f, 0f, 0f, 1f, 0.11f, 0.11f, 0.11f, modelMat)
            meshRenderer.drawSimpleMesh(sphereMesh, modelMat, floatArrayOf(1f, 0.9f, 0.35f, 0.95f), floatArrayOf(1f, 0.8f, 0.2f))
        }

        // Translucent Blue Storm Cylinder
        if (snap.zone.active) {
            Mat4Util.composeTRS(snap.zone.center.x, 30f, snap.zone.center.z, 0f, 0f, 0f, 1f, snap.zone.r, 80f, snap.zone.r, modelMat)
            meshRenderer.drawSimpleMesh(cylMesh, modelMat, floatArrayOf(0.29f, 0.65f, 1f, 0.24f), floatArrayOf(0.2f, 0.5f, 1f), doubleSided = true)
        }

        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun renderFpsViewModel(
        snap: RenderSceneSnapshot,
        p: com.example.game.RenderFighterSnap,
        aspect: Float,
        sunArr: FloatArray,
        skyRgb: FloatArray,
        grRgb: FloatArray,
        fogRgb: FloatArray
    ) {
        val weaponId = snap.fpsWeaponId
        val isMelee = snap.fpsWeaponIsMelee
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        Mat4Util.perspective(58f, aspect, 0.01f, 5f, projMat)
        Mat4Util.identity(viewMat)
        Mat4Util.mul(viewProjMat, 0, projMat, 0, viewMat, 0)

        meshRenderer.beginPass(
            viewProjMat,
            floatArrayOf(0f, 0f, 0f),
            sunArr, skyRgb, grRgb, fogRgb,
            20f, 100f, false,
            timeSec = snap.timeSec
        )

        val bobX = sin(snap.fpsBobPhase) * 0.012f * (1f - snap.fpsAdsFrac * 0.85f)
        val bobY = abs(cos(snap.fpsBobPhase)) * -0.012f * (1f - snap.fpsAdsFrac * 0.85f)
        val relDip = if (snap.fpsReloadFrac >= 0f) -sin(snap.fpsReloadFrac * PI.toFloat()) * 0.16f else 0f
        val wmOpt = GameCatalog.WEAPON_MODELS[weaponId]
        val adsTargetY = if (wmOpt != null) -(wmOpt.topY * wmOpt.scaleFactor) + 0.012f else -0.14f

        val slashProg = snap.fpsMeleeSwing.coerceIn(0f, 1f)
        val slashArc = sin(slashProg * PI.toFloat())
        val slashSweepX = if (isMelee) -slashArc * 0.28f else 0f
        val slashSweepY = if (isMelee) -slashArc * 0.06f + slashProg * 0.04f else 0f
        val slashLungeZ = if (isMelee) -slashArc * 0.14f else 0f

        val baseX = lerpF(if (isMelee) 0.22f else 0.18f, 0.0f, snap.fpsAdsFrac) + bobX + slashSweepX
        val baseY = lerpF(if (isMelee) -0.15f else -0.19f, adsTargetY, snap.fpsAdsFrac) + bobY + relDip + slashSweepY
        val baseZ = lerpF(if (isMelee) -0.34f else -0.42f, -0.28f, snap.fpsAdsFrac) + snap.fpsRecoil * 0.045f + slashLungeZ

        val slRgb = hexToRgb(p.look.top ?: p.color)
        val skinRgb = hexToRgb(p.look.skin ?: 0xD29A74)

        if (isMelee) {
            val slashYaw = 0.28f + slashArc * 1.15f
            val slashPitch = -0.32f - slashArc * 0.72f
            val slashRoll = -0.22f + slashArc * 0.92f
            val qMeleeHand = Quat().setFromEulerYXZ(slashYaw, slashPitch, slashRoll)
            Mat4Util.composeTRS(baseX, baseY, baseZ, qMeleeHand.x, qMeleeHand.y, qMeleeHand.z, qMeleeHand.w, 1f, 1f, 1f, tmpM1)
            drawMeleeMesh(weaponId, tmpM1)

            // Visible animated slashing forearm, wrist & gripping fingers in FPS
            val armQ = Quat().setFromEulerYXZ(slashYaw + 0.55f, slashPitch - 0.15f, slashRoll * 0.6f)
            Mat4Util.composeTRS(baseX + 0.08f, baseY - 0.11f, baseZ + 0.20f, armQ.x, armQ.y, armQ.z, armQ.w, 0.085f, 0.085f, 0.42f, tmpM1)
            meshRenderer.drawSimpleMesh(boxMesh, tmpM1, floatArrayOf(slRgb[0], slRgb[1], slRgb[2], 1f))
            Mat4Util.composeTRS(baseX + 0.01f, baseY - 0.02f, baseZ + 0.02f, qMeleeHand.x, qMeleeHand.y, qMeleeHand.z, qMeleeHand.w, 0.072f, 0.068f, 0.105f, tmpM1)
            meshRenderer.drawSimpleMesh(boxMesh, tmpM1, floatArrayOf(skinRgb[0], skinRgb[1], skinRgb[2], 1f))
        } else {
            val pitchKick = snap.fpsRecoil * 0.14f
            val qPitch = Quat().setFromAxisAngle(1f, 0f, 0f, pitchKick)
            val wm = wmOpt
            val glb = wm?.let { getOrLoadWeapon(it.id) }
            if (wm != null && glb != null) {
                val sf = wm.scaleFactor
                val qTheta = Quat().setFromAxisAngle(0f, 1f, 0f, wm.theta)
                val qFinal = Quat().copy(qPitch).mul(qTheta)
                Mat4Util.composeTRS(baseX, baseY, baseZ, qFinal.x, qFinal.y, qFinal.z, qFinal.w, sf, sf, sf, tmpM1)
                meshRenderer.drawModel(glb, tmpM1)

                if (snap.fpsDualPistol && wm.hold == "pistol") {
                    Mat4Util.composeTRS(-baseX, baseY, baseZ, qFinal.x, qFinal.y, qFinal.z, qFinal.w, sf, sf, sf, tmpM1)
                    meshRenderer.drawModel(glb, tmpM1)
                }
            }

            // Right sleeve/forearm visual
            val armQ = Quat().setFromEulerYXZ(0.85f, -0.25f, 0f)
            Mat4Util.composeTRS(baseX + 0.08f, baseY - 0.14f, baseZ + 0.22f, armQ.x, armQ.y, armQ.z, armQ.w, 0.085f, 0.085f, 0.42f, tmpM1)
            meshRenderer.drawSimpleMesh(boxMesh, tmpM1, floatArrayOf(slRgb[0], slRgb[1], slRgb[2], 1f))
            Mat4Util.composeTRS(baseX + 0.01f, baseY - 0.04f, baseZ + 0.03f, armQ.x, armQ.y, armQ.z, armQ.w, 0.07f, 0.06f, 0.10f, tmpM1)
            meshRenderer.drawSimpleMesh(boxMesh, tmpM1, floatArrayOf(0.16f, 0.16f, 0.18f, 1f))
        }

        // Muzzle flash
        if (snap.fpsFlash) {
            val mzY = wmOpt?.let { it.muzzle[1] * it.scaleFactor } ?: 0.02f
            val mzZ = wmOpt?.let { it.muzzle[2] * it.scaleFactor } ?: -0.35f
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
            Mat4Util.composeTRS(baseX, baseY + mzY, baseZ + mzZ, 0f, 0f, 0f, 1f, 0.085f, 0.085f, 0.085f, tmpM1)
            meshRenderer.drawSimpleMesh(sphereMesh, tmpM1, floatArrayOf(1f, 0.85f, 0.35f, 0.9f), floatArrayOf(1f, 0.8f, 0.2f))
            if (snap.fpsDualPistol && wmOpt?.hold == "pistol") {
                Mat4Util.composeTRS(-baseX, baseY + mzY, baseZ + mzZ, 0f, 0f, 0f, 1f, 0.085f, 0.085f, 0.085f, tmpM1)
                meshRenderer.drawSimpleMesh(sphereMesh, tmpM1, floatArrayOf(1f, 0.85f, 0.35f, 0.9f), floatArrayOf(1f, 0.8f, 0.2f))
            }
            GLES30.glDisable(GLES30.GL_BLEND)
        }
    }

    private fun drawEquippedWeaponInHand(
        weaponId: Int,
        wristMatrix: FloatArray,
        isLeftHand: Boolean = false,
        allowBlockingLoad: Boolean = true
    ) {
        val attachMat = FloatArray(16)
        ActorPose.computeHandAttachMatrix(wristMatrix, isLeftHand, attachMat)
        if (weaponId == 14 || weaponId == 15) {
            val qMelee = Quat(-0.7071068f, 0f, 0f, 0.7071068f) // Point blade forward out of thumb side
            Mat4Util.composeTRS(0f, 0f, 0f, qMelee.x, qMelee.y, qMelee.z, qMelee.w, 1f, 1f, 1f, tmpM2)
            Mat4Util.mul(modelMat, 0, attachMat, 0, tmpM2, 0)
            drawMeleeMesh(weaponId, modelMat)
            return
        }
        val wm = GameCatalog.WEAPON_MODELS[weaponId] ?: return
        val glb = getOrLoadWeapon(weaponId, allowBlockingLoad) ?: return
        val sf = wm.scaleFactor
        val qFix = Quat().setFromAxisAngle(0f, 1f, 0f, wm.theta)
        // Transform gun from its model space: S(sf) -> R_y(theta) -> T(-grip * sf) inside palm attach frame
        Mat4Util.composeTRS(
            -wm.grip[0] * sf, -wm.grip[1] * sf, -wm.grip[2] * sf,
            qFix.x, qFix.y, qFix.z, qFix.w,
            sf, sf, sf, tmpM2
        )
        Mat4Util.mul(modelMat, 0, attachMat, 0, tmpM2, 0)
        meshRenderer.drawModel(glb, modelMat)
    }

    private fun drawMeleeMesh(weaponId: Int, baseMat: FloatArray) {
        val steel = floatArrayOf(0.84f, 0.88f, 0.94f, 1f)
        val edgeGlow = floatArrayOf(0.18f, 0.20f, 0.24f)
        val dark = floatArrayOf(0.16f, 0.17f, 0.20f, 1f)
        val wood = floatArrayOf(0.46f, 0.28f, 0.14f, 1f)
        if (weaponId == 15) {
            Mat4Util.composeTRS(0f, 0f, -0.22f, 0f, 0f, 0f, 1f, 0.04f, 0.04f, 0.56f, tmpM2)
            Mat4Util.mul(modelMat, 0, baseMat, 0, tmpM2, 0)
            meshRenderer.drawSimpleMesh(boxMesh, modelMat, wood)
            Mat4Util.composeTRS(0f, 0.05f, -0.46f, 0f, 0f, 0f, 1f, 0.032f, 0.19f, 0.23f, tmpM2)
            Mat4Util.mul(modelMat, 0, baseMat, 0, tmpM2, 0)
            meshRenderer.drawSimpleMesh(boxMesh, modelMat, steel, edgeGlow)
        } else {
            // Grip
            Mat4Util.composeTRS(0f, 0f, 0f, 0f, 0f, 0f, 1f, 0.036f, 0.038f, 0.13f, tmpM2)
            Mat4Util.mul(modelMat, 0, baseMat, 0, tmpM2, 0)
            meshRenderer.drawSimpleMesh(boxMesh, modelMat, dark)
            // Crossguard
            Mat4Util.composeTRS(0f, 0.004f, -0.07f, 0f, 0f, 0f, 1f, 0.034f, 0.075f, 0.018f, tmpM2)
            Mat4Util.mul(modelMat, 0, baseMat, 0, tmpM2, 0)
            meshRenderer.drawSimpleMesh(boxMesh, modelMat, floatArrayOf(0.32f, 0.35f, 0.40f, 1f))
            // Tactical steel blade
            Mat4Util.composeTRS(0f, 0.008f, -0.21f, 0f, 0f, 0f, 1f, 0.014f, 0.048f, 0.27f, tmpM2)
            Mat4Util.mul(modelMat, 0, baseMat, 0, tmpM2, 0)
            meshRenderer.drawSimpleMesh(boxMesh, modelMat, steel, edgeGlow)
            // Blade tip accent
            Mat4Util.composeTRS(0f, 0.008f, -0.355f, 0f, 0f, 0f, 1f, 0.011f, 0.032f, 0.05f, tmpM2)
            Mat4Util.mul(modelMat, 0, baseMat, 0, tmpM2, 0)
            meshRenderer.drawSimpleMesh(boxMesh, modelMat, steel, edgeGlow)
        }
    }

    private fun drawCargoBayInterior(plane: com.example.game.RenderPlaneSnap, pq: Quat) {
        val c = cos(plane.yaw)
        val s = sin(plane.yaw)
        val qPitch = Quat()
        val qPart = Quat()
        fun drawPart(
            lx: Float, ly: Float, lz: Float,
            sx: Float, sy: Float, sz: Float,
            rgba: FloatArray,
            emissive: FloatArray = floatArrayOf(0f, 0f, 0f),
            pitchX: Float = 0f
        ) {
            val wx = plane.pos.x + lx * c + lz * s
            val wy = plane.pos.y + ly
            val wz = plane.pos.z - lx * s + lz * c
            if (pitchX != 0f) {
                qPitch.setFromAxisAngle(1f, 0f, 0f, pitchX)
                qPart.copy(pq).mul(qPitch)
            } else {
                qPart.copy(pq)
            }
            Mat4Util.composeTRS(wx, wy, wz, qPart.x, qPart.y, qPart.z, qPart.w, sx, sy, sz, modelMat)
            meshRenderer.drawSimpleMesh(boxMesh, modelMat, rgba, emissive)
        }

        val deckCol = floatArrayOf(0.15f, 0.18f, 0.22f, 1f)
        val wallCol = floatArrayOf(0.22f, 0.25f, 0.30f, 1f)
        val ribCol = floatArrayOf(0.12f, 0.14f, 0.18f, 1f)
        val stripeCol = floatArrayOf(0.95f, 0.72f, 0.14f, 1f)
        val greenGlow = floatArrayOf(0.15f, 0.95f, 0.48f)

        // Floor deck & open rear ramp (local -Z is aft open door)
        drawPart(0f, 2.95f, -0.5f, 3.8f, 0.16f, 15.8f, deckCol)
        drawPart(-0.92f, 3.04f, -0.8f, 0.08f, 0.02f, 14.8f, stripeCol, floatArrayOf(0.35f, 0.25f, 0.04f))
        drawPart(0.92f, 3.04f, -0.8f, 0.08f, 0.02f, 14.8f, stripeCol, floatArrayOf(0.35f, 0.25f, 0.04f))
        drawPart(0f, 2.66f, -10.0f, 3.3f, 0.14f, 3.6f, deckCol, pitchX = 0.18f)

        // Cabin side walls, benches, ceiling & front cockpit bulkhead (rear -Z stays wide open!)
        drawPart(-1.92f, 4.55f, -0.5f, 0.14f, 3.1f, 15.8f, wallCol)
        drawPart(1.92f, 4.55f, -0.5f, 0.14f, 3.1f, 15.8f, wallCol)
        drawPart(-1.58f, 3.45f, 0.3f, 0.48f, 0.12f, 12.6f, ribCol)
        drawPart(1.58f, 3.45f, 0.3f, 0.48f, 0.12f, 12.6f, ribCol)
        drawPart(0f, 6.08f, -0.5f, 3.8f, 0.16f, 15.8f, wallCol)
        drawPart(0f, 4.55f, 7.35f, 3.8f, 3.1f, 0.22f, ribCol)

        // Aft doorway frame & green jump lights
        drawPart(-1.72f, 4.55f, -8.35f, 0.22f, 3.0f, 0.22f, ribCol)
        drawPart(1.72f, 4.55f, -8.35f, 0.22f, 3.0f, 0.22f, ribCol)
        drawPart(0f, 5.88f, -8.35f, 3.6f, 0.24f, 0.24f, ribCol)
        drawPart(-1.25f, 5.72f, -8.25f, 0.22f, 0.12f, 0.12f, floatArrayOf(0.2f, 1f, 0.5f, 1f), greenGlow)
        drawPart(1.25f, 5.72f, -8.25f, 0.22f, 0.12f, 0.12f, floatArrayOf(0.2f, 1f, 0.5f, 1f), greenGlow)
        drawPart(0f, 5.92f, 1.5f, 0.9f, 0.06f, 0.24f, floatArrayOf(0.85f, 0.95f, 1f, 1f), floatArrayOf(0.4f, 0.5f, 0.6f))
        drawPart(0f, 5.92f, -3.5f, 0.9f, 0.06f, 0.24f, floatArrayOf(0.85f, 0.95f, 1f, 1f), floatArrayOf(0.4f, 0.5f, 0.6f))
    }

    private fun drawSky(topRgb: FloatArray, horRgb: FloatArray, grRgb: FloatArray, sunArr: FloatArray, timeSec: Float) {
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glUseProgram(skyProg)
        viewMat.copyInto(viewRotMat)
        viewRotMat[12] = 0f; viewRotMat[13] = 0f; viewRotMat[14] = 0f
        GLES30.glUniformMatrix4fv(uSkyProj, 1, false, projMat, 0)
        GLES30.glUniformMatrix4fv(uSkyViewRot, 1, false, viewRotMat, 0)
        GLES30.glUniform3fv(uSkyTop, 1, topRgb, 0)
        GLES30.glUniform3fv(uSkyHorizon, 1, horRgb, 0)
        GLES30.glUniform3fv(uSkyGround, 1, grRgb, 0)
        GLES30.glUniform3fv(uSkySun, 1, sunArr, 0)
        GLES30.glUniform1f(uSkyTime, timeSec)
        boxMesh.draw()
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }

    private fun resolveProp(assetPath: String, assign: (GlbModel) -> Unit): GlbModel? {
        glbLoader.getCached(assetPath)?.let {
            assign(it)
            return it
        }
        requestBackgroundPreload(assetPath)
        return null
    }

    private fun requestBackgroundPreload(assetPath: String) {
        val cb = onRequestAssetPreload ?: return
        if (pendingAssetRequests.add(assetPath)) {
            cb(assetPath)
        }
    }

    private fun getOrLoadChar(charIndex: Int, allowBlockingLoad: Boolean = true): GlbModel? {
        charModels[charIndex]?.let { return it }
        val def = GameCatalog.CHAR_MODELS.getOrNull(charIndex) ?: return null
        glbLoader.getCached(def.assetPath)?.let {
            charModels[charIndex] = it
            pendingAssetRequests.remove(def.assetPath)
            return it
        }
        if (!allowBlockingLoad) {
            requestBackgroundPreload(def.assetPath)
            return null
        }
        return try {
            glbLoader.load(def.assetPath).also { charModels[charIndex] = it }
        } catch (_: Exception) {
            null
        }
    }

    private fun getOrLoadWeapon(weaponId: Int, allowBlockingLoad: Boolean = true): GlbModel? {
        weaponModels[weaponId]?.let { return it }
        val wm = GameCatalog.WEAPON_MODELS[weaponId] ?: return null
        glbLoader.getCached(wm.file)?.let {
            weaponModels[weaponId] = it
            pendingAssetRequests.remove(wm.file)
            return it
        }
        if (!allowBlockingLoad) {
            requestBackgroundPreload(wm.file)
            return null
        }
        return try {
            glbLoader.load(wm.file).also { weaponModels[weaponId] = it }
        } catch (_: Exception) {
            null
        }
    }

    private fun hexToRgb(hex: Int): FloatArray = floatArrayOf(
        ((hex shr 16) and 0xFF) / 255f,
        ((hex shr 8) and 0xFF) / 255f,
        (hex and 0xFF) / 255f
    )
}
