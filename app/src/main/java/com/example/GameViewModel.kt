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
    )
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
                        isPaused = false
                    )
                }
                persist()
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

        lanManager.onConnectionLostInMatch = {
            viewModelScope.launch {
                if (!simulation.isEnding) {
                    simulation.toast("Connexion perdue avec l'hôte", 3.0f)
                }
            }
        }

        runSplashPreload()
        checkForUpdates()
        startSimulationTicker()
    }

    private fun runSplashPreload() {
        viewModelScope.launch(Dispatchers.IO) {
            val preloadPaths = listOf(
                GameCatalog.CHAR_MODELS[_uiState.value.loadout.charIndex].assetPath,
                "models/props/chest.glb",
                "models/props/jetpack.glb"
            )
            preloadPaths.forEachIndexed { idx, p ->
                runCatching { glbLoader.load(p) }
                val frac = 0.25f + 0.75f * (idx + 1).toFloat() / preloadPaths.size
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
        if (screen == AppScreen.LOBBY || screen == AppScreen.CUSTOMIZER || screen == AppScreen.SETTINGS || screen == AppScreen.LAN) {
            if (!simulation.isRunning) {
                simulation.isLobbyPreview = true
            }
        }
        if (screen == AppScreen.LAN) {
            val st = _uiState.value
            lanManager.bindLocalIdentity(clientId, st.profile, st.loadout)
            lanManager.setMenu(clientId)
        }
        _uiState.update { it.copy(screen = screen) }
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

    private fun fetchJsonNoStore(endpoint: String, acceptHeader: String, timeoutMs: Int = 2500): JSONObject? {
        val conn = (URL(withAntiCacheQuery(endpoint)).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            useCaches = false
            setRequestProperty("Accept", acceptHeader)
            setRequestProperty("Cache-Control", "no-store, no-cache, max-age=0")
            setRequestProperty("Pragma", "no-cache")
            setRequestProperty("User-Agent", "AreneRoyale/${BuildConfig.VERSION_NAME}")
        }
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

    private data class RemoteUpdateCandidate(
        val version: String,
        val build: Int,
        val apkUrl: String,
        val apkName: String,
        val releasePageUrl: String
    )

    private fun fetchVersionJsonCandidate(): RemoteUpdateCandidate? {
        val url = "https://raw.githubusercontent.com/${BuildConfig.GITHUB_REPO}/main/version.json"
        val json = runCatching { fetchJsonNoStore(url, "application/json", 2500) }.getOrNull() ?: return null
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
        if (ver.isBlank() && build <= 0) return null
        val apkUrl = listOf(
            json.optString("apkUrl", ""),
            json.optString("downloadUrl", ""),
            json.optString("url", "")
        ).firstOrNull { it.isNotBlank() }.orEmpty()
        val releaseUrl = json.optString("releaseUrl", "")
        return RemoteUpdateCandidate(
            version = ver.ifBlank { BuildConfig.VERSION_NAME },
            build = build,
            apkUrl = apkUrl,
            apkName = if (ver.isNotBlank()) "AreneRoyale-v$ver.apk" else "AreneRoyale-update.apk",
            releasePageUrl = releaseUrl
        )
    }

    private fun fetchGitHubReleaseCandidate(): RemoteUpdateCandidate? {
        val json = runCatching {
            fetchJsonNoStore("https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases/latest", "application/vnd.github+json", 2500)
                ?: fetchJsonNoStore("https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases?per_page=5", "application/vnd.github+json", 2500)
        }.getOrNull() ?: return null

        val rawTag = json.optString("tag_name", "").trim()
        val title = json.optString("name", "")
        val notes = json.optString("body", "")
        val verRegex = Regex("""v?(\d+(?:\.\d+)+)""", RegexOption.IGNORE_CASE)
        val parsedVer = listOf(rawTag, title, notes)
            .firstNotNullOfOrNull { txt -> verRegex.find(txt)?.groupValues?.getOrNull(1) }
            .orEmpty()
        val buildMatch = Regex("""build[:\s#]*(\d+)""", RegexOption.IGNORE_CASE)
            .find("$title $notes")
            ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

        val assets = json.optJSONArray("assets")
        var matchedUrl = ""
        var matchedName = ""
        var fallbackUrl = ""
        var fallbackName = ""
        val preferAndroid14 = Build.VERSION.SDK_INT >= 34
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val obj = assets.optJSONObject(i) ?: continue
                val name = obj.optString("name", "")
                val dl = obj.optString("browser_download_url", "")
                if (!name.endsWith(".apk", ignoreCase = true) || dl.isBlank()) continue
                if (fallbackUrl.isBlank()) {
                    fallbackUrl = dl
                    fallbackName = name
                }
                val isCompat = name.contains("Compat", ignoreCase = true)
                val isModern = name.contains("Android14", ignoreCase = true)
                if ((preferAndroid14 && isModern) || (!preferAndroid14 && isCompat)) {
                    matchedUrl = dl
                    matchedName = name
                    break
                }
            }
        }
        return RemoteUpdateCandidate(
            version = parsedVer.ifBlank { BuildConfig.VERSION_NAME },
            build = buildMatch,
            apkUrl = matchedUrl.ifBlank { fallbackUrl },
            apkName = matchedName.ifBlank { fallbackName },
            releasePageUrl = json.optString("html_url", "")
        )
    }

    fun checkForUpdates() {
        val localVer = BuildConfig.VERSION_NAME
        val localBuild = BuildConfig.VERSION_CODE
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
            val resolved = withTimeoutOrNull(3000L) {
                coroutineScope {
                    val verJsonDef = async { fetchVersionJsonCandidate() }
                    val releaseDef = async { fetchGitHubReleaseCandidate() }
                    val verJson = verJsonDef.await()
                    val release = releaseDef.await()
                    if (verJson == null && release == null) {
                        return@coroutineScope AppUpdateInfo(
                            status = UpdateCheckStatus.OFFLINE,
                            checked = true,
                            available = false,
                            currentVersion = localVer,
                            currentBuild = localBuild
                        )
                    }

                    val bestVer = when {
                        verJson != null && release != null -> {
                            if (isNewerVersion(release.version, verJson.version)) release.version else verJson.version
                        }
                        verJson != null -> verJson.version
                        else -> release!!.version
                    }
                    val bestBuild = maxOf(verJson?.build ?: 0, release?.build ?: 0)
                    val verIsNewer = bestVer.isNotBlank() && isNewerVersion(bestVer, localVer)
                    val buildIsNewer = (bestBuild > localBuild) &&
                        (bestVer.isBlank() || bestVer == localVer || verIsNewer)
                    val isUpdate = verIsNewer || buildIsNewer

                    if (!isUpdate) {
                        AppUpdateInfo(
                            status = UpdateCheckStatus.UP_TO_DATE,
                            checked = true,
                            available = false,
                            currentVersion = localVer,
                            currentBuild = localBuild,
                            latestVersion = localVer,
                            latestBuild = localBuild
                        )
                    } else {
                        val apkUrl = verJson?.apkUrl?.takeIf { it.isNotBlank() }
                            ?: release?.apkUrl.orEmpty()
                        val apkName = release?.apkName?.takeIf { it.isNotBlank() }
                            ?: verJson?.apkName.orEmpty().ifBlank { "AreneRoyale-v$bestVer.apk" }
                        val pageUrl = release?.releasePageUrl?.takeIf { it.isNotBlank() }
                            ?: verJson?.releasePageUrl.orEmpty().ifBlank {
                                "https://github.com/${BuildConfig.GITHUB_REPO}/releases/latest"
                            }
                        AppUpdateInfo(
                            status = UpdateCheckStatus.UPDATE_AVAILABLE,
                            checked = true,
                            available = true,
                            currentVersion = localVer,
                            currentBuild = localBuild,
                            latestVersion = bestVer.ifBlank { localVer },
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
        val fileName = cur.apkFileName.ifBlank { "AreneRoyale-update.apk" }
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
            }.onFailure {
                _uiState.update {
                    it.copy(updateInfo = it.updateInfo.copy(downloading = false, downloadProgress = 0f, error = "Échec du téléchargement"))
                }
            }
        }
    }

    private fun launchApkInstaller(context: Context, apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            _uiState.update { st ->
                st.copy(updateInfo = st.updateInfo.copy(error = "Autorisez les sources inconnues puis réappuyez"))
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

    private fun isNewerVersion(remote: String, local: String): Boolean {
        val rParts = remote.split(".", "-", "_").mapNotNull { it.filter(Char::isDigit).toIntOrNull() }
        val lParts = local.split(".", "-", "_").mapNotNull { it.filter(Char::isDigit).toIntOrNull() }
        val maxLen = maxOf(rParts.size, lParts.size)
        for (i in 0 until maxLen) {
            val rv = rParts.getOrElse(i) { 0 }
            val lv = lParts.getOrElse(i) { 0 }
            if (rv != lv) return rv > lv
        }
        return false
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
            val hud = simulation.buildHudState()
            _uiState.update {
                it.copy(
                    screen = AppScreen.IN_GAME,
                    loadingOverlayVisible = false,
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
                    nades = me.nades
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
            val hud = simulation.buildHudState()
            _uiState.update {
                it.copy(
                    screen = AppScreen.IN_GAME,
                    loadingOverlayVisible = false,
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

    fun togglePause() {
        if (!simulation.isRunning) return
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
                endResult = null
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
