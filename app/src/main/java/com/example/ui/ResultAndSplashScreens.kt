package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.EndMatchResult
import com.example.data.ProfileState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun SplashScreen(
    progress: Float,
    statusText: String,
    ready: Boolean,
    onTapPlay: () -> Unit
) {
    val inf = rememberInfiniteTransition(label = "splashAnim")
    val stripeShift by inf.animateFloat(
        initialValue = 0f,
        targetValue = 120f,
        animationSpec = infiniteRepeatable(tween(4000, easing = LinearEasing)),
        label = "stripes"
    )
    val tapAlpha by inf.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(750), RepeatMode.Reverse),
        label = "tapPulse"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    colors = listOf(AreneColors.DeepViolet, Color(0xFF3A1A8C), Color(0xFF7B1C63))
                )
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = ready,
                onClick = onTapPlay
            )
            .testTag("splash_screen")
            .safeDrawingPadding()
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val step = 110f
            var x = -size.height + (stripeShift % step)
            while (x < size.width + size.height) {
                drawLine(
                    color = Color.White.copy(alpha = 0.06f),
                    start = Offset(x, 0f),
                    end = Offset(x + size.height * 0.45f, size.height),
                    strokeWidth = 24f
                )
                x += step
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 36.dp, top = 28.dp)
        ) {
            Text(
                text = "ARÈNE",
                fontFamily = BarlowDisplayFont,
                fontWeight = FontWeight.Black,
                fontStyle = FontStyle.Italic,
                fontSize = 72.sp,
                lineHeight = 66.sp,
                color = AreneColors.GoldYellow
            )
            Box(
                modifier = Modifier
                    .clip(SlantedButtonShape(0.06f))
                    .background(AreneColors.MagentaHot)
                    .padding(horizontal = 20.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "ROYALE",
                    fontFamily = BarlowDisplayFont,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    fontSize = 26.sp,
                    letterSpacing = 6.sp,
                    color = Color.White
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 36.dp, bottom = 36.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(340.dp)
                    .height(8.dp)
                    .background(Color.White.copy(alpha = 0.2f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .background(AreneColors.CyanAccent)
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(text = statusText, color = Color.White, fontSize = 14.sp)
            if (ready) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "TOUCHE POUR JOUER",
                    fontFamily = BarlowDisplayFont,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    fontSize = 24.sp,
                    color = AreneColors.GoldYellow.copy(alpha = tapAlpha),
                    modifier = Modifier.testTag("splash_tap_button")
                )
            }
        }

        Text(
            text = "v8.2 · hors ligne",
            color = Color.White.copy(alpha = 0.65f),
            fontSize = 11.sp,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
        )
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

@Composable
fun ResultsScreen(
    result: EndMatchResult,
    profile: ProfileState,
    onReplay: () -> Unit,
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
