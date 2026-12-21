package com.example.data

import com.example.math.Vec3

data class MapDef(
    val id: Int,
    val name: String,
    val key: String,
    val skyColor: Int,
    val topColor: Int,
    val groundColor: Int,
    val fogColor: Int,
    val sunDir: FloatArray,
    val ambientSfx: String,
    val stepSfx: String,
    val undergroundOnly: Boolean = false,
    val allowCargo: Boolean = true
)

data class WeaponModelDef(
    val id: Int,
    val file: String,
    val hold: String,
    val length: Float,
    val sf: Float,
    val theta: Float,
    val grip: FloatArray,
    val fore: FloatArray,
    val muzzle: FloatArray,
    val topY: Float
) {
    val scaleFactor: Float get() = sf * if (hold == "pistol") 1.38f else 1.22f
    fun scaledMuzzle(): Vec3 = Vec3(
        (muzzle[0] - grip[0]) * scaleFactor,
        (muzzle[1] - grip[1]) * scaleFactor,
        (muzzle[2] - grip[2]) * scaleFactor
    )
    fun scaledFore(): Vec3 = Vec3(
        (fore[0] - grip[0]) * scaleFactor,
        (fore[1] - grip[1]) * scaleFactor,
        (fore[2] - grip[2]) * scaleFactor
    )
}

data class WeaponStat(
    val id: Int,
    val cat: String,
    val name: String,
    val dmg: Float,
    val rate: Float,
    val auto: Boolean,
    val mag: Int,
    val mags: Int,
    val spreadBase: Float,
    val recoil: Float,
    val reload: Float,
    val spreadMul: Float = 1f,
    val pellets: Int = 1,
    val isSniper: Boolean = false,
    val isRocket: Boolean = false,
    val isMelee: Boolean = false,
    val isFlame: Boolean = false,
    val isEnergy: Boolean = false,
    val isFlare: Boolean = false,
    val reach: Float = 0f,
    val blastRadius: Float = 0f,
    val projSpeed: Float = 0f,
    val projGravity: Float = 0f
) {
    val rarityColorHex: Int
        get() = when {
            dmg < 20f -> 0xFF9AA3AD.toInt()
            dmg < 30f -> 0xFF5FD35F.toInt()
            dmg < 50f -> 0xFF3FA7FF.toInt()
            dmg < 90f -> 0xFFB45CFF.toInt()
            else -> 0xFFFFB92E.toInt()
        }
}

data class SightConfig(
    val zooms: FloatArray,
    val type: String, // "iron", "dot", "scope", "none"
    val aimSpeed: Float,
    val bolt: Boolean = false
)

data class CharModelDef(
    val id: Int,
    val name: String,
    val assetPath: String,
    val tintName: String,
    val isFemale: Boolean
)

data class GrenadeDef(
    val id: Int,
    val name: String,
    val colorHex: Int,
    val description: String = "",
    val tip: String = ""
)

enum class UpdateCheckStatus {
    CHECKING,
    UPDATE_AVAILABLE,
    UP_TO_DATE,
    OFFLINE
}

data class AppUpdateInfo(
    val status: UpdateCheckStatus = UpdateCheckStatus.CHECKING,
    val checked: Boolean = false,
    val available: Boolean = false,
    val currentVersion: String = "",
    val currentBuild: Int = 1,
    val latestVersion: String = "",
    val latestBuild: Int = 0,
    val downloadUrl: String = "",
    val releasePageUrl: String = "",
    val apkFileName: String = "",
    val downloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val error: String? = null
) {
    fun targetLabel(): String {
        val ver = latestVersion.ifBlank { currentVersion }
        return if (ver == currentVersion && latestBuild > 0) "v$ver · b.$latestBuild" else "v$ver"
    }
}

data class LookConfig(
    val top: Int? = null,
    val bottom: Int? = null,
    val shoes: Int? = null,
    val hair: Int? = null,
    val head: Int? = null,
    val skin: Int? = null
)

data class HudSlotPos(
    val dx: Float = 0f,
    val dy: Float = 0f
)

enum class HudElementId(val label: String) {
    FIRE_RIGHT("Tir droit"),
    FIRE_LEFT("Tir gauche"),
    JUMP("Saut / Jet"),
    PARACHUTE("Parachute"),
    DODGE("Esquive"),
    SPRINT("Sprint"),
    AIM("Visée / Zoom"),
    RELOAD("Recharger"),
    SWAP("Changer arme"),
    GRENADE("Grenade"),
    CROUCH("Accroupi"),
    INVENTORY("Inventaire"),
    MINIMAP("Mini-carte")
}

data class SettingsState(
    val quality: Int = 1,      // 0=Bas, 1=Moyen, 2=Haut
    val shadows: Boolean = true,
    val drawDist: Int = 1,     // 0=Courte, 1=Normale, 2=Lointaine
    val volume: Float = 0.8f,
    val soundOn: Boolean = true,
    val sens: Float = 1.0f,
    val aimSens: Float = 0.55f,
    val fov: Float = 75f,
    val btnScale: Float = 1.0f,
    val btnOpacity: Float = 1.0f,
    val aimAssist: Boolean = true,
    val autoDrs: Boolean = true,
    val hideTutorial: Boolean = false,
    val leftFireEnabled: Boolean = true,
    val hudLayout: Map<String, HudSlotPos> = emptyMap()
)

