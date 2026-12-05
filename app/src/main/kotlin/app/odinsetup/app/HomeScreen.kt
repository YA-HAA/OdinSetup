package app.odinsetup.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.odinsetup.autosetup.AspectChoice
import app.odinsetup.autosetup.ConfirmButton
import app.odinsetup.autosetup.MenuTheme
import app.odinsetup.autosetup.ShaderChoice
import coil.compose.SubcomposeAsyncImage

@Composable
private fun <T> Choice(title: String, options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        options.chunked(2).forEach { rowOpts ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowOpts.forEach { o ->
                    FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(label(o)) })
                }
            }
        }
    }
}

@Composable
fun DeviceIllustration(profileId: String, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val handheld = profileId.contains("odin")
        if (handheld) {
            drawRoundRect(Color(0xFF2B2F3A), Offset(size.width * 0.05f, size.height * 0.2f), Size(size.width * 0.9f, size.height * 0.6f), CornerRadius(24f))
            drawRoundRect(Color(0xFF05070B), Offset(size.width * 0.25f, size.height * 0.26f), Size(size.width * 0.5f, size.height * 0.48f), CornerRadius(8f))
            drawCircle(Color(0xFF6EA8FF), size.height * 0.07f, Offset(size.width * 0.14f, size.height * 0.4f))
            drawCircle(Color(0xFF6EA8FF), size.height * 0.07f, Offset(size.width * 0.86f, size.height * 0.6f))
        } else {
            val w = size.width * 0.3f
            drawRoundRect(Color(0xFF2B2F3A), Offset((size.width - w) / 2f, size.height * 0.05f), Size(w, size.height * 0.9f), CornerRadius(24f))
            drawRoundRect(Color(0xFF05070B), Offset((size.width - w) / 2f + 6f, size.height * 0.1f), Size(w - 12f, size.height * 0.8f), CornerRadius(14f))
        }
    }
}

