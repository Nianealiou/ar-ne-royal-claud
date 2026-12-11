package com.example.game

import android.content.res.AssetManager
import com.example.data.*
import com.example.engine3d.GlbLoader
import com.example.engine3d.GlesRenderer
import com.example.math.*
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.*

data class PlayerInputState(
    var moveX: Float = 0f,
    var moveZ: Float = 0f,
    var lookDeltaYaw: Float = 0f,
    var lookDeltaPitch: Float = 0f,
    var fireHeld: Boolean = false,
    var adsHeld: Boolean = false,
    var sprintToggle: Boolean = false,
    var jetHeld: Boolean = false,
    var jumpEdge: Boolean = false,
    var crouchEdge: Boolean = false,
    var proneEdge: Boolean = false,
    var reloadEdge: Boolean = false,
    var swapEdge: Boolean = false,
    var interactEdge: Boolean = false,
    var zoomEdge: Boolean = false,
    var breathHeld: Boolean = false,
    var grenadeAiming: Boolean = false,
    var grenadeReleaseEdge: Boolean = false,
    var slotRequest: Int = -1
)

class GameSimulation(
    private val assets: AssetManager,
    private val glbLoader: GlbLoader,
    private val audio: AudioEngine,
    private val renderer: GlesRenderer
) {
    @Volatile var world: WorldCollider? = null
    @Volatile var isRunning: Boolean = false
    @Volatile var isPaused: Boolean = false
    @Volatile var isEnding: Boolean = false
    @Volatile var timeSec: Float = 0f
    @Volatile var isLobbyPreview: Boolean = true

    var matchCfg: MatchConfig = MatchConfig()
    var loadout: LoadoutConfig = LoadoutConfig()
    var settings: SettingsState = SettingsState()
    var profile: ProfileState = ProfileState()

    val fighters = CopyOnWriteArrayList<Fighter>()
    val chests = CopyOnWriteArrayList<ChestObj>()
    val loot = CopyOnWriteArrayList<LootObj>()
    val nades = CopyOnWriteArrayList<GrenadeObj>()
    val clouds = CopyOnWriteArrayList<NadeCloudObj>()
    val rockets = CopyOnWriteArrayList<RocketObj>()
    val tracers = CopyOnWriteArrayList<TracerObj>()
    val particles = CopyOnWriteArrayList<ParticleObj>()
    val bases = CopyOnWriteArrayList<TeamBaseObj>()
    val flags = CopyOnWriteArrayList<FlagObj>()
    val killFeed = CopyOnWriteArrayList<KillFeedEntry>()
    val throwArcPoints = CopyOnWriteArrayList<Vec3>()

    val zone = StormZone()
    val plane = CargoPlaneState()
    val input = PlayerInputState()

    private val camPos = Vec3(0f, 2f, 5f)
    private var camYaw = 0f
    private var camPitch = 0f
    private var camFov = 75f
    private var hitmarkerTimer = 0f
    private var headshotBannerTimer = 0f
    private var damageFlashAlpha = 0f
    private var damageDirAngle = 0f
    private var damageDirTimer = 0f
    private var toastMsg: String? = null
    private var toastTimer = 0f
    private var fpsBobPhase = 0f
    private var fpsKick = 0f
    private var nextEntityId = 100
    private var killFeedId = 1L

    var lobbyOrbitYaw = 0.25f
    var lobbyOrbitZoom = 3.8f
    var lobbyFirePulse = 0f
    var thirdPersonCam = false

    // LAN packet callbacks wired when LAN mode is active
    var onLanBroadcastEvent: ((type: String, payload: org.json.JSONObject) -> Unit)? = null
    var onMatchEnded: ((EndMatchResult) -> Unit)? = null
    var isLanMatch = false
    var isLanHost = false
    var lanBotFill = 0
    var lanRosterNames: List<String> = emptyList()

    fun getLocalPlayer(): Fighter? = fighters.firstOrNull { it.isPlayer }

    fun toast(msg: String, durSec: Float = 2.0f) {
        toastMsg = msg
        toastTimer = durSec
    }

    fun startMatch(
        cfg: MatchConfig,
        ld: LoadoutConfig,
        st: SettingsState,
        pf: ProfileState,
        onProgress: (Float, String) -> Unit
    ) {
        matchCfg = cfg
        loadout = ld
        settings = st
        profile = pf
        thirdPersonCam = ld.thirdPerson

        isRunning = false
        isPaused = false
        isEnding = false
        timeSec = 0f

        fighters.clear(); chests.clear(); loot.clear(); nades.clear()
        clouds.clear(); rockets.clear(); tracers.clear(); particles.clear()
        bases.clear(); flags.clear(); killFeed.clear(); throwArcPoints.clear()

        onProgress(0.15f, "Chargement de la carte…")
        val mapDef = GameCatalog.MAPS[cfg.mapIndex.coerceIn(0, GameCatalog.MAPS.lastIndex)]
        val mapModel = glbLoader.load("maps/${mapDef.key}.glb")
        val tris = glbLoader.extractWorldTriangles(mapModel)
        val col = WorldCollider.loadFromAssets(assets, mapDef.key, tris)
        world = col
        BotAiController.bindWorld(col)
        renderer.loadedMapModel = mapModel
        renderer.loadedMapIndex = cfg.mapIndex

        onProgress(0.45f, "Préparation du terrain…")
        setupStormZone(col)
        spawnChests(col)
        setupBasesAndFlags(col)

        onProgress(0.70f, "Déploiement des combattants…")
        spawnFighters(col)

        val usePlane = !cfg.isRespawn && !isLanMatch
        if (usePlane) {
            setupCargoPlane(col)
            audio.setPlaneLoop(true)
        } else {
            plane.active = false
            audio.setPlaneLoop(false)
            fighters.forEach { respawnAtArena(it, col) }
        }

        audio.startAmbient(mapDef.ambientSfx)
        isLobbyPreview = false
        isRunning = true
        onProgress(1.0f, "Prêt !")
    }

    private fun setupStormZone(col: WorldCollider) {
        zone.active = !matchCfg.isRespawn
        if (!zone.active) return
        zone.center.copy(col.center())
        zone.r0 = max(col.maxBound[0] - col.minBound[0], col.maxBound[2] - col.minBound[2]) * 0.62f
        zone.r = zone.r0
        zone.rStart = zone.r0
        zone.rTarget = zone.r0
        zone.timer = 60f
        zone.phase = 0
        zone.shrinking = false
    }

    private fun setupCargoPlane(col: WorldCollider) {
        plane.active = true
        val c = col.center()
        val ang = (Math.random() * 2.0 * PI).toFloat()
        val span = max(col.maxBound[0] - col.minBound[0], col.maxBound[2] - col.minBound[2]) * 0.8f
        val dx = sin(ang); val dz = cos(ang)
        plane.dir.set(dx, 0f, dz).normalize()
        plane.yaw = atan2(dx, dz)
        plane.startPos.set(c.x - dx * span, 72f, c.z - dz * span)
        plane.endPos.set(c.x + dx * span, 72f, c.z + dz * span)
        plane.pos.copy(plane.startPos)
        plane.t = 0f
        plane.dur = 22f
        fighters.forEach { f ->
            f.mode = "plane"
            f.pos.set(plane.pos.x, plane.pos.y - 1.5f, plane.pos.z)
            f.ground = false
        }
    }

    private fun spawnChests(col: WorldCollider) {
        val count = 18
        for (i in 0 until count) {
            val p = col.randomWalk()
            val gy = col.groundY(p.x, p.z, p.y + 4f, 16f) ?: p.y
            chests.add(ChestObj(i, Vec3(p.x, gy, p.z), (Math.random() * 6.28).toFloat()))
        }
    }

    private fun setupBasesAndFlags(col: WorldCollider) {
        if (matchCfg.teamMode != 1) return
        val nT = matchCfg.numTeams.coerceIn(2, 3)
        val radius = 42f
        for (t in 0 until nT) {
            val ang = t * (2f * PI.toFloat() / nT)
            val bx = sin(ang) * radius
            val bz = cos(ang) * radius
            val gy = col.groundY(bx, bz, 80f, 120f) ?: 0f
            bases.add(TeamBaseObj(t, Vec3(bx, gy, bz)))
        }
        val tm = matchCfg.teamRule
        val nf = matchCfg.flagsCount
        if (tm == 1 || tm == 2) {
            for (i in 0 until nf) {
                val ang = i * (2f * PI.toFloat() / nf) + 0.4f
                val rad = if (nf == 1) 0f else 14f + (i % 2) * 10f
                val fx = sin(ang) * rad; val fz = cos(ang) * rad
                val gy = col.groundY(fx, fz, 80f, 120f) ?: 0f
                val p = Vec3(fx, gy, fz)
                flags.add(FlagObj(i, -1, -1, "idle", p.clone(), p.clone()))
            }
        } else if (tm == 3) {
            var id = 0
            for (t in 0 until nT) {
                val bp = bases[t].pos
                for (k in 0 until nf) {
                    val a2 = (k - (nf - 1) * 0.5f) * 0.7f
                    val fx = bp.x + cos(a2) * 2.2f
                    val fz = bp.z + sin(a2) * 2.2f
                    val gy = col.groundY(fx, fz, 80f, 120f) ?: bp.y
                    val p = Vec3(fx, gy, fz)
                    flags.add(FlagObj(id++, t, t, "idle", p.clone(), p.clone()))
                }
            }
        }
    }

    private fun spawnFighters(col: WorldCollider) {
        val isTeam = matchCfg.teamMode == 1
        val nT = if (isTeam) matchCfg.numTeams.coerceIn(2, 3) else 1
        val pTeam = if (isTeam) {
            if (matchCfg.myTeam < 0) (Math.random() * nT).toInt() else matchCfg.myTeam.coerceIn(0, nT - 1)
        } else 0

        val player = Fighter(
            id = 1,
            name = profile.name,
            team = pTeam,
            isPlayer = true,
            color = loadout.color,
            charIndex = loadout.charIndex,
            look = loadout.look
        )
        player.inv[0] = WeaponSlot(loadout.meleeWeapon, 0, 0)
        val startW = if (matchCfg.isRespawn) loadout.startWeapon else 0
        equipWeaponToSlot(player, startW, 1)
        player.curSlot = 1
        player.dualId = if (loadout.dualPistol && GameCatalog.WEAPON_STATS[startW].cat == "Pistolet") startW else 0
        player.nades.clear(); player.nades.addAll(loadout.nades)
        fighters.add(player)

        val botTeams = ArrayList<Int>()
        if (isTeam) {
            for (t in 0 until nT) {
                val sz = matchCfg.teamSizes.getOrElse(t) { 2 }
                val cnt = max(0, sz - if (pTeam == t) 1 else 0)
                repeat(cnt) { botTeams.add(t) }
            }
        } else {
            val count = if (isLanMatch) lanBotFill else max(1, matchCfg.totalPlayers - 1)
            for (k in 0 until count) botTeams.add(k + 1)
        }

        val respawnWeapons = listOf(6, 7, 2, 3)
        val brWeapons = listOf(0, 0, 1, 2, 20, 24)
        for ((idx, bt) in botTeams.withIndex()) {
            val botName = (if (isTeam && bt == pTeam) "Allié " else "") + GameCatalog.BOT_NAMES[idx % GameCatalog.BOT_NAMES.size]
            val cHex = GameCatalog.CLOTH_COLORS[(idx * 5 + 3) % GameCatalog.CLOTH_COLORS.size]
            val botLook = LookConfig(top = cHex, bottom = GameCatalog.CLOTH_COLORS[(idx * 3) % GameCatalog.CLOTH_COLORS.size])
            val bot = Fighter(
                id = 10 + idx,
                name = botName,
                team = bt,
                isPlayer = false,
                color = cHex,
                charIndex = (idx + 1) % GameCatalog.CHAR_MODELS.size,
                look = botLook
            )
            bot.inv[0] = WeaponSlot(if (idx % 2 == 0) 14 else 15, 0, 0)
            val bw = if (matchCfg.isRespawn) respawnWeapons[idx % respawnWeapons.size] else brWeapons[idx % brWeapons.size]
            equipWeaponToSlot(bot, bw, 1)
            bot.curSlot = 1
            bot.ai = BotAiController.createBotState(matchCfg.botDifficulty)
            fighters.add(bot)
        }
    }

    private fun equipWeaponToSlot(f: Fighter, wId: Int, slotIdx: Int) {
        val st = GameCatalog.WEAPON_STATS[wId]
        f.inv[slotIdx] = WeaponSlot(wId, st.mag, st.mag * (st.mags - 1).coerceAtLeast(1))
    }

    private fun respawnAtArena(f: Fighter, col: WorldCollider) {
        val base = if (matchCfg.teamMode == 1) bases.firstOrNull { it.team == f.team } else null
        val p = if (base != null) {
            val rx = base.pos.x + randRange(-3f, 3f)
            val rz = base.pos.z + randRange(-3f, 3f)
            val gy = col.groundY(rx, rz, base.pos.y + 6f, 40f) ?: base.pos.y
            Vec3(rx, gy, rz)
        } else col.randomWalk()
        f.pos.copy(p)
        f.vel.set(0f, 0f, 0f)
        f.hp = 100f
        f.shield = 0f
        f.alive = true
        f.mode = "normal"
        f.stance = 0; f.height = 1.75f
        f.ground = true
        f.inv.forEach { sl ->
            if (sl != null) {
                val st = GameCatalog.WEAPON_STATS[sl.w]
                sl.mag = st.mag
                sl.res = st.mag * (st.mags - 1).coerceAtLeast(1)
            }
        }
    }

    fun stepFrame(dtRaw: Float) {
        val dt = dtRaw.coerceIn(0.001f, 0.05f)
        if (isLobbyPreview) {
            timeSec += dt
            lobbyFirePulse = max(0f, lobbyFirePulse - dt * 4f)
            return
        }
        if (!isRunning || isPaused) return
        val col = world ?: return

        timeSec += dt
        if (matchCfg.timeLimitSec > 0 && timeSec >= matchCfg.timeLimitSec && !isEnding) {
            checkMatchEnd(timeExpired = true)
            return
        }

        // Decay screen VFX
        hitmarkerTimer = max(0f, hitmarkerTimer - dt)
        headshotBannerTimer = max(0f, headshotBannerTimer - dt)
        damageFlashAlpha = max(0f, damageFlashAlpha - dt * 1.8f)
        damageDirTimer = max(0f, damageDirTimer - dt)
        fpsKick = max(0f, fpsKick - dt * 6f)
        if (toastTimer > 0f) {
            toastTimer -= dt
            if (toastTimer <= 0f) toastMsg = null
        }

        // Update cargo plane
        if (plane.active) {
            plane.t += dt
            val frac = (plane.t / plane.dur).coerceIn(0f, 1f)
            plane.pos.set(
                lerpF(plane.startPos.x, plane.endPos.x, frac),
                plane.startPos.y,
                lerpF(plane.startPos.z, plane.endPos.z, frac)
            )
            val lp = getLocalPlayer()
            if (plane.t > plane.dur * 0.86f && lp != null && lp.mode == "plane") {
                jumpFromPlane(lp)
                toast("Saut forcé !", 2f)
            }
            if (plane.t >= plane.dur) {
                plane.active = false
                audio.setPlaneLoop(false)
            }
        }

        // Update Storm Zone
        updateStormZone(dt)

        // Update Fighters
        for (f in fighters) {
            f.fireCd = max(0f, f.fireCd - dt)
            f.flashT = max(0f, f.flashT - dt)
            f.recoilAcc = max(0f, f.recoilAcc - dt * 4f)
            f.meleeSwingT = max(0f, f.meleeSwingT - dt * 3.5f)
            if (f.reloadT >= 0f) {
                f.reloadT -= dt
                if (f.reloadT <= 0f) finishReload(f)
            }

            if (!f.alive) {
                f.deadT += dt
                if (f.flung || !f.ground) {
                    f.vel.y -= 22f * dt
                    f.pos.addScaled(f.vel, dt)
                    if (col.collide(f.pos, 0.3f, 0.5f).ground && f.vel.y < 0f) {
                        f.vel.set(0f, 0f, 0f); f.ground = true; f.flung = false
                    }
                    col.clampBounds(f.pos)
                }
                if (matchCfg.isRespawn && f.respT > 0f) {
                    f.respT -= dt
                    if (f.respT <= 0f) respawnAtArena(f, col)
                }
                continue
            }

            if (f.isPlayer) {
                updateLocalPlayer(f, dt, col)
            } else if (f.remoteSlotId < 0) {
                BotAiController.updateBot(f, dt, this)
            }

            // Passive jetfuel / stamina regen
            if (!f.jet) f.jetFuel = min(1f, f.jetFuel + dt * 0.22f)
            if (!f.sprint) f.stamina = min(1f, f.stamina + dt * 0.28f)
        }

        updateProjectilesAndNades(dt, col)
        updateFlags(dt, col)
        updateParticlesAndTracers(dt)

        getLocalPlayer()?.let { lp ->
            updateCamera(lp, dt, col)
            audio.setListener(camPos.x, camPos.y, camPos.z, lp.yaw)
            audio.setJetLoop(lp.alive && lp.jet)
        }
    }

    private fun updateLocalPlayer(p: Fighter, dt: Float, col: WorldCollider) {
        val sensK = 0.0024f * settings.sens * (if (p.ads > 0.5f) 0.55f else 1f)
        p.yaw -= input.lookDeltaYaw * sensK * 1.4f
        p.pitch = (p.pitch - input.lookDeltaPitch * sensK * 1.4f).coerceIn(-1.45f, 1.45f)
        input.lookDeltaYaw = 0f; input.lookDeltaPitch = 0f

        if (input.zoomEdge) {
            input.zoomEdge = false
            val st = p.activeWeaponStat()
            if (st != null) {
                val sg = GameCatalog.sightConfig(st.id)
                if (sg.zooms.size > 1) p.zoomIdx = (p.zoomIdx + 1) % sg.zooms.size
            }
        }
        p.breathHold = input.breathHeld && p.breathT > 0.05f
        if (p.breathHold) p.breathT = max(0f, p.breathT - dt * 0.35f)
        else p.breathT = min(1f, p.breathT + dt * 0.25f)

        if (p.mode == "plane") {
            p.pos.set(plane.pos.x, plane.pos.y - 1.5f, plane.pos.z)
            if (input.jumpEdge) {
                input.jumpEdge = false
                jumpFromPlane(p)
            }
            return
        }

        if (p.mode == "drop" || p.mode == "chute") {
            p.dive = input.moveZ < -0.25f
            val fwd = forwardDir(p.yaw, 0f)
            val right = Vec3(cos(p.yaw), 0f, -sin(p.yaw))
            val spd = if (p.mode == "drop") 13f else 8.5f
            val targetVx = (fwd.x * -input.moveZ + right.x * input.moveX) * spd
            val targetVz = (fwd.z * -input.moveZ + right.z * input.moveX) * spd
            p.vel.x = lerpF(p.vel.x, targetVx, dt * 4f)
            p.vel.z = lerpF(p.vel.z, targetVz, dt * 4f)
            if (input.jumpEdge) {
                input.jumpEdge = false
                if (p.mode == "drop") openChute(p)
            }
            stepAirborneFighter(p, dt)
            return
        }

        // Actions in normal combat mode
        if (input.slotRequest in 0..4) {
            val sr = input.slotRequest; input.slotRequest = -1
            if (p.inv[sr] != null && sr != p.curSlot) {
                p.curSlot = sr; p.reloadT = -1f
                audio.play("item_equip", 0.55f)
            }
        }
        if (input.swapEdge) {
            input.swapEdge = false
            val valid = (0..4).filter { p.inv[it] != null }
            if (valid.size > 1) {
                val curIdx = valid.indexOf(p.curSlot)
                p.curSlot = valid[(curIdx + 1) % valid.size]
                p.reloadT = -1f
                audio.play("item_equip", 0.55f)
            }
        }
        if (input.reloadEdge) {
            input.reloadEdge = false
            startReload(p)
        }
        if (input.crouchEdge) {
            input.crouchEdge = false
            p.stance = if (p.stance == 1) 0 else 1
            p.height = if (p.stance == 1) 1.15f else 1.75f
        }
        if (input.proneEdge) {
            input.proneEdge = false
            p.stance = if (p.stance == 2) 0 else 2
            p.height = if (p.stance == 2) 0.55f else 1.75f
        }
        if (input.interactEdge) {
            input.interactEdge = false
            chests.firstOrNull { !it.open && it.pos.dist(p.pos) < 3.0f }?.let { openChest(it, p) }
            loot.firstOrNull { it.pos.dist(p.pos) < 2.6f }?.let { pickupLoot(p, it) }
        }

        // Grenade trajectory & throw
        throwArcPoints.clear()
        if (input.grenadeAiming && p.nades.isNotEmpty()) {
            computeThrowArc(p)
        }
        if (input.grenadeReleaseEdge) {
            input.grenadeReleaseEdge = false
            throwArcPoints.clear()
            if (p.nades.isNotEmpty()) throwGrenade(p, 0f)
        }

        // ADS
        val sg = p.activeWeaponStat()?.let { GameCatalog.sightConfig(it.id) }
        val targetAds = if (input.adsHeld && p.reloadT < 0f && !p.sprint && sg?.type != "none") 1f else 0f
        p.ads = lerpF(p.ads, targetAds, min(1f, dt * (sg?.aimSpeed ?: 9f)))

        // Movement & Jetpack
        val fwd = forwardDir(p.yaw, 0f)
        val right = Vec3(cos(p.yaw), 0f, -sin(p.yaw))
        var wx = fwd.x * -input.moveZ + right.x * input.moveX
        var wz = fwd.z * -input.moveZ + right.z * input.moveX
        val wl = hypot(wx, wz)
        if (wl > 1f) { wx /= wl; wz /= wl }

        p.sprint = (input.sprintToggle || -input.moveZ > 0.85f) && p.ads < 0.2f && p.stance == 0 && p.stamina > 0.05f && wl > 0.1f
        if (p.sprint) p.stamina = max(0f, p.stamina - dt * 0.16f)

        val moveSpeed = when {
            p.stance == 2 -> 1.6f
            p.stance == 1 -> 2.7f
            p.ads > 0.5f -> 2.8f
            p.sprint -> 7.4f
            else -> 4.9f
        }

        if (input.jetHeld && p.jetFuel > 0.02f) {
            p.jet = true
            p.jetFuel = max(0f, p.jetFuel - dt * 0.34f)
            p.vel.y = lerpF(p.vel.y, 7.2f, dt * 8f)
            p.ground = false
        } else {
            p.jet = false
        }

        val jmp = input.jumpEdge
        input.jumpEdge = false
        moveGroundFighter(p, wx, wz, moveSpeed, jmp, dt)

        // Shooting (auto or tap)
        if (input.fireHeld) {
            val st = p.activeWeaponStat()
            if (st != null) {
                if (st.auto || p.fireCd <= 0f) {
                    if (st.auto) fireWeapon(p)
                    else {
                        fireWeapon(p)
                        input.fireHeld = false
                    }
                }
            }
        }
    }

    fun jumpFromPlane(f: Fighter) {
        if (f.mode != "plane") return
        f.mode = "drop"
        f.ground = false
        f.vel.set(plane.dir.x * 6f, -3f, plane.dir.z * 6f)
        if (f.isPlayer) {
            audio.setPlaneLoop(false)
            audio.play("whoosh", 0.7f)
        }
    }

    fun openChute(f: Fighter) {
        if (f.mode != "drop") return
        f.mode = "chute"
        f.vel.y = max(f.vel.y, -5.5f)
        if (f.isPlayer) audio.play("chute", 0.75f)
    }

    fun stepAirborneFighter(f: Fighter, dt: Float) {
        val col = world ?: return
        val termVy = if (f.mode == "chute") -5.2f else if (f.dive) -28f else -17f
        f.vel.y = lerpF(f.vel.y, termVy, dt * 2.5f)
        f.pos.addScaled(f.vel, dt)
        col.clampBounds(f.pos)
        if (f.mode == "drop" && f.pos.y < 20f) openChute(f)
        val gy = col.groundY(f.pos.x, f.pos.z, f.pos.y + 1.5f, 4f)
        if (gy != null && f.pos.y <= gy + 0.05f) {
            f.pos.y = gy
            f.vel.set(0f, 0f, 0f)
            f.mode = "normal"
            f.ground = true
            if (f.isPlayer) audio.play("land", 0.65f)
        }
    }

    fun moveGroundFighter(f: Fighter, wx: Float, wz: Float, speed: Float, jump: Boolean, dt: Float) {
        val col = world ?: return
        val accel = if (f.ground) 16f else 3.2f
        f.vel.x = lerpF(f.vel.x, wx * speed, min(1f, accel * dt))
        f.vel.z = lerpF(f.vel.z, wz * speed, min(1f, accel * dt))
        if (!f.jet) {
            f.vel.y = max(-45f, f.vel.y - 22f * dt)
        }
        f.airT = if (f.ground) 0f else f.airT + dt
        if (jump && (f.ground || f.airT < 0.14f) && f.stance == 0) {
            f.vel.y = 6.8f
            f.ground = false
            f.airT = 1f
            if (f.isPlayer) audio.play("jump", 0.55f)
        }

        val stepDist = max(hypot(f.vel.x, f.vel.z) * dt, abs(f.vel.y) * dt * 0.8f)
        val subSteps = ceil(stepDist / 0.11f).toInt().coerceIn(1, 14)
        val sdt = dt / subSteps
        var landed = false
        val prevGround = f.ground

        for (s in 0 until subSteps) {
            val prevPos = f.pos.clone()
            val dx = f.vel.x * sdt
            val dz = f.vel.z * sdt
            f.pos.addScaled(f.vel, sdt)
            var res = col.collide(f.pos, f.radius, f.height)

            // Step-up climbing over stairs & low ledges
            val hWanted = hypot(dx, dz)
            val hGot = hypot(f.pos.x - prevPos.x, f.pos.z - prevPos.z)
            if ((f.ground || landed) && hWanted > 1e-4f && hGot < hWanted * 0.92f) {
                for (sh in floatArrayOf(0.35f, 0.65f, 0.95f)) {
                    val cand = Vec3(prevPos.x + dx, prevPos.y + sh, prevPos.z + dz)
                    col.collide(cand, f.radius, f.height)
                    val gy = col.groundY(cand.x, cand.z, cand.y + 0.15f, sh + 0.4f)
                    if (gy != null && gy >= prevPos.y - 0.08f && gy <= prevPos.y + sh) {
                        cand.y = gy
                        res = col.collide(cand, f.radius, f.height)
                        f.pos.copy(cand)
                        f.vel.y = max(0f, f.vel.y)
                        landed = true
                        break
                    }
                }
            }
            if (res.ground && f.vel.y <= 0.5f) {
                landed = true
                f.vel.y = 0f
            }
        }
        f.ground = landed
        col.clampBounds(f.pos)

        val hSpd = hypot(f.vel.x, f.vel.z)
        if (f.ground && hSpd > 1f) {
            val stepScale = if (f.stance == 1) 1.4f else if (f.stance == 2) 0.9f else if (f.sprint) 2.6f else 2.1f
            f.stepT -= dt * hSpd / stepScale
            if (f.stepT <= 0f) {
                f.stepT = 1f
                val stepSfx = GameCatalog.MAPS[matchCfg.mapIndex].stepSfx
                audio.play(stepSfx, if (f.isPlayer) 0.35f else 0.45f, pos = if (f.isPlayer) null else f.pos, refDist = 3f, maxDist = 28f, jitter = 0.2f)
            }
        } else if (!prevGround && landed && f.isPlayer) {
            audio.play("land", 0.45f)
        }
    }

    fun startReload(f: Fighter) {
        val sl = f.activeWeaponSlot() ?: return
        val st = GameCatalog.WEAPON_STATS[sl.w]
        if (st.isMelee || f.reloadT >= 0f || sl.mag >= st.mag || sl.res <= 0) return
        f.reloadMax = st.reload
        f.reloadT = st.reload
        val sfx = when {
            st.cat == "Pompe" -> "shotgun_rack"
            st.cat == "Pistolet" -> "pistol_reload"
            else -> "ar_reload"
        }
        audio.play(sfx, 0.7f, pos = if (f.isPlayer) null else f.pos, maxDist = 25f)
    }

    private fun finishReload(f: Fighter) {
        f.reloadT = -1f
        val sl = f.activeWeaponSlot() ?: return
        val st = GameCatalog.WEAPON_STATS[sl.w]
        val take = min(st.mag - sl.mag, sl.res)
        sl.mag += take
        sl.res -= take
    }

    fun fireWeapon(f: Fighter, overrideDir: Vec3? = null): Boolean {
        val col = world ?: return false
        val sl = f.activeWeaponSlot() ?: return false
        val st = GameCatalog.WEAPON_STATS[sl.w]
        if (!f.alive || f.mode != "normal" || f.reloadT >= 0f || f.fireCd > 0f) return false

        if (st.isMelee) {
            f.fireCd = st.rate
            f.meleeSwingT = 1f
            audio.play("knife", 0.75f, pos = if (f.isPlayer) null else f.pos, maxDist = 18f)
            val eye = f.eyePos()
            val dir = forwardDir(f.yaw, f.pitch)
            for (other in fighters) {
                if (other.id == f.id || !other.alive || other.team == f.team) continue
                if (other.pos.dist(f.pos) <= st.reach) {
                    val to = other.chestPos().sub(eye).normalize()
                    if (to.dot(dir) > 0.35f) {
                        applyDamage(other, st.dmg, f, false, "melee", eye)
                        audio.play("punch", 0.7f)
                    }
                }
            }
            return true
        }

        if (sl.mag <= 0) {
            startReload(f)
            if (f.isPlayer) audio.play("low_ammo", 0.5f)
            return false
        }

        sl.mag--
        f.fireCd = st.rate
        f.lastFireT = timeSec
        f.flashT = 0.06f
        f.recoilAcc = min(10f, f.recoilAcc + 1f)
        if (f.isPlayer) {
            fpsKick = 1f
            f.pitch = (f.pitch + st.recoil * (if (f.ads > 0.5f) 0.55f else 1f)).coerceIn(-1.45f, 1.45f)
        }

        audio.play(GameCatalog.weaponShotSfx(st), if (f.isPlayer) 0.85f else 0.75f, pos = if (f.isPlayer) null else f.pos, jitter = 0.08f)

        val origin = if (f.isPlayer && !thirdPersonCam) camPos.clone() else f.eyePos()
        val baseDir = overrideDir ?: forwardDir(f.yaw, f.pitch)

        if (st.isRocket) {
            rockets.add(RocketObj(nextEntityId++, f.id, f.team, origin.clone().addScaled(baseDir, 0.7f), baseDir.clone().scale(st.projSpeed), st.dmg, st.blastRadius, st.projGravity))
            return true
        }

        val muzzleTmp = Vec3()
        val muzzleStart = if (f.pose?.getBoneWorldPos("Wrist.R", muzzleTmp) == true) muzzleTmp else origin.clone().addScaled(baseDir, 0.5f)
        val spread = st.spreadBase * (if (f.ads > 0.5f) 0.25f else 1f) * (if (f.stance == 1) 0.75f else if (f.stance == 2) 0.6f else 1f) * (1f + f.recoilAcc * 0.1f)
        val tracerCol = when {
            st.isEnergy -> 0x670284
            st.isFlame -> 0xFF7B30
            else -> 0xFFE680
        }

        for (pIdx in 0 until st.pellets) {
            val rayDir = Vec3(
                baseDir.x + randRange(-spread, spread),
                baseDir.y + randRange(-spread, spread),
                baseDir.z + randRange(-spread, spread)
            ).normalize()

            // Aim assist soft pull when player
            if (f.isPlayer && settings.aimAssist && st.pellets == 1) {
                applySoftAimAssist(f, origin, rayDir)
            }

            val maxD = if (st.isFlame) 22f else 220f
            val wallHit = col.ray(origin.x, origin.y, origin.z, rayDir.x, rayDir.y, rayDir.z, maxD)
            var bestDist = wallHit?.d ?: maxD
            var hitPoint = wallHit?.point ?: origin.clone().addScaled(rayDir, maxD)
            var hitFighter: Fighter? = null
            var hitHead = false
            var hitMult = 1f

            // Hitbox sphere sweep against enemy fighters
            for (other in fighters) {
                if (other.id == f.id || !other.alive || other.team == f.team || other.mode == "plane") continue
                val headC = Vec3(other.pos.x, other.pos.y + if (other.stance == 1) 1.05f else if (other.stance == 2) 0.35f else 1.56f, other.pos.z)
                val bodyC = other.chestPos()
                val hd = intersectRaySphere(origin, rayDir, headC, 0.23f)
                if (hd != null && hd < bestDist) {
                    bestDist = hd
                    hitPoint = origin.clone().addScaled(rayDir, hd)
                    hitFighter = other
                    hitHead = true
                    hitMult = 2.0f
                }
                val bd = intersectRaySphere(origin, rayDir, bodyC, 0.42f)
                if (bd != null && bd < bestDist) {
                    bestDist = bd
                    hitPoint = origin.clone().addScaled(rayDir, bd)
                    hitFighter = other
                    hitHead = false
                    hitMult = 1.0f
                }
            }

            tracers.add(TracerObj(muzzleStart.clone(), hitPoint.clone(), tracerCol, if (st.isFlame) 0.14f else 0.08f, if (st.isFlame) 0.14f else 0.08f))

            if (hitFighter != null) {
                var dmg = st.dmg * hitMult
                dmg *= if (st.pellets > 1) clampF(1.25f - bestDist / 28f, 0.25f, 1f) else if (st.isSniper) 1f else clampF(1.15f - bestDist / 150f, 0.6f, 1f)
                if (!f.isPlayer) dmg *= 0.36f * (f.ai?.dmgK ?: 1f)
                applyDamage(hitFighter, dmg, f, hitHead, "bullet", origin)
                spawnImpactParticles(hitPoint, 0xFF3A20, 5)
            } else if (wallHit != null) {
                spawnImpactParticles(hitPoint, 0xFFD980, 3)
                if (f.isPlayer) audio.play("hit_concrete", 0.35f, pos = hitPoint, maxDist = 45f)
            }
        }
        return true
    }

    private fun applySoftAimAssist(shooter: Fighter, origin: Vec3, dir: Vec3) {
        var bestDot = 0.985f
        var bestVec: Vec3? = null
        for (other in fighters) {
            if (other.id == shooter.id || !other.alive || other.team == shooter.team || other.mode == "plane") continue
            val to = other.chestPos().sub(origin)
            val d = to.len()
            if (d > 65f || d < 0.5f) continue
            to.scale(1f / d)
            val dp = dir.dot(to)
            if (dp > bestDot && world?.los(origin, other.chestPos()) == true) {
                bestDot = dp
                bestVec = to
            }
        }
        bestVec?.let { bv -> dir.lerp(bv, 0.45f).normalize() }
    }

    fun applyDamage(victim: Fighter, dmg: Float, attacker: Fighter?, isHead: Boolean, cause: String, srcPos: Vec3?) {
        if (!victim.alive || victim.mode == "plane") return
        var rem = dmg
        if (victim.shield > 0f && cause != "zone") {
            val abs = min(victim.shield, rem)
            victim.shield -= abs
            rem -= abs
        }
        victim.hp -= rem
        if (attacker != null) {
            victim.lastAttackerId = attacker.id
            victim.lastAttackerT = timeSec
        }

        if (attacker?.isPlayer == true) {
            hitmarkerTimer = 0.22f
            audio.play("hitmarker", 0.7f)
            if (isHead) {
                headshotBannerTimer = 1.5f
                audio.playHeadshotVoice()
            }
        }

        if (victim.isPlayer) {
            damageFlashAlpha = 0.65f
            audio.play("hurt", 0.65f)
            if (srcPos != null) {
                val dx = srcPos.x - victim.pos.x
                val dz = srcPos.z - victim.pos.z
                damageDirAngle = wrapAngle(atan2(-dx, -dz) - victim.yaw)
                damageDirTimer = 1.1f
            }
        }

        if (victim.hp <= 0f) {
            handleElimination(victim, attacker, isHead, cause, srcPos)
        }
    }

    private fun handleElimination(victim: Fighter, killer: Fighter?, isHead: Boolean, cause: String, srcPos: Vec3?) {
        victim.alive = false
        victim.mode = "dead"
        victim.deadT = 0f
        victim.reloadT = -1f
        victim.deaths++

        if (cause == "explosion" && srcPos != null) {
            val d = victim.pos.clone().sub(srcPos).apply { y = 0f }.normalize()
            victim.vel.set(d.x * 7f, 7f, d.z * 7f)
            victim.flung = true
            victim.ground = false
        }

        // Drop carried flag
        if (victim.carryingFlagId >= 0) {
            flags.firstOrNull { it.id == victim.carryingFlagId }?.let { fl ->
                fl.carrierId = -1
                fl.state = "dropped"
                val gy = world?.groundY(victim.pos.x, victim.pos.z, victim.pos.y + 2f, 40f) ?: victim.pos.y
                fl.pos.set(victim.pos.x, gy, victim.pos.z)
                victim.carryingFlagId = -1
            }
        }

        // Drop victim's weapon if not respawn
        if (!matchCfg.isRespawn) {
            victim.inv[1]?.let { sl ->
                loot.add(LootObj(nextEntityId++, "w", sl.w, Vec3(victim.pos.x, victim.pos.y + 0.5f, victim.pos.z)))
            }
        }

        if (killer != null && killer.id != victim.id) {
            killer.kills++
            val icon = if (isHead) "⌖ " else ""
            killFeed.add(0, KillFeedEntry(killFeedId++, "$icon${killer.name} → ${victim.name}", if (killer.isPlayer) 0xFFD23F else 0xFFFFFF))
            if (killFeed.size > 4) killFeed.removeAt(killFeed.lastIndex)
        } else {
            killFeed.add(0, KillFeedEntry(killFeedId++, "${victim.name} ($cause)", 0xFFFF7A7A.toInt()))
            if (killFeed.size > 4) killFeed.removeAt(killFeed.lastIndex)
        }

        audio.play("body_fall", 0.6f, pos = victim.pos, maxDist = 30f)

        val canRespawn = matchCfg.lives == 0 || victim.deaths < matchCfg.lives
        if (matchCfg.isRespawn && canRespawn) {
            victim.respT = 3.2f
            if (victim.isPlayer && matchCfg.lives > 1) {
                toast("Vies restantes : ${matchCfg.lives - victim.deaths}", 2.2f)
            }
        } else {
            victim.respT = 0f
        }
        checkMatchEnd(timeExpired = false)
    }

    private fun checkMatchEnd(timeExpired: Boolean) {
        if (isEnding) return
        val lp = getLocalPlayer() ?: return
        val aliveTeams = fighters.filter { it.alive || (matchCfg.isRespawn && it.respT > 0f) }.map { it.team }.distinct()

        var shouldEnd = false
        var win = false
        if (timeExpired) {
            shouldEnd = true
            win = if (matchCfg.teamMode == 1) {
                val myScore = if (matchCfg.teamRule > 0) bases.getOrNull(lp.team)?.score ?: 0 else fighters.filter { it.team == lp.team }.sumOf { it.kills }
                val bestOther = (0 until matchCfg.numTeams).filter { it != lp.team }.maxOfOrNull { t ->
                    if (matchCfg.teamRule > 0) bases.getOrNull(t)?.score ?: 0 else fighters.filter { it.team == t }.sumOf { it.kills }
                } ?: 0
                myScore >= bestOther
            } else {
                lp.kills >= (fighters.maxOfOrNull { it.kills } ?: 0)
            }
        } else if (!lp.alive && (!matchCfg.isRespawn || lp.respT <= 0f)) {
            shouldEnd = true
            win = false
        } else if (aliveTeams.size <= 1 && fighters.size > 1) {
            shouldEnd = true
            win = aliveTeams.contains(lp.team)
        }

        if (shouldEnd) {
            finishMatch(win)
        }
    }

    fun finishMatch(win: Boolean) {
        if (isEnding) return
        isEnding = true
        isRunning = false
        audio.setJetLoop(false)
        audio.setPlaneLoop(false)
        audio.stopAmbient()
        audio.play(if (win) "victory" else "game_over", 0.85f)

        val lp = getLocalPlayer()
        val kills = lp?.kills ?: 0
        val deaths = lp?.deaths ?: 0
        val aliveCount = fighters.count { it.alive }
        val rank = if (win) 1 else aliveCount + 1
        val xp = (kills * 25 + if (win) 120 else 25).coerceAtLeast(15)

        val (summary, lbl) = if (matchCfg.teamMode == 1) {
            val s = (0 until matchCfg.numTeams).joinToString(" - ") { t ->
                if (matchCfg.teamRule > 0) (bases.getOrNull(t)?.score ?: 0).toString()
                else fighters.filter { it.team == t }.sumOf { it.kills }.toString()
            }
            s to if (matchCfg.numTeams == 3) "score A / B / C" else "score A / B"
        } else {
            aliveCount.toString() to "survivants"
        }

        val oldLv = profile.level
        var newXp = profile.xp + xp
        var newLv = oldLv
        while (newXp >= 100 + newLv * 50) {
            newXp -= (100 + newLv * 50)
            newLv++
        }
        profile = profile.copy(
            xp = newXp,
            level = newLv,
            games = profile.games + 1,
            wins = profile.wins + if (win) 1 else 0,
            kills = profile.kills + kills
        )

        onMatchEnded?.invoke(
            EndMatchResult(
                win = win,
                rank = rank,
                totalPlayers = fighters.size,
                kills = kills,
                deaths = deaths,
                scoreSummary = summary,
                scoreLabel = lbl,
                durationSec = timeSec.toInt(),
                xpGained = xp,
                leveledUp = newLv > oldLv,
                newLevel = newLv,
                isRespawnMode = matchCfg.isRespawn
            )
        )
    }

    fun throwGrenade(f: Fighter, extraErr: Float = 0f) {
        if (f.nades.isEmpty()) return
        val gType = f.nades.removeAt(0)
        val eye = f.eyePos()
        val dir = forwardDir(f.yaw + randRange(-extraErr, extraErr), (f.pitch + 0.22f).coerceIn(-1.2f, 1.2f))
        nades.add(GrenadeObj(nextEntityId++, f.id, f.team, gType, eye.clone().addScaled(dir, 0.5f), dir.scale(17f), 1.6f))
        audio.play("grenade_pin", 0.65f, pos = if (f.isPlayer) null else f.pos, maxDist = 25f)
    }

    private fun computeThrowArc(p: Fighter) {
        val eye = p.eyePos()
        val dir = forwardDir(p.yaw, (p.pitch + 0.22f).coerceIn(-1.2f, 1.2f))
        val pos = eye.clone().addScaled(dir, 0.5f)
        val vel = dir.scale(17f)
        for (i in 0 until 18) {
            throwArcPoints.add(pos.clone())
            vel.y -= 18f * 0.08f
            pos.addScaled(vel, 0.08f)
        }
    }

    private fun updateStormZone(dt: Float) {
        if (!zone.active) return
        zone.timer -= dt
        if (!zone.shrinking && zone.timer <= 0f) {
            zone.shrinking = true
            zone.phase++
            zone.rStart = zone.r
            zone.rTarget = max(6f, zone.r * 0.6f)
            zone.shrinkDur = 25f
            zone.timer = 25f
            toast("La zone se réduit !", 2.2f)
            val ang = (Math.random() * 6.28).toFloat()
            val shift = zone.r * 0.15f
            zone.center.x += cos(ang) * shift * 0.3f
            zone.center.z += sin(ang) * shift * 0.3f
        }
        if (zone.shrinking) {
            val f = 1f - (zone.timer / zone.shrinkDur).coerceIn(0f, 1f)
            zone.r = lerpF(zone.rStart, zone.rTarget, f)
            if (zone.timer <= 0f) {
                zone.shrinking = false
                zone.timer = 35f
            }
        }
        for (f in fighters) {
            if (!f.alive || f.mode == "plane") continue
            if (hypot(f.pos.x - zone.center.x, f.pos.z - zone.center.z) > zone.r) {
                f.outZoneDamageT += dt
                if (f.outZoneDamageT >= 1f) {
                    f.outZoneDamageT = 0f
                    applyDamage(f, 2f + zone.phase * 1.5f, null, false, "zone", null)
                }
            }
        }
    }

    private fun updateProjectilesAndNades(dt: Float, col: WorldCollider) {
        val rIt = rockets.iterator()
        val toRemoveR = ArrayList<RocketObj>()
        while (rIt.hasNext()) {
            val r = rIt.next()
            r.life -= dt
            r.vel.y -= r.gravity * dt
            val step = r.vel.clone().scale(dt)
            val dist = step.len().coerceAtLeast(0.01f)
            val hit = col.ray(r.pos.x, r.pos.y, r.pos.z, step.x / dist, step.y / dist, step.z / dist, dist)
            if (hit != null || r.life <= 0f) {
                explodeAt(hit?.point ?: r.pos, r.radius, r.dmg, r.ownerId)
                toRemoveR.add(r)
            } else {
                r.pos.add(step)
            }
        }
        rockets.removeAll(toRemoveR.toSet())

        val toRemoveN = ArrayList<GrenadeObj>()
        for (g in nades) {
            g.fuse -= dt
            g.vel.y -= 18f * dt
            val next = g.pos.clone().addScaled(g.vel, dt)
            val hit = col.ray(g.pos.x, g.pos.y, g.pos.z, g.vel.x, g.vel.y, g.vel.z, g.vel.len() * dt + 0.1f)
            if (hit != null) {
                val n = hit.normal
                val dot = g.vel.dot(n)
                g.vel.addScaled(n, -1.6f * dot).scale(0.55f)
                audio.play("grenade_bounce", 0.5f, pos = g.pos, maxDist = 25f)
            } else {
                g.pos.copy(next)
            }
            if (g.fuse <= 0f) {
                detonateGrenade(g)
                toRemoveN.add(g)
            }
        }
        nades.removeAll(toRemoveN.toSet())

        val toRemoveC = ArrayList<NadeCloudObj>()
        for (cl in clouds) {
            cl.life -= dt
            if (cl.typeId == 2 || cl.typeId == 4) {
                cl.tickT += dt
                if (cl.tickT >= 0.4f) {
                    cl.tickT = 0f
                    val att = fighters.firstOrNull { it.id == cl.ownerId }
                    for (f in fighters) {
                        if (f.alive && f.pos.dist(cl.pos) < cl.radius) {
                            applyDamage(f, if (cl.typeId == 4) 11f else 7f, att, false, "explosion", cl.pos)
                        }
                    }
                }
            }
            if (cl.life <= 0f) toRemoveC.add(cl)
        }
        clouds.removeAll(toRemoveC.toSet())

        for (c in chests) {
            if (c.open && c.openAnim < 1f) c.openAnim = min(1f, c.openAnim + dt * 3f)
        }
        val toRemoveL = ArrayList<LootObj>()
        for (l in loot) {
            l.age += dt
            l.life -= dt
            if (l.life <= 0f) toRemoveL.add(l)
        }
        loot.removeAll(toRemoveL.toSet())
    }

    private fun detonateGrenade(g: GrenadeObj) {
        when (g.typeId) {
            0 -> explodeAt(g.pos, 5.2f, 95f, g.ownerId)
            1 -> {
                clouds.add(NadeCloudObj(g.pos.clone(), 1, 5.5f, 12f, 12f, g.ownerId, g.ownerTeam))
                audio.play("whoosh", 0.7f, pos = g.pos, maxDist = 35f)
            }
            2 -> clouds.add(NadeCloudObj(g.pos.clone(), 2, 4.8f, 10f, 10f, g.ownerId, g.ownerTeam))
            3 -> {
                for (f in fighters) {
                    if (f.alive && f.team == g.ownerTeam && f.pos.dist(g.pos) < 5.5f) {
                        f.shield = min(50f, f.shield + 50f)
                        f.hp = min(100f, f.hp + 20f)
                    }
                }
                audio.play("power_up", 0.7f, pos = g.pos, maxDist = 30f)
            }
            4 -> clouds.add(NadeCloudObj(g.pos.clone(), 4, 4.5f, 9f, 9f, g.ownerId, g.ownerTeam))
        }
    }

    private fun explodeAt(pos: Vec3, radius: Float, maxDmg: Float, ownerId: Int) {
        audio.play("explosion_big", 0.9f, pos = pos, maxDist = 90f)
        spawnImpactParticles(pos, 0xFF8C1A, 16)
        val att = fighters.firstOrNull { it.id == ownerId }
        for (f in fighters) {
            if (!f.alive || f.mode == "plane") continue
            val d = f.pos.dist(pos)
            if (d < radius) {
                val dmg = maxDmg * (1f - d / radius)
                applyDamage(f, dmg, att, false, "explosion", pos)
            }
        }
    }

    private fun updateFlags(dt: Float, col: WorldCollider) {
        if (matchCfg.teamMode != 1 || matchCfg.teamRule == 0 || isEnding) return
        val tm = matchCfg.teamRule
        for (fl in flags) {
            if (fl.state == "carried") {
                val c = fighters.firstOrNull { it.id == fl.carrierId && it.alive }
                if (c == null) {
                    fl.state = "dropped"; fl.carrierId = -1; continue
                }
                fl.pos.set(c.pos.x + sin(c.yaw) * 0.55f, c.pos.y + 1.1f, c.pos.z + cos(c.yaw) * 0.55f)
                val base = bases.firstOrNull { it.team == c.team }
                if (base != null && c.pos.dist(base.pos) < 4.2f) {
                    base.score++
                    c.carryingFlagId = -1
                    fl.carrierId = -1
                    fl.state = if (tm == 1) "scored" else "stolen_scored"
                    toast("${GameCatalog.TEAM_NAMES[c.team]} marque 1 drapeau !", 2f)
                    audio.play("power_up", 0.7f)
                    val remaining = flags.count { it.state != "scored" && it.state != "stolen_scored" }
                    if (remaining == 0) {
                        val lp = getLocalPlayer()
                        val myScore = bases.getOrNull(lp?.team ?: 0)?.score ?: 0
                        val bestOther = bases.filter { it.team != (lp?.team ?: 0) }.maxOfOrNull { it.score } ?: 0
                        finishMatch(myScore >= bestOther)
                    }
                }
            } else if (fl.state == "idle" || fl.state == "dropped") {
                if (tm == 2) {
                    // Domination zone
                    val inside = fighters.filter { it.alive && it.mode == "normal" && it.pos.distXZ(fl.pos) < 3.5f }
                    val teamsIn = inside.map { it.team }.distinct()
                    if (teamsIn.size == 1) {
                        val t = teamsIn[0]
                        if (fl.owner != t) {
                            fl.capTeam = t
                            fl.capProg += dt * 0.28f
                            if (fl.capProg >= 1f) {
                                if (fl.owner >= 0) bases.getOrNull(fl.owner)?.let { it.score = max(0, it.score - 1) }
                                fl.owner = t
                                fl.homeTeam = t
                                bases.getOrNull(t)?.let { it.score++ }
                                fl.capProg = 0f
                                toast("${GameCatalog.TEAM_NAMES[t]} contrôle la zone !", 1.8f)
                                audio.play("power_up", 0.6f)
                            }
                        }
                    } else {
                        fl.capProg = max(0f, fl.capProg - dt * 0.1f)
                    }
                } else {
                    for (f in fighters) {
                        if (!f.alive || f.mode != "normal" || f.carryingFlagId >= 0) continue
                        if (tm == 3 && fl.homeTeam == f.team && fl.state == "idle") continue
                        if (f.pos.dist(fl.pos) < 2.2f) {
                            fl.state = "carried"
                            fl.carrierId = f.id
                            f.carryingFlagId = fl.id
                            if (f.isPlayer) toast("Drapeau récupéré ! Ramène-le à ta base", 2f)
                            break
                        }
                    }
                }
            }
        }
    }

    fun openChest(c: ChestObj, opener: Fighter) {
        if (c.open) return
        c.open = true
        audio.play("chest_open", 0.85f, pos = c.pos, maxDist = 25f)
        fun dropAt(k: Int, kind: String, wId: Int) {
            val ox = c.pos.x + cos(k * 2.1f) * 1.0f
            val oz = c.pos.z + sin(k * 2.1f) * 1.0f
            val gy = world?.groundY(ox, oz, c.pos.y + 1.5f, 5f) ?: c.pos.y
            loot.add(LootObj(nextEntityId++, kind, wId, Vec3(ox, gy + 0.45f, oz)))
        }
        dropAt(0, "w", randomLootWeapon())
        if (Math.random() < 0.5) dropAt(1, "w", randomLootWeapon())
        dropAt(2, "ammo", 0)
        val r = Math.random()
        dropAt(3, if (r < 0.4) "hp" else if (r < 0.75) "sh" else "nade", 0)
    }

    private fun randomLootWeapon(): Int {
        val candidates = GameCatalog.WEAPON_STATS.filter { !it.isMelee }
        val w = candidates[(Math.random() * candidates.size).toInt().coerceIn(0, candidates.lastIndex)]
        return w.id
    }

    fun pickupLoot(f: Fighter, l: LootObj): Boolean {
        when (l.kind) {
            "ammo" -> {
                f.inv.forEach { sl -> if (sl != null) sl.res += GameCatalog.WEAPON_STATS[sl.w].mag }
                if (f.isPlayer) { toast("+ munitions"); audio.play("ammo", 0.6f) }
            }
            "hp" -> {
                if (f.hp >= 100f) return false
                f.hp = min(100f, f.hp + 30f)
                if (f.isPlayer) { toast("+30 santé"); audio.play("health", 0.65f) }
            }
            "sh" -> {
                if (f.shield >= 50f) return false
                f.shield = min(50f, f.shield + 30f)
                if (f.isPlayer) { toast("+30 bouclier"); audio.play("power_up", 0.6f) }
            }
            "nade" -> {
                f.nades.add(loadout.nades.firstOrNull() ?: 0)
                if (f.isPlayer) { toast("+1 grenade"); audio.play("item_equip", 0.6f) }
            }
            "w" -> {
                val freeIdx = (1..4).firstOrNull { f.inv[it] == null } ?: f.curSlot.coerceIn(1, 4)
                equipWeaponToSlot(f, l.weaponId, freeIdx)
                f.curSlot = freeIdx
                if (f.isPlayer) {
                    toast(GameCatalog.WEAPON_STATS[l.weaponId].name)
                    audio.play("item_equip", 0.65f)
                }
            }
        }
        loot.remove(l)
        return true
    }

    private fun updateParticlesAndTracers(dt: Float) {
        tracers.removeAll { it.life -= dt; it.life <= 0f }
        val pDead = ArrayList<ParticleObj>()
        for (p in particles) {
            p.life -= dt
            p.vel.y -= 10f * dt
            p.pos.addScaled(p.vel, dt)
            if (p.life <= 0f) pDead.add(p)
        }
        particles.removeAll(pDead.toSet())
    }

    private fun spawnImpactParticles(pos: Vec3, colorHex: Int, count: Int) {
        repeat(count) {
            particles.add(
                ParticleObj(
                    pos.clone(),
                    Vec3(randRange(-3f, 3f), randRange(1f, 4.5f), randRange(-3f, 3f)),
                    colorHex, randRange(0.06f, 0.14f), 0.35f, 0.35f
                )
            )
        }
    }

    private fun updateCamera(p: Fighter, dt: Float, col: WorldCollider) {
        val sg = p.activeWeaponStat()?.let { GameCatalog.sightConfig(it.id) }
        val zoom = if (p.ads > 0.5f && sg != null) sg.zooms[p.zoomIdx.coerceIn(0, sg.zooms.lastIndex)] else 1f
        val targetFov = settings.fov / zoom
        camFov = lerpF(camFov, targetFov, min(1f, dt * 12f))

        val eye = p.eyePos()
        if (p.mode == "drop" || p.mode == "chute" || thirdPersonCam || !p.alive) {
            val backDist = if (p.mode == "drop" || p.mode == "chute") 4.2f else if (!p.alive) 3.6f else 2.5f
            val dir = forwardDir(p.yaw, p.pitch)
            val target = eye.clone().addScaled(dir, -backDist).apply { y += 0.35f }
            val hit = col.ray(eye.x, eye.y, eye.z, -dir.x, -dir.y, -dir.z, backDist)
            if (hit != null) {
                camPos.copy(eye).addScaled(dir, -max(0.4f, hit.d - 0.25f))
            } else {
                camPos.copy(target)
            }
            camYaw = p.yaw
            camPitch = p.pitch
        } else {
            val breathSway = if (sg?.type == "scope" && p.ads > 0.5f && !p.breathHold) sin(timeSec * 2.2f) * 0.008f else 0f
            camPos.copy(eye)
            camYaw = p.yaw + breathSway
            camPitch = p.pitch + breathSway * 0.6f
        }
        val hSpd = hypot(p.vel.x, p.vel.z)
        if (p.ground && hSpd > 0.5f) {
            fpsBobPhase += dt * hSpd * 1.9f
        }
    }

    fun buildRenderSnapshot(): RenderSceneSnapshot {
        val lp = getLocalPlayer()
        val st = lp?.activeWeaponStat()
        val sg = st?.let { GameCatalog.sightConfig(it.id) }
        val isScope = !isLobbyPreview && lp != null && lp.alive && lp.ads > 0.7f && sg?.type == "scope"
        val drawDistances = floatArrayOf(70f, 110f, 170f)
        return RenderSceneSnapshot(
            isLobby = isLobbyPreview,
            mapIndex = matchCfg.mapIndex,
            timeSec = timeSec,
            camPos = camPos.clone(),
            camYaw = camYaw,
            camPitch = camPitch,
            camFov = camFov,
            drawDistance = drawDistances[settings.drawDist.coerceIn(0, 2)],
            lobbyCharIndex = loadout.charIndex,
            lobbyLook = loadout.look,
            lobbyWeaponId = loadout.startWeapon,
            lobbyOrbitYaw = lobbyOrbitYaw,
            lobbyOrbitZoom = lobbyOrbitZoom,
            lobbyFirePulse = lobbyFirePulse,
            fighters = fighters.toList(),
            localPlayerId = lp?.id ?: -1,
            isThirdPerson = thirdPersonCam,
            isScopeActive = isScope,
            fpsRecoil = fpsKick,
            fpsBobPhase = fpsBobPhase,
            fpsReloadFrac = if (lp != null && lp.reloadT >= 0f) lp.reloadT / lp.reloadMax else -1f,
            fpsMeleeSwing = lp?.meleeSwingT ?: 0f,
            fpsAdsFrac = lp?.ads ?: 0f,
            fpsDualPistol = loadout.dualPistol,
            fpsFlash = (lp?.flashT ?: 0f) > 0f,
            plane = plane,
            zone = zone,
            chests = chests.toList(),
            loot = loot.toList(),
            nades = nades.toList(),
            clouds = clouds.toList(),
            rockets = rockets.toList(),
            tracers = tracers.toList(),
            particles = particles.toList(),
            bases = bases.toList(),
            flags = flags.toList(),
            throwArcPoints = throwArcPoints.toList()
        )
    }

    fun buildHudState(): HudUiState {
        val lp = getLocalPlayer() ?: return HudUiState()
        val st = lp.activeWeaponStat()
        val sl = lp.activeWeaponSlot()
        val sg = st?.let { GameCatalog.sightConfig(it.id) }
        val zoom = if (lp.ads > 0.5f && sg != null) sg.zooms[lp.zoomIdx.coerceIn(0, sg.zooms.lastIndex)] else 1f
        val isScope = lp.ads > 0.7f && sg?.type == "scope"
        val curNadeId = lp.nades.firstOrNull() ?: 0
        val nadeDef = GameCatalog.GRENADES.getOrElse(curNadeId) { GameCatalog.GRENADES[0] }

        val slotsUi = (0..4).mapNotNull { i ->
            val wSl = lp.inv[i] ?: return@mapNotNull null
            val ws = GameCatalog.WEAPON_STATS[wSl.w]
            InventorySlotUi(
                slotIdx = i,
                weaponId = wSl.w,
                shortName = ws.name.take(7),
                rarityColor = ws.rarityColorHex,
                mag = wSl.mag,
                res = wSl.res,
                selected = i == lp.curSlot
            )
        }

        val timerStr = if (matchCfg.timeLimitSec > 0) {
            val rem = max(0, matchCfg.timeLimitSec - timeSec.toInt())
            "%d:%02d".format(rem / 60, rem % 60)
        } else ""

        val zoneStr = when {
            !zone.active -> ""
            zone.shrinking -> "Zone ${zone.timer.toInt()}s"
            else -> "Zone ${(zone.timer).toInt()}s"
        }

        val scoreStr = if (matchCfg.teamMode == 1) {
            (0 until matchCfg.numTeams).joinToString(" - ") { t ->
                if (matchCfg.teamRule > 0) (bases.getOrNull(t)?.score ?: 0).toString()
                else fighters.filter { it.team == t }.sumOf { it.kills }.toString()
            }
        } else ""

        val nearChest = chests.firstOrNull { !it.open && it.pos.dist(lp.pos) < 3.0f }
        val nearLoot = loot.firstOrNull { it.pos.dist(lp.pos) < 2.6f }
        val prompt = when {
            nearChest != null -> "Ouvrir coffre"
            nearLoot != null -> if (nearLoot.kind == "w") GameCatalog.WEAPON_STATS[nearLoot.weaponId].name else "Ramasser"
            else -> null
        }

        val dots = ArrayList<MinimapDot>()
        for (c in chests) if (!c.open) dots.add(MinimapDot(c.pos.x, c.pos.z, 0xFFFFD23F.toInt(), isChest = true))
        for (fl in flags) if (fl.state != "scored" && fl.state != "stolen_scored") {
            val fCol = if (fl.homeTeam >= 0) GameCatalog.TEAM_COLORS[fl.homeTeam % 3] or 0xFF000000.toInt() else 0xFFFFD23F.toInt()
            dots.add(MinimapDot(fl.pos.x, fl.pos.z, fCol, isFlag = true))
        }
        for (f in fighters) {
            if (!f.alive || f.isPlayer || f.mode == "plane") continue
            val isMate = f.team == lp.team
            if (isMate || f.pos.dist(lp.pos) < 40f) {
                dots.add(MinimapDot(f.pos.x, f.pos.z, if (isMate) 0xFF36E2FF.toInt() else 0xFFFF4444.toInt()))
            }
        }

        val eye = lp.eyePos()
        val fwd = forwardDir(lp.yaw, lp.pitch)
        val enemyOnAim = fighters.any { o ->
            o.id != lp.id && o.alive && o.team != lp.team && o.mode != "plane" &&
                intersectRaySphere(eye, fwd, o.chestPos(), 0.45f) != null &&
                world?.los(eye, o.chestPos()) == true
        }

        val spreadGap = if (st != null) (6f + (st.spreadBase * 240f + lp.recoilAcc * 2f) * (1f - lp.ads * 0.7f)).coerceIn(3f, 26f) else 6f

        return HudUiState(
            hp = lp.hp,
            shield = lp.shield,
            aliveCount = fighters.count { it.alive },
            kills = lp.kills,
            deaths = lp.deaths,
            matchTimerText = timerStr,
            zoneStatusText = zoneStr,
            teamScoreText = scoreStr,
            ammoText = if (st?.isMelee == true) "Corps à corps" else if (sl != null) "${sl.mag} / ${sl.res}" else "",
            nadesCount = lp.nades.size,
            currentNadeName = nadeDef.name,
            currentNadeColor = nadeDef.colorHex,
            jetFuel = lp.jetFuel,
            stamina = lp.stamina,
            mode = lp.mode,
            stance = lp.stance,
            reloading = lp.reloadT >= 0f,
            reloadProgress = if (lp.reloadT >= 0f) 1f - lp.reloadT / lp.reloadMax else 0f,
            isAds = lp.ads > 0.4f,
            isScope = isScope,
            scopeZoom = zoom,
            canBreathHold = isScope && lp.breathT > 0.05f,
            breathHolding = lp.breathHold,
            crosshairGapDp = spreadGap,
            crosshairRed = enemyOnAim,
            hitmarkerAlpha = (hitmarkerTimer / 0.22f).coerceIn(0f, 1f),
            headshotBannerVisible = headshotBannerTimer > 0f,
            damageFlashAlpha = damageFlashAlpha.coerceIn(0f, 0.75f),
            damageAngleRad = damageDirAngle,
            damageDirAlpha = (damageDirTimer / 1.1f).coerceIn(0f, 1f),
            toastMessage = toastMsg,
            interactPrompt = prompt,
            isThirdPerson = thirdPersonCam,
            slots = slotsUi,
            killFeed = killFeed.toList(),
            playerX = lp.pos.x,
            playerZ = lp.pos.z,
            playerYaw = lp.yaw,
            zoneX = zone.center.x,
            zoneZ = zone.center.z,
            zoneR = zone.r,
            zoneActive = zone.active,
            mapMinX = world?.minBound?.get(0) ?: -60f,
            mapMaxX = world?.maxBound?.get(0) ?: 60f,
            mapMinZ = world?.minBound?.get(2) ?: -60f,
            mapMaxZ = world?.maxBound?.get(2) ?: 60f,
            minimapDots = dots
        )
    }

    private fun intersectRaySphere(ro: Vec3, rd: Vec3, center: Vec3, r: Float): Float? {
        val ocX = ro.x - center.x; val ocY = ro.y - center.y; val ocZ = ro.z - center.z
        val b = ocX * rd.x + ocY * rd.y + ocZ * rd.z
        val c = ocX * ocX + ocY * ocY + ocZ * ocZ - r * r
        val h = b * b - c
        if (h < 0f) return null
        val t = -b - sqrt(h)
        return if (t > 0.05f) t else null
    }

    private fun randRange(min: Float, max: Float): Float = min + Math.random().toFloat() * (max - min)
}
