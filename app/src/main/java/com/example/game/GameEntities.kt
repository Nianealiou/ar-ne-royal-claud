package com.example.game

import com.example.data.GameCatalog
import com.example.data.LookConfig
import com.example.engine3d.ActorPose
import com.example.math.Vec3

class WeaponSlot(
    val w: Int,
    var mag: Int,
    var res: Int
)

class BotAiState(
    var state: String = "roam",
    var goal: Vec3? = null,
    var path: List<Vec3>? = null,
    var pi: Int = 0,
    var repath: Float = 0f,
    var tgtId: Int = -1,
    var seenT: Float = -9f,
    var lastSeenPos: Vec3? = null,
    var strafe: Float = if (Math.random() < 0.5) 1f else -1f,
    var strafeT: Float = 1.5f,
    var crouchT: Float = 2f,
    var burst: Float = 0f,
    var rest: Float = 0f,
    var think: Float = 0.2f,
    var stuckT: Float = 0f,
    val stuckPos: Vec3 = Vec3(),
    var skill: Float = 0.65f,
    var dmgK: Float = 0.65f,
    var react: Float = 0f,
    var aimErr: Float = 0.07f,
    var goalT: Float = 0f,
    var wantChestIdx: Int = -1,
    var nadeT: Float = 7f,
    var jumpReq: Boolean = false,
    var crouchReq: Boolean = false,
    var avoidDir: Float = 0f,
    var avoidT: Float = 0f,
    var jetBoostT: Float = 0f
)

class Fighter(
    val id: Int,
    var name: String,
    val team: Int,
    var isPlayer: Boolean,
    val color: Int,
    val charIndex: Int,
    val look: LookConfig
) {
    val pos: Vec3 = Vec3()
    val vel: Vec3 = Vec3()
    var yaw: Float = 0f
    var pitch: Float = 0f
    var hp: Float = 100f
    var shield: Float = 0f
    var alive: Boolean = true
    var mode: String = "normal" // plane, drop, chute, normal, dead
    var stance: Int = 0 // 0=stand, 1=crouch, 2=prone
    var radius: Float = 0.32f
    var height: Float = 1.75f
    var ground: Boolean = true
    var airT: Float = 0f
    var dive: Boolean = false
    var jet: Boolean = false
    var jetFuel: Float = 1f
    var jetEmptyLock: Boolean = false
    var planeLocalX: Float = 0f
    var planeLocalZ: Float = 2.5f
    var planeJumpDelay: Float = 2f
    var stamina: Float = 1f
    var sprint: Boolean = false
    var ads: Float = 0f
    var zoomIdx: Int = 0
    var breathHold: Boolean = false
    var breathT: Float = 1f

    val inv: Array<WeaponSlot?> = arrayOfNulls(5)
    var curSlot: Int = 1
    var dualId: Int = 0
    val nades: MutableList<Int> = mutableListOf(0, 0, 0)
    var fireCd: Float = 0f
    var lastFireT: Float = -9f
    var reloadT: Float = -1f
    var reloadMax: Float = 0.8f
    var recoilAcc: Float = 0f
    var flashT: Float = 0f
    var hitReactT: Float = 0f
    var meleeSwingT: Float = 0f
    var stepT: Float = 0.4f

    var kills: Int = 0
    var deaths: Int = 0
    var killStreak: Int = 0
    var level: Int = 1
    var maxHp: Float = 100f
    var maxStamina: Float = 1f
    var respT: Float = 0f
    var deadT: Float = 0f
    var flung: Boolean = false
    var lastAttackerId: Int = -1
    var lastAttackerT: Float = -9f
    var outZoneDamageT: Float = 0f
    var healDelayT: Float = 0f

    var carryingFlagId: Int = -1
    var remoteSlotId: Int = -1
    var isRemoteHuman: Boolean = false
    var netTargetX: Float = 0f
    var netTargetY: Float = 0f
    var netTargetZ: Float = 0f
    var netTargetYaw: Float = 0f
    var netTargetPitch: Float = 0f
    var hasNetTarget: Boolean = false
    var ai: BotAiState? = null
    var pose: ActorPose? = null
    var swingYaw: Float = 0f
    var swingPitch: Float = 0f
    var lastFireSide: Int = 0
    var airJumpCount: Int = 0
    var jetArmed: Boolean = false
    var isZoomLocked: Boolean = false
    var respawnReady: Boolean = false
    var dodgeActiveT: Float = 0f
    var dodgeDir: Float = 1f
    var dodgeOscT: Float = 0f
    var lastEmptyClickMs: Long = 0L
    var lastFlameSfxMs: Long = 0L
    var inWater: Boolean = false
    var waterSplashT: Float = 0f

    fun activeWeaponSlot(): WeaponSlot? = inv.getOrNull(curSlot) ?: inv.firstOrNull { it != null }
    fun activeWeaponStat() = activeWeaponSlot()?.let { GameCatalog.WEAPON_STATS.getOrNull(it.w) }
    fun eyePos(out: Vec3 = Vec3()): Vec3 = out.set(pos.x, pos.y + floatArrayOf(1.52f, 1.0f, 0.38f)[stance.coerceIn(0, 2)], pos.z)
    fun chestPos(out: Vec3 = Vec3()): Vec3 = out.set(pos.x, pos.y + floatArrayOf(1.3f, 0.85f, 0.3f)[stance.coerceIn(0, 2)], pos.z)
}

