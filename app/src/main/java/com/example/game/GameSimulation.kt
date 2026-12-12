package com.example.game

import android.content.res.AssetManager
import com.example.data.*
import com.example.engine3d.GlbLoader
import com.example.engine3d.GlesRenderer
import com.example.math.*
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.*

data class PlayerInputState(
    @Volatile var moveX: Float = 0f,
    @Volatile var moveZ: Float = 0f,
    @Volatile var fireHeld: Boolean = false,
    @Volatile var adsHeld: Boolean = false,
    @Volatile var sprintToggle: Boolean = false,
    @Volatile var jetHeld: Boolean = false,
    @Volatile var jumpEdge: Boolean = false,
    @Volatile var crouchEdge: Boolean = false,
    @Volatile var proneEdge: Boolean = false,
    @Volatile var reloadEdge: Boolean = false,
    @Volatile var swapEdge: Boolean = false,
    @Volatile var interactEdge: Boolean = false,
    @Volatile var zoomEdge: Boolean = false,
    @Volatile var breathHeld: Boolean = false,
    @Volatile var grenadeAiming: Boolean = false,
    @Volatile var grenadeReleaseEdge: Boolean = false,
    @Volatile var slotRequest: Int = -1,
    @Volatile var dropSlotRequest: Int = -1,
    @Volatile var cycleNadeEdge: Boolean = false,
    @Volatile var adsToggleEdge: Boolean = false,
    @Volatile var respawnEdge: Boolean = false,
    @Volatile var selectNadeTypeRequest: Int = -1
) {
    private val lookLock = Any()
    private var lookDeltaYawDp: Float = 0f
    private var lookDeltaPitchDp: Float = 0f
    private val dodgeLock = Any()
    private var dodgePumpCount: Int = 0

    fun addLookDelta(dxDp: Float, dyDp: Float) {
        synchronized(lookLock) {
            lookDeltaYawDp += dxDp
            lookDeltaPitchDp += dyDp
        }
    }

    fun consumeLookDelta(): Pair<Float, Float> = synchronized(lookLock) {
        val out = lookDeltaYawDp to lookDeltaPitchDp
        lookDeltaYawDp = 0f
        lookDeltaPitchDp = 0f
        out
    }

    fun triggerDodgePump() {
        synchronized(dodgeLock) {
            dodgePumpCount++
        }
    }

    fun consumeDodgePumps(): Int = synchronized(dodgeLock) {
        val c = dodgePumpCount
        dodgePumpCount = 0
        c
    }
}

