package app.odinsetup.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Dossier Gaming : tes BIOS, clés et firmwares rangés par émulateur, importés d'un coup. */
@Composable
fun ImportCard(vm: AppViewModel, ui: AppUi) {
    var perms by remember { mutableStateOf(true) }
    var host by remember { mutableStateOf(vm.lanHost) }
    var code by remember { mutableStateOf("") }
    var url by remember { mutableStateOf(vm.restoreUrl) }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    val busy = ui.importRunning || ui.running || ui.resetting || ui.reapplyRunning
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Mon dossier Gaming", style = MaterialTheme.typography.titleMedium)
        Text(
            "Copie ton dossier de sauvegarde dans ${ui.gamingRoot} (un sous-dossier par émulateur : Duckstation, NetherSX2, Eden, Cemu, Flycast, retroarch, Vita3K, aPS3e). L'import range chaque BIOS, clé et firmware au bon endroit, sans rien écraser. L'appli ne fournit aucun de ces fichiers.",
            style = MaterialTheme.typography.bodySmall,
        )
        Text("Récupérer depuis mon PC", style = MaterialTheme.typography.titleSmall)
        Text(
            "Sur le PC, double-clique Servir_Gaming.pyw (dossier tools du projet), clique Démarrer, puis recopie l'adresse et le code. Les deux appareils doivent être sur le même Wi-Fi. Tout est téléchargé, rangé et importé d'un coup.",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedTextField(host, { host = it }, label = { Text("Adresse (ex. 192.168.1.23:8765)") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            code, { code = it.filter(Char::isDigit).take(6) }, label = { Text("Code à 6 chiffres") }, singleLine = true, enabled = !busy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth(),
        )
        Button({ vm.fetchFromPc(host, code, perms) }, enabled = !busy && host.isNotBlank() && code.length == 6) { Text("Récupérer depuis mon PC et importer") }
        Text("Restaurer depuis mon lien", style = MaterialTheme.typography.titleSmall)
        Text(
            "Mets une seule fois ta sauvegarde Gaming en .zip chez toi (Nextcloud/WebDAV, serveur perso, NAS…), puis colle le lien direct ici : tout est téléchargé, rangé et importé sans rien écraser. L'appli ne fournit et ne cherche aucun BIOS, clé ni firmware. Identifiant et mot de passe sont facultatifs et jamais enregistrés.",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedTextField(url, { url = it }, label = { Text("Lien direct vers le .zip (https)") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(user, { user = it }, label = { Text("Identifiant (facultatif)") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            pass, { pass = it }, label = { Text("Mot de passe (facultatif)") }, singleLine = true, enabled = !busy,
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
        )
        Button({ vm.restoreFromUrl(url, user, pass, perms) }, enabled = !busy && url.isNotBlank()) { Text("Restaurer depuis mon lien et importer") }
        Text("Ou copie le dossier par USB, puis :", style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(perms, { perms = it }, enabled = !busy)
            Text("Accorder aussi l'accès aux fichiers et les notifications aux émulateurs (micro et caméra pour Azahar)", style = MaterialTheme.typography.bodySmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(vm::createGamingTree, enabled = !busy) { Text("Créer les dossiers") }
            Button({ vm.importGaming(perms) }, enabled = !busy) { Text(if (ui.importRunning) "Import en cours…" else "Importer") }
        }
        if (ui.importRunning) {
            val f = ui.importProgress
            if (f != null) {
                Text("${(f * 100).toInt()} %" + (ui.importItem?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth())
            } else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        ui.importLog.forEach { l ->
            Text(l.text, color = if (l.error) Color(0xFFFF6B6B) else Color(0xFFD0D0D8), style = MaterialTheme.typography.bodySmall)
        }
    }
}
