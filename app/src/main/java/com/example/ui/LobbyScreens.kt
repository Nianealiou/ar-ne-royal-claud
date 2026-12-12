package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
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
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.data.*

@Composable
fun LobbyHeader(
    activeScreen: AppScreen,
    profile: ProfileState,
    avatarColor: Color,
    isPaused: Boolean,
    onSelectTab: (AppScreen) -> Unit,
    onRenameProfile: (String) -> Unit
) {
    var showRenameDialog by remember { mutableStateOf(false) }
    var draftName by remember(profile.name) { mutableStateOf(profile.name) }

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Nom du joueur", fontFamily = BarlowDisplayFont, fontWeight = FontWeight.Black) },
            text = {
                OutlinedTextField(
                    value = draftName,
                    onValueChange = { draftName = it.take(16) },
                    singleLine = true,
                    label = { Text("Pseudo") },
                    modifier = Modifier.testTag("profile_name_input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameProfile(draftName)
                        showRenameDialog = false
                    },
                    modifier = Modifier.testTag("profile_name_save_button")
                ) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Annuler") }
            }
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val compactHeader = maxWidth < 680.dp
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(AreneColors.DeepViolet.copy(alpha = 0.94f), Color.Transparent)))
                .statusBarsPadding()
                .padding(horizontal = if (compactHeader) 10.dp else 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!isPaused) {
                Row(horizontalArrangement = Arrangement.spacedBy(if (compactHeader) 2.dp else 4.dp)) {
                    HeaderTab("JOUER", activeScreen == AppScreen.LOBBY, "tab_play_button", compactHeader) {
                        onSelectTab(AppScreen.LOBBY)
                    }
                    HeaderTab("PERSONNALISER", activeScreen == AppScreen.CUSTOMIZER, "tab_custom_button", compactHeader) {
                        onSelectTab(AppScreen.CUSTOMIZER)
                    }
                    HeaderTab("PARAMÈTRES", activeScreen == AppScreen.SETTINGS, "tab_settings_button", compactHeader) {
                        onSelectTab(AppScreen.SETTINGS)
                    }
                }
            } else {
            Text(
                text = "PAUSE",
                fontFamily = BarlowDisplayFont,
                fontWeight = FontWeight.Black,
                fontStyle = FontStyle.Italic,
                fontSize = 22.sp,
                color = AreneColors.GoldYellow
            )
        }

        // Profile Pill
        Row(
            modifier = Modifier
                .clip(SlantedButtonShape(0.06f))
                .background(AreneColors.CardViolet.copy(alpha = 0.85f))
                .clickable { showRenameDialog = true }
                .padding(start = 8.dp, end = 14.dp, top = 5.dp, bottom = 5.dp)
                .testTag("profile_badge_button"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(avatarColor)
                    .border(2.5.dp, AreneColors.GoldYellow, CircleShape)
            )
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = profile.name,
                        fontFamily = BarlowDisplayFont,
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic,
                        fontSize = 14.sp,
                        color = Color.White
                    )
                    Icon(Icons.Default.Edit, contentDescription = "Modifier le profil", tint = AreneColors.CyanAccent, modifier = Modifier.size(12.dp))
                }
                Text(text = "Niv. ${profile.level}", fontSize = 11.sp, color = AreneColors.CyanAccent)
                Box(
                    modifier = Modifier
                        .width(104.dp)
                        .height(5.dp)
                        .background(Color.Black.copy(alpha = 0.55f))
                ) {
                    val frac = (profile.xp.toFloat() / profile.xpForNext()).coerceIn(0f, 1f)
                    Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(frac).background(AreneColors.GoldYellow))
                }
            }
        }
        }
    }
}

