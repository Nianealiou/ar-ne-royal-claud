package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Lock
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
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
        val rightPaneWidth = minOf(320.dp, (maxWidth * 0.42f).coerceAtLeast(210.dp))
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
            CharacterCustomizerContent(
                profile = profile,
                loadout = loadout,
                selectedCustTab = selectedCustTab,
                selectedWeaponCat = selectedWeaponCat,
                selectedPart = selectedPart,
                onSelectPart = { selectedPart = it },
                onSelectWeaponCat = onSelectWeaponCat,
                onUpdateLoadout = onUpdateLoadout,
                onRandomize = onRandomize,
                onReset = onReset
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WeaponDetailDialog(
    weapon: WeaponStat,
    profileLevel: Int,
    onDismiss: () -> Unit
) {
    val unlocked = GameCatalog.isWeaponUnlocked(weapon.id, profileLevel)
    val reqLv = GameCatalog.weaponUnlockLevel(weapon.id)
    val rarityLabel = when {
        weapon.dmg < 20f -> "Standard"
        weapon.dmg < 30f -> "Peu commun"
        weapon.dmg < 50f -> "Rare"
        weapon.dmg < 90f -> "Épique"
        else -> "Légendaire"
    }
    val sight = GameCatalog.sightConfig(weapon.id)
    val (desc, tip) = GameCatalog.weaponInfo(weapon)
    val rangeOrSpecial = when {
        weapon.isMelee -> "Corps à corps · ${weapon.reach} m"
        weapon.isRocket || weapon.isFlare -> "Zone ${weapon.blastRadius} m · Projectile"
        weapon.isFlame -> "Portée flamme 18 m"
        weapon.isSniper -> "Lunette ×${sight.zooms.joinToString(" / ×") { it.toInt().toString() }}"
        weapon.isEnergy -> "Énergie · Visée ${sight.type}"
        weapon.pellets > 1 -> "${weapon.pellets} plombs · Courte portée"
        else -> "Portée 150 m · Zoom ×${sight.zooms.firstOrNull() ?: 1.25f}"
    }
    val dmgLabel = if (weapon.pellets > 1) "${weapon.dmg.toInt()} ×${weapon.pellets}" else "${weapon.dmg.toInt()}"
    val cadenceLabel = if (weapon.isMelee) "${"%.2f".format(weapon.rate)}s / coup"
    else "${"%.2f".format(weapon.rate)}s · ${if (weapon.auto) "Auto" else "Semi-auto"}"
    val magLabel = if (weapon.isMelee) "Illimité" else "${weapon.mag} / ${weapon.mag * (weapon.mags - 1).coerceAtLeast(1)}"
    val reloadLabel = if (weapon.isMelee) "Aucun" else "${"%.2f".format(weapon.reload)} s"
    val accent = Color(weapon.rarityColorHex)

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(AreneColors.DeepViolet)
                .border(2.dp, accent, RoundedCornerShape(14.dp))
                .padding(14.dp)
                .verticalScroll(rememberScrollState())
                .testTag("weapon_detail_dialog"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = weapon.name,
                        fontFamily = BarlowDisplayFont,
                        fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic,
                        fontSize = 20.sp,
                        color = accent
                    )
                    Text(
                        text = "${weapon.cat} · $rarityLabel",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = AreneColors.CyanAccent
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (unlocked) Color(0x332EEA6C) else Color(0x33FFB74D))
                        .border(1.dp, if (unlocked) Color(0xFF2EEA6C) else Color(0xFFFFB74D), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (unlocked) "Débloquée" else "Niv. $reqLv requis",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                        color = if (unlocked) Color(0xFF9EFFBE) else Color(0xFFFFD89B)
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                WeaponStatPill("Dégâts", dmgLabel)
                WeaponStatPill("Cadence", cadenceLabel)
                WeaponStatPill("Chargeur", magLabel)
                WeaponStatPill("Rechargement", reloadLabel)
                WeaponStatPill("Spécial", rangeOrSpecial)
                if (!weapon.isMelee && !weapon.isRocket && !weapon.isFlare) {
                    WeaponStatPill("Headshot", "×2 (mortel)")
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(AreneColors.CardViolet.copy(alpha = 0.85f))
                    .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(text = desc, fontSize = 12.sp, color = Color.White)
                Text(text = "Astuce : $tip", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = AreneColors.GoldYellow)
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss, modifier = Modifier.testTag("weapon_detail_close")) {
                    Text("FERMER", color = AreneColors.CyanAccent, fontWeight = FontWeight.Black)
                }
            }
        }
    }
}

