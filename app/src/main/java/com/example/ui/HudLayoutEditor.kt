package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.HudElementId
import com.example.data.HudSlotPos
import com.example.data.SettingsState
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Shared normalized-offset helper so gameplay HUD and HUD Layout Editor
 * align pixel-for-pixel across phones, foldables, and tablets.
 */
fun hudIntOffset(
    layout: Map<String, HudSlotPos>,
    id: HudElementId,
    containerW: Float,
    containerH: Float
): IntOffset {
    val pos = layout[id.name] ?: return IntOffset.Zero
    return IntOffset(
        (pos.dx * containerW).roundToInt(),
        (pos.dy * containerH).roundToInt()
    )
}

@Composable
fun HudLayoutEditorOverlay(
    settings: SettingsState,
    onSave: (Map<String, HudSlotPos>) -> Unit,
    onCancel: () -> Unit
) {
    BackHandler { onCancel() }

    var draft by remember(settings.hudLayout) {
        mutableStateOf(settings.hudLayout.toMap())
    }
    var selectedId by remember { mutableStateOf<HudElementId?>(null) }
    var containerSize by remember { mutableStateOf(IntSize(1280, 720)) }
    val density = LocalDensity.current.density.coerceAtLeast(1f)

    fun shift(id: HudElementId, deltaPx: Offset) {
        val w = containerSize.width.coerceAtLeast(1).toFloat()
        val h = containerSize.height.coerceAtLeast(1).toFloat()
        val cur = draft[id.name] ?: HudSlotPos()
        val nx = (cur.dx + deltaPx.x / w).coerceIn(-0.88f, 0.88f)
        val ny = (cur.dy + deltaPx.y / h).coerceIn(-0.82f, 0.82f)
        draft = draft.toMutableMap().apply { put(id.name, HudSlotPos(nx, ny)) }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xB8090618))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .onSizeChanged { containerSize = it }
            .testTag("hud_editor_screen")
    ) {
        val wPx = maxWidth.value * density
        val hPx = maxHeight.value * density
        val compactH = maxHeight < 420.dp
        val maxBtnHeight = (maxHeight - 155.dp).coerceAtLeast(165.dp)
        val maxRightWidth = ((maxWidth - 240.dp) * 0.48f).coerceAtLeast(172.dp)
        val btnScale = minOf(
            settings.btnScale,
            maxBtnHeight / 210.dp,
            maxRightWidth / 214.dp
        ).coerceIn(0.60f, 1.30f)
        val btnAlpha = settings.btnOpacity.coerceIn(0.35f, 1.0f)

        val centerWidth = minOf(252.dp, (maxWidth - 360.dp).coerceAtLeast(192.dp))
        val slotWidth = ((centerWidth - 20.dp) / 5f).coerceIn(34.dp, 46.dp)
        val minimapSize = if (compactH) 80.dp else 98.dp
        val joySize = if (compactH) 82.dp else 96.dp

        val fireSz = max(58f, 84f * btnScale)
        val mdSz = max(48f, 54f * btnScale)
        val smSz = max(48f, 50f * btnScale)
        val leftFireSz = if (compactH) max(54f, 62f * btnScale) else max(54f, 68f * btnScale)
        val gap = 10f
        val col1X = -(fireSz + gap)
        val col2X = col1X - (mdSz + gap)
        val row1Y = -(fireSz + gap)
        val row2Y = row1Y - (smSz + gap)

        // Subtle alignment grid backdrop
        Canvas(modifier = Modifier.fillMaxSize()) {
            val step = 48.dp.toPx()
            val gridCol = AreneColors.CyanAccent.copy(alpha = 0.08f)
            var x = 0f
            while (x < size.width) {
                drawLine(gridCol, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                x += step
            }
            var y = 0f
            while (y < size.height) {
                drawLine(gridCol, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                y += step
            }
            drawLine(AreneColors.GoldYellow.copy(alpha = 0.18f), Offset(size.width * 0.5f, 0f), Offset(size.width * 0.5f, size.height), strokeWidth = 1.5f)
            drawLine(AreneColors.GoldYellow.copy(alpha = 0.18f), Offset(0f, size.height * 0.5f), Offset(size.width, size.height * 0.5f), strokeWidth = 1.5f)
        }

        // Fixed Joystick Reference Hint
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 24.dp, bottom = if (compactH) 22.dp else 32.dp)
                .size(joySize)
                .border(2.dp, Color.White.copy(alpha = 0.22f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text("JOY", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = 0.4f))
        }

        // 1. Minimap
        DraggableEditorBox(
            id = HudElementId.MINIMAP,
            selected = selectedId == HudElementId.MINIMAP,
            modifier = Modifier
                .align(Alignment.TopStart)
                .safeDrawingPadding()
                .padding(start = 10.dp, top = 6.dp)
                .offset { hudIntOffset(draft, HudElementId.MINIMAP, wPx, hPx) },
            onSelect = { selectedId = it },
            onDrag = { shift(HudElementId.MINIMAP, it) }
        ) {
            Box(
                modifier = Modifier
                    .size(minimapSize)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xCC0C1320))
                    .border(2.dp, if (selectedId == HudElementId.MINIMAP) AreneColors.GoldYellow else AreneColors.CyanAccent, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text("MINI-\nCARTE", textAlign = TextAlign.Center, fontSize = 10.sp, fontWeight = FontWeight.Black, color = Color.White)
            }
        }

        // 2. Inventory & Bars Cluster
        DraggableEditorBox(
            id = HudElementId.INVENTORY,
            selected = selectedId == HudElementId.INVENTORY,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 8.dp)
                .offset { hudIntOffset(draft, HudElementId.INVENTORY, wPx, hPx) },
            onSelect = { selectedId = it },
            onDrag = { shift(HudElementId.INVENTORY, it) }
        ) {
            Column(
                modifier = Modifier
                    .width(centerWidth)
                    .clip(RoundedCornerShape(8.dp))
                    .background(AreneColors.DeepViolet.copy(alpha = 0.72f))
                    .border(1.5.dp, if (selectedId == HudElementId.INVENTORY) AreneColors.GoldYellow else AreneColors.CyanAccent.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                    .padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text("INVENTAIRE & SANTÉ", fontSize = 9.sp, fontWeight = FontWeight.Black, color = AreneColors.GoldYellow)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    repeat(5) { idx ->
                        Box(
                            modifier = Modifier
                                .width(slotWidth)
                                .height(if (compactH) 26.dp else 30.dp)
                                .background(Color(0x88140A34))
                                .border(1.dp, if (idx == 1) AreneColors.GoldYellow else Color.White.copy(alpha = 0.4f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("${idx + 1}", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        }
                    }
                }
                Box(modifier = Modifier.fillMaxWidth().height(8.dp).background(AreneColors.ShieldBlue.copy(alpha = 0.8f)))
                Box(modifier = Modifier.fillMaxWidth().height(8.dp).background(AreneColors.HealthGreen.copy(alpha = 0.85f)))
            }
        }

        // 3. Parachute / Cargo Jump Button
        DraggableEditorBox(
            id = HudElementId.PARACHUTE,
            selected = selectedId == HudElementId.PARACHUTE,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = if (compactH) 120.dp else 138.dp)
                .offset { hudIntOffset(draft, HudElementId.PARACHUTE, wPx, hPx) },
            onSelect = { selectedId = it },
            onDrag = { shift(HudElementId.PARACHUTE, it) }
        ) {
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(SlantedButtonShape(0.10f))
                    .background(AreneColors.CyanAccent.copy(alpha = 0.85f))
                    .border(2.dp, if (selectedId == HudElementId.PARACHUTE) AreneColors.GoldYellow else Color.White, SlantedButtonShape(0.10f))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Image(painterResource(R.drawable.ic_hud_parachute), contentDescription = "Parachute", modifier = Modifier.size(18.dp))
                Text("PARACHUTE", fontFamily = BarlowDisplayFont, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, fontSize = 12.sp, color = AreneColors.DeepViolet)
            }
        }

        // 4. Dodge (Left Side)
        DraggableEditorCircle(
            id = HudElementId.DODGE,
            drawableRes = R.drawable.ic_hud_dodge,
            label = "ESQUIVE",
            sizeDp = 54f,
            bg = AreneColors.DeepViolet.copy(alpha = 0.86f),
            alpha = btnAlpha,
            selected = selectedId == HudElementId.DODGE,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 20.dp, bottom = if (compactH) 110.dp else 134.dp)
                .offset { hudIntOffset(draft, HudElementId.DODGE, wPx, hPx) },
            onSelect = { selectedId = it },
            onDrag = { shift(HudElementId.DODGE, it) }
        )

        // 5. Left Fire Button (above Dodge on tall screens, between Joystick & Inventory on compact phones)
        DraggableEditorCircle(
            id = HudElementId.FIRE_LEFT,
            drawableRes = R.drawable.ic_hud_fire,
            label = if (settings.leftFireEnabled) "TIR G." else "TIR G. (OFF)",
            sizeDp = leftFireSz,
            bg = if (settings.leftFireEnabled) AreneColors.MagentaHot.copy(alpha = 0.88f) else Color(0x66402840),
            alpha = if (settings.leftFireEnabled) btnAlpha else 0.48f,
            selected = selectedId == HudElementId.FIRE_LEFT,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(
                    start = if (compactH) 116.dp else 20.dp,
                    bottom = if (compactH) 22.dp else 216.dp
                )
                .offset { hudIntOffset(draft, HudElementId.FIRE_LEFT, wPx, hPx) },
            onSelect = { selectedId = it },
            onDrag = { shift(HudElementId.FIRE_LEFT, it) }
        )

        // 6..13 Right Action Cluster (each individually draggable!)
        val rightPadEnd = 18.dp
        val rightPadBot = 16.dp

        DraggableEditorCircle(
            id = HudElementId.FIRE_RIGHT,
            drawableRes = R.drawable.ic_hud_fire,
            label = "TIR D.",
            sizeDp = fireSz,
            bg = AreneColors.MagentaHot.copy(alpha = 0.88f),
            alpha = btnAlpha,
            selected = selectedId == HudElementId.FIRE_RIGHT,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = rightPadEnd, bottom = rightPadBot)
                .offset { hudIntOffset(draft, HudElementId.FIRE_RIGHT, wPx, hPx) },
            onSelect = { selectedId = it },
            onDrag = { shift(HudElementId.FIRE_RIGHT, it) }
        )

        DraggableEditorCircle(
            id = HudElementId.GRENADE,
            drawableRes = R.drawable.ic_hud_grenade,
            label = "GREN.",
            sizeDp = mdSz,
            bg = AreneColors.DeepViolet.copy(alpha = 0.84f),
            alpha = btnAlpha,
            selected = selectedId == HudElementId.GRENADE,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = rightPadEnd, bottom = rightPadBot)
                .offset(x = col1X.dp, y = (-2).dp)
                .offset { hudIntOffset(draft, HudElementId.GRENADE, wPx, hPx) },
            onSelect = { selectedId = it },
            onDrag = { shift(HudElementId.GRENADE, it) }
        )

        DraggableEditorCircle(
            id = HudElementId.SWAP,
            drawableRes = R.drawable.ic_hud_swap,
            label = "ARME",
            sizeDp = smSz,
            bg = AreneColors.DeepViolet.copy(alpha = 0.78f),
            alpha = btnAlpha,
            selected = selectedId == HudElementId.SWAP,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = rightPadEnd, bottom = rightPadBot)
                .offset(x = (-((fireSz - smSz) * 0.5f)).dp, y = row1Y.dp)
                .offset { hudIntOffset(draft, HudElementId.SWAP, wPx, hPx) },
            onSelect = { selectedId = it },
            onDrag = { shift(HudElementId.SWAP, it) }
        )

        DraggableEditorCircle(
            id = HudElementId.RELOAD,
            drawableRes = R.drawable.ic_hud_reload,
            label = "RECH.",
            sizeDp = smSz,
            bg = AreneColors.DeepViolet.copy(alpha = 0.78f),
            alpha = btnAlpha,
            selected = selectedId == HudElementId.RELOAD,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = rightPadEnd, bottom = rightPadBot)
                .offset(x = (-((fireSz - smSz) * 0.5f)).dp, y = row2Y.dp)
                .offset { hudIntOffset(draft, HudElementId.RELOAD, wPx, hPx) },
            onSelect = { selectedId = it },
            onDrag = { shift(HudElementId.RELOAD, it) }
        )

        DraggableEditorCircle(
            id = HudElementId.AIM,
            drawableRes = R.drawable.ic_hud_aim,
            label = "VISÉE",
            sizeDp = smSz,
            bg = AreneColors.CardViolet.copy(alpha = 0.88f),
            alpha = btnAlpha,
            selected = selectedId == HudElementId.AIM,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = rightPadEnd, bottom = rightPadBot)
                .offset(x = col1X.dp, y = row1Y.dp)
                .offset { hudIntOffset(draft, HudElementId.AIM, wPx, hPx) },
            onSelect = { selectedId = it },
            onDrag = { shift(HudElementId.AIM, it) }
        )

        DraggableEditorCircle(
            id = HudElementId.SPRINT,
            drawableRes = R.drawable.ic_hud_sprint,
            label = "SPRINT",
            sizeDp = smSz,
            bg = Color(0xCC247EAE),
            alpha = btnAlpha,
            selected = selectedId == HudElementId.SPRINT,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = rightPadEnd, bottom = rightPadBot)
                .offset(x = col1X.dp, y = row2Y.dp)
                .offset { hudIntOffset(draft, HudElementId.SPRINT, wPx, hPx) },
            onSelect = { selectedId = it },
            onDrag = { shift(HudElementId.SPRINT, it) }
        )

        DraggableEditorCircle(
            id = HudElementId.JUMP,
            drawableRes = R.drawable.ic_hud_jump,
            label = "SAUT",
            sizeDp = mdSz,
            bg = AreneColors.DeepViolet.copy(alpha = 0.84f),
            alpha = btnAlpha,
            selected = selectedId == HudElementId.JUMP,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = rightPadEnd, bottom = rightPadBot)
                .offset(x = col2X.dp, y = (-(smSz + gap + 2f)).dp)
                .offset { hudIntOffset(draft, HudElementId.JUMP, wPx, hPx) },
            onSelect = { selectedId = it },
            onDrag = { shift(HudElementId.JUMP, it) }
        )

        DraggableEditorCircle(
            id = HudElementId.CROUCH,
            drawableRes = R.drawable.ic_hud_crouch,
            label = "ACCRO.",
            sizeDp = smSz,
            bg = AreneColors.DeepViolet.copy(alpha = 0.78f),
            alpha = btnAlpha,
            selected = selectedId == HudElementId.CROUCH,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = rightPadEnd, bottom = rightPadBot)
                .offset(x = col2X.dp, y = (-2).dp)
                .offset { hudIntOffset(draft, HudElementId.CROUCH, wPx, hPx) },
            onSelect = { selectedId = it },
            onDrag = { shift(HudElementId.CROUCH, it) }
        )

        // Top-Center Floating Toolbar (always reachable above all controls)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .safeDrawingPadding()
                .padding(top = 8.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(AreneColors.DeepViolet.copy(alpha = 0.94f))
                .border(1.5.dp, AreneColors.CyanAccent.copy(alpha = 0.75f), RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = selectedId?.let { "Déplacer : ${it.label}" } ?: "Glissez les boutons pour personnaliser",
                fontFamily = BarlowDisplayFont,
                fontWeight = FontWeight.Black,
                fontStyle = FontStyle.Italic,
                fontSize = 13.sp,
                color = AreneColors.GoldYellow
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EditorActionChip(
                    label = "Enregistrer",
                    icon = Icons.Default.Check,
                    bg = Color(0xFF2EEA6C),
                    contentColor = Color(0xFF0A1D12),
                    tag = "hud_editor_save"
                ) { onSave(draft) }
                EditorActionChip(
                    label = "Réinitialiser",
                    icon = Icons.Default.Refresh,
                    bg = AreneColors.CardViolet,
                    contentColor = Color.White,
                    tag = "hud_editor_reset"
                ) {
                    draft = emptyMap()
                    selectedId = null
                }
                EditorActionChip(
                    label = "Annuler",
                    icon = Icons.Default.Close,
                    bg = Color(0xFFD63B4B),
                    contentColor = Color.White,
                    tag = "hud_editor_cancel"
                ) { onCancel() }
            }
        }
    }
}