class ChestObj(
    val id: Int,
    val pos: Vec3,
    var yaw: Float,
    var open: Boolean = false,
    var openAnim: Float = 0f,
    var restockT: Float = 0f
)

class LootObj(
    val id: Int,
    val kind: String, // "w", "ammo", "hp", "sh", "nade"
    val weaponId: Int,
    val pos: Vec3,
    var age: Float = 0f,
    var life: Float = 120f
)

class GrenadeObj(
    val id: Int,
    val ownerId: Int,
    val ownerTeam: Int,
    val typeId: Int, // 0..4
    val pos: Vec3,
    val vel: Vec3,
    var fuse: Float = 1.6f
)

class NadeCloudObj(
    val pos: Vec3,
    val typeId: Int, // 0=explosive shockwave/fireball, 1=smoke, 2=gas, 3=shield dome, 4=incendiary fire
    val radius: Float,
    var life: Float,
    val maxLife: Float,
    val ownerId: Int,
    val ownerTeam: Int,
    var tickT: Float = 0f
)

class RocketObj(
    val id: Int,
    val ownerId: Int,
    val ownerTeam: Int,
    val pos: Vec3,
    val vel: Vec3,
    val dmg: Float,
    val radius: Float,
    val gravity: Float,
    var life: Float = 4f,
    val isFlare: Boolean = false
)

class TracerObj(
    val start: Vec3,
    val end: Vec3,
    val colorHex: Int,
    var life: Float,
    val maxLife: Float
)

class ParticleObj(
    val pos: Vec3,
    val vel: Vec3,
    val colorHex: Int,
    val size: Float,
    var life: Float,
    val maxLife: Float,
    val gravity: Float = 10f
)

class SkullBreakObj(
    val pos: Vec3,
    var life: Float,
    val maxLife: Float
)

class TeamBaseObj(
    val team: Int,
    val pos: Vec3,
    var score: Int = 0
)

class FlagObj(
    val id: Int,
    var homeTeam: Int,
    var owner: Int,
    var state: String, // idle, carried, dropped, scored, stolen_scored
    val pos: Vec3,
    val homePos: Vec3,
    var carrierId: Int = -1,
    var capProg: Float = 0f,
    var capTeam: Int = -1
)

class StormZone {
    var active: Boolean = false
    val center: Vec3 = Vec3()
    var r0: Float = 100f
    var r: Float = 100f
    var rStart: Float = 100f
    var rTarget: Float = 100f
    var timer: Float = 60f
    var shrinkDur: Float = 25f
    var phase: Int = 0
    var shrinking: Boolean = false
}

class CargoPlaneState {
    var active: Boolean = false
    val pos: Vec3 = Vec3()
    val dir: Vec3 = Vec3(0f, 0f, 1f)
    var yaw: Float = 0f
    var t: Float = 0f
    var dur: Float = 22f
    val startPos: Vec3 = Vec3()
    val endPos: Vec3 = Vec3()
    var dropPoint: Vec3 = Vec3()
}

