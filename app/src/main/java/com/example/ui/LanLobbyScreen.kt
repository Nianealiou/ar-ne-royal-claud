package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.*
import com.example.lan.LanConnectionStatus
import com.example.lan.LanRosterMember
import com.example.lan.LanUiState
import com.example.lan.QrGenerator

@Composable
fun LanScreen(
    lanState: LanUiState,
    profile: ProfileState,
    loadout: LoadoutConfig,
    selectedWeaponCat: String,
    onSelectWeaponCat: (String) -> Unit,
    onUpdateLoadout: ((LoadoutConfig) -> LoadoutConfig) -> Unit,
    onRandomizeLook: () -> Unit,
    onResetLook: () -> Unit,
    onHostStart: () -> Unit,
    onClientBrowse: () -> Unit,
    onConnectCode: (String) -> Unit,
    onRefreshReconnect: () -> Unit,
    onUpdateHostCfg: ((MatchConfig) -> MatchConfig) -> Unit,
    onSetSoloNoBots: (Boolean) -> Unit,
    onToggleReady: () -> Unit,
    onSelectMemberTeam: (clientId: String, team: Int) -> Unit,
    onLaunchMatch: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }
    val ctx = LocalContext.current
    var codeInput by remember { mutableStateOf("") }
    var hostTab by remember { mutableIntStateOf(0) } // 0=Configuration, 1=Personnage, 2=Partage QR

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFA120832), Color(0xFA241458))))
            .safeDrawingPadding()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header + Connection status pill + Refresh/Reconnect button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SlantedOptionButton("‹ Retour", false, "lan_back_button") { onBack() }
                Text(
                    text = "MULTIJOUEUR LAN",
                    fontFamily = BarlowDisplayFont,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    fontSize = 20.sp,
                    color = AreneColors.GoldYellow
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ConnectionStatusPill(lanState)
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(SlantedButtonShape(0.06f))
                        .background(AreneColors.CyanAccent.copy(alpha = 0.20f))
                        .border(1.2.dp, AreneColors.CyanAccent, SlantedButtonShape(0.06f))
                        .clickable(onClick = onRefreshReconnect)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("lan_refresh_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Actualiser ou reconnecter", tint = AreneColors.CyanAccent, modifier = Modifier.size(16.dp))
                        Text(
                            text = if (lanState.role == "client" && (lanState.connStatus == LanConnectionStatus.LOST || lanState.connStatus == LanConnectionStatus.RECONNECTING)) "Reconnecter" else "Actualiser",
                            fontFamily = BarlowDisplayFont,
                            fontWeight = FontWeight.Black,
                            fontStyle = FontStyle.Italic,
                            fontSize = 12.sp,
                            color = AreneColors.CyanAccent
                        )
                    }
                }
            }
        }

        // Main Body
        when (lanState.role) {
            "menu" -> {
                LanRoleMenuBody(
                    lanState = lanState,
                    onHostStart = onHostStart,
                    onClientBrowse = onClientBrowse,
                    onConnectCode = onConnectCode
                )
            }
            "host" -> {
                val nHumans = lanState.roster.size
                val botsAdded = if (lanState.roomCfg.teamMode == 1) {
                    val nT = lanState.roomCfg.numTeams.coerceIn(2, 3)
                    (0 until nT).sumOf { t ->
                        val sz = lanState.roomCfg.teamSizes.getOrElse(t) { 2 }.coerceIn(1, 4)
                        (sz - lanState.roster.count { it.team == t }).coerceAtLeast(0)
                    }
                } else {
                    if (lanState.soloNoBots) 0 else (lanState.roomCfg.totalPlayers - nHumans).coerceAtLeast(0)
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Left Pane: Tabs (Configuration / Personnage / Code & QR)
                    Column(
                        modifier = Modifier
                            .weight(1.45f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xCC0E0728))
                            .border(1.dp, AreneColors.CyanAccent.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SlantedOptionButton("1. Configuration", hostTab == 0, "lan_host_tab_cfg") { hostTab = 0 }
                            SlantedOptionButton("2. Personnage", hostTab == 1, "lan_host_tab_char") { hostTab = 1 }
                            SlantedOptionButton("QR / Code", hostTab == 2, "lan_host_tab_qr") { hostTab = 2 }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            when (hostTab) {
                                0 -> HostConfigPanel(
                                    cfg = lanState.roomCfg,
                                    soloNoBots = lanState.soloNoBots,
                                    humansCount = nHumans,
                                    botsCount = botsAdded,
                                    onUpdateCfg = onUpdateHostCfg,
                                    onSetSoloNoBots = onSetSoloNoBots
                                )
                                1 -> LanCharacterEditor(
                                    profile = profile,
                                    loadout = loadout,
                                    selectedWeaponCat = selectedWeaponCat,
                                    onSelectWeaponCat = onSelectWeaponCat,
                                    onUpdateLoadout = onUpdateLoadout,
                                    onRandomizeLook = onRandomizeLook,
                                    onResetLook = onResetLook
                                )
                                else -> HostShareQrPanel(ctx = ctx, lanState = lanState)
                            }
                        }
                    }

                    // Right Pane: Real-Time Roster + Ready + Launch Match
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(10.dp))
                            .background(AreneColors.CardViolet.copy(alpha = 0.88f))
                            .border(1.2.dp, AreneColors.GoldYellow.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SectionLabel("SALON (${lanState.roster.size} humain${if (lanState.roster.size > 1) "s" else ""} · +$botsAdded bot${if (botsAdded > 1) "s" else ""})")
                            }
                            lanState.roster.forEach { member ->
                                RosterMemberRow(
                                    member = member,
                                    isLocal = member.clientId == lanState.localClientId,
                                    isTeamMode = lanState.roomCfg.teamMode == 1,
                                    numTeams = lanState.roomCfg.numTeams.coerceIn(2, 3),
                                    canChangeTeam = true,
                                    onCycleTeam = {
                                        val nT = lanState.roomCfg.numTeams.coerceIn(2, 3)
                                        onSelectMemberTeam(member.clientId, (member.team + 1) % nT)
                                    }
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val readyCount = lanState.roster.count { it.ready }
                            if (!lanState.allReady) {
                                Text(
                                    text = "En attente que tous les joueurs soient Prêt ($readyCount/${lanState.roster.size})",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFFF8A80)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = onToggleReady,
                                    shape = SlantedButtonShape(0.05f),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (lanState.localReady) Color(0xFF1F7A3E) else AreneColors.MagentaHot,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier.weight(0.45f).height(50.dp).testTag("lan_ready_button")
                                ) {
                                    Text(
                                        text = if (lanState.localReady) "PRÊT ✓" else "PAS PRÊT",
                                        fontFamily = BarlowDisplayFont,
                                        fontWeight = FontWeight.Black,
                                        fontStyle = FontStyle.Italic,
                                        fontSize = 13.sp,
                                        maxLines = 1
                                    )
                                }
                                Button(
                                    onClick = onLaunchMatch,
                                    enabled = lanState.allReady && lanState.roster.isNotEmpty(),
                                    shape = SlantedButtonShape(0.05f),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AreneColors.HealthGreen,
                                        contentColor = Color(0xFF0A1F0E),
                                        disabledContainerColor = Color(0x44445566),
                                        disabledContentColor = Color.White.copy(alpha = 0.45f)
                                    ),
                                    modifier = Modifier.weight(0.55f).height(50.dp).testTag("lan_launch_button")
                                ) {
                                    Text(
                                        text = "▶ LANCER",
                                        fontFamily = BarlowDisplayFont,
                                        fontWeight = FontWeight.Black,
                                        fontStyle = FontStyle.Italic,
                                        fontSize = 16.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
            else -> {
                // Client (Invité) Role
                val isInRoom = lanState.connStatus == LanConnectionStatus.CONNECTED ||
                    (lanState.connStatus == LanConnectionStatus.RECONNECTING && lanState.roster.isNotEmpty())
                if (!isInRoom) {
                    ClientConnectPane(
                        lanState = lanState,
                        codeInput = codeInput,
                        onCodeChange = { codeInput = it },
                        onConnectCode = onConnectCode,
                        onRefreshReconnect = onRefreshReconnect
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Left Pane: Read-Only Host Config Summary + Guest Personnage Tab ONLY
                        Column(
                            modifier = Modifier
                                .weight(1.45f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xCC0E0728))
                                .border(1.dp, AreneColors.CyanAccent.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
                                .padding(10.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            GuestReadOnlyRoomCard(cfg = lanState.roomCfg, soloNoBots = lanState.soloNoBots)

                            if (lanState.roomCfg.teamMode == 1) {
                                val me = lanState.roster.firstOrNull { it.clientId == lanState.localClientId }
                                val myTeam = me?.team ?: 0
                                val nT = lanState.roomCfg.numTeams.coerceIn(2, 3)
                                LanRuleRow("Mon équipe") {
                                    for (t in 0 until nT) {
                                        SlantedOptionButton(
                                            text = "Équipe ${'A' + t}",
                                            selected = myTeam == t,
                                            tag = "lan_guest_team_$t"
                                        ) {
                                            onSelectMemberTeam(lanState.localClientId, t)
                                        }
                                    }
                                }
                            }

                            SectionLabel("PERSONNAGE & ÉQUIPEMENT (Niv. ${profile.level})")
                            LanCharacterEditor(
                                profile = profile,
                                loadout = loadout,
                                selectedWeaponCat = selectedWeaponCat,
                                onSelectWeaponCat = onSelectWeaponCat,
                                onUpdateLoadout = onUpdateLoadout,
                                onRandomizeLook = onRandomizeLook,
                                onResetLook = onResetLook
                            )
                        }

                        // Right Pane: Synchronized Player List + Ready / Cancel
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(10.dp))
                                .background(AreneColors.CardViolet.copy(alpha = 0.88f))
                                .border(1.2.dp, AreneColors.CyanAccent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                SectionLabel("JOUEURS DANS LE SALON (${lanState.roster.size})")
                                lanState.roster.forEach { member ->
                                    val isMe = member.clientId == lanState.localClientId
                                    RosterMemberRow(
                                        member = member,
                                        isLocal = isMe,
                                        isTeamMode = lanState.roomCfg.teamMode == 1,
                                        numTeams = lanState.roomCfg.numTeams.coerceIn(2, 3),
                                        canChangeTeam = isMe,
                                        onCycleTeam = {
                                            val nT = lanState.roomCfg.numTeams.coerceIn(2, 3)
                                            onSelectMemberTeam(member.clientId, (member.team + 1) % nT)
                                        }
                                    )
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = if (lanState.localReady) "Vous êtes Prêt · en attente de l'hôte…" else "Préparez votre perso puis appuyez sur Prêt",
                                    fontSize = 11.sp,
                                    color = if (lanState.localReady) Color(0xFF7BFF9F) else AreneColors.GoldYellow
                                )
                                Button(
                                    onClick = onToggleReady,
                                    shape = SlantedButtonShape(0.05f),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (lanState.localReady) AreneColors.MagentaHot else AreneColors.HealthGreen,
                                        contentColor = if (lanState.localReady) Color.White else Color(0xFF0A1F0E)
                                    ),
                                    modifier = Modifier.fillMaxWidth().height(52.dp).testTag("lan_ready_button")
                                ) {
                                    Text(
                                        text = if (lanState.localReady) "ANNULER PRÊT" else "✓ JE SUIS PRÊT",
                                        fontFamily = BarlowDisplayFont,
                                        fontWeight = FontWeight.Black,
                                        fontStyle = FontStyle.Italic,
                                        fontSize = 17.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectionStatusPill(lanState: LanUiState) {
    val (dotCol, label) = when {
        lanState.role == "host" && lanState.connStatus == LanConnectionStatus.CONNECTED ->
            Color(0xFF2EEA6C) to "Hôte · ${lanState.hostIp}"
        lanState.role == "client" && lanState.connStatus == LanConnectionStatus.CONNECTED ->
            Color(0xFF2EEA6C) to "Connecté à l'hôte"
        lanState.connStatus == LanConnectionStatus.RECONNECTING ->
            Color(0xFFFFB74D) to "Connexion perdue, reconnexion…"
        lanState.connStatus == LanConnectionStatus.CONNECTING ->
            AreneColors.CyanAccent to "Connexion en cours…"
        lanState.connStatus == LanConnectionStatus.LOST ->
            Color(0xFFFF5252) to "Connexion perdue"
        else ->
            Color(0xFF9AA3AD) to "Wi-Fi local (${lanState.hostIp})"
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xB80E0728))
            .border(1.dp, dotCol.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(dotCol)
        )
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun LanRoleMenuBody(
    lanState: LanUiState,
    onHostStart: () -> Unit,
    onClientBrowse: () -> Unit,
    onConnectCode: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)
        ) {
            Button(
                onClick = onHostStart,
                shape = SlantedButtonShape(0.05f),
                colors = ButtonDefaults.buttonColors(containerColor = AreneColors.GoldYellow, contentColor = Color(0xFF1A0B4A)),
                modifier = Modifier.weight(1f).height(64.dp).testTag("lan_host_button")
            ) {
                Text("CRÉER UNE SALLE (HÔTE)", fontFamily = BarlowDisplayFont, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, fontSize = 16.sp)
            }
            Button(
                onClick = onClientBrowse,
                shape = SlantedButtonShape(0.05f),
                colors = ButtonDefaults.buttonColors(containerColor = AreneColors.CyanAccent, contentColor = Color(0xFF10143A)),
                modifier = Modifier.weight(1f).height(64.dp).testTag("lan_join_button")
            ) {
                Text("REJOINDRE (INVITÉ)", fontFamily = BarlowDisplayFont, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, fontSize = 16.sp)
            }
        }

        if (lanState.discoveredHosts.isNotEmpty()) {
            SectionLabel("Parties détectées sur ce Wi-Fi / Point d'accès")
            lanState.discoveredHosts.forEach { host ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(AreneColors.CardViolet)
                        .border(1.2.dp, AreneColors.CyanAccent.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                        .clickable { onConnectCode(host.joinCode) }
                        .padding(12.dp)
                        .testTag("lan_menu_discovered_${host.hostIp}"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Wifi, contentDescription = null, tint = AreneColors.CyanAccent)
                        Column {
                            Text(host.name, fontFamily = BarlowDisplayFont, fontWeight = FontWeight.Black, color = AreneColors.GoldYellow, fontSize = 15.sp)
                            val info = listOfNotNull(
                                host.mapName.takeIf { it.isNotBlank() },
                                host.modeLabel.takeIf { it.isNotBlank() },
                                "${host.playerCount} joueur(s)"
                            ).joinToString(" · ")
                            Text(if (info.isNotBlank()) info else "${host.hostIp}:${host.port}", fontSize = 11.sp, color = Color.White.copy(alpha = 0.8f))
                        }
                    }
                    Text("REJOINDRE ›", fontFamily = BarlowDisplayFont, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, color = AreneColors.CyanAccent)
                }
            }
        } else {
            Text(
                text = "Astuce point d'accès : un téléphone active son partage de connexion (ou Wi-Fi commun) et crée une salle ; les autres se connectent au Wi-Fi puis rejoignent automatiquement sans Internet.",
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.78f)
            )
        }
    }
}

@Composable
private fun ClientConnectPane(
    lanState: LanUiState,
    codeInput: String,
    onCodeChange: (String) -> Unit,
    onConnectCode: (String) -> Unit,
    onRefreshReconnect: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(lanState.statusText, color = AreneColors.CyanAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        lanState.errorText?.let { err ->
            Text(err, color = Color(0xFFFF8A80), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }

        if (lanState.lastEndpoint.isNotBlank()) {
            Button(
                onClick = onRefreshReconnect,
                colors = ButtonDefaults.buttonColors(containerColor = AreneColors.GoldYellow, contentColor = Color(0xFF1A0B4A)),
                modifier = Modifier.height(48.dp).testTag("lan_reconnect_last_button")
            ) {
                Text("↻ RECONNECTER À ${lanState.lastEndpoint}", fontFamily = BarlowDisplayFont, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic)
            }
        }

        SectionLabel("Parties détectées sur le Wi-Fi (${lanState.discoveredHosts.size})")
        if (lanState.discoveredHosts.isEmpty()) {
            Text(
                text = "Aucune salle détectée pour le moment… Appuyez sur Actualiser ou entrez le code AR1. / IP:Port de l'hôte.",
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.75f)
            )
        } else {
            lanState.discoveredHosts.forEach { host ->
                Button(
                    onClick = { onConnectCode(host.joinCode) },
                    colors = ButtonDefaults.buttonColors(containerColor = AreneColors.BrightViolet),
                    modifier = Modifier.fillMaxWidth().height(52.dp).testTag("lan_discovered_${host.hostIp}")
                ) {
                    val details = listOfNotNull(
                        host.mapName.takeIf { it.isNotBlank() },
                        host.modeLabel.takeIf { it.isNotBlank() },
                        "${host.playerCount} j."
                    ).joinToString(" · ")
                    Text("Rejoindre ${host.name} (${host.hostIp}) ${if (details.isNotBlank()) "· $details" else ""}")
                }
            }
        }

        SectionLabel("Connexion manuelle (Code AR1. ou IP:Port)")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = codeInput,
                onValueChange = onCodeChange,
                placeholder = { Text("AR1.... ou 192.168.43.1:19840") },
                singleLine = true,
                modifier = Modifier.weight(1f).testTag("lan_code_input")
            )
            Button(
                onClick = { onConnectCode(codeInput) },
                modifier = Modifier.height(52.dp).testTag("lan_connect_button")
            ) { Text("Connecter") }
        }
    }
}

@Composable
private fun HostConfigPanel(
    cfg: MatchConfig,
    soloNoBots: Boolean,
    humansCount: Int,
    botsCount: Int,
    onUpdateCfg: ((MatchConfig) -> MatchConfig) -> Unit,
    onSetSoloNoBots: (Boolean) -> Unit
) {
    LanRuleRow("Carte / Terrain") {
        GameCatalog.MAPS.forEach { m ->
            SlantedOptionButton(m.name, cfg.mapIndex == m.id, "lan_cfg_map_${m.id}") {
                onUpdateCfg { it.copy(mapIndex = m.id) }
            }
        }
    }
    LanRuleRow("Mode") {
        SlantedOptionButton("Solo (FFA)", cfg.teamMode == 0, "lan_cfg_solo") {
            onUpdateCfg { it.copy(teamMode = 0) }
        }
        SlantedOptionButton("Par équipe", cfg.teamMode == 1, "lan_cfg_team") {
            onUpdateCfg { it.copy(teamMode = 1) }
        }
    }
    if (cfg.teamMode == 0) {
        LanRuleRow("Effectif & Bots") {
            SlantedOptionButton("Humains seuls (0 bot)", soloNoBots, "lan_cfg_humans_only") {
                onSetSoloNoBots(true)
            }
            listOf(2, 4, 6, 8, 9).forEach { n ->
                val active = !soloNoBots && cfg.totalPlayers == n
                SlantedOptionButton("$n places", active, "lan_cfg_total_$n") {
                    onSetSoloNoBots(false)
                    onUpdateCfg { it.copy(totalPlayers = n) }
                }
            }
        }
        Text(
            text = "Complément automatique : $humansCount humain(s) + $botsCount bot(s)",
            fontSize = 11.sp,
            color = AreneColors.CyanAccent
        )
    } else {
        LanRuleRow("Équipes") {
            listOf(2, 3).forEach { n ->
                SlantedOptionButton("$n équipes", cfg.numTeams == n, "lan_cfg_nt_$n") {
                    onUpdateCfg { it.copy(numTeams = n) }
                }
            }
        }
        LanRuleRow("Règle / Drapeaux") {
            GameCatalog.TMODE_NAMES.forEachIndexed { idx, name ->
                SlantedOptionButton(name, cfg.teamRule == idx, "lan_cfg_tm_$idx") {
                    onUpdateCfg { it.copy(teamRule = idx) }
                }
            }
        }
        if (cfg.teamRule > 0) {
            LanRuleRow("Nb drapeaux") {
                listOf(1, 3, 5, 7).forEach { f ->
                    SlantedOptionButton("$f", cfg.flagsCount == f, "lan_cfg_flags_$f") {
                        onUpdateCfg { it.copy(flagsCount = f) }
                    }
                }
            }
        }
        for (tIdx in 0 until cfg.numTeams.coerceIn(2, 3)) {
            LanRuleRow(GameCatalog.TEAM_NAMES[tIdx]) {
                listOf(1, 2, 3, 4).forEach { sz ->
                    SlantedOptionButton("$sz places", cfg.teamSizes[tIdx] == sz, "lan_cfg_t${tIdx}_$sz") {
                        onUpdateCfg { c ->
                            val nxt = c.teamSizes.toMutableList()
                            nxt[tIdx] = sz
                            c.copy(teamSizes = nxt)
                        }
                    }
                }
            }
        }
    }

    LanRuleRow("Vies") {
        listOf(1 to "1 (BR)", 3 to "3", 5 to "5", 10 to "10", 0 to "∞").forEach { (lv, lbl) ->
            SlantedOptionButton(lbl, cfg.lives == lv, "lan_cfg_lives_$lv") {
                onUpdateCfg { it.copy(lives = lv, zoneEnabled = (lv == 1), customStartWeapons = (lv != 1)) }
            }
        }
    }
    LanRuleRow("Temps limite") {
        listOf(0 to "Illimité", 120 to "2 min", 180 to "3 min", 300 to "5 min", 600 to "10 min").forEach { (sec, lbl) ->
            SlantedOptionButton(lbl, cfg.timeLimitSec == sec, "lan_cfg_time_$sec") {
                onUpdateCfg { it.copy(timeLimitSec = sec) }
            }
        }
    }
    LanRuleRow("Difficulté bots") {
        listOf("Facile", "Normal", "Difficile", "Expert").forEachIndexed { idx, lbl ->
            SlantedOptionButton(lbl, cfg.botDifficulty == idx, "lan_cfg_bot_$idx") {
                onUpdateCfg { it.copy(botDifficulty = idx) }
            }
        }
    }
    val activeMap = GameCatalog.MAPS.getOrElse(cfg.mapIndex) { GameCatalog.MAPS[0] }
    LanRuleRow("Cargo") {
        if (!activeMap.allowCargo) {
            SlantedOptionButton("Désactivé (${activeMap.name})", false, "lan_cfg_cargo_locked") { }
        } else {
            SlantedOptionButton("Activé", cfg.cargoSpawnEnabled, "lan_cfg_cargo_on") {
                onUpdateCfg { it.copy(cargoSpawnEnabled = true) }
            }
            SlantedOptionButton("Désactivé", !cfg.cargoSpawnEnabled, "lan_cfg_cargo_off") {
                onUpdateCfg { it.copy(cargoSpawnEnabled = false) }
            }
        }
    }
    LanRuleRow("Zone") {
        SlantedOptionButton("Activée", cfg.zoneEnabled, "lan_cfg_zone_on") {
            onUpdateCfg { it.copy(zoneEnabled = true) }
        }
        SlantedOptionButton("Désactivée", !cfg.zoneEnabled, "lan_cfg_zone_off") {
            onUpdateCfg { it.copy(zoneEnabled = false) }
        }
    }
    LanRuleRow("Armes départ") {
        SlantedOptionButton("Base", !cfg.customStartWeapons, "lan_cfg_w_base") {
            onUpdateCfg { it.copy(customStartWeapons = false) }
        }
        SlantedOptionButton("Libres / Perso", cfg.customStartWeapons, "lan_cfg_w_custom") {
            onUpdateCfg { it.copy(customStartWeapons = true) }
        }
    }
}

@Composable
private fun GuestReadOnlyRoomCard(cfg: MatchConfig, soloNoBots: Boolean) {
    val mapName = GameCatalog.MAPS.getOrElse(cfg.mapIndex) { GameCatalog.MAPS[0] }.name
    val modeName = if (cfg.teamMode == 1) {
        "${cfg.numTeams} équipes · ${GameCatalog.TMODE_NAMES.getOrElse(cfg.teamRule) { "Combat" }}"
    } else {
        if (soloNoBots) "Solo (Humains seuls)" else "Solo (${cfg.totalPlayers} places)"
    }
    val livesTxt = if (cfg.lives == 0) "∞ vies" else "${cfg.lives} vie(s)"
    val timeTxt = if (cfg.timeLimitSec == 0) "Temps illimité" else "${cfg.timeLimitSec / 60} min"
    val cargoTxt = if (cfg.effectiveCargo) "Cargo ON" else "Cargo OFF"
    val zoneTxt = if (cfg.zoneEnabled) "Zone ON" else "Zone OFF"
    val armTxt = if (cfg.customStartWeapons) "Armes libres" else "Armes de base"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(AreneColors.CardViolet.copy(alpha = 0.72f))
            .border(1.dp, AreneColors.GoldYellow.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .padding(10.dp)
            .testTag("lan_guest_readonly_cfg"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = "RÈGLES DE L'HÔTE (LECTURE SEULE)",
            fontFamily = BarlowDisplayFont,
            fontWeight = FontWeight.Black,
            fontStyle = FontStyle.Italic,
            fontSize = 12.sp,
            color = AreneColors.GoldYellow
        )
        Text("Terrain : $mapName · Mode : $modeName", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Text("$livesTxt · $timeTxt · $cargoTxt · $zoneTxt · $armTxt", fontSize = 11.sp, color = AreneColors.CyanAccent)
    }
}

@Composable
private fun HostShareQrPanel(ctx: Context, lanState: LanUiState) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Les joueurs sur le même Wi-Fi ou point d'accès voient la partie automatiquement, ou peuvent utiliser ce QR Code / Code :",
            fontSize = 12.sp,
            color = Color.White.copy(alpha = 0.85f)
        )
        val qrBmp = remember(lanState.joinCode) {
            if (lanState.joinCode.isNotBlank()) QrGenerator.generateBitmap(lanState.joinCode, 280) else null
        }
        qrBmp?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "QR Code de connexion LAN",
                modifier = Modifier.size(160.dp).background(Color.White).padding(6.dp)
            )
        }
        Text("IP locale : ${lanState.hostIp}:${lanState.port}", fontSize = 12.sp, color = AreneColors.CyanAccent, fontWeight = FontWeight.Bold)
        Text(lanState.joinCode, fontSize = 11.sp, color = AreneColors.GoldYellow)
        OutlinedButton(
            onClick = {
                val cb = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("Arène Royale LAN", lanState.joinCode))
                Toast.makeText(ctx, "Code copié !", Toast.LENGTH_SHORT).show()
            },
            modifier = Modifier.testTag("lan_copy_code_button")
        ) {
            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Copier le code", fontSize = 12.sp)
        }
    }
}