@Composable
private fun EditorActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    bg: Color,
    contentColor: Color,
    tag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = label, tint = contentColor, modifier = Modifier.size(16.dp))
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Black, color = contentColor)
    }
}

@Composable
private fun DraggableEditorBox(
    id: HudElementId,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onSelect: (HudElementId) -> Unit,
    onDrag: (Offset) -> Unit,
    content: @Composable () -> Unit
) {
    val curOnDrag by rememberUpdatedState(onDrag)
    val curOnSelect by rememberUpdatedState(onSelect)
    Box(
        modifier = modifier
            .pointerInput(id) {
                detectDragGestures(
                    onDragStart = { curOnSelect(id) },
                    onDrag = { chg, drag ->
                        chg.consume()
                        curOnDrag(drag)
                    }
                )
            }
            .testTag("hud_editor_${id.name.lowercase()}")
    ) {
        content()
    }
}

@Composable
private fun DraggableEditorCircle(
    id: HudElementId,
    @DrawableRes drawableRes: Int,
    label: String,
    sizeDp: Float,
    bg: Color,
    alpha: Float,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onSelect: (HudElementId) -> Unit,
    onDrag: (Offset) -> Unit
) {
    val curOnDrag by rememberUpdatedState(onDrag)
    val curOnSelect by rememberUpdatedState(onSelect)
    Box(
        modifier = modifier
            .size(sizeDp.dp.coerceAtLeast(48.dp))
            .alpha(alpha)
            .clip(CircleShape)
            .background(bg)
            .border(
                width = if (selected) 2.5.dp else 1.5.dp,
                color = if (selected) AreneColors.GoldYellow else Color.White.copy(alpha = 0.72f),
                shape = CircleShape
            )
            .pointerInput(id) {
                detectDragGestures(
                    onDragStart = { curOnSelect(id) },
                    onDrag = { chg, drag ->
                        chg.consume()
                        curOnDrag(drag)
                    }
                )
            }
            .testTag("hud_editor_${id.name.lowercase()}"),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(drawableRes),
            contentDescription = label,
            modifier = Modifier.size((sizeDp * 0.46f).dp).alpha(0.85f)
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 3.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color.Black.copy(alpha = 0.72f))
                .padding(horizontal = 3.dp, vertical = 1.dp)
        ) {
            Text(label, fontSize = 7.sp, fontWeight = FontWeight.Black, color = Color.White, maxLines = 1)
        }
    }
}
