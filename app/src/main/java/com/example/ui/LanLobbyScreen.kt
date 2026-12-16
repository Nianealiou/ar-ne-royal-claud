package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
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
import kotlin.math.roundToInt

private enum class LanRoomTab(val label: String, val tag: String) {
    CHARACTER("Personnage", "lan_tab_character"),
    OUTFIT("Tenue", "lan_tab_outfit"),
    WEAPONS("Armes", "lan_tab_weapons"),
    GRENADES("Grenades", "lan_tab_grenades"),
    CONFIG("Configuration", "lan_tab_config"),
    PLAYERS("Joueurs", "lan_tab_players")
}

@Composable
fun LanScreen(
    lanState: LanUiState,
    profile: ProfileState,
    loadout: LoadoutConfig,
    selectedCustTab: Int,
    selectedWeaponCat: String,
    onRenameProfile: (String) -> Unit,
    onSelectCustTab: (Int) -> Unit,
    onSelectWeaponCat: (String) -> Unit,
    onUpdateLoadout: ((LoadoutConfig) -> LoadoutConfig) -> Unit,
    onRandomizeLook: () -> Unit,
    onResetLook: () -> Unit,
    onOrbitCharacter: (Float) -> Unit,
    onUpdateShowcaseView: (offsetRight: Float, orbitZoom: Float) -> Unit,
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
    val avatarColor = Color((loadout.look.top ?: loadout.color) or 0xFF000000.toInt())
    var codeInput by remember { mutableStateOf("") }
    var selectedPart by remember { mutableStateOf("top") }
    var targetGunSlot by remember { mutableIntStateOf(1) }
    var focusedNadeId by remember { mutableIntStateOf(loadout.nades.firstOrNull() ?: 1) }
    var inspectedWeapon by remember { mutableStateOf<WeaponStat?>(null) }
    var isFull3DPreview by remember { mutableStateOf(false) }
    var showcaseZoom by remember { mutableFloatStateOf(3.25f) }

    val isClientInRoom = lanState.role == "client" && (
        lanState.connStatus == LanConnectionStatus.CONNECTED ||
            (lanState.connStatus == LanConnectionStatus.RECONNECTING && lanState.roster.isNotEmpty())
        )
    val in3DRoom = (lanState.role == "host") || isClientInRoom
    val isHost = lanState.role == "host"

    // Default tab when entering the room: Host starts on Configuration, Guest on Personnage
    var activeTab by remember(lanState.role) {
        mutableStateOf(if (lanState.role == "host") LanRoomTab.CONFIG else LanRoomTab.CHARACTER)
    }

    // Reset full 3D preview when leaving room
    LaunchedEffect(in3DRoom) {
        if (!in3DRoom) isFull3DPreview = false
    }

    // Keep 3D character framed in the unobstructed left viewport (or centered when full 3D preview)
    LaunchedEffect(in3DRoom, isFull3DPreview, showcaseZoom) {
        if (in3DRoom) {
            val offsetRight = if (isFull3DPreview) 0f else 0.56f
            val effectiveZoom = if (isFull3DPreview) {
                (showcaseZoom - 0.15f).coerceAtLeast(2.65f)
            } else {
                showcaseZoom
            }
            onUpdateShowcaseView(offsetRight, effectiveZoom)
        } else {
            onUpdateShowcaseView(0.24f, 3.8f)
        }
    }

    inspectedWeapon?.let { w ->
        WeaponDetailDialog(weapon = w, profileLevel = profile.level) {
            inspectedWeapon = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (!in3DRoom) Modifier.background(Color(0xB80E0728)) else Modifier
            )
            .safeDrawingPadding()
    ) {
        // 1. Dedicated Top Header Bar (never overlapped by content below)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(AreneColors.DeepViolet.copy(alpha = 0.94f), AreneColors.DeepViolet.copy(alpha = 0.48f))))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(SlantedButtonShape(0.06f))
                        .background(AreneColors.CardViolet)
                        .border(1.2.dp, Color.White.copy(alpha = 0.35f), SlantedButtonShape(0.06f))
                        .clickable { onBack() }
                        .padding(horizontal = 13.dp, vertical = 10.dp)
                        .testTag("lan_back_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "‹ Retour",
                        fontFamily = BarlowDisplayFont,
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic,
                        fontSize = 13.sp,
                        color = Color.White,
                        maxLines = 1
                    )
                }

                Text(
                    text = when {
                        isHost -> "LAN · HÔTE"
                        isClientInRoom -> "LAN · INVITÉ"
                        else -> "MULTIJOUEUR LAN"
                    },
                    fontFamily = BarlowDisplayFont,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    fontSize = 15.sp,
                    color = AreneColors.GoldYellow,
                    maxLines = 1
                )

                ConnectionStatusPill(lanState)

                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(SlantedButtonShape(0.06f))
                        .background(AreneColors.CyanAccent.copy(alpha = 0.20f))
                        .border(1.2.dp, AreneColors.CyanAccent, SlantedButtonShape(0.06f))
                        .clickable(onClick = onRefreshReconnect)
                        .padding(horizontal = 11.dp, vertical = 8.dp)
                        .testTag("lan_refresh_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "Actualiser ou reconnecter",
                            tint = AreneColors.CyanAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (lanState.role == "client" && (lanState.connStatus == LanConnectionStatus.LOST || lanState.connStatus == LanConnectionStatus.RECONNECTING)) "Reconnecter" else "Actualiser",
                            fontFamily = BarlowDisplayFont,
                            fontWeight = FontWeight.Black,
                            fontStyle = FontStyle.Italic,
                            fontSize = 12.sp,
                            color = AreneColors.CyanAccent,
                            maxLines = 1
                        )
                    }
                }
            }

            ProfileBadgePill(
                profile = profile,
                avatarColor = avatarColor,
                onRenameProfile = onRenameProfile
            )
        }

        // 2. Main Body Area (strictly below Top Bar -> zero top-bar collision)
        if (!in3DRoom) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                if (lanState.role == "menu") {
                    LanRoleMenuBody(
                        lanState = lanState,
                        onHostStart = onHostStart,
                        onClientBrowse = onClientBrowse,
                        onConnectCode = onConnectCode
                    )
                } else {
                    ClientConnectPane(
                        lanState = lanState,
                        codeInput = codeInput,
                        onCodeChange = { codeInput = it },
                        onConnectCode = onConnectCode,
                        onRefreshReconnect = onRefreshReconnect
                    )
                }
            }
        } else {
            val nHumans = lanState.roster.size
            val botsAdded = if (lanState.roomCfg.teamMode == 1) {
                val nT = lanState.roomCfg.numTeams.coerceIn(2, 3)
                (0 until nT).sumOf { t ->
                    val sz = lanState.roomCfg.teamSizes.getOrElse(t) { 2 }.coerceIn(1, 6)
                    (sz - lanState.roster.count { it.team == t }).coerceAtLeast(0)
                }
            } else {
                if (lanState.soloNoBots) 0 else (lanState.roomCfg.totalPlayers - nHumans).coerceAtLeast(0)
            }
            val readyCount = lanState.roster.count { it.ready }
            val hasOtherPlayer = lanState.roster.size >= 2
            val canLaunch = hasOtherPlayer && lanState.allReady

            if (isFull3DPreview) {
                // Full-screen unobstructed 3D inspection mode with single clean bottom control bar
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                onOrbitCharacter(dragAmount.x * 0.01f)
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.Bottom
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(AreneColors.GoldYellow)
                                    .clickable { isFull3DPreview = false }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .testTag("lan_preview_3d_toggle"),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.Tune, contentDescription = "Ouvrir les onglets", tint = Color(0xFF1A0B4A), modifier = Modifier.size(18.dp))
                                    Text(
                                        text = "Ouvrir menu",
                                        fontFamily = BarlowDisplayFont,
                                        fontWeight = FontWeight.Black,
                                        fontStyle = FontStyle.Italic,
                                        fontSize = 13.sp,
                                        color = Color(0xFF1A0B4A)
                                    )
                                }
                            }
                            SmallZoomButton(Icons.Default.ZoomIn, "Zoomer", "lan_zoom_in") {
                                showcaseZoom = (showcaseZoom - 0.3f).coerceAtLeast(2.65f)
                            }
                            SmallZoomButton(Icons.Default.ZoomOut, "Dézoomer", "lan_zoom_out") {
                                showcaseZoom = (showcaseZoom + 0.3f).coerceAtMost(4.8f)
                            }
                        }

                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(AreneColors.DeepViolet.copy(alpha = 0.88f))
                                .border(1.2.dp, AreneColors.GoldYellow.copy(alpha = 0.50f), RoundedCornerShape(12.dp))
                                .padding(6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = onToggleReady,
                                shape = SlantedButtonShape(0.05f),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (lanState.localReady) AreneColors.MagentaHot else AreneColors.HealthGreen,
                                    contentColor = if (lanState.localReady) Color.White else Color(0xFF0A1F0E)
                                ),
                                modifier = Modifier.height(48.dp).testTag("lan_floating_ready_button")
                            ) {
                                Text(
                                    text = if (lanState.localReady) "ANNULER" else "✓ PRÊT",
                                    fontFamily = BarlowDisplayFont,
                                    fontWeight = FontWeight.Black,
                                    fontStyle = FontStyle.Italic,
                                    fontSize = 14.sp
                                )
                            }
                            if (isHost) {
                                Button(
                                    onClick = onLaunchMatch,
                                    enabled = canLaunch,
                                    shape = SlantedButtonShape(0.05f),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AreneColors.GoldYellow,
                                        contentColor = Color(0xFF1A0B4A),
                                        disabledContainerColor = Color(0x44445566),
                                        disabledContentColor = Color.White.copy(alpha = 0.45f)
                                    ),
                                    modifier = Modifier.height(48.dp).testTag("lan_floating_launch_button")
                                ) {
                                    Text(
                                        text = "▶ LANCER ($readyCount/$nHumans)",
                                        fontFamily = BarlowDisplayFont,
                                        fontWeight = FontWeight.Black,
                                        fontStyle = FontStyle.Italic,
                                        fontSize = 14.sp
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // Split View: Unobstructed 3D Character Stage (Left ~36%) + Exclusive Single-Tab Panel (Right ~64%)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // LEFT STAGE: Live 3D Character + Compact Top Summary & Bottom Camera Controls (zero panel overlap)
                    Column(
                        modifier = Modifier
                            .weight(0.36f)
                            .fillMaxHeight()
                            .pointerInput(Unit) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    onOrbitCharacter(dragAmount.x * 0.01f)
                                }
                            }
                            .padding(vertical = 4.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            GuestCompactStatusStrip(cfg = lanState.roomCfg, soloNoBots = lanState.soloNoBots, humansCount = nHumans)
                            Text(
                                text = "Glissez pour tourner · $readyCount/$nHumans prêt(s)",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White.copy(alpha = 0.78f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0x88090418))
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xCC11092B))
                                    .border(1.dp, AreneColors.CyanAccent.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                    .clickable { isFull3DPreview = true }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .testTag("lan_preview_3d_toggle"),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.Visibility, contentDescription = "Vue 3D plein écran", tint = AreneColors.CyanAccent, modifier = Modifier.size(16.dp))
                                    Text(
                                        text = "Vue 3D",
                                        fontFamily = BarlowDisplayFont,
                                        fontWeight = FontWeight.Black,
                                        fontStyle = FontStyle.Italic,
                                        fontSize = 11.sp,
                                        color = Color.White,
                                        maxLines = 1
                                    )
                                }
                            }
                            SmallZoomButton(Icons.Default.ZoomIn, "Zoomer sur le personnage", "lan_zoom_in") {
                                showcaseZoom = (showcaseZoom - 0.3f).coerceAtLeast(2.65f)
                            }
                            SmallZoomButton(Icons.Default.ZoomOut, "Dézoomer le personnage", "lan_zoom_out") {
                                showcaseZoom = (showcaseZoom + 0.3f).coerceAtMost(4.8f)
                            }
                        }
                    }

                    // RIGHT PANEL: 100% Exclusive Active Tab + Smooth Vertical Scroll + Pinned Ready/Launch Footer
                    Column(
                        modifier = Modifier
                            .weight(0.64f)
                            .widthIn(max = 600.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(12.dp))
                            .background(AreneColors.DeepViolet.copy(alpha = 0.88f))
                            .border(
                                1.5.dp,
                                if (isHost) AreneColors.GoldYellow.copy(alpha = 0.55f) else AreneColors.CyanAccent.copy(alpha = 0.55f),
                                RoundedCornerShape(12.dp)
                            )
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Single Exclusive Tab Bar (Personnage · Tenue · Armes · Grenades · Configuration · Joueurs)
                        val tabScroll = rememberScrollState()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(tabScroll),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LanRoomTab.entries.forEach { tab ->
                                val selected = activeTab == tab
                                val badgeLabel = if (tab == LanRoomTab.PLAYERS) "${tab.label} ($nHumans)" else tab.label
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clip(SlantedButtonShape(0.06f))
                                        .background(if (selected) AreneColors.GoldYellow else AreneColors.CardViolet)
                                        .border(
                                            width = 1.2.dp,
                                            color = if (selected) Color.White else Color.White.copy(alpha = 0.18f),
                                            shape = SlantedButtonShape(0.06f)
                                        )
                                        .clickable { activeTab = tab }
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                        .testTag(tab.tag),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = badgeLabel,
                                        fontFamily = BarlowDisplayFont,
                                        fontWeight = FontWeight.Black,
                                        fontStyle = FontStyle.Italic,
                                        fontSize = 12.sp,
                                        color = if (selected) Color(0xFF1A0B4A) else Color.White,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))

                        // Active Tab Content (100% exclusive: all other panels unmounted, smooth vertical scroll)
                        val panelScrollState = rememberScrollState()
                        LaunchedEffect(activeTab) {
                            panelScrollState.scrollTo(0)
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .verticalScroll(panelScrollState)
                                .padding(end = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            when (activeTab) {
                                LanRoomTab.CHARACTER -> LanCharacterTabContent(
                                    profile = profile,
                                    loadout = loadout,
                                    onUpdateLoadout = onUpdateLoadout,
                                    onRandomize = onRandomizeLook,
                                    onReset = onResetLook
                                )

                                LanRoomTab.OUTFIT -> LanOutfitTabContent(
                                    loadout = loadout,
                                    selectedPart = selectedPart,
                                    onSelectPart = { selectedPart = it },
                                    onUpdateLoadout = onUpdateLoadout,
                                    onRandomize = onRandomizeLook,
                                    onReset = onResetLook
                                )

                                LanRoomTab.WEAPONS -> LanWeaponsTabContent(
                                    profile = profile,
                                    loadout = loadout,
                                    customStartWeapons = lanState.roomCfg.customStartWeapons,
                                    selectedWeaponCat = selectedWeaponCat,
                                    targetGunSlot = targetGunSlot,
                                    onSelectTargetSlot = { slotIdx ->
                                        if (slotIdx == 0) {
                                            onSelectWeaponCat("Couteau")
                                        } else {
                                            targetGunSlot = slotIdx
                                            if (selectedWeaponCat == "Couteau") {
                                                onSelectWeaponCat("Fusil")
                                            }
                                        }
                                    },
                                    onSelectWeaponCat = onSelectWeaponCat,
                                    onUpdateLoadout = onUpdateLoadout,
                                    onInspectWeapon = { inspectedWeapon = it }
                                )

                                LanRoomTab.GRENADES -> LanGrenadesTabContent(
                                    profile = profile,
                                    loadout = loadout,
                                    focusedNadeId = focusedNadeId,
                                    onFocusNade = { focusedNadeId = it },
                                    onUpdateLoadout = onUpdateLoadout
                                )

                                LanRoomTab.CONFIG -> {
                                    if (isHost) {
                                        HostConfigPanel(
                                            cfg = lanState.roomCfg,
                                            soloNoBots = lanState.soloNoBots,
                                            humansCount = nHumans,
                                            botsCount = botsAdded,
                                            onUpdateCfg = onUpdateHostCfg,
                                            onSetSoloNoBots = onSetSoloNoBots
                                        )
                                    } else {
                                        GuestConfigPanel(
                                            lanState = lanState,
                                            humansCount = nHumans,
                                            botsCount = botsAdded,
                                            onSelectMemberTeam = onSelectMemberTeam
                                        )
                                    }
                                }

                                LanRoomTab.PLAYERS -> LanPlayersTabContent(
                                    ctx = ctx,
                                    lanState = lanState,
                                    isHost = isHost,
                                    humansCount = nHumans,
                                    botsCount = botsAdded,
                                    onSelectMemberTeam = onSelectMemberTeam
                                )
                            }
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))

                        // Pinned Footer: Status Line + Prêt / Lancer (never overlapped by scrollable body)
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val statusMessage = if (isHost) {
                                when {
                                    !hasOtherPlayer -> "En attente d'un 2e joueur (1/2+)"
                                    !canLaunch -> "En attente de tous Prêt ($readyCount/$nHumans)"
                                    else -> "Tous les joueurs sont prêts ($readyCount/$nHumans) !"
                                }
                            } else {
                                if (lanState.localReady) "Prêt ! En attente du lancement par l'hôte…" else "Configurez votre équipement puis appuyez sur Prêt"
                            }
                            val statusColor = when {
                                isHost && canLaunch -> Color(0xFF7BFF9F)
                                isHost -> Color(0xFFFF8A80)
                                lanState.localReady -> Color(0xFF7BFF9F)
                                else -> AreneColors.GoldYellow
                            }
                            Text(
                                text = statusMessage,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = statusColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onToggleReady,
                                    shape = SlantedButtonShape(0.05f),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (lanState.localReady) AreneColors.MagentaHot else if (isHost) Color(0xFF1F7A3E) else AreneColors.HealthGreen,
                                        contentColor = if (lanState.localReady || isHost) Color.White else Color(0xFF0A1F0E)
                                    ),
                                    modifier = Modifier
                                        .weight(if (isHost) 0.42f else 1f)
                                        .height(48.dp)
                                        .testTag("lan_ready_button")
                                ) {
                                    Text(
                                        text = if (lanState.localReady) "ANNULER" else "✓ PRÊT",
                                        fontFamily = BarlowDisplayFont,
                                        fontWeight = FontWeight.Black,
                                        fontStyle = FontStyle.Italic,
                                        fontSize = 14.sp,
                                        maxLines = 1
                                    )
                                }
                                if (isHost) {
                                    Button(
                                        onClick = onLaunchMatch,
                                        enabled = canLaunch,
                                        shape = SlantedButtonShape(0.05f),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = AreneColors.HealthGreen,
                                            contentColor = Color(0xFF0A1F0E),
                                            disabledContainerColor = Color(0x44445566),
                                            disabledContentColor = Color.White.copy(alpha = 0.45f)
                                        ),
                                        modifier = Modifier
                                            .weight(0.58f)
                                            .height(48.dp)
                                            .testTag("lan_launch_button")
                                    ) {
                                        Text(
                                            text = "▶ LANCER",
                                            fontFamily = BarlowDisplayFont,
                                            fontWeight = FontWeight.Black,
                                            fontStyle = FontStyle.Italic,
                                            fontSize = 15.sp,
                                            maxLines = 1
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
}

@Composable
private fun LanCharacterTabContent(
    profile: ProfileState,
    loadout: LoadoutConfig,
    onUpdateLoadout: ((LoadoutConfig) -> LoadoutConfig) -> Unit,
    onRandomize: () -> Unit,
    onReset: () -> Unit
) {
    val lvStats = GameCatalog.levelStats(profile.level)
    val hpBonus = (lvStats.maxHp - 100f).roundToInt()
    val dmgPct = ((lvStats.damageMult - 1f) * 100f).roundToInt()
    val spdPct = ((lvStats.sprintSpeed / 7.6f - 1f) * 100f).roundToInt()
    val staPct = ((lvStats.maxStamina - 1f) * 100f).roundToInt()
    val defPct = (lvStats.damageReduction * 100f).roundToInt()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(AreneColors.CardViolet.copy(alpha = 0.78f))
            .border(1.dp, AreneColors.GoldYellow.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = "BONUS DE NIVEAU (NIV. ${profile.level})",
            fontFamily = BarlowDisplayFont,
            fontWeight = FontWeight.Black,
            fontStyle = FontStyle.Italic,
            fontSize = 12.sp,
            color = AreneColors.GoldYellow
        )
        Text(
            text = "PV ${lvStats.maxHp.roundToInt()} (+$hpBonus) · Défense +$defPct% · Dégâts +$dmgPct%",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
        Text(
            text = "Vitesse +$spdPct% · Endurance +$staPct% · Régén. auto après 5 s hors combat",
            fontSize = 11.sp,
            color = AreneColors.CyanAccent
        )
    }

    SectionLabel("Modèle du personnage")
    FlowOptionRow {
        GameCatalog.CHAR_MODELS.forEach { cm ->
            SlantedOptionButton(
                text = cm.name,
                selected = loadout.charIndex == cm.id,
                tag = "lan_char_model_${cm.id}"
            ) {
                onUpdateLoadout { it.copy(charIndex = cm.id) }
            }
        }
    }

    SectionLabel("Caméra en partie")
    FlowOptionRow {
        SlantedOptionButton("1re personne (FPS)", !loadout.thirdPerson, "lan_cam_fps") {
            onUpdateLoadout { it.copy(thirdPerson = false) }
        }
        SlantedOptionButton("3e personne (TPS)", loadout.thirdPerson, "lan_cam_tps") {
            onUpdateLoadout { it.copy(thirdPerson = true) }
        }
    }

    SectionLabel("Actions rapides d'apparence")
    FlowOptionRow {
        SlantedOptionButton("Apparence aléatoire", false, "lan_look_random_button") { onRandomize() }
        SlantedOptionButton("Réinitialiser", false, "lan_look_reset_button") { onReset() }
    }
}

@Composable
private fun LanOutfitTabContent(
    loadout: LoadoutConfig,
    selectedPart: String,
    onSelectPart: (String) -> Unit,
    onUpdateLoadout: ((LoadoutConfig) -> LoadoutConfig) -> Unit,
    onRandomize: () -> Unit,
    onReset: () -> Unit
) {
    SectionLabel("Zone à personnaliser")
    val parts = listOf(
        "top" to "Haut",
        "bottom" to "Bas",
        "shoes" to "Chaussures",
        "hair" to "Cheveux",
        "head" to "Casque / chapeau",
        "skin" to "Peau"
    )
    FlowOptionRow {
        parts.forEach { (key, lbl) ->
            SlantedOptionButton(text = lbl, selected = selectedPart == key, tag = "lan_part_$key") {
                onSelectPart(key)
            }
        }
    }

    SectionLabel("Couleur")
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
                    .minimumInteractiveComponentSize()
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color(hex or 0xFF000000.toInt()))
                    .border(
                        width = if (activeCol == hex) 3.dp else 1.2.dp,
                        color = if (activeCol == hex) Color.White else Color.White.copy(alpha = 0.35f),
                        shape = CircleShape
                    )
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

    SectionLabel("Raccourcis")
    FlowOptionRow {
        SlantedOptionButton("Aléatoire", false, "lan_outfit_random_button") { onRandomize() }
        SlantedOptionButton("Réinitialiser", false, "lan_outfit_reset_button") { onReset() }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun LanWeaponsTabContent(
    profile: ProfileState,
    loadout: LoadoutConfig,
    customStartWeapons: Boolean,
    selectedWeaponCat: String,
    targetGunSlot: Int,
    onSelectTargetSlot: (Int) -> Unit,
    onSelectWeaponCat: (String) -> Unit,
    onUpdateLoadout: ((LoadoutConfig) -> LoadoutConfig) -> Unit,
    onInspectWeapon: (WeaponStat) -> Unit
) {
    val isMeleeCat = selectedWeaponCat == "Couteau"
    val activeSlotIdx = if (isMeleeCat) 0 else targetGunSlot
    val activeSlotWeaponId = loadout.weaponForSlot(activeSlotIdx)

    Text(
        text = if (customStartWeapons) {
            "Mode Inventaire personnalisé : les 5 emplacements ci-dessous seront équipés dès le début de la partie."
        } else {
            "Mode Armes de base : Cases 1-2 actives en partie standard (Cases 3-5 utilisées en mode Armes personnalisées)."
        },
        fontSize = 11.sp,
        color = AreneColors.CyanAccent,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0x66140A34))
            .border(1.dp, AreneColors.CyanAccent.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp)
    )

    SectionLabel("Emplacements d'inventaire (touchez pour cibler)")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        (0..4).forEach { slIdx ->
            val st = GameCatalog.WEAPON_STATS.getOrNull(loadout.weaponForSlot(slIdx))
            val isTarget = activeSlotIdx == slIdx
            Column(
                modifier = Modifier
                    .widthIn(min = 76.dp, max = 102.dp)
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isTarget) AreneColors.GoldYellow else AreneColors.CardViolet.copy(alpha = 0.90f))
                    .border(
                        width = if (isTarget) 2.dp else 1.2.dp,
                        color = if (isTarget) Color.White else if (st != null) Color(st.rarityColorHex) else Color.White.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(8.dp)
                    )
                    .clickable { onSelectTargetSlot(slIdx) }
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .testTag("lan_slot_chip_$slIdx"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = if (slIdx == 0) "Case 1 · CàC" else "Case ${slIdx + 1}",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Black,
                    color = if (isTarget) Color(0xFF1A0B4A) else AreneColors.CyanAccent,
                    maxLines = 1
                )
                Text(
                    text = st?.name?.take(11) ?: "Vide",
                    fontFamily = BarlowDisplayFont,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    fontSize = 11.sp,
                    color = if (isTarget) Color(0xFF1A0B4A) else if (st != null) Color.White else Color.White.copy(alpha = 0.5f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    SectionLabel("Catégorie (Niv. ${profile.level}) · Appui long sur arme = Fiche")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        GameCatalog.CATEGORIES.forEach { cat ->
            SlantedOptionButton(
                text = cat,
                selected = selectedWeaponCat == cat,
                tag = "lan_wcat_$cat"
            ) {
                onSelectWeaponCat(cat)
            }
        }
    }

    SectionLabel(if (isMeleeCat) "Arme corps à corps (Case 1)" else "Choisir une arme pour Case ${targetGunSlot + 1}")
    val weaponsInCat = GameCatalog.WEAPON_STATS.filter { it.cat == selectedWeaponCat }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        SlantedOptionButton(
            text = "Vide (Déséquiper)",
            selected = activeSlotWeaponId < 0,
            tag = if (isMeleeCat) "lan_weapon_unequip_melee" else "lan_weapon_unequip_slot_$targetGunSlot"
        ) {
            onUpdateLoadout { ld ->
                when {
                    isMeleeCat -> ld.copy(meleeWeapon = -1)
                    targetGunSlot == 1 -> ld.copy(startWeapon = -1, dualPistol = false)
                    else -> {
                        val nextExtra = ld.extraWeapons.toMutableList()
                        while (nextExtra.size < 3) nextExtra.add(-1)
                        nextExtra[targetGunSlot - 2] = -1
                        ld.copy(extraWeapons = nextExtra)
                    }
                }
            }
        }

        weaponsInCat.forEach { w ->
            val unlocked = GameCatalog.isWeaponUnlocked(w.id, profile.level)
            val reqLv = GameCatalog.weaponUnlockLevel(w.id)
            val on = activeSlotWeaponId == w.id
            Column(
                modifier = Modifier
                    .widthIn(min = 114.dp, max = 148.dp)
                    .defaultMinSize(minHeight = 52.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        when {
                            on -> AreneColors.GoldYellow
                            unlocked -> AreneColors.CardViolet
                            else -> Color(0x66140A30)
                        }
                    )
                    .border(
                        width = 1.6.dp,
                        color = if (unlocked) Color(w.rarityColorHex) else Color.White.copy(alpha = 0.22f),
                        shape = RoundedCornerShape(8.dp)
                    )
                    .combinedClickable(
                        onClick = {
                            if (unlocked) {
                                onUpdateLoadout { ld ->
                                    when {
                                        w.isMelee -> ld.copy(meleeWeapon = w.id)
                                        targetGunSlot == 1 -> ld.copy(
                                            startWeapon = w.id,
                                            dualPistol = ld.dualPistol && w.cat == "Pistolet"
                                        )
                                        else -> {
                                            val nextExtra = ld.extraWeapons.toMutableList()
                                            while (nextExtra.size < 3) nextExtra.add(-1)
                                            nextExtra[targetGunSlot - 2] = w.id
                                            ld.copy(extraWeapons = nextExtra)
                                        }
                                    }
                                }
                            } else {
                                onInspectWeapon(w)
                            }
                        },
                        onLongClick = { onInspectWeapon(w) }
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("lan_weapon_card_${w.id}"),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = w.name,
                        fontFamily = BarlowDisplayFont,
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic,
                        fontSize = 12.sp,
                        color = if (on) Color(0xFF1A0B4A) else if (unlocked) Color.White else Color.White.copy(alpha = 0.55f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (!unlocked) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Default.Lock, contentDescription = "Verrouillé", tint = AreneColors.GoldYellow, modifier = Modifier.size(13.dp))
                    } else if (on) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Default.Check, contentDescription = "Équipée", tint = Color(0xFF1A0B4A), modifier = Modifier.size(13.dp))
                    }
                }
                Text(
                    text = if (unlocked) {
                        "DMG ${w.dmg.toInt()} · ${if (w.isMelee) "CAC" else "${w.mag} balles"}"
                    } else {
                        "Niv. $reqLv · DMG ${w.dmg.toInt()}"
                    },
                    fontSize = 10.sp,
                    color = if (on) Color(0xFF1A0B4A) else if (unlocked) AreneColors.CyanAccent else Color(0xFFFFB74D),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    val curW = GameCatalog.WEAPON_STATS.getOrNull(loadout.startWeapon)
    if (curW?.cat == "Pistolet") {
        SectionLabel("Double pistolet (Case 2)")
        FlowOptionRow {
            SlantedOptionButton("Simple", !loadout.dualPistol, "lan_dual_off") {
                onUpdateLoadout { it.copy(dualPistol = false) }
            }
            SlantedOptionButton("Double", loadout.dualPistol, "lan_dual_on") {
                onUpdateLoadout { it.copy(dualPistol = true) }
            }
        }
    }
}

@Composable
private fun LanGrenadesTabContent(
    profile: ProfileState,
    loadout: LoadoutConfig,
    focusedNadeId: Int,
    onFocusNade: (Int) -> Unit,
    onUpdateLoadout: ((LoadoutConfig) -> LoadoutConfig) -> Unit
) {
    val focusedDef = GameCatalog.GRENADES.getOrElse(focusedNadeId) { GameCatalog.GRENADES[1] }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "GRENADES (${loadout.nades.size}/${GameCatalog.MAX_NADES} MAX)",
            fontFamily = BarlowDisplayFont,
            fontWeight = FontWeight.Black,
            fontStyle = FontStyle.Italic,
            fontSize = 15.sp,
            color = AreneColors.GoldYellow
        )
        if (loadout.nades.isNotEmpty()) {
            TextButton(
                onClick = { onUpdateLoadout { it.copy(nades = emptyList()) } },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("lan_nade_clear_all")
            ) {
                Text("Tout déséquiper", fontSize = 12.sp, color = Color(0xFFFF7A7A), fontWeight = FontWeight.Bold)
            }
        }
    }

    // Active grenade info card
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(AreneColors.CardViolet.copy(alpha = 0.88f))
            .border(1.2.dp, Color(focusedDef.colorHex), RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = "Grenade ${focusedDef.name}",
            fontFamily = BarlowDisplayFont,
            fontWeight = FontWeight.Black,
            fontStyle = FontStyle.Italic,
            fontSize = 15.sp,
            color = Color(focusedDef.colorHex)
        )
        Text(text = focusedDef.description, fontSize = 12.sp, color = Color.White)
        Text(text = "Astuce : ${focusedDef.tip}", fontSize = 11.sp, color = AreneColors.GoldYellow)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GameCatalog.GRENADES.forEach { g ->
            val unlocked = GameCatalog.isGrenadeUnlocked(g.id, profile.level)
            val reqLv = GameCatalog.grenadeUnlockLevel(g.id)
            val count = loadout.nades.count { it == g.id }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (focusedNadeId == g.id) Color(g.colorHex).copy(alpha = 0.18f) else AreneColors.CardViolet.copy(alpha = 0.68f))
                    .border(1.2.dp, Color(g.colorHex).copy(alpha = if (unlocked) 0.72f else 0.25f), RoundedCornerShape(10.dp))
                    .clickable { onFocusNade(g.id) }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("lan_nade_row_${g.id}"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(Color(g.colorHex)))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = g.name,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (unlocked) Color.White else Color.White.copy(alpha = 0.55f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!unlocked) {
                            Text(
                                text = "🔒 Niveau $reqLv requis",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = AreneColors.GoldYellow
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = {
                            onFocusNade(g.id)
                            onUpdateLoadout { ld ->
                                val next = ld.nades.toMutableList()
                                val idx = next.indexOf(g.id)
                                if (idx >= 0) next.removeAt(idx)
                                ld.copy(nades = next)
                            }
                        },
                        enabled = count > 0,
                        modifier = Modifier.testTag("lan_nade_minus_${g.id}")
                    ) {
                        Icon(Icons.Default.Remove, contentDescription = "Retirer ${g.name}", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                    Text(
                        text = "×$count",
                        fontFamily = BarlowDisplayFont,
                        fontWeight = FontWeight.Black,
                        fontSize = 15.sp,
                        color = if (count > 0) AreneColors.GoldYellow else Color.White.copy(alpha = 0.5f)
                    )
                    IconButton(
                        onClick = {
                            onFocusNade(g.id)
                            onUpdateLoadout { ld ->
                                if (ld.nades.size < GameCatalog.MAX_NADES) ld.copy(nades = ld.nades + g.id) else ld
                            }
                        },
                        enabled = unlocked && loadout.nades.size < GameCatalog.MAX_NADES,
                        modifier = Modifier.testTag("lan_nade_plus_${g.id}")
                    ) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = "Ajouter ${g.name}",
                            tint = if (unlocked) AreneColors.CyanAccent else Color.White.copy(alpha = 0.3f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GuestConfigPanel(
    lanState: LanUiState,
    humansCount: Int,
    botsCount: Int,
    onSelectMemberTeam: (clientId: String, team: Int) -> Unit
) {
    val cfg = lanState.roomCfg
    val mapName = GameCatalog.MAPS.getOrElse(cfg.mapIndex) { GameCatalog.MAPS[0] }.name
    val modeName = if (cfg.teamMode == 1) {
        "Par équipe (${cfg.numTeams} éq.) · ${GameCatalog.TMODE_NAMES.getOrElse(cfg.teamRule) { "Combat" }}"
    } else {
        if (lanState.soloNoBots) "Solo (Humains uniquement)" else "Solo ($humansCount hum. + $botsCount bot(s))"
    }
    val livesTxt = if (cfg.lives == 0) "Illimitées (∞)" else if (cfg.lives == 1) "1 vie (Battle Royale)" else "${cfg.lives} vies"
    val timeTxt = if (cfg.timeLimitSec == 0) "Illimité" else "${cfg.timeLimitSec / 60} min"
    val botDiff = listOf("Facile", "Normal", "Difficile", "Expert").getOrElse(cfg.botDifficulty) { "Normal" }
    val cargoTxt = if (cfg.effectiveCargo) "Activé" else "Désactivé"
    val zoneTxt = if (cfg.zoneEnabled) "Activée" else "Désactivée"
    val weaponsTxt = if (cfg.customStartWeapons) "Personnalisées (5 cases)" else "De base (Case 1-2)"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(AreneColors.CardViolet.copy(alpha = 0.80f))
            .border(1.2.dp, AreneColors.GoldYellow.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
            .padding(12.dp)
            .testTag("lan_guest_readonly_cfg"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "RÈGLES DE LA PARTIE (CONFIGURÉES PAR L'HÔTE)",
            fontFamily = BarlowDisplayFont,
            fontWeight = FontWeight.Black,
            fontStyle = FontStyle.Italic,
            fontSize = 12.sp,
            color = AreneColors.GoldYellow
        )
        GuestConfigLine("Carte", mapName)
        GuestConfigLine("Mode", modeName)
        GuestConfigLine("Vies", livesTxt)
        GuestConfigLine("Temps", timeTxt)
        GuestConfigLine("Difficulté bots", botDiff)
        GuestConfigLine("Cargo", cargoTxt)
        GuestConfigLine("Zone", zoneTxt)
        GuestConfigLine("Armes départ", weaponsTxt)
    }

    if (cfg.teamMode == 1) {
        val me = lanState.roster.firstOrNull { it.clientId == lanState.localClientId }
        val myTeam = me?.team ?: 0
        val nT = cfg.numTeams.coerceIn(2, 3)
        SectionLabel("Choisir votre équipe")
        FlowOptionRow {
            for (t in 0 until nT) {
                SlantedOptionButton(
                    text = GameCatalog.TEAM_NAMES[t],
                    selected = myTeam == t,
                    tag = "lan_guest_team_$t"
                ) {
                    onSelectMemberTeam(lanState.localClientId, t)
                }
            }
        }
    }
}

@Composable
private fun GuestConfigLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AreneColors.CyanAccent)
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun LanPlayersTabContent(
    ctx: Context,
    lanState: LanUiState,
    isHost: Boolean,
    humansCount: Int,
    botsCount: Int,
    onSelectMemberTeam: (clientId: String, team: Int) -> Unit
) {
    val readyCount = lanState.roster.count { it.ready }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(AreneColors.CardViolet.copy(alpha = 0.78f))
            .border(1.dp, AreneColors.CyanAccent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
            .padding(10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "JOUEURS DANS LE SALON ($humansCount)",
                fontFamily = BarlowDisplayFont,
                fontWeight = FontWeight.Black,
                fontStyle = FontStyle.Italic,
                fontSize = 13.sp,
                color = AreneColors.GoldYellow
            )
            Text(
                text = "$readyCount/$humansCount prêt(s) · +$botsCount bot(s) en partie",
                fontSize = 11.sp,
                color = AreneColors.CyanAccent
            )
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        lanState.roster.forEach { member ->
            val isMe = member.clientId == lanState.localClientId
            RosterMemberRow(
                member = member,
                isLocal = isMe,
                isTeamMode = lanState.roomCfg.teamMode == 1,
                numTeams = lanState.roomCfg.numTeams.coerceIn(2, 3),
                canChangeTeam = isHost || isMe,
                onCycleTeam = {
                    val nT = lanState.roomCfg.numTeams.coerceIn(2, 3)
                    onSelectMemberTeam(member.clientId, (member.team + 1) % nT)
                }
            )
        }
    }

    if (isHost) {
        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
        SectionLabel("Inviter des joueurs (Wi-Fi / QR / Code)")
        HostShareQrPanel(ctx = ctx, lanState = lanState)
    }
}

@Composable
private fun SmallZoomButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    tag: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(AreneColors.DeepViolet.copy(alpha = 0.82f))
            .border(1.dp, AreneColors.CyanAccent.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = desc, tint = AreneColors.CyanAccent, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun GuestCompactStatusStrip(cfg: MatchConfig, soloNoBots: Boolean, humansCount: Int) {
    val mapName = GameCatalog.MAPS.getOrElse(cfg.mapIndex) { GameCatalog.MAPS[0] }.name
    val modeName = if (cfg.teamMode == 1) {
        "${cfg.numTeams} éq. · ${GameCatalog.TMODE_NAMES.getOrElse(cfg.teamRule) { "Combat" }}"
    } else {
        if (soloNoBots) "Solo (Humains)" else "Solo (${cfg.totalPlayers}J)"
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(AreneColors.DeepViolet.copy(alpha = 0.78f))
            .border(1.dp, AreneColors.CyanAccent.copy(alpha = 0.42f), RoundedCornerShape(8.dp))
            .padding(horizontal = 9.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "$mapName · $modeName · $humansCount j.",
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = AreneColors.CyanAccent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ConnectionStatusPill(lanState: LanUiState) {
    val (dotCol, label) = when {
        lanState.role == "host" && lanState.connStatus == LanConnectionStatus.CONNECTED ->
            Color(0xFF2EEA6C) to lanState.hostIp
        lanState.role == "client" && lanState.connStatus == LanConnectionStatus.CONNECTED ->
            Color(0xFF2EEA6C) to "Connecté"
        lanState.connStatus == LanConnectionStatus.RECONNECTING ->
            Color(0xFFFFB74D) to "Reconnexion…"
        lanState.connStatus == LanConnectionStatus.CONNECTING ->
            AreneColors.CyanAccent to "Connexion…"
        lanState.connStatus == LanConnectionStatus.LOST ->
            Color(0xFFFF5252) to "Perdue"
        else ->
            Color(0xFF9AA3AD) to lanState.hostIp
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xB80E0728))
            .border(1.dp, dotCol.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(dotCol)
        )
        Text(
            text = label,
            fontSize = 10.sp,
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
                        .background(AreneColors.CardViolet.copy(alpha = 0.92f))
                        .border(1.2.dp, AreneColors.CyanAccent.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                        .clickable { onConnectCode(host.joinCode) }
                        .padding(12.dp)
                        .testTag("lan_menu_discovered_${host.hostIp}"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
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
                color = Color.White.copy(alpha = 0.85f)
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
                color = Color.White.copy(alpha = 0.78f)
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
    LanRuleRow("Carte") {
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
        LanRuleRow("Joueurs") {
            SlantedOptionButton("Humains seuls (0 bot)", soloNoBots, "lan_cfg_humans_only") {
                onSetSoloNoBots(true)
            }
            listOf(2, 4, 6, 8, 10, 12).forEach { n ->
                val active = !soloNoBots && cfg.totalPlayers == n
                SlantedOptionButton("$n places", active, "lan_cfg_total_$n") {
                    onSetSoloNoBots(false)
                    onUpdateCfg { it.copy(totalPlayers = n) }
                }
            }
        }
        Text(
            text = "Complément auto : $humansCount humain(s) + $botsCount bot(s) (jusqu'à 6+ joueurs humains en Wi-Fi)",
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
        LanRuleRow("Règle") {
            GameCatalog.TMODE_NAMES.forEachIndexed { idx, name ->
                SlantedOptionButton(name, cfg.teamRule == idx, "lan_cfg_tm_$idx") {
                    onUpdateCfg { it.copy(teamRule = idx) }
                }
            }
        }
        if (cfg.teamRule > 0) {
            LanRuleRow("Drapeaux") {
                listOf(1, 3, 5, 7).forEach { f ->
                    SlantedOptionButton("$f", cfg.flagsCount == f, "lan_cfg_flags_$f") {
                        onUpdateCfg { it.copy(flagsCount = f) }
                    }
                }
            }
        }
        for (tIdx in 0 until cfg.numTeams.coerceIn(2, 3)) {
            LanRuleRow(GameCatalog.TEAM_NAMES[tIdx]) {
                listOf(1, 2, 3, 4, 5, 6).forEach { sz ->
                    SlantedOptionButton("$sz", cfg.teamSizes[tIdx] == sz, "lan_cfg_t${tIdx}_$sz") {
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
    LanRuleRow("Temps") {
        listOf(0 to "Illimité", 120 to "2m", 180 to "3m", 300 to "5m", 600 to "10m").forEach { (sec, lbl) ->
            SlantedOptionButton(lbl, cfg.timeLimitSec == sec, "lan_cfg_time_$sec") {
                onUpdateCfg { it.copy(timeLimitSec = sec) }
            }
        }
    }
    LanRuleRow("Bots") {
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
    LanRuleRow("Armes") {
        SlantedOptionButton("Base", !cfg.customStartWeapons, "lan_cfg_w_base") {
            onUpdateCfg { it.copy(customStartWeapons = false) }
        }
        SlantedOptionButton("Perso", cfg.customStartWeapons, "lan_cfg_w_custom") {
            onUpdateCfg { it.copy(customStartWeapons = true) }
        }
    }
}

@Composable
private fun HostShareQrPanel(ctx: Context, lanState: LanUiState) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(AreneColors.CardViolet.copy(alpha = 0.65f))
            .border(1.dp, AreneColors.GoldYellow.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Les joueurs sur le même Wi-Fi / point d'accès voient la salle automatiquement, ou peuvent scanner ce QR Code :",
            fontSize = 11.sp,
            color = Color.White.copy(alpha = 0.85f)
        )
        val qrBmp = remember(lanState.joinCode) {
            if (lanState.joinCode.isNotBlank()) QrGenerator.generateBitmap(lanState.joinCode, 260) else null
        }
        qrBmp?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "QR Code de connexion LAN",
                modifier = Modifier.size(136.dp).background(Color.White).padding(6.dp)
            )
        }
        Text("IP : ${lanState.hostIp}:${lanState.port}", fontSize = 12.sp, color = AreneColors.CyanAccent, fontWeight = FontWeight.Bold)
        Text(lanState.joinCode, fontSize = 10.sp, color = AreneColors.GoldYellow)
        OutlinedButton(
            onClick = {
                val cb = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("Arène Royale LAN", lanState.joinCode))
                Toast.makeText(ctx, "Code copié !", Toast.LENGTH_SHORT).show()
            },
            modifier = Modifier.height(48.dp).testTag("lan_copy_code_button")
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
            .clip(RoundedCornerShape(9.dp))
            .background(if (isLocal) AreneColors.GoldYellow.copy(alpha = 0.18f) else Color(0x66090418))
            .border(1.2.dp, if (member.ready) statusCol.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.18f), RoundedCornerShape(9.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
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
                    .size(11.dp)
                    .clip(CircleShape)
                    .background(statusCol)
                    .border(1.dp, Color.White, CircleShape)
            )
            Column(modifier = Modifier.weight(1f)) {
                val suffix = if (member.slot == 0) " (Hôte)" else ""
                Text(
                    text = "${member.name}$suffix",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isLocal) AreneColors.GoldYellow else Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Niv. ${member.level} · ${if (member.ready) "Prêt" else "En attente"}",
                    fontSize = 10.sp,
                    color = if (member.ready) Color(0xFF9EFFBE) else Color(0xFFFF9E9E)
                )
            }
        }

        if (isTeamMode && numTeams >= 2) {
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(teamCol.copy(alpha = 0.30f))
                    .border(1.2.dp, teamCol, RoundedCornerShape(7.dp))
                    .clickable(enabled = canChangeTeam, onClick = onCycleTeam)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("lan_member_team_${member.slot}"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Équipe ${'A' + member.team}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black,
                    color = Color.White
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LanRuleRow(label: String, content: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            fontFamily = BarlowDisplayFont,
            fontWeight = FontWeight.Black,
            fontStyle = FontStyle.Italic,
            fontSize = 12.sp,
            color = AreneColors.CyanAccent,
            modifier = Modifier
                .width(76.dp)
                .padding(top = 10.dp)
        )
        FlowRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            content()
        }
    }
}
