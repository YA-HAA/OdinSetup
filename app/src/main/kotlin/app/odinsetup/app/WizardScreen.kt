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

// 2 — Émulateurs ----------------------------------------------------------------------------
@Composable
private fun EmuRow(vm: AppViewModel, ui: AppUi, e: EmuChoice, star: Boolean) {
    CheckRow(
        e.name + if (star) "  ★ recommandé" else "",
        listOfNotNull(if (star) e.why else null, e.installedVersion?.let { "Installé : $it" } ?: "Non installé").joinToString(" · "),
        e.id in ui.selectedEmus,
    ) { vm.toggleEmu(e.id) }
}

@Composable
private fun EmulatorsStep(vm: AppViewModel, ui: AppUi) {
    val expanded = remember { mutableStateOf(setOf<String>()) }
    val groups = ui.emulators.groupBy { it.group }
    val withReco = groups.filter { (_, l) -> l.any { Reco.isRecommendedEmu(it.id, ui.active) } }
    val others = groups.filter { (g, _) -> g !in withReco.keys }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Pour chaque console, l'émulateur ★ est celui qu'on conseille. Les autres sont des alternatives, décochées par défaut.", style = MaterialTheme.typography.bodyMedium)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(vm::applyRecommendedEmus) { Text("★ Recommandé") }
                OutlinedButton({ vm.selectEmus(ui.emulators.map { it.id }) }) { Text("Tout") }
                OutlinedButton({ vm.selectEmus(emptyList()) }) { Text("Aucun") }
            }
            Text("${ui.selectedEmus.size} sélectionné(s)", style = MaterialTheme.typography.labelMedium, color = Muted)
        }
        if (ui.emulators.isEmpty()) item { Text("Chargement du catalogue…") }
        withReco.forEach { (g, list) ->
            item(key = g.name) {
                Section(g.label) {
                    val (reco, alt) = list.partition { Reco.isRecommendedEmu(it.id, ui.active) }
                    reco.forEach { EmuRow(vm, ui, it, star = true) }
                    if (alt.isNotEmpty()) {
                        val open = g.name in expanded.value
                        TextButton({ expanded.value = if (open) expanded.value - g.name else expanded.value + g.name }) {
                            Text((if (open) "▾ " else "▸ ") + "Autres choix (${alt.size})")
                        }
                        if (open) alt.forEach { EmuRow(vm, ui, it, star = false) }
                    }
                }
            }
        }
        if (others.isNotEmpty()) item(key = "others") {
            val open = "others" in expanded.value
            Section("Autres consoles et outils", "Pas de recommandation : à installer seulement si tu en as besoin.") {
                TextButton({ expanded.value = if (open) expanded.value - "others" else expanded.value + "others" }) {
                    Text((if (open) "▾ Masquer" else "▸ Afficher") + " (${others.values.sumOf { it.size }})")
                }
                if (open) others.forEach { (g, list) ->
                    Text(g.label, style = MaterialTheme.typography.titleSmall)
                    list.forEach { EmuRow(vm, ui, it, star = false) }
                }
            }
        }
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
            Section("2. Dossiers à analyser (source)", "Les fichiers non rangés trouvés ici te seront proposés à la dernière étape, un par un si besoin.") {
                ui.scanRoots.forEach { r ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(r, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton({ vm.removeScanRoot(r) }) { Text("Retirer") }
                    }
                }
                if (ui.scanRoots.isEmpty()) Text("Aucun dossier : le tri des ROMs sera sauté.", color = Muted)
                Button({ sourcePicker.launch(null) }) { Text("+ Ajouter un dossier source") }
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
        item { Choice("Ratio rétro", AspectChoice.entries, ui.aspect, { it.label }, Reco.aspect, vm::setAspect) }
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
        item { ThemePreview(ui.menuTheme) }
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
    val pct = (ui.progress * 100).toInt()
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
            ui.romBusy?.let { Text(it, color = MaterialTheme.colorScheme.primary); LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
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
    val todo = ui.emulators.filter { it.id in ui.selectedEmus && it.installedVersion != null }.mapNotNull { Reco.afterInstall[it.id] }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Installation terminée ✓", style = MaterialTheme.typography.headlineSmall, color = Ok) }
        item {
            Section("À faire dans les émulateurs", "Ce que l'appli ne peut pas faire à ta place (fichiers qui t'appartiennent, choix au premier lancement).") {
                if (todo.isEmpty()) Text("Rien de particulier.", color = Muted)
                todo.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
            }
        }
        item {
            Section("Et ensuite ?") {
                Text("Les outils (catalogue complet, optimisation, réglages) restent accessibles avec « ⚙ Outils ».", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onOpenTools) { Text("Ouvrir les outils") }
            }
        }
        item { Section("Revenir en arrière") { ResetCard(vm, ui) } }
    }
}
