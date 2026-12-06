package app.odinsetup.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.odinsetup.autosetup.AspectChoice
import app.odinsetup.autosetup.ConfirmButton
import app.odinsetup.autosetup.MenuTheme
import app.odinsetup.autosetup.RetroUpscale
import app.odinsetup.autosetup.FullAutoSetupManager
import app.odinsetup.autosetup.RomCandidate
import app.odinsetup.autosetup.RomSystems
import app.odinsetup.autosetup.ShaderChoice
import app.odinsetup.booster.ShizukuShell
import app.odinsetup.catalog.ConsoleGroup

private val Ok = Color(0xFF43A047)
private val Err = Color(0xFFFF6B6B)
private val Muted = Color(0xFFB0B0BA)
private val Card = Color(0xFF14161B)

@Composable
private fun Section(title: String, subtitle: String? = null, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Muted)
        content()
    }
}

@Composable
private fun CheckRow(label: String, note: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }.padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onChange, enabled = enabled)
        Column(Modifier.weight(1f)) {
            Text(label)
            if (!note.isNullOrBlank()) Text(note, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
    }
}

/** Assistant pas à pas : rien ne se lance avant le récapitulatif. */
@Composable
fun HomeScreen(vm: AppViewModel = viewModel(), onOpenTools: () -> Unit = {}) {
    val ui by vm.ui.collectAsState()
    val step = ui.step
    val canNext = when (step) {
        WizardSteps.DEVICE -> ui.shizuku == ShizukuShell.State.READY
        WizardSteps.EMULATORS -> true
        else -> true
    }

    Column(Modifier.fillMaxSize()) {
        // En-tête : étape courante + progression de l'assistant
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Étape ${step + 1}/${WizardSteps.titles.size} · ${WizardSteps.titles[step]}",
                    Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                )
                TextButton(onOpenTools, enabled = !ui.running) { Text("⚙ Outils") }
            }
            LinearProgressIndicator(progress = { (step + 1f) / WizardSteps.titles.size }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (step) {
                WizardSteps.DEVICE -> DeviceStep(vm, ui)
                WizardSteps.EMULATORS -> EmulatorsStep(vm, ui)
                WizardSteps.STORAGE -> StorageStep(vm, ui)
                WizardSteps.GAME -> GameStep(vm, ui)
                WizardSteps.SYSTEM -> SystemStep(vm, ui)
                WizardSteps.SUMMARY -> SummaryStep(vm, ui)
                WizardSteps.RUN -> RunStep(vm, ui)
                WizardSteps.ROMS -> RomsStep(vm, ui)
                else -> DoneStep(vm, ui, onOpenTools)
            }
        }

        // Barre de navigation : toujours au même endroit, utilisable au D-pad
        if (step != WizardSteps.RUN || !ui.running) {
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (step > 0 && step != WizardSteps.ROMS && step != WizardSteps.DONE) {
                    OutlinedButton({ vm.goStep(if (step == WizardSteps.RUN) WizardSteps.SUMMARY else step - 1) }, Modifier.weight(1f).height(52.dp)) { Text("◀ Retour") }
                }
                when (step) {
                    WizardSteps.SUMMARY -> Button(vm::runAutoSetup, Modifier.weight(2f).height(52.dp)) {
                        Text(if (ui.dryRun) "LANCER (MODE TEST)" else "LANCER L'INSTALLATION")
                    }
                    WizardSteps.RUN -> Button({ vm.goStep(WizardSteps.ROMS) }, Modifier.weight(2f).height(52.dp), enabled = ui.setupDone) { Text("Suivant : mes ROMs ▶") }
                    WizardSteps.ROMS -> Button({ vm.goStep(WizardSteps.DONE) }, Modifier.weight(2f).height(52.dp)) { Text("Terminer ▶") }
                    WizardSteps.DONE -> OutlinedButton({ vm.goStep(WizardSteps.DEVICE) }, Modifier.weight(1f).height(52.dp)) { Text("Recommencer l'assistant") }
                    else -> Button({ vm.goStep(step + 1) }, Modifier.weight(2f).height(52.dp), enabled = canNext) { Text("Suivant ▶") }
                }
            }
        }
    }
}

// 1 — Appareil et accès ---------------------------------------------------------------------
@Composable
private fun DeviceStep(vm: AppViewModel, ui: AppUi) {
    var picker by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Bienvenue ! L'assistant va te demander, étape par étape, ce que tu veux installer et où. Rien n'est modifié avant le récapitulatif.", style = MaterialTheme.typography.bodyMedium)
        }
        item { DeviceCard(ui) { picker = true } }
        item { Section("Accès privilégié") { ShizukuSetupCard(vm, ui) } }
        if (ui.shizuku != ShizukuShell.State.READY) item {
            Text("Termine les étapes Shizuku pour continuer.", color = Color(0xFFFFB74D), style = MaterialTheme.typography.bodySmall)
        }
    }
    if (picker) ProfilePicker(vm, ui) { picker = false }
}