data class ProfileState(
    val name: String = "Joueur",
    val xp: Int = 0,
    val level: Int = 1,
    val games: Int = 0,
    val wins: Int = 0,
    val kills: Int = 0
) {
    fun xpForNext(): Int = 100 + level * 50
}

data class LevelStats(
    val level: Int,
    val maxHp: Float,
    val damageMult: Float,
    val damageReduction: Float,
    val walkSpeed: Float,
    val sprintSpeed: Float,
    val maxStamina: Float,
    val staminaRegen: Float,
    val dodgeSpeed: Float,
    val dodgeCostMult: Float
)

data class LoadoutConfig(
    val color: Int = 0x2F6FD5,
    val hatColor: Int = 0x2D3438,
    val startWeapon: Int = 8,
    val meleeWeapon: Int = 14,
    val thirdPerson: Boolean = false,
    val charIndex: Int = 0,
    val look: LookConfig = LookConfig(),
    val dualPistol: Boolean = false,
    val nades: List<Int> = listOf(1, 1, 1),
    val extraWeapons: List<Int> = listOf(-1, -1, -1)
) {
    fun weaponForSlot(slotIdx: Int): Int = when (slotIdx) {
        0 -> meleeWeapon
        1 -> startWeapon
        in 2..4 -> extraWeapons.getOrElse(slotIdx - 2) { -1 }
        else -> -1
    }
}

data class MatchConfig(
    val mapIndex: Int = 0,
    val totalPlayers: Int = 6,
    val teamMode: Int = 0,       // 0=Normal(FFA), 1=Équipes
    val lives: Int = 1,          // 1, 3, 5, 10, 0(∞)
    val timeLimitSec: Int = 0,   // 0, 120, 180, 300, 600
    val botDifficulty: Int = 1,  // 0=Facile, 1=Normal, 2=Difficile, 3=Expert
    val numTeams: Int = 2,       // 2 or 3
    val teamSizes: List<Int> = listOf(2, 2, 2),
    val teamRule: Int = 0,       // 0=Combat, 1=Collecte, 2=Domination, 3=Vol
    val flagsCount: Int = 3,
    val myTeam: Int = 0,         // 0=A, 1=B, 2=C, -1=Aléatoire
    val zoneEnabled: Boolean = true,
    val customStartWeapons: Boolean = false,
    val cargoSpawnEnabled: Boolean = true
) {
    val isRespawn: Boolean get() = lives != 1
    val effectiveCargo: Boolean
        get() {
            val md = GameCatalog.MAPS.getOrElse(mapIndex) { GameCatalog.MAPS[0] }
            return cargoSpawnEnabled && md.allowCargo
        }
}

enum class AppScreen {
    SPLASH, LOBBY, CUSTOMIZER, SETTINGS, MODES, LAN, IN_GAME, RESULTS
}

data class InventorySlotUi(
    val slotIdx: Int,
    val weaponId: Int,
    val shortName: String,
    val rarityColor: Int,
    val mag: Int,
    val res: Int,
    val selected: Boolean,
    val empty: Boolean = false
)

data class TeamScoreUi(
    val team: Int,
    val name: String,
    val colorHex: Int,
    val score: Int,
    val kills: Int,
    val isMyTeam: Boolean
)

data class KillFeedEntry(
    val id: Long,
    val text: String,
    val colorHex: Int
)

data class MinimapDot(
    val x: Float,
    val z: Float,
    val colorHex: Int,
    val isFlag: Boolean = false,
    val isChest: Boolean = false,
    val isFiring: Boolean = false,
    val isRadarPing: Boolean = false
)

data class ThreatArrowUi(
    val screenAngleRad: Float, // clockwise from UP on player's screen
    val worldDx: Float,        // world X offset from player (north-up minimap)
    val worldDz: Float,        // world Z offset from player (north-up minimap)
    val alpha: Float,
    val isDamage: Boolean      // true = hit player (screen red arrow + minimap), false = shot near player (minimap arrow)
)

data class LeaderboardRowUi(
    val id: Int,
    val name: String,
    val team: Int,
    val kills: Int,
    val deaths: Int,
    val alive: Boolean,
    val isLocalPlayer: Boolean
)