data class RenderFighterSnap(
    val id: Int,
    val team: Int,
    val color: Int,
    val charIndex: Int,
    val look: LookConfig,
    val pos: Vec3,
    val vel: Vec3,
    val yaw: Float,
    val pitch: Float,
    val alive: Boolean,
    val mode: String,
    val stance: Int,
    val ground: Boolean,
    val dive: Boolean,
    val jet: Boolean,
    val sprint: Boolean,
    val ads: Float,
    val reloadFrac: Float,
    val lastFireT: Float,
    val meleeSwingT: Float,
    val deadT: Float,
    val dodgeActiveT: Float,
    val dodgeDir: Float,
    val dodgeOscT: Float,
    val activeWeaponId: Int,
    val activeWeaponIsMelee: Boolean,
    val dualId: Int
)

data class RenderChestSnap(val pos: Vec3, val yaw: Float, val open: Boolean, val openAnim: Float)
data class RenderLootSnap(val kind: String, val weaponId: Int, val pos: Vec3, val age: Float)
data class RenderNadeSnap(val typeId: Int, val pos: Vec3)
data class RenderCloudSnap(val pos: Vec3, val typeId: Int, val radius: Float, val life: Float, val maxLife: Float)
data class RenderRocketSnap(val pos: Vec3, val isFlare: Boolean = false)
data class RenderTracerSnap(val start: Vec3, val end: Vec3, val colorHex: Int, val life: Float, val maxLife: Float)
data class RenderParticleSnap(val pos: Vec3, val colorHex: Int, val size: Float, val life: Float, val maxLife: Float)
data class RenderBaseSnap(val team: Int, val pos: Vec3)
data class RenderFlagSnap(val state: String, val homeTeam: Int, val pos: Vec3)
data class RenderSkullSnap(val pos: Vec3, val life: Float, val maxLife: Float)
data class RenderPlaneSnap(val active: Boolean, val pos: Vec3, val yaw: Float)
data class RenderZoneSnap(val active: Boolean, val center: Vec3, val r: Float)

data class RenderSceneSnapshot(
    val isLobby: Boolean,
    val mapIndex: Int,
    val teamMode: Int = 0,
    val timeSec: Float,
    val camPos: Vec3,
    val camYaw: Float,
    val camPitch: Float,
    val camFov: Float,
    val drawDistance: Float,
    val lobbyCharIndex: Int,
    val lobbyLook: LookConfig,
    val lobbyWeaponId: Int,
    val lobbyDualPistol: Boolean,
    val lobbyOrbitYaw: Float,
    val lobbyOrbitZoom: Float,
    val lobbyFirePulse: Float,
    val lobbyOffsetRight: Float = 0f,
    val fighters: List<RenderFighterSnap>,
    val localPlayerId: Int,
    val isThirdPerson: Boolean,
    val isScopeActive: Boolean,
    val fpsRecoil: Float,
    val fpsBobPhase: Float,
    val fpsReloadFrac: Float,
    val fpsMeleeSwing: Float,
    val fpsAdsFrac: Float,
    val fpsDualPistol: Boolean,
    val fpsFlash: Boolean,
    val fpsWeaponId: Int,
    val fpsWeaponIsMelee: Boolean,
    val plane: RenderPlaneSnap,
    val zone: RenderZoneSnap,
    val chests: List<RenderChestSnap>,
    val loot: List<RenderLootSnap>,
    val nades: List<RenderNadeSnap>,
    val clouds: List<RenderCloudSnap>,
    val rockets: List<RenderRocketSnap>,
    val tracers: List<RenderTracerSnap>,
    val particles: List<RenderParticleSnap>,
    val bases: List<RenderBaseSnap>,
    val flags: List<RenderFlagSnap>,
    val throwArcPoints: List<Vec3>,
    val throwArcEnd: Vec3?,
    val throwArcNormal: Vec3?,
    val skullBreaks: List<RenderSkullSnap> = emptyList()
)
