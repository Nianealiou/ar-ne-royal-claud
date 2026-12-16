package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.CircleShape
import com.example.BuildConfig
import com.example.R
import com.example.data.AppUpdateInfo
import com.example.data.EndMatchResult
import com.example.data.ProfileState
import com.example.data.UpdateCheckStatus
import com.example.lan.LanConnectionStatus
import com.example.lan.LanUiState
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun SplashScreen(
    progress: Float,
    statusText: String,
    ready: Boolean,
    updateInfo: AppUpdateInfo = AppUpdateInfo(),
    onUpdateClick: () -> Unit = {},
    onRecheckUpdates: () -> Unit = {},
    onTapPlay: () -> Unit
) {
    var revealCredit by remember { mutableStateOf(false) }
    var minSplashElapsed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(2000L)
        revealCredit = true
        delay(900L + 1600L)
        minSplashElapsed = true
    }

    val checkSettled = updateInfo.status != UpdateCheckStatus.CHECKING
    var showPlayButton by remember { mutableStateOf(false) }
    LaunchedEffect(checkSettled, minSplashElapsed, updateInfo.status) {
        if (!checkSettled || !minSplashElapsed) {
            showPlayButton = false
        } else if (updateInfo.status == UpdateCheckStatus.UPDATE_AVAILABLE) {
            delay(1100L)
            showPlayButton = true
        } else {
            showPlayButton = true
        }
    }

    val localVer = updateInfo.currentVersion.ifBlank { BuildConfig.VERSION_NAME }
    val localBuild = if (updateInfo.currentBuild > 0) updateInfo.currentBuild else BuildConfig.VERSION_CODE

    val veilAlpha by animateFloatAsState(
        targetValue = if (revealCredit) 0f else 1f,
        animationSpec = tween(durationMillis = 900, easing = FastOutSlowInEasing),
        label = "creditVeil"
    )
    val inf = rememberInfiniteTransition(label = "splashAnim")
    val tapAlpha by inf.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(750), RepeatMode.Reverse),
        label = "tapPulse"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF060B14))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = ready && checkSettled && showPlayButton && !updateInfo.downloading,
                onClick = onTapPlay
            )
            .testTag("splash_screen")
    ) {
        // Subtle ambient cropped backdrop so ultra-wide screens have zero harsh edges
        Image(
            painter = painterResource(R.drawable.splash_launch_art),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .alpha(0.28f)
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xAA060B14))
        )

        // Main launch artwork fitted in full so top helmet & bottom "creat by MAN99" are never clipped
        Box(
            modifier = Modifier
                .fillMaxSize()
                .align(Alignment.Center),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(R.drawable.splash_launch_art),
                contentDescription = "Écran de lancement Arène Royale",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Smoky veil covering the bottom "creat by MAN99" banner for the first ~2 seconds, then dissolving
        if (veilAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(veilAlpha)
                    .background(
                        Brush.verticalGradient(
                            0.00f to Color.Transparent,
                            0.74f to Color.Transparent,
                            0.82f to Color(0xFF060B14),
                            1.00f to Color(0xFF060B14)
                        )
                    )
            )
        }

        // Top-Left compact Title
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .safeDrawingPadding()
                .padding(start = 24.dp, top = 16.dp)
        ) {
            Text(
                text = "ARÈNE",
                fontFamily = BarlowDisplayFont,
                fontWeight = FontWeight.Black,
                fontStyle = FontStyle.Italic,
                fontSize = 44.sp,
                lineHeight = 40.sp,
                color = AreneColors.GoldYellow
            )
            Box(
                modifier = Modifier
                    .clip(SlantedButtonShape(0.06f))
                    .background(AreneColors.MagentaHot)
                    .padding(horizontal = 14.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "ROYALE",
                    fontFamily = BarlowDisplayFont,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    fontSize = 18.sp,
                    letterSpacing = 4.sp,
                    color = Color.White
                )
            }
        }

        // Bottom-Left compact Progress Bar + Visible Installed Version
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .safeDrawingPadding()
                .padding(start = 20.dp, bottom = 14.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(190.dp)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color.White.copy(alpha = 0.22f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .background(AreneColors.CyanAccent)
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(text = statusText, color = Color.White.copy(alpha = 0.88f), fontSize = 12.sp)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Version v$localVer (build $localBuild)",
                color = AreneColors.CyanAccent.copy(alpha = 0.9f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.testTag("splash_version_text")
            )
        }

        // Bottom-Right Update Status / Action + Tap to Play CTA (clear of bottom-center "creat by MAN99" banner)
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .safeDrawingPadding()
                .padding(end = 20.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (updateInfo.status) {
                UpdateCheckStatus.CHECKING -> {
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xCC0E0728))
                            .border(1.dp, AreneColors.CyanAccent.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("splash_status_badge"),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "Vérification des mises à jour",
                            tint = AreneColors.CyanAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Vérification MAJ… (v$localVer)",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
                UpdateCheckStatus.UPDATE_AVAILABLE -> {
                    val targetLabel = updateInfo.targetLabel()
                    val updateLabel = when {
                        updateInfo.downloading -> "Téléchargement ${(updateInfo.downloadProgress * 100).toInt()}%"
                        updateInfo.error != null -> "Réessayer l'installation ($targetLabel)"
                        else -> "Installer la dernière version ($targetLabel)"
                    }
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(SlantedButtonShape(0.08f))
                            .background(AreneColors.CyanAccent.copy(alpha = 0.95f))
                            .border(1.5.dp, Color.White, SlantedButtonShape(0.08f))
                            .clickable(enabled = !updateInfo.downloading, onClick = onUpdateClick)
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .testTag("splash_update_button"),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.SystemUpdate,
                            contentDescription = "Installer la dernière version",
                            tint = Color(0xFF0A1633),
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = updateLabel,
                            fontFamily = BarlowDisplayFont,
                            fontWeight = FontWeight.Black,
                            fontStyle = FontStyle.Italic,
                            fontSize = 14.sp,
                            color = Color(0xFF0A1633)
                        )
                    }
                    val errMsg = updateInfo.error
                    if (!errMsg.isNullOrBlank()) {
                        Text(
                            text = errMsg,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFFFD56A),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xCC1A0B2E))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                UpdateCheckStatus.UP_TO_DATE -> {
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xCC0A2618))
                            .border(1.dp, Color(0xFF2EEA6C).copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                            .clickable(onClick = onRecheckUpdates)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("splash_status_badge"),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = "À jour",
                            tint = Color(0xFF2EEA6C),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Vous êtes à jour (v$localVer)",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF9EFFBE)
                        )
                    }
                }
                UpdateCheckStatus.OFFLINE -> {
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xCC1E182E))
                            .border(1.dp, Color(0xFFFFB74D).copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                            .clickable(onClick = onRecheckUpdates)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("splash_status_badge"),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.CloudOff,
                            contentDescription = "Hors ligne",
                            tint = Color(0xFFFFB74D),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Hors ligne (v$localVer)",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFFFD89B)
                        )
                    }
                }
            }

            if (ready && checkSettled && showPlayButton && !updateInfo.downloading) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(SlantedButtonShape(0.08f))
                        .background(AreneColors.DeepViolet.copy(alpha = 0.88f))
                        .border(1.5.dp, AreneColors.GoldYellow.copy(alpha = tapAlpha), SlantedButtonShape(0.08f))
                        .clickable(onClick = onTapPlay)
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                        .testTag("splash_tap_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "TOUCHE POUR JOUER",
                        fontFamily = BarlowDisplayFont,
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic,
                        fontSize = 16.sp,
                        color = AreneColors.GoldYellow.copy(alpha = tapAlpha)
                    )
                }
            }
        }
    }
}

