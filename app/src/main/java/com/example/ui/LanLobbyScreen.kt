package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Refresh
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
    var hostTab by remember { mutableIntStateOf(0) } // 0=Configuration, 1=Personnage, 2=QR/Code
    var guestTab by remember { mutableIntStateOf(0) } // 0=Personnage, 1=Infos Partie
    var selectedPart by remember { mutableStateOf("top") }
    var inspectSlotIdx by remember { mutableStateOf<Int?>(null) }
    var inspectNadeId by remember { mutableStateOf<Int?>(null) }
    var showLeftDrawer by remember { mutableStateOf(false) }
    var showRightDrawer by remember { mutableStateOf(true) }
    var showcaseZoom by remember { mutableFloatStateOf(3.15f) }

    val isClientInRoom = lanState.role == "client" && (
        lanState.connStatus == LanConnectionStatus.CONNECTED ||
            (lanState.connStatus == LanConnectionStatus.RECONNECTING && lanState.roster.isNotEmpty())
        )
    val in3DRoom = (lanState.role == "host") || isClientInRoom
    val isEditingPerso = in3DRoom && showRightDrawer && (
        (lanState.role == "host" && hostTab == 1) ||
            (lanState.role != "host" && guestTab == 0)
        )

    LaunchedEffect(in3DRoom, showLeftDrawer, showRightDrawer, isEditingPerso, showcaseZoom) {
        if (in3DRoom) {
            val offsetRight = when {
                isEditingPerso && !showLeftDrawer -> 0.27f
                showRightDrawer && !showLeftDrawer -> 0.21f
                !showRightDrawer && showLeftDrawer -> -0.20f
                showRightDrawer && showLeftDrawer -> 0.10f
                else -> 0f
            }
            val effectiveZoom = if (!showLeftDrawer && !showRightDrawer) {
                (showcaseZoom - 0.18f).coerceAtLeast(2.65f)
            } else showcaseZoom
            onUpdateShowcaseView(offsetRight, effectiveZoom)
        } else {
            onUpdateShowcaseView(0.24f, 3.8f)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (!in3DRoom) {
                    Modifier.background(Color(0xB80E0728))
                } else {
                    Modifier
                }
            )
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onOrbitCharacter(dragAmount.x * 0.01f)
                }
            }
    ) {
        // Top Bar: Back + Status + Refresh/Reconnect + Drawer Toggles + Profile Rename Pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(AreneColors.DeepViolet.copy(alpha = 0.90f), Color.Transparent)))
                .statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 6.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SlantedOptionButton("‹ Retour", false, "lan_back_button") { onBack() }
                Text(
                    text = when {
                        lanState.role == "host" -> "LAN · HÔTE"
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
                        .defaultMinSize(minHeight = 40.dp)
                        .clip(SlantedButtonShape(0.06f))
                        .background(AreneColors.CyanAccent.copy(alpha = 0.20f))
                        .border(1.2.dp, AreneColors.CyanAccent, SlantedButtonShape(0.06f))
                        .clickable(onClick = onRefreshReconnect)
                        .padding(horizontal = 9.dp, vertical = 6.dp)
                        .testTag("lan_refresh_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "Actualiser ou reconnecter",
                            tint = AreneColors.CyanAccent,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = if (lanState.role == "client" && (lanState.connStatus == LanConnectionStatus.LOST || lanState.connStatus == LanConnectionStatus.RECONNECTING)) "Reconnecter" else "Actualiser",
                            fontFamily = BarlowDisplayFont,
                            fontWeight = FontWeight.Black,
                            fontStyle = FontStyle.Italic,
                            fontSize = 11.sp,
                            color = AreneColors.CyanAccent
                        )
                    }
                }

                if (in3DRoom) {
                    val readyCount = lanState.roster.count { it.ready }
                    DrawerToggleChip(
                        label = "Salon (${lanState.roster.size} · $readyCount✓)",
                        icon = Icons.Default.Group,
                        active = showLeftDrawer,
                        accent = AreneColors.GoldYellow,
                        tag = "lan_toggle_left_drawer"
                    ) { showLeftDrawer = !showLeftDrawer }

                    DrawerToggleChip(
                        label = if (lanState.role == "host") "Config / Perso" else "Perso / Équip.",
                        icon = Icons.Default.Tune,
                        active = showRightDrawer,
                        accent = AreneColors.CyanAccent,
                        tag = "lan_toggle_right_drawer"
                    ) { showRightDrawer = !showRightDrawer }
                }
            }

            ProfileBadgePill(
                profile = profile,
                avatarColor = avatarColor,
                onRenameProfile = onRenameProfile
            )
        }

        // Body (inside safeDrawingPadding so camera cutouts & nav bars never clip)
        if (!in3DRoom) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(top = 56.dp, start = 14.dp, end = 14.dp, bottom = 10.dp)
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
            val isHost = lanState.role == "host"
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

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(top = 52.dp, start = 8.dp, end = 8.dp, bottom = 8.dp)
            ) {
                val safeLeftWidth = minOf(212.dp, (maxWidth * 0.28f).coerceAtLeast(164.dp))
                val targetRightWidth = if (isEditingPerso) {
                    minOf(415.dp, (maxWidth * 0.54f).coerceAtLeast(276.dp))
                } else {
                    minOf(336.dp, (maxWidth * 0.44f).coerceAtLeast(240.dp))
                }
                val safeRightWidth by animateDpAsState(
                    targetValue = targetRightWidth,
                    animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
                    label = "lanRightDrawerWidth"
                )

                // Floating Bottom-Left: Compact Rules Pill + 1-Tap 3D Preview Toggle + Zoom Controls + Quick Inventory Strip when Left Drawer is collapsed
                if (!showLeftDrawer) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .widthIn(max = if (showRightDrawer) (maxWidth - safeRightWidth - 16.dp).coerceAtLeast(172.dp) else maxWidth * 0.64f),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        // Subtle 3D orbit/zoom + 1-tap full-screen 3D preview helper bar
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (!showRightDrawer) AreneColors.GoldYellow else Color(0xAA090418))
                                    .border(
                                        1.dp,
                                        if (!showRightDrawer) AreneColors.GoldYellow else AreneColors.CyanAccent.copy(alpha = 0.55f),
                                        RoundedCornerShape(8.dp)
                                    )
                                    .clickable { showRightDrawer = !showRightDrawer }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .testTag("lan_preview_3d_toggle"),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (showRightDrawer) Icons.Default.Visibility else Icons.Default.Tune,
                                        contentDescription = if (showRightDrawer) "Vue 3D plein écran" else "Ouvrir personnalisation",
                                        tint = if (!showRightDrawer) Color(0xFF1A0B4A) else AreneColors.CyanAccent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = if (showRightDrawer) "Vue 3D" else "Perso",
                                        fontFamily = BarlowDisplayFont,
                                        fontWeight = FontWeight.Black,
                                        fontStyle = FontStyle.Italic,
                                        fontSize = 11.sp,
                                        color = if (!showRightDrawer) Color(0xFF1A0B4A) else Color.White
                                    )
                                }
                            }
                            SmallZoomButton(
                                icon = Icons.Default.ZoomIn,
                                desc = "Zoomer sur le personnage",
                                tag = "lan_zoom_in"
                            ) { showcaseZoom = (showcaseZoom - 0.3f).coerceAtLeast(2.65f) }
                            SmallZoomButton(
                                icon = Icons.Default.ZoomOut,
                                desc = "Dézoomer le personnage",
                                tag = "lan_zoom_out"
                            ) { showcaseZoom = (showcaseZoom + 0.3f).coerceAtMost(4.8f) }
                        }

                        // Compact Read-Only Info strip for guest + Quick Weapon/Nade Dock
                        if (!isHost) {
                            GuestCompactStatusStrip(cfg = lanState.roomCfg, soloNoBots = lanState.soloNoBots, humansCount = nHumans)
                        }
                        LobbyInventoryDock(
                            loadout = loadout,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(AreneColors.DeepViolet.copy(alpha = 0.72f))
                                .border(1.dp, AreneColors.GoldYellow.copy(alpha = 0.32f), RoundedCornerShape(10.dp))
                                .padding(6.dp),
                            onInspectSlot = { inspectSlotIdx = it },
                            onInspectNade = { inspectNadeId = it }
                        )
                    }
                }

                // Floating Bottom-Right Action Pill when Right Drawer is collapsed (Ready / Launch stays one tap away!)
                if (!showRightDrawer) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .clip(RoundedCornerShape(12.dp))
                            .background(AreneColors.DeepViolet.copy(alpha = 0.86f))
                            .border(1.2.dp, AreneColors.GoldYellow.copy(alpha = 0.48f), RoundedCornerShape(12.dp))
                            .padding(8.dp),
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

                // Collapsible Left Drawer: Synchronized Player Roster + Lobby Inventory Dock
                AnimatedVisibility(
                    visible = showLeftDrawer,
                    enter = slideInHorizontally(animationSpec = tween(220)) { -it } + fadeIn(tween(180)),
                    exit = slideOutHorizontally(animationSpec = tween(200)) { -it } + fadeOut(tween(150)),
                    modifier = Modifier.align(Alignment.TopStart)
                ) {
                    Column(
                        modifier = Modifier
                            .width(safeLeftWidth)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .heightIn(max = 216.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(AreneColors.DeepViolet.copy(alpha = 0.78f))
                                .border(1.2.dp, AreneColors.GoldYellow.copy(alpha = 0.42f), RoundedCornerShape(10.dp))
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val rosterTitle = if (isHost) {
                                    "SALON ($nHumans j. · +$botsAdded bot${if (botsAdded > 1) "s" else ""})"
                                } else {
                                    "JOUEURS ($nHumans)"
                                }
                                SectionLabel(rosterTitle)
                                IconButton(
                                    onClick = { showLeftDrawer = false },
                                    modifier = Modifier.size(48.dp).testTag("lan_collapse_left_drawer")
                                ) {
                                    Icon(Icons.Default.ChevronLeft, contentDescription = "Replier le salon", tint = AreneColors.GoldYellow)
                                }
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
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
                        }

                        Spacer(Modifier.height(6.dp))

                        LobbyInventoryDock(
                            loadout = loadout,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(AreneColors.DeepViolet.copy(alpha = 0.78f))
                                .border(1.dp, AreneColors.GoldYellow.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                .padding(6.dp),
                            onInspectSlot = { inspectSlotIdx = it },
                            onInspectNade = { inspectNadeId = it }
                        )
                    }
                }

                // Collapsible Right Drawer: Host (Config/Perso/QR) OR Guest (Perso/Infos) + Ready/Launch
                AnimatedVisibility(
                    visible = showRightDrawer,
                    enter = slideInHorizontally(animationSpec = tween(220)) { it } + fadeIn(tween(180)),
                    exit = slideOutHorizontally(animationSpec = tween(200)) { it } + fadeOut(tween(150)),
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Column(
                        modifier = Modifier
                            .width(safeRightWidth)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(12.dp))
                            .background(AreneColors.DeepViolet.copy(alpha = 0.78f))
                            .border(
                                1.2.dp,
                                if (isHost) AreneColors.GoldYellow.copy(alpha = 0.45f) else AreneColors.CyanAccent.copy(alpha = 0.45f),
                                RoundedCornerShape(12.dp)
                            )
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (isHost) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    SlantedOptionButton("Config", hostTab == 0, "lan_host_tab_cfg") { hostTab = 0 }
                                    SlantedOptionButton("Perso", hostTab == 1, "lan_host_tab_char") { hostTab = 1 }
                                    SlantedOptionButton("QR", hostTab == 2, "lan_host_tab_qr") { hostTab = 2 }
                                }
                                IconButton(
                                    onClick = { showRightDrawer = false },
                                    modifier = Modifier.size(48.dp).testTag("lan_collapse_right_drawer")
                                ) {
                                    Icon(Icons.Default.ChevronRight, contentDescription = "Masquer le panneau", tint = AreneColors.GoldYellow)
                                }
                            }

                            if (hostTab == 1) {
                                CustomizerSubTabBar(
                                    selectedCustTab = selectedCustTab,
                                    onSelectCustTab = onSelectCustTab
                                )
                                LoadoutSummaryStrip(loadout = loadout)
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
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
                                    1 -> AnimatedContent(
                                        targetState = selectedCustTab,
                                        transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) },
                                        label = "lanHostCustTabAnim"
                                    ) { tab ->
                                        CharacterCustomizerContent(
                                            profile = profile,
                                            loadout = loadout,
                                            selectedCustTab = tab,
                                            selectedWeaponCat = selectedWeaponCat,
                                            selectedPart = selectedPart,
                                            onSelectPart = { selectedPart = it },
                                            onSelectWeaponCat = onSelectWeaponCat,
                                            onUpdateLoadout = onUpdateLoadout,
                                            onRandomize = onRandomizeLook,
                                            onReset = onResetLook,
                                            tagPrefix = "lan_"
                                        )
                                    }
                                    else -> HostShareQrPanel(ctx = ctx, lanState = lanState)
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (!canLaunch) {
                                    Text(
                                        text = if (!hasOtherPlayer) {
                                            "En attente d'un 2e joueur (1/2+)"
                                        } else {
                                            "En attente de tous Prêt ($readyCount/${lanState.roster.size})"
                                        },
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color(0xFFFF8A80)
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    Button(
                                        onClick = onToggleReady,
                                        shape = SlantedButtonShape(0.05f),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (lanState.localReady) AreneColors.MagentaHot else Color(0xFF1F7A3E),
                                            contentColor = Color.White
                                        ),
                                        modifier = Modifier.weight(0.40f).height(48.dp).testTag("lan_ready_button")
                                    ) {
                                        Text(
                                            text = if (lanState.localReady) "ANNULER" else "PRÊT",
                                            fontFamily = BarlowDisplayFont,
                                            fontWeight = FontWeight.Black,
                                            fontStyle = FontStyle.Italic,
                                            fontSize = 12.sp,
                                            maxLines = 1
                                        )
                                    }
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
                                        modifier = Modifier.weight(0.60f).height(48.dp).testTag("lan_launch_button")
                                    ) {
                                        Text(
                                            text = "▶ LANCER",
                                            fontFamily = BarlowDisplayFont,
                                            fontWeight = FontWeight.Black,
                                            fontStyle = FontStyle.Italic,
                                            fontSize = 14.sp,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        } else {
                            // Guest View: Sleek Tab Switcher (Perso / Infos Partie) + Collapse Button
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    SlantedOptionButton("Perso", guestTab == 0, "lan_guest_tab_char") { guestTab = 0 }
                                    SlantedOptionButton("Infos (${nHumans}j)", guestTab == 1, "lan_guest_tab_info") { guestTab = 1 }
                                }
                                IconButton(
                                    onClick = { showRightDrawer = false },
                                    modifier = Modifier.size(48.dp).testTag("lan_collapse_right_drawer")
                                ) {
                                    Icon(Icons.Default.ChevronRight, contentDescription = "Masquer le panneau", tint = AreneColors.CyanAccent)
                                }
                            }

                            if (guestTab == 0) {
                                CustomizerSubTabBar(
                                    selectedCustTab = selectedCustTab,
                                    onSelectCustTab = onSelectCustTab
                                )
                                LoadoutSummaryStrip(loadout = loadout)
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AnimatedContent(
                                    targetState = guestTab,
                                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(130)) },
                                    label = "lanGuestTabAnim"
                                ) { gTab ->
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (gTab == 0) {
                                            AnimatedContent(
                                                targetState = selectedCustTab,
                                                transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) },
                                                label = "lanGuestCustTabAnim"
                                            ) { tab ->
                                                CharacterCustomizerContent(
                                                    profile = profile,
                                                    loadout = loadout,
                                                    selectedCustTab = tab,
                                                    selectedWeaponCat = selectedWeaponCat,
                                                    selectedPart = selectedPart,
                                                    onSelectPart = { selectedPart = it },
                                                    onSelectWeaponCat = onSelectWeaponCat,
                                                    onUpdateLoadout = onUpdateLoadout,
                                                    onRandomize = onRandomizeLook,
                                                    onReset = onResetLook,
                                                    tagPrefix = "lan_"
                                                )
                                            }
                                        } else {
                                            GuestReadOnlyRoomCard(cfg = lanState.roomCfg, soloNoBots = lanState.soloNoBots)
                                            if (lanState.roomCfg.teamMode == 1) {
                                                val me = lanState.roster.firstOrNull { it.clientId == lanState.localClientId }
                                                val myTeam = me?.team ?: 0
                                                val nT = lanState.roomCfg.numTeams.coerceIn(2, 3)
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text("Équipe :", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AreneColors.CyanAccent)
                                                    for (t in 0 until nT) {
                                                        SlantedOptionButton(
                                                            text = "${'A' + t}",
                                                            selected = myTeam == t,
                                                            tag = "lan_guest_team_$t"
                                                        ) {
                                                            onSelectMemberTeam(lanState.localClientId, t)
                                                        }
                                                    }
                                                }
                                            }
                                            SectionLabel("Joueurs connectés ($nHumans)")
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
                                    }
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = if (lanState.localReady) "Prêt ! En attente de l'hôte…" else "Personnalisez puis appuyez sur Prêt",
                                    fontSize = 10.sp,
                                    color = if (lanState.localReady) Color(0xFF7BFF9F) else AreneColors.GoldYellow,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Button(
                                    onClick = onToggleReady,
                                    shape = SlantedButtonShape(0.05f),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (lanState.localReady) AreneColors.MagentaHot else AreneColors.HealthGreen,
                                        contentColor = if (lanState.localReady) Color.White else Color(0xFF0A1F0E)
                                    ),
                                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("lan_ready_button")
                                ) {
                                    Text(
                                        text = if (lanState.localReady) "ANNULER" else "✓ PRÊT",
                                        fontFamily = BarlowDisplayFont,
                                        fontWeight = FontWeight.Black,
                                        fontStyle = FontStyle.Italic,
                                        fontSize = 16.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Identical Weapon Slot & Grenade Info/Equip Dialogs from Main Lobby
        inspectSlotIdx?.let { slotIdx ->
            LobbySlotWeaponDialog(
                slotIdx = slotIdx,
                profileLevel = profile.level,
                loadout = loadout,
                customStartWeapons = lanState.roomCfg.customStartWeapons,
                onUpdateLoadout = onUpdateLoadout,
                onDismiss = { inspectSlotIdx = null }
            )
        }
        inspectNadeId?.let { initialNadeId ->
            LobbyNadeManageDialog(
                initialNadeId = initialNadeId,
                profileLevel = profile.level,
                loadout = loadout,
                onUpdateLoadout = onUpdateLoadout,
                onDismiss = { inspectNadeId = null }
            )
        }
    }
}

