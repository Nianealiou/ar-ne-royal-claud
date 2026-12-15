package com.example.lan

import android.content.Context
import android.net.ConnectivityManager
import android.net.DhcpInfo
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.util.Base64
import com.example.data.GameCatalog
import com.example.data.LoadoutConfig
import com.example.data.LookConfig
import com.example.data.MatchConfig
import com.example.data.ProfileState
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

enum class LanConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    LOST
}

data class LanRosterMember(
    val slot: Int,
    val clientId: String,
    val name: String,
    val level: Int,
    val team: Int,
    val ready: Boolean,
    val color: Int,
    val charIndex: Int,
    val look: LookConfig,
    val startWeapon: Int,
    val meleeWeapon: Int,
    val dualPistol: Boolean,
    val nades: List<Int>,
    val extraWeapons: List<Int> = listOf(-1, -1, -1)
) {
    val fighterId: Int get() = 100 + slot
}

data class LanBotDef(
    val id: Int,
    val name: String,
    val team: Int,
    val color: Int,
    val charIndex: Int,
    val look: LookConfig,
    val weaponId: Int,
    val meleeId: Int
)

data class LanStartPayload(
    val seed: Long,
    val matchCfg: MatchConfig,
    val humans: List<LanRosterMember>,
    val bots: List<LanBotDef>,
    val localClientId: String,
    val isHost: Boolean
)

data class DiscoveredLanHost(
    val name: String,
    val hostIp: String,
    val port: Int,
    val joinCode: String,
    val playerCount: Int = 1,
    val mapName: String = "",
    val modeLabel: String = "",
    val lastSeenMs: Long = System.currentTimeMillis()
)

data class LanRematchState(
    val active: Boolean = false,
    val proposerCid: String = "",
    val proposerName: String = "",
    val participants: List<LanRosterMember> = emptyList(),
    val votes: Map<String, Boolean?> = emptyMap()
)

data class LanUiState(
    val active: Boolean = false,
    val role: String = "menu", // menu, host, client
    val connStatus: LanConnectionStatus = LanConnectionStatus.DISCONNECTED,
    val statusText: String = "",
    val hostIp: String = "",
    val port: Int = 19840,
    val joinCode: String = "",
    val roomCfg: MatchConfig = MatchConfig(),
    val soloNoBots: Boolean = false,
    val roster: List<LanRosterMember> = emptyList(),
    val discoveredHosts: List<DiscoveredLanHost> = emptyList(),
    val localClientId: String = "",
    val localReady: Boolean = false,
    val allReady: Boolean = false,
    val errorText: String? = null,
    val lastEndpoint: String = "",
    val rematch: LanRematchState = LanRematchState()
)