@Composable
private fun ProfilePicker(vm: AppViewModel, ui: AppUi, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClose) { Text("Fermer") } },
        dismissButton = { TextButton({ vm.clearManualProfile(); onClose() }) { Text("Détection auto") } },
        title = { Text("Profil de l'appareil") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ui.profiles.forEach { p ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(if (p.id == ui.active?.id) Color(0xFF22304A) else Color(0xFF1A1C22))
                            .clickable { vm.pickProfile(p.id); onClose() }.padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DeviceIllustration(p.id, Modifier.size(56.dp))
                        Column { Text(p.title, style = MaterialTheme.typography.titleSmall); Text(p.subtitle, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        },
    )
}

// 2 — Consoles et émulateurs -------------------------------------------------------------------------
private val consoleGroups = setOf(
    ConsoleGroup.PS1, ConsoleGroup.PS2, ConsoleGroup.PS3, ConsoleGroup.PSP, ConsoleGroup.VITA, ConsoleGroup.GC_WII,
    ConsoleGroup.WIIU, ConsoleGroup.DS, ConsoleGroup.N3DS, ConsoleGroup.N64, ConsoleGroup.SWITCH, ConsoleGroup.DREAMCAST,
    ConsoleGroup.XBOX, ConsoleGroup.MULTI, ConsoleGroup.PC,
)

@Composable
private fun EmuPicker(list: List<EmuChoice>, current: EmuChoice, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton({ open = true }) { Text("Changer d'émulateur ▾") }
        DropdownMenu(open, { open = false }) {
            list.forEach { e ->
                DropdownMenuItem(
                    { Column { Text(e.name + if (e.id == current.id) "  ✓" else ""); e.why?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Muted) } } },
                    { onPick(e.id); open = false },
                )
            }
        }
    }
}

@Composable
private fun ConsoleRow(vm: AppViewModel, ui: AppUi, group: ConsoleGroup, list: List<EmuChoice>) {
    val chosen = list.firstOrNull { it.id in ui.selectedEmus }
    val reco = list.firstOrNull { Reco.isRecommendedEmu(it.id, ui.active) }
    val shown = chosen ?: reco ?: Reco.optional.keys.firstNotNullOfOrNull { k -> list.firstOrNull { it.id == k } } ?: list.first()
    val isReco = reco != null && shown.id == reco.id
    val isOptional = shown.id in Reco.optional
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Card).padding(horizontal = 4.dp, vertical = 6.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable { vm.pickEmuForGroup(group, if (chosen != null) null else shown.id) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(chosen != null, { vm.pickEmuForGroup(group, if (it) shown.id else null) })
            Column(Modifier.weight(1f)) {
                Text(group.label, style = MaterialTheme.typography.titleSmall)
                Text(
                    shown.name + when { isReco -> "  ★ recommandé"; isOptional -> "  ☆ intéressant"; else -> "" },
                    color = if (isReco) Color(0xFFFFD54F) else Color.White, style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    listOfNotNull(shown.why, shown.installedVersion?.let { "installé : $it" }).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = Muted,
                )
            }
        }
        if (list.size > 1) Row(Modifier.padding(start = 40.dp)) { EmuPicker(list, shown) { vm.pickEmuForGroup(group, it) } }
    }
}

