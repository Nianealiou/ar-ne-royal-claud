package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.data.*
import kotlin.math.roundToInt

@Composable
fun CustomizerScreen(
    profile: ProfileState,
    loadout: LoadoutConfig,
    selectedCustTab: Int,
    selectedWeaponCat: String,
    onSelectTab: (AppScreen) -> Unit,
    onRenameProfile: (String) -> Unit,
    onSelectCustTab: (Int) -> Unit,
    onSelectWeaponCat: (String) -> Unit,
    onUpdateLoadout: ((LoadoutConfig) -> LoadoutConfig) -> Unit,
    onRandomize: () -> Unit,
    onReset: () -> Unit,
    onOrbitCharacter: (Float) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val avatarColor = Color((loadout.look.top ?: loadout.color) or 0xFF000000.toInt())
    var selectedPart by remember { mutableStateOf("top") }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectDragGestures { change, drag ->
                    change.consume()
                    onOrbitCharacter(drag.x * 0.01f)
                }
            }
    ) {
        val rightPaneWidth = minOf(380.dp, (maxWidth - 156.dp).coerceAtLeast(220.dp))
        LobbyHeader(
            activeScreen = AppScreen.CUSTOMIZER,
            profile = profile,
            avatarColor = avatarColor,
            isPaused = false,
            onSelectTab = onSelectTab,
            onRenameProfile = onRenameProfile
        )

        // Left Sub-tabs (Tenue / Arme / Caméra)
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 12.dp, top = 64.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("Tenue", "Arme", "Caméra").forEachIndexed { idx, label ->
                val on = selectedCustTab == idx
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 112.dp, minHeight = 48.dp)
                        .clip(SlantedButtonShape(0.06f))
                        .background(if (on) AreneColors.GoldYellow else AreneColors.CardViolet.copy(alpha = 0.85f))
                        .clickable { onSelectCustTab(idx) }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("cust_subtab_$idx"),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = label,
                        fontFamily = BarlowDisplayFont,
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic,
                        fontSize = 14.sp,
                        color = if (on) Color(0xFF1A0B4A) else Color.White
                    )
                }
            }
        }

        // Right Pane
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(top = 64.dp, end = 14.dp, bottom = 14.dp)
                .width(rightPaneWidth)
                .fillMaxHeight()
                .background(AreneColors.DeepViolet.copy(alpha = 0.84f), RoundedCornerShape(10.dp))
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (selectedCustTab) {
                0 -> {
                    SectionLabel("Modèle du personnage")
                    FlowOptionRow {
                        GameCatalog.CHAR_MODELS.forEach { cm ->
                            SlantedOptionButton(
                                text = cm.name,
                                selected = loadout.charIndex == cm.id,
                                tag = "char_model_${cm.id}"
                            ) {
                                onUpdateLoadout { it.copy(charIndex = cm.id) }
                            }
                        }
                    }

                    SectionLabel("Partie du corps / équipement")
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
                            SlantedOptionButton(text = lbl, selected = selectedPart == key, tag = "part_$key") {
                                selectedPart = key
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
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(Color(hex or 0xFF000000.toInt()))
                                    .border(if (activeCol == hex) 3.dp else 1.dp, if (activeCol == hex) Color.White else Color.White.copy(alpha = 0.3f), CircleShape)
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

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                        SlantedOptionButton("Aléatoire", false, "look_random_button") { onRandomize() }
                        SlantedOptionButton("Réinitialiser", false, "look_reset_button") { onReset() }
                    }
                }
                1 -> {
                    SectionLabel("Catégorie")
                    FlowOptionRow {
                        GameCatalog.CATEGORIES.forEach { cat ->
                            SlantedOptionButton(
                                text = cat,
                                selected = selectedWeaponCat == cat,
                                tag = "wcat_$cat"
                            ) {
                                onSelectWeaponCat(cat)
                            }
                        }
                    }

                    val isMeleeCat = selectedWeaponCat == "Couteau"
                    SectionLabel(if (isMeleeCat) "Arme corps à corps" else "Arme de départ")
                    val weaponsInCat = GameCatalog.WEAPON_STATS.filter { it.cat == selectedWeaponCat }
                    FlowOptionRow {
                        SlantedOptionButton(
                            text = "Vide (Déséquipée)",
                            selected = if (isMeleeCat) loadout.meleeWeapon < 0 else loadout.startWeapon < 0,
                            tag = if (isMeleeCat) "weapon_unequip_melee" else "weapon_unequip_primary"
                        ) {
                            onUpdateLoadout { ld ->
                                if (isMeleeCat) ld.copy(meleeWeapon = -1)
                                else ld.copy(startWeapon = -1, dualPistol = false)
                            }
                        }
                        weaponsInCat.forEach { w ->
                            val unlocked = GameCatalog.isWeaponUnlocked(w.id, profile.level)
                            val reqLv = GameCatalog.weaponUnlockLevel(w.id)
                            val on = if (w.isMelee) loadout.meleeWeapon == w.id else loadout.startWeapon == w.id
                            Column(
                                modifier = Modifier
                                    .width(114.dp)
                                    .background(
                                        when {
                                            on -> AreneColors.GoldYellow
                                            unlocked -> AreneColors.CardViolet
                                            else -> Color(0x66140A30)
                                        }
                                    )
                                    .border(
                                        width = 2.dp,
                                        color = if (unlocked) Color(w.rarityColorHex) else Color.White.copy(alpha = 0.22f)
                                    )
                                    .clickable(enabled = unlocked) {
                                        onUpdateLoadout { ld ->
                                            if (w.isMelee) ld.copy(meleeWeapon = w.id)
                                            else ld.copy(
                                                startWeapon = w.id,
                                                dualPistol = ld.dualPistol && w.cat == "Pistolet"
                                            )
                                        }
                                    }
                                    .padding(8.dp)
                                    .testTag("weapon_card_${w.id}")
                            ) {
                                Text(
                                    text = w.name,
                                    fontFamily = BarlowDisplayFont,
                                    fontWeight = FontWeight.Black,
                                    fontStyle = FontStyle.Italic,
                                    fontSize = 12.sp,
                                    color = if (on) Color(0xFF1A0B4A) else if (unlocked) Color.White else Color.White.copy(alpha = 0.55f),
                                    maxLines = 2
                                )
                                Text(
                                    text = if (unlocked) {
                                        "DMG ${w.dmg.toInt()} · ${if (w.isMelee) "CAC" else "${w.mag}"}"
                                    } else {
                                        "🔒 Niv. $reqLv · DMG ${w.dmg.toInt()}"
                                    },
                                    fontSize = 10.sp,
                                    color = if (on) Color(0xFF1A0B4A) else if (unlocked) AreneColors.CyanAccent else Color(0xFFFFB74D)
                                )
                            }
                        }
                    }

                    val curW = GameCatalog.WEAPON_STATS.getOrNull(loadout.startWeapon)
                    if (curW?.cat == "Pistolet") {
                        SectionLabel("Double pistolet")
                        FlowOptionRow {
                            SlantedOptionButton("Simple", !loadout.dualPistol, "dual_off") {
                                onUpdateLoadout { it.copy(dualPistol = false) }
                            }
                            SlantedOptionButton("Double", loadout.dualPistol, "dual_on") {
                                onUpdateLoadout { it.copy(dualPistol = true) }
                            }
                        }
                    }

                    SectionLabel("Grenades de départ (${loadout.nades.size}/${GameCatalog.MAX_NADES})")
                    if (loadout.nades.isNotEmpty()) {
                        FlowOptionRow {
                            loadout.nades.forEachIndexed { idx, nId ->
                                val gDef = GameCatalog.GRENADES.getOrElse(nId) { GameCatalog.GRENADES[1] }
                                SlantedOptionButton(
                                    text = "${gDef.name} ✕",
                                    selected = true,
                                    tag = "nade_remove_$idx"
                                ) {
                                    onUpdateLoadout { ld ->
                                        val next = ld.nades.toMutableList()
                                        if (idx in next.indices) next.removeAt(idx)
                                        ld.copy(nades = next)
                                    }
                                }
                            }
                        }
                    } else {
                        Text("Aucune grenade équipée", fontSize = 11.sp, color = Color.White.copy(alpha = 0.65f))
                    }
                    FlowOptionRow {
                        GameCatalog.GRENADES.forEach { g ->
                            val unlocked = GameCatalog.isGrenadeUnlocked(g.id, profile.level)
                            val reqLv = GameCatalog.grenadeUnlockLevel(g.id)
                            val canAdd = unlocked && loadout.nades.size < GameCatalog.MAX_NADES
                            SlantedOptionButton(
                                text = if (unlocked) "+ ${g.name}" else "🔒 ${g.name} (Niv.$reqLv)",
                                selected = false,
                                tag = "nade_add_${g.id}"
                            ) {
                                if (canAdd) {
                                    onUpdateLoadout { ld -> ld.copy(nades = ld.nades + g.id) }
                                }
                            }
                        }
                    }
                }
                else -> {
                    SectionLabel("Vue en partie")
                    FlowOptionRow {
                        SlantedOptionButton("1re personne (FPS)", !loadout.thirdPerson, "cam_fps") {
                            onUpdateLoadout { it.copy(thirdPerson = false) }
                        }
                        SlantedOptionButton("3e personne (TPS)", loadout.thirdPerson, "cam_tps") {
                            onUpdateLoadout { it.copy(thirdPerson = true) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    profile: ProfileState,
    loadout: LoadoutConfig,
    settings: SettingsState,
    selectedSetTab: Int,
    showCreditsDialog: Boolean,
    updateInfo: AppUpdateInfo = AppUpdateInfo(),
    onSelectTab: (AppScreen) -> Unit,
    onRenameProfile: (String) -> Unit,
    onSelectSetTab: (Int) -> Unit,
    onUpdateSettings: ((SettingsState) -> SettingsState) -> Unit,
    onToggleCredits: (Boolean) -> Unit,
    onCheckUpdates: () -> Unit = {},
    onUpdateClick: () -> Unit = {},
    onBack: () -> Unit
) {
    BackHandler { onBack() }
    val localVer = updateInfo.currentVersion.ifBlank { BuildConfig.VERSION_NAME }
    val localBuild = if (updateInfo.currentBuild > 0) updateInfo.currentBuild else BuildConfig.VERSION_CODE

    if (showCreditsDialog) {
        AlertDialog(
            onDismissRequest = { onToggleCredits(false) },
            title = { Text("Crédits — Arène Royale v$localVer", fontFamily = BarlowDisplayFont, fontWeight = FontWeight.Black) },
            text = {
                Text(
                    "• Personnages, animations (UAL 1 & 2), coffre, kits : Quaternius (CC0)\n" +
                        "• Armes : polyy.ai « 3D Low-Poly Guns Pack » (CC0)\n" +
                        "• Cartes : « PvP Battle Maps » par Shuriken Studio\n" +
                        "• Avion cargo : « Cargo Freighter » par Polyfork (CC BY 4.0)\n" +
                        "• Parachute & jetpack : Packs fournis\n" +
                        "• Sons : SpritePilot Sound Effects (CC0), Military Free 40",
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { onToggleCredits(false) }) { Text("Fermer") }
            }
        )
    }

    val avatarColor = Color((loadout.look.top ?: loadout.color) or 0xFF000000.toInt())

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val rightPaneWidth = minOf(380.dp, (maxWidth - 172.dp).coerceAtLeast(220.dp))
        LobbyHeader(
            activeScreen = AppScreen.SETTINGS,
            profile = profile,
            avatarColor = avatarColor,
            isPaused = false,
            onSelectTab = onSelectTab,
            onRenameProfile = onRenameProfile
        )

        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 12.dp, top = 64.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("Graphismes", "Audio", "Commandes").forEachIndexed { idx, label ->
                val on = selectedSetTab == idx
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 128.dp, minHeight = 48.dp)
                        .clip(SlantedButtonShape(0.06f))
                        .background(if (on) AreneColors.GoldYellow else AreneColors.CardViolet.copy(alpha = 0.85f))
                        .clickable { onSelectSetTab(idx) }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("set_subtab_$idx"),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = label,
                        fontFamily = BarlowDisplayFont,
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic,
                        fontSize = 14.sp,
                        color = if (on) Color(0xFF1A0B4A) else Color.White
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(AreneColors.DeepViolet.copy(alpha = 0.85f))
                    .border(1.dp, AreneColors.CyanAccent.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("settings_version_badge")
            ) {
                Text(
                    text = "VERSION",
                    fontFamily = BarlowDisplayFont,
                    fontWeight = FontWeight.Black,
                    fontSize = 10.sp,
                    color = AreneColors.CyanAccent
                )
                Text(
                    text = "v$localVer (build $localBuild)",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(top = 64.dp, end = 14.dp, bottom = 14.dp)
                .width(rightPaneWidth)
                .fillMaxHeight()
                .background(AreneColors.DeepViolet.copy(alpha = 0.84f), RoundedCornerShape(10.dp))
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (selectedSetTab) {
                0 -> {
                    SectionLabel("Résolution")
                    FlowOptionRow {
                        listOf("Basse", "Moyenne", "Haute").forEachIndexed { idx, lbl ->
                            SlantedOptionButton(lbl, settings.quality == idx, "gfx_q_$idx") {
                                onUpdateSettings { it.copy(quality = idx) }
                            }
                        }
                    }
                    SectionLabel("Ombres")
                    FlowOptionRow {
                        SlantedOptionButton("Activées", settings.shadows, "gfx_sh_on") { onUpdateSettings { it.copy(shadows = true) } }
                        SlantedOptionButton("Désactivées", !settings.shadows, "gfx_sh_off") { onUpdateSettings { it.copy(shadows = false) } }
                    }
                    SectionLabel("Distance d'affichage")
                    FlowOptionRow {
                        listOf("Courte", "Normale", "Lointaine").forEachIndexed { idx, lbl ->
                            SlantedOptionButton(lbl, settings.drawDist == idx, "gfx_d_$idx") {
                                onUpdateSettings { it.copy(drawDist = idx) }
                            }
                        }
                    }
                    SectionLabel("Résolution automatique (fluidité)")
                    FlowOptionRow {
                        SlantedOptionButton("Activée", settings.autoDrs, "gfx_drs_on") { onUpdateSettings { it.copy(autoDrs = true) } }
                        SlantedOptionButton("Désactivée", !settings.autoDrs, "gfx_drs_off") { onUpdateSettings { it.copy(autoDrs = false) } }
                    }
                }
                1 -> {
                    SectionLabel("Volume : ${(settings.volume * 100).roundToInt()}%")
                    Slider(
                        value = settings.volume,
                        onValueChange = { v -> onUpdateSettings { it.copy(volume = v) } },
                        valueRange = 0f..1f
                    )
                    SectionLabel("Sons")
                    FlowOptionRow {
                        SlantedOptionButton("Activés", settings.soundOn, "aud_on") { onUpdateSettings { it.copy(soundOn = true) } }
                        SlantedOptionButton("Coupés", !settings.soundOn, "aud_off") { onUpdateSettings { it.copy(soundOn = false) } }
                    }
                    Spacer(Modifier.height(10.dp))
                    SlantedOptionButton("À propos / Crédits", false, "credits_button") {
                        onToggleCredits(true)
                    }
                }
                else -> {
                    SectionLabel("Sensibilité de la caméra : ${(settings.sens * 100).roundToInt()}%")
                    Slider(
                        value = settings.sens,
                        onValueChange = { v -> onUpdateSettings { it.copy(sens = v) } },
                        valueRange = 0.4f..2.0f
                    )
                    SectionLabel("Champ de vision : ${settings.fov.roundToInt()}°")
                    Slider(
                        value = settings.fov,
                        onValueChange = { v -> onUpdateSettings { it.copy(fov = v) } },
                        valueRange = 60f..100f
                    )
                    SectionLabel("Taille des boutons : ${(settings.btnScale * 100).roundToInt()}%")
                    Slider(
                        value = settings.btnScale,
                        onValueChange = { v -> onUpdateSettings { it.copy(btnScale = v) } },
                        valueRange = 0.7f..1.3f
                    )
                    SectionLabel("Opacité des boutons : ${(settings.btnOpacity * 100).roundToInt()}%")
                    Slider(
                        value = settings.btnOpacity,
                        onValueChange = { v -> onUpdateSettings { it.copy(btnOpacity = v) } },
                        valueRange = 0.3f..1.0f
                    )
                    SectionLabel("Aide à la visée")
                    FlowOptionRow {
                        SlantedOptionButton("Activée", settings.aimAssist, "ctl_aa_on") { onUpdateSettings { it.copy(aimAssist = true) } }
                        SlantedOptionButton("Désactivée", !settings.aimAssist, "ctl_aa_off") { onUpdateSettings { it.copy(aimAssist = false) } }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            SettingsVersionUpdateCard(
                localVer = localVer,
                localBuild = localBuild,
                updateInfo = updateInfo,
                onCheckUpdates = onCheckUpdates,
                onUpdateClick = onUpdateClick
            )
        }
    }
}

@Composable
private fun SettingsVersionUpdateCard(
    localVer: String,
    localBuild: Int,
    updateInfo: AppUpdateInfo,
    onCheckUpdates: () -> Unit,
    onUpdateClick: () -> Unit
) {
    val (statusIcon, statusColor, statusLabel) = when (updateInfo.status) {
        UpdateCheckStatus.CHECKING -> Triple(Icons.Default.Refresh, AreneColors.CyanAccent, "Vérification des mises à jour…")
        UpdateCheckStatus.UPDATE_AVAILABLE -> Triple(Icons.Default.SystemUpdate, AreneColors.GoldYellow, "Nouvelle version v${updateInfo.latestVersion} disponible")
        UpdateCheckStatus.UP_TO_DATE -> Triple(Icons.Default.CheckCircle, Color(0xFF2EEA6C), "Vous êtes à jour · v$localVer")
        UpdateCheckStatus.OFFLINE -> Triple(Icons.Default.CloudOff, Color(0xFFFFB74D), "Hors ligne · v$localVer")
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(AreneColors.CardViolet.copy(alpha = 0.78f))
            .border(1.dp, statusColor.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
            .padding(10.dp)
            .testTag("settings_version_card"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        SectionLabel("Version installée : v$localVer (build $localBuild)")
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(statusIcon, contentDescription = null, tint = statusColor, modifier = Modifier.size(16.dp))
            Text(
                text = statusLabel,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = statusColor
            )
        }
        val errMsg = updateInfo.error
        if (!errMsg.isNullOrBlank()) {
            Text(
                text = errMsg,
                fontSize = 11.sp,
                color = Color(0xFFFF8A80)
            )
        }
        if (updateInfo.available) {
            val btnLabel = when {
                updateInfo.downloading -> "Téléchargement ${(updateInfo.downloadProgress * 100).toInt()}%"
                updateInfo.error != null -> "Réessayer MAJ v${updateInfo.latestVersion}"
                else -> "Mettre à jour vers v${updateInfo.latestVersion}"
            }
            Button(
                onClick = onUpdateClick,
                enabled = !updateInfo.downloading,
                shape = SlantedButtonShape(0.05f),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AreneColors.CyanAccent,
                    contentColor = Color(0xFF0A1633)
                ),
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("settings_update_button")
            ) {
                Text(btnLabel, fontFamily = BarlowDisplayFont, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic)
            }
        } else {
            OutlinedButton(
                onClick = onCheckUpdates,
                enabled = updateInfo.status != UpdateCheckStatus.CHECKING,
                shape = SlantedButtonShape(0.05f),
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("settings_check_update_button")
            ) {
                Text(
                    text = if (updateInfo.status == UpdateCheckStatus.CHECKING) "Vérification…" else "Vérifier les mises à jour",
                    fontFamily = BarlowDisplayFont,
                    fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic,
                    color = AreneColors.CyanAccent
                )
            }
        }
    }
}

@Composable
fun SectionLabel(text: String) {
    Text(
        text = text,
        fontFamily = BarlowDisplayFont,
        fontWeight = FontWeight.Black,
        fontStyle = FontStyle.Italic,
        fontSize = 12.sp,
        color = AreneColors.CyanAccent
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FlowOptionRow(content: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        content()
    }
}

@Composable
fun SlantedOptionButton(text: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = 40.dp)
            .clip(SlantedButtonShape(0.05f))
            .background(if (selected) AreneColors.GoldYellow else AreneColors.CardViolet)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 9.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontFamily = BarlowDisplayFont,
            fontWeight = FontWeight.Black,
            fontStyle = FontStyle.Italic,
            fontSize = 13.sp,
            color = if (selected) Color(0xFF1A0B4A) else Color.White
        )
    }
}