data class HudUiState(
    val hp: Float = 100f,
    val maxHp: Float = 100f,
    val shield: Float = 0f,
    val aliveCount: Int = 0,
    val kills: Int = 0,
    val deaths: Int = 0,
    val matchTimerText: String = "",
    val countdownAlert: Boolean = false,
    val zoneStatusText: String = "",
    val teamScoreText: String = "",
    val isTeamMode: Boolean = false,
    val teamScores: List<TeamScoreUi> = emptyList(),
    val flagPromptText: String? = null,
    val ammoText: String = "",
    val nadesCount: Int = 0,
    val currentNadeId: Int = 0,
    val currentNadeName: String = "",
    val currentNadeColor: Int = 0xFFFF4444.toInt(),
    val heldNadeTypes: List<Int> = emptyList(),
    val jetFuel: Float = 1f,
    val stamina: Float = 1f,
    val canJetpack: Boolean = false,
    val isSprinting: Boolean = false,
    val mode: String = "normal", // plane, drop, chute, normal, dead
    val stance: Int = 0,         // 0=stand, 1=crouch, 2=prone
    val reloading: Boolean = false,
    val reloadProgress: Float = 0f,
    val isAds: Boolean = false,
    val isAdsLocked: Boolean = false,
    val isScope: Boolean = false,
    val scopeZoom: Float = 1f,
    val canBreathHold: Boolean = false,
    val breathHolding: Boolean = false,
    val crosshairGapDp: Float = 6f,
    val crosshairRed: Boolean = false,
    val hitmarkerAlpha: Float = 0f,
    val headshotBannerVisible: Boolean = false,
    val damageFlashAlpha: Float = 0f,
    val damageAngleRad: Float = 0f,
    val damageDirAlpha: Float = 0f,
    val toastMessage: String? = null,
    val interactPrompt: String? = null,
    val isThirdPerson: Boolean = false,
    val slots: List<InventorySlotUi> = emptyList(),
    val killFeed: List<KillFeedEntry> = emptyList(),
    val playerX: Float = 0f,
    val playerZ: Float = 0f,
    val playerYaw: Float = 0f,
    val zoneX: Float = 0f,
    val zoneZ: Float = 0f,
    val zoneR: Float = 100f,
    val zoneActive: Boolean = false,
    val mapMinX: Float = -60f,
    val mapMaxX: Float = 60f,
    val mapMinZ: Float = -60f,
    val mapMaxZ: Float = 60f,
    val minimapDots: List<MinimapDot> = emptyList(),
    val radarWaveProgress: Float = -1f,
    val radarActive: Boolean = false,
    val threatArrows: List<ThreatArrowUi> = emptyList(),
    val isDodging: Boolean = false,
    val killBannerText: String? = null,
    val killBannerSub: String? = null,
    val killBannerColor: Int = 0xFFFFFFFF.toInt(),
    val multiKillText: String? = null,
    val leaderboard: List<LeaderboardRowUi> = emptyList(),
    val isDeadWaiting: Boolean = false,
    val playerRespawnSec: Int = 0,
    val playerRespawnReady: Boolean = false
)

data class EndMatchResult(
    val win: Boolean,
    val rank: Int,
    val totalPlayers: Int,
    val kills: Int,
    val deaths: Int,
    val scoreSummary: String,
    val scoreLabel: String,
    val durationSec: Int,
    val xpGained: Int,
    val leveledUp: Boolean,
    val newLevel: Int,
    val isRespawnMode: Boolean,
    val leaderboard: List<LeaderboardRowUi> = emptyList(),
    val isLanMatch: Boolean = false
)

data class MidMatchLeavePrompt(
    val active: Boolean = false,
    val departedName: String = "",
    val departedFighterId: Int = -1,
    val isHostDisconnected: Boolean = false,
    val canForceResume: Boolean = false,
    val readyCount: Int = 0,
    val totalRemainingHumans: Int = 1,
    val localConfirmed: Boolean = false
)

object GameCatalog {
    val MAPS = listOf(
        MapDef(0, "Désert", "desert", 0xF0DBB0, 0x4A86C8, 0xC9A368, 0xE8D6B0, floatArrayOf(0.5f, 0.75f, 0.35f), "desert-wind", "step_sand"),
        MapDef(1, "Forêt", "jungle", 0xCFE3B6, 0x5A9488, 0x3A6B3C, 0xC9DFB0, floatArrayOf(-0.4f, 0.8f, 0.3f), "forest", "step_grass"),
        MapDef(2, "Ville", "city", 0xD4DCE8, 0x7090B4, 0x585C60, 0xD0D8E0, floatArrayOf(0.3f, 0.7f, -0.5f), "city-night", "step_stone"),
        MapDef(3, "Neige", "snow", 0xEAF2F8, 0x86ACD4, 0xE8F0F4, 0xE4ECF5, floatArrayOf(-0.5f, 0.6f, 0.5f), "wind", "step_snow", undergroundOnly = false, allowCargo = true),
        MapDef(4, "Entrepôt", "warehouse", 0xD8E0E8, 0x6F93B8, 0x707478, 0xD5DCE2, floatArrayOf(0.4f, 0.8f, 0.2f), "wind", "step_metal"),
        MapDef(5, "Neige (Sous-sol)", "snow", 0x9BB7D4, 0x3F6186, 0x637382, 0x61788E, floatArrayOf(-0.3f, 0.7f, 0.4f), "wind", "step_concrete", undergroundOnly = true, allowCargo = false)
    )