@Composable
private fun EmulatorsStep(vm: AppViewModel, ui: AppUi) {
    var showApps by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val q = query.trim().lowercase()
    val found = if (q.isEmpty()) emptyList() else ui.emulators.distinctBy { it.id }
        .filter { q in it.name.lowercase() || q in it.id.lowercase() || (it.why?.lowercase()?.contains(q) == true) }
        .sortedBy { it.name.lowercase() }
    val groups = ui.emulators.groupBy { it.group }
    val consoles = groups.filterKeys { it in consoleGroups }
    val (main, extra) = consoles.entries.partition { (_, l) -> l.any { Reco.isRecommendedEmu(it.id, ui.active) } }
    val apps = ui.emulators.filter { it.group !in consoleGroups }
        .distinctBy { it.id }.sortedWith(compareBy({ it.id !in Reco.optional }, { it.name.lowercase() }))
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("Coche les consoles auxquelles tu veux jouer. Pour chacune, l'émulateur ★ est déjà choisi ; « Changer d'émulateur » propose les autres.", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                Button(vm::applyRecommendedEmus) { Text("★ Recommandé pour ${ui.active?.title?.substringBefore(' ') ?: "cet appareil"}") }
                OutlinedButton({ vm.selectEmus(emptyList()) }) { Text("Aucun") }
            }
        }
        if (ui.emulators.isEmpty()) item { Text("Chargement du catalogue…") }
        item {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text("🔍 Rechercher une appli ou un émulateur") },
                trailingIcon = { if (query.isNotEmpty()) TextButton({ query = "" }) { Text("✕") } },
            )
        }
        if (q.isNotEmpty()) {
            if (found.isEmpty()) item { Text("Aucun résultat pour « $query ».", style = MaterialTheme.typography.bodySmall, color = Muted) }
            items(found, key = { "s-" + it.id }) { e ->
                CheckRow(
                    e.name,
                    listOfNotNull(e.why, e.installedVersion?.let { "installé : $it" }).joinToString(" · ").ifBlank { null },
                    e.id in ui.selectedEmus,
                ) { vm.toggleEmu(e.id) }
            }
            item { Text("${ui.selectedEmus.size} appli(s) sélectionnée(s)", style = MaterialTheme.typography.labelMedium, color = Muted) }
            return@LazyColumn
        }
        item { Text("Consoles conseillées pour ton appareil", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp)) }
        main.forEach { (g, l) -> item(key = "c-" + g.name) { ConsoleRow(vm, ui, g, l) } }
        if (extra.isNotEmpty()) {
            item { Text("Autres consoles", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 10.dp)) }
            item { Text("Plus exigeantes ou expérimentales : à cocher si tu as les jeux.", style = MaterialTheme.typography.bodySmall, color = Muted) }
            extra.forEach { (g, l) -> item(key = "x-" + g.name) { ConsoleRow(vm, ui, g, l) } }
        }
        item {
            Row(Modifier.fillMaxWidth().clickable { showApps = !showApps }.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Applis utiles (${apps.size})", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(if (showApps) "▾" else "▸", style = MaterialTheme.typography.titleMedium)
            }
            Text("Outils, streaming, PC, frontends. ☆ = celles qu'on trouve intéressantes.", style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        if (showApps) items(apps, key = { "a-" + it.id }) { e ->
            CheckRow(
                e.name + if (e.id in Reco.optional) "  ☆" else "",
                listOfNotNull(e.why, e.installedVersion?.let { "installé : $it" }).joinToString(" · ").ifBlank { null },
                e.id in ui.selectedEmus,
            ) { vm.toggleEmu(e.id) }
        }
        item { Text("${ui.selectedEmus.size} appli(s) sélectionnée(s)", style = MaterialTheme.typography.labelMedium, color = Muted) }
    }
}

