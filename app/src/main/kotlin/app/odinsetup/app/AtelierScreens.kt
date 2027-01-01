package app.odinsetup.app

import app.odinsetup.app.logic.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.odinsetup.booster.ShizukuShell
import app.odinsetup.library.RomCheck

private class Issue(val level: String, val title: String, val text: String, val blocking: Boolean, val buttons: List<Pair<String, () -> Unit>>)

@Composable
private fun Head(text: String) = Text(text, color = Skin.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)

@Composable
private fun Small(text: String, color: Color = Skin.muted) = Text(text, color = color, fontSize = 13.sp, lineHeight = 17.sp)

@Composable
private fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Skin.surface).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
private fun Buttons(content: @Composable () -> Unit) = Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) { content() }

private fun size(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(java.util.Locale.FRANCE, "%.1f Go", bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "${bytes / (1L shl 20)} Mo"
    else -> "${bytes / 1024} Ko"
}

private val biosLabels = mapOf("psx" to "PlayStation 1", "ps2" to "PlayStation 2", "dreamcast" to "Dreamcast", "saturn" to "Saturn", "segacd" to "Sega CD / Mega-CD")

/** Atelier › À régler : chaque souci connu avec son bouton, puis l'état de l'installation. */
@Composable
internal fun AReglerScreen(vm: AppViewModel, ui: AppUi, goto: (Int, Int) -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { vm.atelier.refreshAtelier() }
    val installed = ui.emulators.count { it.installedVersion != null }
    val updates = ui.emulators.count { it.installedVersion != null && vm.apps.appHasUpdate(it) }
    val broken = ui.romChecks.values.count { it is RomCheck.Broken }
    val systems = remember(ui.library) { ui.library.map { it.system }.toSet() }
    val issues = buildList {
        if (ui.shizuku != ShizukuShell.State.READY) add(Issue(
            "BLOQUE TOUT", "Shizuku n'est pas prêt", "L'appli passe par lui pour installer, régler et lancer. Il s'arrête à chaque redémarrage de l'appareil.", true,
            listOf("Autoriser" to { vm.core.requestShizukuPermission() }, "Ouvrir Shizuku" to { vm.core.launchApp(listOf("moe.shizuku.privileged.api")) }),
        ))
        if (ui.noEmulator.isNotEmpty()) add(Issue(
            "BLOQUE ${ui.noEmulator.size} CONSOLE(S)", "Aucun émulateur pour : " + ui.noEmulator.joinToString(), "Tu as des jeux pour ces consoles, mais rien pour les lire. L'installation coche déjà l'émulateur conseillé.", true,
            listOf("Installer" to { goto(4, 2) }),
        ))
        ui.manualSteps.filter { it.done != true && !it.optional }.forEach { st ->
            add(Issue(
                "À FAIRE À LA MAIN", st.title + (st.sub?.let { " ($it)" } ?: ""), st.how, true,
                buildList {
                    st.pkg?.let { p -> add("Ouvrir l'appli" to { vm.core.openApp(p) }) }
                    if (st.action == "tester-coeurs") add("Tester les cœurs" to { vm.firstLaunch.testCores() })
                    if (st.done == null) add("C'est fait" to { vm.firstLaunch.toggleManualStep(st.id) })
                },
            ))
        }
        val missing = ui.biosStatus.filter { b -> !b.present && !b.optional && biosLabels.any { it.value == b.system && it.key in systems } }
        if (missing.isNotEmpty()) add(Issue(
            "BLOQUE ${missing.size} CONSOLE(S)", "BIOS absent : " + missing.joinToString { it.system }, "L'appli ne fournit pas ces fichiers. Pose les tiens dans le dossier Gaming, puis importe.", true,
            listOf("Voir les BIOS" to { goto(4, 2) }),
        ))
        ui.screenHz?.let { (now, max) ->
            if (max >= 90 && now + 5 < max) add(Issue("CONFORT", "Écran à $now Hz au lieu de $max", "Le réglage est dans l'affichage de l'appareil.", false, listOf("Ouvrir l'affichage" to {
                runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_DISPLAY_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }; Unit
            })))
        }
        if (!ui.directFiles) add(Issue("CONFORT", "Lecture directe des fichiers coupée", "La bibliothèque se lit plus vite avec, et les patchs et le partage en ont besoin.", false, listOf("Ouvrir les réglages" to { vm.settings.openSettings("biblio"); goto(4, 4) })))
        if (updates > 0) add(Issue("CONFORT", nb(updates, "mise à jour d'appli", "mises à jour d'applis"), "La version d'avant est gardée avant chaque mise à jour.", false, listOf("Voir" to { goto(3, 0) })))
        if (broken > 0) add(Issue("CONFORT", nb(broken, "jeu abîmé", "jeux abîmés"), "L'analyse des jeux les a repérés.", false, listOf("Voir dans Jeux" to { goto(1, 0) })))
    }
    val blocking = issues.count { it.blocking }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("ATELIER", color = Skin.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
                Text(
                    when { issues.isEmpty() -> "Tout est prêt"; issues.size == 1 -> "Tout est prêt, sauf 1 chose"; else -> "Tout est prêt, sauf ${issues.size} choses" },
                    color = Skin.text, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                )
                Small(if (blocking > 0) "$blocking empêche(nt) de jouer. Chaque souci a son bouton, au lieu d'un jeu qui ne se lance pas sans explication." else "Rien n'empêche de jouer.")
                Buttons {
                    SkinButton("Lancer l'auto-test complet", primary = true) { vm.selfTest.runSelfTest(launchGames = true) }
                    SkinButton(if (ui.manualBusy || ui.biosChecking) "Vérification…" else "Revérifier") { vm.atelier.refreshAtelier() }
                }
            }
        }
        if (issues.isNotEmpty()) item { Head("À régler") }
        items(issues) { issue ->
            Panel {
                Text(issue.level, color = if (issue.blocking) Skin.warn else Skin.blue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
                Text(issue.title, color = Skin.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Small(issue.text, Skin.soft)
                if (issue.buttons.isNotEmpty()) Buttons { issue.buttons.forEachIndexed { i, (label, action) -> SkinButton(label, primary = i == 0, onClick = action) } }
            }
        }
        item { Head("État de l'installation") }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile("Émulateurs", nb(installed, "installé"), if (updates > 0) nb(updates, "mise à jour", "mises à jour") else "à jour ou non vérifié") { goto(3, 2) }
                Tile("Jeux", "${ui.library.size}", nb(systems.size, "console")) { goto(1, 0) }
                Tile("Shizuku", if (ui.shizuku == ShizukuShell.State.READY) "Prêt" else "Pas prêt", "installe, règle, lance") { goto(4, 2) }
                Tile("Puissance", when (ui.powerProfile) { "eco" -> "Éco"; "max" -> "Max"; else -> "Équilibré" }, "profil actif") { goto(4, 1) }
                Tile("Mode Salon", if (ui.salonActive) "Actif" else "Au repos", when (ui.salonMode) { "on" -> "toujours"; "off" -> "jamais"; else -> "automatique" }) { goto(4, 1) }
            }
        }
        item { Box(Modifier.height(12.dp)) }
    }
}