    val CHAR_MODELS = listOf(
        CharModelDef(0, "Swat", "models/Male/Swat.glb", "Swat", false),
        CharModelDef(1, "Punk", "models/Male/Punk.glb", "Red", false),
        CharModelDef(2, "Hoodie", "models/Male/Casual_Hoodie.glb", "Purple", false),
        CharModelDef(3, "Ouvrier", "models/Male/Worker.glb", "Worker_Yellow", false),
        CharModelDef(4, "Punk féminin", "models/Female/Punk.glb", "Pink", true),
        CharModelDef(5, "Soldate", "models/Female/Soldier.glb", "Swat", true)
    )

    val GRENADES = listOf(
        GrenadeDef(0, "Explosive", 0xFFFF4444.toInt(), "Déflagre après un court délai en projetant une onde de choc destructrice dans un rayon de 5,2 m.", "Attention : ne la lancez jamais à bout portant, l'explosion vous blesse aussi !"),
        GrenadeDef(1, "Fumigène", 0xFFCFD8DC.toInt(), "Déploie un épais rideau de fumée opaque pendant 12 s qui bloque la vue des bots et des ennemis.", "Idéale pour traverser un découvert, fuir ou sécuriser un drapeau."),
        GrenadeDef(2, "Gaz toxique", 0xFF4CAF50.toInt(), "Libère un nuage toxique vert qui inflige des dégâts continus pendant 10 s dans la zone.", "Utile pour déloger un adversaire caché derrière un abri."),
        GrenadeDef(3, "Bouclier", 0xFF36E2FF.toInt(), "Génère un dôme énergétique régénérant +50 bouclier et +20 santé aux alliés proches.", "Lancez-la à vos pieds avant un duel difficile."),
        GrenadeDef(4, "Incendiaire", 0xFFFF9800.toInt(), "Enflamme le sol pendant 9 s et inflige de lourds dégâts de brûlure à tout combattant dedans.", "Parfaite pour couper un couloir ou empêcher une poursuite.")
    )

    val CLOTH_COLORS = listOf(
        0x2F6FD5, 0x2EA043, 0xD9362B, 0x8E44AD, 0x333A40, 0x9B3230,
        0xD8D4D8, 0x20252C, 0x596B8C, 0x22A6B3, 0xC06C32, 0xFF5FA2,
        0x5A3E2B, 0x1E3A5E, 0xE8E8E8, 0xFF452B
    )
    val HAIR_COLORS = listOf(
        0x1A1A1A, 0x4B2E1A, 0x8A5A2B, 0xD8B45A, 0xC9C9C9, 0xB3242E,
        0xFF5FA2, 0x3D7BFF, 0x36E2FF, 0x9B59B6, 0xFF8C1E, 0xFFFFFF
    )
    val SHOE_COLORS = listOf(
        0x20252C, 0xD8D4D8, 0x5A3E2B, 0x9B3230, 0x2F6FD5, 0x2EA043, 0xD9362B, 0xFF5FA2
    )
    val SKIN_COLORS = listOf(
        0xF6D3B3, 0xE7B18A, 0xC68862, 0x9A6645, 0x6B4423, 0x3F2A1A
    )

    val TEAM_COLORS = listOf(0x3B82F6, 0xEF4444, 0x22C55E)
    val TEAM_NAMES = listOf("Équipe A", "Équipe B", "Équipe C")
    val TMODE_NAMES = listOf("Combat", "Collecte de drapeaux", "Domination de zone", "Vol de drapeaux")

    val BOT_NAMES = listOf(
        "Raptor", "Vex", "Mako", "Echo", "Nova", "Blitz", "Jinx", "Orion",
        "Kodiak", "Sable", "Viper", "Rogue", "Ghost", "Titan", "Zephyr", "Flint",
        "Kestrel", "Nyx", "Cobra", "Atlas", "Lynx", "Falcon", "Onyx", "Talon",
        "Apex", "Shadow", "Volt", "Spark", "Spectre", "Kilo"
    )

