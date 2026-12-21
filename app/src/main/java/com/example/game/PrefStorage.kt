package com.example.game

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import com.example.data.*
import org.json.JSONArray
import org.json.JSONObject

class PrefStorage(private val context: Context) {
    private val prefs = context.getSharedPreferences("arene_royale_prefs", Context.MODE_PRIVATE)

    data class LoadedAll(
        val clientId: String,
        val profile: ProfileState,
        val settings: SettingsState,
        val loadout: LoadoutConfig,
        val matchCfg: MatchConfig
    )

    @SuppressLint("HardwareIds")
    fun getOrCreateClientId(): String {
        val deviceId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()
        val storedDevice = prefs.getString("lan_android_id", null)
        val existing = prefs.getString("lan_client_id", null)
        val sameDevice = deviceId.isBlank() || storedDevice == deviceId
        if (!existing.isNullOrBlank() && sameDevice) {
            if (storedDevice.isNullOrBlank() && deviceId.isNotBlank()) {
                prefs.edit().putString("lan_android_id", deviceId).apply()
            }
            return existing
        }
        val created = java.util.UUID.randomUUID().toString().replace("-", "").take(16)
        prefs.edit()
            .putString("lan_client_id", created)
            .apply {
                if (deviceId.isNotBlank()) putString("lan_android_id", deviceId)
            }
            .apply()
        return created
    }