@Composable
private fun HeaderTab(label: String, selected: Boolean, tag: String, compact: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 8.dp else 12.dp, vertical = 10.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = label,
                fontFamily = BarlowDisplayFont,
                fontWeight = FontWeight.Black,
                fontStyle = FontStyle.Italic,
                fontSize = if (compact) 13.sp else 16.sp,
                color = if (selected) AreneColors.GoldYellow else Color.White.copy(alpha = 0.72f)
            )
            if (selected) {
                Spacer(Modifier.height(2.dp))
                Box(modifier = Modifier.width(if (compact) 30.dp else 42.dp).height(3.dp).background(AreneColors.GoldYellow))
            }
        }
    }
}

@Composable
fun LobbyScreen(
    profile: ProfileState,
    loadout: LoadoutConfig,
    matchCfg: MatchConfig,
    isPaused: Boolean,
    leaderboard: List<LeaderboardRowUi> = emptyList(),
    updateInfo: AppUpdateInfo = AppUpdateInfo(),
    showTutorialDialog: Boolean = false,
    onSelectTab: (AppScreen) -> Unit,
    onRenameProfile: (String) -> Unit,
    onSelectMap: (Int) -> Unit,
    onOpenModes: () -> Unit,
    onPlayOrResume: () -> Unit,
    onQuitMatch: () -> Unit,
    onOrbitCharacter: (Float) -> Unit,
    onUpdateClick: () -> Unit = {},
    onConfirmTutorial: (Boolean) -> Unit = {},
    onDismissTutorial: () -> Unit = {}
) {
    val avatarColor = Color((loadout.look.top ?: loadout.color) or 0xFF000000.toInt())
    var inspectWeapon by remember { mutableStateOf<WeaponStat?>(null) }
    var inspectNade by remember { mutableStateOf<GrenadeDef?>(null) }

    if (isPaused) {
        BackHandler { onPlayOrResume() }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onOrbitCharacter(dragAmount.x * 0.01f)
                }
            }
    ) {
        val rightCardWidth = minOf(208.dp, (maxWidth * 0.34f).coerceAtLeast(168.dp))
        val squadWidth = minOf(168.dp, (maxWidth * 0.25f).coerceAtLeast(132.dp))
        val invDockMaxWidth = (maxWidth - rightCardWidth - 40.dp).coerceAtLeast(180.dp)

        var lobbyEntered by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { lobbyEntered = true }

        val pulseInf = rememberInfiniteTransition(label = "lobbyPulse")
        val playGlow by pulseInf.animateFloat(
            initialValue = 1f,
            targetValue = 1.03f,
            animationSpec = infiniteRepeatable(tween(1300), RepeatMode.Reverse),
            label = "playScale"
        )

        LobbyHeader(
            activeScreen = AppScreen.LOBBY,
            profile = profile,
            avatarColor = avatarColor,
            isPaused = isPaused,
            onSelectTab = onSelectTab,
            onRenameProfile = onRenameProfile
        )

        if (!isPaused) {
            // Top-Left Active Group / Squad Slots (no empty placeholder buttons)
            AnimatedVisibility(
                visible = lobbyEntered,
                enter = fadeIn(tween(260)) + slideInHorizontally(tween(280)) { -it / 3 },
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = 12.dp, top = 64.dp)
            ) {
                Column(
                    modifier = Modifier.width(squadWidth),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    val allyCount = if (matchCfg.teamMode == 1) (matchCfg.teamSizes.getOrElse(matchCfg.myTeam.coerceAtLeast(0)) { 2 } - 1).coerceAtLeast(0) else 0
                    SquadSlot(profile.name, "Niv. ${profile.level}", avatarColor)
                    for (i in 1..allyCount) {
                        SquadSlot("Allié $i", "Équipe", AreneColors.CyanAccent)
                    }
                }
            }

            // GitHub Update Pill (when available)
            if (updateInfo.available) {
                val label = when {
                    updateInfo.downloading -> "MAJ ${(updateInfo.downloadProgress * 100).toInt()}%"
                    updateInfo.error != null -> "RÉESSAYER MAJ"
                    else -> "MAJ v${updateInfo.latestVersion}"
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(end = 14.dp, top = 64.dp)
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(SlantedButtonShape(0.08f))
                        .background(AreneColors.CyanAccent.copy(alpha = 0.92f))
                        .border(1.5.dp, Color.White, SlantedButtonShape(0.08f))
                        .clickable(enabled = !updateInfo.downloading, onClick = onUpdateClick)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("lobby_update_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.SystemUpdate, contentDescription = "Mise à jour", tint = Color(0xFF0A1633), modifier = Modifier.size(18.dp))
                    Text(
                        text = label,
                        fontFamily = BarlowDisplayFont,
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic,
                        fontSize = 12.sp,
                        color = Color(0xFF0A1633)
                    )
                }
            }

            // Compact Bottom-Left Equipped Inventory Dock (tap any item for details)
            val primaryStat = GameCatalog.WEAPON_STATS.getOrElse(loadout.startWeapon) { GameCatalog.WEAPON_STATS[6] }
            val meleeStat = GameCatalog.WEAPON_STATS.getOrElse(loadout.meleeWeapon) { GameCatalog.WEAPON_STATS[14] }
            val nadeCounts = loadout.nades.groupingBy { it }.eachCount()
            AnimatedVisibility(
                visible = lobbyEntered,
                enter = fadeIn(tween(280)) + slideInVertically(tween(300)) { it / 2 },
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 12.dp, bottom = 10.dp)
            ) {
                Column(
                    modifier = Modifier.widthIn(max = invDockMaxWidth),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "ÉQUIPEMENT · Détails",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = AreneColors.CyanAccent.copy(alpha = 0.9f)
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        InventoryDockChip(
                            title = primaryStat.name,
                            sub = if (loadout.dualPistol && primaryStat.cat == "Pistolet") "Double" else primaryStat.cat,
                            accent = Color(primaryStat.rarityColorHex),
                            tag = "lobby_inv_primary"
                        ) { inspectWeapon = primaryStat }
                        InventoryDockChip(
                            title = meleeStat.name,
                            sub = "CàC",
                            accent = AreneColors.GoldYellow,
                            tag = "lobby_inv_melee"
                        ) { inspectWeapon = meleeStat }
                        nadeCounts.forEach { (nadeId, count) ->
                            val nd = GameCatalog.GRENADES.getOrElse(nadeId) { GameCatalog.GRENADES[0] }
                            InventoryDockChip(
                                title = "×$count ${nd.name}",
                                sub = "Gren.",
                                accent = Color(nd.colorHex),
                                tag = "lobby_inv_nade_$nadeId"
                            ) { inspectNade = nd }
                        }
                    }
                }
            }

            // Compact Dynamic Right Stack: Map Dropdown + Mode Card above Play button
            val modeTitle = if (matchCfg.teamMode == 1) "ÉQUIPE" else if (matchCfg.isRespawn) "MATCH À MORT" else "SOLO"
            val currentMap = GameCatalog.MAPS.getOrElse(matchCfg.mapIndex) { GameCatalog.MAPS[0] }
            val ruleName = if (matchCfg.teamMode == 1) GameCatalog.TMODE_NAMES[matchCfg.teamRule] else "${matchCfg.totalPlayers}J"
            var mapDropdownOpen by remember { mutableStateOf(false) }
            val mapArrowRot by animateFloatAsState(
                targetValue = if (mapDropdownOpen) 180f else 0f,
                animationSpec = tween(180),
                label = "mapArrowRot"
            )

            AnimatedVisibility(
                visible = lobbyEntered,
                enter = fadeIn(tween(280)) + slideInHorizontally(tween(300)) { it / 3 },
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 14.dp, bottom = 70.dp)
            ) {
                Column(
                    modifier = Modifier.width(rightCardWidth),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Compact Map Dropdown Selector
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(AreneColors.CardViolet.copy(alpha = 0.92f))
                                .border(
                                    width = if (mapDropdownOpen) 1.8.dp else 1.2.dp,
                                    color = if (mapDropdownOpen) AreneColors.GoldYellow else AreneColors.CyanAccent.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(9.dp)
                                )
                                .clickable { mapDropdownOpen = !mapDropdownOpen }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("lobby_map_dropdown"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Map,
                                    contentDescription = "Terrain",
                                    tint = AreneColors.CyanAccent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Column {
                                    Text(
                                        text = "TERRAIN",
                                        fontSize = 8.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = AreneColors.CyanAccent
                                    )
                                    Text(
                                        text = currentMap.name,
                                        fontFamily = BarlowDisplayFont,
                                        fontWeight = FontWeight.Black,
                                        fontStyle = FontStyle.Italic,
                                        fontSize = 13.sp,
                                        color = AreneColors.GoldYellow,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = "Choisir le terrain",
                                tint = AreneColors.GoldYellow,
                                modifier = Modifier
                                    .size(20.dp)
                                    .rotate(mapArrowRot)
                            )
                        }

                        DropdownMenu(
                            expanded = mapDropdownOpen,
                            onDismissRequest = { mapDropdownOpen = false },
                            modifier = Modifier
                                .width(rightCardWidth)
                                .background(AreneColors.DeepViolet)
                                .border(1.5.dp, AreneColors.CyanAccent.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                        ) {
                            GameCatalog.MAPS.forEach { m ->
                                val selectedMap = m.id == matchCfg.mapIndex
                                DropdownMenuItem(
                                    modifier = Modifier
                                        .background(if (selectedMap) AreneColors.GoldYellow.copy(alpha = 0.16f) else Color.Transparent)
                                        .testTag("map_chip_${m.key}"),
                                    text = {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = m.name,
                                                    fontFamily = BarlowDisplayFont,
                                                    fontWeight = FontWeight.Black,
                                                    fontStyle = FontStyle.Italic,
                                                    fontSize = 13.sp,
                                                    color = if (selectedMap) AreneColors.GoldYellow else Color.White,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (m.undergroundOnly) {
                                                    Text(
                                                        text = "Sous-sol · Pas de cargo",
                                                        fontSize = 9.sp,
                                                        color = AreneColors.CyanAccent
                                                    )
                                                }
                                            }
                                            if (selectedMap) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = "Sélectionné",
                                                    tint = AreneColors.GoldYellow,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    },
                                    onClick = {
                                        onSelectMap(m.id)
                                        mapDropdownOpen = false
                                    }
                                )
                            }
                        }
                    }

                    // Compact Mode Summary Card
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(58.dp)
                            .clip(SlantedButtonShape(0.04f))
                            .background(AreneColors.CardViolet.copy(alpha = 0.94f))
                            .border(1.dp, Color.White.copy(alpha = 0.18f), SlantedButtonShape(0.04f))
                            .clickable(onClick = onOpenModes)
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                            .testTag("mode_summary_card"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(AreneColors.CyanAccent.copy(alpha = 0.42f), AreneColors.MagentaHot.copy(alpha = 0.52f))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Public, contentDescription = "Modes de jeu", tint = AreneColors.GoldYellow, modifier = Modifier.size(22.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("MODE", fontSize = 8.sp, color = AreneColors.CyanAccent, fontWeight = FontWeight.Bold)
                            Text(
                                text = modeTitle,
                                fontFamily = BarlowDisplayFont,
                                fontWeight = FontWeight.Black,
                                fontStyle = FontStyle.Italic,
                                fontSize = 15.sp,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "$ruleName · Changer ›",
                                fontSize = 10.sp,
                                color = Color.White.copy(alpha = 0.82f),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        } else {
            // Live Leaderboard Card in Pause overlay (centered with safe margins above Quit/Resume)
            if (leaderboard.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(top = 36.dp, bottom = 76.dp, start = 20.dp, end = 20.dp)
                        .widthIn(min = 260.dp, max = 420.dp)
                        .heightIn(max = (maxHeight - 170.dp).coerceAtLeast(130.dp))
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xDE160A36))
                        .border(2.dp, AreneColors.CyanAccent.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                        .verticalScroll(rememberScrollState())
                        .testTag("pause_leaderboard_card"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "CLASSEMENT EN DIRECT",
                            fontFamily = BarlowDisplayFont,
                            fontWeight = FontWeight.Black,
                            fontStyle = FontStyle.Italic,
                            fontSize = 15.sp,
                            color = AreneColors.GoldYellow
                        )
                        Text("ÉLIM. / MORTS", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AreneColors.CyanAccent)
                    }
                    leaderboard.forEachIndexed { idx, row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (row.isLocalPlayer) AreneColors.GoldYellow.copy(alpha = 0.22f)
                                    else Color.White.copy(alpha = 0.06f)
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "#${idx + 1}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Black,
                                    color = if (idx == 0) AreneColors.GoldYellow else AreneColors.CyanAccent
                                )
                                Text(
                                    text = row.name,
                                    fontSize = 13.sp,
                                    fontWeight = if (row.isLocalPlayer) FontWeight.Black else FontWeight.SemiBold,
                                    color = if (!row.alive) Color.White.copy(alpha = 0.45f) else if (row.isLocalPlayer) AreneColors.GoldYellow else Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "${row.kills} / ${row.deaths}" + if (!row.alive) " · KO" else "",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (!row.alive) Color(0xFFFF7A7A) else Color.White
                            )
                        }
                    }
                }
            }

            // Quit match button in Pause overlay
            Button(
                onClick = onQuitMatch,
                shape = SlantedButtonShape(0.05f),
                colors = ButtonDefaults.buttonColors(containerColor = AreneColors.MagentaHot, contentColor = Color.White),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 16.dp, bottom = 14.dp)
                    .height(52.dp)
                    .testTag("pause_quit_button")
            ) {
                Text("QUITTER", fontFamily = BarlowDisplayFont, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, fontSize = 18.sp)
            }
        }

        // Compact Animated Play / Resume Button
        Button(
            onClick = onPlayOrResume,
            shape = SlantedButtonShape(0.05f),
            colors = ButtonDefaults.buttonColors(containerColor = AreneColors.GoldYellow, contentColor = Color(0xFF1A0B4A)),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 14.dp, bottom = 12.dp)
                .width(rightCardWidth)
                .height(48.dp)
                .scale(if (isPaused) 1f else playGlow)
                .testTag("play_resume_button")
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(21.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                text = if (isPaused) "REPRENDRE" else "JOUER",
                fontFamily = BarlowDisplayFont,
                fontWeight = FontWeight.Black,
                fontStyle = FontStyle.Italic,
                fontSize = 21.sp
            )
        }

        // Weapon / Grenade Inspect Dialog
        inspectWeapon?.let { w ->
            val (desc, tip) = GameCatalog.weaponInfo(w)
            InspectItemDialog(
                title = w.name,
                subtitle = "${w.cat} · Dégâts ${w.dmg.toInt()} · Chargeur ${if (w.mag > 0) w.mag else "∞"}",
                accent = Color(w.rarityColorHex),
                description = desc,
                tip = tip,
                onDismiss = { inspectWeapon = null }
            )
        }
        inspectNade?.let { nd ->
            InspectItemDialog(
                title = "Grenade ${nd.name}",
                subtitle = "Objet tactique lançable",
                accent = Color(nd.colorHex),
                description = nd.description,
                tip = nd.tip,
                onDismiss = { inspectNade = null }
            )
        }

        // Multi-Page First-Launch / Pre-Match Tutorial Modal
        if (showTutorialDialog) {
            TutorialModalDialog(
                onConfirmPlay = onConfirmTutorial,
                onDismiss = onDismissTutorial
            )
        }
    }
}