@Composable
private fun RosterMemberRow(
    member: LanRosterMember,
    isLocal: Boolean,
    isTeamMode: Boolean,
    numTeams: Int,
    canChangeTeam: Boolean,
    onCycleTeam: () -> Unit
) {
    val statusCol = if (member.ready) Color(0xFF2EEA6C) else Color(0xFFFF4444)
    val teamCol = Color((GameCatalog.TEAM_COLORS.getOrElse(member.team) { 0x3B82F6 }) or 0xFF000000.toInt())
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (isLocal) AreneColors.GoldYellow.copy(alpha = 0.16f) else Color(0x66090418))
            .border(1.dp, if (member.ready) statusCol.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 7.dp)
            .testTag("lan_roster_member_${member.slot}"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(statusCol)
                    .border(1.dp, Color.White, CircleShape)
            )
            Column(modifier = Modifier.weight(1f)) {
                val tagSuffix = buildString {
                    if (member.slot == 0) append(" (Hôte)")
                    if (isLocal) append(" · Vous")
                }
                Text(
                    text = "${member.name}$tagSuffix",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isLocal) AreneColors.GoldYellow else Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Niv. ${member.level} · ${if (member.ready) "Prêt" else "Pas prêt"}",
                    fontSize = 10.sp,
                    color = if (member.ready) Color(0xFF9EFFBE) else Color(0xFFFF9E9E)
                )
            }
        }

        if (isTeamMode && numTeams >= 2) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(teamCol.copy(alpha = 0.28f))
                    .border(1.dp, teamCol, RoundedCornerShape(6.dp))
                    .clickable(enabled = canChangeTeam, onClick = onCycleTeam)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .testTag("lan_member_team_${member.slot}")
            ) {
                Text(
                    text = "Éq. ${'A' + member.team}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black,
                    color = Color.White
                )
            }
        }
    }
}

