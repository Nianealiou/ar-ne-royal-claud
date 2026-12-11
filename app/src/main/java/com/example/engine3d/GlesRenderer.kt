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

    // Cached GLB models loaded lazily on background or GL thread
    private val charModels = HashMap<Int, GlbModel>()
    private val weaponModels = HashMap<Int, GlbModel>()
    private var chestModel: GlbModel? = null
    private var jetpackModel: GlbModel? = null
    private var cargoModel: GlbModel? = null
    private var parachuteModel: GlbModel? = null

    private var lobbyPose: ActorPose? = null
    private var lobbyCharLoaded = -1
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

        // Preload lightweight props
        try {
            chestModel = glbLoader.load("models/props/chest.glb")
            jetpackModel = glbLoader.load("models/props/jetpack.glb")
            parachuteModel = glbLoader.load("models/vehicles/parachute.glb")
            cargoModel = glbLoader.load("models/vehicles/cargo.glb")
        } catch (_: Exception) {
        }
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
        val camX = sin(snap.lobbyOrbitYaw) * camDist
        val camZ = cos(snap.lobbyOrbitYaw) * camDist
        val camY = 1.45f
        Mat4Util.perspective(38f, aspect, 0.1f, 160f, projMat)
        Mat4Util.lookAt(camX, camY, camZ, 0f, 1.0f, 0f, 0f, 1f, 0f, viewMat)
        Mat4Util.mul(viewProjMat, 0, projMat, 0, viewMat, 0)

        drawSky(topRgb, skyRgb, grRgb, sunArr, snap.timeSec)

        meshRenderer.beginPass(
            viewProjMat,
            floatArrayOf(camX, camY, camZ),
            sunArr, skyRgb, grRgb, fogRgb,
            40f, 140f, false
        )

        // Lobby pedestal
        Mat4Util.composeTRS(0f, -0.15f, 0f, 0f, 0f, 0f, 1f, 1.4f, 0.3f, 1.4f, modelMat)
        meshRenderer.drawSimpleMesh(closedCylMesh, modelMat, floatArrayOf(0.16f, 0.10f, 0.40f, 1f))
        Mat4Util.composeTRS(0f, 0.01f, 0f, 0f, 0f, 0f, 1f, 1.35f, 1f, 1.35f, modelMat)
        meshRenderer.drawSimpleMesh(ringMesh, modelMat, floatArrayOf(0.21f, 0.88f, 1f, 1f), floatArrayOf(0.1f, 0.45f, 0.6f), doubleSided = true)

        // Draw character on pedestal
        val charIdx = snap.lobbyCharIndex.coerceIn(0, GameCatalog.CHAR_MODELS.lastIndex)
        val cModel = getOrLoadChar(charIdx)
        if (cModel != null) {
            if (lobbyPose == null || lobbyCharLoaded != charIdx) {
                lobbyCharLoaded = charIdx
                lobbyPose = ActorPose(cModel, animLibrary, GameCatalog.CHAR_MODELS[charIdx].isFemale)
            }
            val pose = lobbyPose!!
            val charRoot = FloatArray(16)
            Mat4Util.composeTRS(0f, 0f, 0f, 0f, 0f, 0f, 1f, 1f, 1f, 1f, charRoot)
            val wInfo = GameCatalog.WEAPON_MODELS[snap.lobbyWeaponId]
            val hold = wInfo?.hold ?: if (snap.lobbyWeaponId in 14..15) "melee" else "rifle"
            pose.update(
                dt,
                PoseInput(
                    yaw = 0f,
                    pitch = 0f,
                    mode = "lobby",
                    holdType = hold,
                    recoil = snap.lobbyFirePulse,
                    timeSec = snap.timeSec
                ),
                charRoot
            )
            meshRenderer.setLookUniforms(snap.lobbyLook)
            meshRenderer.drawModel(cModel, charRoot, pose.boneMatrices, applyLookTint = true)
            meshRenderer.clearLookUniforms()

            // Attach equipped weapon to right hand
            val wristMat = pose.getBoneWorldMatrix("Wrist.R")
            if (wristMat != null) {
                drawEquippedWeaponInHand(snap.lobbyWeaponId, wristMat)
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
        Mat4Util.perspective(snap.camFov, aspect, 0.08f, snap.drawDistance + 80f, projMat)
        Mat4Util.lookAt(
            snap.camPos.x, snap.camPos.y, snap.camPos.z,
            snap.camPos.x + fwdX, snap.camPos.y + fwdY, snap.camPos.z + fwdZ,
            0f, 1f, 0f, viewMat
        )
        Mat4Util.mul(viewProjMat, 0, projMat, 0, viewMat, 0)

        drawSky(topRgb, skyRgb, grRgb, sunArr, snap.timeSec)

        meshRenderer.beginPass(
            viewProjMat,
            floatArrayOf(snap.camPos.x, snap.camPos.y, snap.camPos.z),
            sunArr, skyRgb, grRgb, fogRgb,
            snap.drawDistance * 0.5f, snap.drawDistance, true
        )

        // Extended horizon ground disc
        Mat4Util.composeTRS(0f, -0.35f, 0f, 0f, 0f, 0f, 1f, 450f, 0.2f, 450f, modelMat)
        meshRenderer.drawSimpleMesh(closedCylMesh, modelMat, floatArrayOf(grRgb[0], grRgb[1], grRgb[2], 1f))

        // Map geometry
        loadedMapModel?.let { mapM ->
            Mat4Util.identity(tmpM1)
            meshRenderer.drawModel(mapM, tmpM1)
        }

        // Cargo plane
        if (snap.plane.active) {
            val pq = Quat().setFromAxisAngle(0f, 1f, 0f, snap.plane.yaw)
            Mat4Util.composeTRS(
                snap.plane.pos.x, snap.plane.pos.y, snap.plane.pos.z,
                pq.x, pq.y, pq.z, pq.w,
                1.5f, 1.5f, 1.5f, modelMat
            )
            cargoModel?.let { meshRenderer.drawModel(it, modelMat) }
                ?: meshRenderer.drawSimpleMesh(boxMesh, modelMat, floatArrayOf(0.45f, 0.5f, 0.55f, 1f))
        }

        // Chests
        for (c in snap.chests) {
            val cq = Quat().setFromAxisAngle(0f, 1f, 0f, c.yaw)
            Mat4Util.composeTRS(c.pos.x, c.pos.y, c.pos.z, cq.x, cq.y, cq.z, cq.w, 1f, 1f, 1f, modelMat)
            chestModel?.let { meshRenderer.drawModel(it, modelMat) }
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

        // Fighters (Bots + Other players + Local player in TPS/Drop/Chute/Dead)
        for (f in snap.fighters) {
            if (f.id == snap.localPlayerId && !snap.isThirdPerson && f.mode == "normal" && f.alive) continue
            if (f.mode == "plane" && !f.isPlayer) continue
            val cm = getOrLoadChar(f.charIndex) ?: continue
            if (f.pose == null) {
                f.pose = ActorPose(cm, animLibrary, GameCatalog.CHAR_MODELS[f.charIndex].isFemale)
            }
            val pose = f.pose!!
            val rq = Quat().setFromAxisAngle(0f, 1f, 0f, f.yaw + PI.toFloat())
            Mat4Util.composeTRS(f.pos.x, f.pos.y, f.pos.z, rq.x, rq.y, rq.z, rq.w, 1f, 1f, 1f, tmpM1)
            val wStat = f.activeWeaponStat()
            val wModel = wStat?.let { GameCatalog.WEAPON_MODELS[it.id] }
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
                    reloadFrac = if (f.reloadT >= 0f) f.reloadT / f.reloadMax else -1f,
                    mode = if (!f.alive) "dead" else if (f.mode == "normal" && f.jet) "jet" else f.mode,
                    dive = f.dive,
                    jet = f.jet,
                    recoil = if (snap.timeSec - f.lastFireT < 0.14f) 1f else 0f,
                    holdType = wModel?.hold ?: if (wStat?.isMelee == true) "melee" else "rifle",
                    timeSec = snap.timeSec
                ),
                tmpM1
            )
            meshRenderer.setLookUniforms(f.look)
            meshRenderer.drawModel(cm, tmpM1, pose.boneMatrices, applyLookTint = true)
            meshRenderer.clearLookUniforms()

            if (f.alive) {
                pose.getBoneWorldMatrix("Wrist.R")?.let { wristM ->
                    wStat?.let { drawEquippedWeaponInHand(it.id, wristM) }
                }
                if (f.mode == "chute") {
                    parachuteModel?.let { pm ->
                        Mat4Util.composeTRS(f.pos.x, f.pos.y + 3.4f, f.pos.z, rq.x, rq.y, rq.z, rq.w, 1.3f, 1.3f, 1.3f, modelMat)
                        meshRenderer.drawModel(pm, modelMat)
                    }
                }
                if (f.jet) {
                    jetpackModel?.let { jm ->
                        Mat4Util.composeTRS(f.pos.x, f.pos.y + 1.05f, f.pos.z, rq.x, rq.y, rq.z, rq.w, 0.85f, 0.85f, 0.85f, modelMat)
                        meshRenderer.drawModel(jm, modelMat)
                    }
                }
            }
        }

        // Translucent / Unlit Dynamic World Objects (Loot, Rockets, Nades, Tracers, Particles, Storm Zone)
        renderDynamicEffects(snap)

        // FPS Viewmodel second depth-cleared pass
        if (!snap.isThirdPerson && !snap.isScopeActive) {
            val localP = snap.fighters.firstOrNull { it.id == snap.localPlayerId }
            if (localP != null && localP.alive && (localP.mode == "normal" || localP.mode == "plane")) {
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
                if (g != null && wm != null) {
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

        // Rockets & Grenades
        for (r in snap.rockets) {
            Mat4Util.composeTRS(r.pos.x, r.pos.y, r.pos.z, 0f, 0f, 0f, 1f, 0.14f, 0.14f, 0.14f, modelMat)
            meshRenderer.drawSimpleMesh(sphereMesh, modelMat, floatArrayOf(1f, 0.65f, 0.2f, 1f), floatArrayOf(1f, 0.5f, 0.1f))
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

        // Grenade Clouds (Smoke / Gas / Fire)
        for (cl in snap.clouds) {
            val rgb = hexToRgb(GameCatalog.GRENADES.getOrElse(cl.typeId) { GameCatalog.GRENADES[1] }.colorHex)
            val alpha = ((cl.life / cl.maxLife) * if (cl.typeId == 1) 0.72f else 0.35f).coerceIn(0.08f, 0.8f)
            Mat4Util.composeTRS(cl.pos.x, cl.pos.y + cl.radius * 0.3f, cl.pos.z, 0f, 0f, 0f, 1f, cl.radius, cl.radius * 0.75f, cl.radius, modelMat)
            meshRenderer.drawSimpleMesh(sphereMesh, modelMat, floatArrayOf(rgb[0], rgb[1], rgb[2], alpha), floatArrayOf(rgb[0] * 0.25f, rgb[1] * 0.25f, rgb[2] * 0.25f), doubleSided = true)
        }

        // Particles
        for (p in snap.particles) {
            val rgb = hexToRgb(p.colorHex)
            val alpha = (p.life / p.maxLife).coerceIn(0f, 1f)
            val sc = p.size * (0.4f + 0.6f * alpha)
            Mat4Util.composeTRS(p.pos.x, p.pos.y, p.pos.z, 0f, 0f, 0f, 1f, sc, sc, sc, modelMat)
            meshRenderer.drawSimpleMesh(boxMesh, modelMat, floatArrayOf(rgb[0], rgb[1], rgb[2], alpha), floatArrayOf(rgb[0] * 0.5f, rgb[1] * 0.5f, rgb[2] * 0.5f))
        }

        // Throw Arc Preview
        for (pt in snap.throwArcPoints) {
            Mat4Util.composeTRS(pt.x, pt.y, pt.z, 0f, 0f, 0f, 1f, 0.08f, 0.08f, 0.08f, modelMat)
            meshRenderer.drawSimpleMesh(sphereMesh, modelMat, floatArrayOf(1f, 0.82f, 0.25f, 0.85f), floatArrayOf(1f, 0.82f, 0.25f))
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
        p: com.example.game.Fighter,
        aspect: Float,
        sunArr: FloatArray,
        skyRgb: FloatArray,
        grRgb: FloatArray,
        fogRgb: FloatArray
    ) {
        val wStat = p.activeWeaponStat() ?: return
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        Mat4Util.perspective(58f, aspect, 0.01f, 5f, projMat)
        Mat4Util.identity(viewMat)
        Mat4Util.mul(viewProjMat, 0, projMat, 0, viewMat, 0)

        meshRenderer.beginPass(
            viewProjMat,
            floatArrayOf(0f, 0f, 0f),
            sunArr, skyRgb, grRgb, fogRgb,
            20f, 100f, false
        )

        val bobX = sin(snap.fpsBobPhase) * 0.012f * (1f - snap.fpsAdsFrac * 0.85f)
        val bobY = abs(cos(snap.fpsBobPhase)) * -0.012f * (1f - snap.fpsAdsFrac * 0.85f)
        val relDip = if (snap.fpsReloadFrac >= 0f) -sin(snap.fpsReloadFrac * PI.toFloat()) * 0.16f else 0f
        val baseX = lerpF(if (wStat.isMelee) 0.26f else 0.18f, 0.0f, snap.fpsAdsFrac) + bobX
        val baseY = lerpF(-0.19f, -0.14f, snap.fpsAdsFrac) + bobY + relDip
        val baseZ = lerpF(-0.42f, -0.30f, snap.fpsAdsFrac) + snap.fpsRecoil * 0.045f

        val pitchKick = snap.fpsRecoil * 0.14f - snap.fpsMeleeSwing * 0.85f
        val qPitch = Quat().setFromAxisAngle(1f, 0f, 0f, pitchKick)

        if (wStat.isMelee) {
            Mat4Util.composeTRS(baseX, baseY, baseZ, qPitch.x, qPitch.y, qPitch.z, qPitch.w, 1f, 1f, 1f, tmpM1)
            drawMeleeMesh(wStat.id, tmpM1)
        } else {
            val wm = GameCatalog.WEAPON_MODELS[wStat.id]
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
        }

        // Right sleeve/forearm visual
        val slRgb = hexToRgb(p.look.top ?: p.color)
        val armQ = Quat().setFromEulerYXZ(0.85f, -0.25f, 0f)
        Mat4Util.composeTRS(baseX + 0.08f, baseY - 0.14f, baseZ + 0.22f, armQ.x, armQ.y, armQ.z, armQ.w, 0.085f, 0.085f, 0.42f, tmpM1)
        meshRenderer.drawSimpleMesh(boxMesh, tmpM1, floatArrayOf(slRgb[0], slRgb[1], slRgb[2], 1f))
        val gloveQ = Quat().copy(armQ)
        Mat4Util.composeTRS(baseX + 0.01f, baseY - 0.04f, baseZ + 0.03f, gloveQ.x, gloveQ.y, gloveQ.z, gloveQ.w, 0.07f, 0.06f, 0.10f, tmpM1)
        meshRenderer.drawSimpleMesh(boxMesh, tmpM1, floatArrayOf(0.16f, 0.16f, 0.18f, 1f))

        // Muzzle flash
        if (snap.fpsFlash) {
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
            Mat4Util.composeTRS(baseX, baseY + 0.02f, baseZ - 0.35f, 0f, 0f, 0f, 1f, 0.09f, 0.09f, 0.09f, tmpM1)
            meshRenderer.drawSimpleMesh(sphereMesh, tmpM1, floatArrayOf(1f, 0.85f, 0.35f, 0.9f), floatArrayOf(1f, 0.8f, 0.2f))
            GLES30.glDisable(GLES30.GL_BLEND)
        }
    }

    private fun drawEquippedWeaponInHand(weaponId: Int, wristMatrix: FloatArray) {
        if (weaponId == 14 || weaponId == 15) {
            Mat4Util.composeTRS(0.02f, -0.06f, 0.02f, 0.707f, 0f, 0f, 0.707f, 1f, 1f, 1f, tmpM2)
            Mat4Util.mul(modelMat, 0, wristMatrix, 0, tmpM2, 0)
            drawMeleeMesh(weaponId, modelMat)
            return
        }
        val wm = GameCatalog.WEAPON_MODELS[weaponId] ?: return
        val glb = getOrLoadWeapon(weaponId) ?: return
        val sf = wm.scaleFactor
        val qFix = Quat().setFromAxisAngle(0f, 1f, 0f, wm.theta)
        val qPalm = Quat().setFromEulerYXZ(-PI.toFloat() * 0.5f, 0f, 0f)
        qPalm.mul(qFix)
        Mat4Util.composeTRS(
            -wm.grip[0] * sf, -wm.grip[1] * sf, -wm.grip[2] * sf,
            qPalm.x, qPalm.y, qPalm.z, qPalm.w,
            sf, sf, sf, tmpM2
        )
        Mat4Util.mul(modelMat, 0, wristMatrix, 0, tmpM2, 0)
        meshRenderer.drawModel(glb, modelMat)
    }

    private fun drawMeleeMesh(weaponId: Int, baseMat: FloatArray) {
        val steel = floatArrayOf(0.78f, 0.81f, 0.85f, 1f)
        val dark = floatArrayOf(0.18f, 0.19f, 0.20f, 1f)
        val wood = floatArrayOf(0.42f, 0.27f, 0.14f, 1f)
        if (weaponId == 15) {
            Mat4Util.composeTRS(0f, 0f, -0.2f, 0f, 0f, 0f, 1f, 0.036f, 0.036f, 0.5f, tmpM2)
            Mat4Util.mul(modelMat, 0, baseMat, 0, tmpM2, 0)
            meshRenderer.drawSimpleMesh(boxMesh, modelMat, wood)
            Mat4Util.composeTRS(0f, 0.04f, -0.42f, 0f, 0f, 0f, 1f, 0.03f, 0.16f, 0.2f, tmpM2)
            Mat4Util.mul(modelMat, 0, baseMat, 0, tmpM2, 0)
            meshRenderer.drawSimpleMesh(boxMesh, modelMat, steel)
        } else {
            Mat4Util.composeTRS(0f, 0f, 0f, 0f, 0f, 0f, 1f, 0.035f, 0.035f, 0.12f, tmpM2)
            Mat4Util.mul(modelMat, 0, baseMat, 0, tmpM2, 0)
            meshRenderer.drawSimpleMesh(boxMesh, modelMat, dark)
            Mat4Util.composeTRS(0f, 0f, -0.19f, 0f, 0f, 0f, 1f, 0.016f, 0.04f, 0.24f, tmpM2)
            Mat4Util.mul(modelMat, 0, baseMat, 0, tmpM2, 0)
            meshRenderer.drawSimpleMesh(boxMesh, modelMat, steel)
        }
    }

    private fun drawSky(topRgb: FloatArray, horRgb: FloatArray, grRgb: FloatArray, sunArr: FloatArray, timeSec: Float) {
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
    }

    private fun getOrLoadChar(charIndex: Int): GlbModel? {
        charModels[charIndex]?.let { return it }
        val def = GameCatalog.CHAR_MODELS.getOrNull(charIndex) ?: return null
        return try {
            glbLoader.load(def.assetPath).also { charModels[charIndex] = it }
        } catch (_: Exception) {
            null
        }
    }

    private fun getOrLoadWeapon(weaponId: Int): GlbModel? {
        weaponModels[weaponId]?.let { return it }
        val wm = GameCatalog.WEAPON_MODELS[weaponId] ?: return null
        return try {
            glbLoader.load("models/${wm.file}").also { weaponModels[weaponId] = it }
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
