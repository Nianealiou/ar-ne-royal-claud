package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.GameCatalog
import com.example.data.MatchConfig

@Composable
fun ModesScreen(
    matchCfg: MatchConfig,
    onUpdateMatchCfg: ((MatchConfig) -> MatchConfig) -> Unit,
    onOpenLan: () -> Unit,
    onBack: () -> Unit
) {
    var showOptionsPage by remember { mutableStateOf(false) }

    BackHandler {
        if (showOptionsPage) showOptionsPage = false else onBack()
    }

    if (!showOptionsPage) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xF5150B3A), Color(0xF52B1A6B))))
                .safeDrawingPadding()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Header row
            Box(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(SlantedButtonShape(0.06f))
                        .background(AreneColors.CardViolet)
                        .clickable(onClick = onBack)
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .testTag("modes_back_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text("‹ Retour", fontFamily = BarlowDisplayFont, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, color = Color.White)
                }
                Text(
                    text = "MODES DE JEU",
                    fontFamily = BarlowDisplayFont,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    fontSize = 24.sp,
                    color = AreneColors.GoldYellow,
                    modifier = Modifier.align(Alignment.Center)
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(SlantedButtonShape(0.06f))
                        .background(AreneColors.CyanAccent.copy(alpha = 0.22f))
                        .border(1.2.dp, AreneColors.CyanAccent, SlantedButtonShape(0.06f))
                        .clickable { showOptionsPage = true }
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .testTag("modes_open_options_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Options ›",
                        fontFamily = BarlowDisplayFont,
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic,
                        color = AreneColors.CyanAccent
                    )
                }
            }

            // Spacious mode cards centered cleanly
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 14.dp)
            ) {
                item {
                    ModeCard(
                        title = "Mode Normal",
                        desc = "Chacun pour soi sur l'arène, avec bots, vies et zone réglables.",
                        sub = if (matchCfg.isRespawn) "Réapparition · Configurer ›" else "Battle Royale · Configurer ›",
                        icon = Icons.Default.Person,
                        selected = matchCfg.teamMode == 0,
                        locked = false,
                        tag = "mode_card_normal",
                        onClick = {
                            onUpdateMatchCfg { it.copy(teamMode = 0) }
                            showOptionsPage = true
                        }
                    )
                }
                item {
                    ModeCard(
                        title = "Par équipe",
                        desc = "Affrontements 2 ou 3 équipes, drapeaux & domination.",
                        sub = "${GameCatalog.TMODE_NAMES[matchCfg.teamRule]} · Configurer ›",
                        icon = Icons.Default.Groups,
                        selected = matchCfg.teamMode == 1,
                        locked = false,
                        tag = "mode_card_team",
                        onClick = {
                            onUpdateMatchCfg { it.copy(teamMode = 1) }
                            showOptionsPage = true
                        }
                    )
                }
                item {
                    ModeCard(
                        title = "LAN (multijoueur)",
                        desc = "Joue à plusieurs sur le même Wi-Fi / partage.",
                        sub = "Découverte Wi-Fi + QR Code",
                        icon = Icons.Default.Wifi,
                        selected = false,
                        locked = false,
                        tag = "mode_card_lan",
                        onClick = onOpenLan
                    )
                }
                item {
                    ModeCard(
                        title = "Créatif",
                        desc = "Bientôt disponible.",
                        sub = "Verrouillé",
                        icon = Icons.Default.Lock,
                        selected = false,
                        locked = true,
                        tag = "mode_card_creative",
                        onClick = {}
                    )
                }
            }

            // Active configuration summary footer
            val mapName = GameCatalog.MAPS.getOrElse(matchCfg.mapIndex) { GameCatalog.MAPS[0] }.name
            val livesLbl = if (matchCfg.lives == 0) "∞ vies" else "${matchCfg.lives} vie(s)"
            val timeLbl = if (matchCfg.timeLimitSec == 0) "Temps illimité" else "${matchCfg.timeLimitSec / 60} min"
            val cargoLbl = if (matchCfg.effectiveCargo) "Cargo ON" else "Cargo OFF"
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xB80E0728))
                    .border(1.dp, AreneColors.CyanAccent.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                    .clickable { showOptionsPage = true }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Actuel : $mapName · $livesLbl · $timeLbl · $cargoLbl",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = 0.88f)
                )
                Text(
                    text = "TOUT RÉGLER ›",
                    fontFamily = BarlowDisplayFont,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    fontSize = 12.sp,
                    color = AreneColors.GoldYellow
                )
            }
        }
    } else {
        // Dedicated full-screen options configuration page
        val modeTitle = if (matchCfg.teamMode == 1) "OPTIONS · PAR ÉQUIPE" else "OPTIONS · MODE NORMAL"
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xF5150B3A), Color(0xF52B1A6B))))
                .safeDrawingPadding()
                .padding(14.dp)
                .testTag("mode_config_page"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(SlantedButtonShape(0.06f))
                        .background(AreneColors.CardViolet)
                        .clickable { showOptionsPage = false }
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .testTag("mode_config_back_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text("‹ Modes", fontFamily = BarlowDisplayFont, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, color = Color.White)
                }
                Text(
                    text = modeTitle,
                    fontFamily = BarlowDisplayFont,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    fontSize = 22.sp,
                    color = AreneColors.GoldYellow,
                    modifier = Modifier.align(Alignment.Center)
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(SlantedButtonShape(0.06f))
                        .background(AreneColors.GoldYellow)
                        .clickable(onClick = onBack)
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                        .testTag("mode_config_validate_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "VALIDER",
                        fontFamily = BarlowDisplayFont,
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic,
                        color = Color(0xFF1A0B4A)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(Color(0xD80E0728), RoundedCornerShape(12.dp))
                    .border(1.2.dp, AreneColors.CyanAccent.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                    .padding(14.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                RuleRow("Terrain") {
                    GameCatalog.MAPS.forEach { m ->
                        SlantedOptionButton(m.name, matchCfg.mapIndex == m.id, "rule_map_${m.id}") {
                            onUpdateMatchCfg { it.copy(mapIndex = m.id) }
                        }
                    }
                }

                if (matchCfg.teamMode == 0) {
                    RuleRow("Joueurs") {
                        listOf(2, 4, 6, 8, 9).forEach { n ->
                            SlantedOptionButton("$n", matchCfg.totalPlayers == n, "rule_n_$n") {
                                onUpdateMatchCfg { it.copy(totalPlayers = n) }
                            }
                        }
                    }
                } else {
                    RuleRow("Équipes") {
                        listOf(2, 3).forEach { n ->
                            SlantedOptionButton("$n équipes", matchCfg.numTeams == n, "rule_nt_$n") {
                                onUpdateMatchCfg { it.copy(numTeams = n) }
                            }
                        }
                    }
                    RuleRow("Règle équipe") {
                        GameCatalog.TMODE_NAMES.forEachIndexed { idx, name ->
                            SlantedOptionButton(name, matchCfg.teamRule == idx, "rule_tm_$idx") {
                                onUpdateMatchCfg { it.copy(teamRule = idx) }
                            }
                        }
                    }
                    for (tIdx in 0 until matchCfg.numTeams) {
                        val label = GameCatalog.TEAM_NAMES[tIdx]
                        RuleRow(label) {
                            listOf(1, 2, 3, 4).forEach { sz ->
                                SlantedOptionButton("$sz", matchCfg.teamSizes[tIdx] == sz, "rule_t${tIdx}_$sz") {
                                    onUpdateMatchCfg { c ->
                                        val nxt = c.teamSizes.toMutableList()
                                        nxt[tIdx] = sz
                                        c.copy(teamSizes = nxt)
                                    }
                                }
                            }
                        }
                    }
                    RuleRow("Mon équipe") {
                        for (t in 0 until matchCfg.numTeams) {
                            SlantedOptionButton("Équipe ${'A' + t}", matchCfg.myTeam == t, "rule_myt_$t") {
                                onUpdateMatchCfg { it.copy(myTeam = t) }
                            }
                        }
                        SlantedOptionButton("Aléatoire", matchCfg.myTeam == -1, "rule_myt_rand") {
                            onUpdateMatchCfg { it.copy(myTeam = -1) }
                        }
                    }
                    if (matchCfg.teamRule > 0) {
                        RuleRow("Drapeaux") {
                            listOf(1, 3, 5, 7).forEach { f ->
                                SlantedOptionButton("$f", matchCfg.flagsCount == f, "rule_flags_$f") {
                                    onUpdateMatchCfg { it.copy(flagsCount = f) }
                                }
                            }
                        }
                    }
                }

                RuleRow("Vies / Mort") {
                    listOf(1 to "1 (BR)", 3 to "3", 5 to "5", 10 to "10", 0 to "∞").forEach { (lv, lbl) ->
                        SlantedOptionButton(lbl, matchCfg.lives == lv, "rule_lives_$lv") {
                            onUpdateMatchCfg {
                                it.copy(
                                    lives = lv,
                                    zoneEnabled = (lv == 1),
                                    customStartWeapons = (lv != 1)
                                )
                            }
                        }
                    }
                }

                RuleRow("Zone") {
                    SlantedOptionButton("Activée", matchCfg.zoneEnabled, "rule_zone_on") {
                        onUpdateMatchCfg { it.copy(zoneEnabled = true) }
                    }
                    SlantedOptionButton("Désactivée", !matchCfg.zoneEnabled, "rule_zone_off") {
                        onUpdateMatchCfg { it.copy(zoneEnabled = false) }
                    }
                }

                RuleRow("Armes départ") {
                    SlantedOptionButton("Base", !matchCfg.customStartWeapons, "rule_startw_base") {
                        onUpdateMatchCfg { it.copy(customStartWeapons = false) }
                    }
                    SlantedOptionButton("Personnalisées", matchCfg.customStartWeapons, "rule_startw_custom") {
                        onUpdateMatchCfg { it.copy(customStartWeapons = true) }
                    }
                }

                val activeMap = GameCatalog.MAPS.getOrElse(matchCfg.mapIndex) { GameCatalog.MAPS[0] }
                RuleRow("Apparition Cargo") {
                    if (!activeMap.allowCargo) {
                        SlantedOptionButton("Désactivée (${activeMap.name})", false, "rule_cargo_locked") { }
                    } else {
                        SlantedOptionButton("Activée", matchCfg.cargoSpawnEnabled, "rule_cargo_on") {
                            onUpdateMatchCfg { it.copy(cargoSpawnEnabled = true) }
                        }
                        SlantedOptionButton("Désactivée", !matchCfg.cargoSpawnEnabled, "rule_cargo_off") {
                            onUpdateMatchCfg { it.copy(cargoSpawnEnabled = false) }
                        }
                    }
                }

                RuleRow("Temps") {
                    listOf(0 to "Illimité", 120 to "2 min", 180 to "3 min", 300 to "5 min", 600 to "10 min").forEach { (sec, lbl) ->
                        SlantedOptionButton(lbl, matchCfg.timeLimitSec == sec, "rule_time_$sec") {
                            onUpdateMatchCfg { it.copy(timeLimitSec = sec) }
                        }
                    }
                }

                RuleRow("Difficulté bots") {
                    listOf("Facile", "Normal", "Difficile", "Expert").forEachIndexed { idx, lbl ->
                        SlantedOptionButton(lbl, matchCfg.botDifficulty == idx, "rule_bot_$idx") {
                            onUpdateMatchCfg { it.copy(botDifficulty = idx) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeCard(
    title: String,
    desc: String,
    sub: String,
    icon: ImageVector,
    selected: Boolean,
    locked: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(178.dp)
            .fillMaxHeight()
            .alpha(if (locked) 0.48f else 1f)
            .background(if (selected) AreneColors.BrightViolet else AreneColors.CardViolet)
            .border(
                width = 3.dp,
                color = if (selected) AreneColors.GoldYellow else AreneColors.CyanAccent.copy(alpha = 0.5f)
            )
            .clickable(enabled = !locked, onClick = onClick)
            .padding(10.dp)
            .testTag(tag),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .background(Brush.linearGradient(listOf(AreneColors.MagentaHot.copy(alpha = 0.4f), AreneColors.CyanAccent.copy(alpha = 0.3f)))),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = title, tint = AreneColors.GoldYellow, modifier = Modifier.size(36.dp))
        }
        Column {
            Text(title, fontFamily = BarlowDisplayFont, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, fontSize = 15.sp, color = Color.White)
            Text(desc, fontSize = 11.sp, color = Color.White.copy(alpha = 0.8f), maxLines = 2)
        }
        Text(sub, fontSize = 10.sp, color = AreneColors.CyanAccent, fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleRow(label: String, content: @Composable () -> Unit) {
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
            modifier = Modifier.width(106.dp)
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            content()
        }
    }
}