// 3 — Source et destination des ROMs --------------------------------------------------------------
@Composable
private fun StorageStep(vm: AppViewModel, ui: AppUi) {
    val sourcePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { StorageChoice.treeUriToPath(it) }?.let(vm::addScanRoot)
    }
    val destPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { StorageChoice.treeUriToPath(it) }?.let(vm::setRomsRoot)
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Section("1. Tes ROMs actuelles", "Dossiers de jeux trouvés à la racine de tes stockages.") {
                if (ui.detecting) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (!ui.detecting && ui.detectedRomFolders.isEmpty()) Text("Aucun dossier « Roms / Games / Jeux » trouvé.", color = Muted, style = MaterialTheme.typography.bodySmall)
                ui.detectedRomFolders.forEach { d ->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFF1A1C22)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(d.path, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${d.fileCount} fichier(s)" + if (d.systems.isNotEmpty()) " · déjà rangé par console : " + d.systems.values.joinToString() else "",
                            style = MaterialTheme.typography.bodySmall, color = Muted,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button({ vm.keepInPlace(d) }) { Text(if (ui.romsRoot == d.path) "✓ Gardé ici" else "Garder ici") }
                            if (d.path in ui.scanRoots) OutlinedButton({ vm.removeScanRoot(d.path) }) { Text("Ne pas analyser") }
                            else OutlinedButton({ vm.addScanRoot(d.path) }) { Text("Analyser") }
                        }
                    }
                }
                OutlinedButton(vm::detectRomFolders, enabled = !ui.detecting) { Text("Chercher à nouveau") }
            }
        }
        item {
            Section("2. Où chercher des ROMs à ranger ?", "Analysées à l'étape « Mes ROMs ». Les dossiers d'applis, photos et musique sont ignorés.") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(vm::scanAllStorage) { Text("Analyser tout mon stockage") }
                    OutlinedButton({ sourcePicker.launch(null) }) { Text("Parcourir…") }
                }
                ui.scanRoots.forEach { r ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(r, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton({ vm.removeScanRoot(r) }) { Text("Retirer") }
                    }
                }
                if (ui.scanRoots.isEmpty()) Text("Aucun dossier : le tri des ROMs sera sauté.", color = Muted)
            }
        }
        item {
            Section("3. Destination", "Là où les émulateurs iront chercher les jeux. Les fichiers déplacés vont dans <destination>/<console>.") {
                ui.volumes.forEach { v ->
                    Row(Modifier.fillMaxWidth().clickable { vm.setStorageBase(v.base) }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(ui.romsRootOverride == null && ui.storageBase == v.base, { vm.setStorageBase(v.base) })
                        Column {
                            Text("${v.label} → ${v.base}/ROMs" + if (v.removable) " (amovible)" else "")
                            Text(StorageChoice.human(v.freeBytes), style = MaterialTheme.typography.bodySmall, color = Muted)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().clickable { destPicker.launch(null) }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(ui.romsRootOverride != null, { destPicker.launch(null) })
                    Column {
                        Text("Un dossier précis…")
                        ui.romsRootOverride?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Muted) }
                    }
                }
                OutlinedButton(vm::refreshVolumes) { Text("Rafraîchir (carte insérée ?)") }
                Text("ROMs : ${ui.romsRoot}\nBIOS : ${ui.biosRoot}", style = MaterialTheme.typography.bodySmall)
                if (ui.destFolders.isNotEmpty()) Text("Sous-dossiers existants réutilisés : ${ui.destFolders.values.joinToString()}", style = MaterialTheme.typography.bodySmall, color = Muted)
            }
        }
    }
}

// 4 — Réglages de jeu ------------------------------------------------------------------------
@Composable
private fun GameStep(vm: AppViewModel, ui: AppUi) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Button(vm::applyRecommendedGame) { Text("★ Tout mettre sur les réglages recommandés") } }
        item {
            Choice("Contrôles", ControlMode.entries, ui.controlMode, { it.label }, ControlMode.AUTO to "S'adapte tout seul si tu branches une manette.", vm::setControlMode)
            Text(
                if (ui.touchOverlays) "Les boutons tactiles des émulateurs resteront affichés." else "Les boutons tactiles seront masqués (manette).",
                style = MaterialTheme.typography.bodySmall, color = Muted,
            )
        }
        item {
            Section("Écran large", "Pour remplir l'écran sans déformer les jeux.") {
                CheckRow("Vrai 16:9 pour les jeux 3D (PS1, PS2, GameCube/Wii, Dreamcast)  ★", "L'émulateur calcule une image plus large au lieu d'étirer : rien n'est déformé. Rares défauts sur les bords.", ui.widescreen3d) { vm.setWidescreen3d(it) }
            }
        }
        item { Choice("Jeux 2D (NES, SNES, GBA, Mega Drive…)", AspectChoice.entries, ui.aspect, { it.label }, Reco.aspect, vm::setAspect) }
        if (ui.aspect == AspectChoice.STRETCH_16_9) item {
            CheckRow("Lissage de l'image étirée", "Évite des pixels de largeurs irrégulières quand l'image 4:3 est étirée.", ui.smoothStretch) { vm.setSmoothStretch(it) }
        }
        item { AspectPreview(ui.aspect) }
        item { Choice("Bouton Valider", ConfirmButton.entries, ui.confirm, { it.label }, Reco.confirm, vm::setConfirm) }
        item { ButtonsPreview(ui.confirm) }
        item {
            Section("Upscale des anciennes consoles (RetroArch)", "Consoles 3D (N64) : résolution interne augmentée, vraie hausse de netteté. Consoles 2D (NES, SNES, GBA…) : rien à upscaler, choisis plutôt un rendu ci-dessous.") {
                Choice("Résolution N64", RetroUpscale.entries, ui.retroUpscale, { it.label }, Reco.retroUpscale(ui.active), vm::setRetroUpscale)
                CheckRow("Pixels nets (mise à l'échelle entière)", "Chaque pixel a la même taille ; petites bandes noires possibles.", ui.integerScale) { vm.setIntegerScale(it) }
            }
        }
        item { Choice("Rendu 2D (shader RetroArch)", ShaderChoice.entries, ui.shader, { it.label }, Reco.shader, vm::setShader) }
        item { ShaderPreview(ui.shader) }
        item { UpscalePreview(ui.upscale) }
        item { Choice("Thème du menu RetroArch", MenuTheme.entries, ui.menuTheme, { it.label }, Reco.theme, vm::setMenuTheme) }
        item {
            if (ui.menuTheme == MenuTheme.GLUI) Text("Mobile : le menu tactile classique de RetroArch sur téléphone (liste simple, onglets en bas).", style = MaterialTheme.typography.bodySmall)
            else ThemePreview(ui.menuTheme)
        }
    }
}