@Composable
private fun Tile(label: String, value: String, sub: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.width(168.dp).focusRing(shape).clip(shape).background(Skin.surface).clickable(role = Role.Button, onClick = onClick).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, color = Skin.muted, fontSize = 12.sp, maxLines = 1)
        Text(value, color = Skin.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(sub, color = Skin.muted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Atelier › Appareil et profils : ce que l'appli a lu de l'appareil, les trois profils de puissance, le mode Salon et la copie vers un autre appareil. */
@Composable
internal fun AppareilScreen(vm: AppViewModel, ui: AppUi) {
    LaunchedEffect(Unit) { vm.atelier.refreshAtelier(); if (ui.pcCheck == null) vm.atelier.checkPc() }
    val weak = ui.active?.upscale == "low"
    val current = ui.powerProfile.ifBlank { "equilibre" }
    val busy = ui.reapplyRunning
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Head("Ton appareil") }
        item {
            Panel {
                Small("Lu automatiquement, jamais à saisir.")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    Fact("Modèle", ui.info.marketName.ifBlank { ui.info.model }.ifBlank { "inconnu" })
                    Fact("Mémoire", ui.pcCheck?.let { "${it.ramGb} Go" } ?: "…")
                    Fact("Puce graphique", ui.pcCheck?.gpu?.ifBlank { "non lue" } ?: "…")
                    Fact("Écran", ui.screenHz?.let { (now, max) -> if (now + 5 < max) "$max Hz, réglé sur $now" else "$now Hz" } ?: "…")
                    Fact("Android", android.os.Build.VERSION.RELEASE.orEmpty())
                    Fact("Manette", ui.controllers.joinToString().ifBlank { "aucune détectée" })
                    Fact("Profil reconnu", ui.active?.title ?: "appareil générique")
                }
            }
        }
        item { Head("Un profil règle tout d'un coup") }
        item { Small("Seule la résolution des consoles 3D change. Écran large, filtres et manette gardent tes choix. Les réglages de chaque émulateur sont réécrits avec leur copie de secours, comme avec « Réappliquer les réglages ».") }
        item {
            Profile("Éco", "Longue autonomie, appareil plus froid", listOf("PS2, GameCube, PSP et 3DS en 2×", "Dreamcast en 720p", "Nintendo 64 en 2×"), current == "eco", if (weak) "Conseillé pour ton appareil" else null, busy) { vm.atelier.setPowerProfile("eco") }
        }
        item {
            Profile(
                "Équilibré", "Le réglage conseillé pour ton appareil",
                if (weak) listOf("Les mêmes valeurs que Éco sur cet appareil") else listOf("PS2 et GameCube en 3×", "PSP et 3DS en 4×, PS1 en 5×", "Dreamcast en 1080p"),
                current == "equilibre", if (weak) null else "Conseillé pour ton appareil", busy,
            ) { vm.atelier.setPowerProfile("equilibre") }
        }
        item {
            Profile("Max", "Le plus beau, appareil puissant branché sur secteur", listOf("PS2 et GameCube en 4×", "PSP et 3DS en 5×", "Dreamcast en 1440p", "Nintendo 64 en 4×"), current == "max", null, busy) { vm.atelier.setPowerProfile("max") }
        }
        if (busy || ui.reapplyLog.isNotEmpty()) item {
            Panel {
                Small(if (busy) "Écriture des réglages en cours…" else "Dernière écriture des réglages :", Skin.accent)
                ui.reapplyLog.takeLast(4).forEach { l -> Small(l.text, if (l.error) Color(0xFFFF8A80) else Skin.soft) }
            }
        }
        item { Head("Mode Salon") }
        item {
            Panel {
                Small("Quand un écran ou une manette externe est branché : tout est affiché plus grand, pour être lu depuis le canapé.")
                Buttons {
                    Pill("Automatique", ui.salonMode == "auto", false) { vm.atelier.setSalonMode("auto") }
                    Pill("Toujours", ui.salonMode == "on", false) { vm.atelier.setSalonMode("on") }
                    Pill("Jamais", ui.salonMode == "off", false) { vm.atelier.setSalonMode("off") }
                }
                Small(if (ui.salonActive) "Actif en ce moment." else "Au repos en ce moment.", if (ui.salonActive) Skin.ok else Skin.muted)
            }
        }
        item { Head("Autre appareil") }
        item {
            Panel {
                val s = ui.share
                if (s == null) {
                    Small("Copie ton installation vers ton autre appareil par le Wi-Fi de la maison : ton dossier Gaming (BIOS, clés, firmwares) et tes réglages d'Odin Setup (favoris, collections, temps de jeu, émulateurs à installer). Ce sont tes fichiers ; ils ne quittent pas ton réseau.")
                    Buttons {
                        SkinButton("Partager sans les jeux", primary = true) { vm.share.shareStart(withGames = false) }
                        SkinButton("Partager avec les jeux") { vm.share.shareStart(withGames = true) }
                        SkinButton("Reprendre des réglages reçus") { vm.share.importTransfer() }
                    }
                } else {
                    Text("PARTAGE OUVERT", color = Skin.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                        Fact("Adresse", s.address, big = true)
                        Fact("Code", s.code, big = true)
                    }
                    Small("Sur l'autre appareil : Odin Setup › Atelier › Réglages › « Récupérer depuis mon PC », tape cette adresse et ce code. Ensuite, ici même sur l'autre appareil : « Reprendre des réglages reçus ».", Skin.soft)
                    Small("${nb(s.files, "fichier")}, ${size(s.bytes)}" + (if (s.withGames) ", jeux compris" else ", sans les jeux") + " · déjà envoyés : ${nb(s.sentFiles.toInt(), "fichier")}, ${size(s.sentBytes)}")
                    Small("Le partage s'arrête tout seul au bout de trente minutes. Cinq codes faux bloquent l'appareil qui essaie.")
                    SkinButton("Arrêter le partage", primary = true) { vm.share.shareStop() }
                }
                ui.shareMsg?.let { Small(it, Skin.blue) }
            }
        }
        item { Box(Modifier.height(12.dp)) }
    }
}

