package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.GameCatalog
import com.example.data.HudElementId
import com.example.data.HudUiState
import com.example.data.LeaderboardRowUi
import com.example.data.MidMatchLeavePrompt
import com.example.data.SettingsState
import com.example.data.TeamScoreUi
import com.example.game.PlayerInputState
import kotlin.math.*

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HudOverlay(
    hud: HudUiState,
    settings: SettingsState,
    input: PlayerInputState,
    leavePausePrompt: MidMatchLeavePrompt = MidMatchLeavePrompt(),
    onConfirmLeaveContinue: (Boolean) -> Unit = {},
    onQuitMatch: () -> Unit = {},
    onPause: () -> Unit,
    onToggleCamera: () -> Unit
) {
    BackHandler {
        if (!leavePausePrompt.active) onPause()
    }

    var joyCenter by remember { mutableStateOf<Offset?>(null) }
    var joyKnob by remember { mutableStateOf(Offset.Zero) }
    var screenSize by remember { mutableStateOf(IntSize(1280, 720)) }
    var showLeaderboard by remember { mutableStateOf(false) }
    val density = LocalDensity.current.density.coerceAtLeast(1f)
    val currentMode by rememberUpdatedState(hud.mode)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { screenSize = it }
    ) {
        val rootMaxWidth = maxWidth
        val wPx = maxWidth.value * density
        val hPx = maxHeight.value * density
        val compactH = maxHeight < 420.dp
        val maxBtnHeight = (maxHeight - 155.dp).coerceAtLeast(165.dp)
        val maxRightWidth = ((rootMaxWidth - 240.dp) * 0.48f).coerceAtLeast(172.dp)
        val effectiveBtnScale = minOf(
            settings.btnScale,
            maxBtnHeight / 210.dp,
            maxRightWidth / 214.dp
        ).coerceIn(0.60f, 1.30f)

        val centerWidth = minOf(252.dp, (maxWidth - 360.dp).coerceAtLeast(192.dp))
        val slotWidth = ((centerWidth - 20.dp) / 5f).coerceIn(34.dp, 46.dp)
        val minimapSize = if (compactH) 80.dp else 98.dp
        val joySize = if (compactH) 82.dp else 96.dp
        var leftFireDown by remember { mutableStateOf(false) }
        var rightFireDown by remember { mutableStateOf(false) }
        DisposableEffect(Unit) {
            onDispose { input.fireHeld = false }
        }
        fun syncFire() {
            input.fireHeld = leftFireDown || rightFireDown
        }

        // Multi-touch field: left zone = floating joystick (disabled in cargo plane), remaining/all = drag to aim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(density) {
                    awaitEachGesture {
                        var joyPtrId: Long? = null
                        var lookPtrId: Long? = null
                        var lookLast = Offset.Zero
                        val maxR = 46f * density
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                var anyPressed = false
                                for (chg in event.changes) {
                                    val pid = chg.id.value
                                    val pos = chg.position
                                    if (chg.pressed) anyPressed = true

                                    if (chg.pressed && !chg.previousPressed && !chg.isConsumed) {
                                        val allowJoy = pos.x < screenSize.width * 0.36f &&
                                            pos.y > screenSize.height * 0.22f
                                        if (allowJoy && joyPtrId == null) {
                                            joyPtrId = pid
                                            joyCenter = pos
                                            joyKnob = Offset.Zero
                                            chg.consume()
                                        } else if (lookPtrId == null) {
                                            lookPtrId = pid
                                            lookLast = pos
                                            chg.consume()
                                        }
                                    } else if (!chg.pressed) {
                                        if (pid == joyPtrId) {
                                            joyPtrId = null
                                            joyCenter = null
                                            joyKnob = Offset.Zero
                                            input.moveX = 0f
                                            input.moveZ = 0f
                                        } else if (pid == lookPtrId) {
                                            lookPtrId = null
                                        }
                                    } else {
                                        if (pid == joyPtrId) {
                                            val c = joyCenter ?: pos
                                            val dx = pos.x - c.x
                                            val dy = pos.y - c.y
                                            val d = hypot(dx, dy).coerceAtLeast(1f)
                                            val cl = min(d, maxR)
                                            val kx = dx / d * cl
                                            val ky = dy / d * cl
                                            joyKnob = Offset(kx, ky)
                                            input.moveX = (kx / maxR).coerceIn(-1f, 1f)
                                            input.moveZ = (ky / maxR).coerceIn(-1f, 1f)
                                            chg.consume()
                                        } else if (pid == lookPtrId) {
                                            val dx = pos.x - lookLast.x
                                            val dy = pos.y - lookLast.y
                                            lookLast = pos
                                            if (dx != 0f || dy != 0f) {
                                                input.addLookDelta(dx / density, dy / density)
                                            }
                                            chg.consume()
                                        }
                                    }
                                }
                                if (!anyPressed) break
                            }
                        } finally {
                            joyCenter = null
                            joyKnob = Offset.Zero
                            input.moveX = 0f
                            input.moveZ = 0f
                        }
                    }
                }
        )

        // Cyan dash border while actively dodging
        if (hud.isDodging) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(4.dp, AreneColors.CyanAccent.copy(alpha = 0.65f))
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                AreneColors.CyanAccent.copy(alpha = 0.14f),
                                Color.Transparent,
                                Color.Transparent,
                                AreneColors.CyanAccent.copy(alpha = 0.14f)
                            )
                        )
                    )
            )
        }

        // Red damage vignette
        if (hud.damageFlashAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Red.copy(alpha = hud.damageFlashAlpha * 0.34f))
            )
        }

        // Sniper Scope Overlay or Dynamic Crosshair
        if (hud.isScope) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val r = min(size.width, size.height) * 0.38f
                drawCircle(color = Color.Black.copy(alpha = 0.85f), radius = size.maxDimension, style = Stroke(width = (size.maxDimension - r) * 2f))
                drawCircle(color = Color.Black, radius = r, style = Stroke(width = 6f))
                drawLine(Color.Black, Offset(center.x - r, center.y), Offset(center.x + r, center.y), strokeWidth = 2.5f)
                drawLine(Color.Black, Offset(center.x, center.y - r), Offset(center.x, center.y + r), strokeWidth = 2.5f)
                drawCircle(Color.Red, radius = 4f, center = center)
            }
            Text(
                text = "×${hud.scopeZoom.toInt()}",
                color = AreneColors.CyanAccent,
                fontFamily = BarlowDisplayFont,
                fontWeight = FontWeight.Black,
                fontSize = 18.sp,
                modifier = Modifier.align(Alignment.Center).offset(x = 76.dp, y = (-76).dp)
            )
        } else if (hud.mode == "normal") {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val xCol = if (hud.crosshairRed) Color(0xFFFF3A3A) else Color.White.copy(alpha = 0.9f)
                val gap = hud.crosshairGapDp.dp.toPx()
                val arm = 8.dp.toPx()
                drawCircle(xCol, radius = 2.dp.toPx(), center = center)
                drawLine(xCol, Offset(center.x, center.y - gap), Offset(center.x, center.y - gap - arm), strokeWidth = 2.5f)
                drawLine(xCol, Offset(center.x, center.y + gap), Offset(center.x, center.y + gap + arm), strokeWidth = 2.5f)
                drawLine(xCol, Offset(center.x - gap, center.y), Offset(center.x - gap - arm, center.y), strokeWidth = 2.5f)
                drawLine(xCol, Offset(center.x + gap, center.y), Offset(center.x + gap + arm, center.y), strokeWidth = 2.5f)
            }
        }

        // Crisp rotating directional red arrows around screen perimeter (visible even in sniper scope)
        val dmgArrows = hud.threatArrows.filter { it.isDamage && it.alpha > 0.02f }
        if (dmgArrows.isNotEmpty() || hud.damageDirAlpha > 0.02f) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val rx = size.width * 0.34f
                val ry = size.height * 0.36f
                fun drawDirChevron(angleFromUp: Float, alpha: Float) {
                    val ang = angleFromUp - PI.toFloat() * 0.5f
                    val dx = cos(ang)
                    val dy = sin(ang)
                    val px = -dy
                    val py = dx
                    // Anchor along screen ellipse so indicator always sits cleanly near screen edge/corner
                    val baseR = 1f / hypot(dx / rx, dy / ry).coerceAtLeast(0.001f)
                    val cx = center.x + dx * baseR
                    val cy = center.y + dy * baseR
                    val tip = Offset(cx + dx * 20.dp.toPx(), cy + dy * 20.dp.toPx())
                    val leftWing = Offset(cx - dx * 6.dp.toPx() + px * 14.dp.toPx(), cy - dy * 6.dp.toPx() + py * 14.dp.toPx())
                    val notch = Offset(cx + dx * 1.dp.toPx(), cy + dy * 1.dp.toPx())
                    val rightWing = Offset(cx - dx * 6.dp.toPx() - px * 14.dp.toPx(), cy - dy * 6.dp.toPx() - py * 14.dp.toPx())
                    val arrowPath = Path().apply {
                        moveTo(tip.x, tip.y)
                        lineTo(leftWing.x, leftWing.y)
                        lineTo(notch.x, notch.y)
                        lineTo(rightWing.x, rightWing.y)
                        close()
                    }
                    // Soft glow + sharp red arrow + white edge
                    drawPath(arrowPath, Color(0xFFFF1E1E).copy(alpha = alpha * 0.32f), style = Stroke(width = 10.dp.toPx()))
                    drawPath(arrowPath, Color(0xFFFF2424).copy(alpha = alpha.coerceIn(0f, 0.96f)))
                    drawPath(arrowPath, Color.White.copy(alpha = alpha * 0.65f), style = Stroke(width = 1.6.dp.toPx()))
                }
                if (dmgArrows.isNotEmpty()) {
                    for (a in dmgArrows) drawDirChevron(a.screenAngleRad, a.alpha)
                } else {
                    drawDirChevron(hud.damageAngleRad, hud.damageDirAlpha)
                }
            }
        }

        // Hitmarker
        if (hud.hitmarkerAlpha > 0.05f) {
            Text(
                text = "✕",
                fontSize = 30.sp,
                color = AreneColors.GoldYellow.copy(alpha = hud.hitmarkerAlpha),
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // Top-Center Chrono + Banners (Toast, Kill Notification, Multi-Kill, Headshot Shattered Skull)
        val timerInf = rememberInfiniteTransition(label = "timerAlert")
        val timerPulse by timerInf.animateFloat(
            initialValue = 0.45f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(260), RepeatMode.Reverse),
            label = "timerPulse"
        )
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .safeDrawingPadding()
                .padding(top = 8.dp)
                .widthIn(max = (maxWidth * 0.42f).coerceAtLeast(220.dp)),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (hud.matchTimerText.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .clip(SlantedButtonShape(0.08f))
                        .background(
                            if (hud.countdownAlert) Color(0xFFE52525).copy(alpha = timerPulse * 0.9f)
                            else AreneColors.DeepViolet.copy(alpha = 0.88f)
                        )
                        .border(
                            width = if (hud.countdownAlert) 2.dp else 1.5.dp,
                            color = if (hud.countdownAlert) AreneColors.GoldYellow else AreneColors.CyanAccent.copy(alpha = 0.7f),
                            shape = SlantedButtonShape(0.08f)
                        )
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("hud_match_timer")
                ) {
                    Text(
                        text = hud.matchTimerText,
                        fontFamily = BarlowDisplayFont,
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic,
                        fontSize = if (hud.countdownAlert) 18.sp else 16.sp,
                        color = if (hud.countdownAlert) Color.White else AreneColors.GoldYellow
                    )
                }
            }

            if (hud.isTeamMode && hud.teamScores.isNotEmpty()) {
                TeamScoresStrip(hud.teamScores)
            }

            hud.toastMessage?.let { msg ->
                Box(
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 14.dp, vertical = 5.dp)
                ) {
                    Text(text = msg, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            hud.killBannerText?.let { banner ->
                Row(
                    modifier = Modifier
                        .clip(SlantedButtonShape(0.06f))
                        .background(AreneColors.DeepViolet.copy(alpha = 0.88f))
                        .border(1.5.dp, Color(hud.killBannerColor), SlantedButtonShape(0.06f))
                        .padding(horizontal = 14.dp, vertical = 5.dp)
                        .testTag("hud_kill_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (hud.killBannerSub == "HEADSHOT") {
                        Image(
                            painter = painterResource(R.drawable.ic_hud_skull),
                            contentDescription = "Headshot",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = banner,
                        color = Color(hud.killBannerColor),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            hud.multiKillText?.let { mk ->
                Box(
                    modifier = Modifier
                        .clip(SlantedButtonShape(0.08f))
                        .background(Brush.horizontalGradient(listOf(AreneColors.MagentaHot, AreneColors.GoldYellow)))
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("hud_multikill_banner")
                ) {
                    Text(
                        text = mk,
                        fontFamily = BarlowDisplayFont,
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic,
                        fontSize = 18.sp,
                        color = AreneColors.DeepViolet
                    )
                }
            }

            if (hud.headshotBannerVisible) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_hud_skull),
                        contentDescription = "Crâne brisé",
                        modifier = Modifier.size(30.dp)
                    )
                    Text(
                        text = "HEADSHOT!",
                        fontFamily = BarlowDisplayFont,
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic,
                        fontSize = 20.sp,
                        color = Color(0xFFFF3B3B)
                    )
                }
            }
        }

        // Top-Left: Minimap + Alive/Kill chips, with Live Classement & Kill Feed directly below
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .safeDrawingPadding()
                .padding(start = 10.dp, top = 6.dp),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier.offset { hudIntOffset(settings.hudLayout, HudElementId.MINIMAP, wPx, hPx) }
                ) {
                    MinimapCanvas(hud, minimapSize)
                }
                Column(horizontalAlignment = Alignment.Start, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    HudChip("${hud.aliveCount} en vie")
                    HudChip("${hud.kills} élim.")
                    if (hud.teamScoreText.isNotBlank()) HudChip(hud.teamScoreText)
                    if (hud.zoneStatusText.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(SlantedButtonShape(0.08f))
                                .background(AreneColors.MagentaDark.copy(alpha = 0.85f))
                                .padding(horizontal = 10.dp, vertical = 3.dp)
                        ) {
                            Text(hud.zoneStatusText, fontSize = 11.sp, fontWeight = FontWeight.Black, color = Color.White)
                        }
                    }
                }
            }

            if (hud.leaderboard.isNotEmpty()) {
                val myRank = hud.leaderboard.indexOfFirst { it.isLocalPlayer }.let { if (it >= 0) it + 1 else 1 }
                val topRow = hud.leaderboard.first()
                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (showLeaderboard) AreneColors.CardViolet else Color(0xCC18222A))
                        .border(
                            1.5.dp,
                            if (showLeaderboard) AreneColors.GoldYellow else Color.White.copy(alpha = 0.45f),
                            RoundedCornerShape(10.dp)
                        )
                        .clickable { showLeaderboard = !showLeaderboard }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("hud_leaderboard_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(Icons.Default.EmojiEvents, contentDescription = "Classement", tint = AreneColors.GoldYellow, modifier = Modifier.size(16.dp))
                    Text(
                        text = "#$myRank · ${topRow.name} (${topRow.kills})",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 136.dp)
                    )
                }
                if (showLeaderboard) {
                    LiveLeaderboardCard(
                        rows = hud.leaderboard,
                        maxHeightDp = if (compactH) 120 else 175
                    )
                }
            }

            if (!showLeaderboard && hud.killFeed.isNotEmpty()) {
                Column(
                    modifier = Modifier.widthIn(max = minOf(220.dp, rootMaxWidth * 0.28f)),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    hud.killFeed.forEach { entry ->
                        Box(
                            modifier = Modifier
                                .background(AreneColors.DeepViolet.copy(alpha = 0.72f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(entry.text, fontSize = 11.sp, color = Color(entry.colorHex), fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
            }
        }

        // Top-Right: FPS/TPS Camera Toggle & Pause Buttons (cleanly separated, >= 48dp touch targets)
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .safeDrawingPadding()
                .padding(end = 10.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xCC18222A))
                    .border(1.5.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .clickable(onClick = onToggleCamera)
                    .testTag("hud_camera_toggle"),
                contentAlignment = Alignment.Center
            ) {
                Text(if (hud.isThirdPerson) "TPS" else "FPS", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xCC18222A))
                    .border(1.5.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .clickable(onClick = onPause)
                    .testTag("hud_pause_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Pause, contentDescription = "Pause", tint = Color.White, modifier = Modifier.size(22.dp))
            }
        }

        // Floating Joystick Visual (available on ground & inside cargo plane)
        run {
            val joyBasePos = joyCenter
            if (joyBasePos != null) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCircle(Color.White.copy(alpha = 0.25f), radius = 50.dp.toPx(), center = joyBasePos, style = Stroke(2.dp.toPx()))
                    drawCircle(Color.White.copy(alpha = 0.5f), radius = 21.dp.toPx(), center = joyBasePos + joyKnob)
                }
            } else {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .navigationBarsPadding()
                        .padding(start = 24.dp, bottom = if (compactH) 22.dp else 32.dp)
                        .size(joySize)
                        .border(2.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                )
            }
        }

        // Plane / Drop action prompt
        if (hud.mode == "plane") {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = if (compactH) 120.dp else 138.dp)
                    .offset { hudIntOffset(settings.hudLayout, HudElementId.PARACHUTE, wPx, hPx) }
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(SlantedButtonShape(0.10f))
                    .background(AreneColors.GoldYellow)
                    .border(2.dp, Color.White, SlantedButtonShape(0.10f))
                    .clickable { input.jumpEdge = true }
                    .padding(horizontal = 22.dp, vertical = 10.dp)
                    .testTag("hud_cargo_jump_button"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "SAUTER DU CARGO",
                    fontFamily = BarlowDisplayFont,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    fontSize = 15.sp,
                    color = AreneColors.DeepViolet
                )
            }
        } else if (hud.mode == "drop") {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = if (compactH) 120.dp else 138.dp)
                    .offset { hudIntOffset(settings.hudLayout, HudElementId.PARACHUTE, wPx, hPx) }
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(SlantedButtonShape(0.10f))
                    .background(AreneColors.CyanAccent)
                    .border(2.dp, Color.White, SlantedButtonShape(0.10f))
                    .clickable { input.parachuteEdge = true }
                    .padding(horizontal = 20.dp, vertical = 10.dp)
                    .testTag("hud_parachute_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_hud_parachute),
                    contentDescription = "Ouvrir le parachute",
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = "OUVRIR PARACHUTE",
                    fontFamily = BarlowDisplayFont,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    fontSize = 15.sp,
                    color = AreneColors.DeepViolet
                )
            }
        }

        // Bottom Center HUD: Ammo, Mini Grenade Icons, Grenade badge, Slots, Shield & HP Bars, Stamina/Jetpack
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 8.dp)
                .offset { hudIntOffset(settings.hudLayout, HudElementId.INVENTORY, wPx, hPx) }
                .width(centerWidth),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (hud.reloading) {
                Box(modifier = Modifier.fillMaxWidth().height(5.dp).background(Color.Black.copy(alpha = 0.6f))) {
                    Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(hud.reloadProgress).background(AreneColors.GoldYellow))
                }
            }

            var nadeMenuOpen by remember { mutableStateOf(false) }
            val arrowRot by animateFloatAsState(
                targetValue = if (nadeMenuOpen) 180f else 0f,
                animationSpec = tween(180),
                label = "nadeArrowRot"
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (hud.ammoText.isNotBlank()) {
                    Text(
                        text = hud.ammoText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
                Box {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(AreneColors.DeepViolet.copy(alpha = 0.84f))
                            .border(
                                width = if (nadeMenuOpen) 1.5.dp else 1.dp,
                                color = if (nadeMenuOpen) AreneColors.GoldYellow else Color(hud.currentNadeColor),
                                shape = RoundedCornerShape(8.dp)
                            )
                            .clickable {
                                if (hud.heldNadeTypes.isNotEmpty()) nadeMenuOpen = !nadeMenuOpen
                                else input.cycleNadeEdge = true
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("hud_grenade_cycle")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(Color(hud.currentNadeColor))
                        )
                        Image(
                            painter = painterResource(R.drawable.ic_hud_grenade),
                            contentDescription = "Sélectionner une grenade",
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "${hud.nadesCount} ${hud.currentNadeName}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1
                        )
                        Icon(
                            imageVector = Icons.Default.ArrowDropDown,
                            contentDescription = "Menu déroulant grenades",
                            tint = AreneColors.GoldYellow,
                            modifier = Modifier
                                .size(18.dp)
                                .rotate(arrowRot)
                        )
                    }

                    DropdownMenu(
                        expanded = nadeMenuOpen,
                        onDismissRequest = { nadeMenuOpen = false },
                        modifier = Modifier
                            .background(AreneColors.DeepViolet)
                            .border(1.dp, AreneColors.CyanAccent.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                    ) {
                        hud.heldNadeTypes.forEach { nId ->
                            val nd = GameCatalog.GRENADES.getOrElse(nId) { GameCatalog.GRENADES[0] }
                            val selectedNade = nId == hud.currentNadeId
                            DropdownMenuItem(
                                modifier = Modifier
                                    .background(if (selectedNade) Color(nd.colorHex).copy(alpha = 0.22f) else Color.Transparent)
                                    .testTag("hud_nade_option_$nId"),
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(Color(nd.colorHex))
                                        )
                                        Image(
                                            painter = painterResource(R.drawable.ic_hud_grenade),
                                            contentDescription = nd.name,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = nd.name,
                                            fontSize = 12.sp,
                                            fontWeight = if (selectedNade) FontWeight.Black else FontWeight.SemiBold,
                                            color = if (selectedNade) AreneColors.GoldYellow else Color.White
                                        )
                                        if (selectedNade) {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = "Équipée",
                                                tint = AreneColors.GoldYellow,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                },
                                onClick = {
                                    input.selectNadeTypeRequest = nId
                                    nadeMenuOpen = false
                                }
                            )
                        }
                    }
                }
            }

            // 5 Weapon Inventory Slots (Tap to equip, Long-Press slots 1..4 to drop)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                hud.slots.forEach { sl ->
                    Box(
                        modifier = Modifier
                            .width(slotWidth)
                            .height(if (compactH) 32.dp else 36.dp)
                            .background(
                                when {
                                    sl.selected && !sl.empty -> AreneColors.DeepViolet.copy(alpha = 0.95f)
                                    sl.empty -> Color(0x66100926)
                                    else -> AreneColors.DeepViolet.copy(alpha = 0.72f)
                                }
                            )
                            .border(
                                width = if (sl.selected && !sl.empty) 2.dp else 1.dp,
                                color = if (sl.selected && !sl.empty) AreneColors.GoldYellow else Color(sl.rarityColor)
                            )
                            .combinedClickable(
                                enabled = !sl.empty,
                                onClick = { input.slotRequest = sl.slotIdx },
                                onLongClick = { if (sl.slotIdx > 0 && !sl.empty) input.dropSlotRequest = sl.slotIdx }
                            )
                            .padding(2.dp)
                            .testTag("hud_slot_${sl.slotIdx}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = sl.shortName,
                            fontFamily = BarlowDisplayFont,
                            fontWeight = if (sl.empty) FontWeight.Medium else FontWeight.Black,
                            fontStyle = if (sl.empty) FontStyle.Normal else FontStyle.Italic,
                            fontSize = 9.sp,
                            color = if (sl.empty) Color.White.copy(alpha = 0.42f) else Color.White,
                            maxLines = 1
                        )
                    }
                }
            }

            // Shield & HP Skewed Bars
            BarMeter(
                value = hud.shield,
                maxVal = 50f,
                brush = Brush.horizontalGradient(listOf(AreneColors.ShieldBlue, AreneColors.CyanAccent))
            )
            BarMeter(
                value = hud.hp,
                maxVal = hud.maxHp.coerceAtLeast(100f),
                brush = Brush.horizontalGradient(listOf(AreneColors.HealthGreen, AreneColors.HealthLime))
            )

            // JetFuel & Stamina thin bars
            Row(modifier = Modifier.width(120.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(modifier = Modifier.weight(1f).height(4.dp).background(Color.White.copy(alpha = 0.2f))) {
                    Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(hud.jetFuel).background(AreneColors.CyanAccent))
                }
                Box(modifier = Modifier.weight(1f).height(4.dp).background(Color.White.copy(alpha = 0.2f))) {
                    Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(hud.stamina).background(AreneColors.HealthGreen))
                }
            }
        }

        // Left-side Pump-to-Dodge ("Esquive") Button (draggable in HUD layout editor)
        if (hud.mode == "normal") {
            val canDodge = hud.stamina > 0.14f
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 20.dp, bottom = if (compactH) 110.dp else 134.dp)
                    .offset { hudIntOffset(settings.hudLayout, HudElementId.DODGE, wPx, hPx) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .alpha(if (canDodge || hud.isDodging) 1f else 0.55f)
                        .clip(CircleShape)
                        .background(
                            if (hud.isDodging) AreneColors.CyanAccent.copy(alpha = 0.42f)
                            else AreneColors.DeepViolet.copy(alpha = 0.86f)
                        )
                        .border(
                            2.dp,
                            if (hud.isDodging) AreneColors.CyanAccent else Color.White.copy(alpha = 0.65f),
                            CircleShape
                        )
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                down.consume()
                                input.triggerDodgePump()
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val tracked = ev.changes.firstOrNull { it.id == down.id }
                                    if (tracked == null || !tracked.pressed) {
                                        tracked?.consume()
                                        break
                                    }
                                    tracked.consume()
                                }
                            }
                        }
                        .testTag("hud_dodge_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_hud_dodge),
                        contentDescription = "Esquive",
                        modifier = Modifier.size(32.dp)
                    )
                }
                Text(
                    text = "ESQUIVE",
                    fontFamily = BarlowDisplayFont,
                    fontWeight = FontWeight.Black,
                    fontSize = 9.sp,
                    color = if (hud.isDodging) AreneColors.CyanAccent else Color.White.copy(alpha = 0.85f)
                )
            }
        }

        // Left Interact Prompt Button (placed to the right of Esquive so they never overlap)
        hud.interactPrompt?.let { prompt ->
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 88.dp, bottom = if (compactH) 114.dp else 138.dp)
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AreneColors.CardViolet.copy(alpha = 0.92f))
                    .border(2.dp, AreneColors.GoldYellow, RoundedCornerShape(12.dp))
                    .clickable { input.interactEdge = true }
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("hud_interact_button"),
                contentAlignment = Alignment.Center
            ) {
                Text(prompt, color = AreneColors.GoldYellow, fontWeight = FontWeight.Black, fontSize = 13.sp)
            }
        }

        // Action Buttons (each individually positioned via Settings.hudLayout!)
        val btnScale = effectiveBtnScale
        val btnAlpha = settings.btnOpacity
        val fireSz = max(58f, 84f * btnScale)
        val leftFireSz = if (compactH) max(54f, 62f * btnScale) else max(54f, 68f * btnScale)
        val mdSz = max(48f, 54f * btnScale)
        val smSz = max(48f, 50f * btnScale)
        val gap = 10f
        val col1X = -(fireSz + gap)
        val col2X = col1X - (mdSz + gap)
        val row1Y = -(fireSz + gap)
        val row2Y = row1Y - (smSz + gap)
        val rightPadEnd = 18.dp
        val rightPadBot = 16.dp

        // Optional Left Fire Button (identical hold-to-fire + aim-drag behavior)
        if (settings.leftFireEnabled) {
            HoldActionButton(
                drawableRes = R.drawable.ic_hud_fire,
                desc = "Tirer (gauche)",
                sizeDp = leftFireSz,
                bg = AreneColors.MagentaHot.copy(alpha = 0.88f),
                borderColor = if (leftFireDown) AreneColors.GoldYellow else Color.White.copy(alpha = 0.6f),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(
                        start = if (compactH) 116.dp else 20.dp,
                        bottom = if (compactH) 22.dp else 216.dp
                    )
                    .offset { hudIntOffset(settings.hudLayout, HudElementId.FIRE_LEFT, wPx, hPx) }
                    .alpha(btnAlpha)
                    .testTag("hud_left_fire_button"),
                onDragDelta = { d -> input.addLookDelta(d.x / density, d.y / density) },
                onPressChanged = { pressed ->
                    leftFireDown = pressed
                    syncFire()
                }
            )
        }

        // Right Fire Button
        HoldActionButton(
            drawableRes = R.drawable.ic_hud_fire,
            desc = "Tirer",
            sizeDp = fireSz,
            bg = AreneColors.MagentaHot.copy(alpha = 0.88f),
            borderColor = if (rightFireDown) AreneColors.GoldYellow else Color.White.copy(alpha = 0.6f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = rightPadEnd, bottom = rightPadBot)
                .offset { hudIntOffset(settings.hudLayout, HudElementId.FIRE_RIGHT, wPx, hPx) }
                .alpha(btnAlpha)
                .testTag("hud_fire_button"),
            onDragDelta = { d -> input.addLookDelta(d.x / density, d.y / density) },
            onPressChanged = { pressed ->
                rightFireDown = pressed
                syncFire()
            }
        )

        // Grenade Button (Hold to show arc + drag to aim, release to throw)
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = rightPadEnd, bottom = rightPadBot)
                .offset(x = col1X.dp, y = (-2).dp)
                .offset { hudIntOffset(settings.hudLayout, HudElementId.GRENADE, wPx, hPx) }
                .alpha(btnAlpha)
        ) {
            HoldActionButton(
                drawableRes = R.drawable.ic_hud_grenade,
                desc = "Grenade",
                sizeDp = mdSz,
                bg = AreneColors.DeepViolet.copy(alpha = 0.84f),
                modifier = Modifier.testTag("hud_grenade_button"),
                onDragDelta = { d -> input.addLookDelta(d.x / density, d.y / density) },
                onPressChanged = { pressed ->
                    if (pressed) {
                        input.grenadeAiming = true
                    } else if (input.grenadeAiming) {
                        input.grenadeAiming = false
                        input.grenadeReleaseEdge = true
                    }
                }
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .background(Color(hud.currentNadeColor), CircleShape)
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            ) {
                Text(
                    text = "${hud.nadesCount}",
                    color = Color.Black,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black
                )
            }
        }

        // Swap Weapon
        TapActionButton(
            drawableRes = R.drawable.ic_hud_swap,
            desc = "Changer d'arme",
            sizeDp = smSz,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = rightPadEnd, bottom = rightPadBot)
                .offset(x = (-((fireSz - smSz) * 0.5f)).dp, y = row1Y.dp)
                .offset { hudIntOffset(settings.hudLayout, HudElementId.SWAP, wPx, hPx) }
                .alpha(btnAlpha)
                .testTag("hud_swap_button")
        ) { input.swapEdge = true }

        // Reload
        TapActionButton(
            drawableRes = R.drawable.ic_hud_reload,
            desc = "Recharger",
            sizeDp = smSz,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = rightPadEnd, bottom = rightPadBot)
                .offset(x = (-((fireSz - smSz) * 0.5f)).dp, y = row2Y.dp)
                .offset { hudIntOffset(settings.hudLayout, HudElementId.RELOAD, wPx, hPx) }
                .alpha(btnAlpha)
                .testTag("hud_reload_button")
        ) { input.reloadEdge = true }

        // Aim / ADS Toggle (1st tap locks zoom & movement, 2nd tap unlocks)
        TapActionButton(
            drawableRes = R.drawable.ic_hud_aim,
            desc = if (hud.isAdsLocked) "Déverrouiller visée" else "Viser (verrouiller)",
            sizeDp = smSz,
            bg = if (hud.isAdsLocked) AreneColors.CyanAccent.copy(alpha = 0.92f) else AreneColors.CardViolet.copy(alpha = 0.88f),
            borderColor = if (hud.isAdsLocked) AreneColors.GoldYellow else Color.White.copy(alpha = 0.5f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = rightPadEnd, bottom = rightPadBot)
                .offset(x = col1X.dp, y = row1Y.dp)
                .offset { hudIntOffset(settings.hudLayout, HudElementId.AIM, wPx, hPx) }
                .alpha(btnAlpha)
                .testTag("hud_aim_button")
        ) { input.adsToggleEdge = true }

        // Sprint (Hold button to sprint, release to return to walk)
        val sprintOn = input.sprintHeld || hud.isSprinting
        HoldActionButton(
            drawableRes = R.drawable.ic_hud_sprint,
            desc = "Maintenir pour sprinter",
            sizeDp = smSz,
            bg = if (sprintOn) Color(0xEE32A8E8) else Color(0xAA247EAE),
            borderColor = if (sprintOn) AreneColors.GoldYellow else Color.White.copy(alpha = 0.5f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = rightPadEnd, bottom = rightPadBot)
                .offset(x = col1X.dp, y = row2Y.dp)
                .offset { hudIntOffset(settings.hudLayout, HudElementId.SPRINT, wPx, hPx) }
                .alpha(btnAlpha)
                .testTag("hud_sprint_button"),
            onDragDelta = { d -> input.addLookDelta(d.x / density, d.y / density) },
            onPressChanged = { pressed -> input.sprintHeld = pressed }
        )

        // Jump / Parachute / Jetpack
        val jumpDrawable = when {
            hud.mode == "drop" -> R.drawable.ic_hud_parachute
            hud.mode == "normal" && hud.canJetpack -> R.drawable.ic_hud_jetpack
            else -> R.drawable.ic_hud_jump
        }
        HoldActionButton(
            drawableRes = jumpDrawable,
            desc = if (hud.mode == "plane") "Sauter" else if (hud.mode == "drop") "Parachute" else if (hud.canJetpack) "Jetpack" else "Sauter",
            sizeDp = mdSz,
            bg = if (hud.canJetpack) Color(0xDD177AA8) else AreneColors.DeepViolet.copy(alpha = 0.82f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = rightPadEnd, bottom = rightPadBot)
                .offset(x = col2X.dp, y = (-(smSz + gap + 2f)).dp)
                .offset { hudIntOffset(settings.hudLayout, HudElementId.JUMP, wPx, hPx) }
                .alpha(btnAlpha)
                .testTag("hud_jump_button"),
            onDragDelta = { d -> input.addLookDelta(d.x / density, d.y / density) },
            onPressChanged = { pressed ->
                if (pressed) input.jumpEdge = true
                input.jetHeld = pressed
            }
        )

        // Crouch
        TapActionButton(
            drawableRes = R.drawable.ic_hud_crouch,
            desc = "Accroupi",
            sizeDp = smSz,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = rightPadEnd, bottom = rightPadBot)
                .offset(x = col2X.dp, y = (-2).dp)
                .offset { hudIntOffset(settings.hudLayout, HudElementId.CROUCH, wPx, hPx) }
                .alpha(btnAlpha)
                .testTag("hud_crouch_button")
        ) { input.crouchEdge = true }

        // Scope Zoom & Breath Hold if in Scope
        if (hud.isScope) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = rightPadEnd, bottom = rightPadBot)
                    .offset(x = (col2X - 58f).dp, y = row1Y.dp)
            ) {
                TapActionButton(
                    icon = Icons.Default.ZoomIn,
                    desc = "Zoom",
                    sizeDp = 48f,
                    modifier = Modifier.testTag("hud_scope_zoom_button")
                ) { input.zoomEdge = true }
                if (hud.canBreathHold) {
                    HoldActionButton(
                        icon = Icons.Default.Air,
                        desc = "Souffle",
                        sizeDp = 48f,
                        bg = AreneColors.CyanAccent.copy(alpha = 0.7f),
                        modifier = Modifier.offset(y = (-54).dp).testTag("hud_scope_breath_button"),
                        onPressChanged = { input.breathHeld = it }
                    )
                }
            }
        }

        // Death Countdown (3-2-1) & Manual Respawn Button Overlay
        if (hud.isDeadWaiting) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x88080518))
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            while (true) {
                                val ev = awaitPointerEvent()
                                ev.changes.forEach { it.consume() }
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(AreneColors.DeepViolet.copy(alpha = 0.94f))
                        .border(2.dp, if (hud.playerRespawnReady) AreneColors.GoldYellow else Color(0xFFFF4D4D), RoundedCornerShape(16.dp))
                        .padding(horizontal = 28.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "ÉLIMINÉ",
                        fontFamily = BarlowDisplayFont,
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic,
                        fontSize = 28.sp,
                        color = Color(0xFFFF5A5A)
                    )
                    if (hud.playerRespawnSec > 0) {
                        Text(
                            text = "${hud.playerRespawnSec}",
                            fontFamily = BarlowDisplayFont,
                            fontWeight = FontWeight.Black,
                            fontStyle = FontStyle.Italic,
                            fontSize = 44.sp,
                            color = AreneColors.GoldYellow
                        )
                        Text(
                            text = "Réapparition dans ${hud.playerRespawnSec} s…",
                            fontSize = 14.sp,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    } else if (hud.playerRespawnReady) {
                        Button(
                            onClick = { input.respawnEdge = true },
                            shape = SlantedButtonShape(0.06f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AreneColors.GoldYellow,
                                contentColor = Color(0xFF1A0B4A)
                            ),
                            modifier = Modifier
                                .defaultMinSize(minWidth = 200.dp, minHeight = 52.dp)
                                .testTag("hud_respawn_button")
                        ) {
                            Text(
                                text = "RÉAPPARAÎTRE",
                                fontFamily = BarlowDisplayFont,
                                fontWeight = FontWeight.Black,
                                fontStyle = FontStyle.Italic,
                                fontSize = 19.sp
                            )
                        }
                    } else {
                        Text(
                            text = "Fin de manche…",
                            fontSize = 14.sp,
                            color = Color.White.copy(alpha = 0.8f)
                        )
                    }
                }
            }
        }

        // Mid-match LAN departure / host disconnection pause prompt -> Confirm Bot replacement or Quit
        if (leavePausePrompt.active) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xB8080518))
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            while (true) {
                                val ev = awaitPointerEvent()
                                ev.changes.forEach { it.consume() }
                            }
                        }
                    }
                    .safeDrawingPadding()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(min = 280.dp, max = 440.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(AreneColors.DeepViolet.copy(alpha = 0.96f))
                        .border(
                            2.dp,
                            if (leavePausePrompt.isHostDisconnected) Color(0xFFFF6B6B) else AreneColors.GoldYellow,
                            RoundedCornerShape(16.dp)
                        )
                        .padding(horizontal = 20.dp, vertical = 18.dp)
                        .testTag("hud_leave_pause_dialog"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = if (leavePausePrompt.isHostDisconnected) "⚠ HÔTE DÉCONNECTÉ" else "⚠ JOUEUR PARTI",
                        fontFamily = BarlowDisplayFont,
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic,
                        fontSize = 22.sp,
                        color = if (leavePausePrompt.isHostDisconnected) Color(0xFFFF7A7A) else AreneColors.GoldYellow
                    )
                    Text(
                        text = if (leavePausePrompt.isHostDisconnected) {
                            "${leavePausePrompt.departedName} a quitté la partie. Voulez-vous continuer la manche en local avec des bots à la place ?"
                        } else {
                            "${leavePausePrompt.departedName} a quitté la partie. Partie en pause : continuer avec un bot à sa place ?"
                        },
                        fontSize = 13.sp,
                        color = Color.White.copy(alpha = 0.92f),
                        textAlign = TextAlign.Center
                    )
                    if (!leavePausePrompt.isHostDisconnected && leavePausePrompt.totalRemainingHumans > 1) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(AreneColors.CardViolet)
                                .border(1.dp, AreneColors.CyanAccent.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 12.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "Prêts à reprendre : ${leavePausePrompt.readyCount} / ${leavePausePrompt.totalRemainingHumans}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = AreneColors.CyanAccent
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { onConfirmLeaveContinue(false) },
                            enabled = !leavePausePrompt.localConfirmed,
                            shape = SlantedButtonShape(0.06f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AreneColors.HealthGreen,
                                contentColor = Color(0xFF0A1F0E),
                                disabledContainerColor = Color(0x662EEA6C),
                                disabledContentColor = Color.White.copy(alpha = 0.78f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("hud_leave_continue_button")
                        ) {
                            Text(
                                text = if (leavePausePrompt.localConfirmed) "⏳ EN ATTENTE…" else "▶ CONTINUER (BOT)",
                                fontFamily = BarlowDisplayFont,
                                fontWeight = FontWeight.Black,
                                fontStyle = FontStyle.Italic,
                                fontSize = 13.sp,
                                maxLines = 1
                            )
                        }
                        Button(
                            onClick = onQuitMatch,
                            shape = SlantedButtonShape(0.06f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AreneColors.MagentaHot,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .weight(0.68f)
                                .height(48.dp)
                                .testTag("hud_leave_quit_button")
                        ) {
                            Text(
                                text = "✕ QUITTER",
                                fontFamily = BarlowDisplayFont,
                                fontWeight = FontWeight.Black,
                                fontStyle = FontStyle.Italic,
                                fontSize = 13.sp,
                                maxLines = 1
                            )
                        }
                    }

                    if (leavePausePrompt.canForceResume) {
                        Button(
                            onClick = { onConfirmLeaveContinue(true) },
                            shape = SlantedButtonShape(0.06f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AreneColors.GoldYellow,
                                contentColor = Color(0xFF1A0B4A)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("hud_leave_force_resume_button")
                        ) {
                            Text(
                                text = "▶ REPRENDRE MAINTENANT",
                                fontFamily = BarlowDisplayFont,
                                fontWeight = FontWeight.Black,
                                fontStyle = FontStyle.Italic,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveLeaderboardCard(
    rows: List<LeaderboardRowUi>,
    maxHeightDp: Int
) {
    Column(
        modifier = Modifier
            .width(230.dp)
            .heightIn(max = maxHeightDp.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xE6140A34))
            .border(1.5.dp, AreneColors.CyanAccent.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
            .padding(8.dp)
            .verticalScroll(rememberScrollState())
            .testTag("hud_leaderboard_panel"),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "CLASSEMENT",
                fontFamily = BarlowDisplayFont,
                fontWeight = FontWeight.Black,
                fontStyle = FontStyle.Italic,
                fontSize = 12.sp,
                color = AreneColors.GoldYellow
            )
            Text(
                text = "K / M",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White.copy(alpha = 0.7f)
            )
        }
        rows.forEachIndexed { idx, row ->
            val bg = if (row.isLocalPlayer) AreneColors.GoldYellow.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(5.dp))
                    .background(bg)
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = "#${idx + 1}",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        color = if (idx == 0) AreneColors.GoldYellow else AreneColors.CyanAccent
                    )
                    Text(
                        text = row.name,
                        fontSize = 11.sp,
                        fontWeight = if (row.isLocalPlayer) FontWeight.Black else FontWeight.SemiBold,
                        color = if (!row.alive) Color.White.copy(alpha = 0.45f) else if (row.isLocalPlayer) AreneColors.GoldYellow else Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "${row.kills}/${row.deaths}" + if (!row.alive) " ✕" else "",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (!row.alive) Color(0xFFFF7A7A) else Color.White
                )
            }
        }
    }
}

@Composable
private fun TeamScoresStrip(scores: List<TeamScoreUi>) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(AreneColors.DeepViolet.copy(alpha = 0.84f))
            .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag("hud_team_scoreboard"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        scores.forEachIndexed { idx, ts ->
            val teamCol = Color(ts.colorHex)
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (ts.isMyTeam) teamCol.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.08f))
                    .border(
                        width = if (ts.isMyTeam) 1.5.dp else 1.dp,
                        color = if (ts.isMyTeam) AreneColors.GoldYellow else teamCol.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(6.dp)
                    )
                    .padding(horizontal = 7.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "#${idx + 1}",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Black,
                    color = if (idx == 0) AreneColors.GoldYellow else Color.White.copy(alpha = 0.78f)
                )
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(teamCol)
                )
                Text(
                    text = ts.name.replace("Équipe ", "Éq."),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1
                )
                Text(
                    text = "${ts.score}",
                    fontFamily = BarlowDisplayFont,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    fontSize = 12.sp,
                    color = if (ts.isMyTeam) AreneColors.GoldYellow else teamCol
                )
            }
        }
    }
}

