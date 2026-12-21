package com.example

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import com.example.engine3d.AnimLibrary
import com.example.engine3d.GlbLoader
import com.example.engine3d.GlesRenderer
import com.example.game.AudioEngine
import com.example.game.GameSimulation
import com.example.game.PrefStorage
import com.example.lan.LanManager
import com.example.lan.LanStartPayload
import com.example.lan.LanUiState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class MainUiState(
    val screen: AppScreen = AppScreen.SPLASH,
    val splashProgress: Float = 0f,
    val splashStatus: String = "Préparation du lobby…",
    val splashReady: Boolean = false,
    val isPaused: Boolean = false,
    val profile: ProfileState = ProfileState(),
    val settings: SettingsState = SettingsState(),
    val loadout: LoadoutConfig = LoadoutConfig(),
    val matchCfg: MatchConfig = MatchConfig(),
    val hud: HudUiState = HudUiState(),
    val endResult: EndMatchResult? = null,
    val loadingOverlayVisible: Boolean = false,
    val loadingProgress: Float = 0f,
    val loadingText: String = "",
    val selectedCustTab: Int = 0, // 0=Tenue, 1=Arme, 2=Caméra
    val selectedSetTab: Int = 0,  // 0=Graphismes, 1=Audio, 2=Commandes
    val selectedWeaponCat: String = "Fusil",
    val showCreditsDialog: Boolean = false,
    val showTutorialDialog: Boolean = false,
    val updateInfo: AppUpdateInfo = AppUpdateInfo(
        status = UpdateCheckStatus.CHECKING,
        currentVersion = BuildConfig.VERSION_NAME,
        currentBuild = BuildConfig.VERSION_CODE
    ),
    val leavePausePrompt: MidMatchLeavePrompt = MidMatchLeavePrompt()
)

class GameViewModel(app: Application) : AndroidViewModel(app) {
    private val storage = PrefStorage(app)
    private val glbLoader = GlbLoader(app.assets)
    private val animLibrary = AnimLibrary(app.assets)
    val audio = AudioEngine(app)
    val renderer = GlesRenderer(app.assets, glbLoader, animLibrary)
    val simulation = GameSimulation(app.assets, glbLoader, audio, renderer)
    val lanManager = LanManager(app)

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()
    val lanState: StateFlow<LanUiState> = lanManager.state

    private var simLoopJob: Job? = null
    private val clientId: String
    @Volatile private var pendingInstallApkFile: File? = null

    init {
        val loaded = storage.load()
        clientId = loaded.clientId
        val safeInitLoadout = GameCatalog.sanitizeLoadoutForLevel(loaded.loadout, loaded.profile.level)
        audio.masterVolume = loaded.settings.volume
        audio.soundEnabled = loaded.settings.soundOn
        simulation.loadout = safeInitLoadout
        simulation.settings = loaded.settings
        simulation.matchCfg = loaded.matchCfg
        simulation.profile = loaded.profile
        simulation.thirdPersonCam = safeInitLoadout.thirdPerson

        _uiState.update {
            it.copy(
                profile = loaded.profile,
                settings = loaded.settings,
                loadout = safeInitLoadout,
                matchCfg = loaded.matchCfg,
                selectedWeaponCat = GameCatalog.WEAPON_STATS.getOrNull(safeInitLoadout.startWeapon)?.cat ?: "Fusil"
            )
        }

        lanManager.bindLocalIdentity(clientId, loaded.profile, safeInitLoadout)
        renderer.snapshotProvider = { simulation.buildRenderSnapshot() }
        renderer.onRequestAssetPreload = { path ->
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { glbLoader.load(path) }
            }
        }
        simulation.onLanSendPacket = { msg, reliable ->
            lanManager.sendPacket(msg, reliable)
        }

        simulation.onMatchEnded = { res ->
            viewModelScope.launch {
                lanManager.inMatch = false
                val pf = simulation.profile
                val safeLoadout = GameCatalog.sanitizeLoadoutForLevel(_uiState.value.loadout, pf.level)
                simulation.loadout = safeLoadout
                _uiState.update {
                    it.copy(
                        screen = AppScreen.RESULTS,
                        profile = pf,
                        loadout = safeLoadout,
                        endResult = res,
                        isPaused = false,
                        leavePausePrompt = MidMatchLeavePrompt()
                    )
                }
                persist()
            }
        }

        simulation.onLeavePausePromptChanged = { prompt ->
            viewModelScope.launch {
                _uiState.update { cur ->
                    if (prompt.active && cur.screen != AppScreen.RESULTS) {
                        cur.copy(
                            leavePausePrompt = prompt,
                            screen = AppScreen.IN_GAME,
                            isPaused = false
                        )
                    } else {
                        cur.copy(leavePausePrompt = prompt)
                    }
                }
            }
        }

        lanManager.onMatchStartedByHost = { payload ->
            viewModelScope.launch {
                launchLanMatchWithPayload(payload)
            }
        }

        lanManager.onNetworkPacket = { senderSlot, msg ->
            simulation.handleLanNetworkPacket(senderSlot, msg)
        }

        lanManager.onConnectionLostInMatch = { _ ->
            viewModelScope.launch {
                if (!simulation.isEnding && simulation.isRunning) {
                    simulation.triggerHostDisconnectedPause()
                }
            }
        }