// 5 — Système ------------------------------------------------------------------------------
@Composable
private fun SystemStep(vm: AppViewModel, ui: AppUi) {
    val b = ui.boost
    val r = Reco.boost(ui.active)
    fun star(on: Boolean) = if (on) "  ★" else ""
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Button(vm::applyRecommendedSystem) { Text("★ Réglages recommandés pour « ${ui.active?.title ?: "cet appareil"} »") }
            Text("★ = recommandé pour ce profil.", style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        item {
            Section("Optimisations système", "Toutes réversibles : onglet Optimisation → « Restaurer les valeurs d'origine ».") {
                CheckRow("Écran à ${ui.active?.refreshHz?.toInt() ?: 120} Hz en permanence" + star(r.refresh), "Plus fluide, consomme un peu plus.", b.refresh) { vm.setBoost(b.copy(refresh = it)) }
                CheckRow("Animations système désactivées" + star(r.animations), "Menus instantanés.", b.animations) { vm.setBoost(b.copy(animations = it)) }
                CheckRow("Mode performance fixe" + star(r.performance), "Évite les baisses de fréquence ; plus de chauffe.", b.performance) { vm.setBoost(b.copy(performance = it)) }
                CheckRow("Désactiver Doze (mise en veille profonde)" + star(r.doze), "Les téléchargements ne s'arrêtent pas écran éteint ; plus de batterie consommée en veille.", b.doze) { vm.setBoost(b.copy(doze = it)) }
                CheckRow("Exclure les émulateurs de l'optimisation batterie" + star(r.whitelist), null, b.whitelist) { vm.setBoost(b.copy(whitelist = it)) }
                CheckRow("Geler les applis inutiles (debloat)" + star(Reco.debloat(ui.active)), "5 applis Google maximum, réactivables. Déconseillé sur un téléphone.", ui.allowDebloat) { vm.setAllowDebloat(it) }
            }
        }
        item {
            Section("Émulation") {
                CheckRow("Cœurs RetroArch (SNES, NES, GBA, GB, Mega Drive, arcade, PC Engine, Saturn, N64)  ★", "Téléchargés depuis libretro.", ui.installCores) { vm.setInstallCores(it) }
                CheckRow("Pilotes GPU Turnip" + star(ui.active?.useTurnip != false), if (ui.active?.useTurnip == false) "Déconseillé avec ce profil (GPU non Adreno)." else "Copiés dans Drivers_Turnip, à choisir ensuite dans chaque émulateur.", ui.useTurnip) { vm.setUseTurnip(it) }
                CheckRow("Écrire aussi les clés de config non vérifiées", "Une copie .bak est faite avant toute modification.", ui.applyUnverified) { vm.setApplyUnverified(it) }
            }
        }
    }
}