@Composable
private fun InventoryDockChip(
    title: String,
    sub: String,
    accent: Color,
    tag: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = 48.dp)
            .clickable(onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(AreneColors.CardViolet.copy(alpha = 0.88f))
                .border(1.2.dp, accent, RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(accent))
            Column {
                Text(
                    text = title,
                    fontFamily = BarlowDisplayFont,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    fontSize = 11.sp,
                    color = Color.White,
                    maxLines = 1
                )
                Text(text = sub, fontSize = 9.sp, color = Color.White.copy(alpha = 0.72f), maxLines = 1)
            }
        }
    }
}

@Composable
private fun InspectItemDialog(
    title: String,
    subtitle: String,
    accent: Color,
    description: String,
    tip: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AreneColors.DeepViolet,
        title = {
            Column {
                Text(
                    text = title,
                    fontFamily = BarlowDisplayFont,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    fontSize = 22.sp,
                    color = accent
                )
                Text(text = subtitle, fontSize = 12.sp, color = AreneColors.CyanAccent)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(text = description, fontSize = 14.sp, color = Color.White)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(AreneColors.GoldYellow.copy(alpha = 0.16f))
                        .border(1.dp, AreneColors.GoldYellow.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = AreneColors.GoldYellow, modifier = Modifier.size(18.dp))
                    Text(text = tip, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AreneColors.GoldYellow)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("inspect_close_button")) {
                Text("FERMER", color = AreneColors.CyanAccent, fontWeight = FontWeight.Black)
            }
        }
    )
}