private data class ThrowArcSnapshot(
    val points: List<Vec3> = emptyList(),
    val end: Vec3? = null,
    val normal: Vec3? = null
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
    val skullBreaks = CopyOnWriteArrayList<SkullBreakObj>()
    @Volatile private var throwArcSnap = ThrowArcSnapshot()

    val zone = StormZone()
    val plane = CargoPlaneState()
    val input = PlayerInputState()

    private val snapLock = Any()
    private val camPos = Vec3(0f, 2f, 5f)
    private var camYaw = 0f
    private var camPitch = 0f
    private var camFov = 75f
    private var tpsSmoothedDist = 2.65f
    private var tpsSmoothedEyeY = 1.52f
    private var tpsEyeInit = false
    private var lastCountdownBeepSec = -1
    private var hitmarkerTimer = 0f
    private var headshotBannerTimer = 0f
    private var killBannerText: String? = null
    private var killBannerSub: String? = null
    private var killBannerColor: Int = 0xFFFFFFFF.toInt()
    private var killBannerTimer = 0f
    private var multiKillText: String? = null
    private var multiKillTimer = 0f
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
        bases.clear(); flags.clear(); killFeed.clear(); skullBreaks.clear()
        throwArcSnap = ThrowArcSnapshot()
        killBannerText = null; killBannerSub = null; killBannerTimer = 0f
        multiKillText = null; multiKillTimer = 0f; headshotBannerTimer = 0f
        input.consumeDodgePumps()

        onProgress(0.15f, "Chargement de la carte…")
        val mapDef = GameCatalog.MAPS[cfg.mapIndex.coerceIn(0, GameCatalog.MAPS.lastIndex)]
        val mapModel = glbLoader.load("maps/${mapDef.key}.glb")
        val geo = glbLoader.extractMapGeometry(mapModel)
        val col = WorldCollider.loadFromAssets(assets, mapDef.key, geo.solidTriangles, geo.waterTriangles)

        synchronized(snapLock) {
            tpsEyeInit = false
            tpsSmoothedDist = 2.65f
            lastCountdownBeepSec = -1
            input.adsToggleEdge = false
            input.respawnEdge = false
            input.selectNadeTypeRequest = -1
            input.sprintToggle = false
            world = col
            BotAiController.bindWorld(col, mapDef.undergroundOnly)
            renderer.loadedMapModel = mapModel
            renderer.loadedMapIndex = cfg.mapIndex

            onProgress(0.45f, "Préparation du terrain…")
            setupStormZone(col)
            spawnChests(col, mapDef.undergroundOnly)
            setupBasesAndFlags(col, mapDef.undergroundOnly)

            onProgress(0.70f, "Déploiement des combattants…")
            spawnFighters(col)

            val usePlane = cfg.effectiveCargo && !isLanMatch
            if (usePlane) {
                setupCargoPlane(col)
                audio.setPlaneLoop(true)
            } else {
                plane.active = false
                audio.setPlaneLoop(false)
                fighters.forEach { respawnAtArena(it, col, mapDef.undergroundOnly) }
            }
        }

        audio.startAmbient(mapDef.ambientSfx)
        isLobbyPreview = false
        isRunning = true
        onProgress(1.0f, "Prêt !")
    }

    private fun setupStormZone(col: WorldCollider) {
        zone.active = matchCfg.zoneEnabled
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

    fun planeLocalToWorld(lx: Float, ly: Float, lz: Float, out: Vec3 = Vec3()): Vec3 {
        val c = cos(plane.yaw)
        val s = sin(plane.yaw)
        return out.set(
            plane.pos.x + lx * c + lz * s,
            plane.pos.y + ly,
            plane.pos.z - lx * s + lz * c
        )
    }

    private fun setupCargoPlane(col: WorldCollider) {
        plane.active = true
        val c = col.center()
        val ang = (Math.random() * 2.0 * PI).toFloat()
        val span = max(col.maxBound[0] - col.minBound[0], col.maxBound[2] - col.minBound[2]) * 0.72f
        val dx = sin(ang); val dz = cos(ang)
        plane.dir.set(dx, 0f, dz).normalize()
        plane.yaw = atan2(dx, dz)
        plane.startPos.set(c.x - dx * span, 72f, c.z - dz * span)
        plane.endPos.set(c.x + dx * span, 72f, c.z + dz * span)
        plane.pos.copy(plane.startPos)
        plane.t = 0f
        plane.dur = 22f
        var botSlot = 0
        fighters.forEach { f ->
            f.mode = "plane"
            f.ground = false
            f.vel.set(0f, 0f, 0f)
            f.yaw = plane.yaw // forwardDir(plane.yaw) = -plane.dir = toward open rear door
            if (f.isPlayer) {
                f.planeLocalX = 0f
                f.planeLocalZ = 2.6f
                f.pitch = -0.14f
            } else {
                f.planeLocalX = if (botSlot % 2 == 0) -0.95f else 0.95f
                f.planeLocalZ = (-3.6f + (botSlot / 2) * 1.45f).coerceIn(-4.5f, 5.4f)
                f.planeJumpDelay = 0.75f + (botSlot % 7) * 0.7f
                f.pitch = -0.06f
                botSlot++
            }
            planeLocalToWorld(f.planeLocalX, 3.03f, f.planeLocalZ, f.pos)
        }
    }

    private fun spawnChests(col: WorldCollider, undergroundOnly: Boolean) {
        val count = 18
        for (i in 0 until count) {
            val p = if (undergroundOnly) col.randomWalkUnderground() else col.randomWalkSurface()
            val gy = col.groundY(p.x, p.z, p.y + 1.8f, 5f) ?: p.y
            chests.add(ChestObj(i, Vec3(p.x, gy, p.z), (Math.random() * 6.28).toFloat()))
        }
    }

    private fun setupBasesAndFlags(col: WorldCollider, undergroundOnly: Boolean) {
        if (matchCfg.teamMode != 1) return
        val nT = matchCfg.numTeams.coerceIn(2, 3)
        val radius = if (undergroundOnly) 16f else 42f
        val castStart = if (undergroundOnly) 2.8f else 80f
        val castDist = if (undergroundOnly) 6f else 120f
        for (t in 0 until nT) {
            val ang = t * (2f * PI.toFloat() / nT)
            val bx = sin(ang) * radius
            val bz = cos(ang) * radius
            val gy = col.groundY(bx, bz, castStart, castDist) ?: 0f
            bases.add(TeamBaseObj(t, Vec3(bx, gy, bz)))
        }
        val tm = matchCfg.teamRule
        val nf = matchCfg.flagsCount
        if (tm == 1 || tm == 2) {
            for (i in 0 until nf) {
                val ang = i * (2f * PI.toFloat() / nf) + 0.4f
                val rad = if (nf == 1) 0f else if (undergroundOnly) 6f + (i % 2) * 4f else 14f + (i % 2) * 10f
                val fx = sin(ang) * rad; val fz = cos(ang) * rad
                val gy = col.groundY(fx, fz, castStart, castDist) ?: 0f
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
                    val gy = col.groundY(fx, fz, castStart, castDist) ?: bp.y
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

        val sanitizedLoadout = GameCatalog.sanitizeLoadoutForLevel(loadout, profile.level)
        loadout = sanitizedLoadout

        val player = Fighter(
            id = 1,
            name = profile.name,
            team = pTeam,
            isPlayer = true,
            color = sanitizedLoadout.color,
            charIndex = sanitizedLoadout.charIndex,
            look = sanitizedLoadout.look
        )
        player.inv[0] = if (sanitizedLoadout.meleeWeapon >= 0) WeaponSlot(sanitizedLoadout.meleeWeapon, 0, 0) else null
        val startW = if (matchCfg.customStartWeapons) sanitizedLoadout.startWeapon else 2
        if (startW >= 0) equipWeaponToSlot(player, startW, 1)
        player.curSlot = when {
            player.inv[1] != null -> 1
            player.inv[0] != null -> 0
            else -> 1
        }
        player.dualId = if (
            sanitizedLoadout.dualPistol &&
            startW >= 0 &&
            GameCatalog.WEAPON_STATS.getOrNull(startW)?.cat == "Pistolet"
        ) startW else 0
        player.nades.clear(); player.nades.addAll(sanitizedLoadout.nades)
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

        val unlockedGuns = GameCatalog.WEAPON_STATS
            .filter { !it.isMelee && GameCatalog.isWeaponUnlocked(it.id, profile.level) }
            .ifEmpty { listOf(GameCatalog.WEAPON_STATS[2], GameCatalog.WEAPON_STATS[8]) }
        val axeUnlocked = GameCatalog.isWeaponUnlocked(15, profile.level)
        val shuffledBotNames = GameCatalog.BOT_NAMES.shuffled()
        val shuffledChars = GameCatalog.CHAR_MODELS.indices.shuffled()
        for ((idx, bt) in botTeams.withIndex()) {
            val baseName = shuffledBotNames[idx % shuffledBotNames.size] +
                if (idx >= shuffledBotNames.size) " ${idx / shuffledBotNames.size + 1}" else ""
            val botName = if (isTeam && bt == pTeam) "[Allié] $baseName" else baseName
            val cHex = GameCatalog.CLOTH_COLORS[(idx * 5 + 3) % GameCatalog.CLOTH_COLORS.size]
            val botLook = LookConfig(top = cHex, bottom = GameCatalog.CLOTH_COLORS[(idx * 3) % GameCatalog.CLOTH_COLORS.size])
            val bot = Fighter(
                id = 10 + idx,
                name = botName,
                team = bt,
                isPlayer = false,
                color = cHex,
                charIndex = shuffledChars[idx % shuffledChars.size],
                look = botLook
            )
            bot.inv[0] = WeaponSlot(if (axeUnlocked && idx % 2 == 1) 15 else 14, 0, 0)
            val bw = unlockedGuns[(Math.random() * unlockedGuns.size).toInt().coerceIn(0, unlockedGuns.lastIndex)].id
            equipWeaponToSlot(bot, bw, 1)
            bot.curSlot = 1
            bot.ai = BotAiController.createBotState(matchCfg.botDifficulty)
            fighters.add(bot)
        }
    }

    private fun equipWeaponToSlot(f: Fighter, wId: Int, slotIdx: Int) {
        if (wId < 0) return
        val st = GameCatalog.WEAPON_STATS.getOrNull(wId) ?: return
        f.inv[slotIdx] = WeaponSlot(wId, st.mag, st.mag * (st.mags - 1).coerceAtLeast(1))
    }

    private fun respawnAtArena(f: Fighter, col: WorldCollider, undergroundOnly: Boolean = GameCatalog.MAPS[matchCfg.mapIndex.coerceIn(0, GameCatalog.MAPS.lastIndex)].undergroundOnly) {
        val base = if (matchCfg.teamMode == 1) bases.firstOrNull { it.team == f.team } else null
        val p = if (base != null) {
            val rx = base.pos.x + randRange(-3f, 3f)
            val rz = base.pos.z + randRange(-3f, 3f)
            val gy = col.groundY(rx, rz, base.pos.y + 2.2f, 16f) ?: base.pos.y
            Vec3(rx, gy, rz)
        } else if (undergroundOnly) col.randomWalkUnderground() else col.randomWalkSurface()
        f.pos.copy(p)
        f.vel.set(0f, 0f, 0f)
        f.hp = 100f
        f.shield = 0f
        f.alive = true
        f.mode = "normal"
        f.stance = 0; f.height = 1.75f
        f.ground = true
        f.airJumpCount = 0
        f.jetArmed = false
        f.jet = false
        f.isZoomLocked = false
        f.respawnReady = false
        f.respT = 0f
        f.deadT = 0f
        f.inv.forEach { sl ->
            if (sl != null) {
                val st = GameCatalog.WEAPON_STATS.getOrNull(sl.w)
                if (st != null) {
                    sl.mag = st.mag
                    sl.res = st.mag * (st.mags - 1).coerceAtLeast(1)
                }
            }
        }
        if (f.isPlayer) {
            tpsEyeInit = false
            input.sprintToggle = false
        }
    }

    fun stepFrame(dtRaw: Float) = synchronized(snapLock) {
        val dt = dtRaw.coerceIn(0.001f, 0.05f)
        if (isLobbyPreview) {
            timeSec += dt
            lobbyFirePulse = max(0f, lobbyFirePulse - dt * 4f)
            return@synchronized
        }
        if (!isRunning || isPaused) return@synchronized
        val col = world ?: return@synchronized

        timeSec += dt
        if (matchCfg.timeLimitSec > 0 && !isEnding) {
            val remSec = ceil(matchCfg.timeLimitSec - timeSec).toInt().coerceAtLeast(0)
            if (remSec in 1..10 && remSec != lastCountdownBeepSec) {
                lastCountdownBeepSec = remSec
                audio.play("countdown_beep", 0.9f)
            }
            if (timeSec >= matchCfg.timeLimitSec) {
                checkMatchEnd(timeExpired = true)
                return@synchronized
            }
        }

        // Decay screen VFX
        hitmarkerTimer = max(0f, hitmarkerTimer - dt)
        headshotBannerTimer = max(0f, headshotBannerTimer - dt)
        if (killBannerTimer > 0f) {
            killBannerTimer = max(0f, killBannerTimer - dt)
            if (killBannerTimer <= 0f) {
                killBannerText = null
                killBannerSub = null
            }
        }
        if (multiKillTimer > 0f) {
            multiKillTimer = max(0f, multiKillTimer - dt)
            if (multiKillTimer <= 0f) multiKillText = null
        }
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
                val canResp = matchCfg.lives == 0 || f.deaths < matchCfg.lives
                if (matchCfg.isRespawn && canResp) {
                    if (f.respT > 0f) f.respT = max(0f, f.respT - dt)
                    if (f.isPlayer) {
                        if (f.respT <= 0f) {
                            f.respawnReady = true
                            if (input.respawnEdge) {
                                input.respawnEdge = false
                                f.respawnReady = false
                                respawnAtArena(f, col)
                            }
                        } else {
                            input.respawnEdge = false
                        }
                    } else if (f.respT <= 0f) {
                        respawnAtArena(f, col)
                    }
                }
                continue
            }

            if (f.isPlayer) {
                updateLocalPlayer(f, dt, col)
            } else if (f.remoteSlotId < 0) {
                BotAiController.updateBot(f, dt, this)
            }

            // Passive jetfuel / stamina regen (jetpack stays locked after depletion until grounded)
            if (f.ground) f.jetEmptyLock = false
            if (!f.jet && (f.ground || !f.jetEmptyLock)) {
                f.jetFuel = min(1f, f.jetFuel + dt * 0.24f)
            }
            if (!f.sprint && f.dodgeActiveT <= 0f) f.stamina = min(1f, f.stamina + dt * 0.28f)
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
        val (dyawDp, dpitchDp) = input.consumeLookDelta()
        val sensK = 0.0085f * settings.sens * (if (p.ads > 0.5f) 0.52f else 1f)
        p.yaw -= dyawDp * sensK
        val pitchLim = if (p.mode == "plane") 0.85f else 1.45f
        p.pitch = (p.pitch - dpitchDp * sensK).coerceIn(-1.45f, pitchLim)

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
            val fwd = forwardDir(p.yaw, 0f)
            val right = Vec3(cos(p.yaw), 0f, -sin(p.yaw))
            var wx = fwd.x * -input.moveZ + right.x * input.moveX
            var wz = fwd.z * -input.moveZ + right.z * input.moveX
            val wl = hypot(wx, wz)
            if (wl > 1f) { wx /= wl; wz /= wl }
            val cP = cos(plane.yaw); val sP = sin(plane.yaw)
            val locVx = (wx * cP - wz * sP) * 4.2f
            val locVz = (wx * sP + wz * cP) * 4.2f
            p.planeLocalX = (p.planeLocalX + locVx * dt).coerceIn(-1.45f, 1.45f)
            p.planeLocalZ = min(6.2f, p.planeLocalZ + locVz * dt)
            p.vel.set(wx * 4.2f, 0f, wz * 4.2f)
            planeLocalToWorld(p.planeLocalX, 3.03f, p.planeLocalZ, p.pos)
            if (input.jumpEdge || p.planeLocalZ <= -8.25f) {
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
        if (input.dropSlotRequest in 1..4) {
            val ds = input.dropSlotRequest; input.dropSlotRequest = -1
            val sl = p.inv[ds]
            if (sl != null) {
                val fwdDrop = forwardDir(p.yaw, 0f)
                val dx = p.pos.x + fwdDrop.x * 1.1f
                val dz = p.pos.z + fwdDrop.z * 1.1f
                val gy = col.groundY(dx, dz, p.pos.y + 1.5f, 5f) ?: p.pos.y
                loot.add(LootObj(nextEntityId++, "w", sl.w, Vec3(dx, gy + 0.45f, dz)))
                p.inv[ds] = null
                if (ds == p.curSlot) {
                    p.dualId = 0
                    p.reloadT = -1f
                    p.curSlot = (1..4).firstOrNull { p.inv[it] != null } ?: 0
                }
                audio.play("item_equip", 0.55f)
                toast("Arme jetée", 1.5f)
            }
        }
        if (input.slotRequest in 0..4) {
            val sr = input.slotRequest; input.slotRequest = -1
            if (p.inv[sr] != null && sr != p.curSlot) {
                p.curSlot = sr; p.reloadT = -1f
                val wId = p.inv[sr]!!.w
                p.dualId = if (loadout.dualPistol && GameCatalog.WEAPON_STATS.getOrNull(wId)?.cat == "Pistolet") wId else 0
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
                val wId = p.inv[p.curSlot]!!.w
                p.dualId = if (loadout.dualPistol && GameCatalog.WEAPON_STATS.getOrNull(wId)?.cat == "Pistolet") wId else 0
                audio.play("item_equip", 0.55f)
            }
        }
        if (input.selectNadeTypeRequest >= 0) {
            val reqType = input.selectNadeTypeRequest
            input.selectNadeTypeRequest = -1
            val idx = p.nades.indexOf(reqType)
            if (idx > 0) {
                p.nades.removeAt(idx)
                p.nades.add(0, reqType)
                val nd = GameCatalog.GRENADES.getOrElse(reqType) { GameCatalog.GRENADES[0] }
                toast("Grenade : ${nd.name}", 1.3f)
                audio.play("click", 0.45f)
            }
        }
        if (input.cycleNadeEdge) {
            input.cycleNadeEdge = false
            if (p.nades.size > 1) {
                val cur = p.nades[0]
                val nextDiffIdx = p.nades.indexOfFirst { it != cur }
                if (nextDiffIdx > 0) {
                    val picked = p.nades.removeAt(nextDiffIdx)
                    p.nades.add(0, picked)
                } else {
                    val first = p.nades.removeAt(0)
                    p.nades.add(first)
                }
                val nd = GameCatalog.GRENADES.getOrElse(p.nades[0]) { GameCatalog.GRENADES[0] }
                toast("Grenade : ${nd.name}", 1.3f)
                audio.play("click", 0.45f)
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
        if (input.grenadeAiming && p.nades.isNotEmpty()) {
            computeThrowArc(p)
        } else {
            if (throwArcSnap.points.isNotEmpty() || throwArcSnap.end != null) {
                throwArcSnap = ThrowArcSnapshot()
            }
        }
        if (input.grenadeReleaseEdge) {
            input.grenadeReleaseEdge = false
            throwArcSnap = ThrowArcSnapshot()
            if (p.nades.isNotEmpty()) throwGrenade(p, 0f)
        }

        val pumps = input.consumeDodgePumps()
        if (pumps > 0) {
            if (p.stamina > 0.14f) {
                p.stamina = max(0f, p.stamina - 0.17f * pumps)
                p.dodgeActiveT = 0.30f
                p.dodgeDir = -p.dodgeDir
                audio.play("whoosh", 0.58f)
            } else {
                p.dodgeActiveT = 0f
                toast("Endurance insuffisante !", 1.1f)
            }
        }
        if (p.dodgeActiveT > 0f) {
            p.dodgeActiveT = max(0f, p.dodgeActiveT - dt)
            p.dodgeOscT += dt * 20f
            p.stamina = max(0f, p.stamina - dt * 0.42f)
            if (p.stamina <= 0.005f) {
                p.stamina = 0f
                p.dodgeActiveT = 0f
            }
        }

        // ADS Toggle + Zoom Movement Lock
        val sg = p.activeWeaponStat()?.let { GameCatalog.sightConfig(it.id) }
        if (sg?.type == "none") {
            p.isZoomLocked = false
        }
        if (input.adsToggleEdge) {
            input.adsToggleEdge = false
            if (sg != null && sg.type != "none") {
                p.isZoomLocked = !p.isZoomLocked
                if (p.isZoomLocked) {
                    input.sprintToggle = false
                }
            } else {
                p.isZoomLocked = false
            }
        }
        val wantAds = (p.isZoomLocked || input.adsHeld) && p.reloadT < 0f && sg?.type != "none"
        val targetAds = if (wantAds) 1f else 0f
        p.ads = lerpF(p.ads, targetAds, min(1f, dt * (sg?.aimSpeed ?: 9f)))
        if (wantAds) input.sprintToggle = false

        // Movement, Sprint & Double-Jump Jetpack
        val fwd = forwardDir(p.yaw, 0f)
        val right = Vec3(cos(p.yaw), 0f, -sin(p.yaw))
        var wx = if (wantAds) 0f else fwd.x * -input.moveZ + right.x * input.moveX
        var wz = if (wantAds) 0f else fwd.z * -input.moveZ + right.z * input.moveX
        val wl = hypot(wx, wz)
        if (wl > 1f) { wx /= wl; wz /= wl }

        // Stamina drains ONLY on explicit Sprint or Dodge (never on normal walking)
        p.sprint = input.sprintToggle && !wantAds && p.ads < 0.2f && p.stance == 0 && p.stamina > 0.04f && wl > 0.1f && p.dodgeActiveT <= 0f
        if (p.sprint) {
            p.stamina = max(0f, p.stamina - dt * 0.16f)
            if (p.stamina <= 0.02f) {
                input.sprintToggle = false
                p.sprint = false
            }
        }

        val moveSpeed = when {
            wantAds -> 0f
            p.stance == 2 -> 1.6f
            p.stance == 1 -> 2.7f
            p.sprint -> 7.6f
            else -> 4.9f
        }
        var targetVx = wx * moveSpeed
        var targetVz = wz * moveSpeed
        if (p.dodgeActiveT > 0f && !wantAds) {
            val dashSign = sin(p.dodgeOscT) * p.dodgeDir
            targetVx = wx * (moveSpeed * 0.5f) + right.x * (dashSign * 11.5f)
            targetVz = wz * (moveSpeed * 0.5f) + right.z * (dashSign * 11.5f)
        }

        val jmp = input.jumpEdge
        input.jumpEdge = false
        var groundJumpReq = false
        if (jmp) {
            if (p.ground || p.airT < 0.14f) {
                if (p.stance == 0) {
                    groundJumpReq = true
                    p.airJumpCount = 1
                    p.jetArmed = false
                    p.jet = false
                }
            } else {
                if (p.airJumpCount == 0) {
                    p.airJumpCount = 1
                    p.vel.y = 6.8f
                    p.jetArmed = false
                    audio.play("jump", 0.55f)
                } else if (!p.jetEmptyLock && p.jetFuel > 0.02f) {
                    p.airJumpCount = 2
                    p.jetArmed = true
                }
            }
        }

        if (input.jetHeld && p.jetArmed && !p.ground && !p.jetEmptyLock && p.jetFuel > 0.02f) {
            p.jet = true
            p.jetFuel = max(0f, p.jetFuel - dt * 0.34f)
            if (p.jetFuel <= 0.02f) {
                p.jetFuel = 0f
                p.jet = false
                p.jetArmed = false
                p.jetEmptyLock = true
            } else {
                p.vel.y = lerpF(p.vel.y, 7.2f, dt * 8f)
                p.ground = false
            }
        } else {
            p.jet = false
            if (!input.jetHeld) p.jetArmed = false
        }

        val targetHSpd = hypot(targetVx, targetVz)
        val effWx = if (targetHSpd > 1e-4f) targetVx / targetHSpd else 0f
        val effWz = if (targetHSpd > 1e-4f) targetVz / targetHSpd else 0f
        moveGroundFighter(p, effWx, effWz, targetHSpd, groundJumpReq, dt)

        // Continuous firing while fire button is held (fireCd governs semi-auto & auto cadence)
        if (input.fireHeld && p.fireCd <= 0f) {
            fireWeapon(p)
        }
    }

    fun jumpFromPlane(f: Fighter) {
        if (f.mode != "plane") return
        planeLocalToWorld(f.planeLocalX.coerceIn(-1.1f, 1.1f), 2.65f, -9.2f, f.pos)
        f.mode = "drop"
        f.ground = false
        f.vel.set(-plane.dir.x * 5.2f, -3.5f, -plane.dir.z * 5.2f)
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
        val preWaterY = col.waterSurfaceY(f.pos.x, f.pos.z, f.pos.y)
        val wasInWater = preWaterY != null && f.pos.y <= preWaterY - 0.03f && f.pos.y >= preWaterY - 1.25f
        val effSpeed = if (wasInWater) speed * 0.72f else speed

        val accel = if (f.dodgeActiveT > 0f) 32f else if (f.ground) 16f else 3.2f
        f.vel.x = lerpF(f.vel.x, wx * effSpeed, min(1f, accel * dt))
        f.vel.z = lerpF(f.vel.z, wz * effSpeed, min(1f, accel * dt))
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

        // Riverbed / ankle-to-calf water depth clamping in Forest stream
        val waterY = col.waterSurfaceY(f.pos.x, f.pos.z, f.pos.y)
        if (waterY != null && f.pos.y < waterY - 0.36f && f.pos.y >= waterY - 1.6f) {
            f.pos.y = waterY - 0.36f
            if (f.vel.y < 0f) f.vel.y = 0f
            landed = true
        }
        f.inWater = waterY != null && f.pos.y <= waterY - 0.03f && f.pos.y >= waterY - 1.25f

        f.ground = landed
        if (landed) {
            f.airJumpCount = 0
            f.jetArmed = false
        }
        col.clampBounds(f.pos)

        val hSpd = hypot(f.vel.x, f.vel.z)
        if (f.inWater && f.ground && hSpd > 0.75f) {
            f.waterSplashT -= dt
            if (f.waterSplashT <= 0f) {
                f.waterSplashT = (0.16f - (hSpd * 0.008f)).coerceIn(0.08f, 0.16f)
                val surfY = (waterY ?: f.pos.y) + 0.04f
                spawnWaterSplash(Vec3(f.pos.x, surfY, f.pos.z), 4)
            }
        }
        if (f.ground && hSpd > 1f) {
            val stepScale = if (f.stance == 1) 1.4f else if (f.stance == 2) 0.9f else if (f.sprint) 2.6f else 2.1f
            f.stepT -= dt * hSpd / stepScale
            if (f.stepT <= 0f) {
                f.stepT = 1f
                val stepSfx = if (f.inWater) "step_water" else GameCatalog.MAPS[matchCfg.mapIndex].stepSfx
                audio.play(
                    stepSfx,
                    if (f.isPlayer) (if (f.inWater) 0.55f else 0.35f) else (if (f.inWater) 0.62f else 0.45f),
                    pos = if (f.isPlayer) null else f.pos,
                    refDist = 3f,
                    maxDist = 28f,
                    jitter = 0.2f
                )
            }
        } else {
            if (f.isPlayer) audio.stopPlayerSteps()
            if (!prevGround && landed) {
                if (f.inWater) {
                    val surfY = (waterY ?: f.pos.y) + 0.05f
                    spawnWaterSplash(Vec3(f.pos.x, surfY, f.pos.z), 9)
                    audio.play(
                        "step_water",
                        if (f.isPlayer) 0.72f else 0.6f,
                        pos = if (f.isPlayer) null else f.pos,
                        maxDist = 28f,
                        jitter = 0.15f
                    )
                } else if (f.isPlayer) {
                    audio.play("land", 0.45f)
                }
            }
        }
    }

    fun startReload(f: Fighter) {
        val sl = f.activeWeaponSlot() ?: return
        val st = GameCatalog.WEAPON_STATS.getOrNull(sl.w) ?: return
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
        val st = GameCatalog.WEAPON_STATS.getOrNull(sl.w) ?: return
        val take = min(st.mag - sl.mag, sl.res)
        sl.mag += take
        sl.res -= take
    }

    fun fireWeapon(f: Fighter, overrideDir: Vec3? = null): Boolean {
        val col = world ?: return false
        val sl = f.activeWeaponSlot() ?: return false
        val st = GameCatalog.WEAPON_STATS.getOrNull(sl.w) ?: return false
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
            if (f.isPlayer && f.reloadT < 0f) {
                val nowMs = System.currentTimeMillis()
                if (nowMs - f.lastEmptyClickMs >= 520L) {
                    f.lastEmptyClickMs = nowMs
                    audio.play("low_ammo", 0.48f)
                }
            }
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

        if (st.isFlame) {
            val nowMs = System.currentTimeMillis()
            if (nowMs - f.lastFlameSfxMs >= 420L) {
                f.lastFlameSfxMs = nowMs
                audio.play("flame", if (f.isPlayer) 0.78f else 0.65f, pos = if (f.isPlayer) null else f.pos, maxDist = 35f, jitter = 0.08f)
            }
        } else {
            audio.play(GameCatalog.weaponShotSfx(st), if (f.isPlayer) 0.85f else 0.75f, pos = if (f.isPlayer) null else f.pos, jitter = 0.08f)
        }

        val origin = if (f.isPlayer && !thirdPersonCam) camPos.clone() else f.eyePos()
        val baseDir = overrideDir ?: forwardDir(f.yaw, f.pitch)
        val wm = GameCatalog.WEAPON_MODELS[sl.w]
        val isDual = f.dualId > 0 && sl.w == f.dualId && wm?.hold == "pistol"
        val useLeft = isDual && f.lastFireSide == 1
        if (isDual) f.lastFireSide = 1 - f.lastFireSide

        val muzzleTmp = Vec3()
        val rightVec = Vec3(cos(f.yaw), 0f, -sin(f.yaw))
        val upVec = Vec3().cross(rightVec, baseDir).normalize()
        val muzzleStart = if (f.isPlayer && !thirdPersonCam) {
            val sideSign = if (useLeft) -1f else 1f
            val mz = (wm?.muzzle?.get(2) ?: -0.35f) * (wm?.scaleFactor ?: 1f)
            val my = (wm?.muzzle?.get(1) ?: 0.02f) * (wm?.scaleFactor ?: 1f)
            val hx = lerpF(0.18f, 0.0f, f.ads) * sideSign
            val hy = lerpF(-0.19f, -0.10f, f.ads) + my
            val hz = lerpF(0.42f, 0.28f, f.ads) - mz
            origin.clone()
                .addScaled(baseDir, hz.coerceAtLeast(0.35f))
                .addScaled(rightVec, hx)
                .addScaled(upVec, hy)
        } else if (wm != null && f.pose != null) {
            val wmMat = f.pose!!.getBoneWorldMatrix(if (useLeft) "Wrist.L" else "Wrist.R")
            if (wmMat != null) {
                val attachMat = FloatArray(16)
                com.example.engine3d.ActorPose.computeHandAttachMatrix(wmMat, useLeft, attachMat)
                val sm = wm.scaledMuzzle()
                Mat4Util.transformPoint(attachMat, 0, sm.x, sm.y, sm.z, muzzleTmp)
                muzzleTmp
            } else origin.clone().addScaled(baseDir, 0.5f)
        } else {
            origin.clone().addScaled(baseDir, 0.5f)
        }

        if (st.isRocket || st.isFlare) {
            val rPos = if (f.isPlayer && !thirdPersonCam) origin.clone().addScaled(baseDir, 0.7f) else muzzleStart.clone()
            rockets.add(
                RocketObj(
                    id = nextEntityId++,
                    ownerId = f.id,
                    ownerTeam = f.team,
                    pos = rPos,
                    vel = baseDir.clone().scale(st.projSpeed),
                    dmg = st.dmg,
                    radius = st.blastRadius,
                    gravity = st.projGravity,
                    life = if (st.isFlare) 3.2f else 4f,
                    isFlare = st.isFlare
                )
            )
            if (st.isRocket) {
                spawnJetParticles(muzzleStart, baseDir.clone().scale(-3.5f), intArrayOf(0xFF9AA3AD.toInt(), 0xFFFFB74D.toInt()), 6, gravity = -1.8f, life = 0.38f, size = 0.14f)
            } else {
                spawnJetParticles(muzzleStart, baseDir.clone().scale(2.5f), intArrayOf(0xFFFF4D2E.toInt(), 0xFFFFD54F.toInt()), 5, gravity = -1.2f, life = 0.28f, size = 0.10f)
            }
            return true
        }

        if (st.id == 21 || st.id == 26) {
            spawnJetParticles(muzzleStart, baseDir.clone().scale(3.2f), intArrayOf(0xFFD0D4DC.toInt(), 0xFFEDEFF2.toInt()), 6, gravity = -1.2f, life = 0.45f, size = 0.14f)
        }

        if (st.isFlame) {
            spawnFlameStream(muzzleStart, baseDir, rightVec, upVec)
        }

        val spread = st.spreadBase * (if (f.ads > 0.5f) 0.25f else 1f) * (if (f.stance == 1) 0.75f else if (f.stance == 2) 0.6f else 1f) * (1f + f.recoilAcc * 0.1f)
        val tracerCol = when {
            st.id == 10 || st.id == 22 -> 0x36E2FF
            st.isEnergy -> 0xB45CFF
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

            val maxD = if (st.isFlame) 18f else 220f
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
                val bd = intersectRaySphere(origin, rayDir, bodyC, 0.42f)
                if (other.dodgeActiveT > 0f && !st.isFlame) {
                    if (hd != null || bd != null) {
                        val sideVec = Vec3(cos(other.yaw), 0f, -sin(other.yaw)).scale(other.dodgeDir * 0.55f)
                        spawnImpactParticles(bodyC.clone().add(sideVec), 0x36E2FF, 3)
                        audio.play("flyby", 0.45f, pos = other.pos, maxDist = 26f)
                    }
                    continue
                }
                if (hd != null && hd < bestDist) {
                    bestDist = hd
                    hitPoint = origin.clone().addScaled(rayDir, hd)
                    hitFighter = other
                    hitHead = true
                    hitMult = 2.0f
                }
                if (bd != null && bd < bestDist) {
                    bestDist = bd
                    hitPoint = origin.clone().addScaled(rayDir, bd)
                    hitFighter = other
                    hitHead = false
                    hitMult = 1.0f
                }
            }

            if (!st.isFlame) {
                tracers.add(TracerObj(muzzleStart.clone(), hitPoint.clone(), tracerCol, 0.08f, 0.08f))
            }

            if (hitFighter != null) {
                var dmg = st.dmg * hitMult
                dmg *= if (st.pellets > 1) clampF(1.25f - bestDist / 28f, 0.25f, 1f) else if (st.isSniper) 1f else clampF(1.15f - bestDist / 150f, 0.6f, 1f)
                if (!f.isPlayer) dmg *= 0.36f * (f.ai?.dmgK ?: 1f)
                applyDamage(hitFighter, dmg, f, hitHead, if (st.isFlame) "explosion" else "bullet", origin)
                spawnImpactParticles(hitPoint, if (st.isFlame) 0xFF8C1A else 0xFF3A20, 5)
            } else if (wallHit != null) {
                spawnImpactParticles(hitPoint, if (st.isFlame) 0xFF8C1A else 0xFFD980, 3)
                if (f.isPlayer && !st.isFlame) audio.play("hit_concrete", 0.35f, pos = hitPoint, maxDist = 45f)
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
        victim.dodgeActiveT = 0f
        victim.jet = false
        victim.jetArmed = false
        victim.isZoomLocked = false
        victim.deaths++
        if (victim.isPlayer) audio.stopPlayerSteps()

        if (isHead) {
            val skY = victim.pos.y + when (victim.stance) {
                1 -> 1.38f
                2 -> 0.72f
                else -> 1.88f
            }
            val skPos = Vec3(victim.pos.x, skY, victim.pos.z)
            skullBreaks.add(SkullBreakObj(skPos, 1.65f, 1.65f))
            spawnImpactParticles(skPos, 0xFFF3E0, 12)
            spawnImpactParticles(skPos, 0xFF2E2E, 8)
            if (killer?.isPlayer == true) {
                headshotBannerTimer = 1.65f
            }
        }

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

            killBannerText = "${killer.name} a tué ${victim.name}"
            killBannerSub = if (isHead) "HEADSHOT" else null
            killBannerColor = when {
                killer.isPlayer -> 0xFFFFD23F.toInt()
                victim.isPlayer -> 0xFFFF5A5A.toInt()
                else -> 0xFFFFFFFF.toInt()
            }
            killBannerTimer = 2.6f

            if (killer.isPlayer && killer.kills in intArrayOf(2, 3, 4, 5, 10)) {
                multiKillText = when (killer.kills) {
                    2 -> "DOUBLE KILL !"
                    3 -> "TRIPLE KILL !"
                    4 -> "QUADRA KILL !"
                    5 -> "PENTA KILL !"
                    10 -> "10 KILLS ! DOMINATEUR"
                    else -> null
                }
                multiKillTimer = 2.3f
                audio.playMultiKillVoice(killer.kills, delayMs = if (isHead) 620L else 0L)
            }
        } else {
            killFeed.add(0, KillFeedEntry(killFeedId++, "${victim.name} ($cause)", 0xFFFF7A7A.toInt()))
            if (killFeed.size > 4) killFeed.removeAt(killFeed.lastIndex)
            killBannerText = "${victim.name} a été éliminé"
            killBannerSub = cause.uppercase()
            killBannerColor = 0xFFFF7A7A.toInt()
            killBannerTimer = 2.2f
        }

        audio.play("body_fall", 0.6f, pos = victim.pos, maxDist = 30f)

        val canRespawn = matchCfg.lives == 0 || victim.deaths < matchCfg.lives
        if (matchCfg.isRespawn && canRespawn) {
            victim.respT = 3.0f
            victim.respawnReady = false
            if (victim.isPlayer && matchCfg.lives > 1) {
                toast("Vies restantes : ${matchCfg.lives - victim.deaths}", 2.2f)
            }
        } else {
            victim.respT = 0f
            victim.respawnReady = false
        }
        checkMatchEnd(timeExpired = false)
    }

    private fun checkMatchEnd(timeExpired: Boolean) {
        if (isEnding) return
        val lp = getLocalPlayer() ?: return
        val aliveTeams = fighters.filter {
            it.alive || (matchCfg.isRespawn && (matchCfg.lives == 0 || it.deaths < matchCfg.lives))
        }.map { it.team }.distinct()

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
        } else if (!lp.alive && (!matchCfg.isRespawn || (matchCfg.lives > 0 && lp.deaths >= matchCfg.lives))) {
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

        val finalLb = buildLeaderboard()
        val myRank = finalLb.indexOfFirst { it.isLocalPlayer }.let { if (it >= 0) it + 1 else rank }

        onMatchEnded?.invoke(
            EndMatchResult(
                win = win,
                rank = if (win) 1 else myRank,
                totalPlayers = fighters.size,
                kills = kills,
                deaths = deaths,
                scoreSummary = summary,
                scoreLabel = lbl,
                durationSec = timeSec.toInt(),
                xpGained = xp,
                leveledUp = newLv > oldLv,
                newLevel = newLv,
                isRespawnMode = matchCfg.isRespawn,
                leaderboard = finalLb
            )
        )
    }

    private fun buildLeaderboard(): List<LeaderboardRowUi> {
        return fighters
            .sortedWith(
                compareByDescending<Fighter> { if (matchCfg.isRespawn) 0 else if (it.alive) 1 else 0 }
                    .thenByDescending { it.kills }
                    .thenBy { it.deaths }
                    .thenByDescending { if (it.isPlayer) 1 else 0 }
            )
            .map { f ->
                LeaderboardRowUi(
                    id = f.id,
                    name = f.name,
                    team = f.team,
                    kills = f.kills,
                    deaths = f.deaths,
                    alive = f.alive,
                    isLocalPlayer = f.isPlayer
                )
            }
    }

    private fun throwOriginAndDir(f: Fighter, extraErr: Float = 0f): Pair<Vec3, Vec3> {
        val eye = f.eyePos()
        val dir = forwardDir(f.yaw + randRange(-extraErr, extraErr), (f.pitch + 0.18f).coerceIn(-1.2f, 1.2f))
        val right = Vec3(cos(f.yaw), 0f, -sin(f.yaw))
        val up = Vec3().cross(right, dir).normalize()
        val hand = eye.clone().addScaled(right, 0.28f).addScaled(up, -0.14f).addScaled(dir, 0.48f)
        val toHand = hand.clone().sub(eye)
        val handDist = toHand.len()
        val col = world
        val startPos = if (col != null && handDist > 0.05f) {
            val wallHit = col.ray(eye.x, eye.y, eye.z, toHand.x / handDist, toHand.y / handDist, toHand.z / handDist, handDist + 0.1f)
            if (wallHit != null) eye.clone().addScaled(toHand, max(0.15f, (wallHit.d - 0.1f) / handDist)) else hand
        } else hand
        return startPos to dir
    }

    fun throwGrenade(f: Fighter, extraErr: Float = 0f) {
        if (f.nades.isEmpty()) return
        val gType = f.nades.removeAt(0)
        val (startPos, dir) = throwOriginAndDir(f, extraErr)
        nades.add(GrenadeObj(nextEntityId++, f.id, f.team, gType, startPos, dir.scale(17f), 1.6f))
        audio.play("grenade_pin", 0.65f, pos = if (f.isPlayer) null else f.pos, maxDist = 25f)
    }

    private fun computeThrowArc(p: Fighter) {
        val col = world
        val (pos, dir) = throwOriginAndDir(p, 0f)
        val vel = dir.scale(17f)
        val dtStep = 0.03f
        val pts = ArrayList<Vec3>(66)
        var endPt: Vec3? = null
        var endNorm: Vec3? = null
        for (i in 0 until 65) {
            pts.add(pos.clone())
            vel.y -= 18f * dtStep
            val step = vel.clone().scale(dtStep)
            val dist = step.len()
            val hit = if (col != null && dist > 1e-4f) {
                col.ray(pos.x, pos.y, pos.z, step.x / dist, step.y / dist, step.z / dist, dist)
            } else null
            if (hit != null) {
                pts.add(hit.point.clone())
                endPt = hit.point.clone()
                endNorm = hit.normal.clone()
                break
            }
            pos.add(step)
            if (col != null && pos.y < col.minBound[1] - 2f) break
        }
        if (endPt == null) {
            val last = pts.lastOrNull()
            if (last != null) {
                val gy = col?.groundY(last.x, last.z, last.y + 4f, 30f) ?: last.y
                endPt = Vec3(last.x, gy, last.z)
                endNorm = Vec3(0f, 1f, 0f)
            }
        }
        throwArcSnap = ThrowArcSnapshot(pts, endPt, endNorm)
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
            val directHit = fighters.firstOrNull { o ->
                o.alive && o.id != r.ownerId && o.team != r.ownerTeam && o.mode != "plane" && o.chestPos().dist(r.pos) < 0.72f
            }
            if (hit != null || directHit != null || r.life <= 0f) {
                val impactPos = hit?.point ?: directHit?.chestPos() ?: r.pos
                if (r.isFlare) {
                    explodeFlare(impactPos, r.radius, r.dmg, r.ownerId)
                } else {
                    explodeAt(impactPos, r.radius, r.dmg, r.ownerId)
                }
                toRemoveR.add(r)
            } else {
                r.pos.add(step)
                if (r.isFlare) {
                    spawnJetParticles(r.pos, Vec3(randRange(-0.8f, 0.8f), randRange(0.4f, 1.4f), randRange(-0.8f, 0.8f)), intArrayOf(0xFFFF3818.toInt(), 0xFFFFB830.toInt()), 2, gravity = -1.4f, life = 0.42f, size = 0.10f)
                } else {
                    spawnJetParticles(r.pos, Vec3(randRange(-0.6f, 0.6f), randRange(0.2f, 0.9f), randRange(-0.6f, 0.6f)), intArrayOf(0xFFD0D6DC.toInt(), 0xFFFF9800.toInt()), 1, gravity = -0.8f, life = 0.35f, size = 0.13f)
                }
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
            if (c.open) {
                if (c.openAnim < 1f) c.openAnim = min(1f, c.openAnim + dt * 3f)
                c.restockT -= dt
                if (c.restockT <= 0f) {
                    c.open = false
                }
            } else if (c.openAnim > 0f) {
                c.openAnim = max(0f, c.openAnim - dt * 3f)
            }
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
            0 -> {
                explodeAt(g.pos, 5.2f, 95f, g.ownerId)
                clouds.add(NadeCloudObj(g.pos.clone(), 0, 5.2f, 0.72f, 0.72f, g.ownerId, g.ownerTeam))
            }
            1 -> {
                clouds.add(NadeCloudObj(g.pos.clone(), 1, 5.5f, 12f, 12f, g.ownerId, g.ownerTeam))
                audio.play("whoosh", 0.7f, pos = g.pos, maxDist = 35f)
            }
            2 -> clouds.add(NadeCloudObj(g.pos.clone(), 2, 4.8f, 10f, 10f, g.ownerId, g.ownerTeam))
            3 -> {
                clouds.add(NadeCloudObj(g.pos.clone(), 3, 5.5f, 2.6f, 2.6f, g.ownerId, g.ownerTeam))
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

    private fun explodeFlare(pos: Vec3, radius: Float, maxDmg: Float, ownerId: Int) {
        audio.play("explosion", 0.65f, pos = pos, maxDist = 55f)
        spawnJetParticles(pos, Vec3(0f, 2.2f, 0f), intArrayOf(0xFFFF2E18.toInt(), 0xFFFFC107.toInt(), 0xFFFFEB7A.toInt()), 14, gravity = -1.6f, life = 0.65f, size = 0.14f)
        val att = fighters.firstOrNull { it.id == ownerId }
        for (f in fighters) {
            if (!f.alive || f.mode == "plane") continue
            val d = f.pos.dist(pos)
            if (d < radius) {
                val dmg = maxDmg * (1f - d / (radius * 1.15f)).coerceAtLeast(0.25f)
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
        c.restockT = 25f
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
                f.inv.forEach { sl ->
                    if (sl != null) sl.res += (GameCatalog.WEAPON_STATS.getOrNull(sl.w)?.mag ?: 0)
                }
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
                if (f.nades.size < GameCatalog.MAX_NADES) {
                    f.nades.add(loadout.nades.firstOrNull() ?: 1)
                    if (f.isPlayer) { toast("+1 grenade"); audio.play("item_equip", 0.6f) }
                } else {
                    return false
                }
            }
            "w" -> {
                val wStat = GameCatalog.WEAPON_STATS.getOrNull(l.weaponId) ?: return false
                val freeIdx = (1..4).firstOrNull { f.inv[it] == null } ?: f.curSlot.coerceIn(1, 4)
                equipWeaponToSlot(f, l.weaponId, freeIdx)
                f.curSlot = freeIdx
                f.dualId = if (f.isPlayer && loadout.dualPistol && wStat.cat == "Pistolet") l.weaponId else 0
                if (f.isPlayer) {
                    toast(wStat.name)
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
            p.vel.y -= p.gravity * dt
            p.pos.addScaled(p.vel, dt)
            if (p.life <= 0f) pDead.add(p)
        }
        particles.removeAll(pDead.toSet())

        val sDead = ArrayList<SkullBreakObj>()
        for (sk in skullBreaks) {
            sk.life -= dt
            sk.pos.y += dt * 0.42f
            if (sk.life <= 0f) sDead.add(sk)
        }
        skullBreaks.removeAll(sDead.toSet())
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

    private fun spawnWaterSplash(pos: Vec3, count: Int) {
        val cols = intArrayOf(0xFFAEEBFF.toInt(), 0xFFE8FAFF.toInt(), 0xFF7AD7F0.toInt())
        repeat(count) { i ->
            particles.add(
                ParticleObj(
                    pos.clone().apply { x += randRange(-0.18f, 0.18f); z += randRange(-0.18f, 0.18f) },
                    Vec3(randRange(-1.7f, 1.7f), randRange(1.8f, 4.2f), randRange(-1.7f, 1.7f)),
                    cols[i % cols.size],
                    randRange(0.05f, 0.11f),
                    0.34f,
                    0.34f,
                    gravity = 12f
                )
            )
        }
    }

    private fun spawnFlameStream(muzzle: Vec3, dir: Vec3, right: Vec3, up: Vec3) {
        val cols = intArrayOf(0xFFFFEB7A.toInt(), 0xFFFF9800.toInt(), 0xFFFF3A00.toInt())
        repeat(6) { i ->
            val spd = randRange(13f, 19f)
            val vx = dir.x * spd + right.x * randRange(-1.4f, 1.4f) + up.x * randRange(-0.9f, 1.1f)
            val vy = dir.y * spd + right.y * randRange(-1.4f, 1.4f) + up.y * randRange(-0.9f, 1.1f) + 0.6f
            val vz = dir.z * spd + right.z * randRange(-1.4f, 1.4f) + up.z * randRange(-0.9f, 1.1f)
            particles.add(
                ParticleObj(
                    muzzle.clone().addScaled(dir, randRange(0.05f, 0.35f)),
                    Vec3(vx, vy, vz),
                    cols[i % cols.size],
                    randRange(0.16f, 0.28f),
                    0.42f,
                    0.42f,
                    gravity = -2.8f
                )
            )
        }
    }

    private fun spawnJetParticles(
        pos: Vec3,
        baseVel: Vec3,
        cols: IntArray,
        count: Int,
        gravity: Float,
        life: Float,
        size: Float
    ) {
        repeat(count) { i ->
            particles.add(
                ParticleObj(
                    pos.clone().apply { x += randRange(-0.08f, 0.08f); y += randRange(-0.08f, 0.08f); z += randRange(-0.08f, 0.08f) },
                    Vec3(baseVel.x + randRange(-0.9f, 0.9f), baseVel.y + randRange(-0.6f, 0.9f), baseVel.z + randRange(-0.9f, 0.9f)),
                    cols[i % cols.size],
                    randRange(size * 0.75f, size * 1.25f),
                    life,
                    life,
                    gravity = gravity
                )
            )
        }
    }

    private fun updateCamera(p: Fighter, dt: Float, col: WorldCollider) {
        val sg = p.activeWeaponStat()?.let { GameCatalog.sightConfig(it.id) }
        val zoom = if (p.ads > 0.5f && sg != null) sg.zooms[p.zoomIdx.coerceIn(0, sg.zooms.lastIndex)] else 1f
        val sprintFov = if (p.sprint && p.ads < 0.2f) 7f else 0f
        val targetFov = (settings.fov + sprintFov) / zoom
        camFov = lerpF(camFov, targetFov, min(1f, dt * 12f))

        val eye = p.eyePos()
        if (p.mode == "plane") {
            val dir = forwardDir(p.yaw, p.pitch)
            val rightVec = Vec3(cos(p.yaw), 0f, -sin(p.yaw))
            val pivot = eye.clone().addScaled(rightVec, 0.28f).apply { y += 0.22f }
            camPos.copy(pivot).addScaled(dir, -2.55f)
            val cP = cos(plane.yaw); val sP = sin(plane.yaw)
            val dx = camPos.x - plane.pos.x; val dz = camPos.z - plane.pos.z
            val camLx = (dx * cP - dz * sP).coerceIn(-1.55f, 1.55f)
            val camLz = (dx * sP + dz * cP).coerceIn(-7.8f, 6.8f)
            val camLy = (camPos.y - plane.pos.y).coerceIn(3.35f, 5.75f)
            planeLocalToWorld(camLx, camLy, camLz, camPos)
            camYaw = p.yaw
            camPitch = p.pitch
        } else if (p.mode == "drop" || p.mode == "chute" || thirdPersonCam || !p.alive) {
            val backDist = if (p.mode == "drop" || p.mode == "chute") 4.2f else if (!p.alive) 3.4f else 2.65f
            val dir = forwardDir(p.yaw, p.pitch)
            val rightVec = Vec3(cos(p.yaw), 0f, -sin(p.yaw))
            val shoulderOff = if (p.mode == "normal" && p.alive) 0.42f else 0f
            if (!tpsEyeInit || !p.ground && p.mode != "normal") {
                tpsSmoothedEyeY = eye.y
                tpsEyeInit = true
            } else {
                tpsSmoothedEyeY = lerpF(tpsSmoothedEyeY, eye.y, min(1f, dt * 16f))
            }
            val pivot = Vec3(eye.x + rightVec.x * shoulderOff, tpsSmoothedEyeY + 0.22f, eye.z + rightVec.z * shoulderOff)
            val pivotHit = if (shoulderOff > 0f) col.ray(eye.x, tpsSmoothedEyeY + 0.1f, eye.z, rightVec.x, 0f, rightVec.z, shoulderOff + 0.15f) else null
            if (pivotHit != null) {
                val safeOff = max(0f, pivotHit.d - 0.16f)
                pivot.set(eye.x + rightVec.x * safeOff, tpsSmoothedEyeY + 0.22f, eye.z + rightVec.z * safeOff)
            }
            val hit = col.ray(pivot.x, pivot.y, pivot.z, -dir.x, -dir.y, -dir.z, backDist)
            val targetDist = if (hit != null) max(0.40f, hit.d - 0.24f) else backDist
            tpsSmoothedDist = if (targetDist < tpsSmoothedDist) {
                lerpF(tpsSmoothedDist, targetDist, min(1f, dt * 28f))
            } else {
                lerpF(tpsSmoothedDist, targetDist, min(1f, dt * 8f))
            }
            camPos.copy(pivot).addScaled(dir, -tpsSmoothedDist)
            if (!p.alive) {
                val floorY = col.groundY(camPos.x, camPos.z, pivot.y + 0.5f, 6f)
                if (floorY != null && camPos.y < floorY + 0.35f) camPos.y = floorY + 0.35f
            }
            camYaw = p.yaw
            camPitch = p.pitch
        } else {
            val breathSway = if (sg?.type == "scope" && p.ads > 0.5f && !p.breathHold) sin(timeSec * 2.2f) * 0.008f else 0f
            camPos.copy(eye)
            if (p.dodgeActiveT > 0f) {
                val rightVec = Vec3(cos(p.yaw), 0f, -sin(p.yaw))
                val dashOff = sin(p.dodgeOscT) * p.dodgeDir * 0.24f
                camPos.addScaled(rightVec, dashOff)
            }
            camYaw = p.yaw + breathSway
            camPitch = p.pitch + breathSway * 0.6f
        }
        val hSpd = hypot(p.vel.x, p.vel.z)
        if (p.ground && hSpd > 0.5f) {
            fpsBobPhase += dt * hSpd * 1.9f
        }
    }

    fun buildRenderSnapshot(): RenderSceneSnapshot = synchronized(snapLock) {
        val lp = getLocalPlayer()
        val st = lp?.activeWeaponStat()
        val sg = st?.let { GameCatalog.sightConfig(it.id) }
        val isScope = !isLobbyPreview && lp != null && lp.alive && lp.ads > 0.7f && sg?.type == "scope"
        val drawDistances = floatArrayOf(70f, 110f, 170f)
        RenderSceneSnapshot(
            isLobby = isLobbyPreview,
            mapIndex = matchCfg.mapIndex,
            teamMode = matchCfg.teamMode,
            timeSec = timeSec,
            camPos = camPos.clone(),
            camYaw = camYaw,
            camPitch = camPitch,
            camFov = camFov,
            drawDistance = drawDistances[settings.drawDist.coerceIn(0, 2)],
            lobbyCharIndex = loadout.charIndex,
            lobbyLook = loadout.look,
            lobbyWeaponId = loadout.startWeapon,
            lobbyDualPistol = loadout.dualPistol,
            lobbyOrbitYaw = lobbyOrbitYaw,
            lobbyOrbitZoom = lobbyOrbitZoom,
            lobbyFirePulse = lobbyFirePulse,
            fighters = fighters.map { f ->
                val fStat = f.activeWeaponStat()
                RenderFighterSnap(
                    id = f.id,
                    team = f.team,
                    color = f.color,
                    charIndex = f.charIndex,
                    look = f.look,
                    pos = f.pos.clone(),
                    vel = f.vel.clone(),
                    yaw = f.yaw,
                    pitch = f.pitch,
                    alive = f.alive,
                    mode = f.mode,
                    stance = f.stance,
                    ground = f.ground,
                    dive = f.dive,
                    jet = f.jet,
                    sprint = f.sprint,
                    ads = f.ads,
                    reloadFrac = if (f.reloadT >= 0f) f.reloadT / f.reloadMax else -1f,
                    lastFireT = f.lastFireT,
                    meleeSwingT = f.meleeSwingT,
                    deadT = f.deadT,
                    dodgeActiveT = f.dodgeActiveT,
                    dodgeDir = f.dodgeDir,
                    dodgeOscT = f.dodgeOscT,
                    activeWeaponId = fStat?.id ?: -1,
                    activeWeaponIsMelee = fStat?.isMelee ?: false,
                    dualId = f.dualId
                )
            },
            localPlayerId = lp?.id ?: -1,
            isThirdPerson = thirdPersonCam,
            isScopeActive = isScope,
            fpsRecoil = fpsKick,
            fpsBobPhase = fpsBobPhase,
            fpsReloadFrac = if (lp != null && lp.reloadT >= 0f) lp.reloadT / lp.reloadMax else -1f,
            fpsMeleeSwing = lp?.meleeSwingT ?: 0f,
            fpsAdsFrac = lp?.ads ?: 0f,
            fpsDualPistol = lp?.let { it.dualId > 0 && it.activeWeaponStat()?.id == it.dualId } ?: loadout.dualPistol,
            fpsFlash = (lp?.flashT ?: 0f) > 0f,
            fpsWeaponId = st?.id ?: -1,
            fpsWeaponIsMelee = st?.isMelee ?: false,
            plane = RenderPlaneSnap(plane.active, plane.pos.clone(), plane.yaw),
            zone = RenderZoneSnap(zone.active, zone.center.clone(), zone.r),
            chests = chests.map { RenderChestSnap(it.pos.clone(), it.yaw, it.open, it.openAnim) },
            loot = loot.map { RenderLootSnap(it.kind, it.weaponId, it.pos.clone(), it.age) },
            nades = nades.map { RenderNadeSnap(it.typeId, it.pos.clone()) },
            clouds = clouds.map { RenderCloudSnap(it.pos.clone(), it.typeId, it.radius, it.life, it.maxLife) },
            rockets = rockets.map { RenderRocketSnap(it.pos.clone(), it.isFlare) },
            tracers = tracers.map { RenderTracerSnap(it.start.clone(), it.end.clone(), it.colorHex, it.life, it.maxLife) },
            particles = particles.map { RenderParticleSnap(it.pos.clone(), it.colorHex, it.size, it.life, it.maxLife) },
            bases = bases.map { RenderBaseSnap(it.team, it.pos.clone()) },
            flags = flags.map { RenderFlagSnap(it.state, it.homeTeam, it.pos.clone()) },
            throwArcPoints = throwArcSnap.points.map { it.clone() },
            throwArcEnd = throwArcSnap.end?.clone(),
            throwArcNormal = throwArcSnap.normal?.clone(),
            skullBreaks = skullBreaks.map { RenderSkullSnap(it.pos.clone(), it.life, it.maxLife) }
        )
    }

    fun buildHudState(): HudUiState = synchronized(snapLock) {
        val lp = getLocalPlayer() ?: return@synchronized HudUiState()
        val st = lp.activeWeaponStat()
        val sl = lp.activeWeaponSlot()
        val sg = st?.let { GameCatalog.sightConfig(it.id) }
        val zoom = if (lp.ads > 0.5f && sg != null) sg.zooms[lp.zoomIdx.coerceIn(0, sg.zooms.lastIndex)] else 1f
        val isScope = lp.ads > 0.7f && sg?.type == "scope"
        val curNadeId = lp.nades.firstOrNull() ?: 1
        val nadeDef = GameCatalog.GRENADES.getOrElse(curNadeId) { GameCatalog.GRENADES[1] }

        val slotsUi = (0..4).map { i ->
            val wSl = lp.inv[i]
            val ws = wSl?.let { GameCatalog.WEAPON_STATS.getOrNull(it.w) }
            if (wSl != null && ws != null) {
                InventorySlotUi(
                    slotIdx = i,
                    weaponId = wSl.w,
                    shortName = ws.name.take(7),
                    rarityColor = ws.rarityColorHex,
                    mag = wSl.mag,
                    res = wSl.res,
                    selected = i == lp.curSlot,
                    empty = false
                )
            } else {
                InventorySlotUi(
                    slotIdx = i,
                    weaponId = -1,
                    shortName = "Vide",
                    rarityColor = 0x55FFFFFF,
                    mag = 0,
                    res = 0,
                    selected = i == lp.curSlot,
                    empty = true
                )
            }
        }

        val remExact = if (matchCfg.timeLimitSec > 0) (matchCfg.timeLimitSec - timeSec).coerceAtLeast(0f) else 0f
        val timerStr = if (matchCfg.timeLimitSec > 0) {
            val rem = ceil(remExact).toInt().coerceAtLeast(0)
            "%d:%02d".format(rem / 60, rem % 60)
        } else ""

        val zoneStr = when {
            !zone.active -> ""
            zone.shrinking -> "Zone ${zone.timer.toInt()}s"
            else -> "Zone ${(zone.timer).toInt()}s"
        }

        val isTeamMode = matchCfg.teamMode == 1
        val teamScoresUi = if (isTeamMode) {
            (0 until matchCfg.numTeams.coerceIn(2, 3)).map { t ->
                val tKills = fighters.filter { it.team == t }.sumOf { it.kills }
                val tScore = if (matchCfg.teamRule > 0) (bases.getOrNull(t)?.score ?: 0) else tKills
                TeamScoreUi(
                    team = t,
                    name = GameCatalog.TEAM_NAMES.getOrElse(t) { "Équipe ${'A' + t}" },
                    colorHex = (GameCatalog.TEAM_COLORS.getOrElse(t) { 0x3B82F6 } or 0xFF000000.toInt()),
                    score = tScore,
                    kills = tKills,
                    isMyTeam = t == lp.team
                )
            }.sortedWith(compareByDescending<TeamScoreUi> { it.score }.thenByDescending { it.kills })
        } else emptyList()

        val scoreStr = if (isTeamMode) {
            (0 until matchCfg.numTeams.coerceIn(2, 3)).joinToString(" - ") { t ->
                if (matchCfg.teamRule > 0) (bases.getOrNull(t)?.score ?: 0).toString()
                else fighters.filter { it.team == t }.sumOf { it.kills }.toString()
            }
        } else ""

        val nearChest = chests.firstOrNull { !it.open && it.pos.dist(lp.pos) < 3.0f }
        val nearLoot = loot.firstOrNull { it.pos.dist(lp.pos) < 2.6f }
        val prompt = when {
            nearChest != null -> "Ouvrir coffre"
            nearLoot != null -> if (nearLoot.kind == "w") (GameCatalog.WEAPON_STATS.getOrNull(nearLoot.weaponId)?.name ?: "Arme") else "Ramasser"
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

        HudUiState(
            hp = lp.hp,
            shield = lp.shield,
            aliveCount = fighters.count { it.alive },
            kills = lp.kills,
            deaths = lp.deaths,
            matchTimerText = timerStr,
            countdownAlert = matchCfg.timeLimitSec > 0 && remExact in 0.05f..10.5f,
            zoneStatusText = zoneStr,
            teamScoreText = scoreStr,
            isTeamMode = isTeamMode,
            teamScores = teamScoresUi,
            ammoText = if (st?.isMelee == true) "Corps à corps" else if (sl != null) "${sl.mag} / ${sl.res}" else "",
            nadesCount = lp.nades.size,
            currentNadeId = curNadeId,
            currentNadeName = nadeDef.name,
            currentNadeColor = nadeDef.colorHex,
            heldNadeTypes = lp.nades.distinct(),
            jetFuel = lp.jetFuel,
            stamina = lp.stamina,
            canJetpack = !lp.ground && lp.airJumpCount >= 1 && !lp.jetEmptyLock && lp.jetFuel > 0.02f,
            isSprinting = lp.sprint,
            mode = lp.mode,
            stance = lp.stance,
            reloading = lp.reloadT >= 0f,
            reloadProgress = if (lp.reloadT >= 0f) 1f - lp.reloadT / lp.reloadMax else 0f,
            isAds = lp.ads > 0.4f,
            isAdsLocked = lp.isZoomLocked,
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
            minimapDots = dots,
            isDodging = lp.dodgeActiveT > 0f,
            killBannerText = if (killBannerTimer > 0f) killBannerText else null,
            killBannerSub = if (killBannerTimer > 0f) killBannerSub else null,
            killBannerColor = killBannerColor,
            multiKillText = if (multiKillTimer > 0f) multiKillText else null,
            leaderboard = buildLeaderboard(),
            isDeadWaiting = !lp.alive && !isLobbyPreview,
            playerRespawnSec = ceil(lp.respT).toInt().coerceAtLeast(0),
            playerRespawnReady = !lp.alive && lp.respawnReady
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