// 6 — Récapitulatif ---------------------------------------------------------------------------
@Composable
private fun SummaryStep(vm: AppViewModel, ui: AppUi) {
    val emus = ui.emulators.filter { it.id in ui.selectedEmus }
    val b = ui.boost
    val sys = buildList {
        if (b.refresh) add("${ui.active?.refreshHz?.toInt() ?: 120} Hz"); if (b.animations) add("animations off")
        if (b.performance) add("performance fixe"); if (b.doze) add("Doze off"); if (b.whitelist) add("batterie")
        if (ui.allowDebloat) add("debloat")
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Section("Appareil") { Text("${ui.info.displayName} · profil « ${ui.active?.title ?: "?"} »") } }
        item {
            Section("Émulateurs (${emus.size})") {
                Text(emus.joinToString { it.name }.ifEmpty { "Aucun" }, style = MaterialTheme.typography.bodySmall)
            }
        }
        item { Section("ROMs") {
                Text("Source : ${ui.scanRoots.joinToString().ifEmpty { "aucune" }}\nDestination : ${ui.romsRoot}\nBIOS : ${ui.biosRoot}", style = MaterialTheme.typography.bodySmall)
            } }
        item {
            Section("Jeu") {
                Text("${ui.aspect.label} · Valider ${ui.confirm.label.substringBefore(' ')} · shader ${ui.shader.label} · thème ${ui.menuTheme.driver} · ${if (ui.touchOverlays) "tactile" else "manette"}", style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            Section("Système") {
                Text(sys.joinToString().ifEmpty { "Aucune optimisation" }, style = MaterialTheme.typography.bodySmall)
                Text(listOfNotNull(if (ui.installCores) "cœurs RetroArch" else null, if (ui.useTurnip) "pilotes Turnip" else null).joinToString().ifEmpty { "Ni cœurs ni pilotes" }, style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            Section("Mode test") {
                CheckRow("Simuler sans rien modifier", "Pour vérifier le plan avant de le lancer pour de vrai.", ui.dryRun) { vm.setDryRun(it) }
            }
        }
        item { Text("Les ROMs seront triées à l'étape suivante, avec ta validation.", style = MaterialTheme.typography.bodySmall, color = Muted) }
    }
}

// 7 — Installation en cours ----------------------------------------------------------------------
@Composable
private fun RunStep(vm: AppViewModel, ui: AppUi) {
    val ctx = LocalContext.current
    var showLog by remember { mutableStateOf(false) }
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(ui.running) { view.keepScreenOn = ui.running; onDispose { view.keepScreenOn = false } }
    if (ui.installBlocked != null) AlertDialog(
        onDismissRequest = {},
        title = { Text("Installation silencieuse bloquée") },
        text = {
            Text(
                "Ton téléphone (HyperOS / MIUI) refuse les installations sans confirmation. Pour que tout s'installe seul :\n\n" +
                    "1. Ouvre les Options développeur\n2. Active « Installer via USB »\n3. Active « Débogage USB (paramètres de sécurité) »\n4. Reviens ici et touche « Réessayer ».\n\n" +
                    "Sinon, « Confirmer à la main » : Android te demandera chaque appli, une seule fenêtre à la fois.",
            )
        },
        confirmButton = { TextButton({ vm.answerInstallBlocked(true) }) { Text("Réessayer en silencieux") } },
        dismissButton = {
            Row {
                TextButton({
                    runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }) { Text("Options dév.") }
                TextButton({ vm.answerInstallBlocked(false) }) { Text("Confirmer à la main") }
            }
        },
    )
    val pct = (ui.progress * 100).toInt()
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (ui.running && !ui.dryRun) item {
            Section("⏳ Patiente, ne touche à rien") {
                Text("L'écran reste allumé et les applis s'installent une par une. Ne quitte pas Odin Setup et ne ferme rien.", style = MaterialTheme.typography.bodyMedium)
                Text("Si Android affiche « Installer via USB ? » ou « Installer quand même » (Play Protect), touche « Installer » : une seule fois par appli.", color = Color(0xFFFFB74D), style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            Section(if (ui.running) "Installation en cours… $pct %" else if (ui.setupDone) "Installation terminée ($pct %)" else "Prêt") {
                LinearProgressIndicator(progress = { ui.progress }, modifier = Modifier.fillMaxWidth().height(10.dp))
                ui.currentItem?.let { item ->
                    Text(item + (ui.itemProgress?.let { "  ${(it * 100).toInt()} %" } ?: ""), style = MaterialTheme.typography.bodyMedium)
                    val f = ui.itemProgress
                    if (f != null) LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth())
                    else if (ui.running) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                ui.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                if (ui.running) OutlinedButton(vm::cancelAutoSetup) { Text("Arrêter") }
            }
        }
        item {
            Section("Étapes") {
                FullAutoSetupManager.TITLES.forEachIndexed { i, t ->
                    val n = i + 1
                    val state = ui.stepStates[n]
                    val (icon, color) = when {
                        state == true -> "✓" to Ok
                        state == false -> "✗" to Err
                        ui.running && ui.currentStep == n -> "⏳" to MaterialTheme.colorScheme.primary
                        else -> "○" to Muted
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(icon, color = color, style = MaterialTheme.typography.titleMedium)
                        Text(t, color = if (state == null && !(ui.running && ui.currentStep == n)) Muted else Color.White)
                    }
                }
            }
        }
        val errors = ui.log.filter { it.error }
        if (errors.isNotEmpty()) item {
            Section("À regarder (${errors.size})") { errors.forEach { Text(it.text, color = Err, style = MaterialTheme.typography.bodySmall) } }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton({ showLog = !showLog }) { Text(if (showLog) "▾ Masquer le détail" else "▸ Voir le détail") }
                OutlinedButton({
                    (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                        .setPrimaryClip(android.content.ClipData.newPlainText("Journal Odin Setup", vm.logText()))
                    android.widget.Toast.makeText(ctx, "Journal copié", android.widget.Toast.LENGTH_SHORT).show()
                }) { Text("Copier") }
                OutlinedButton({
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, vm.logText())
                    ctx.startActivity(android.content.Intent.createChooser(send, "Partager le journal"))
                }) { Text("Partager") }
            }
        }
        if (showLog) items(ui.log) { l ->
            Text(l.text, color = if (l.error) Err else if (l.text.startsWith("▶")) Color.White else Color(0xFFD0D0D8), style = MaterialTheme.typography.bodySmall)
        }
    }
}

// 8 — ROMs -----------------------------------------------------------------------------------
@Composable
private fun SystemPicker(current: String?, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ open = true }) { Text(if (current == null) "Ne pas déplacer ▾" else RomSystems.label(current) + " ▾") }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text("Ne pas déplacer") }, { onPick(null); open = false })
            RomSystems.all.forEach { s -> DropdownMenuItem({ Text(s.label) }, { onPick(s.key); open = false }) }
        }
    }
}