    fun load(): LoadedAll {
        val cid = getOrCreateClientId()
        val raw = prefs.getString("state_json", null) ?: return LoadedAll(
            cid, ProfileState(), SettingsState(), LoadoutConfig(), MatchConfig()
        )
        return try {
            val root = JSONObject(raw)
            val pf = root.optJSONObject("pf")?.let {
                ProfileState(
                    name = it.optString("name", "Joueur").take(16).ifBlank { "Joueur" },
                    xp = it.optInt("xp", 0),
                    level = it.optInt("lv", 1).coerceAtLeast(1),
                    games = it.optInt("g", 0),
                    wins = it.optInt("w", 0),
                    kills = it.optInt("k", 0)
                )
            } ?: ProfileState()

            val st = root.optJSONObject("st")?.let {
                val layoutMap = HashMap<String, HudSlotPos>()
                val hlObj = it.optJSONObject("hudLayout")
                if (hlObj != null) {
                    val keys = hlObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val arr = hlObj.optJSONArray(k)
                        if (arr != null && arr.length() >= 2) {
                            val dx = arr.optDouble(0, 0.0).toFloat().coerceIn(-0.95f, 0.95f)
                            val dy = arr.optDouble(1, 0.0).toFloat().coerceIn(-0.95f, 0.95f)
                            layoutMap[k] = HudSlotPos(dx, dy)
                        }
                    }
                }
                SettingsState(
                    quality = it.optInt("q", 1).coerceIn(0, 2),
                    shadows = it.optBoolean("sh", true),
                    drawDist = it.optInt("d", 1).coerceIn(0, 2),
                    volume = it.optDouble("vol", 0.8).toFloat().coerceIn(0f, 1f),
                    soundOn = it.optBoolean("soundOn", true),
                    sens = it.optDouble("sens", 1.0).toFloat().coerceIn(0.2f, 2.5f),
                    aimSens = it.optDouble("aimSens", 0.55).toFloat().coerceIn(0.15f, 1.5f),
                    fov = it.optDouble("fov", 75.0).toFloat().coerceIn(60f, 100f),
                    btnScale = it.optDouble("bs", 1.0).toFloat().coerceIn(0.7f, 1.3f),
                    btnOpacity = it.optDouble("bo", 1.0).toFloat().coerceIn(0.3f, 1.0f),
                    aimAssist = it.optBoolean("aa", true),
                    autoDrs = it.optBoolean("drs", true),
                    hideTutorial = it.optBoolean("ht", false),
                    leftFireEnabled = it.optBoolean("lfire", true),
                    hudLayout = layoutMap
                )
            } ?: SettingsState()

            val cfg = root.optJSONObject("cfg")?.let {
                val lkObj = it.optJSONObject("look")
                val lk = if (lkObj != null) {
                    LookConfig(
                        top = if (lkObj.has("top")) lkObj.getInt("top") else null,
                        bottom = if (lkObj.has("bottom")) lkObj.getInt("bottom") else null,
                        shoes = if (lkObj.has("shoes")) lkObj.getInt("shoes") else null,
                        hair = if (lkObj.has("hair")) lkObj.getInt("hair") else null,
                        head = if (lkObj.has("head")) lkObj.getInt("head") else null,
                        skin = if (lkObj.has("skin")) lkObj.getInt("skin") else null
                    )
                } else LookConfig()
                val nArr = it.optJSONArray("nades")
                val nades = if (nArr != null) {
                    (0 until minOf(nArr.length(), GameCatalog.MAX_NADES)).map { idx ->
                        nArr.getInt(idx).coerceIn(0, GameCatalog.GRENADES.lastIndex)
                    }
                } else listOf(1, 1, 1)
                val rawStartW = it.optInt("w0", 8)
                val safeStartW = if (rawStartW < 0) -1 else rawStartW.coerceIn(0, GameCatalog.WEAPON_STATS.lastIndex)
                val rawMeleeW = it.optInt("kn", 14)
                val safeMeleeW = if (rawMeleeW < 0) -1 else rawMeleeW.coerceIn(0, GameCatalog.WEAPON_STATS.lastIndex)
                val xwArr = it.optJSONArray("xw")
                val extraW = (0..2).map { idx ->
                    val raw = xwArr?.optInt(idx, -1) ?: -1
                    if (raw < 0) -1 else raw.coerceIn(0, GameCatalog.WEAPON_STATS.lastIndex)
                }
                GameCatalog.sanitizeLoadoutForLevel(
                    LoadoutConfig(
                        color = it.optInt("col", GameCatalog.CLOTH_COLORS[0]),
                        hatColor = it.optInt("hc", GameCatalog.SHOE_COLORS[0]),
                        startWeapon = safeStartW,
                        meleeWeapon = safeMeleeW,
                        thirdPerson = it.optBoolean("tp", false),
                        charIndex = it.optInt("ch", 0).coerceIn(0, GameCatalog.CHAR_MODELS.lastIndex),
                        look = lk,
                        dualPistol = it.optBoolean("dual", false),
                        nades = nades,
                        extraWeapons = extraW
                    ),
                    pf.level
                )
            } ?: GameCatalog.sanitizeLoadoutForLevel(LoadoutConfig(), pf.level)

            val m = root.optJSONObject("m")?.let {
                val tSz = it.optJSONArray("teamSizes")
                val sizes = if (tSz != null && tSz.length() == 3) {
                    listOf(tSz.getInt(0), tSz.getInt(1), tSz.getInt(2))
                } else listOf(it.optInt("TA", 2), it.optInt("TB", 2), it.optInt("TC", 2))
                val livesVal = it.optInt("LIVES", 1)
                MatchConfig(
                    mapIndex = it.optInt("sel", 0).coerceIn(0, GameCatalog.MAPS.lastIndex),
                    totalPlayers = it.optInt("N", 6).coerceIn(2, 12),
                    teamMode = it.optInt("MODE", 0),
                    lives = livesVal,
                    timeLimitSec = it.optInt("TLIM", 0),
                    botDifficulty = it.optInt("BOTDIF", 1).coerceIn(0, 3),
                    numTeams = it.optInt("NTEAMS", 2).coerceIn(2, 3),
                    teamSizes = sizes,
                    teamRule = it.optInt("TMODE", 0).coerceIn(0, 3),
                    flagsCount = it.optInt("FLAGS", 3),
                    myTeam = it.optInt("MYTEAM", 0),
                    zoneEnabled = it.optBoolean("ZONE", livesVal == 1),
                    customStartWeapons = it.optBoolean("CUSTOMW", livesVal != 1),
                    cargoSpawnEnabled = it.optBoolean("CARGO", true)
                )
            } ?: MatchConfig()

            LoadedAll(cid, pf, st, cfg, m)
        } catch (_: Exception) {
            LoadedAll(cid, ProfileState(), SettingsState(), LoadoutConfig(), MatchConfig())
        }
    }

    fun save(pf: ProfileState, st: SettingsState, cfg: LoadoutConfig, m: MatchConfig) {
        try {
            val root = JSONObject()
            root.put("pf", JSONObject().apply {
                put("name", pf.name); put("xp", pf.xp); put("lv", pf.level)
                put("g", pf.games); put("w", pf.wins); put("k", pf.kills)
            })
            root.put("st", JSONObject().apply {
                put("q", st.quality); put("sh", st.shadows); put("d", st.drawDist)
                put("vol", st.volume.toDouble()); put("soundOn", st.soundOn)
                put("sens", st.sens.toDouble()); put("aimSens", st.aimSens.toDouble())
                put("fov", st.fov.toDouble())
                put("bs", st.btnScale.toDouble()); put("bo", st.btnOpacity.toDouble())
                put("aa", st.aimAssist); put("drs", st.autoDrs); put("ht", st.hideTutorial)
                put("lfire", st.leftFireEnabled)
                put("hudLayout", JSONObject().apply {
                    st.hudLayout.forEach { (k, v) ->
                        put(k, JSONArray().apply {
                            put(v.dx.toDouble())
                            put(v.dy.toDouble())
                        })
                    }
                })
            })
            root.put("cfg", JSONObject().apply {
                put("col", cfg.color); put("hc", cfg.hatColor); put("w0", cfg.startWeapon)
                put("kn", cfg.meleeWeapon); put("tp", cfg.thirdPerson); put("ch", cfg.charIndex)
                put("dual", cfg.dualPistol)
                put("nades", JSONArray(cfg.nades))
                put("xw", JSONArray(cfg.extraWeapons))
                put("look", JSONObject().apply {
                    cfg.look.top?.let { put("top", it) }
                    cfg.look.bottom?.let { put("bottom", it) }
                    cfg.look.shoes?.let { put("shoes", it) }
                    cfg.look.hair?.let { put("hair", it) }
                    cfg.look.head?.let { put("head", it) }
                    cfg.look.skin?.let { put("skin", it) }
                })
            })
            root.put("m", JSONObject().apply {
                put("sel", m.mapIndex); put("N", m.totalPlayers); put("MODE", m.teamMode)
                put("LIVES", m.lives); put("TLIM", m.timeLimitSec); put("BOTDIF", m.botDifficulty)
                put("NTEAMS", m.numTeams); put("teamSizes", JSONArray(m.teamSizes))
                put("TMODE", m.teamRule); put("FLAGS", m.flagsCount); put("MYTEAM", m.myTeam)
                put("ZONE", m.zoneEnabled); put("CUSTOMW", m.customStartWeapons)
                put("CARGO", m.cargoSpawnEnabled)
            })
            prefs.edit().putString("state_json", root.toString()).apply()
        } catch (_: Exception) {
        }
    }
}