    val WEAPON_STATS = listOf(
        WeaponStat(0, "Pistolet", "Pistolet", 24f, 0.28f, false, 12, 4, 0.012f, 0.025f, 0.65f, 1f),
        WeaponStat(1, "Pistolet", "Pistolet lourd", 48f, 0.55f, false, 7, 4, 0.008f, 0.06f, 0.75f, 0.8f),
        WeaponStat(2, "Pistolet", "Rafale", 18f, 0.12f, true, 20, 4, 0.02f, 0.02f, 0.7f, 1.2f),
        WeaponStat(3, "Pompe", "Pompe", 18f, 0.9f, false, 5, 4, 0.08f, 0.09f, 0.85f, 2.2f, pellets = 8),
        WeaponStat(4, "Pompe", "Pompe tactique", 14f, 0.7f, false, 8, 4, 0.06f, 0.06f, 0.8f, 1.8f, pellets = 10),
        WeaponStat(5, "Pompe", "Pompe lourde", 22f, 1.1f, false, 4, 3, 0.10f, 0.12f, 1.0f, 2.5f, pellets = 6),
        WeaponStat(6, "Fusil", "Fusil d'assaut", 16f, 0.11f, true, 30, 3, 0.022f, 0.014f, 0.75f, 1f),
        WeaponStat(7, "Fusil", "Carabine", 22f, 0.18f, false, 20, 4, 0.015f, 0.03f, 0.7f, 0.7f),
        WeaponStat(8, "Fusil", "Fusil burst", 15f, 0.08f, true, 30, 3, 0.025f, 0.012f, 0.8f, 1.1f),
        WeaponStat(9, "Sniper", "Fusil de précision", 85f, 1.3f, false, 5, 4, 0.001f, 0.1f, 0.9f, 0.15f, isSniper = true),
        WeaponStat(10, "Sniper", "Semi-auto sniper", 55f, 0.55f, false, 8, 3, 0.003f, 0.07f, 0.85f, 0.25f, isSniper = true),
        WeaponStat(11, "Sniper", "Bolt lourd", 120f, 1.8f, false, 3, 4, 0.0005f, 0.14f, 1.0f, 0.1f, isSniper = true),
        WeaponStat(12, "Roquette", "Lance-roquettes", 110f, 1.4f, false, 1, 4, 0.005f, 0.1f, 1.0f, isRocket = true, blastRadius = 5.5f, projSpeed = 32f, projGravity = 0f),
        WeaponStat(13, "Roquette", "Lance-grenades", 70f, 0.9f, false, 4, 3, 0.01f, 0.05f, 0.95f, isRocket = true, blastRadius = 4f, projSpeed = 22f, projGravity = 6f),
        WeaponStat(14, "Couteau", "Couteau de combat", 55f, 0.5f, false, 0, 0, 0f, 0f, 0f, isMelee = true, reach = 2.4f),
        WeaponStat(15, "Couteau", "Hache", 75f, 0.85f, false, 0, 0, 0f, 0f, 0f, isMelee = true, reach = 2.7f),
        WeaponStat(16, "Mitraillette", "Mitraillette à tambour", 17f, 0.075f, true, 45, 3, 0.028f, 0.012f, 0.8f, 1.15f),
        WeaponStat(17, "Mitrailleuse", "Mitrailleuse légère", 18f, 0.095f, true, 60, 2, 0.04f, 0.018f, 1.15f, 1.25f),
        WeaponStat(18, "Mitrailleuse", "Minigun", 11f, 0.045f, true, 120, 2, 0.06f, 0.012f, 1.5f, 1.5f),
        WeaponStat(19, "Fusil", "Lance-flammes", 6f, 0.10f, true, 80, 2, 0.06f, 0.008f, 1.2f, 1.8f, isFlame = true),
        WeaponStat(20, "Pistolet", "Pistolet de détresse", 44f, 0.65f, false, 1, 5, 0.01f, 0.05f, 0.7f, 0.8f, isFlare = true, blastRadius = 2.6f, projSpeed = 42f, projGravity = 3.5f),
        WeaponStat(21, "Pistolet", "Pistolet à silex", 68f, 0.95f, false, 1, 4, 0.006f, 0.1f, 1.0f, 0.5f),
        WeaponStat(22, "Fusil", "Rayon rétro", 24f, 0.16f, true, 30, 3, 0.018f, 0.014f, 0.85f, 0.9f, isEnergy = true),
        WeaponStat(23, "Fusil", "Fusil plasma", 22f, 0.13f, true, 32, 3, 0.016f, 0.016f, 0.9f, 0.85f, isEnergy = true),
        WeaponStat(24, "Pistolet", "Pistolet artisanal", 34f, 0.42f, false, 8, 4, 0.018f, 0.045f, 0.8f, 0.9f),
        WeaponStat(25, "Pistolet", "Blaster sci-fi", 26f, 0.19f, true, 24, 3, 0.02f, 0.012f, 0.8f, 1f, isEnergy = true),
        WeaponStat(26, "Sniper", "Mousquet", 105f, 1.6f, false, 1, 4, 0.0008f, 0.13f, 1.1f, 0.12f, isSniper = true)
    )