@Composable
private fun DrawerToggleChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean,
    accent: Color,
    tag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 40.dp)
            .clip(SlantedButtonShape(0.06f))
            .background(if (active) accent.copy(alpha = 0.28f) else AreneColors.CardViolet.copy(alpha = 0.85f))
            .border(1.2.dp, if (active) accent else Color.White.copy(alpha = 0.35f), SlantedButtonShape(0.06f))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp)
            .testTag(tag),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = label, tint = if (active) accent else Color.White, modifier = Modifier.size(15.dp))
        Text(
            text = label,
            fontFamily = BarlowDisplayFont,
            fontWeight = FontWeight.Black,
            fontStyle = FontStyle.Italic,
            fontSize = 11.sp,
            color = if (active) accent else Color.White,
            maxLines = 1
        )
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
            .background(AreneColors.DeepViolet.copy(alpha = 0.78f))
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
            .background(AreneColors.DeepViolet.copy(alpha = 0.72f))
            .border(1.dp, AreneColors.CyanAccent.copy(alpha = 0.38f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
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
private fun LoadoutSummaryStrip(loadout: LoadoutConfig) {
    val modelName = GameCatalog.CHAR_MODELS.getOrElse(loadout.charIndex) { GameCatalog.CHAR_MODELS[0] }.name
    val mainW = GameCatalog.WEAPON_STATS.getOrNull(loadout.startWeapon)?.name ?: "Aucune"
    val meleeW = GameCatalog.WEAPON_STATS.getOrNull(loadout.meleeWeapon)?.name ?: "Aucun"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(7.dp))
            .background(Color(0x88140A34))
            .border(1.dp, AreneColors.CyanAccent.copy(alpha = 0.35f), RoundedCornerShape(7.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "$modelName · $mainW · $meleeW",
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = "${loadout.nades.size}/${GameCatalog.MAX_NADES} gren.",
            fontSize = 10.sp,
            fontWeight = FontWeight.Black,
            color = AreneColors.GoldYellow
        )
    }
}

@Composable
private fun CustomizerSubTabBar(
    selectedCustTab: Int,
    onSelectCustTab: (Int) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        listOf("Tenue", "Arme", "Caméra").forEachIndexed { idx, label ->
            val on = selectedCustTab == idx
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 40.dp)
                    .clip(SlantedButtonShape(0.06f))
                    .background(if (on) AreneColors.GoldYellow else AreneColors.CardViolet.copy(alpha = 0.88f))
                    .clickable { onSelectCustTab(idx) }
                    .padding(horizontal = 8.dp, vertical = 7.dp)
                    .testTag("lan_cust_subtab_$idx"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    fontFamily = BarlowDisplayFont,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    fontSize = 12.sp,
                    color = if (on) Color(0xFF1A0B4A) else Color.White,
                    maxLines = 1
                )
            }
        }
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
private fun GuestReadOnlyRoomCard(cfg: MatchConfig, soloNoBots: Boolean) {
    val mapName = GameCatalog.MAPS.getOrElse(cfg.mapIndex) { GameCatalog.MAPS[0] }.name
    val modeName = if (cfg.teamMode == 1) {
        "${cfg.numTeams} éq. · ${GameCatalog.TMODE_NAMES.getOrElse(cfg.teamRule) { "Combat" }}"
    } else {
        if (soloNoBots) "Solo (Humains)" else "Solo (${cfg.totalPlayers}J)"
    }
    val livesTxt = if (cfg.lives == 0) "∞ vies" else "${cfg.lives} vie(s)"
    val timeTxt = if (cfg.timeLimitSec == 0) "Illimité" else "${cfg.timeLimitSec / 60} min"
    val cargoTxt = if (cfg.effectiveCargo) "Cargo ON" else "Cargo OFF"
    val zoneTxt = if (cfg.zoneEnabled) "Zone ON" else "Zone OFF"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(AreneColors.CardViolet.copy(alpha = 0.78f))
            .border(1.dp, AreneColors.GoldYellow.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .padding(8.dp)
            .testTag("lan_guest_readonly_cfg"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = "PARTIE HÔTE (LECTURE SEULE)",
            fontFamily = BarlowDisplayFont,
            fontWeight = FontWeight.Black,
            fontStyle = FontStyle.Italic,
            fontSize = 10.sp,
            color = AreneColors.GoldYellow
        )
        Text("$mapName · $modeName", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("$livesTxt · $timeTxt · $cargoTxt · $zoneTxt", fontSize = 10.sp, color = AreneColors.CyanAccent, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
            text = "Les joueurs sur le même Wi-Fi / point d'accès voient la salle automatiquement, ou peuvent utiliser ce QR Code / Code :",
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
            modifier = Modifier.testTag("lan_copy_code_button")
        ) {
            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
            Text("Copier le code", fontSize = 11.sp)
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
            .clip(RoundedCornerShape(7.dp))
            .background(if (isLocal) AreneColors.GoldYellow.copy(alpha = 0.18f) else Color(0x66090418))
            .border(1.dp, if (member.ready) statusCol.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.16f), RoundedCornerShape(7.dp))
            .padding(horizontal = 7.dp, vertical = 5.dp)
            .testTag("lan_roster_member_${member.slot}"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(statusCol)
                    .border(1.dp, Color.White, CircleShape)
            )
            Column(modifier = Modifier.weight(1f)) {
                val suffix = if (member.slot == 0) " (Hôte)" else ""
                Text(
                    text = "${member.name}$suffix",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isLocal) AreneColors.GoldYellow else Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Niv. ${member.level} · ${if (member.ready) "Prêt" else "Attente"}",
                    fontSize = 9.sp,
                    color = if (member.ready) Color(0xFF9EFFBE) else Color(0xFFFF9E9E)
                )
            }
        }

        if (isTeamMode && numTeams >= 2) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(teamCol.copy(alpha = 0.28f))
                    .border(1.dp, teamCol, RoundedCornerShape(5.dp))
                    .clickable(enabled = canChangeTeam, onClick = onCycleTeam)
                    .padding(horizontal = 6.dp, vertical = 3.dp)
                    .testTag("lan_member_team_${member.slot}")
            ) {
                Text(
                    text = "Éq.${'A' + member.team}",
                    fontSize = 10.sp,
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
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = label,
            fontFamily = BarlowDisplayFont,
            fontWeight = FontWeight.Black,
            fontStyle = FontStyle.Italic,
            fontSize = 11.sp,
            color = AreneColors.CyanAccent,
            modifier = Modifier.width(68.dp)
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            content()
        }
    }
}