@Composable
fun LoadingOverlay(progress: Float, text: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AreneColors.DeepViolet.copy(alpha = 0.94f)),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "ARÈNE ROYALE",
                fontFamily = BarlowDisplayFont,
                fontWeight = FontWeight.Black,
                fontStyle = FontStyle.Italic,
                fontSize = 36.sp,
                color = AreneColors.GoldYellow
            )
            Spacer(Modifier.height(18.dp))
            Box(
                modifier = Modifier
                    .width(300.dp)
                    .height(10.dp)
                    .background(Color.White.copy(alpha = 0.18f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progress.coerceIn(0.05f, 1f))
                        .background(AreneColors.CyanAccent)
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(text = text, color = Color.White, fontSize = 14.sp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ResultsScreen(
    result: EndMatchResult,
    profile: ProfileState,
    lanState: LanUiState = LanUiState(),
    onReplay: () -> Unit,
    onLanRematchVote: (Boolean) -> Unit = {},
    onLanForceRematch: () -> Unit = {},
    onLobby: () -> Unit
) {
    BackHandler { onLobby() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AreneColors.DeepViolet.copy(alpha = 0.94f))
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center
    ) {
        if (result.win) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val c = center
                val r = maxOf(size.width, size.height)
                for (i in 0 until 24 step 2) {
                    val a0 = i * (2f * PI.toFloat() / 24f)
                    val a1 = (i + 1) * (2f * PI.toFloat() / 24f)
                    val path = androidx.compose.ui.graphics.Path().apply {
                        moveTo(c.x, c.y)
                        lineTo(c.x + cos(a0) * r, c.y + sin(a0) * r)
                        lineTo(c.x + cos(a1) * r, c.y + sin(a1) * r)
                        close()
                    }
                    drawPath(path, AreneColors.GoldYellow.copy(alpha = 0.12f))
                }
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            val compactH = maxHeight < 420.dp
            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = if (result.win) "VICTOIRE ROYALE" else "ÉLIMINÉ",
                    fontFamily = BarlowDisplayFont,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    fontSize = if (compactH) 34.sp else 42.sp,
                    color = if (result.win) AreneColors.GoldYellow else Color.White
                )
                Text(
                    text = when {
                        result.isRespawnMode -> if (result.win) "Match gagné" else "Match perdu"
                        result.win -> "#1"
                        else -> "#${result.rank}"
                    },
                    fontFamily = BarlowDisplayFont,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    fontSize = if (compactH) 24.sp else 28.sp,
                    color = AreneColors.CyanAccent
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("${result.kills}", "éliminations")
                    if (result.isRespawnMode) {
                        StatTile("${result.deaths}", "morts")
                    }
                    StatTile(result.scoreSummary, result.scoreLabel)
                    StatTile("${result.durationSec / 60}:${"%02d".format(result.durationSec % 60)}", "temps")
                    StatTile("+${result.xpGained}", "XP")
                }
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .background(Color.Black.copy(alpha = 0.5f))
                ) {
                    val frac = (profile.xp.toFloat() / profile.xpForNext()).coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(frac)
                            .background(AreneColors.GoldYellow)
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (result.leveledUp) "NIVEAU ${result.newLevel} ATTEINT !" else "Niveau ${profile.level} · ${profile.xp}/${profile.xpForNext()} XP",
                    fontFamily = BarlowDisplayFont,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    fontSize = 14.sp,
                    color = AreneColors.GoldYellow
                )
                if (result.leaderboard.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = if (compactH) 128.dp else 180.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(AreneColors.CardViolet.copy(alpha = 0.85f))
                            .border(1.5.dp, AreneColors.CyanAccent.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .padding(10.dp)
                            .verticalScroll(rememberScrollState())
                            .testTag("result_leaderboard_panel"),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "CLASSEMENT FINAL",
                                fontFamily = BarlowDisplayFont,
                                fontWeight = FontWeight.Black,
                                fontStyle = FontStyle.Italic,
                                fontSize = 13.sp,
                                color = AreneColors.GoldYellow
                            )
                            Text("ÉLIM. / MORTS", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = AreneColors.CyanAccent)
                        }
                        result.leaderboard.forEachIndexed { idx, row ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(5.dp))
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
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Black,
                                        color = if (idx == 0) AreneColors.GoldYellow else AreneColors.CyanAccent
                                    )
                                    Text(
                                        text = row.name,
                                        fontSize = 12.sp,
                                        fontWeight = if (row.isLocalPlayer) FontWeight.Black else FontWeight.SemiBold,
                                        color = if (row.isLocalPlayer) AreneColors.GoldYellow else Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = "${row.kills} / ${row.deaths}" + if (!row.alive) " · KO" else "",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (!row.alive) Color(0xFFFF7A7A) else Color.White
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))

                val isLanRematchCapable = result.isLanMatch &&
                    lanState.active &&
                    lanState.connStatus != LanConnectionStatus.LOST
                if (isLanRematchCapable) {
                    val rm = lanState.rematch
                    val isHost = lanState.role == "host"
                    val canRematchWithOthers = lanState.roster.size >= 2
                    if (rm.active) {
                        val liveRoster = lanState.roster
                        val myVote = rm.votes[lanState.localClientId]
                        val yesCount = liveRoster.count { rm.votes[it.clientId] == true }
                        val pendingCount = liveRoster.count { rm.votes[it.clientId] == null }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(AreneColors.CardViolet.copy(alpha = 0.94f))
                                .border(1.5.dp, AreneColors.GoldYellow, RoundedCornerShape(12.dp))
                                .padding(12.dp)
                                .testTag("result_lan_rematch_card"),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "🔄 ${rm.proposerName} PROPOSE DE RECOMMENCER",
                                fontFamily = BarlowDisplayFont,
                                fontWeight = FontWeight.Black,
                                fontStyle = FontStyle.Italic,
                                fontSize = 15.sp,
                                color = AreneColors.GoldYellow
                            )
                            Text(
                                text = "Même carte, mêmes règles — sans repasser par le lobby",
                                fontSize = 11.sp,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                liveRoster.forEach { m ->
                                    val v = rm.votes[m.clientId]
                                    val (dotCol, txt, bgCol) = when (v) {
                                        true -> Triple(Color(0xFF2EEA6C), "✓ ${m.name}", Color(0x332EEA6C))
                                        false -> Triple(Color(0xFFFF5A5A), "✕ ${m.name}", Color(0x33FF5A5A))
                                        null -> Triple(AreneColors.GoldYellow, "⏳ ${m.name}", Color(0x28FFFFFF))
                                    }
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(bgCol)
                                            .border(1.dp, dotCol.copy(alpha = 0.75f), RoundedCornerShape(8.dp))
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(dotCol))
                                        Text(txt, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                    }
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (myVote == null) {
                                    Button(
                                        onClick = { onLanRematchVote(true) },
                                        shape = SlantedButtonShape(0.06f),
                                        colors = ButtonDefaults.buttonColors(containerColor = AreneColors.HealthGreen, contentColor = Color(0xFF0A1F0E)),
                                        modifier = Modifier.height(48.dp).testTag("result_rematch_accept")
                                    ) {
                                        Text("✓ RECOMMENCER", fontFamily = BarlowDisplayFont, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, fontSize = 15.sp)
                                    }
                                    Button(
                                        onClick = {
                                            if (isHost) onLobby() else onLanRematchVote(false)
                                        },
                                        shape = SlantedButtonShape(0.06f),
                                        colors = ButtonDefaults.buttonColors(containerColor = AreneColors.MagentaHot, contentColor = Color.White),
                                        modifier = Modifier.height(48.dp).testTag("result_rematch_decline")
                                    ) {
                                        Text(if (isHost) "✕ REFUSER & LOBBY" else "✕ NON", fontFamily = BarlowDisplayFont, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, fontSize = 14.sp)
                                    }
                                } else if (myVote == true) {
                                    Text(
                                        text = "✓ Prêt ($yesCount/${liveRoster.size}) — en attente des autres…",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF9EFFBE),
                                        modifier = Modifier.align(Alignment.CenterVertically)
                                    )
                                    if (isHost && yesCount >= 2 && pendingCount > 0) {
                                        Button(
                                            onClick = onLanForceRematch,
                                            shape = SlantedButtonShape(0.06f),
                                            colors = ButtonDefaults.buttonColors(containerColor = AreneColors.GoldYellow, contentColor = Color(0xFF1A0B4A)),
                                            modifier = Modifier.height(48.dp).testTag("result_rematch_force")
                                        ) {
                                            Text("▶ LANCER ($yesCount)", fontFamily = BarlowDisplayFont, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, fontSize = 14.sp)
                                        }
                                    }
                                } else {
                                    Text(
                                        text = "Vous avez refusé la revanche",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFFFF8A80)
                                    )
                                }
                                Button(
                                    onClick = onLobby,
                                    shape = RoundedCornerShape(6.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = AreneColors.DeepViolet, contentColor = Color.White),
                                    modifier = Modifier.height(48.dp).testTag("result_lobby_button")
                                ) {
                                    Text("LOBBY", fontFamily = BarlowDisplayFont, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, fontSize = 15.sp)
                                }
                            }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(
                                onClick = { onLanRematchVote(true) },
                                enabled = canRematchWithOthers,
                                shape = SlantedButtonShape(0.06f),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AreneColors.GoldYellow,
                                    contentColor = Color(0xFF1A0B4A),
                                    disabledContainerColor = Color(0x44445566),
                                    disabledContentColor = Color.White.copy(alpha = 0.5f)
                                ),
                                modifier = Modifier.height(48.dp).testTag("result_replay_button")
                            ) {
                                Text(
                                    text = if (canRematchWithOthers) "RECOMMENCER (${lanState.roster.size}j)" else "SEUL EN SALLE",
                                    fontFamily = BarlowDisplayFont,
                                    fontWeight = FontWeight.Black,
                                    fontStyle = FontStyle.Italic,
                                    fontSize = 16.sp
                                )
                            }
                            Button(
                                onClick = onLobby,
                                shape = RoundedCornerShape(4.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = AreneColors.CardViolet, contentColor = Color.White),
                                modifier = Modifier.height(48.dp).testTag("result_lobby_button")
                            ) {
                                Text("LOBBY", fontFamily = BarlowDisplayFont, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, fontSize = 16.sp)
                            }
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            onClick = onReplay,
                            shape = SlantedButtonShape(0.06f),
                            colors = ButtonDefaults.buttonColors(containerColor = AreneColors.GoldYellow, contentColor = Color(0xFF1A0B4A)),
                            modifier = Modifier.height(48.dp).testTag("result_replay_button")
                        ) {
                            Text("REJOUER", fontFamily = BarlowDisplayFont, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, fontSize = 18.sp)
                        }
                        Button(
                            onClick = onLobby,
                            shape = RoundedCornerShape(4.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AreneColors.CardViolet, contentColor = Color.White),
                            modifier = Modifier.height(48.dp).testTag("result_lobby_button")
                        ) {
                            Text("LOBBY", fontFamily = BarlowDisplayFont, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, fontSize = 16.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatTile(value: String, label: String) {
    Column(
        modifier = Modifier
            .background(AreneColors.CardViolet.copy(alpha = 0.85f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            fontFamily = BarlowDisplayFont,
            fontWeight = FontWeight.Black,
            fontStyle = FontStyle.Italic,
            fontSize = 22.sp,
            color = AreneColors.GoldYellow
        )
        Text(text = label, fontSize = 11.sp, color = Color.White.copy(alpha = 0.8f))
    }
}
