package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.HudUiState
import com.example.data.SettingsState
import com.example.game.PlayerInputState
import kotlin.math.*

@Composable
fun HudOverlay(
    hud: HudUiState,
    settings: SettingsState,
    input: PlayerInputState,
    onPause: () -> Unit,
    onToggleCamera: () -> Unit
) {
    BackHandler { onPause() }

    var joyCenter by remember { mutableStateOf<Offset?>(null) }
    var joyKnob by remember { mutableStateOf(Offset.Zero) }
    var screenSize by remember { mutableStateOf(IntSize(1280, 720)) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { screenSize = it }
    ) {
        // Multi-touch field: left zone = floating joystick, right zone = camera look drag
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    var joyPtrId: Long? = null
                    var lookPtrId: Long? = null
                    var lookLast = Offset.Zero
                    awaitEachGesture {
                        while (true) {
                            val event = awaitPointerEvent()
                            for (chg in event.changes) {
                                val pid = chg.id.value
                                val pos = chg.position
                                when (event.type) {
                                    PointerEventType.Press -> {
                                        if (chg.pressed && !chg.previousPressed) {
                                            if (pos.x < screenSize.width * 0.42f && pos.y > screenSize.height * 0.2f && joyPtrId == null) {
                                                joyPtrId = pid
                                                joyCenter = pos
                                                joyKnob = Offset.Zero
                                            } else if (lookPtrId == null) {
                                                lookPtrId = pid
                                                lookLast = pos
                                            }
                                        }
                                    }
                                    PointerEventType.Move -> {
                                        if (pid == joyPtrId) {
                                            val c = joyCenter ?: pos
                                            val dx = pos.x - c.x
                                            val dy = pos.y - c.y
                                            val maxR = 110f
                                            val d = hypot(dx, dy).coerceAtLeast(1f)
                                            val cl = min(d, maxR)
                                            val kx = dx / d * cl
                                            val ky = dy / d * cl
                                            joyKnob = Offset(kx, ky)
                                            input.moveX = (kx / maxR).coerceIn(-1f, 1f)
                                            input.moveZ = (ky / maxR).coerceIn(-1f, 1f)
                                        } else if (pid == lookPtrId) {
                                            val dx = pos.x - lookLast.x
                                            val dy = pos.y - lookLast.y
                                            lookLast = pos
                                            input.lookDeltaYaw += dx
                                            input.lookDeltaPitch += dy
                                        }
                                    }
                                    PointerEventType.Release -> {
                                        if (!chg.pressed) {
                                            if (pid == joyPtrId) {
                                                joyPtrId = null
                                                joyCenter = null
                                                joyKnob = Offset.Zero
                                                input.moveX = 0f
                                                input.moveZ = 0f
                                            } else if (pid == lookPtrId) {
                                                lookPtrId = null
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
        )

        // Red damage vignette + directional damage indicator
        if (hud.damageFlashAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Red.copy(alpha = hud.damageFlashAlpha * 0.42f))
            )
        }
        if (hud.damageDirAlpha > 0.01f) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val r = min(size.width, size.height) * 0.25f
                val ang = hud.damageAngleRad - PI.toFloat() * 0.5f
                val cx = center.x + cos(ang) * r
                val cy = center.y + sin(ang) * r
                drawCircle(
                    color = Color.Red.copy(alpha = hud.damageDirAlpha * 0.7f),
                    radius = 28f,
                    center = Offset(cx, cy)
                )
            }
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
        } else if (hud.mode == "normal" || hud.mode == "plane") {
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

        // Hitmarker
        if (hud.hitmarkerAlpha > 0.05f) {
            Text(
                text = "✕",
                fontSize = 30.sp,
                color = AreneColors.GoldYellow.copy(alpha = hud.hitmarkerAlpha),
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // Headshot FX Banner
        if (hud.headshotBannerVisible) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 64.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Default.Warning, contentDescription = "Headshot", tint = Color(0xFFFF3B3B), modifier = Modifier.size(34.dp))
                Text(
                    text = "HEADSHOT!",
                    fontFamily = BarlowDisplayFont,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    fontSize = 22.sp,
                    color = Color(0xFFFF3B3B)
                )
            }
        }

        // Toast notification
        hud.toastMessage?.let { msg ->
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 44.dp)
                    .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 14.dp, vertical = 5.dp)
            ) {
                Text(text = msg, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // Kill Feed (Top Left)
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .safeDrawingPadding()
                .padding(start = 12.dp, top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            hud.killFeed.forEach { entry ->
                Box(
                    modifier = Modifier
                        .background(AreneColors.DeepViolet.copy(alpha = 0.72f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(entry.text, fontSize = 11.sp, color = Color(entry.colorHex), fontWeight = FontWeight.Bold)
                }
            }
        }

        // Top Right Chips + Minimap
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .safeDrawingPadding()
                .padding(end = 10.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                HudChip("${hud.aliveCount} en vie")
                HudChip("${hud.kills} élim.")
                if (hud.teamScoreText.isNotBlank()) HudChip(hud.teamScoreText)
                if (hud.matchTimerText.isNotBlank()) HudChip(hud.matchTimerText)
                if (hud.zoneStatusText.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(SlantedButtonShape(0.08f))
                            .background(AreneColors.MagentaDark.copy(alpha = 0.85f))
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                    ) {
                        Text(hud.zoneStatusText, fontSize = 12.sp, fontWeight = FontWeight.Black, color = Color.White)
                    }
                }
            }
            MinimapCanvas(hud)
        }

        // Pause & Camera Toggle buttons (right upper)
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .safeDrawingPadding()
                .padding(end = 12.dp, top = 116.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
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
                    .size(44.dp)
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

        // Floating Joystick Visual
        val joyBasePos = joyCenter
        if (joyBasePos != null) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(Color.White.copy(alpha = 0.25f), radius = 52.dp.toPx(), center = joyBasePos, style = Stroke(2.dp.toPx()))
                drawCircle(Color.White.copy(alpha = 0.5f), radius = 22.dp.toPx(), center = joyBasePos + joyKnob)
            }
        } else {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 28.dp, bottom = 36.dp)
                    .size(96.dp)
                    .border(2.dp, Color.White.copy(alpha = 0.25f), CircleShape)
            )
        }

        // Bottom Center HUD: Ammo, Slots, Shield & HP Bars, Stamina/Jetpack
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 10.dp)
                .width(260.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (hud.reloading) {
                Box(modifier = Modifier.fillMaxWidth().height(5.dp).background(Color.Black.copy(alpha = 0.6f))) {
                    Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(hud.reloadProgress).background(AreneColors.GoldYellow))
                }
            }

            if (hud.ammoText.isNotBlank()) {
                Text(
                    text = "${hud.ammoText}   •   Grenades: ${hud.nadesCount} (${hud.currentNadeName})",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }

            // 5 Weapon Inventory Slots
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                hud.slots.forEach { sl ->
                    Box(
                        modifier = Modifier
                            .width(46.dp)
                            .height(36.dp)
                            .background(AreneColors.DeepViolet.copy(alpha = if (sl.selected) 0.95f else 0.7f))
                            .border(
                                width = if (sl.selected) 2.dp else 1.dp,
                                color = if (sl.selected) AreneColors.GoldYellow else Color(sl.rarityColor)
                            )
                            .clickable { input.slotRequest = sl.slotIdx }
                            .padding(2.dp)
                            .testTag("hud_slot_${sl.slotIdx}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = sl.shortName,
                            fontFamily = BarlowDisplayFont,
                            fontWeight = FontWeight.Black,
                            fontStyle = FontStyle.Italic,
                            fontSize = 9.sp,
                            color = Color.White,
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
                maxVal = 100f,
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

        // Left Interact Prompt Button (when near chest or loot)
        hud.interactPrompt?.let { prompt ->
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 26.dp, bottom = 190.dp)
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AreneColors.CardViolet.copy(alpha = 0.9f))
                    .border(2.dp, AreneColors.GoldYellow, RoundedCornerShape(12.dp))
                    .clickable { input.interactEdge = true }
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("hud_interact_button"),
                contentAlignment = Alignment.Center
            ) {
                Text(prompt, color = AreneColors.GoldYellow, fontWeight = FontWeight.Black, fontSize = 13.sp)
            }
        }

        // Right-side Action Buttons
        val btnScale = settings.btnScale
        val btnAlpha = settings.btnOpacity
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 18.dp, bottom = 24.dp)
                .alpha(btnAlpha)
                .size((245 * btnScale).dp, (240 * btnScale).dp)
        ) {
            // Fire Button
            HoldActionButton(
                icon = Icons.Default.GpsFixed,
                desc = "Tirer",
                sizeDp = (88 * btnScale),
                bg = AreneColors.MagentaHot.copy(alpha = 0.85f),
                modifier = Modifier.align(Alignment.BottomEnd).testTag("hud_fire_button"),
                onPressChanged = { input.fireHeld = it }
            )
            // Grenade Button (Hold to show arc, release to throw)
            HoldActionButton(
                icon = Icons.Default.BrightnessHigh,
                desc = "Grenade",
                sizeDp = (54 * btnScale),
                bg = AreneColors.DeepViolet.copy(alpha = 0.78f),
                modifier = Modifier.align(Alignment.BottomEnd).offset(x = (-100 * btnScale).dp, y = (-6).dp).testTag("hud_grenade_button"),
                onPressChanged = { pressed ->
                    if (pressed) {
                        input.grenadeAiming = true
                    } else if (input.grenadeAiming) {
                        input.grenadeAiming = false
                        input.grenadeReleaseEdge = true
                    }
                }
            )
            // Swap Weapon
            TapActionButton(
                icon = Icons.Default.SwapHoriz,
                desc = "Changer d'arme",
                sizeDp = (54 * btnScale),
                modifier = Modifier.align(Alignment.BottomEnd).offset(x = (-4).dp, y = (-104 * btnScale).dp).testTag("hud_swap_button")
            ) { input.swapEdge = true }

            // Reload
            TapActionButton(
                icon = Icons.Default.Refresh,
                desc = "Recharger",
                sizeDp = (54 * btnScale),
                modifier = Modifier.align(Alignment.BottomEnd).offset(x = (-4).dp, y = (-170 * btnScale).dp).testTag("hud_reload_button")
            ) { input.reloadEdge = true }

            // Aim / ADS
            HoldActionButton(
                icon = Icons.Default.CenterFocusStrong,
                desc = "Viser",
                sizeDp = (52 * btnScale),
                bg = AreneColors.CardViolet.copy(alpha = 0.85f),
                modifier = Modifier.align(Alignment.BottomEnd).offset(x = (-82 * btnScale).dp, y = (-104 * btnScale).dp).testTag("hud_aim_button"),
                onPressChanged = { input.adsHeld = it }
            )

            // Sprint
            TapActionButton(
                icon = Icons.Default.Bolt,
                desc = "Sprinter",
                sizeDp = (50 * btnScale),
                bg = Color(0xAA247EAE),
                modifier = Modifier.align(Alignment.BottomEnd).offset(x = (-82 * btnScale).dp, y = (-170 * btnScale).dp).testTag("hud_sprint_button")
            ) { input.sprintToggle = !input.sprintToggle }

            // Jump / Jetpack (Tap = jump / open chute, Hold = Jetpack!)
            HoldActionButton(
                icon = Icons.Default.ArrowUpward,
                desc = if (hud.mode == "plane") "Sauter" else if (hud.mode == "drop") "Parachute" else "Saut / Jetpack",
                sizeDp = (56 * btnScale),
                bg = AreneColors.DeepViolet.copy(alpha = 0.8f),
                modifier = Modifier.align(Alignment.BottomEnd).offset(x = (-168 * btnScale).dp, y = (-72 * btnScale).dp).testTag("hud_jump_button"),
                onPressChanged = { pressed ->
                    if (pressed) input.jumpEdge = true
                    input.jetHeld = pressed
                }
            )

            // Crouch / Prone
            TapActionButton(
                icon = Icons.Default.ArrowDownward,
                desc = "Accroupi",
                sizeDp = (54 * btnScale),
                modifier = Modifier.align(Alignment.BottomEnd).offset(x = (-168 * btnScale).dp, y = (-4).dp).testTag("hud_crouch_button")
            ) { input.crouchEdge = true }

            // Scope Zoom & Breath Hold if in Scope
            if (hud.isScope) {
                TapActionButton(
                    icon = Icons.Default.ZoomIn,
                    desc = "Zoom",
                    sizeDp = 48f,
                    modifier = Modifier.align(Alignment.TopStart).testTag("hud_scope_zoom_button")
                ) { input.zoomEdge = true }
                if (hud.canBreathHold) {
                    HoldActionButton(
                        icon = Icons.Default.Air,
                        desc = "Souffle",
                        sizeDp = 48f,
                        bg = AreneColors.CyanAccent.copy(alpha = 0.7f),
                        modifier = Modifier.align(Alignment.TopStart).offset(x = 56.dp).testTag("hud_scope_breath_button"),
                        onPressChanged = { input.breathHeld = it }
                    )
                }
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
            .padding(horizontal = 10.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            fontFamily = BarlowDisplayFont,
            fontWeight = FontWeight.Black,
            fontStyle = FontStyle.Italic,
            fontSize = 13.sp,
            color = Color.White
        )
    }
}

