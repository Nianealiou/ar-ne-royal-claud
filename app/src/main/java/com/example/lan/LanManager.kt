package com.example.lan

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Base64
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.*
import java.util.concurrent.CopyOnWriteArrayList

data class LanRosterMember(
    val slot: Int,
    val name: String,
    val color: Int
)

data class DiscoveredLanHost(
    val name: String,
    val hostIp: String,
    val port: Int,
    val joinCode: String
)

data class LanUiState(
    val active: Boolean = false,
    val role: String = "menu", // menu, host, client
    val statusText: String = "",
    val hostIp: String = "",
    val port: Int = 19840,
    val joinCode: String = "",
    val botFill: Int = 4,
    val coopMode: Boolean = false,
    val roster: List<LanRosterMember> = emptyList(),
    val discoveredHosts: List<DiscoveredLanHost> = emptyList(),
    val errorText: String? = null
)

class LanManager(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(LanUiState())
    val state: StateFlow<LanUiState> = _state.asStateFlow()

    private var serverSocket: ServerSocket? = null
    private var clientSocket: Socket? = null
    private var clientWriter: PrintWriter? = null
    private val hostPeers = CopyOnWriteArrayList<PeerConn>()

    private var nsdManager: NsdManager? = null
    private var regListener: NsdManager.RegistrationListener? = null
    private var discListener: NsdManager.DiscoveryListener? = null

    var onMatchStartedByHost: ((seed: Long, botFill: Int, coop: Boolean, roster: List<LanRosterMember>) -> Unit)? = null
    var onNetworkPacket: ((JSONObject) -> Unit)? = null

    private data class PeerConn(val slot: Int, val socket: Socket, val writer: PrintWriter)

    fun setMenu() {
        stopAll()
        _state.value = LanUiState(role = "menu", hostIp = findLocalIp())
        startNsdDiscovery()
    }

    fun startHosting(myName: String, myColor: Int) {
        stopAll()
        val ip = findLocalIp()
        val port = 19840
        val joinCode = encodeJoinCode(ip, port)
        val self = LanRosterMember(0, myName, myColor)
        _state.value = LanUiState(
            active = true,
            role = "host",
            statusText = "Salle ouverte sur $ip:$port",
            hostIp = ip,
            port = port,
            joinCode = joinCode,
            roster = listOf(self)
        )

        scope.launch {
            try {
                val ss = ServerSocket(port)
                serverSocket = ss
                registerNsdService(myName, port)
                var nextSlot = 1
                while (!ss.isClosed) {
                    val sock = ss.accept()
                    val slot = nextSlot++
                    val writer = PrintWriter(sock.getOutputStream(), true)
                    val peer = PeerConn(slot, sock, writer)
                    hostPeers.add(peer)
                    launch { listenPeer(peer) }
                }
            } catch (e: Exception) {
                if (_state.value.active) {
                    _state.value = _state.value.copy(errorText = "Erreur serveur : ${e.message}")
                }
            }
        }
    }

    fun startClientBrowse() {
        stopAll()
        _state.value = LanUiState(
            active = true,
            role = "client",
            statusText = "Recherche de parties sur le Wi-Fi…",
            hostIp = findLocalIp()
        )
        startNsdDiscovery()
    }

    fun connectWithCodeOrIp(rawInput: String, myName: String, myColor: Int) {
        val parsed = decodeJoinCodeOrIp(rawInput.trim())
        if (parsed == null) {
            _state.value = _state.value.copy(errorText = "Code ou adresse IP:Port invalide")
            return
        }
        val (ip, port) = parsed
        _state.value = _state.value.copy(errorText = null, statusText = "Connexion à $ip:$port…")
        scope.launch {
            try {
                val sock = Socket()
                sock.connect(InetSocketAddress(ip, port), 5000)
                clientSocket = sock
                val writer = PrintWriter(sock.getOutputStream(), true)
                clientWriter = writer
                writer.println(JSONObject().apply {
                    put("t", "hello")
                    put("n", myName)
                    put("c", myColor)
                }.toString())
                _state.value = _state.value.copy(statusText = "Connecté ! En attente de l'hôte…")
                val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                while (true) {
                    val line = reader.readLine() ?: break
                    val msg = JSONObject(line)
                    handleIncomingOnClient(msg)
                }
            } catch (e: Exception) {
                _state.value = _state.value.copy(errorText = "Connexion impossible : ${e.message}")
            }
        }
    }

    fun updateBotFill(n: Int) {
        _state.value = _state.value.copy(botFill = n.coerceIn(0, 6))
    }

    fun updateCoop(coop: Boolean) {
        _state.value = _state.value.copy(coopMode = coop)
    }

    fun launchHostedMatch() {
        val st = _state.value
        if (st.role != "host") return
        val seed = System.currentTimeMillis()
        val pkt = JSONObject().apply {
            put("t", "start")
            put("seed", seed)
            put("bots", st.botFill)
            put("coop", st.coopMode)
            put("roster", JSONArray().apply {
                st.roster.forEach { m ->
                    put(JSONObject().apply { put("s", m.slot); put("n", m.name); put("c", m.color) })
                }
            })
        }
        broadcastFromHost(pkt)
        onMatchStartedByHost?.invoke(seed, st.botFill, st.coopMode, st.roster)
    }

    fun sendPacket(msg: JSONObject) {
        scope.launch {
            val line = msg.toString()
            if (_state.value.role == "host") {
                hostPeers.forEach { runCatching { it.writer.println(line) } }
            } else {
                runCatching { clientWriter?.println(line) }
            }
        }
    }

    private fun listenPeer(peer: PeerConn) {
        try {
            val reader = BufferedReader(InputStreamReader(peer.socket.getInputStream()))
            while (true) {
                val line = reader.readLine() ?: break
                val msg = JSONObject(line)
                if (msg.optString("t") == "hello") {
                    val m = LanRosterMember(peer.slot, msg.optString("n", "Joueur"), msg.optInt("c", 0x36E2FF))
                    val updated = _state.value.roster.filter { it.slot != peer.slot } + m
                    _state.value = _state.value.copy(roster = updated)
                    broadcastRoster()
                } else {
                    broadcastFromHost(msg, excludeSlot = peer.slot)
                    onNetworkPacket?.invoke(msg)
                }
            }
        } catch (_: Exception) {
        } finally {
            hostPeers.remove(peer)
            val updated = _state.value.roster.filter { it.slot != peer.slot }
            _state.value = _state.value.copy(roster = updated)
            broadcastRoster()
        }
    }

    private fun broadcastRoster() {
        val pkt = JSONObject().apply {
            put("t", "roster")
            put("list", JSONArray().apply {
                _state.value.roster.forEach { m ->
                    put(JSONObject().apply { put("s", m.slot); put("n", m.name); put("c", m.color) })
                }
            })
        }
        broadcastFromHost(pkt)
    }

    private fun broadcastFromHost(pkt: JSONObject, excludeSlot: Int = -1) {
        val str = pkt.toString()
        hostPeers.forEach { p ->
            if (p.slot != excludeSlot) runCatching { p.writer.println(str) }
        }
    }

    private fun handleIncomingOnClient(msg: JSONObject) {
        when (msg.optString("t")) {
            "roster" -> {
                val arr = msg.optJSONArray("list") ?: return
                val list = (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    LanRosterMember(o.getInt("s"), o.getString("n"), o.getInt("c"))
                }
                _state.value = _state.value.copy(roster = list)
            }
            "start" -> {
                val arr = msg.optJSONArray("roster")
                val list = if (arr != null) {
                    (0 until arr.length()).map { i ->
                        val o = arr.getJSONObject(i)
                        LanRosterMember(o.getInt("s"), o.getString("n"), o.getInt("c"))
                    }
                } else _state.value.roster
                onMatchStartedByHost?.invoke(
                    msg.optLong("seed", 1L),
                    msg.optInt("bots", 4),
                    msg.optBoolean("coop", false),
                    list
                )
            }
            else -> onNetworkPacket?.invoke(msg)
        }
    }

    private fun registerNsdService(playerName: String, port: Int) {
        try {
            val mgr = (context.getSystemService(Context.NSD_SERVICE) as? NsdManager) ?: return
            nsdManager = mgr
            val info = NsdServiceInfo().apply {
                serviceName = "AreneRoyale_$playerName"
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
                                joinCode = encodeJoinCode(ip, port)
                            )
                            val cur = _state.value.discoveredHosts.filter { it.hostIp != ip } + host
                            _state.value = _state.value.copy(discoveredHosts = cur)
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

    fun stopAll() {
        runCatching { serverSocket?.close() }; serverSocket = null
        runCatching { clientSocket?.close() }; clientSocket = null
        clientWriter = null
        hostPeers.forEach { runCatching { it.socket.close() } }
        hostPeers.clear()
        regListener?.let { runCatching { nsdManager?.unregisterService(it) } }; regListener = null
        discListener?.let { runCatching { nsdManager?.stopServiceDiscovery(it) } }; discListener = null
    }

    fun encodeJoinCode(ip: String, port: Int): String =
        "AR1." + Base64.encodeToString("$ip:$port".toByteArray(), Base64.NO_WRAP or Base64.URL_SAFE)

    private fun decodeJoinCodeOrIp(raw: String): Pair<String, Int>? {
        if (raw.startsWith("AR1.")) {
            return try {
                val decoded = String(Base64.decode(raw.removePrefix("AR1."), Base64.URL_SAFE), Charsets.UTF_8)
                val parts = decoded.split(":")
                parts[0] to (parts.getOrNull(1)?.toIntOrNull() ?: 19840)
            } catch (_: Exception) {
                null
            }
        }
        val parts = raw.split(":")
        if (parts[0].isNotBlank()) {
            return parts[0] to (parts.getOrNull(1)?.toIntOrNull() ?: 19840)
        }
        return null
    }

    private fun findLocalIp(): String {
        return try {
            NetworkInterface.getNetworkInterfaces().toList()
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { !it.isLoopbackAddress && it is Inet4Address }
                ?.hostAddress ?: "127.0.0.1"
        } catch (_: Exception) {
            "127.0.0.1"
        }
    }
}