@Composable
private fun LanCharacterEditor(
    profile: ProfileState,
    loadout: LoadoutConfig,
    selectedWeaponCat: String,
    onSelectWeaponCat: (String) -> Unit,
    onUpdateLoadout: ((LoadoutConfig) -> LoadoutConfig) -> Unit,
    onRandomizeLook: () -> Unit,
    onResetLook: () -> Unit
) {
    var selectedPart by remember { mutableStateOf("top") }

    SectionLabel("Modèle & Tenue")
    FlowOptionRow {
        GameCatalog.CHAR_MODELS.forEach { cm ->
            SlantedOptionButton(cm.name, loadout.charIndex == cm.id, "lan_char_${cm.id}") {
                onUpdateLoadout { it.copy(charIndex = cm.id) }
            }
        }
    }
    val parts = listOf("top" to "Haut", "bottom" to "Bas", "shoes" to "Chaussures", "hair" to "Cheveux", "head" to "Casque", "skin" to "Peau")
    FlowOptionRow {
        parts.forEach { (key, lbl) ->
            SlantedOptionButton(lbl, selectedPart == key, "lan_part_$key") { selectedPart = key }
        }
    }
    val palette = when (selectedPart) {
        "hair" -> GameCatalog.HAIR_COLORS
        "shoes" -> GameCatalog.SHOE_COLORS
        "skin" -> GameCatalog.SKIN_COLORS
        else -> GameCatalog.CLOTH_COLORS
    }
    val activeCol = when (selectedPart) {
        "top" -> loadout.look.top
        "bottom" -> loadout.look.bottom
        "shoes" -> loadout.look.shoes
        "hair" -> loadout.look.hair
        "head" -> loadout.look.head
        else -> loadout.look.skin
    }
    FlowOptionRow {
        palette.forEach { hex ->
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color(hex or 0xFF000000.toInt()))
                    .border(if (activeCol == hex) 3.dp else 1.dp, if (activeCol == hex) Color.White else Color.White.copy(alpha = 0.3f), CircleShape)
                    .clickable {
                        onUpdateLoadout { ld ->
                            val lk = ld.look
                            val updated = when (selectedPart) {
                                "top" -> lk.copy(top = hex)
                                "bottom" -> lk.copy(bottom = hex)
                                "shoes" -> lk.copy(shoes = hex)
                                "hair" -> lk.copy(hair = hex)
                                "head" -> lk.copy(head = hex)
                                else -> lk.copy(skin = hex)
                            }
                            ld.copy(look = updated, color = updated.top ?: ld.color)
                        }
                    }
            )
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SlantedOptionButton("Aléatoire", false, "lan_look_rand") { onRandomizeLook() }
        SlantedOptionButton("Réinit.", false, "lan_look_reset") { onResetLook() }
    }

    SectionLabel("Armes (débloquées Niv. ${profile.level})")
    FlowOptionRow {
        GameCatalog.CATEGORIES.forEach { cat ->
            SlantedOptionButton(cat, selectedWeaponCat == cat, "lan_wcat_$cat") { onSelectWeaponCat(cat) }
        }
    }
    val isMeleeCat = selectedWeaponCat == "Couteau"
    val weaponsInCat = GameCatalog.WEAPON_STATS.filter { it.cat == selectedWeaponCat }
    FlowOptionRow {
        SlantedOptionButton(
            text = "Vide",
            selected = if (isMeleeCat) loadout.meleeWeapon < 0 else loadout.startWeapon < 0,
            tag = "lan_weapon_empty"
        ) {
            onUpdateLoadout { ld ->
                if (isMeleeCat) ld.copy(meleeWeapon = -1) else ld.copy(startWeapon = -1, dualPistol = false)
            }
        }
        weaponsInCat.forEach { w ->
            val unlocked = GameCatalog.isWeaponUnlocked(w.id, profile.level)
            val reqLv = GameCatalog.weaponUnlockLevel(w.id)
            val on = if (w.isMelee) loadout.meleeWeapon == w.id else loadout.startWeapon == w.id
            Column(
                modifier = Modifier
                    .width(108.dp)
                    .alpha(if (unlocked) 1f else 0.55f)
                    .background(if (on) AreneColors.GoldYellow else AreneColors.CardViolet)
                    .border(1.5.dp, if (unlocked) Color(w.rarityColorHex) else Color.White.copy(alpha = 0.25f))
                    .clickable(enabled = unlocked) {
                        onUpdateLoadout { ld ->
                            if (w.isMelee) ld.copy(meleeWeapon = w.id)
                            else ld.copy(startWeapon = w.id, dualPistol = ld.dualPistol && w.cat == "Pistolet")
                        }
                    }
                    .padding(6.dp)
                    .testTag("lan_weapon_${w.id}")
            ) {
                Text(w.name, fontFamily = BarlowDisplayFont, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, fontSize = 11.sp, color = if (on) Color(0xFF1A0B4A) else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (unlocked) "DMG ${w.dmg.toInt()}" else "🔒 Niv. $reqLv", fontSize = 10.sp, color = if (on) Color(0xFF1A0B4A) else if (unlocked) AreneColors.CyanAccent else Color(0xFFFFB74D))
            }
        }
    }
    if (GameCatalog.WEAPON_STATS.getOrNull(loadout.startWeapon)?.cat == "Pistolet") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SlantedOptionButton("Pistolet simple", !loadout.dualPistol, "lan_dual_off") { onUpdateLoadout { it.copy(dualPistol = false) } }
            SlantedOptionButton("Double pistolet", loadout.dualPistol, "lan_dual_on") { onUpdateLoadout { it.copy(dualPistol = true) } }
        }
    }

    SectionLabel("Grenades (${loadout.nades.size}/${GameCatalog.MAX_NADES})")
    FlowOptionRow {
        SlantedOptionButton("Vider (0)", loadout.nades.isEmpty(), "lan_nade_clear") {
            onUpdateLoadout { it.copy(nades = emptyList()) }
        }
        GameCatalog.GRENADES.forEach { g ->
            val unlocked = GameCatalog.isGrenadeUnlocked(g.id, profile.level)
            val reqLv = GameCatalog.grenadeUnlockLevel(g.id)
            val cnt = loadout.nades.count { it == g.id }
            SlantedOptionButton(
                text = if (unlocked) "+ ${g.name} ($cnt)" else "🔒 ${g.name} (N.$reqLv)",
                selected = unlocked && cnt > 0,
                tag = "lan_nade_${g.id}"
            ) {
                if (unlocked && loadout.nades.size < GameCatalog.MAX_NADES) {
                    onUpdateLoadout { it.copy(nades = it.nades + g.id) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LanRuleRow(label: String, content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            fontFamily = BarlowDisplayFont,
            fontWeight = FontWeight.Black,
            fontStyle = FontStyle.Italic,
            fontSize = 12.sp,
            color = AreneColors.CyanAccent,
            modifier = Modifier.width(102.dp)
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            content()
        }
    }
}