private data class TutorialPageData(
    val title: String,
    @DrawableRes val captureRes: Int,
    val captureDesc: String,
    val bullets: String,
    val gaugesHint: String
)

@Composable
private fun TutorialModalDialog(
    onConfirmPlay: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val pages = remember {
        listOf(
            TutorialPageData(
                title = "DÉPLACEMENT, JAUGES & JETPACK",
                captureRes = R.drawable.img_tut_move,
                captureDesc = "Capture des commandes de déplacement, sprint, jetpack et jauges",
                bullets = "• Joystick gauche : avancer/pivoter.\n" +
                    "• Sprint (à droite) : vitesse accrue.\n" +
                    "• Saut : 1er appui = saut normal · 2e appui en l'air = Jetpack !",
                gaugesHint = "Jauges : Bleu = Bouclier · Vert = PV · Fines barres = Carburant Jetpack & Endurance (ne baisse qu'en sprint ou esquive)."
            ),
            TutorialPageData(
                title = "VISÉE VERROUILLÉE & ESQUIVE",
                captureRes = R.drawable.img_tut_aim,
                captureDesc = "Capture de la visée zoom verrouillée et du bouton Esquive",
                bullets = "• Bouton Viser (bascule) : 1er appui verrouille le zoom (déplacement bloqué) · 2e appui déverrouille.\n" +
                    "• À gauche, pompez Esquive rapidement pour glisser de gauche à droite.",
                gaugesHint = "L'esquive clignotante consomme l'Endurance (barre fine verte) et s'arrête dès que vous cessez de pomper."
            ),
            TutorialPageData(
                title = "TIR, COUTEAU & MENU GRENADES",
                captureRes = R.drawable.img_tut_weapons,
                captureDesc = "Capture du bouton Tir, des emplacements d'armes, du couteau et de la courbe de grenade",
                bullets = "• Maintenez Tir pour tirer en continu tout en glissant pour viser.\n" +
                    "• Emplacements du bas : tapez pour équiper (Couteau inclus), appui long pour jeter.\n" +
                    "• Maintenez Grenade pour viser la courbe ; touchez le badge grenade pour ouvrir le menu déroulant.",
                gaugesHint = "Chaque type de grenade produit son effet unique (explosion, fumigène, gaz toxique, dôme bouclier, incendiaire)."
            ),
            TutorialPageData(
                title = "CARTE, CLASSEMENT, COFFRES & CARGO",
                captureRes = R.drawable.img_tut_world,
                captureDesc = "Capture de la mini-carte, du classement en direct, du chrono, des coffres et du cargo",
                bullets = "• Haut gauche : Mini-carte, survivants, éliminations et Classement en direct dépliable.\n" +
                    "• Haut centre : Chrono de manche (bip d'alerte dans les dernières secondes).\n" +
                    "• Coffres dorés : se réapprovisionnent après 25 s · Cargo configurable dans Modes.",
                gaugesHint = "Restez dans la zone de sécurité bleue sur la mini-carte et visez la tête pour un Headshot !"
            )
        )
    }
    var page by remember { mutableIntStateOf(0) }
    var dontShowAgain by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(AreneColors.DeepViolet)
                .border(2.dp, AreneColors.CyanAccent, RoundedCornerShape(14.dp))
                .padding(14.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "GUIDE VISUEL DU COMBATTANT",
                    fontFamily = BarlowDisplayFont,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    fontSize = 17.sp,
                    color = AreneColors.GoldYellow
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    pages.indices.forEach { idx ->
                        Box(
                            modifier = Modifier
                                .size(width = if (idx == page) 16.dp else 7.dp, height = 7.dp)
                                .clip(CircleShape)
                                .background(if (idx == page) AreneColors.GoldYellow else Color.White.copy(alpha = 0.28f))
                        )
                    }
                    Text(
                        text = "${page + 1}/${pages.size}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                        color = AreneColors.CyanAccent
                    )
                }
            }

            AnimatedContent(
                targetState = page,
                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
                label = "tutPageAnim"
            ) { currentIdx ->
                val pg = pages[currentIdx]
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(AreneColors.CardViolet.copy(alpha = 0.88f))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = pg.title,
                        fontFamily = BarlowDisplayFont,
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic,
                        fontSize = 14.sp,
                        color = AreneColors.CyanAccent
                    )
                    Image(
                        painter = painterResource(pg.captureRes),
                        contentDescription = pg.captureDesc,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 108.dp, max = 148.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(1.5.dp, AreneColors.GoldYellow.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                    )
                    Text(
                        text = pg.bullets,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = Color.White
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(AreneColors.CyanAccent.copy(alpha = 0.14f))
                            .border(1.dp, AreneColors.CyanAccent.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = pg.gaugesHint,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AreneColors.GoldYellow,
                            lineHeight = 15.sp
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clickable { dontShowAgain = !dontShowAgain }
                    .testTag("tutorial_dont_show_checkbox"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = dontShowAgain,
                    onCheckedChange = { dontShowAgain = it },
                    colors = CheckboxDefaults.colors(checkedColor = AreneColors.GoldYellow)
                )
                Text("Ne plus me le montrer", color = Color.White, fontSize = 12.sp)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { if (page > 0) page-- else onDismiss() },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("tutorial_prev_button")
                ) {
                    Text(if (page > 0) "‹ Précédent" else "Annuler", color = Color.White.copy(alpha = 0.8f), fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = {
                        if (page < pages.lastIndex) page++
                        else onConfirmPlay(dontShowAgain)
                    },
                    shape = SlantedButtonShape(0.06f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (page < pages.lastIndex) AreneColors.CyanAccent else AreneColors.GoldYellow,
                        contentColor = Color(0xFF140A34)
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("tutorial_next_button")
                ) {
                    Text(
                        text = if (page < pages.lastIndex) "SUIVANT ›" else "JOUER ▶",
                        fontFamily = BarlowDisplayFont,
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic,
                        fontSize = 15.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun SquadSlot(name: String, sub: String, color: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(SlantedButtonShape(0.05f))
            .background(AreneColors.CardViolet.copy(alpha = 0.86f))
            .border(1.dp, color.copy(alpha = 0.45f), SlantedButtonShape(0.05f))
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(color)
        )
        Column {
            Text(
                text = name,
                fontFamily = BarlowDisplayFont,
                fontWeight = FontWeight.Black,
                fontStyle = FontStyle.Italic,
                fontSize = 12.sp,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(text = sub, fontSize = 9.sp, color = AreneColors.CyanAccent)
        }
    }
}