@Composable
private fun HudChip(text: String) {
    Box(
        modifier = Modifier
            .clip(SlantedButtonShape(0.08f))
            .background(AreneColors.DeepViolet.copy(alpha = 0.8f))
            .padding(horizontal = 9.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            fontFamily = BarlowDisplayFont,
            fontWeight = FontWeight.Black,
            fontStyle = FontStyle.Italic,
            fontSize = 12.sp,
            color = Color.White
        )
    }
}

@Composable
private fun BarMeter(value: Float, maxVal: Float, brush: Brush) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(15.dp)
            .clip(SlantedButtonShape(0.04f))
            .background(Color.Black.copy(alpha = 0.6f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth((value / maxVal).coerceIn(0f, 1f))
                .background(brush)
        )
        Text(
            text = "${value.toInt()}",
            fontFamily = BarlowDisplayFont,
            fontWeight = FontWeight.Black,
            fontStyle = FontStyle.Italic,
            fontSize = 11.sp,
            color = Color.White,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 10.dp)
        )
    }
}

@Composable
private fun MinimapCanvas(hud: HudUiState, sizeDp: androidx.compose.ui.unit.Dp) {
    val pulseInf = rememberInfiniteTransition(label = "minimapPulse")
    val shotPulse by pulseInf.animateFloat(
        initialValue = 0.4f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(420), RepeatMode.Reverse),
        label = "shotPulse"
    )
    Box(modifier = Modifier.size(sizeDp)) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xAA0C1320))
                .border(
                    width = 2.dp,
                    color = if (hud.radarActive) AreneColors.CyanAccent else Color.White.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(8.dp)
                )
        ) {
            val spanX = (hud.mapMaxX - hud.mapMinX).coerceAtLeast(20f)
            val spanZ = (hud.mapMaxZ - hud.mapMinZ).coerceAtLeast(20f)
            fun toMap(x: Float, z: Float): Offset = Offset(
                ((x - hud.mapMinX) / spanX) * size.width,
                ((z - hud.mapMinZ) / spanZ) * size.height
            )
            val pPt = toMap(hud.playerX, hud.playerZ)

            // Radar sweep wave ring when map scan is active
            if (hud.radarWaveProgress in 0f..1f) {
                val maxR = size.maxDimension * 0.95f
                val waveR = maxR * hud.radarWaveProgress
                val waveAlpha = (1f - hud.radarWaveProgress).coerceIn(0f, 1f)
                drawCircle(
                    color = AreneColors.CyanAccent.copy(alpha = waveAlpha * 0.72f),
                    radius = waveR,
                    center = pPt,
                    style = Stroke(width = 2.5.dp.toPx())
                )
                drawCircle(
                    color = AreneColors.CyanAccent.copy(alpha = waveAlpha * 0.14f),
                    radius = waveR,
                    center = pPt
                )
            }

            if (hud.zoneActive) {
                val zc = toMap(hud.zoneX, hud.zoneZ)
                val zr = (hud.zoneR / spanX) * size.width
                drawCircle(Color(0xFF4AA8FF).copy(alpha = 0.65f), radius = zr, center = zc, style = Stroke(2.dp.toPx()))
            }

            for (dot in hud.minimapDots) {
                val pt = toMap(dot.x, dot.z)
                if (dot.isFiring) {
                    // Gunshot reveal pulsing ring (3s)
                    drawCircle(
                        color = Color(0xFFFF3A3A).copy(alpha = shotPulse * 0.8f),
                        radius = (6.0f + shotPulse * 2.0f).dp.toPx(),
                        center = pt,
                        style = Stroke(width = 1.6.dp.toPx())
                    )
                } else if (dot.isRadarPing) {
                    drawCircle(
                        color = AreneColors.CyanAccent.copy(alpha = 0.55f),
                        radius = 5.4.dp.toPx(),
                        center = pt,
                        style = Stroke(width = 1.2.dp.toPx())
                    )
                }
                drawCircle(
                    Color(dot.colorHex),
                    radius = if (dot.isFlag) 4.dp.toPx() else if (dot.isChest) 2.2.dp.toPx() else if (dot.isFiring) 3.8.dp.toPx() else 3.2.dp.toPx(),
                    center = pt
                )
            }

            // Small red threat arrows pointing toward shooters firing at/near the player
            val arrowOrbit = 13.5.dp.toPx()
            for (arr in hud.threatArrows) {
                val len = hypot(arr.worldDx, arr.worldDz)
                if (len < 0.1f) continue
                val ux = arr.worldDx / len
                val uy = arr.worldDz / len
                val rx = -uy
                val ry = ux
                val base = Offset(pPt.x + ux * arrowOrbit, pPt.y + uy * arrowOrbit)
                val tip = Offset(base.x + ux * 6.5.dp.toPx(), base.y + uy * 6.5.dp.toPx())
                val lPt = Offset(base.x - ux * 1.5.dp.toPx() + rx * 4.dp.toPx(), base.y - uy * 1.5.dp.toPx() + ry * 4.dp.toPx())
                val rPt = Offset(base.x - ux * 1.5.dp.toPx() - rx * 4.dp.toPx(), base.y - uy * 1.5.dp.toPx() - ry * 4.dp.toPx())
                val aPath = Path().apply {
                    moveTo(tip.x, tip.y)
                    lineTo(lPt.x, lPt.y)
                    lineTo(rPt.x, rPt.y)
                    close()
                }
                drawPath(aPath, Color(if (arr.isDamage) 0xFFFF1E1E else 0xFFFF6E40).copy(alpha = arr.alpha.coerceIn(0.25f, 1f)))
            }

            // Player arrow
            val fwd = Offset(-sin(hud.playerYaw), -cos(hud.playerYaw)) * 7.dp.toPx()
            val rgt = Offset(cos(hud.playerYaw), -sin(hud.playerYaw)) * 4.dp.toPx()
            val tri = Path().apply {
                moveTo(pPt.x + fwd.x, pPt.y + fwd.y)
                lineTo(pPt.x - fwd.x * 0.5f + rgt.x, pPt.y - fwd.y * 0.5f + rgt.y)
                lineTo(pPt.x - fwd.x * 0.5f - rgt.x, pPt.y - fwd.y * 0.5f - rgt.y)
                close()
            }
            drawPath(tri, AreneColors.GoldYellow)
        }
        if (hud.radarActive) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(3.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(AreneColors.CyanAccent.copy(alpha = 0.88f))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Text("SCAN", fontSize = 8.sp, fontWeight = FontWeight.Black, color = Color(0xFF0A1633))
            }
        }
    }
}