    val WEAPON_MODELS = mapOf(
        0 to WeaponModelDef(0, "models/weapons/compact_polymer_pistol.glb", "pistol", 0.2f, 0.1991f, -1.5707964f, floatArrayOf(0f, -0.177f, 0.221f), floatArrayOf(0f, 0.109f, -0.201f), floatArrayOf(0f, 0.27f, -0.502f), 0.423f),
        1 to WeaponModelDef(1, "models/weapons/six_shot_revolver.glb", "pistol", 0.24f, 0.2392f, 3.1415927f, floatArrayOf(0f, -0.131f, 0.22f), floatArrayOf(0f, 0.176f, -0.201f), floatArrayOf(0f, 0.245f, -0.502f), 0.322f),
        2 to WeaponModelDef(2, "models/weapons/compact_submachine_gun.glb", "smg", 0.42f, 0.4183f, 1.5707964f, floatArrayOf(0f, -0.098f, 0.221f), floatArrayOf(0f, -0.132f, -0.201f), floatArrayOf(0f, 0.142f, -0.502f), 0.355f),
        3 to WeaponModelDef(3, "models/weapons/pump_action_shotgun.glb", "rifle", 0.8f, 0.7968f, 1.5707964f, floatArrayOf(0f, -0.003f, 0.221f), floatArrayOf(0f, 0.021f, -0.201f), floatArrayOf(0f, 0.083f, -0.502f), 0.121f),
        4 to WeaponModelDef(4, "models/weapons/sawed_off_double_barrel.glb", "smg", 0.45f, 0.3739f, -1.5707964f, floatArrayOf(-0.009f, -0.107f, 0.315f), floatArrayOf(-0.009f, 0.089f, -0.191f), floatArrayOf(-0.009f, 0.137f, -0.552f), 0.317f),
        5 to WeaponModelDef(5, "models/weapons/blunderbuss.glb", "smg", 0.6f, 0.5975f, 3.1415927f, floatArrayOf(0f, -0.105f, 0.221f), floatArrayOf(0f, 0.023f, -0.201f), floatArrayOf(0f, 0.087f, -0.502f), 0.311f),
        6 to WeaponModelDef(6, "models/weapons/wood_furniture_assault_rifle.glb", "rifle", 0.75f, 0.747f, 1.5707964f, floatArrayOf(0f, -0.015f, 0.221f), floatArrayOf(0f, 0.088f, -0.201f), floatArrayOf(0f, 0.086f, -0.502f), 0.182f),
        7 to WeaponModelDef(7, "models/weapons/modern_tactical_carbine.glb", "rifle", 0.68f, 0.6773f, 1.5707964f, floatArrayOf(0.002f, -0.091f, 0.221f), floatArrayOf(0.002f, -0.062f, -0.201f), floatArrayOf(0.002f, 0.08f, -0.502f), 0.267f),
        8 to WeaponModelDef(8, "models/weapons/bullpup_rifle.glb", "rifle", 0.62f, 0.6175f, 3.1415927f, floatArrayOf(0f, -0.129f, 0.221f), floatArrayOf(0f, 0.003f, -0.201f), floatArrayOf(0f, 0.024f, -0.502f), 0.27f),
        9 to WeaponModelDef(9, "models/weapons/bolt_action_sniper_rifle.glb", "long", 0.95f, 0.9462f, 1.5707964f, floatArrayOf(0f, -0.031f, 0.221f), floatArrayOf(0f, -0.098f, -0.201f), floatArrayOf(0f, 0.035f, -0.502f), 0.182f),
        10 to WeaponModelDef(10, "models/weapons/railgun_sniper.glb", "long", 0.9f, 0.896f, -1.5707964f, floatArrayOf(0f, -0.036f, 0.221f), floatArrayOf(0f, -0.053f, -0.201f), floatArrayOf(0f, -0.038f, -0.502f), 0.177f),
        11 to WeaponModelDef(11, "models/weapons/lever_action_rifle.glb", "rifle", 0.8f, 0.7965f, 1.5707964f, floatArrayOf(0f, -0.031f, 0.221f), floatArrayOf(0f, 0.053f, -0.201f), floatArrayOf(0f, 0.094f, -0.502f), 0.139f),
        12 to WeaponModelDef(12, "models/weapons/rocket_launcher.glb", "launcher", 0.9f, 0.8965f, 3.1415927f, floatArrayOf(0f, -0.143f, 0.221f), floatArrayOf(0f, -0.073f, -0.201f), floatArrayOf(0f, 0.072f, -0.502f), 0.263f),
        13 to WeaponModelDef(13, "models/weapons/revolving_grenade_launcher.glb", "rifle", 0.6f, 0.5976f, 1.5707964f, floatArrayOf(0f, -0.161f, 0.221f), floatArrayOf(0f, -0.03f, -0.201f), floatArrayOf(0f, 0.006f, -0.502f), 0.293f),
        16 to WeaponModelDef(16, "models/weapons/drum_magazine_submachine_gun.glb", "smg", 0.55f, 0.5477f, 3.1415927f, floatArrayOf(0f, -0.044f, 0.221f), floatArrayOf(0f, -0.063f, -0.201f), floatArrayOf(0f, 0.101f, -0.502f), 0.206f),
        17 to WeaponModelDef(17, "models/weapons/belt_fed_light_machine_gun.glb", "heavy", 0.85f, 0.8466f, 1.5707964f, floatArrayOf(0f, -0.049f, 0.221f), floatArrayOf(0f, -0.084f, -0.201f), floatArrayOf(0f, 0.101f, -0.502f), 0.256f),
        18 to WeaponModelDef(18, "models/weapons/handheld_minigun.glb", "heavy", 0.7f, 0.694f, 0f, floatArrayOf(0f, -0.095f, 0.22f), floatArrayOf(0f, -0.005f, -0.204f), floatArrayOf(0f, -0.024f, -0.507f), 0.239f),
        19 to WeaponModelDef(19, "models/weapons/handheld_flamethrower.glb", "heavy", 0.7f, 0.6973f, 3.1415927f, floatArrayOf(0f, -0.075f, 0.221f), floatArrayOf(0f, -0.097f, -0.201f), floatArrayOf(0f, 0.067f, -0.502f), 0.224f),
        20 to WeaponModelDef(20, "models/weapons/flare_gun.glb", "pistol", 0.22f, 0.2191f, 1.5707964f, floatArrayOf(0f, -0.179f, 0.221f), floatArrayOf(0f, -0.027f, -0.201f), floatArrayOf(0f, 0.255f, -0.502f), 0.403f),
        21 to WeaponModelDef(21, "models/weapons/flintlock_pistol.glb", "pistol", 0.26f, 0.2582f, 1.5707964f, floatArrayOf(0f, -0.015f, 0.22f), floatArrayOf(0f, 0.016f, -0.203f), floatArrayOf(0f, 0.068f, -0.506f), 0.266f),
        22 to WeaponModelDef(22, "models/weapons/retro_ray_gun.glb", "pistol", 0.34f, 0.3387f, -1.5707964f, floatArrayOf(0f, -0.182f, 0.221f), floatArrayOf(0f, 0.102f, -0.201f), floatArrayOf(0f, 0.165f, -0.502f), 0.451f),
        23 to WeaponModelDef(23, "models/weapons/plasma_rifle.glb", "rifle", 0.7f, 0.6973f, 0f, floatArrayOf(0f, -0.114f, 0.221f), floatArrayOf(0f, -0.035f, -0.201f), floatArrayOf(0f, 0.011f, -0.502f), 0.242f),
        24 to WeaponModelDef(24, "models/weapons/scrap_pipe_pistol.glb", "pistol", 0.26f, 0.2591f, 3.1415927f, floatArrayOf(0f, -0.156f, 0.22f), floatArrayOf(0f, 0.143f, -0.202f), floatArrayOf(0f, 0.253f, -0.503f), 0.38f),
        25 to WeaponModelDef(25, "models/weapons/sci_fi_blaster_pistol.glb", "pistol", 0.26f, 0.2588f, 3.1415927f, floatArrayOf(0f, -0.151f, 0.221f), floatArrayOf(0f, 0.136f, -0.201f), floatArrayOf(0f, 0.209f, -0.502f), 0.373f),
        26 to WeaponModelDef(26, "models/weapons/flintlock_musket.glb", "long", 0.95f, 0.9469f, 1.5707964f, floatArrayOf(0f, -0.009f, 0.221f), floatArrayOf(0f, 0.012f, -0.2f), floatArrayOf(0f, 0.025f, -0.501f), 0.076f)
    )

