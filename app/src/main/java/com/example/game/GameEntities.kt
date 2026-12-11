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
    var crouchReq: Boolean = false
)

class Fighter(
    val id: Int,
    val name: String,
    val team: Int,
    val isPlayer: Boolean,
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
    var respT: Float = 0f
    var deadT: Float = 0f
    var flung: Boolean = false
    var lastAttackerId: Int = -1
    var lastAttackerT: Float = -9f
    var outZoneDamageT: Float = 0f
    var healDelayT: Float = 0f

    var carryingFlagId: Int = -1
    var remoteSlotId: Int = -1
    var ai: BotAiState? = null
    var pose: ActorPose? = null
    var swingYaw: Float = 0f
    var swingPitch: Float = 0f
    var lastFireSide: Int = 0
    var dodgeActiveT: Float = 0f
    var dodgeDir: Float = 1f
    var dodgeOscT: Float = 0f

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
    var openAnim: Float = 0f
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
    val typeId: Int,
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
    var life: Float = 4f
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
    val maxLife: Float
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

data class RenderSceneSnapshot(
    val isLobby: Boolean,
    val mapIndex: Int,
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
    val fighters: List<Fighter>,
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
    val plane: CargoPlaneState,
    val zone: StormZone,
    val chests: List<ChestObj>,
    val loot: List<LootObj>,
    val nades: List<GrenadeObj>,
    val clouds: List<NadeCloudObj>,
    val rockets: List<RocketObj>,
    val tracers: List<TracerObj>,
    val particles: List<ParticleObj>,
    val bases: List<TeamBaseObj>,
    val flags: List<FlagObj>,
    val throwArcPoints: List<Vec3>,
    val throwArcEnd: Vec3?,
    val throwArcNormal: Vec3?,
    val skullBreaks: List<SkullBreakObj> = emptyList()
)