@Composable
private fun TapActionButton(
    icon: ImageVector? = null,
    @DrawableRes drawableRes: Int? = null,
    desc: String,
    sizeDp: Float,
    bg: Color = AreneColors.DeepViolet.copy(alpha = 0.72f),
    borderColor: Color = Color.White.copy(alpha = 0.5f),
    modifier: Modifier = Modifier,
    onTap: () -> Unit
) {
    Box(
        modifier = modifier
            .size(sizeDp.dp.coerceAtLeast(48.dp))
            .clip(CircleShape)
            .background(bg)
            .border(2.dp, borderColor, CircleShape)
            .clickable(onClick = onTap),
        contentAlignment = Alignment.Center
    ) {
        if (drawableRes != null) {
            Image(
                painter = painterResource(drawableRes),
                contentDescription = desc,
                modifier = Modifier.size((sizeDp * 0.58f).dp)
            )
        } else if (icon != null) {
            Icon(icon, contentDescription = desc, tint = Color.White, modifier = Modifier.size((sizeDp * 0.45f).dp))
        }
    }
}

@Composable
private fun HoldActionButton(
    icon: ImageVector? = null,
    @DrawableRes drawableRes: Int? = null,
    desc: String,
    sizeDp: Float,
    bg: Color,
    borderColor: Color = Color.White.copy(alpha = 0.6f),
    modifier: Modifier = Modifier,
    onDragDelta: ((Offset) -> Unit)? = null,
    onPressChanged: (Boolean) -> Unit
) {
    val currentOnPressChanged by rememberUpdatedState(onPressChanged)
    val currentOnDragDelta by rememberUpdatedState(onDragDelta)
    DisposableEffect(Unit) {
        onDispose { currentOnPressChanged(false) }
    }
    Box(
        modifier = modifier
            .size(sizeDp.dp.coerceAtLeast(48.dp))
            .clip(CircleShape)
            .background(bg)
            .border(2.dp, borderColor, CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    var lastPos = down.position
                    currentOnPressChanged(true)
                    try {
                        while (true) {
                            val ev = awaitPointerEvent()
                            val tracked = ev.changes.firstOrNull { it.id == down.id }
                            if (tracked == null || !tracked.pressed) {
                                tracked?.consume()
                                break
                            }
                            val delta = tracked.position - lastPos
                            lastPos = tracked.position
                            if (delta.x != 0f || delta.y != 0f) {
                                currentOnDragDelta?.invoke(delta)
                            }
                            tracked.consume()
                        }
                    } finally {
                        currentOnPressChanged(false)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (drawableRes != null) {
            Image(
                painter = painterResource(drawableRes),
                contentDescription = desc,
                modifier = Modifier.size((sizeDp * 0.58f).dp)
            )
        } else if (icon != null) {
            Icon(icon, contentDescription = desc, tint = Color.White, modifier = Modifier.size((sizeDp * 0.45f).dp))
        }
    }
}
