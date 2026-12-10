package app.odinsetup.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
private fun SwitchRow(label: String, note: String?, value: Boolean, onChange: (Boolean) -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(value, onChange); Text(label, Modifier.weight(1f))
        }
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall)
    }
}

/** Une ligne de choix exclusifs : le choix actif est plein, les autres sont contourés. */
@Composable
private fun ChoiceRow(label: String, options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((key, text) in options) {
                if (key == selected) Button({ onPick(key) }) { Text(text) } else OutlinedButton({ onPick(key) }) { Text(text) }
            }
        }
    }
}

@Composable
private fun Field(label: String, initial: String, onSave: (String) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    OutlinedTextField(v, { v = it; onSave(it) }, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth())
}

/** Pavé numérique : sert à noter le code d'association à 6 chiffres affiché par Android, puis à le copier. */
@Composable
private fun Keypad(code: String, onChange: (String) -> Unit) {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(code.padEnd(6, '·').toCharArray().joinToString(" "), style = MaterialTheme.typography.headlineMedium)
        listOf("123", "456", "789").forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { d -> Button({ if (code.length < 6) onChange(code + d) }, Modifier.weight(1f).height(48.dp)) { Text(d.toString()) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton({ onChange(code.dropLast(1)) }, Modifier.weight(1f).height(48.dp)) { Text("⌫") }
            Button({ if (code.length < 6) onChange(code + "0") }, Modifier.weight(1f).height(48.dp)) { Text("0") }
            OutlinedButton({
                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("code", code))
            }, Modifier.weight(1f).height(48.dp), enabled = code.length == 6) { Text("Copier") }
        }
    }
}

