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
import app.odinsetup.booster.ShizukuShell

@Composable
private fun SwitchRow(label: String, note: String?, value: Boolean, onChange: (Boolean) -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(value, onChange); Text(label, Modifier.weight(1f))
        }
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall)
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

    LazyColumn(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Accès privilégié (Shizuku)", style = MaterialTheme.typography.titleMedium) }
        item {
            Text(
                when (ui.shizuku) {
                    ShizukuShell.State.READY -> "Prêt."
                    ShizukuShell.State.NO_PERMISSION -> "Shizuku tourne : appuie sur « Autoriser »."
                    ShizukuShell.State.NOT_RUNNING -> "Shizuku n'est pas démarré. Installe-le (catalogue, onglet Émulateurs ou dépôt officiel), puis démarre-le avec le débogage sans fil ci-dessous."
                },
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(vm::requestShizukuPermission) { Text("Autoriser") }
                OutlinedButton(vm::refreshShizuku) { Text("Revérifier") }
                OutlinedButton({
                    ctx.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }) { Text("Ouvrir Shizuku") }
            }
        }

        item { Text("Assistant débogage sans fil", style = MaterialTheme.typography.titleMedium) }
        item {
            Text(
                "1. Connecte la console au Wi-Fi.\n" +
                    "2. Ouvre les Options développeur (bouton ci-dessous) et active « Débogage sans fil ».\n" +
                    "3. Touche « Associer l'appareil avec un code » : Android affiche un code à 6 chiffres.\n" +
                    "4. Note-le sur le pavé (manette ou tactile), copie-le, puis colle-le dans la fenêtre d'Android ou de Shizuku.\n" +
                    "5. Dans Shizuku, choisis « Démarrer via débogage sans fil ».\n\n" +
                    "L'association elle-même est faite par Android/Shizuku : cette appli ne la réalise pas, elle t'aide à saisir le code.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        item {
            OutlinedButton({
                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("Ouvrir les Options développeur") }
        }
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
        item { Field("Jeton GitHub (optionnel, évite la limite de 60 requêtes/h)", vm.githubToken, vm::setGithubToken) }
        item { Field("URL Raw des profils d'appareil (optionnel)", vm.profilesUrl, vm::setProfilesUrl) }
        item { OutlinedButton(vm::refreshProfiles) { Text("Actualiser les profils depuis l'URL") } }
        ui.message?.let { m -> item { Text(m, color = MaterialTheme.colorScheme.primary) } }
    }
}