@Composable
private fun WeaponStatPill(label: String, value: String) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(AreneColors.CardViolet.copy(alpha = 0.8f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
            .padding(horizontal = 9.dp, vertical = 5.dp)
    ) {
        Text(text = label, fontSize = 9.sp, color = AreneColors.CyanAccent, fontWeight = FontWeight.Bold)
        Text(text = value, fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Black)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CharacterCustomizerContent(
    profile: ProfileState,
    loadout: LoadoutConfig,
    selectedCustTab: Int,
    selectedWeaponCat: String,
    selectedPart: String,
    onSelectPart: (String) -> Unit,
    onSelectWeaponCat: (String) -> Unit,
    onUpdateLoadout: ((LoadoutConfig) -> LoadoutConfig) -> Unit,
    onRandomize: () -> Unit,
    onReset: () -> Unit,
    tagPrefix: String = ""
) {
    var inspectedWeapon by remember { mutableStateOf<WeaponStat?>(null) }
    var targetGunSlot by remember { mutableIntStateOf(1) }

    inspectedWeapon?.let { w ->
        WeaponDetailDialog(weapon = w, profileLevel = profile.level) {
            inspectedWeapon = null
        }
    }

    val lvStats = GameCatalog.levelStats(profile.level)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(AreneColors.CardViolet.copy(alpha = 0.72f))
            .border(1.dp, AreneColors.GoldYellow.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp)
    ) {
        val hpPct = (lvStats.maxHp - 100f).roundToInt()
        val dmgPct = ((lvStats.damageMult - 1f) * 100f).roundToInt()
        val spdPct = ((lvStats.sprintSpeed / 7.6f - 1f) * 100f).roundToInt()
        val staPct = ((lvStats.maxStamina - 1f) * 100f).roundToInt()
        Text(
            text = "Niv. ${profile.level} · PV ${lvStats.maxHp.roundToInt()} (+$hpPct) · Dégâts +$dmgPct% · Vitesse +$spdPct% · Endur. +$staPct%",
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = AreneColors.GoldYellow
        )
    }
    when (selectedCustTab) {
        0 -> {
            SectionLabel("Modèle du personnage")
            FlowOptionRow {
                GameCatalog.CHAR_MODELS.forEach { cm ->
                    SlantedOptionButton(
                        text = cm.name,
                        selected = loadout.charIndex == cm.id,
                        tag = "${tagPrefix}char_model_${cm.id}"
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
                    SlantedOptionButton(text = lbl, selected = selectedPart == key, tag = "${tagPrefix}part_$key") {
                        onSelectPart(key)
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
                SlantedOptionButton("Aléatoire", false, "${tagPrefix}look_random_button") { onRandomize() }
                SlantedOptionButton("Réinitialiser", false, "${tagPrefix}look_reset_button") { onReset() }
            }
        }
        1 -> {
            val isMeleeCat = selectedWeaponCat == "Couteau"
            if (!isMeleeCat) {
                SectionLabel("Emplacement ciblé (Armes perso)")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    (1..4).forEach { slIdx ->
                        val slW = GameCatalog.WEAPON_STATS.getOrNull(loadout.weaponForSlot(slIdx))?.name?.take(8) ?: "Vide"
                        SlantedOptionButton(
                            text = "Slot ${slIdx + 1}: $slW",
                            selected = targetGunSlot == slIdx,
                            tag = "${tagPrefix}target_slot_$slIdx"
                        ) {
                            targetGunSlot = slIdx
                        }
                    }
                }
            }

            SectionLabel("Catégorie (Niv. ${profile.level}) · Appui long = Infos")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                GameCatalog.CATEGORIES.forEach { cat ->
                    SlantedOptionButton(
                        text = cat,
                        selected = selectedWeaponCat == cat,
                        tag = "${tagPrefix}wcat_$cat"
                    ) {
                        onSelectWeaponCat(cat)
                    }
                }
            }

            val activeSlotIdx = if (isMeleeCat) 0 else targetGunSlot
            val activeSlotWeaponId = loadout.weaponForSlot(activeSlotIdx)
            SectionLabel(if (isMeleeCat) "Arme corps à corps (Slot 1)" else "Arme pour Slot ${targetGunSlot + 1}")
            val weaponsInCat = GameCatalog.WEAPON_STATS.filter { it.cat == selectedWeaponCat }
            FlowOptionRow {
                SlantedOptionButton(
                    text = "Vide (Déséquipée)",
                    selected = activeSlotWeaponId < 0,
                    tag = if (isMeleeCat) "${tagPrefix}weapon_unequip_melee" else "${tagPrefix}weapon_unequip_slot_$targetGunSlot"
                ) {
                    onUpdateLoadout { ld ->
                        when {
                            isMeleeCat -> ld.copy(meleeWeapon = -1)
                            targetGunSlot == 1 -> ld.copy(startWeapon = -1, dualPistol = false)
                            else -> {
                                val nextExtra = ld.extraWeapons.toMutableList()
                                while (nextExtra.size < 3) nextExtra.add(-1)
                                nextExtra[targetGunSlot - 2] = -1
                                ld.copy(extraWeapons = nextExtra)
                            }
                        }
                    }
                }
                weaponsInCat.forEach { w ->
                    val unlocked = GameCatalog.isWeaponUnlocked(w.id, profile.level)
                    val reqLv = GameCatalog.weaponUnlockLevel(w.id)
                    val on = activeSlotWeaponId == w.id
                    Column(
                        modifier = Modifier
                            .widthIn(min = 96.dp, max = 124.dp)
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
                            .combinedClickable(
                                onClick = {
                                    if (unlocked) {
                                        onUpdateLoadout { ld ->
                                            when {
                                                w.isMelee -> ld.copy(meleeWeapon = w.id)
                                                targetGunSlot == 1 -> ld.copy(
                                                    startWeapon = w.id,
                                                    dualPistol = ld.dualPistol && w.cat == "Pistolet"
                                                )
                                                else -> {
                                                    val nextExtra = ld.extraWeapons.toMutableList()
                                                    while (nextExtra.size < 3) nextExtra.add(-1)
                                                    nextExtra[targetGunSlot - 2] = w.id
                                                    ld.copy(extraWeapons = nextExtra)
                                                }
                                            }
                                        }
                                    } else {
                                        inspectedWeapon = w
                                    }
                                },
                                onLongClick = { inspectedWeapon = w }
                            )
                            .padding(8.dp)
                            .testTag("${tagPrefix}weapon_card_${w.id}")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = w.name,
                                fontFamily = BarlowDisplayFont,
                                fontWeight = FontWeight.Black,
                                fontStyle = FontStyle.Italic,
                                fontSize = 12.sp,
                                color = if (on) Color(0xFF1A0B4A) else if (unlocked) Color.White else Color.White.copy(alpha = 0.55f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (!unlocked) {
                                Icon(Icons.Default.Lock, contentDescription = "Verrouillé", tint = AreneColors.GoldYellow, modifier = Modifier.size(12.dp))
                            }
                        }
                        Text(
                            text = if (unlocked) {
                                "DMG ${w.dmg.toInt()} · ${if (w.isMelee) "CAC" else "${w.mag}"}"
                            } else {
                                "Niv. $reqLv · DMG ${w.dmg.toInt()}"
                            },
                            fontSize = 10.sp,
                            color = if (on) Color(0xFF1A0B4A) else if (unlocked) AreneColors.CyanAccent else Color(0xFFFFB74D)
                        )
                    }
                }
            }

            val curW = GameCatalog.WEAPON_STATS.getOrNull(loadout.startWeapon)
            if (curW?.cat == "Pistolet") {
                SectionLabel("Double pistolet (Slot 2)")
                FlowOptionRow {
                    SlantedOptionButton("Simple", !loadout.dualPistol, "${tagPrefix}dual_off") {
                        onUpdateLoadout { it.copy(dualPistol = false) }
                    }
                    SlantedOptionButton("Double", loadout.dualPistol, "${tagPrefix}dual_on") {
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
                            tag = "${tagPrefix}nade_remove_$idx"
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
                        tag = "${tagPrefix}nade_add_${g.id}"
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
                SlantedOptionButton("1re personne (FPS)", !loadout.thirdPerson, "${tagPrefix}cam_fps") {
                    onUpdateLoadout { it.copy(thirdPerson = false) }
                }
                SlantedOptionButton("3e personne (TPS)", loadout.thirdPerson, "${tagPrefix}cam_tps") {
                    onUpdateLoadout { it.copy(thirdPerson = true) }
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
    var showHudEditor by remember { mutableStateOf(false) }
    BackHandler {
        if (showHudEditor) showHudEditor = false else onBack()
    }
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
                        valueRange = 0.2f..2.5f,
                        modifier = Modifier.testTag("settings_cam_sens_slider")
                    )
                    SectionLabel("Sensibilité en visée / zoom : ${(settings.aimSens * 100).roundToInt()}%")
                    Slider(
                        value = settings.aimSens,
                        onValueChange = { v -> onUpdateSettings { it.copy(aimSens = v) } },
                        valueRange = 0.15f..1.5f,
                        modifier = Modifier.testTag("settings_aim_sens_slider")
                    )
                    SectionLabel("2e bouton de tir (gauche)")
                    FlowOptionRow {
                        SlantedOptionButton("Activé", settings.leftFireEnabled, "ctl_lfire_on") {
                            onUpdateSettings { it.copy(leftFireEnabled = true) }
                        }
                        SlantedOptionButton("Désactivé", !settings.leftFireEnabled, "ctl_lfire_off") {
                            onUpdateSettings { it.copy(leftFireEnabled = false) }
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Button(
                        onClick = { showHudEditor = true },
                        shape = SlantedButtonShape(0.06f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AreneColors.CyanAccent,
                            contentColor = Color(0xFF0A1633)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("settings_hud_layout_button")
                    ) {
                        Text(
                            text = "Disposition des touches",
                            fontFamily = BarlowDisplayFont,
                            fontWeight = FontWeight.Black,
                            fontStyle = FontStyle.Italic,
                            fontSize = 14.sp
                        )
                    }
                    Spacer(Modifier.height(2.dp))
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

        if (showHudEditor) {
            HudLayoutEditorOverlay(
                settings = settings,
                onSave = { newLayout ->
                    onUpdateSettings { it.copy(hudLayout = newLayout) }
                    showHudEditor = false
                },
                onCancel = { showHudEditor = false }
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
    val targetLabel = updateInfo.targetLabel()
    val (statusIcon, statusColor, statusLabel) = when (updateInfo.status) {
        UpdateCheckStatus.CHECKING -> Triple(Icons.Default.Refresh, AreneColors.CyanAccent, "Vérification des mises à jour…")
        UpdateCheckStatus.UPDATE_AVAILABLE -> Triple(Icons.Default.SystemUpdate, AreneColors.GoldYellow, "Nouvelle version ($targetLabel) disponible")
        UpdateCheckStatus.UP_TO_DATE -> Triple(Icons.Default.CheckCircle, Color(0xFF2EEA6C), "Vous êtes à jour (v$localVer)")
        UpdateCheckStatus.OFFLINE -> Triple(Icons.Default.CloudOff, Color(0xFFFFB74D), "Hors ligne (v$localVer)")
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
                updateInfo.error != null -> "Réessayer l'installation ($targetLabel)"
                else -> "Installer la dernière version ($targetLabel)"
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