@Composable
fun SettingsScreen(vm: AppViewModel = viewModel()) {
    val ui by vm.ui.collectAsState()
    val ctx = LocalContext.current
    var code by remember { mutableStateOf("") }

    androidx.compose.runtime.LaunchedEffect(Unit) { vm.refreshManualSteps() }
    LazyColumn(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ManualStepsCard(ui.manualSteps, ui.manualBusy, ui.coresTest, ui.coresReport, vm::refreshManualSteps, vm::toggleManualStep, vm::openApp, vm::testCores) }
        item { ShizukuSetupCard(vm, ui) }
        item { ImportCard(vm, ui) }
        item { ReapplyCard(vm, ui) }
        item {
            androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp)) {
                androidx.compose.material3.Text("Vérificateur de BIOS", style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
                androidx.compose.material3.Text("Regarde les noms de fichiers dans ton dossier BIOS. L'appli ne fournit aucun BIOS.", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                androidx.compose.material3.OutlinedButton(vm::checkBios, enabled = !ui.biosChecking) { androidx.compose.material3.Text(if (ui.biosChecking) "Vérification…" else "Vérifier mes BIOS") }
                ui.biosStatus.forEach { b ->
                    androidx.compose.material3.Text(
                        (if (b.present) "✓ " else if (b.optional) "– " else "✗ ") + b.system + " : " + (b.found ?: (if (b.optional) "absent (facultatif)" else "manquant, attendu : " + b.expected)),
                        color = if (b.present) androidx.compose.ui.graphics.Color(0xFF7BD88F) else if (b.optional) androidx.compose.ui.graphics.Color(0xFFD0D0D8) else androidx.compose.ui.graphics.Color(0xFFFF6B6B),
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        item {
            var packUrl by remember { mutableStateOf("") }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Thèmes & Personnalisation", style = MaterialTheme.typography.titleMedium)
                Text("Colle le lien d'une archive .zip de logos de consoles sur GitHub (https://github.com/…). Les logos .svg/.png reconnus (nes, snes, n64, gc, wii, switch, gb, gba, nds, 3ds, psx, ps2, psp, vita, megadrive, dreamcast, saturn, arcade…) sont copiés dans OdinSetup/Assets. Vérifie la licence du pack avant de l'utiliser : rien n'est fourni avec l'appli.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(packUrl, { packUrl = it }, Modifier.fillMaxWidth(), label = { Text("Lien du pack (.zip GitHub)") }, singleLine = true)
                OutlinedButton({ vm.downloadIconPack(packUrl) }, enabled = !ui.iconPackBusy && packUrl.isNotBlank()) { Text(if (ui.iconPackBusy) "En cours…" else "Télécharger les logos de consoles") }
                ui.iconPackMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Ma Bibliothèque", style = MaterialTheme.typography.titleMedium)
                ChoiceRow("Style des supports", listOf("supports" to "Supports", "glass" to "Verre"), if (ui.glassStyle) "glass" else "supports") { vm.setGlassStyle(it == "glass") }
                ChoiceRow("Vue de l'étagère", listOf("carousel" to "Carrousel", "grid" to "Grille", "list" to "Liste"), ui.frontView, vm::setFrontView)
                ChoiceRow("Fond flottant", listOf("none" to "Aucun", "buttons" to "Boutons", "logo" to "Logo", "mix" to "Mélange"), ui.frontBg, vm::setFrontBg)
                Text("Boutons : ronds, croix, triangles et carrés de la manette de la console. Logo : le logo de la console (OdinSetup/Assets), très pâle. Sans logo, la console n'a que les boutons.", style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Images de supports scannées (disques, cartouches)", style = MaterialTheme.typography.titleMedium)
                Text("Sur ton PC, télécharge avec Skraper les images « Support 2D » (support-2D de ScreenScraper) et copie-les sur l'appareil dans OdinSetup/Supports/<console>/ (une image par jeu, au même nom que la ROM, dans un dossier dont le nom contient « support » ou « physicalmedia »). Le dossier ES-DE/downloaded_media est lu aussi. Elles remplacent le dessin du support pour les jeux trouvés.", style = MaterialTheme.typography.bodySmall)
                Field("Dossier des images de supports (dans le stockage)", ui.supportsDir) { vm.setSupportsDir(it) }
                OutlinedButton({ vm.refreshSupports() }) { Text("Chercher les images de supports") }
                ui.supportsMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                Text("Ou télécharge-les directement ici depuis ScreenScraper : une image par jeu de ta bibliothèque, enregistrée sur l'appareil (aucun PC nécessaire). Il faut les identifiants développeur que ScreenScraper donne sur demande (forum screenscraper.fr, section développeurs) ; ton compte ScreenScraper est facultatif et augmente le quota quotidien.", style = MaterialTheme.typography.bodySmall)
                Field("Identifiant développeur ScreenScraper", vm.ssDevId) { vm.setSsDevId(it) }
                Field("Mot de passe développeur ScreenScraper", vm.ssDevPass) { vm.setSsDevPass(it) }
                Field("Ton compte ScreenScraper (facultatif)", vm.ssUser) { vm.setSsUser(it) }
                Field("Mot de passe du compte (facultatif)", vm.ssPass) { vm.setSsPass(it) }
                LaunchedEffect(Unit) { vm.refreshImagesCache() }
                SwitchRow("Vrais disques et cartouches", null, ui.dlSupports, vm::setDlSupports)
                SwitchRow("Photos des consoles", null, ui.dlConsoles, vm::setDlConsoles)
                OutlinedButton({ vm.downloadSupports() }, enabled = !ui.ssBusy) { Text(if (ui.ssBusy) "Téléchargement en cours…" else "Récupérer les images manquantes") }
                OutlinedButton({ vm.downloadSupports(retryMissing = true) }, enabled = !ui.ssBusy) { Text("Réessayer les jeux sans support") }
                OutlinedButton({ vm.redownloadAllImages() }, enabled = !ui.ssBusy) { Text("Tout retélécharger") }
                Text("Place utilisée par les images téléchargées : " + if (ui.imagesCacheKo >= 1024) "%.1f Mo".format(ui.imagesCacheKo / 1024f) else "${ui.imagesCacheKo} Ko", style = MaterialTheme.typography.bodySmall)
                ui.ssMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
        item { DiagnosticCard(vm, ui) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Crédits et licence", style = MaterialTheme.typography.titleMedium)
                Text("Odin Setup est publié sous licence GNU GPL v3.0.", style = MaterialTheme.typography.bodySmall)
                Text("Images de jaquettes : Libretro thumbnails, SteamGridDB, ScreenScraper (chacun garde ses droits). Les dessins de consoles, cartouches et disques sont réalisés dans l'appli. Logos et textures perso : dossier OdinSetup/Assets de ton appareil, sous ta responsabilité.", style = MaterialTheme.typography.bodySmall)
                Text("Inspirations de style : Cartouche (Hakimba), slot. (Baggio94), RetroHrai!.", style = MaterialTheme.typography.bodySmall)
            }
        }
        item { Text("Pavé pour noter le code d'association (optionnel)", style = MaterialTheme.typography.titleSmall) }
        item { Keypad(code) { code = it } }

        item { Text("Auto-setup", style = MaterialTheme.typography.titleMedium) }
        item { SwitchRow("Écrire aussi les clés de config non recoupées", "Activé : les clés non confirmées par la doc sont écrites (sauvegarde .bak faite avant).", ui.applyUnverified, vm::setApplyUnverified) }
        item {
            SwitchRow(
                "Cœurs RetroArch : dossier partagé (expérimental)",
                "Écrit libretro_directory dans retroarch.cfg. Android bloque souvent l'exécution depuis le stockage partagé : si RetroArch ne trouve plus ses cœurs, désactive et utilise « Restaurer les configs » (onglet Optimisation).",
                ui.sharedCoresDir, vm::setSharedCoresDir,
            )
        }
        item { Field("Dépôt de pilotes Turnip (owner/repo)", vm.turnipRepo, vm::setTurnipRepo) }
        item { Field("Filtre regex sur le nom du .zip (ex. 740|a7)", vm.turnipRegex, vm::setTurnipRegex) }
        item {
            androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                androidx.compose.material3.Text("Mise à jour d'Odin Setup", style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
                androidx.compose.material3.Button(vm::selfUpdate, enabled = !ui.selfUpdateRunning && !ui.running) {
                    androidx.compose.material3.Text(if (ui.selfUpdateRunning) "En cours…" else "Vérifier et mettre à jour")
                }
                ui.selfUpdateProgress?.let { f -> androidx.compose.material3.LinearProgressIndicator(progress = { f }, modifier = androidx.compose.ui.Modifier.fillMaxWidth()) }
                ui.selfUpdateMsg?.let { androidx.compose.material3.Text(it, style = androidx.compose.material3.MaterialTheme.typography.bodySmall) }
            }
        }
        item { Field("Jeton GitHub (mises à jour de l'appli, envoi du diagnostic, limite de requêtes)", vm.githubToken, vm::setGithubToken) }
        item { Field("Clé API SteamGridDB (jaquettes Switch et jeux sans jaquette)", vm.steamGridKey, vm::setSteamGridKey) }
        item { Field("URL Raw des profils d'appareil (optionnel)", vm.profilesUrl, vm::setProfilesUrl) }
        item { OutlinedButton(vm::refreshProfiles) { Text("Actualiser les profils depuis l'URL") } }
        ui.message?.let { m -> item { Text(m, color = MaterialTheme.colorScheme.primary) } }
    }
}


/** Guide : tout ce qu'Android oblige à faire à la main, avec le compte des étapes faites et leur vérification. */
@Composable
private fun ManualStepsCard(
    steps: List<app.odinsetup.autosetup.ManualStep>, busy: Boolean, coresTest: String?, coresReport: List<String>,
    onRefresh: () -> Unit, onToggle: (String) -> Unit, onOpen: (String) -> Unit, onTestCores: () -> Unit,
) {
    val required = steps.filter { !it.optional }
    val doneN = required.count { it.done == true }
    val optional = steps.filter { it.optional }
    androidx.compose.material3.Card {
        androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("À faire à la main", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                OutlinedButton(onRefresh, enabled = !busy && coresTest == null) { Text(if (busy) "…" else "Vérifier") }
            }
            if (steps.isEmpty()) Text("Vérification en cours…", style = MaterialTheme.typography.bodySmall)
            else {
                Text(
                    "$doneN/${required.size} étapes obligatoires faites" + (if (optional.isNotEmpty()) " · ${optional.count { it.done == true }}/${optional.size} facultatives" else ""),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (doneN == required.size) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { if (required.isEmpty()) 1f else doneN.toFloat() / required.size }, modifier = Modifier.fillMaxWidth(),
                )
            }
            steps.forEach { st ->
                androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val mark = when { st.done == true -> "✓"; st.optional -> "○"; else -> "•" }
                    Text(
                        "$mark ${st.title}" + (st.sub?.let { " ($it)" } ?: "") + (if (st.optional) " · facultatif" else ""),
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (st.done == true) MaterialTheme.colorScheme.primary else if (st.optional) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                    )
                    if (st.done != true) Text(st.how, style = MaterialTheme.typography.bodySmall)
                    if (st.action == "tester-coeurs" && coresTest != null) {
                        Text("Test en cours : $coresTest (RetroArch s'affiche un instant)", style = MaterialTheme.typography.bodySmall)
                        androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    if (st.action == "tester-coeurs") {
                        if (coresTest == null && coresReport.isEmpty() && st.done != true)
                            Text("Le test lance chaque cœur 4 s : RetroArch passe à l'écran puis l'appli revient d'elle-même (compte ~4 s par cœur).", style = MaterialTheme.typography.bodySmall)
                        coresReport.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        st.pkg?.let { p -> if (st.done != true) OutlinedButton({ onOpen(p) }, enabled = coresTest == null) { Text("Ouvrir") } }
                        if (st.action == "tester-coeurs") OutlinedButton(onTestCores, enabled = coresTest == null) { Text(if (st.done == true) "Relancer le test" else "Tester les cœurs") }
                        // Étapes que l'appli ne sait pas vérifier d'elle-même : c'est toi qui dis quand c'est fait.
                        if (st.id == "autres-dossiers" || (st.id == "retroarch-coeurs" && st.done == true)) {
                            OutlinedButton({ onToggle(st.id) }, enabled = coresTest == null) { Text(if (st.done == true) "Marquer à refaire" else "C'est fait") }
                        }
                    }
                }
            }
        }
    }
}
