package com.example.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    onSelectTab: (AppScreen) -> Unit,
    onRenameProfile: (String) -> Unit,
    onSelectMap: (Int) -> Unit,
    onOpenModes: () -> Unit,
    onPlayOrResume: () -> Unit,
    onQuitMatch: () -> Unit,
    onOrbitCharacter: (Float) -> Unit
) {
    val avatarColor = Color((loadout.look.top ?: loadout.color) or 0xFF000000.toInt())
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
        val rightCardWidth = minOf(268.dp, (maxWidth * 0.42f).coerceAtLeast(200.dp))
        val squadWidth = minOf(184.dp, (maxWidth * 0.28f).coerceAtLeast(140.dp))
        val mapBarMaxWidth = (maxWidth - squadWidth - 44.dp).coerceAtLeast(200.dp)

        LobbyHeader(
            activeScreen = AppScreen.LOBBY,
            profile = profile,
            avatarColor = avatarColor,
            isPaused = isPaused,
            onSelectTab = onSelectTab,
            onRenameProfile = onRenameProfile
        )

        if (!isPaused) {
            // Left Group / Squad Slots
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = 14.dp, top = 66.dp)
                    .width(squadWidth),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val allyCount = if (matchCfg.teamMode == 1) (matchCfg.teamSizes.getOrElse(matchCfg.myTeam.coerceAtLeast(0)) { 2 } - 1).coerceAtLeast(0) else 0
                SquadSlot(profile.name, "Niv. ${profile.level}", avatarColor, empty = false)
                for (i in 1..3) {
                    if (i <= allyCount) {
                        SquadSlot("Allié $i", "Bot", AreneColors.CyanAccent, empty = false)
                    } else {
                        SquadSlot("Place libre", "Équipe / LAN", Color.Transparent, empty = true)
                    }
                }
            }

            // Right Map Bar (scrolls horizontally on narrow phones so it never overlaps squad list)
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 16.dp, bottom = 166.dp)
                    .widthIn(max = mapBarMaxWidth)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                GameCatalog.MAPS.forEach { m ->
                    val on = m.id == matchCfg.mapIndex
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (on) AreneColors.CardViolet else Color(0xDD1F1249))
                            .border(2.dp, if (on) AreneColors.GoldYellow else Color.White.copy(alpha = 0.22f), RoundedCornerShape(10.dp))
                            .clickable { onSelectMap(m.id) }
                            .padding(horizontal = 11.dp, vertical = 7.dp)
                            .testTag("map_chip_${m.key}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = m.name,
                            fontFamily = BarlowDisplayFont,
                            fontWeight = FontWeight.Black,
                            fontStyle = FontStyle.Italic,
                            fontSize = 12.sp,
                            color = if (on) AreneColors.GoldYellow else Color.White
                        )
                    }
                }
            }

            // Right Mode Summary Card
            val modeTitle = if (matchCfg.teamMode == 1) "ÉQUIPE" else if (matchCfg.isRespawn) "MATCH À MORT" else "SOLO"
            val mapName = GameCatalog.MAPS[matchCfg.mapIndex].name
            val ruleName = if (matchCfg.teamMode == 1) GameCatalog.TMODE_NAMES[matchCfg.teamRule] else "${matchCfg.totalPlayers}J"
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 16.dp, bottom = 82.dp)
                    .width(rightCardWidth)
                    .height(78.dp)
                    .clip(SlantedButtonShape(0.03f))
                    .background(AreneColors.CardViolet.copy(alpha = 0.94f))
                    .clickable(onClick = onOpenModes)
                    .padding(10.dp)
                    .testTag("mode_summary_card"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(AreneColors.CyanAccent.copy(alpha = 0.4f), AreneColors.MagentaHot.copy(alpha = 0.5f))
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Public, contentDescription = "Modes de jeu", tint = AreneColors.GoldYellow, modifier = Modifier.size(32.dp))
                }
                Column {
                    Text("MODE", fontSize = 10.sp, color = AreneColors.CyanAccent, fontWeight = FontWeight.Bold)
                    Text(
                        text = modeTitle,
                        fontFamily = BarlowDisplayFont,
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic,
                        fontSize = 19.sp,
                        color = Color.White
                    )
                    Text(
                        text = "$mapName · $ruleName ›",
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = 0.85f)
                    )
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

        // Play / Resume Button
        Button(
            onClick = onPlayOrResume,
            shape = SlantedButtonShape(0.05f),
            colors = ButtonDefaults.buttonColors(containerColor = AreneColors.GoldYellow, contentColor = Color(0xFF1A0B4A)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 16.dp, bottom = 14.dp)
                .width(rightCardWidth)
                .height(60.dp)
                .testTag("play_resume_button")
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (isPaused) "REPRENDRE" else "JOUER",
                fontFamily = BarlowDisplayFont,
                fontWeight = FontWeight.Black,
                fontStyle = FontStyle.Italic,
                fontSize = 28.sp
            )
        }
    }
}

@Composable
private fun SquadSlot(name: String, sub: String, color: Color, empty: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(SlantedButtonShape(0.05f))
            .background(if (empty) Color.White.copy(alpha = 0.08f) else AreneColors.CardViolet.copy(alpha = 0.85f))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(if (empty) Color.White.copy(alpha = 0.16f) else color)
        )
        Column {
            Text(
                text = name,
                fontFamily = BarlowDisplayFont,
                fontWeight = FontWeight.Black,
                fontStyle = FontStyle.Italic,
                fontSize = 13.sp,
                color = if (empty) Color.White.copy(alpha = 0.5f) else Color.White
            )
            Text(text = sub, fontSize = 10.sp, color = AreneColors.CyanAccent)
        }
    }
}