    fun sightConfig(weaponId: Int): SightConfig {
        val w = WEAPON_STATS[weaponId]
        val base = when (w.cat) {
            "Pistolet", "Pompe" -> SightConfig(floatArrayOf(1.25f), "iron", if (w.cat == "Pistolet") 13f else 9f)
            "Fusil" -> SightConfig(floatArrayOf(1.4f), "iron", 9f)
            "Sniper" -> SightConfig(floatArrayOf(4f, 8f), "scope", 5f)
            "Roquette" -> SightConfig(floatArrayOf(1.35f), "iron", 6f)
            "Mitraillette" -> SightConfig(floatArrayOf(1.3f), "iron", 10f)
            "Mitrailleuse" -> SightConfig(floatArrayOf(1.3f), "iron", 6f)
            else -> SightConfig(floatArrayOf(1f), "none", 12f)
        }
        val type = if (weaponId in listOf(2, 7, 8, 16, 22, 23, 25)) "dot" else base.type
        val zooms = when (weaponId) {
            in listOf(2, 7, 8, 16, 22, 23, 25) -> floatArrayOf(1.6f)
            10 -> floatArrayOf(3f, 6f)
            11 -> floatArrayOf(3f, 5f)
            26 -> floatArrayOf(2.5f)
            else -> base.zooms
        }
        val speed = if (weaponId in 17..19) 5f else base.aimSpeed
        val bolt = weaponId in listOf(9, 11, 26, 3, 5)
        return SightConfig(zooms, type, speed, bolt)
    }

    fun weaponShotSfx(w: WeaponStat): String = when {
        w.id == 22 -> "ray_gun"
        w.isFlare -> "flare_shot"
        w.isEnergy && w.cat == "Pistolet" -> "laser_shot"
        w.isEnergy -> "plasma_shot"
        w.isFlame -> "flame"
        w.isRocket -> "cannon"
        w.isSniper -> "sniper_shot"
        w.cat == "Pompe" -> "shotgun_shot"
        w.id == 2 -> "pistol_silenced"
        w.cat == "Pistolet" -> "pistol_shot"
        w.id == 8 -> "ar_burst"
        else -> "ar_shot"
    }