class LanManager(private val context: Context) {
    companion object {
        const val TCP_PORT = 19840
        const val UDP_PORT = 19841
        private const val HEARTBEAT_INTERVAL_MS = 2500L
        private const val HEARTBEAT_TIMEOUT_MS = 12000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(LanUiState())
    val state: StateFlow<LanUiState> = _state.asStateFlow()

    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var heartbeatJob: Job? = null
    private var udpBeaconJob: Job? = null
    private var udpListenJob: Job? = null
    private var clientJob: Job? = null
    private var clientHeartbeatJob: Job? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    @Volatile private var clientSocket: Socket? = null
    @Volatile private var clientOut: OutputStream? = null
    @Volatile private var udpBeaconSocket: DatagramSocket? = null
    @Volatile private var udpListenSocket: DatagramSocket? = null
    private val clientWriteLock = Any()
    @Volatile private var lastHostHeardMs: Long = 0L
    @Volatile private var lastStartedSeed: Long = -1L
    @Volatile private var manualDisconnect = false

    private val peerMap = ConcurrentHashMap<String, PeerConn>()
    private val pendingPeers = CopyOnWriteArrayList<PeerConn>()
    private var nextSlotCounter = 1
    private val rosterLock = Any()

    private var nsdManager: NsdManager? = null
    private var regListener: NsdManager.RegistrationListener? = null
    private var discListener: NsdManager.DiscoveryListener? = null

    // Cached local identity so auto-reconnect sends fresh profile/loadout
    @Volatile private var localCid: String = ""
    @Volatile private var localProfile: ProfileState = ProfileState()
    @Volatile private var localLoadout: LoadoutConfig = LoadoutConfig()
    @Volatile private var localTeamPref: Int = 0
    @Volatile private var localReadyFlag: Boolean = false
    @Volatile var inMatch: Boolean = false
    @Volatile private var lastLaunchedMatchCfg: MatchConfig? = null
    @Volatile private var lastLaunchedSoloNoBots: Boolean = false

    // Client outgoing queues; host uses per-peer queues inside PeerConn so 6+ phones never block each other
    private val reliableOut = Channel<Pair<Int, String>>(Channel.UNLIMITED)
    private val stateOut = Channel<String>(capacity = 2, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    var onMatchStartedByHost: ((LanStartPayload) -> Unit)? = null
    var onNetworkPacket: ((senderSlot: Int, msg: JSONObject) -> Unit)? = null
    var onConnectionLostInMatch: ((hostClosed: Boolean) -> Unit)? = null

    private data class PeerConn(
        val slot: Int,
        val socket: Socket,
        val outStream: OutputStream,
        val writeLock: Any = Any(),
        @Volatile var clientId: String = "",
        @Volatile var lastSeenMs: Long = System.currentTimeMillis(),
        val replaced: AtomicBoolean = AtomicBoolean(false),
        val leftCleanly: AtomicBoolean = AtomicBoolean(false),
        val reliableQueue: Channel<String> = Channel(Channel.UNLIMITED),
        val stateQueue: Channel<String> = Channel(capacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST),
        var reliableJob: Job? = null,
        var stateJob: Job? = null
    ) {
        fun startWriters(scope: CoroutineScope) {
            reliableJob = scope.launch(Dispatchers.IO) {
                try {
                    for (line in reliableQueue) {
                        if (!sendLine(line)) break
                    }
                } catch (_: Exception) {
                }
            }
            stateJob = scope.launch(Dispatchers.IO) {
                try {
                    for (line in stateQueue) {
                        if (!sendLine(line)) break
                    }
                } catch (_: Exception) {
                }
            }
        }

        fun closeWriters() {
            reliableJob?.cancel(); reliableJob = null
            stateJob?.cancel(); stateJob = null
            reliableQueue.close()
            stateQueue.close()
        }

        fun sendLine(line: String): Boolean {
            return try {
                val bytes = (line + "\n").toByteArray(Charsets.UTF_8)
                synchronized(writeLock) {
                    outStream.write(bytes)
                    outStream.flush()
                }
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    init {
        scope.launch {
            for ((targetSlot, line) in reliableOut) {
                dispatchLine(targetSlot, line, isState = false)
            }
        }
        scope.launch {
            for (line in stateOut) {
                dispatchLine(-1, line, isState = true)
            }
        }
    }

    private fun allActivePeers(): List<PeerConn> {
        if (pendingPeers.isEmpty()) return peerMap.values.toList()
        val seenSlots = HashSet<Int>()
        val res = ArrayList<PeerConn>(peerMap.size + pendingPeers.size)
        peerMap.values.forEach { p ->
            if (seenSlots.add(p.slot)) res.add(p)
        }
        pendingPeers.forEach { p ->
            if (seenSlots.add(p.slot)) res.add(p)
        }
        return res
    }

    private fun dispatchLine(targetSlot: Int, line: String, isState: Boolean) {
        val role = _state.value.role
        if (role == "host") {
            allActivePeers().forEach { peer ->
                if (targetSlot < 0 || peer.slot == targetSlot) {
                    if (isState) peer.stateQueue.trySend(line) else peer.reliableQueue.trySend(line)
                }
            }
        } else if (role == "client") {
            val os = clientOut ?: return
            runCatching {
                val bytes = (line + "\n").toByteArray(Charsets.UTF_8)
                synchronized(clientWriteLock) {
                    os.write(bytes)
                    os.flush()
                }
            }
        }
    }

    fun bindLocalIdentity(clientId: String, profile: ProfileState, loadout: LoadoutConfig) {
        localCid = clientId
        localProfile = profile
        localLoadout = GameCatalog.sanitizeLoadoutForLevel(loadout, profile.level)
        if (_state.value.localClientId != clientId) {
            _state.value = _state.value.copy(localClientId = clientId)
        }
    }

    fun setMenu(clientId: String = localCid) {
        stopAll(sendLeave = true)
        if (clientId.isNotBlank()) localCid = clientId
        inMatch = false
        _state.value = LanUiState(
            role = "menu",
            connStatus = LanConnectionStatus.DISCONNECTED,
            hostIp = findLocalIp(),
            localClientId = localCid
        )
        acquireMulticastLock()
        startNsdDiscovery()
        startUdpDiscoveryListener()
        sendUdpProbeBurst()
    }

    fun startHosting(
        clientId: String,
        profile: ProfileState,
        loadout: LoadoutConfig,
        initialCfg: MatchConfig
    ) {
        stopAll(sendLeave = true)
        manualDisconnect = false
        inMatch = false
        bindLocalIdentity(clientId, profile, loadout)
        val safeCfg = initialCfg.copy(
            totalPlayers = initialCfg.totalPlayers.coerceIn(2, 12),
            numTeams = initialCfg.numTeams.coerceIn(2, 3)
        )
        val ip = findLocalIp()
        val joinCode = encodeJoinCode(ip, TCP_PORT)
        val hostTeam = if (safeCfg.teamMode == 1) {
            safeCfg.myTeam.coerceIn(0, safeCfg.numTeams - 1)
        } else 0
        localTeamPref = hostTeam
        localReadyFlag = true
        nextSlotCounter = 1
        lastLaunchedMatchCfg = null
        lastLaunchedSoloNoBots = false

        val hostMember = buildLocalMember(slot = 0, team = hostTeam, ready = true)
        _state.value = LanUiState(
            active = true,
            role = "host",
            connStatus = LanConnectionStatus.CONNECTED,
            statusText = "Salle ouverte sur $ip:$TCP_PORT",
            hostIp = ip,
            port = TCP_PORT,
            joinCode = joinCode,
            roomCfg = safeCfg,
            soloNoBots = false,
            roster = listOf(hostMember),
            localClientId = clientId,
            localReady = true,
            allReady = true
        )

        acquireMulticastLock()
        acceptJob = scope.launch {
            try {
                val ss = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(TCP_PORT))
                }
                serverSocket = ss
                registerNsdService(profile.name, TCP_PORT)
                startHostUdpBeacon()
                startHostHeartbeat()
                while (!ss.isClosed) {
                    val sock = ss.accept()
                    runCatching { sock.tcpNoDelay = true }
                    val slot = nextSlotCounter++
                    val out = BufferedOutputStream(sock.getOutputStream(), 8192)
                    val peer = PeerConn(slot = slot, socket = sock, outStream = out)
                    peer.startWriters(scope)
                    pendingPeers.add(peer)
                    launch { listenPeer(peer) }
                }
            } catch (e: Exception) {
                if (_state.value.active && _state.value.role == "host") {
                    _state.value = _state.value.copy(
                        connStatus = LanConnectionStatus.LOST,
                        errorText = "Erreur serveur : ${e.message}"
                    )
                }
            }
        }
    }

    fun startClientBrowse(clientId: String, profile: ProfileState, loadout: LoadoutConfig) {
        stopAll(sendLeave = true)
        manualDisconnect = false
        inMatch = false
        bindLocalIdentity(clientId, profile, loadout)
        localReadyFlag = false
        _state.value = LanUiState(
            active = true,
            role = "client",
            connStatus = LanConnectionStatus.DISCONNECTED,
            statusText = "Recherche de parties sur le Wi-Fi…",
            hostIp = findLocalIp(),
            localClientId = clientId,
            localReady = false
        )
        acquireMulticastLock()
        startNsdDiscovery()
        startUdpDiscoveryListener()
        sendUdpProbeBurst()
    }

    fun refreshDiscoveryAndReconnect() {
        val st = _state.value
        val curIp = findLocalIp()
        _state.value = st.copy(hostIp = curIp, errorText = null)
        if (st.role == "menu" || (st.role == "client" && st.connStatus != LanConnectionStatus.CONNECTED)) {
            val now = System.currentTimeMillis()
            _state.value = _state.value.copy(
                discoveredHosts = st.discoveredHosts.filter { now - it.lastSeenMs < 4000L }
            )
            startNsdDiscovery()
            startUdpDiscoveryListener()
            sendUdpProbeBurst()
        }
        if (st.role == "client" && st.lastEndpoint.isNotBlank() && st.connStatus != LanConnectionStatus.CONNECTED) {
            connectWithCodeOrIp(st.lastEndpoint)
        } else if (st.role == "host") {
            val joinCode = encodeJoinCode(curIp, TCP_PORT)
            _state.value = _state.value.copy(
                joinCode = joinCode,
                statusText = "Salle ouverte sur $curIp:$TCP_PORT"
            )
            sendUdpProbeBurst()
        }
    }

    fun connectWithCodeOrIp(rawInput: String) {
        val clean = rawInput.trim()
        val parsed = decodeJoinCodeOrIp(clean)
        if (parsed == null) {
            _state.value = _state.value.copy(errorText = "Code ou adresse IP:Port invalide")
            return
        }
        val (ip, port) = parsed
        manualDisconnect = false
        localReadyFlag = false
        clientJob?.cancel()
        clientHeartbeatJob?.cancel()
        runCatching { clientSocket?.close() }
        clientSocket = null
        clientOut = null
        lastStartedSeed = -1L

        _state.value = _state.value.copy(
            active = true,
            role = "client",
            connStatus = LanConnectionStatus.CONNECTING,
            errorText = null,
            statusText = "Connexion à $ip:$port…",
            lastEndpoint = clean,
            localReady = false
        )

        clientJob = scope.launch {
            var attempt = 0
            while (isActive && !manualDisconnect && _state.value.role == "client") {
                try {
                    val sock = Socket()
                    sock.tcpNoDelay = true
                    sock.connect(InetSocketAddress(ip, port), 4500)
                    clientSocket = sock
                    clientOut = BufferedOutputStream(sock.getOutputStream(), 8192)
                    lastHostHeardMs = System.currentTimeMillis()
                    attempt = 0

                    _state.value = _state.value.copy(
                        connStatus = LanConnectionStatus.CONNECTED,
                        statusText = "Connecté à l'hôte ($ip:$port)",
                        errorText = null
                    )
                    sendClientHelloOrUpdate(isHello = true)
                    startClientHeartbeatMonitor(ip, port)

                    val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                    while (isActive && !manualDisconnect) {
                        val line = reader.readLine() ?: break
                        lastHostHeardMs = System.currentTimeMillis()
                        val msg = runCatching { JSONObject(line) }.getOrNull() ?: continue
                        handleIncomingOnClient(msg)
                    }
                    if (manualDisconnect) break
                    throw SocketException("Connexion fermée par l'hôte")
                } catch (e: Exception) {
                    runCatching { clientSocket?.close() }
                    clientSocket = null
                    clientOut = null
                    clientHeartbeatJob?.cancel()
                    if (manualDisconnect || _state.value.role != "client") break
                    attempt++
                    if (attempt > 4) {
                        _state.value = _state.value.copy(
                            connStatus = LanConnectionStatus.LOST,
                            statusText = "Connexion perdue avec l'hôte",
                            errorText = "Micro-coupure Wi-Fi ou hôte injoignable (${e.message ?: "timeout"})"
                        )
                        if (inMatch) onConnectionLostInMatch?.invoke(false)
                        break
                    }
                    _state.value = _state.value.copy(
                        connStatus = LanConnectionStatus.RECONNECTING,
                        statusText = "Connexion perdue, reconnexion… ($attempt/4)",
                        errorText = null
                    )
                    delay(1400L)
                }
            }
        }
    }

    private fun startClientHeartbeatMonitor(ip: String, port: Int) {
        clientHeartbeatJob?.cancel()
        clientHeartbeatJob = scope.launch {
            while (isActive && !manualDisconnect && _state.value.role == "client") {
                delay(HEARTBEAT_INTERVAL_MS)
                val now = System.currentTimeMillis()
                if (now - lastHostHeardMs > HEARTBEAT_TIMEOUT_MS + 2500L) {
                    // Force socket close so reader loop triggers immediate reconnect
                    runCatching { clientSocket?.close() }
                    break
                } else {
                    // Proactive client pong/ping keepalive
                    sendControlPacket(JSONObject().apply {
                        put("t", "pong")
                        put("cid", localCid)
                        put("ts", now)
                    })
                }
            }
        }
    }

    fun updateHostConfig(transform: (MatchConfig) -> MatchConfig) {
        val st = _state.value
        if (st.role != "host") return
        val next = transform(st.roomCfg)
        val nT = next.numTeams.coerceIn(2, 3)
        val switchedToTeam = st.roomCfg.teamMode == 0 && next.teamMode == 1
        val updatedRoster = synchronized(rosterLock) {
            st.roster.mapIndexed { idx, m ->
                val clampedTeam = when {
                    next.teamMode != 1 -> 0
                    switchedToTeam -> idx % nT
                    else -> m.team.coerceIn(0, nT - 1)
                }
                if (m.slot == 0 && next.teamMode == 1 && next.myTeam in 0 until nT && !switchedToTeam) {
                    localTeamPref = next.myTeam
                    m.copy(team = next.myTeam)
                } else {
                    if (m.slot == 0) localTeamPref = clampedTeam
                    m.copy(team = clampedTeam)
                }
            }
        }
        _state.value = st.copy(
            roomCfg = next,
            roster = updatedRoster,
            allReady = updatedRoster.isNotEmpty() && updatedRoster.all { it.ready }
        )
        broadcastRoomConfig()
        broadcastRoster()
    }

    fun setSoloNoBots(noBots: Boolean) {
        val st = _state.value
        if (st.role != "host") return
        _state.value = st.copy(soloNoBots = noBots)
        broadcastRoomConfig()
    }

    fun updateLocalMemberCustomization(profile: ProfileState, loadout: LoadoutConfig) {
        bindLocalIdentity(localCid, profile, loadout)
        val st = _state.value
        if (st.role == "host") {
            synchronized(rosterLock) {
                val updated = st.roster.map { m ->
                    if (m.slot == 0 || m.clientId == localCid) {
                        buildLocalMember(slot = 0, team = m.team, ready = m.ready)
                    } else m
                }
                _state.value = st.copy(
                    roster = updated,
                    allReady = updated.isNotEmpty() && updated.all { it.ready }
                )
            }
            broadcastRoster()
        } else if (st.role == "client" && st.connStatus == LanConnectionStatus.CONNECTED) {
            sendClientHelloOrUpdate(isHello = false)
        }
    }

    fun toggleLocalReady() {
        val st = _state.value
        val nextReady = !st.localReady
        localReadyFlag = nextReady
        if (st.role == "host") {
            synchronized(rosterLock) {
                val updated = st.roster.map { m ->
                    if (m.slot == 0) m.copy(ready = nextReady) else m
                }
                _state.value = st.copy(
                    localReady = nextReady,
                    roster = updated,
                    allReady = updated.isNotEmpty() && updated.all { it.ready }
                )
            }
            broadcastRoster()
        } else if (st.role == "client") {
            _state.value = st.copy(localReady = nextReady)
            if (st.connStatus == LanConnectionStatus.CONNECTED) {
                sendClientHelloOrUpdate(isHello = false)
            }
        }
    }

    fun setMemberTeam(clientId: String, team: Int) {
        val st = _state.value
        val nT = st.roomCfg.numTeams.coerceIn(2, 3)
        val safeTeam = team.coerceIn(0, nT - 1)
        if (st.role == "host") {
            synchronized(rosterLock) {
                val updated = st.roster.map { m ->
                    if (m.clientId == clientId) {
                        if (m.slot == 0) localTeamPref = safeTeam
                        m.copy(team = safeTeam)
                    } else m
                }
                _state.value = st.copy(roster = updated)
            }
            broadcastRoster()
        } else if (st.role == "client" && clientId == localCid) {
            localTeamPref = safeTeam
            if (st.connStatus == LanConnectionStatus.CONNECTED) {
                sendClientHelloOrUpdate(isHello = false)
            }
        }
    }

    fun launchHostedMatch() {
        val st = _state.value
        if (st.role != "host") return
        if (st.roster.size < 2 || !st.allReady) return
        dispatchMatchStartFromHost(st.roomCfg, st.roster, st.soloNoBots)
    }

    private fun dispatchMatchStartFromHost(
        cfg: MatchConfig,
        humans: List<LanRosterMember>,
        soloNoBots: Boolean
    ) {
        val seed = System.currentTimeMillis()
        lastLaunchedMatchCfg = cfg
        lastLaunchedSoloNoBots = soloNoBots
        val bots = buildBotsForRoom(cfg, humans, soloNoBots, seed)
        val payload = LanStartPayload(
            seed = seed,
            matchCfg = cfg,
            humans = humans,
            bots = bots,
            localClientId = localCid,
            isHost = true
        )

        val pktLine = serializeStartMatch(payload).toString()
        inMatch = true
        _state.value = _state.value.copy(rematch = LanRematchState())

        val acceptedCids = humans.map { it.clientId }.toHashSet()
        val now = System.currentTimeMillis()
        val targetPeers = peerMap.values.filter { it.clientId in acceptedCids }
        targetPeers.forEach { peer ->
            peer.lastSeenMs = now
            peer.reliableQueue.trySend(pktLine)
        }
        onMatchStartedByHost?.invoke(payload)
    }

    fun proposeOrVoteRematch(accept: Boolean) {
        val st = _state.value
        if (!st.active) return
        if (st.role == "client") {
            if (!st.rematch.active) {
                if (accept) {
                    sendControlPacket(JSONObject().apply {
                        put("t", "rematch_propose")
                        put("cid", localCid)
                    })
                }
            } else {
                sendControlPacket(JSONObject().apply {
                    put("t", "rematch_vote")
                    put("cid", localCid)
                    put("accept", accept)
                })
            }
            return
        }
        if (st.role != "host") return
        synchronized(rosterLock) {
            val cur = _state.value
            if (!cur.rematch.active) {
                if (!accept) return
                val participants = cur.roster
                if (participants.size < 2) return
                val votes = participants.associate { m ->
                    m.clientId to (if (m.clientId == localCid) true else null)
                }
                val rm = LanRematchState(
                    active = true,
                    proposerCid = localCid,
                    proposerName = localProfile.name.take(16).ifBlank { "Hôte" },
                    participants = participants,
                    votes = votes
                )
                _state.value = cur.copy(rematch = rm)
                broadcastRematchState()
            } else {
                val updatedVotes = cur.rematch.votes.toMutableMap()
                updatedVotes[localCid] = accept
                _state.value = cur.copy(rematch = cur.rematch.copy(votes = updatedVotes))
                broadcastRematchState()
                evaluateRematchLocked()
            }
        }
    }

    fun forceLaunchRematch() {
        val st = _state.value
        if (st.role != "host" || !st.rematch.active) return
        val accepted: List<LanRosterMember>
        val cfg: MatchConfig
        val soloNB: Boolean
        synchronized(rosterLock) {
            val cur = _state.value
            val rm = cur.rematch
            if (!rm.active) return
            accepted = cur.roster.filter { rm.votes[it.clientId] == true }
            if (accepted.size < 2 || accepted.none { it.clientId == localCid }) return
            cfg = lastLaunchedMatchCfg ?: cur.roomCfg
            soloNB = lastLaunchedSoloNoBots
        }
        dispatchMatchStartFromHost(cfg, accepted, soloNB)
    }

    private fun evaluateRematchLocked() {
        val cur = _state.value
        val rm = cur.rematch
        if (!rm.active) return
        val liveRoster = cur.roster
        val liveCids = liveRoster.map { it.clientId }.toHashSet()
        val filteredVotes = rm.votes.filterKeys { it in liveCids }
        val updatedRm = rm.copy(participants = liveRoster, votes = filteredVotes)
        _state.value = cur.copy(rematch = updatedRm)

        val pending = liveRoster.count { filteredVotes[it.clientId] == null }
        val accepted = liveRoster.filter { filteredVotes[it.clientId] == true }
        val hostAccepted = filteredVotes[localCid] == true
        if (pending == 0 && accepted.size >= 2 && hostAccepted) {
            val cfg = lastLaunchedMatchCfg ?: cur.roomCfg
            val soloNB = lastLaunchedSoloNoBots
            dispatchMatchStartFromHost(cfg, accepted, soloNB)
        } else if (pending == 0 && accepted.size < 2) {
            _state.value = _state.value.copy(rematch = LanRematchState())
            broadcastRematchState()
        }
    }

    private fun broadcastRematchState() {
        val rm = _state.value.rematch
        val pkt = JSONObject().apply {
            put("t", "rematch_state")
            put("active", rm.active)
            put("pCid", rm.proposerCid)
            put("pName", rm.proposerName)
            put("parts", JSONArray().apply {
                rm.participants.forEach { put(memberToJson(it)) }
            })
            put("votes", JSONObject().apply {
                rm.votes.forEach { (k, v) ->
                    when (v) {
                        true -> put(k, 1)
                        false -> put(k, 0)
                        null -> put(k, -1)
                    }
                }
            })
        }
        broadcastControlFromHost(pkt)
    }

    private fun buildBotsForRoom(
        cfg: MatchConfig,
        humans: List<LanRosterMember>,
        soloNoBots: Boolean,
        seed: Long
    ): List<LanBotDef> {
        val botTeams = ArrayList<Int>()
        if (cfg.teamMode == 1) {
            val nT = cfg.numTeams.coerceIn(2, 3)
            for (t in 0 until nT) {
                val targetSz = cfg.teamSizes.getOrElse(t) { 2 }.coerceIn(1, 6)
                val humanInTeam = humans.count { it.team == t }
                val fill = (targetSz - humanInTeam).coerceAtLeast(0)
                repeat(fill) { botTeams.add(t) }
            }
        } else {
            if (!soloNoBots) {
                val needed = (cfg.totalPlayers - humans.size).coerceAtLeast(0)
                repeat(needed) { idx ->
                    botTeams.add(100 + idx)
                }
            }
        }
        if (botTeams.isEmpty()) return emptyList()

        val rng = java.util.Random(seed xor 0x5A17L)
        val maxLv = humans.maxOfOrNull { it.level } ?: localProfile.level
        val unlockedGuns = GameCatalog.WEAPON_STATS
            .filter { !it.isMelee && GameCatalog.isWeaponUnlocked(it.id, maxLv) }
            .ifEmpty { listOf(GameCatalog.WEAPON_STATS[2], GameCatalog.WEAPON_STATS[8]) }
        val axeUnlocked = GameCatalog.isWeaponUnlocked(15, maxLv)
        val shuffledNames = GameCatalog.BOT_NAMES.shuffled(rng)
        val shuffledChars = GameCatalog.CHAR_MODELS.indices.shuffled(rng)

        return botTeams.mapIndexed { idx, bt ->
            val baseName = shuffledNames[idx % shuffledNames.size] +
                if (idx >= shuffledNames.size) " ${idx / shuffledNames.size + 1}" else ""
            val cHex = GameCatalog.CLOTH_COLORS[(idx * 5 + 3) % GameCatalog.CLOTH_COLORS.size]
            val botLook = LookConfig(
                top = cHex,
                bottom = GameCatalog.CLOTH_COLORS[(idx * 3) % GameCatalog.CLOTH_COLORS.size]
            )
            val weaponId = unlockedGuns[rng.nextInt(unlockedGuns.size)].id
            val meleeId = if (axeUnlocked && idx % 2 == 1) 15 else 14
            LanBotDef(
                id = 200 + idx,
                name = baseName,
                team = bt,
                color = cHex,
                charIndex = shuffledChars[idx % shuffledChars.size],
                look = botLook,
                weaponId = weaponId,
                meleeId = meleeId
            )
        }
    }

    fun sendPacket(msg: JSONObject, reliable: Boolean = true, targetSlot: Int = -1) {
        val line = msg.toString()
        if (reliable) {
            reliableOut.trySend(targetSlot to line)
        } else {
            stateOut.trySend(line)
        }
    }

    private fun sendControlPacket(msg: JSONObject, targetSlot: Int = -1) {
        reliableOut.trySend(targetSlot to msg.toString())
    }

    private fun sendClientHelloOrUpdate(isHello: Boolean) {
        val m = buildLocalMember(slot = -1, team = localTeamPref, ready = localReadyFlag)
        val pkt = memberToJson(m).apply {
            put("t", if (isHello) "hello" else "player_update")
        }
        sendControlPacket(pkt)
    }

    private fun buildLocalMember(slot: Int, team: Int, ready: Boolean): LanRosterMember {
        val safeLd = GameCatalog.sanitizeLoadoutForLevel(localLoadout, localProfile.level)
        return LanRosterMember(
            slot = slot,
            clientId = localCid,
            name = localProfile.name.take(16).ifBlank { "Joueur" },
            level = localProfile.level.coerceAtLeast(1),
            team = team,
            ready = ready,
            color = safeLd.color,
            charIndex = safeLd.charIndex,
            look = safeLd.look,
            startWeapon = safeLd.startWeapon,
            meleeWeapon = safeLd.meleeWeapon,
            dualPistol = safeLd.dualPistol,
            nades = safeLd.nades,
            extraWeapons = safeLd.extraWeapons
        )
    }

    private fun listenPeer(peer: PeerConn) {
        try {
            val reader = BufferedReader(InputStreamReader(peer.socket.getInputStream()))
            while (true) {
                val line = reader.readLine() ?: break
                peer.lastSeenMs = System.currentTimeMillis()
                val msg = runCatching { JSONObject(line) }.getOrNull() ?: continue
                when (val t = msg.optString("t")) {
                    "hello", "player_update" -> {
                        val rawCid = msg.optString("cid", "").ifBlank { "anon_${peer.slot}" }
                        val effectiveCid = if (peer.clientId.isNotBlank() && t == "player_update") {
                            peer.clientId
                        } else {
                            synchronized(rosterLock) {
                                val existingPeer = peerMap[rawCid]
                                val oldIp = existingPeer?.socket?.inetAddress?.hostAddress
                                val newIp = peer.socket.inetAddress?.hostAddress
                                when {
                                    existingPeer != null && existingPeer !== peer && (oldIp == null || newIp == null || oldIp == newIp) -> {
                                        // Same device reconnecting: replace stale socket cleanly
                                        existingPeer.replaced.set(true)
                                        peerMap.remove(rawCid, existingPeer)
                                        runCatching { existingPeer.socket.close() }
                                        rawCid
                                    }
                                    (existingPeer != null && existingPeer !== peer) || rawCid == localCid -> {
                                        // Different physical phone sharing same clientId (backup/clone): disambiguate instead of kicking
                                        val disambiguated = "${rawCid}_s${peer.slot}"
                                        peer.sendLine(JSONObject().apply {
                                            put("t", "assigned_cid")
                                            put("cid", disambiguated)
                                        }.toString())
                                        disambiguated
                                    }
                                    else -> rawCid
                                }
                            }
                        }

                        peer.clientId = effectiveCid
                        pendingPeers.remove(peer)
                        peerMap[effectiveCid] = peer

                        synchronized(rosterLock) {
                            val st = _state.value
                            val existing = st.roster.firstOrNull { it.clientId == effectiveCid }
                            val nT = st.roomCfg.numTeams.coerceIn(2, 3)
                            val assignedTeam = if (st.roomCfg.teamMode == 1) {
                                if (t == "hello" && existing == null) {
                                    // Balance teams automatically on initial join
                                    (0 until nT).minByOrNull { teamIdx ->
                                        st.roster.count { it.team == teamIdx }
                                    } ?: 0
                                } else {
                                    msg.optInt("team", existing?.team ?: 0).coerceIn(0, nT - 1)
                                }
                            } else 0

                            val member = jsonToMember(msg, slotOverride = existing?.slot ?: peer.slot, cidOverride = effectiveCid)
                                .copy(team = assignedTeam)
                            val updatedRoster = st.roster.filter { it.clientId != effectiveCid } + member
                            val sortedRoster = updatedRoster.sortedBy { it.slot }
                            _state.value = st.copy(
                                roster = sortedRoster,
                                allReady = sortedRoster.isNotEmpty() && sortedRoster.all { it.ready }
                            )
                        }
                        broadcastRoomConfig(targetSlot = peer.slot)
                        broadcastRoster()
                    }
                    "rematch_propose" -> {
                        val cid = peer.clientId.ifBlank { msg.optString("cid", "") }
                        synchronized(rosterLock) {
                            val cur = _state.value
                            if (cur.roster.size >= 2) {
                                if (!cur.rematch.active) {
                                    val proposer = cur.roster.firstOrNull { it.clientId == cid }
                                    val votes = cur.roster.associate { m ->
                                        m.clientId to (if (m.clientId == cid) true else null)
                                    }
                                    val rm = LanRematchState(
                                        active = true,
                                        proposerCid = cid,
                                        proposerName = proposer?.name ?: "Un joueur",
                                        participants = cur.roster,
                                        votes = votes
                                    )
                                    _state.value = cur.copy(rematch = rm)
                                } else {
                                    val updatedVotes = cur.rematch.votes.toMutableMap()
                                    updatedVotes[cid] = true
                                    _state.value = cur.copy(rematch = cur.rematch.copy(votes = updatedVotes))
                                }
                                broadcastRematchState()
                                evaluateRematchLocked()
                            }
                        }
                    }
                    "rematch_vote" -> {
                        val cid = peer.clientId.ifBlank { msg.optString("cid", "") }
                        val accept = msg.optBoolean("accept", false)
                        synchronized(rosterLock) {
                            val cur = _state.value
                            if (cur.rematch.active) {
                                val updatedVotes = cur.rematch.votes.toMutableMap()
                                updatedVotes[cid] = accept
                                _state.value = cur.copy(rematch = cur.rematch.copy(votes = updatedVotes))
                                broadcastRematchState()
                                evaluateRematchLocked()
                            }
                        }
                    }
                    "pong", "ping" -> {
                        if (t == "ping") {
                            sendControlPacket(JSONObject().apply { put("t", "pong"); put("ts", msg.optLong("ts", 0L)) }, peer.slot)
                        }
                    }
                    "leave" -> {
                        peer.leftCleanly.set(true)
                        break
                    }
                    else -> {
                        onNetworkPacket?.invoke(peer.slot, msg)
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            pendingPeers.remove(peer)
            val cid = peer.clientId
            if (cid.isNotBlank()) {
                peerMap.remove(cid, peer)
            }
            if (!peer.replaced.get() && cid.isNotBlank()) {
                synchronized(rosterLock) {
                    val st = _state.value
                    val stillConnected = peerMap.containsKey(cid)
                    if (!stillConnected) {
                        val updated = st.roster.filter { it.clientId != cid }
                        _state.value = st.copy(
                            roster = updated,
                            allReady = updated.isNotEmpty() && updated.all { it.ready }
                        )
                        if (st.rematch.active) {
                            broadcastRematchState()
                            evaluateRematchLocked()
                        }
                    }
                }
                broadcastRoster()
                if (inMatch) {
                    onNetworkPacket?.invoke(peer.slot, JSONObject().apply {
                        put("t", "peer_left")
                        put("slot", peer.slot)
                        put("cid", cid)
                    })
                }
            }
            peer.closeWriters()
            runCatching { peer.socket.close() }
        }
    }

    private fun startHostHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive && _state.value.role == "host" && _state.value.active) {
                delay(HEARTBEAT_INTERVAL_MS)
                val now = System.currentTimeMillis()
                val pingLine = JSONObject().apply {
                    put("t", "ping")
                    put("ts", now)
                }.toString()

                val timedOut = ArrayList<PeerConn>()
                for (peer in peerMap.values.toList()) {
                    if (now - peer.lastSeenMs > HEARTBEAT_TIMEOUT_MS) {
                        timedOut.add(peer)
                    } else {
                        peer.reliableQueue.trySend(pingLine)
                    }
                }
                if (timedOut.isNotEmpty()) {
                    timedOut.forEach { p ->
                        val cid = p.clientId
                        if (cid.isNotBlank()) {
                            peerMap.remove(cid, p)
                        }
                        p.closeWriters()
                        runCatching { p.socket.close() }
                        if (cid.isNotBlank()) {
                            synchronized(rosterLock) {
                                val st = _state.value
                                val updated = st.roster.filter { it.clientId != cid }
                                _state.value = st.copy(
                                    roster = updated,
                                    allReady = updated.isNotEmpty() && updated.all { it.ready }
                                )
                                if (st.rematch.active) {
                                    broadcastRematchState()
                                    evaluateRematchLocked()
                                }
                            }
                            if (inMatch) {
                                onNetworkPacket?.invoke(p.slot, JSONObject().apply {
                                    put("t", "peer_left")
                                    put("slot", p.slot)
                                    put("cid", cid)
                                })
                            }
                        }
                    }
                    broadcastRoster()
                }
            }
        }
    }

    private fun broadcastRoomConfig(targetSlot: Int = -1) {
        val st = _state.value
        val pkt = JSONObject().apply {
            put("t", "room_cfg")
            put("cfg", matchCfgToJson(st.roomCfg))
            put("soloNoBots", st.soloNoBots)
        }
        if (targetSlot >= 0) {
            sendControlPacket(pkt, targetSlot)
        } else {
            broadcastControlFromHost(pkt)
        }
    }

    private fun broadcastRoster() {
        val st = _state.value
        val pkt = JSONObject().apply {
            put("t", "roster")
            put("list", JSONArray().apply {
                st.roster.forEach { m -> put(memberToJson(m)) }
            })
        }
        broadcastControlFromHost(pkt)
    }

    private fun broadcastControlFromHost(pkt: JSONObject, excludeSlot: Int = -1) {
        val str = pkt.toString()
        if (excludeSlot < 0) {
            reliableOut.trySend(-1 to str)
        } else {
            peerMap.values.forEach { p ->
                if (p.slot != excludeSlot) reliableOut.trySend(p.slot to str)
            }
        }
    }

    private fun handleIncomingOnClient(msg: JSONObject) {
        when (msg.optString("t")) {
            "assigned_cid" -> {
                val newCid = msg.optString("cid", "").trim()
                if (newCid.isNotBlank() && newCid != localCid) {
                    localCid = newCid
                    _state.value = _state.value.copy(localClientId = newCid)
                }
            }
            "ping" -> {
                sendControlPacket(JSONObject().apply {
                    put("t", "pong")
                    put("cid", localCid)
                    put("ts", msg.optLong("ts", 0L))
                })
            }
            "pong" -> Unit
            "host_closed" -> {
                manualDisconnect = true
                _state.value = _state.value.copy(
                    connStatus = LanConnectionStatus.LOST,
                    statusText = "L'hôte a fermé la salle",
                    errorText = "La salle LAN a été fermée par l'hôte",
                    rematch = LanRematchState()
                )
                runCatching { clientSocket?.close() }
                if (inMatch) onConnectionLostInMatch?.invoke(true)
            }
            "rematch_state" -> {
                val active = msg.optBoolean("active", false)
                if (!active) {
                    _state.value = _state.value.copy(rematch = LanRematchState())
                } else {
                    val pCid = msg.optString("pCid", "")
                    val pName = msg.optString("pName", "Un joueur")
                    val pArr = msg.optJSONArray("parts")
                    val parts = if (pArr != null) {
                        (0 until pArr.length()).mapNotNull { i -> pArr.optJSONObject(i)?.let { jsonToMember(it) } }
                    } else _state.value.roster
                    val vObj = msg.optJSONObject("votes")
                    val votes = LinkedHashMap<String, Boolean?>()
                    if (vObj != null) {
                        for (m in parts) {
                            votes[m.clientId] = when (vObj.optInt(m.clientId, -1)) {
                                1 -> true
                                0 -> false
                                else -> null
                            }
                        }
                    }
                    _state.value = _state.value.copy(
                        rematch = LanRematchState(
                            active = true,
                            proposerCid = pCid,
                            proposerName = pName,
                            participants = parts,
                            votes = votes
                        )
                    )
                }
            }
            "room_cfg" -> {
                val cfgObj = msg.optJSONObject("cfg") ?: return
                val cfg = jsonToMatchCfg(cfgObj)
                val soloNoBots = msg.optBoolean("soloNoBots", false)
                _state.value = _state.value.copy(roomCfg = cfg, soloNoBots = soloNoBots)
            }
            "roster" -> {
                val arr = msg.optJSONArray("list") ?: return
                val list = (0 until arr.length()).mapNotNull { i ->
                    arr.optJSONObject(i)?.let { jsonToMember(it) }
                }.sortedBy { it.slot }
                val me = list.firstOrNull { it.clientId == localCid }
                if (me != null) {
                    localTeamPref = me.team
                    localReadyFlag = me.ready
                }
                _state.value = _state.value.copy(
                    roster = list,
                    localReady = me?.ready ?: _state.value.localReady,
                    allReady = list.isNotEmpty() && list.all { it.ready }
                )
            }
            "start_match" -> {
                val seed = msg.optLong("seed", 1L)
                if (inMatch && lastStartedSeed == seed) return
                lastStartedSeed = seed
                val cfgObj = msg.optJSONObject("cfg")
                val cfg = if (cfgObj != null) jsonToMatchCfg(cfgObj) else _state.value.roomCfg
                val hArr = msg.optJSONArray("humans")
                val humans = if (hArr != null) {
                    (0 until hArr.length()).mapNotNull { i ->
                        hArr.optJSONObject(i)?.let { jsonToMember(it) }
                    }
                } else _state.value.roster
                val bArr = msg.optJSONArray("bots")
                val bots = if (bArr != null) {
                    (0 until bArr.length()).mapNotNull { i ->
                        bArr.optJSONObject(i)?.let { jsonToBot(it) }
                    }
                } else emptyList()

                inMatch = true
                _state.value = _state.value.copy(rematch = LanRematchState())
                onMatchStartedByHost?.invoke(
                    LanStartPayload(
                        seed = seed,
                        matchCfg = cfg,
                        humans = humans,
                        bots = bots,
                        localClientId = localCid,
                        isHost = false
                    )
                )
            }
            else -> onNetworkPacket?.invoke(0, msg)
        }
    }

    // ---- Offline Wi-Fi / Hotspot UDP Discovery + NSD ----

    private fun startHostUdpBeacon() {
        udpBeaconJob?.cancel()
        runCatching { udpBeaconSocket?.close() }; udpBeaconSocket = null
        udpBeaconJob = scope.launch {
            var sock: DatagramSocket? = null
            try {
                for (retry in 0 until 4) {
                    val s = runCatching {
                        DatagramSocket(null).apply {
                            reuseAddress = true
                            broadcast = true
                            bind(InetSocketAddress(UDP_PORT))
                            soTimeout = 1000
                        }
                    }.getOrNull()
                    if (s != null) {
                        sock = s
                        break
                    }
                    delay(120L)
                }
                val activeBeacon = sock ?: return@launch
                udpBeaconSocket = activeBeacon
                val buf = ByteArray(1024)
                var lastBroadcastMs = 0L
                while (isActive && _state.value.role == "host" && _state.value.active) {
                    val now = System.currentTimeMillis()
                    if (now - lastBroadcastMs >= 1100L) {
                        lastBroadcastMs = now
                        val payload = buildBeaconJson().toByteArray(Charsets.UTF_8)
                        for (bcast in collectBroadcastTargets()) {
                            runCatching {
                                activeBeacon.send(DatagramPacket(payload, payload.size, bcast, UDP_PORT))
                            }
                        }
                    }
                    // Also answer direct discovery probes immediately (vital for Android Hotspot ap0)
                    runCatching {
                        val pkt = DatagramPacket(buf, buf.size)
                        activeBeacon.receive(pkt)
                        val text = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                        val obj = JSONObject(text)
                        if (obj.optString("app") == "AreneRoyale" && obj.optInt("probe", 0) == 1) {
                            val reply = buildBeaconJson().toByteArray(Charsets.UTF_8)
                            activeBeacon.send(DatagramPacket(reply, reply.size, pkt.address, pkt.port))
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                runCatching { sock?.close() }
                if (udpBeaconSocket === sock) udpBeaconSocket = null
            }
        }
    }

    private fun startUdpDiscoveryListener() {
        udpListenJob?.cancel()
        runCatching { udpListenSocket?.close() }; udpListenSocket = null
        udpListenJob = scope.launch {
            var sock: DatagramSocket? = null
            try {
                sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(UDP_PORT))
                    soTimeout = 900
                }
            } catch (_: Exception) {
                sock = runCatching {
                    DatagramSocket().apply {
                        broadcast = true
                        soTimeout = 900
                    }
                }.getOrNull()
            }
            val activeSock = sock ?: return@launch
            udpListenSocket = activeSock
            val buf = ByteArray(2048)
            var lastProbeMs = 0L
            try {
                while (isActive && (_state.value.role == "menu" || (_state.value.role == "client" && _state.value.connStatus != LanConnectionStatus.CONNECTED))) {
                    val now = System.currentTimeMillis()
                    if (now - lastProbeMs >= 1500L) {
                        lastProbeMs = now
                        val probeBytes = """{"app":"AreneRoyale","probe":1}""".toByteArray(Charsets.UTF_8)
                        for (tgt in collectProbeTargets()) {
                            runCatching {
                                activeSock.send(DatagramPacket(probeBytes, probeBytes.size, tgt, UDP_PORT))
                            }
                        }
                    }
                    runCatching {
                        val pkt = DatagramPacket(buf, buf.size)
                        activeSock.receive(pkt)
                        val txt = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                        val obj = JSONObject(txt)
                        if (obj.optString("app") == "AreneRoyale" && obj.has("ip")) {
                            val ip = obj.optString("ip").ifBlank { pkt.address.hostAddress ?: "" }
                            if (ip.isNotBlank() && ip != "127.0.0.1") {
                                val port = obj.optInt("p", TCP_PORT)
                                val item = DiscoveredLanHost(
                                    name = obj.optString("n", "Hôte"),
                                    hostIp = ip,
                                    port = port,
                                    joinCode = encodeJoinCode(ip, port),
                                    playerCount = obj.optInt("cnt", 1),
                                    mapName = obj.optString("map", ""),
                                    modeLabel = obj.optString("mode", ""),
                                    lastSeenMs = System.currentTimeMillis()
                                )
                                upsertDiscoveredHost(item)
                            }
                        }
                    }
                }
            } finally {
                runCatching { activeSock.close() }
                if (udpListenSocket === activeSock) udpListenSocket = null
            }
        }
    }

    private fun sendUdpProbeBurst() {
        scope.launch {
            runCatching {
                DatagramSocket().use { ds ->
                    ds.broadcast = true
                    val probeBytes = """{"app":"AreneRoyale","probe":1}""".toByteArray(Charsets.UTF_8)
                    for (tgt in collectProbeTargets()) {
                        runCatching {
                            ds.send(DatagramPacket(probeBytes, probeBytes.size, tgt, UDP_PORT))
                        }
                    }
                }
            }
        }
    }

    private fun buildBeaconJson(): String {
        val st = _state.value
        val ip = findLocalIp().also {
            if (it != st.hostIp && st.role == "host") {
                _state.value = _state.value.copy(hostIp = it, joinCode = encodeJoinCode(it, TCP_PORT))
            }
        }
        val mapName = GameCatalog.MAPS.getOrElse(st.roomCfg.mapIndex) { GameCatalog.MAPS[0] }.name
        val modeLbl = if (st.roomCfg.teamMode == 1) GameCatalog.TMODE_NAMES.getOrElse(st.roomCfg.teamRule) { "Équipes" } else "Solo"
        return JSONObject().apply {
            put("app", "AreneRoyale")
            put("n", localProfile.name)
            put("ip", ip)
            put("p", TCP_PORT)
            put("cnt", st.roster.size.coerceAtLeast(1))
            put("map", mapName)
            put("mode", modeLbl)
        }.toString()
    }

    private fun upsertDiscoveredHost(host: DiscoveredLanHost) {
        val now = System.currentTimeMillis()
        val cur = _state.value.discoveredHosts
            .filter { it.hostIp != host.hostIp && now - it.lastSeenMs < 7000L } + host
        _state.value = _state.value.copy(discoveredHosts = cur.sortedBy { it.name })
    }

    private fun collectBroadcastTargets(): List<InetAddress> {
        val set = LinkedHashSet<InetAddress>()
        runCatching { set.add(InetAddress.getByName("255.255.255.255")) }
        runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList()?.forEach { nif ->
                if (!nif.isUp || nif.isLoopback) return@forEach
                val nm = nif.name.lowercase()
                if (nm.startsWith("rmnet") || nm.startsWith("ccmni") || nm.startsWith("tun")) return@forEach
                nif.interfaceAddresses.forEach { ia ->
                    ia.broadcast?.let { set.add(it) }
                    val addr = ia.address
                    if (addr is Inet4Address) {
                        val b = addr.address.copyOf()
                        b[3] = 255.toByte()
                        runCatching { set.add(InetAddress.getByAddress(b)) }
                    }
                }
            }
        }
        return set.toList()
    }

    private fun collectProbeTargets(): List<InetAddress> {
        val set = LinkedHashSet<InetAddress>()
        set.addAll(collectBroadcastTargets())
        // Add DHCP gateway (Android Hotspot host IP e.g. 192.168.43.1) + subnet .1
        runCatching {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            @Suppress("DEPRECATION")
            val dhcp: DhcpInfo? = wm?.dhcpInfo
            if (dhcp != null && dhcp.gateway != 0) {
                val gw = intToInet4(dhcp.gateway)
                if (gw != null) set.add(gw)
            }
            if (dhcp != null && dhcp.serverAddress != 0) {
                val srv = intToInet4(dhcp.serverAddress)
                if (srv != null) set.add(srv)
            }
        }
        runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList()?.forEach { nif ->
                if (!nif.isUp || nif.isLoopback) return@forEach
                nif.inetAddresses.toList().forEach { addr ->
                    if (addr is Inet4Address) {
                        val b = addr.address.copyOf()
                        b[3] = 1
                        runCatching { set.add(InetAddress.getByAddress(b)) }
                    }
                }
            }
        }
        return set.toList()
    }

    private fun intToInet4(ipInt: Int): InetAddress? {
        val bytes = byteArrayOf(
            (ipInt and 0xFF).toByte(),
            ((ipInt ushr 8) and 0xFF).toByte(),
            ((ipInt ushr 16) and 0xFF).toByte(),
            ((ipInt ushr 24) and 0xFF).toByte()
        )
        return runCatching { InetAddress.getByAddress(bytes) }.getOrNull()
    }

    private fun registerNsdService(playerName: String, port: Int) {
        try {
            val mgr = (context.getSystemService(Context.NSD_SERVICE) as? NsdManager) ?: return
            nsdManager = mgr
            val info = NsdServiceInfo().apply {
                serviceName = "AreneRoyale_${playerName.take(12)}"
                serviceType = "_areneroyale._tcp."
                setPort(port)
            }
            val rl = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(s: NsdServiceInfo) {}
                override fun onRegistrationFailed(s: NsdServiceInfo, err: Int) {}
                override fun onServiceUnregistered(s: NsdServiceInfo) {}
                override fun onUnregistrationFailed(s: NsdServiceInfo, err: Int) {}
            }
            regListener = rl
            mgr.registerService(info, NsdManager.PROTOCOL_DNS_SD, rl)
        } catch (_: Exception) {
        }
    }

    private fun startNsdDiscovery() {
        try {
            discListener?.let { runCatching { nsdManager?.stopServiceDiscovery(it) } }
            discListener = null
            val mgr = (context.getSystemService(Context.NSD_SERVICE) as? NsdManager) ?: return
            nsdManager = mgr
            val dl = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {}
                override fun onServiceFound(service: NsdServiceInfo) {
                    if (!service.serviceType.contains("_areneroyale")) return
                    @Suppress("DEPRECATION")
                    mgr.resolveService(service, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(si: NsdServiceInfo, err: Int) {}
                        override fun onServiceResolved(si: NsdServiceInfo) {
                            @Suppress("DEPRECATION")
                            val ip = si.host?.hostAddress ?: return
                            val port = si.port
                            val host = DiscoveredLanHost(
                                name = si.serviceName.removePrefix("AreneRoyale_"),
                                hostIp = ip,
                                port = port,
                                joinCode = encodeJoinCode(ip, port),
                                lastSeenMs = System.currentTimeMillis()
                            )
                            upsertDiscoveredHost(host)
                        }
                    })
                }
                override fun onServiceLost(service: NsdServiceInfo) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, err: Int) {}
                override fun onStopDiscoveryFailed(serviceType: String, err: Int) {}
            }
            discListener = dl
            mgr.discoverServices("_areneroyale._tcp.", NsdManager.PROTOCOL_DNS_SD, dl)
        } catch (_: Exception) {
        }
    }

    private fun acquireMulticastLock() {
        runCatching {
            if (multicastLock == null) {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                multicastLock = wm?.createMulticastLock("AreneRoyaleLan")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (multicastLock?.isHeld == false) multicastLock?.acquire()
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        }
    }

    fun stopAll(sendLeave: Boolean = false) {
        manualDisconnect = true
        inMatch = false
        lastStartedSeed = -1L
        if (sendLeave) {
            val curRole = _state.value.role
            if (curRole == "client" && clientOut != null) {
                runCatching {
                    val bytes = (JSONObject().apply {
                        put("t", "leave")
                        put("cid", localCid)
                    }.toString() + "\n").toByteArray(Charsets.UTF_8)
                    synchronized(clientWriteLock) {
                        clientOut?.write(bytes)
                        clientOut?.flush()
                    }
                }
            } else if (curRole == "host" && (peerMap.isNotEmpty() || pendingPeers.isNotEmpty())) {
                val closedMsg = JSONObject().apply { put("t", "host_closed") }.toString()
                allActivePeers().forEach { peer ->
                    peer.sendLine(closedMsg)
                }
            }
        }
        acceptJob?.cancel(); acceptJob = null
        heartbeatJob?.cancel(); heartbeatJob = null
        udpBeaconJob?.cancel(); udpBeaconJob = null
        udpListenJob?.cancel(); udpListenJob = null
        clientJob?.cancel(); clientJob = null
        clientHeartbeatJob?.cancel(); clientHeartbeatJob = null

        runCatching { serverSocket?.close() }; serverSocket = null
        runCatching { clientSocket?.close() }; clientSocket = null
        runCatching { udpBeaconSocket?.close() }; udpBeaconSocket = null
        runCatching { udpListenSocket?.close() }; udpListenSocket = null
        clientOut = null
        allActivePeers().forEach {
            it.replaced.set(true)
            it.closeWriters()
            runCatching { it.socket.close() }
        }
        peerMap.clear()
        pendingPeers.clear()
        _state.value = _state.value.copy(rematch = LanRematchState())
        regListener?.let { runCatching { nsdManager?.unregisterService(it) } }; regListener = null
        discListener?.let { runCatching { nsdManager?.stopServiceDiscovery(it) } }; discListener = null
        releaseMulticastLock()
    }

    fun encodeJoinCode(ip: String, port: Int): String =
        "AR1." + Base64.encodeToString("$ip:$port".toByteArray(), Base64.NO_WRAP or Base64.URL_SAFE)

    private fun decodeJoinCodeOrIp(raw: String): Pair<String, Int>? {
        if (raw.startsWith("AR1.")) {
            return try {
                val decoded = String(Base64.decode(raw.removePrefix("AR1."), Base64.URL_SAFE), Charsets.UTF_8)
                val parts = decoded.split(":")
                parts[0] to (parts.getOrNull(1)?.toIntOrNull() ?: TCP_PORT)
            } catch (_: Exception) {
                null
            }
        }
        val parts = raw.split(":")
        if (parts[0].isNotBlank()) {
            return parts[0] to (parts.getOrNull(1)?.toIntOrNull() ?: TCP_PORT)
        }
        return null
    }

    private fun findLocalIp(): String {
        return try {
            val candidates = ArrayList<Pair<Int, String>>()
            val ifaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            for (nif in ifaces) {
                if (!nif.isUp || nif.isLoopback) continue
                val n = nif.name.lowercase()
                val ifaceBonus = when {
                    n.startsWith("ap") || n.startsWith("softap") || n.startsWith("swlan") -> 100
                    n.startsWith("wlan") || n.startsWith("wifi") -> 80
                    n.startsWith("eth") || n.startsWith("rndis") || n.startsWith("usb") -> 50
                    n.startsWith("rmnet") || n.startsWith("ccmni") || n.startsWith("pdp") -> -100
                    n.startsWith("tun") || n.startsWith("ppp") -> -120
                    else -> 10
                }
                for (addr in nif.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val host = addr.hostAddress ?: continue
                        val ipBonus = when {
                            host.startsWith("192.168.43.") -> 45
                            host.startsWith("192.168.") -> 35
                            host.startsWith("172.") -> 20
                            host.startsWith("10.") -> 15
                            else -> 0
                        }
                        candidates.add((ifaceBonus + ipBonus) to host)
                    }
                }
            }
            candidates.maxByOrNull { it.first }?.second ?: "127.0.0.1"
        } catch (_: Exception) {
            "127.0.0.1"
        }
    }

    // ---- JSON Serializers ----

    private fun serializeStartMatch(p: LanStartPayload): JSONObject = JSONObject().apply {
        put("t", "start_match")
        put("seed", p.seed)
        put("cfg", matchCfgToJson(p.matchCfg))
        put("humans", JSONArray().apply { p.humans.forEach { put(memberToJson(it)) } })
        put("bots", JSONArray().apply { p.bots.forEach { put(botToJson(it)) } })
    }

    private fun matchCfgToJson(c: MatchConfig): JSONObject = JSONObject().apply {
        put("map", c.mapIndex)
        put("tp", c.totalPlayers)
        put("tm", c.teamMode)
        put("lv", c.lives)
        put("tl", c.timeLimitSec)
        put("bd", c.botDifficulty)
        put("nt", c.numTeams)
        put("ts", JSONArray(c.teamSizes))
        put("tr", c.teamRule)
        put("fc", c.flagsCount)
        put("zn", c.zoneEnabled)
        put("cw", c.customStartWeapons)
        put("cg", c.cargoSpawnEnabled)
    }

    private fun jsonToMatchCfg(o: JSONObject): MatchConfig {
        val tsArr = o.optJSONArray("ts")
        val sizes = if (tsArr != null && tsArr.length() == 3) {
            listOf(tsArr.getInt(0).coerceIn(1, 6), tsArr.getInt(1).coerceIn(1, 6), tsArr.getInt(2).coerceIn(1, 6))
        } else listOf(2, 2, 2)
        return MatchConfig(
            mapIndex = o.optInt("map", 0).coerceIn(0, GameCatalog.MAPS.lastIndex),
            totalPlayers = o.optInt("tp", 6).coerceIn(2, 12),
            teamMode = o.optInt("tm", 0).coerceIn(0, 1),
            lives = o.optInt("lv", 1),
            timeLimitSec = o.optInt("tl", 0),
            botDifficulty = o.optInt("bd", 1).coerceIn(0, 3),
            numTeams = o.optInt("nt", 2).coerceIn(2, 3),
            teamSizes = sizes,
            teamRule = o.optInt("tr", 0).coerceIn(0, 3),
            flagsCount = o.optInt("fc", 3),
            myTeam = 0,
            zoneEnabled = o.optBoolean("zn", true),
            customStartWeapons = o.optBoolean("cw", false),
            cargoSpawnEnabled = o.optBoolean("cg", true)
        )
    }

    private fun memberToJson(m: LanRosterMember): JSONObject = JSONObject().apply {
        put("s", m.slot)
        put("cid", m.clientId)
        put("n", m.name)
        put("lv", m.level)
        put("team", m.team)
        put("rdy", m.ready)
        put("col", m.color)
        put("ch", m.charIndex)
        put("sw", m.startWeapon)
        put("mw", m.meleeWeapon)
        put("dual", m.dualPistol)
        put("nades", JSONArray(m.nades))
        put("xw", JSONArray(m.extraWeapons))
        put("look", JSONObject().apply {
            m.look.top?.let { put("top", it) }
            m.look.bottom?.let { put("bottom", it) }
            m.look.shoes?.let { put("shoes", it) }
            m.look.hair?.let { put("hair", it) }
            m.look.head?.let { put("head", it) }
            m.look.skin?.let { put("skin", it) }
        })
    }

    private fun jsonToMember(o: JSONObject, slotOverride: Int? = null, cidOverride: String? = null): LanRosterMember {
        val lkObj = o.optJSONObject("look")
        val look = if (lkObj != null) {
            LookConfig(
                top = if (lkObj.has("top")) lkObj.getInt("top") else null,
                bottom = if (lkObj.has("bottom")) lkObj.getInt("bottom") else null,
                shoes = if (lkObj.has("shoes")) lkObj.getInt("shoes") else null,
                hair = if (lkObj.has("hair")) lkObj.getInt("hair") else null,
                head = if (lkObj.has("head")) lkObj.getInt("head") else null,
                skin = if (lkObj.has("skin")) lkObj.getInt("skin") else null
            )
        } else LookConfig()
        val nArr = o.optJSONArray("nades")
        val nades = if (nArr != null) {
            (0 until minOf(nArr.length(), GameCatalog.MAX_NADES)).map { idx ->
                nArr.optInt(idx, 1).coerceIn(0, GameCatalog.GRENADES.lastIndex)
            }
        } else listOf(1, 1, 1)
        val xwArr = o.optJSONArray("xw")
        val extraW = (0..2).map { idx ->
            val raw = xwArr?.optInt(idx, -1) ?: -1
            if (raw < 0) -1 else raw.coerceIn(0, GameCatalog.WEAPON_STATS.lastIndex)
        }
        val level = o.optInt("lv", 1).coerceAtLeast(1)
        val rawStart = o.optInt("sw", 8)
        val rawMelee = o.optInt("mw", 14)
        val sanitized = GameCatalog.sanitizeLoadoutForLevel(
            LoadoutConfig(
                color = o.optInt("col", GameCatalog.CLOTH_COLORS[0]),
                startWeapon = if (rawStart < 0) -1 else rawStart.coerceIn(0, GameCatalog.WEAPON_STATS.lastIndex),
                meleeWeapon = if (rawMelee < 0) -1 else rawMelee.coerceIn(0, GameCatalog.WEAPON_STATS.lastIndex),
                charIndex = o.optInt("ch", 0).coerceIn(0, GameCatalog.CHAR_MODELS.lastIndex),
                look = look,
                dualPistol = o.optBoolean("dual", false),
                nades = nades,
                extraWeapons = extraW
            ),
            level
        )
        return LanRosterMember(
            slot = slotOverride ?: o.optInt("s", 0),
            clientId = cidOverride ?: o.optString("cid", ""),
            name = o.optString("n", "Joueur").take(16).ifBlank { "Joueur" },
            level = level,
            team = o.optInt("team", 0).coerceIn(0, 2),
            ready = o.optBoolean("rdy", false),
            color = sanitized.color,
            charIndex = sanitized.charIndex,
            look = sanitized.look,
            startWeapon = sanitized.startWeapon,
            meleeWeapon = sanitized.meleeWeapon,
            dualPistol = sanitized.dualPistol,
            nades = sanitized.nades,
            extraWeapons = sanitized.extraWeapons
        )
    }

    private fun botToJson(b: LanBotDef): JSONObject = JSONObject().apply {
        put("id", b.id)
        put("n", b.name)
        put("team", b.team)
        put("col", b.color)
        put("ch", b.charIndex)
        put("w", b.weaponId)
        put("mw", b.meleeId)
        put("look", JSONObject().apply {
            b.look.top?.let { put("top", it) }
            b.look.bottom?.let { put("bottom", it) }
        })
    }

    private fun jsonToBot(o: JSONObject): LanBotDef {
        val lkObj = o.optJSONObject("look")
        val look = if (lkObj != null) {
            LookConfig(
                top = if (lkObj.has("top")) lkObj.getInt("top") else null,
                bottom = if (lkObj.has("bottom")) lkObj.getInt("bottom") else null
            )
        } else LookConfig()
        return LanBotDef(
            id = o.optInt("id", 200),
            name = o.optString("n", "Bot"),
            team = o.optInt("team", 100),
            color = o.optInt("col", GameCatalog.CLOTH_COLORS[0]),
            charIndex = o.optInt("ch", 0).coerceIn(0, GameCatalog.CHAR_MODELS.lastIndex),
            look = look,
            weaponId = o.optInt("w", 8).coerceIn(0, GameCatalog.WEAPON_STATS.lastIndex),
            meleeId = o.optInt("mw", 14).coerceIn(0, GameCatalog.WEAPON_STATS.lastIndex)
        )
    }
}