@Composable
private fun BarMeter(value: Float, maxVal: Float, brush: Brush) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(16.dp)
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
            fontSize = 12.sp,
            color = Color.White,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 10.dp)
        )
    }
}

@Composable
private fun MinimapCanvas(hud: HudUiState) {
    Canvas(
        modifier = Modifier
            .size(100.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xAA0C1320))
            .border(2.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
    ) {
        val spanX = (hud.mapMaxX - hud.mapMinX).coerceAtLeast(20f)
        val spanZ = (hud.mapMaxZ - hud.mapMinZ).coerceAtLeast(20f)
        fun toMap(x: Float, z: Float): Offset = Offset(
            ((x - hud.mapMinX) / spanX) * size.width,
            ((z - hud.mapMinZ) / spanZ) * size.height
        )
        if (hud.zoneActive) {
            val zc = toMap(hud.zoneX, hud.zoneZ)
            val zr = (hud.zoneR / spanX) * size.width
            drawCircle(Color(0xFF4AA8FF).copy(alpha = 0.65f), radius = zr, center = zc, style = Stroke(2.dp.toPx()))
        }
        for (dot in hud.minimapDots) {
            val pt = toMap(dot.x, dot.z)
            drawCircle(Color(dot.colorHex), radius = if (dot.isFlag) 4.dp.toPx() else if (dot.isChest) 2.2.dp.toPx() else 3.2.dp.toPx(), center = pt)
        }
        // Player arrow
        val pPt = toMap(hud.playerX, hud.playerZ)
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
}

@Composable
private fun TapActionButton(
    icon: ImageVector,
    desc: String,
    sizeDp: Float,
    bg: Color = AreneColors.DeepViolet.copy(alpha = 0.72f),
    modifier: Modifier = Modifier,
    onTap: () -> Unit
) {
    Box(
        modifier = modifier
            .size(sizeDp.dp.coerceAtLeast(48.dp))
            .clip(CircleShape)
            .background(bg)
            .border(2.dp, Color.White.copy(alpha = 0.5f), CircleShape)
            .clickable(onClick = onTap),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = desc, tint = Color.White, modifier = Modifier.size((sizeDp * 0.45f).dp))
    }
}

@Composable
private fun HoldActionButton(
    icon: ImageVector,
    desc: String,
    sizeDp: Float,
    bg: Color,
    modifier: Modifier = Modifier,
    onPressChanged: (Boolean) -> Unit
) {
    Box(
        modifier = modifier
            .size(sizeDp.dp.coerceAtLeast(48.dp))
            .clip(CircleShape)
            .background(bg)
            .border(2.dp, Color.White.copy(alpha = 0.6f), CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    onPressChanged(true)
                    while (true) {
                        val ev = awaitPointerEvent()
                        if (ev.changes.none { it.pressed }) {
                            onPressChanged(false)
                            break
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = desc, tint = Color.White, modifier = Modifier.size((sizeDp * 0.45f).dp))
    }
}