    fun weaponInfo(w: WeaponStat): Pair<String, String> = when {
        w.isMelee -> "Arme de corps à corps rapide (portée ${w.reach} m), silencieuse et sans munitions." to "Approchez au contact ou attaquez à revers en sautant."
        w.isFlare -> "Lance une fusée de détresse lumineuse à traînée ardente qui éclate sur l'impact (${w.blastRadius} m)." to "Idéal pour illuminer une position ou blesser derrière un abri."
        w.isRocket -> "Lanceur explosif à zone d'impact (${w.blastRadius} m). Lourds dégâts sur un groupe." to "Attention : ne tirez jamais trop près d'un mur ou de vos pieds !"
        w.isFlame -> "Projette un jet continu de flammes incandescentes à courte portée (18 m)." to "Efficace pour pousser dans un bâtiment ou en sous-sol."
        w.isSniper -> "Tir de précision longue distance avec lunette multi-zoom (${w.dmg.toInt()} dégâts)." to "En mode zoom, votre déplacement est bloqué : stabilisez puis tirez à la tête."
        w.cat == "Pompe" -> "Tire ${w.pellets} plombs par coup, dévastateur à courte distance." to "Maintenez la pression au corps à corps et rechargez à couvert."
        w.cat == "Pistolet" -> "Arme de poing maniable à visée rapide (${w.mag} balles)." to "Compatible double pistolet dans l'atelier."
        w.cat == "Mitraillette" || w.cat == "Mitrailleuse" -> "Cadence élevée (${w.mag} balles) idéale pour arroser une cible mobile." to "Contrôlez les rafales pour limiter la dispersion."
        else -> "Fusil polyvalent adapté aux combats à moyenne et longue portée." to "Utilisez la visée (toggle) pour maximiser la précision."
    }

    const val MIN_NADES = 3
    const val MAX_NADES = 6

    fun weaponUnlockLevel(id: Int): Int = when (id) {
        // Niveau 1 : uniquement le fusil le plus faible (8), le pistolet le plus faible (2) et le couteau (14)
        2, 8, 14 -> 1
        0, 6 -> 2
        4, 7 -> 3
        16, 24 -> 4
        3, 15 -> 5
        1, 10 -> 6
        17, 25 -> 7
        5, 20, 23 -> 8
        9, 22 -> 9
        13, 21 -> 10
        18, 19, 26 -> 11
        11, 12 -> 12
        else -> 2
    }

    fun grenadeUnlockLevel(id: Int): Int = when (id) {
        // Niveau 1 : uniquement les fumigènes (1)
        1 -> 1
        3 -> 2
        2 -> 3
        0 -> 5
        4 -> 7
        else -> 2
    }

    fun isWeaponUnlocked(id: Int, level: Int): Boolean =
        id >= 0 && id < WEAPON_STATS.size && level >= weaponUnlockLevel(id)

    fun isGrenadeUnlocked(id: Int, level: Int): Boolean =
        id in GRENADES.indices && level >= grenadeUnlockLevel(id)

    fun levelStats(level: Int): LevelStats {
        val lv = level.coerceAtLeast(1)
        val prog = 1f - kotlin.math.exp(-(lv - 1) * 0.11f)
        return LevelStats(
            level = lv,
            maxHp = 100f + prog * 35f,
            damageMult = 1f + prog * 0.18f,
            damageReduction = prog * 0.16f,
            walkSpeed = 4.9f * (1f + prog * 0.10f),
            sprintSpeed = 7.6f * (1f + prog * 0.15f),
            maxStamina = 1.0f + prog * 0.55f,
            staminaRegen = 0.28f * (1f + prog * 0.55f),
            dodgeSpeed = 11.5f * (1f + prog * 0.22f),
            dodgeCostMult = 1f - prog * 0.24f
        )
    }

    fun sanitizeLoadoutForLevel(ld: LoadoutConfig, level: Int): LoadoutConfig {
        val safePrimary = when {
            ld.startWeapon < 0 -> -1
            isWeaponUnlocked(ld.startWeapon, level) -> ld.startWeapon
            else -> 8
        }
        val safeMelee = when {
            ld.meleeWeapon < 0 -> -1
            isWeaponUnlocked(ld.meleeWeapon, level) -> ld.meleeWeapon
            else -> 14
        }
        val safeExtra = (0..2).map { idx ->
            val wId = ld.extraWeapons.getOrElse(idx) { -1 }
            if (wId >= 0 && isWeaponUnlocked(wId, level) && WEAPON_STATS.getOrNull(wId)?.isMelee == false) wId else -1
        }
        val filteredNades = ld.nades.filter { isGrenadeUnlocked(it, level) }.take(MAX_NADES)
        val safeNades = if (ld.nades.isNotEmpty() && filteredNades.isEmpty()) {
            listOf(1, 1, 1)
        } else {
            filteredNades
        }
        val dualOk = ld.dualPistol && safePrimary >= 0 && WEAPON_STATS.getOrNull(safePrimary)?.cat == "Pistolet"
        return ld.copy(
            startWeapon = safePrimary,
            meleeWeapon = safeMelee,
            dualPistol = dualOk,
            nades = safeNades,
            extraWeapons = safeExtra
        )
    }

    val CATEGORIES = listOf("Fusil", "Pistolet", "Pompe", "Sniper", "Mitraillette", "Mitrailleuse", "Roquette", "Couteau")
}