@Composable
private fun RomRow(c: RomCandidate, choice: String?, onPick: (String?) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(c.fileName, style = MaterialTheme.typography.bodyMedium)
        Text(c.path.substringBeforeLast('/') + " · " + c.reason, style = MaterialTheme.typography.bodySmall, color = Muted)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("→ ", color = Muted)
            SystemPicker(choice, onPick)
        }
    }
}

@Composable
private fun RomsStep(vm: AppViewModel, ui: AppUi) {
    var confirm by remember { mutableStateOf(false) }
    val plan = ui.romPlan
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Dossiers analysés : ${ui.scanRoots.joinToString().ifEmpty { "aucun (ajoute-en à l'étape Stockage)" }}", style = MaterialTheme.typography.bodySmall)
            Text("Destination : ${ui.romsRoot}/<console>", style = MaterialTheme.typography.bodySmall, color = Muted)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(vm::scanRoms, enabled = ui.romBusy == null && ui.scanRoots.isNotEmpty()) { Text(if (plan == null) "Chercher mes ROMs" else "Relancer l'analyse") }
                OutlinedButton({ vm.goStep(WizardSteps.STORAGE) }) { Text("Changer les dossiers") }
            }
            ui.romBusy?.let { msg ->
                val f = ui.romBusyFraction
                Text((if (f != null) "${(f * 100).toInt()} % · " else "") + msg, color = MaterialTheme.colorScheme.primary, maxLines = 2)
                if (f != null) LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth().height(8.dp))
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(8.dp))
            }
        }
        if (plan != null) {
            val toChoose = plan.toChoose
            val sure = plan.items.filter { it.system != null && !it.isBios && it.companionOf == null }
            val bios = plan.items.filter { it.isBios }
            val companions = plan.items.count { it.companionOf != null }
            item {
                Text(
                    "${plan.items.size - companions} fichier(s) trouvé(s) : ${sure.size} reconnu(s), ${toChoose.size} à préciser, ${bios.size} BIOS" +
                        if (companions > 0) " (+$companions piste(s) .bin qui suivent leur .cue)" else "",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (toChoose.isNotEmpty()) item {
                Section("À préciser (${toChoose.size})", "Console impossible à deviner : choisis-la, ou laisse « Ne pas déplacer ».") {
                    toChoose.forEach { c -> RomRow(c, ui.romChoices[c.path]) { vm.setRomChoice(c.path, it) } }
                }
            }
            sure.groupBy { ui.romChoices[it.path] ?: it.system }.toSortedMap(compareBy { RomSystems.label(it) }).forEach { (sys, list) ->
                item(key = "sys-$sys") {
                    Section("${RomSystems.label(sys)} (${list.size})") {
                        list.forEach { c -> RomRow(c, ui.romChoices[c.path]) { vm.setRomChoice(c.path, it) } }
                    }
                }
            }
            if (bios.isNotEmpty()) item {
                Section("BIOS (${bios.size}) → ${ui.biosRoot}") { bios.forEach { Text(it.fileName, style = MaterialTheme.typography.bodySmall) } }
            }
            item {
                val n = vm.pendingMoves().size
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ confirm = true }, enabled = n > 0 && ui.romBusy == null && !ui.dryRun) { Text("Déplacer $n fichier(s)") }
                    OutlinedButton(vm::dismissRomPlan) { Text("Ne rien déplacer") }
                }
                if (ui.dryRun) Text("Mode test actif : aucun déplacement possible.", color = Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
        items(ui.romReport) { l -> Text(l.text, color = if (l.error) Err else Color(0xFFD0D0D8), style = MaterialTheme.typography.bodySmall) }
        item { OutlinedButton(vm::undoRomMove, Modifier.fillMaxWidth()) { Text("Annuler le dernier tri") } }
        item { Spacer(Modifier.width(1.dp).height(24.dp)) }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Confirmer le déplacement") },
            text = { Text("${vm.pendingMoves().size} fichier(s) vont être déplacés vers ${ui.romsRoot} et ${ui.biosRoot}. Aucun fichier n'est écrasé ni supprimé, et « Annuler le dernier tri » remet tout en place.") },
            confirmButton = { TextButton({ confirm = false; vm.confirmRomMove() }) { Text("Déplacer") } },
            dismissButton = { TextButton({ confirm = false }) { Text("Annuler") } },
        )
    }
}