@Composable
private fun DeviceCard(ui: AppUi, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val repo = remember { DeviceProfileRepository(ctx) }
    val p = ui.active
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF14161B)).clickable(onClick = onClick).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        val fallback: @Composable () -> Unit = { DeviceIllustration(p?.id.orEmpty(), Modifier.size(96.dp)) }
        val model: String? = p?.imageAsset?.takeIf { repo.assetExists(it) }?.let { "file:///android_asset/$it" } ?: p?.imageUrl
        Box(Modifier.size(96.dp)) {
            if (model == null) fallback()
            else SubcomposeAsyncImage(model, p?.title, Modifier.size(96.dp), loading = { fallback() }, error = { fallback() })
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(p?.title ?: "Appareil inconnu", style = MaterialTheme.typography.titleMedium)
            Text(p?.subtitle.orEmpty(), style = MaterialTheme.typography.bodySmall)
            Text(ui.info.displayName, style = MaterialTheme.typography.bodyMedium)
            Text(ui.info.socLabel, style = MaterialTheme.typography.bodySmall)
            if (ui.info.marketName.isNotBlank()) Text("Modèle : ${ui.info.manufacturer} ${ui.info.model}", style = MaterialTheme.typography.labelSmall, color = Color(0xFF8A8A94))
            Text(
                if (ui.gamepadConnected) "Manette : ${ui.controllers.first()}" else "Manette : aucune détectée",
                style = MaterialTheme.typography.bodySmall,
                color = if (ui.gamepadConnected) Color(0xFF43A047) else Color(0xFFB0B0BA),
            )
            Text(if (ui.manualProfileId != null) "Profil choisi à la main · toucher pour changer" else "Profil détecté · toucher pour changer", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
fun HomeScreen(vm: AppViewModel = viewModel()) {
    val ui by vm.ui.collectAsState()
    var picker by remember { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { DeviceCard(ui) { picker = true } }
        item { ShizukuSetupCard(vm, ui, compact = true) }

        item {
            Choice("Contrôles", ControlMode.entries, ui.controlMode, { it.label }, vm::setControlMode)
            Text(
                if (ui.touchOverlays) "Les boutons tactiles des émulateurs resteront affichés." else "Les boutons tactiles seront masqués (input_overlay_enable = false).",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        item { Choice("Ratio rétro", AspectChoice.entries, ui.aspect, { it.label }, vm::setAspect) }
        item { AspectPreview(ui.aspect) }
        item { Choice("Bouton Valider", ConfirmButton.entries, ui.confirm, { it.label }, vm::setConfirm) }
        item { ButtonsPreview(ui.confirm) }
        item { Choice("Shader RetroArch par défaut", ShaderChoice.entries, ui.shader, { it.label }, vm::setShader) }
        item { ShaderPreview(ui.shader) }
        item { UpscalePreview(ui.upscale) }
        item { Choice("Thème du menu RetroArch", MenuTheme.entries, ui.menuTheme, { it.label }, vm::setMenuTheme) }
        item { ThemePreview(ui.menuTheme) }

        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(ui.dryRun, vm::setDryRun)
                Text("Mode test : n'écrit rien, décrit seulement")
            }
        }
        item {
            Button(onClick = vm::runAutoSetup, enabled = !ui.running, modifier = Modifier.fillMaxWidth().height(64.dp)) {
                Text("LANCER L'AUTO-SETUP COMPLET", style = MaterialTheme.typography.titleMedium)
            }
            if (ui.running) OutlinedButton(onClick = vm::cancelAutoSetup, modifier = Modifier.fillMaxWidth()) { Text("Arrêter") }
        }
        if (ui.running || ui.log.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(ui.stepTitle, style = MaterialTheme.typography.titleSmall)
                    LinearProgressIndicator(progress = { ui.progress }, modifier = Modifier.fillMaxWidth())
                }
            }
            items(ui.log) { l -> Text(l.text, color = if (l.error) Color(0xFFFF6B6B) else Color(0xFFD0D0D8), style = MaterialTheme.typography.bodySmall) }
        }
        ui.message?.let { m -> item { Text(m, style = MaterialTheme.typography.bodyMedium, color = Color(0xFF6EA8FF)) } }
        if (ui.log.isNotEmpty()) item {
            val ctx = LocalContext.current
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({
                    (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                        .setPrimaryClip(android.content.ClipData.newPlainText("Journal Odin Setup", vm.logText()))
                    android.widget.Toast.makeText(ctx, "Journal copié", android.widget.Toast.LENGTH_SHORT).show()
                }) { Text("Copier le journal") }
                OutlinedButton({
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(android.content.Intent.EXTRA_TEXT, vm.logText())
                    ctx.startActivity(android.content.Intent.createChooser(send, "Partager le journal"))
                }) { Text("Partager") }
            }
        }
        item { OutlinedButton(onClick = vm::undoRomMove, modifier = Modifier.fillMaxWidth()) { Text("Annuler le dernier tri de ROMs") } }
    }

    if (picker) {
        AlertDialog(
            onDismissRequest = { picker = false },
            confirmButton = { TextButton({ picker = false }) { Text("Fermer") } },
            dismissButton = { TextButton({ vm.clearManualProfile(); picker = false }) { Text("Revenir à la détection auto") } },
            title = { Text("Profil de l'appareil") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ui.profiles.forEach { p ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .background(if (p.id == ui.active?.id) Color(0xFF22304A) else Color(0xFF1A1C22))
                                .clickable { vm.pickProfile(p.id); picker = false }.padding(8.dp),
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

    ui.romPlan?.let { plan ->
        AlertDialog(
            onDismissRequest = vm::dismissRomPlan,
            title = { Text("Plan de tri des ROMs") },
            text = {
                LazyColumn(Modifier.height(320.dp)) {
                    item { Text("${plan.moves.size} ROM(s), ${plan.biosMoves.size} BIOS. Rien n'est écrasé ni supprimé ; ${plan.ambiguous.size} fichier(s) ambigus (.iso, .bin, .cue, .chd, .img) restent en place.", style = MaterialTheme.typography.bodySmall) }
                    items(plan.moves + plan.biosMoves) { m -> Text("${m.from.substringAfterLast('/')}  →  ${m.to.substringBeforeLast('/').substringAfterLast('/')}", style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = { TextButton(vm::confirmRomMove) { Text("Déplacer") } },
            dismissButton = { TextButton(vm::dismissRomPlan) { Text("Ne rien déplacer") } },
        )
    }
}