        runSplashPreload()
        checkForUpdates()
        startSimulationTicker()
    }

    private fun runSplashPreload() {
        audio.scheduleTtsInit(delayMs = 1800L)
        viewModelScope.launch(Dispatchers.IO) {
            val st = _uiState.value
            val startWeaponFile = GameCatalog.WEAPON_MODELS[st.loadout.startWeapon]?.file
            val preloadPaths = buildList {
                add(GameCatalog.CHAR_MODELS[st.loadout.charIndex].assetPath)
                if (!startWeaponFile.isNullOrBlank()) add(startWeaponFile)
                add("models/props/chest.glb")
                add("models/props/jetpack.glb")
                add("models/vehicles/parachute.glb")
                add("models/vehicles/cargo.glb")
            }
            val totalSteps = preloadPaths.size + 2
            var done = 0
            // Parse animation JSONs and preload SoundPool SFX off the main thread
            launch {
                runCatching { audio.preloadEssential() }
            }
            runCatching { animLibrary.preloadAll() }
            done++
            _uiState.update { it.copy(splashProgress = (done.toFloat() / totalSteps).coerceIn(0.1f, 0.9f)) }
            preloadPaths.forEach { p ->
                runCatching { glbLoader.load(p) }
                done++
                val frac = (done.toFloat() / totalSteps).coerceIn(0.2f, 0.98f)
                _uiState.update { it.copy(splashProgress = frac) }
            }
            _uiState.update {
                it.copy(
                    splashProgress = 1f,
                    splashStatus = "Prêt au combat",
                    splashReady = true
                )
            }
        }
    }

    private fun startSimulationTicker() {
        simLoopJob?.cancel()
        simLoopJob = viewModelScope.launch(Dispatchers.Default) {
            var lastNs = System.nanoTime()
            var uiAccum = 0f
            while (isActive) {
                val now = System.nanoTime()
                val dt = ((now - lastNs) / 1e9f).coerceIn(0.001f, 0.05f)
                lastNs = now

                simulation.stepFrame(dt)
                uiAccum += dt
                if (uiAccum >= 0.032f && simulation.isRunning && !simulation.isPaused) {
                    uiAccum = 0f
                    val hud = simulation.buildHudState()
                    _uiState.update { it.copy(hud = hud) }
                }
                delay(14)
            }
        }
    }

    fun dismissSplash() {
        if (!_uiState.value.splashReady) return
        audio.play("click", 0.6f)
        _uiState.update { it.copy(screen = AppScreen.LOBBY) }
    }

    fun navigateTo(screen: AppScreen) {
        audio.play("click", 0.5f)
        if (screen == AppScreen.CUSTOMIZER || screen == AppScreen.LAN) {
            simulation.isRunning = false
            simulation.isPaused = false
            simulation.isLobbyPreview = true
        } else if (screen == AppScreen.LOBBY || screen == AppScreen.SETTINGS) {
            if (!simulation.isRunning) {
                simulation.isLobbyPreview = true
            }
        }
        simulation.lobbyOffsetRight = if (screen == AppScreen.CUSTOMIZER || screen == AppScreen.LAN) 0.24f else 0f
        if (screen != AppScreen.LAN) {
            simulation.lobbyOrbitZoom = 3.8f
        }
        if (screen == AppScreen.LAN) {
            val st = _uiState.value
            lanManager.bindLocalIdentity(clientId, st.profile, st.loadout)
            lanManager.setMenu(clientId)
        }
        _uiState.update { it.copy(screen = screen) }
    }

    fun updateLobbyShowcaseView(offsetRight: Float, orbitZoom: Float) {
        simulation.lobbyOffsetRight = offsetRight
        simulation.lobbyOrbitZoom = orbitZoom.coerceIn(2.6f, 6.2f)
    }

    fun handleBackPressed(): Boolean {
        val st = _uiState.value
        return when (st.screen) {
            AppScreen.CUSTOMIZER, AppScreen.SETTINGS, AppScreen.MODES -> {
                navigateTo(if (st.isPaused) AppScreen.LOBBY else AppScreen.LOBBY)
                true
            }
            AppScreen.LAN -> {
                if (lanState.value.role != "menu") {
                    lanManager.setMenu(clientId)
                } else {
                    lanManager.stopAll(sendLeave = true)
                    navigateTo(AppScreen.MODES)
                }
                true
            }
            AppScreen.IN_GAME -> {
                togglePause()
                true
            }
            AppScreen.RESULTS -> {
                returnToLobbyFromMatch()
                true
            }
            else -> false
        }
    }

    fun renameProfile(newName: String) {
        val cleaned = newName.trim().take(16).ifBlank { "Joueur" }
        _uiState.update { it.copy(profile = it.profile.copy(name = cleaned)) }
        simulation.profile = _uiState.value.profile
        lanManager.updateLocalMemberCustomization(_uiState.value.profile, _uiState.value.loadout)
        persist()
    }

    fun updateSettings(transform: (SettingsState) -> SettingsState) {
        val next = transform(_uiState.value.settings)
        audio.masterVolume = next.volume
        audio.soundEnabled = next.soundOn
        audio.refreshVolumes()
        simulation.settings = next
        _uiState.update { it.copy(settings = next) }
        persist()
    }

    fun updateLoadout(transform: (LoadoutConfig) -> LoadoutConfig) {
        val raw = transform(_uiState.value.loadout)
        val next = GameCatalog.sanitizeLoadoutForLevel(raw, _uiState.value.profile.level)
        simulation.loadout = next
        simulation.thirdPersonCam = next.thirdPerson
        _uiState.update { it.copy(loadout = next) }
        lanManager.updateLocalMemberCustomization(_uiState.value.profile, next)
        persist()
    }

    fun randomizeLook() {
        fun <T> pick(list: List<T>): T = list[(Math.random() * list.size).toInt().coerceIn(0, list.lastIndex)]
        val randLook = LookConfig(
            top = if (Math.random() < 0.85) pick(GameCatalog.CLOTH_COLORS) else null,
            bottom = if (Math.random() < 0.6) pick(GameCatalog.CLOTH_COLORS) else null,
            shoes = if (Math.random() < 0.45) pick(GameCatalog.SHOE_COLORS) else null,
            hair = if (Math.random() < 0.65) pick(GameCatalog.HAIR_COLORS) else null,
            head = if (Math.random() < 0.4) pick(GameCatalog.CLOTH_COLORS) else null,
            skin = if (Math.random() < 0.65) pick(GameCatalog.SKIN_COLORS) else null
        )
        val ch = (Math.random() * GameCatalog.CHAR_MODELS.size).toInt().coerceIn(0, GameCatalog.CHAR_MODELS.lastIndex)
        updateLoadout { it.copy(charIndex = ch, look = randLook, color = randLook.top ?: it.color) }
        audio.play("click", 0.55f)
    }

    fun resetLook() {
        updateLoadout { it.copy(look = LookConfig(), color = GameCatalog.CLOTH_COLORS[0]) }
        audio.play("click", 0.55f)
    }

    fun updateMatchConfig(transform: (MatchConfig) -> MatchConfig) {
        val next = transform(_uiState.value.matchCfg)
        simulation.matchCfg = next
        _uiState.update { it.copy(matchCfg = next) }
        persist()
    }

    fun setCustTab(tab: Int) {
        audio.play("click", 0.45f)
        _uiState.update { it.copy(selectedCustTab = tab) }
    }

    fun setSetTab(tab: Int) {
        audio.play("click", 0.45f)
        _uiState.update { it.copy(selectedSetTab = tab) }
    }

    fun setWeaponCategory(cat: String) {
        audio.play("click", 0.45f)
        _uiState.update { it.copy(selectedWeaponCat = cat) }
    }

    fun setShowCredits(show: Boolean) {
        _uiState.update { it.copy(showCreditsDialog = show) }
    }

    fun onPlayOrResumeClicked() {
        val st = _uiState.value
        if (simulation.isRunning && st.isPaused) {
            togglePause()
            return
        }
        if (!st.settings.hideTutorial) {
            _uiState.update { it.copy(showTutorialDialog = true) }
            return
        }
        lanManager.stopAll(sendLeave = true)
        simulation.isLanMatch = false
        launchMatchWithCfg(st.matchCfg)
    }

    fun confirmTutorialAndPlay(dontShowAgain: Boolean) {
        if (dontShowAgain) {
            updateSettings { it.copy(hideTutorial = true) }
        }
        _uiState.update { it.copy(showTutorialDialog = false) }
        lanManager.stopAll(sendLeave = true)
        simulation.isLanMatch = false
        launchMatchWithCfg(_uiState.value.matchCfg)
    }

    fun dismissTutorial() {
        _uiState.update { it.copy(showTutorialDialog = false) }
    }

    private fun isInternetConnected(): Boolean {
        val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
    }

    private fun withAntiCacheQuery(url: String): String {
        val sep = if (url.contains('?')) '&' else '?'
        return "$url${sep}t=${System.currentTimeMillis()}"
    }

    private fun fetchJsonNoStore(endpoint: String, acceptHeader: String, timeoutMs: Int = 3500): JSONObject? {
        var targetUrl = withAntiCacheQuery(endpoint)
        var activeConn: HttpURLConnection? = null
        var redirects = 0
        while (redirects < 5) {
            val conn = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                useCaches = false
                instanceFollowRedirects = false
                setRequestProperty("Accept", acceptHeader)
                setRequestProperty("Cache-Control", "no-store, no-cache, max-age=0")
                setRequestProperty("Pragma", "no-cache")
                setRequestProperty("User-Agent", "AreneRoyale/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) return null
                targetUrl = loc
                redirects++
            } else {
                activeConn = conn
                break
            }
        }
        val conn = activeConn ?: return null
        return try {
            if (conn.responseCode !in 200..299) null
            else {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val trimmed = body.trim()
                if (trimmed.startsWith("[")) {
                    val arr = JSONArray(trimmed)
                    (0 until arr.length())
                        .asSequence()
                        .mapNotNull { arr.optJSONObject(it) }
                        .firstOrNull { !it.optBoolean("draft", false) }
                } else {
                    JSONObject(trimmed)
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun parseIsoUtcMs(iso: String): Long {
        if (iso.isBlank()) return 0L
        val cleaned = iso.trim().replace(Regex("""\.\d+Z$"""), "Z")
        return runCatching {
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }.parse(cleaned)?.time ?: 0L
        }.getOrDefault(0L)
    }

    private data class RemoteUpdateCandidate(
        val version: String,
        val build: Int,
        val sha: String,
        val updatedAtMs: Long,
        val apkUrl: String,
        val apkName: String,
        val releasePageUrl: String
    )

    private fun parseVersionJsonObject(json: JSONObject): RemoteUpdateCandidate? {
        val ver = listOf(
            json.optString("version", ""),
            json.optString("versionName", ""),
            json.optString("latestVersion", "")
        ).firstOrNull { it.isNotBlank() }?.trim()?.removePrefix("v")?.removePrefix("V").orEmpty()
        val build = when {
            json.has("build") -> json.optInt("build", 0)
            json.has("versionCode") -> json.optInt("versionCode", 0)
            json.has("buildNumber") -> json.optInt("buildNumber", 0)
            else -> 0
        }
        val sha = json.optString("sha", "").trim()
        val updatedAtMs = parseIsoUtcMs(json.optString("updatedAt", ""))
        if (ver.isBlank() && build <= 0 && sha.isBlank()) return null

        val preferAndroid14 = Build.VERSION.SDK_INT >= 34
        val compatUrl = json.optString("apkUrlCompat", "").trim()
        val mainUrl = listOf(
            json.optString("apkUrl", ""),
            json.optString("downloadUrl", ""),
            json.optString("url", "")
        ).firstOrNull { it.isNotBlank() }.orEmpty()
        val defaultMainUrl = "https://github.com/${BuildConfig.GITHUB_REPO}/releases/download/latest/AreneRoyale-Android14-arm64.apk"
        val defaultCompatUrl = "https://github.com/${BuildConfig.GITHUB_REPO}/releases/download/latest/AreneRoyale-Universal-32bit-Compat.apk"
        val chosenUrl = when {
            !preferAndroid14 && compatUrl.isNotBlank() -> compatUrl
            mainUrl.isNotBlank() -> mainUrl
            compatUrl.isNotBlank() -> compatUrl
            !preferAndroid14 -> defaultCompatUrl
            else -> defaultMainUrl
        }
        val chosenName = when {
            chosenUrl.endsWith(".apk", ignoreCase = true) -> chosenUrl.substringAfterLast('/')
            ver.isNotBlank() -> "AreneRoyale-v$ver.apk"
            else -> "AreneRoyale-update.apk"
        }
        val releaseUrl = json.optString("releaseUrl", "")
            .ifBlank { "https://github.com/${BuildConfig.GITHUB_REPO}/releases/tag/latest" }
        return RemoteUpdateCandidate(
            version = ver,
            build = build,
            sha = sha,
            updatedAtMs = updatedAtMs,
            apkUrl = chosenUrl,
            apkName = chosenName,
            releasePageUrl = releaseUrl
        )
    }

    private fun fetchVersionJsonEndpoint(endpoint: String, timeoutMs: Int): RemoteUpdateCandidate? {
        val json = runCatching { fetchJsonNoStore(endpoint, "application/json", timeoutMs) }.getOrNull() ?: return null
        return parseVersionJsonObject(json)
    }

    private fun fetchGitHubReleaseCandidate(timeoutMs: Int): RemoteUpdateCandidate? {
        val json = runCatching {
            fetchJsonNoStore("https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases/latest", "application/vnd.github+json", timeoutMs)
                ?: fetchJsonNoStore("https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases?per_page=5", "application/vnd.github+json", timeoutMs)
        }.getOrNull() ?: return null

        val rawTag = json.optString("tag_name", "").trim()
        val title = json.optString("name", "")
        val notes = json.optString("body", "")
        val dottedVerRegex = Regex("""\bv?(\d+(?:\.\d+)+)\b""", RegexOption.IGNORE_CASE)
        val singleVRegex = Regex("""\bv(\d+)\b""", RegexOption.IGNORE_CASE)
        val parsedVer = listOf(rawTag, title, notes)
            .firstNotNullOfOrNull { txt ->
                dottedVerRegex.find(txt)?.groupValues?.getOrNull(1)
                    ?: singleVRegex.find(txt)?.groupValues?.getOrNull(1)
            }
            .orEmpty()
        val buildMatch = Regex("""build[:\s#]*(\d+)""", RegexOption.IGNORE_CASE)
            .find("$title $notes")
            ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val shaMatch = Regex("""\(([0-9a-f]{7,40})\)""", RegexOption.IGNORE_CASE)
            .find(notes)
            ?.groupValues?.getOrNull(1)
            .orEmpty()
            .ifBlank {
                json.optString("target_commitish", "").trim().takeIf { it.matches(Regex("[0-9a-fA-F]{7,40}")) }.orEmpty()
            }
        var updatedMs = parseIsoUtcMs(json.optString("published_at", ""))

        val assets = json.optJSONArray("assets")
        var matchedUrl = ""
        var matchedName = ""
        var matchedUpdatedMs = 0L
        var fallbackUrl = ""
        var fallbackName = ""
        var fallbackUpdatedMs = 0L
        var versionJsonAssetUrl = ""
        val preferAndroid14 = Build.VERSION.SDK_INT >= 34
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val obj = assets.optJSONObject(i) ?: continue
                val name = obj.optString("name", "")
                val dl = obj.optString("browser_download_url", "")
                if (name.equals("version.json", ignoreCase = true) && dl.isNotBlank()) {
                    versionJsonAssetUrl = dl
                    continue
                }
                if (!name.endsWith(".apk", ignoreCase = true) || dl.isBlank()) continue
                val aUpdated = parseIsoUtcMs(obj.optString("updated_at", ""))
                if (fallbackUrl.isBlank()) {
                    fallbackUrl = dl
                    fallbackName = name
                    fallbackUpdatedMs = aUpdated
                }
                val isCompat = name.contains("Compat", ignoreCase = true)
                val isModern = name.contains("Android14", ignoreCase = true)
                if ((preferAndroid14 && isModern) || (!preferAndroid14 && isCompat)) {
                    matchedUrl = dl
                    matchedName = name
                    matchedUpdatedMs = aUpdated
                }
            }
        }
        val bestAssetUpdated = if (matchedUpdatedMs > 0L) matchedUpdatedMs else fallbackUpdatedMs
        if (bestAssetUpdated > updatedMs) updatedMs = bestAssetUpdated

        val assetVerInfo = if (versionJsonAssetUrl.isNotBlank()) {
            runCatching { fetchJsonNoStore(versionJsonAssetUrl, "application/json", timeoutMs) }
                .getOrNull()?.let { parseVersionJsonObject(it) }
        } else null

        val finalVer = assetVerInfo?.version?.takeIf { it.isNotBlank() } ?: parsedVer
        val finalBuild = maxOf(assetVerInfo?.build ?: 0, buildMatch)
        val finalSha = assetVerInfo?.sha?.takeIf { it.isNotBlank() } ?: shaMatch
        val finalUpdated = maxOf(assetVerInfo?.updatedAtMs ?: 0L, updatedMs)

        return RemoteUpdateCandidate(
            version = finalVer,
            build = finalBuild,
            sha = finalSha,
            updatedAtMs = finalUpdated,
            apkUrl = matchedUrl.ifBlank { fallbackUrl }.ifBlank { assetVerInfo?.apkUrl.orEmpty() },
            apkName = matchedName.ifBlank { fallbackName }.ifBlank { assetVerInfo?.apkName.orEmpty() },
            releasePageUrl = json.optString("html_url", "").ifBlank { assetVerInfo?.releasePageUrl.orEmpty() }
        )
    }

    fun checkForUpdates() = checkForUpdates(3000L)

    fun checkForUpdates(timeoutMs: Long) {
        val localVer = BuildConfig.VERSION_NAME
        val localBuild = BuildConfig.VERSION_CODE
        val localSha = BuildConfig.GIT_SHA
        val localBuildTimeMs = BuildConfig.BUILD_TIME_MS
        _uiState.update {
            it.copy(
                updateInfo = it.updateInfo.copy(
                    status = UpdateCheckStatus.CHECKING,
                    currentVersion = localVer,
                    currentBuild = localBuild,
                    error = null
                )
            )
        }

        if (!isInternetConnected()) {
            _uiState.update {
                it.copy(
                    updateInfo = AppUpdateInfo(
                        status = UpdateCheckStatus.OFFLINE,
                        checked = true,
                        available = false,
                        currentVersion = localVer,
                        currentBuild = localBuild
                    )
                )
            }
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            val rawMainUrl = "https://raw.githubusercontent.com/${BuildConfig.GITHUB_REPO}/main/version.json"
            val releaseJsonUrl = "https://github.com/${BuildConfig.GITHUB_REPO}/releases/latest/download/version.json"
            val perCallTimeout = (timeoutMs - 250L).coerceIn(1200L, 4000L).toInt()
            val resolved = withTimeoutOrNull(timeoutMs) {
                coroutineScope {
                    val startMs = System.currentTimeMillis()
                    val rawMainDef = async {
                        withTimeoutOrNull(perCallTimeout.toLong()) {
                            fetchVersionJsonEndpoint(rawMainUrl, perCallTimeout)
                        }
                    }
                    val releaseJsonDef = async {
                        withTimeoutOrNull(perCallTimeout.toLong()) {
                            fetchVersionJsonEndpoint(releaseJsonUrl, perCallTimeout)
                        }
                    }
                    val rawMain = rawMainDef.await()
                    val releaseJson = releaseJsonDef.await()
                    var fallbackRelease: RemoteUpdateCandidate? = null
                    if (rawMain == null && releaseJson == null) {
                        val elapsed = System.currentTimeMillis() - startMs
                        val rem = (timeoutMs - elapsed - 150L).toInt()
                        if (rem >= 900) {
                            fallbackRelease = withTimeoutOrNull(rem.toLong()) {
                                fetchGitHubReleaseCandidate(rem)
                            }
                        }
                    }

                    val candidates = listOfNotNull(rawMain, releaseJson, fallbackRelease)
                    if (candidates.isEmpty()) {
                        return@coroutineScope AppUpdateInfo(
                            status = UpdateCheckStatus.OFFLINE,
                            checked = true,
                            available = false,
                            currentVersion = localVer,
                            currentBuild = localBuild
                        )
                    }

                    val primary = candidates.maxWithOrNull { a, b ->
                        val vc = compareVersions(a.version.ifBlank { "0" }, b.version.ifBlank { "0" })
                        if (vc != 0) vc
                        else if (a.build != b.build) a.build.compareTo(b.build)
                        else a.updatedAtMs.compareTo(b.updatedAtMs)
                    }!!

                    val bestVer = primary.version.ifBlank { localVer }
                    val bestBuild = candidates.maxOf { it.build }
                    val bestSha = primary.sha.ifBlank { candidates.firstNotNullOfOrNull { c -> c.sha.takeIf { it.isNotBlank() } }.orEmpty() }
                    val bestUpdatedAtMs = candidates.maxOf { it.updatedAtMs }

                    val verCmp = compareVersions(bestVer, localVer)
                    val verIsNewer = verCmp > 0
                    val notOlderVersion = verCmp >= 0
                    val notOlderBuild = bestBuild <= 0 || bestBuild >= localBuild
                    val buildIsNewer = notOlderVersion && bestBuild > localBuild
                    val shaDiffers = notOlderVersion && notOlderBuild &&
                        bestSha.length >= 7 && localSha.length >= 7 &&
                        !bestSha.take(7).equals(localSha.take(7), ignoreCase = true)
                    val builtAfterLocal = notOlderVersion && notOlderBuild &&
                        (localSha.isBlank() || bestSha.isBlank()) &&
                        bestUpdatedAtMs > 0L && localBuildTimeMs > 0L &&
                        bestUpdatedAtMs > localBuildTimeMs + 180_000L
                    val isUpdate = verIsNewer || buildIsNewer || shaDiffers || builtAfterLocal

                    if (!isUpdate) {
                        AppUpdateInfo(
                            status = UpdateCheckStatus.UP_TO_DATE,
                            checked = true,
                            available = false,
                            currentVersion = localVer,
                            currentBuild = localBuild,
                            latestVersion = bestVer,
                            latestBuild = bestBuild
                        )
                    } else {
                        val apkUrl = primary.apkUrl.takeIf { it.isNotBlank() }
                            ?: candidates.firstNotNullOfOrNull { it.apkUrl.takeIf { u -> u.isNotBlank() } }.orEmpty()
                        val apkName = primary.apkName.takeIf { it.isNotBlank() }
                            ?: candidates.firstNotNullOfOrNull { it.apkName.takeIf { n -> n.isNotBlank() } }
                            ?: "AreneRoyale-v$bestVer.apk"
                        val pageUrl = primary.releasePageUrl.takeIf { it.isNotBlank() }
                            ?: candidates.firstNotNullOfOrNull { it.releasePageUrl.takeIf { p -> p.isNotBlank() } }
                            ?: "https://github.com/${BuildConfig.GITHUB_REPO}/releases/latest"
                        AppUpdateInfo(
                            status = UpdateCheckStatus.UPDATE_AVAILABLE,
                            checked = true,
                            available = true,
                            currentVersion = localVer,
                            currentBuild = localBuild,
                            latestVersion = bestVer,
                            latestBuild = bestBuild,
                            downloadUrl = apkUrl,
                            releasePageUrl = pageUrl,
                            apkFileName = apkName
                        )
                    }
                }
            } ?: AppUpdateInfo(
                status = UpdateCheckStatus.OFFLINE,
                checked = true,
                available = false,
                currentVersion = localVer,
                currentBuild = localBuild
            )

            _uiState.update { it.copy(updateInfo = resolved) }
        }
    }

    fun downloadAndInstallUpdate(context: Context) {
        val cur = _uiState.value.updateInfo
        if (!cur.available || cur.downloading) return
        if (cur.downloadUrl.isBlank()) {
            val page = cur.releasePageUrl.ifBlank { "https://github.com/${BuildConfig.GITHUB_REPO}/releases/latest" }
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(page)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure {
                _uiState.update { st ->
                    st.copy(updateInfo = st.updateInfo.copy(error = "Impossible d'ouvrir la page de mise à jour"))
                }
            }
            return
        }

        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val baseName = cur.apkFileName.ifBlank { "AreneRoyale-update.apk" }
        val stem = baseName.substringBeforeLast('.', baseName)
        val ext = baseName.substringAfterLast('.', "apk")
        val buildTag = if (cur.latestBuild > 0) "-b${cur.latestBuild}" else "-v${cur.latestVersion.ifBlank { "new" }}"
        val fileName = "$stem$buildTag.$ext"
        val outFile = File(dir, fileName)

        // If user just returned from Unknown Sources settings and the APK is already cached, install directly
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            cur.error != null &&
            outFile.exists() &&
            outFile.length() > 100_000L &&
            context.packageManager.canRequestPackageInstalls()
        ) {
            launchApkInstaller(context, outFile)
            return
        }

        // Purge older cached APK files before downloading fresh build
        dir.listFiles()?.forEach { f ->
            if (f.name != fileName) runCatching { f.delete() }
        }

        _uiState.update { it.copy(updateInfo = cur.copy(downloading = true, downloadProgress = 0.02f, error = null)) }
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                var targetUrl = cur.downloadUrl
                var conn: HttpURLConnection? = null
                var redirects = 0
                while (redirects < 5) {
                    val c = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 10000
                        readTimeout = 20000
                        useCaches = false
                        instanceFollowRedirects = false
                        setRequestProperty("Cache-Control", "no-store, no-cache, max-age=0")
                        setRequestProperty("Pragma", "no-cache")
                        setRequestProperty("User-Agent", "AreneRoyale/${BuildConfig.VERSION_NAME}")
                    }
                    val code = c.responseCode
                    if (code in 300..399) {
                        val loc = c.getHeaderField("Location")
                        c.disconnect()
                        if (loc.isNullOrBlank()) error("Redirection invalide")
                        targetUrl = loc
                        redirects++
                    } else {
                        conn = c
                        break
                    }
                }
                val activeConn = conn ?: error("Impossible de contacter le serveur")
                try {
                    if (activeConn.responseCode !in 200..299) error("Erreur HTTP ${activeConn.responseCode}")
                    val total = activeConn.contentLengthLong.coerceAtLeast(1L)
                    activeConn.inputStream.use { input ->
                        outFile.outputStream().use { output ->
                            val buf = ByteArray(16 * 1024)
                            var copied = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                output.write(buf, 0, n)
                                copied += n
                                val frac = (copied.toFloat() / total.toFloat()).coerceIn(0.02f, 0.99f)
                                _uiState.update { st ->
                                    st.copy(updateInfo = st.updateInfo.copy(downloadProgress = frac))
                                }
                            }
                        }
                    }
                    if (!isValidApkZip(outFile)) {
                        runCatching { outFile.delete() }
                        error("APK invalide")
                    }
                    outFile
                } finally {
                    activeConn.disconnect()
                }
            }

            result.onSuccess { apkFile ->
                _uiState.update {
                    it.copy(updateInfo = it.updateInfo.copy(downloading = false, downloadProgress = 1f, error = null))
                }
                withContext(Dispatchers.Main) {
                    launchApkInstaller(context, apkFile)
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        updateInfo = it.updateInfo.copy(
                            downloading = false,
                            downloadProgress = 0f,
                            error = if (err.message == "APK invalide") "Fichier APK invalide, réessayez" else "Échec du téléchargement"
                        )
                    )
                }
            }
        }
    }

    private fun isValidApkZip(file: File): Boolean {
        if (!file.exists() || file.length() < 1_000_000L) return false
        return runCatching {
            file.inputStream().use { inp ->
                val hdr = ByteArray(4)
                inp.read(hdr) == 4 &&
                    hdr[0] == 0x50.toByte() &&
                    hdr[1] == 0x4B.toByte() &&
                    hdr[2] == 0x03.toByte() &&
                    hdr[3] == 0x04.toByte()
            }
        }.getOrDefault(false)
    }

    fun resumePendingApkInstallIfAuthorized(context: Context) {
        val pending = pendingInstallApkFile ?: return
        if (!pending.exists()) {
            pendingInstallApkFile = null
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()) {
            pendingInstallApkFile = null
            launchApkInstaller(context, pending)
        }
    }

    private fun launchApkInstaller(context: Context, apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            pendingInstallApkFile = apkFile
            _uiState.update { st ->
                st.copy(updateInfo = st.updateInfo.copy(error = "Autorisez les sources inconnues pour continuer"))
            }
            runCatching {
                val settingsIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(settingsIntent)
            }
            return
        }
        pendingInstallApkFile = null
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            _uiState.update { st ->
                st.copy(updateInfo = st.updateInfo.copy(error = null))
            }
        }.onFailure {
            _uiState.update { st ->
                st.copy(updateInfo = st.updateInfo.copy(error = "Installation refusée par Android"))
            }
        }
    }

    private fun compareVersions(a: String, b: String): Int {
        val aParts = a.split(".", "-", "_").mapNotNull { it.filter(Char::isDigit).toIntOrNull() }
        val bParts = b.split(".", "-", "_").mapNotNull { it.filter(Char::isDigit).toIntOrNull() }
        if (aParts.isEmpty() && bParts.isEmpty()) return 0
        val maxLen = maxOf(aParts.size, bParts.size)
        for (i in 0 until maxLen) {
            val av = aParts.getOrElse(i) { 0 }
            val bv = bParts.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        return 0
    }

    private fun launchMatchWithCfg(cfg: MatchConfig) {
        val st = _uiState.value
        val safeLoadout = GameCatalog.sanitizeLoadoutForLevel(st.loadout, st.profile.level)
        _uiState.update {
            it.copy(
                loadout = safeLoadout,
                loadingOverlayVisible = true,
                loadingProgress = 0.05f,
                loadingText = "Préparation de la partie…"
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            simulation.startMatch(cfg, safeLoadout, st.settings, st.profile) { prog, msg ->
                _uiState.update { it.copy(loadingProgress = prog, loadingText = msg) }
            }
            val ready = renderer.loadedMapModel != null && simulation.world != null && simulation.getLocalPlayer() != null && simulation.isRunning
            val hud = simulation.buildHudState()
            _uiState.update {
                it.copy(
                    screen = AppScreen.IN_GAME,
                    loadingOverlayVisible = !ready,
                    isPaused = false,
                    hud = hud
                )
            }
        }
    }

    private fun launchLanMatchWithPayload(payload: LanStartPayload) {
        val st = _uiState.value
        val me = payload.humans.firstOrNull { it.clientId == payload.localClientId }
        val effectiveLoadout = if (me != null) {
            GameCatalog.sanitizeLoadoutForLevel(
                st.loadout.copy(
                    color = me.color,
                    startWeapon = me.startWeapon,
                    meleeWeapon = me.meleeWeapon,
                    charIndex = me.charIndex,
                    look = me.look,
                    dualPistol = me.dualPistol,
                    nades = me.nades,
                    extraWeapons = me.extraWeapons
                ),
                st.profile.level
            )
        } else {
            GameCatalog.sanitizeLoadoutForLevel(st.loadout, st.profile.level)
        }
        _uiState.update {
            it.copy(
                loadout = effectiveLoadout,
                matchCfg = payload.matchCfg,
                loadingOverlayVisible = true,
                loadingProgress = 0.05f,
                loadingText = "Synchronisation de la partie LAN…"
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            simulation.startLanMatch(payload, st.settings, st.profile) { prog, msg ->
                _uiState.update { it.copy(loadingProgress = prog, loadingText = msg) }
            }
            val ready = renderer.loadedMapModel != null && simulation.world != null && simulation.getLocalPlayer() != null && simulation.isRunning
            val hud = simulation.buildHudState()
            _uiState.update {
                it.copy(
                    screen = AppScreen.IN_GAME,
                    loadingOverlayVisible = !ready,
                    isPaused = false,
                    hud = hud
                )
            }
        }
    }

    fun startLanHost() {
        val st = _uiState.value
        lanManager.startHosting(clientId, st.profile, st.loadout, st.matchCfg)
    }

    fun startLanClientBrowse() {
        val st = _uiState.value
        lanManager.startClientBrowse(clientId, st.profile, st.loadout)
    }

    fun connectLanCode(code: String) {
        val st = _uiState.value
        lanManager.bindLocalIdentity(clientId, st.profile, st.loadout)
        lanManager.connectWithCodeOrIp(code)
    }

    fun refreshLan() {
        lanManager.refreshDiscoveryAndReconnect()
    }

    fun updateLanHostConfig(transform: (MatchConfig) -> MatchConfig) {
        lanManager.updateHostConfig(transform)
    }

    fun setLanSoloNoBots(noBots: Boolean) {
        lanManager.setSoloNoBots(noBots)
    }

    fun toggleLanReady() {
        lanManager.toggleLocalReady()
    }

    fun setLanMemberTeam(targetClientId: String, team: Int) {
        lanManager.setMemberTeam(targetClientId, team)
    }

    fun launchLanMatch() {
        lanManager.launchHostedMatch()
    }

    fun proposeOrVoteLanRematch(accept: Boolean) {
        lanManager.proposeOrVoteRematch(accept)
    }

    fun forceLaunchLanRematch() {
        lanManager.forceLaunchRematch()
    }

    fun confirmLeavePauseContinue(forceResume: Boolean = false) {
        val wasHostLost = _uiState.value.leavePausePrompt.isHostDisconnected
        simulation.confirmContinueAfterPlayerLeave(forceResume)
        if (wasHostLost) {
            lanManager.stopAll(sendLeave = false)
        }
    }

    fun togglePause() {
        if (!simulation.isRunning) return
        if (_uiState.value.leavePausePrompt.active) return
        val nextPause = !simulation.isPaused
        simulation.isPaused = nextPause
        val latestHud = if (nextPause) simulation.buildHudState() else _uiState.value.hud
        _uiState.update {
            it.copy(
                isPaused = nextPause,
                screen = if (nextPause) AppScreen.LOBBY else AppScreen.IN_GAME,
                hud = latestHud
            )
        }
    }

    fun returnToLobbyFromMatch() {
        simulation.isRunning = false
        simulation.isPaused = false
        simulation.isLobbyPreview = true
        simulation.lobbyOffsetRight = 0f
        simulation.lobbyOrbitZoom = 3.8f
        simulation.isLanMatch = false
        simulation.isLanHost = false
        audio.setJetLoop(false)
        audio.setPlaneLoop(false)
        audio.stopAmbient()
        lanManager.stopAll(sendLeave = true)
        _uiState.update {
            it.copy(
                screen = AppScreen.LOBBY,
                isPaused = false,
                endResult = null,
                leavePausePrompt = MidMatchLeavePrompt()
            )
        }
    }

    fun toggleThirdPerson() {
        simulation.thirdPersonCam = !simulation.thirdPersonCam
        updateLoadout { it.copy(thirdPerson = simulation.thirdPersonCam) }
    }

    fun toggleSoundQuick() {
        updateSettings { it.copy(soundOn = !it.soundOn) }
    }

    private fun persist() {
        val st = _uiState.value
        storage.save(st.profile, st.settings, st.loadout, st.matchCfg)
    }

    override fun onCleared() {
        super.onCleared()
        simLoopJob?.cancel()
        lanManager.stopAll(sendLeave = true)
        audio.release()
    }
}