// 9 — Terminé -----------------------------------------------------------------------------------
@Composable
private fun DoneStep(vm: AppViewModel, ui: AppUi, onOpenTools: () -> Unit) {
    val installed = ui.emulators.filter { it.id in ui.selectedEmus && it.installedVersion != null }
    val missing = ui.emulators.filter { it.id in ui.selectedEmus && it.installedVersion == null }
    val todoTotal = installed.count { Reco.afterInstall[it.id] != null }
    val todoLeft = installed.count { Reco.afterInstall[it.id] != null && "todo-${it.id}" !in ui.todoDone }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(if (ui.dryRun) "Simulation terminée" else "C'est installé ✓", style = MaterialTheme.typography.headlineSmall, color = Ok)
            if (ui.dryRun) Text(
                "Mode test : rien n'a été installé ni modifié. ${missing.size} appli(s) seraient installées. Décoche « Simuler » au récapitulatif pour lancer pour de vrai.",
                style = MaterialTheme.typography.bodyMedium,
            ) else Text(
                "${installed.size} émulateur(s) prêt(s)" + (if (missing.isNotEmpty()) ", ${missing.size} non installé(s)" else "") +
                    if (todoTotal > 0) ". Il reste $todoLeft petite(s) action(s) à faire toi-même, une par émulateur, expliquées ci-dessous." else ".",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text("Pourquoi ? Android interdit à une appli de choisir des fichiers à la place d'une autre (BIOS, clés, dossier de jeux) : chaque émulateur doit te le demander une fois.", style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        items(installed, key = { "d-" + it.id }) { e ->
            val auto = Reco.autoDone(e.id, ui.romsRoot, ui.biosRoot)
            val todo = Reco.afterInstall[e.id]
            val key = "todo-${e.id}"
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Card).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(e.name, style = MaterialTheme.typography.titleSmall)
                        Text("${e.group.label} · version ${e.installedVersion}", style = MaterialTheme.typography.bodySmall, color = Muted)
                    }
                    OutlinedButton({ vm.launchApp(e.packages) }) { Text("Ouvrir") }
                }
                auto.forEach { Text("✓ $it", color = Ok, style = MaterialTheme.typography.bodySmall) }
                if (todo != null) {
                    Row(Modifier.fillMaxWidth().clickable { vm.toggleTodo(key) }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(key in ui.todoDone, { vm.toggleTodo(key) })
                        Text(todo.substringAfter(" : "), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    }
                } else if (auto.isNotEmpty()) Text("Rien d'autre à faire.", style = MaterialTheme.typography.bodySmall, color = Muted)
            }
        }
        if (missing.isNotEmpty() && ui.dryRun) item {
            Section("Seraient installés") { missing.forEach { Text("• ${it.name}", style = MaterialTheme.typography.bodySmall) } }
        }
        if (missing.isNotEmpty() && !ui.dryRun) item {
            Section("Non installés") {
                missing.forEach { Text("• ${it.name}", style = MaterialTheme.typography.bodySmall, color = Err) }
                Text("Relance l'installation, ou regarde « À regarder » à l'étape Installation.", style = MaterialTheme.typography.bodySmall, color = Muted)
            }
        }
        item {
            Section("Où sont les choses ?") {
                Text("Jeux : ${ui.romsRoot}/<console>\nBIOS : ${ui.biosRoot}\nPilotes GPU : /storage/emulated/0/Drivers_Turnip", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onOpenTools) { Text("⚙ Outils (catalogue complet, optimisation, réglages)") }
            }
        }
        item { Section("BIOS, clés et firmwares") { ImportCard(vm, ui) } }
        item { Section("Après les premiers lancements") { ReapplyCard(vm, ui) } }
        item { Section("Diagnostic") { DiagnosticCard(vm, ui) } }
        item { Section("Revenir en arrière") { ResetCard(vm, ui) } }
    }
}
