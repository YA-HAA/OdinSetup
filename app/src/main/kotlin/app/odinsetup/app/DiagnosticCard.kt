package app.odinsetup.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Bouton « Diagnostic » : génère un rapport à copier ou partager. Lecture seule, rien n'est modifié. */
@Composable
fun DiagnosticCard(vm: AppViewModel, ui: AppUi) {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Diagnostic", style = MaterialTheme.typography.titleMedium)
        Text(
            "Relève où chaque émulateur range ses fichiers, si les réglages de l'assistant y sont toujours, et l'état de ton installation. Rien n'est modifié. Les noms de tes jeux ne sont pas listés, mais relis le rapport avant de le partager.",
            style = MaterialTheme.typography.bodySmall,
        )
        Button(vm::runDiagnostic, enabled = !ui.diagRunning && !ui.running && !ui.resetting) {
            Text(if (ui.diagRunning) "Diagnostic en cours…" else "Lancer le diagnostic")
        }
        if (ui.diagRunning) {
            val f = ui.diagProgress ?: 0f
            Text("${(f * 100).toInt()} %" + (ui.diagItem?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth())
        }
        ui.diagReport?.let {
            var note by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
            androidx.compose.material3.OutlinedTextField(note, { note = it }, label = { Text("Note pour Claude (facultatif)") }, modifier = Modifier.fillMaxWidth())
            Button({ vm.sendDiagnostic(note) }, enabled = !ui.diagSending) { Text(if (ui.diagSending) "Envoi…" else "Envoyer à Claude (GitHub)") }
            ui.diagSent?.let { m -> Text(m, style = MaterialTheme.typography.bodySmall) }
        }
        ui.diagReport?.let { report ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({
                    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Diagnostic Odin Setup", report))
                    Toast.makeText(ctx, "Rapport copié", Toast.LENGTH_SHORT).show()
                }) { Text("Copier") }
                OutlinedButton({
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report)
                    ctx.startActivity(Intent.createChooser(send, "Partager le diagnostic"))
                }) { Text("Partager") }
            }
            Text(
                report, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(rememberScrollState()),
            )
        }
    }
}