@Composable
private fun Fact(label: String, value: String, big: Boolean = false) {
    Column {
        Text(label, color = Skin.muted, fontSize = 12.sp)
        Text(value, color = Skin.text, fontSize = if (big) 26.sp else 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun Profile(name: String, about: String, lines: List<String>, active: Boolean, badge: String?, busy: Boolean, onApply: () -> Unit) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(name, color = Skin.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    if (badge != null) Text(badge, color = Skin.ok, fontSize = 12.5.sp)
                }
                Small(about)
                lines.forEach { Small("· $it", Skin.soft) }
            }
            if (active) Text("Profil actif", color = Skin.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            else SkinButton(if (busy) "Patiente…" else "Appliquer $name") { if (!busy) onApply() }
        }
    }
}

/**
 * Diagnostic de lancement, par-dessus n'importe quel écran : ce qui a été vérifié, pourquoi le jeu n'a pas démarré, et le bouton qui répare.
 * B ou Retour le ferme.
 */
@Composable
internal fun LaunchDiagOverlay(vm: AppViewModel, d: LaunchDiag, goto: (Int, Int) -> Unit) {
    BackHandler { vm.launcher.closeLaunchDiag() }
    val pane = remember { FocusRequester() }
    val first = remember { FocusRequester() }
    LaunchedEffect(d) {
        var tries = 0
        while (runCatching { pane.requestFocus() }.isFailure && tries++ < 4) kotlinx.coroutines.delay(60)
        runCatching { first.requestFocus() }
    }
    val repair: () -> Unit = {
        vm.launcher.closeLaunchDiag()
        when (d.kind) {
            "shizuku", "coeur" -> goto(4, 0)
            "emulateur", "bios" -> goto(4, 2)
            "fichier" -> vm.library.scanLibrary()
        }
    }
    Box(
        Modifier.fillMaxSize().background(Color(0xE6000000)).semantics { paneTitle = "Diagnostic de lancement" }.pointerInput(Unit) { detectTapGestures { } }
            .focusRequester(pane).focusable().onKeyEvent { e ->
                if (e.key == Key.ButtonB || e.key == Key.Escape) { if (e.type == KeyEventType.KeyUp) vm.launcher.closeLaunchDiag(); true } else false
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 640.dp).padding(16.dp).clip(RoundedCornerShape(18.dp)).background(Skin.surface).verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("LE JEU NE S'EST PAS LANCÉ", color = Skin.warn, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
            Small("${d.gameTitle} · ${d.systemLabel}")
            Text(d.headline, color = Skin.text, fontSize = 22.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold)
            Small(d.text, Skin.soft)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                d.checks.forEach { c ->
                    Column(Modifier.clip(RoundedCornerShape(10.dp)).background(Skin.surface2).padding(horizontal = 10.dp, vertical = 8.dp)) {
                        Text(c.label, color = Skin.muted, fontSize = 12.sp)
                        Text(c.value, color = when (c.ok) { true -> Skin.ok; false -> Skin.warn; null -> Skin.soft }, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Buttons {
                if (d.repair != null) SkinButton(d.repair, primary = true, modifier = Modifier.focusRequester(first), onClick = repair)
                else SkinButton("Envoyer le diagnostic", primary = true, modifier = Modifier.focusRequester(first)) { vm.diagnostics.sendDiagnostic("Lancement raté (${d.kind}) · ${d.systemLabel}"); vm.launcher.closeLaunchDiag() }
                SkinButton("Fermer") { vm.launcher.closeLaunchDiag() }
            }
        }
    }
}


/** Picto de chaque rayon de l'Atelier, dans l'ordre du menu. */
internal val atelierIcons = listOf(R.drawable.ic_m_checklist, R.drawable.ic_m_speed, R.drawable.ic_m_download, R.drawable.ic_m_bolt, R.drawable.ic_m_settings)

/**
 * Atelier : un menu au lieu d'une rangée d'onglets. Chaque rayon dit en une ligne où l'on en est ; un appui l'ouvre,
 * « ‹ Atelier » (ou Retour) ramène ici.
 */
@Composable
internal fun AtelierHub(vm: AppViewModel, ui: AppUi, onOpen: (Int) -> Unit) {
    LaunchedEffect(Unit) { vm.atelier.refreshAtelier() }
    val installed = ui.emulators.count { it.installedVersion != null }
    val steps = ui.manualSteps.filter { !it.optional }
    val left = steps.count { it.done != true }
    val profile = when (ui.powerProfile) { "eco" -> "Éco"; "max" -> "Max"; else -> "Équilibré" }
    val rows = listOf(
        Triple("À régler", "Ce qu'il reste à faire pour que tout marche, et l'auto-test complet.", if (left > 0) "${nb(left, "étape")} à faire à la main" else if (ui.noEmulator.isNotEmpty()) "${ui.noEmulator.size} console(s) sans émulateur" else "Tout est prêt"),
        Triple("Appareil et profils", "Puissance des émulateurs, mode Salon, copie vers un autre appareil.", "Profil $profile" + (if (ui.salonActive) " · mode Salon" else "")),
        Triple("Installation", "Installer les émulateurs et écrire leurs réglages, étape par étape.", if (installed == 0) "Rien d'installé pour l'instant" else nb(installed, "appli installée", "applis installées")),
        Triple("Optimisation", "Réglages d'Android pour le jeu, et retour en arrière.", ui.screenHz?.let { (now, best) -> if (best > now) "Écran à $now Hz ($best Hz possible)" else "Écran à $now Hz" }),
        Triple("Réglages", "Bibliothèque, images, comptes, diagnostic, mise à jour.", null),
    )
    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
        androidx.compose.foundation.lazy.grid.GridCells.Adaptive(300.dp), Modifier.fillMaxSize().padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 20.dp),
    ) {
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Atelier", color = Skin.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text("Tout ce qui prépare et entretient ta console.", color = Skin.muted, fontSize = 14.sp)
            }
        }
        items(rows.size) { i ->
            val (title, note, state) = rows[i]
            MenuRow(title, note, state, if (i == 0 && (left > 0 || ui.noEmulator.isNotEmpty())) Skin.warn else Skin.accent, icon = atelierIcons[i]) { onOpen(i) }
        }
    }
}
