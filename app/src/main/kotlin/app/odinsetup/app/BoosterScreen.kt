package app.odinsetup.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.odinsetup.booster.ShizukuShell

@Composable
fun BoosterScreen(vm: AppViewModel = viewModel()) {
    val ui by vm.ui.collectAsState()
    val frozen = remember { mutableStateMapOf<String, Boolean>() }
    val ready = ui.shizuku == ShizukuShell.State.READY

    LazyColumn(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(
                when (ui.shizuku) {
                    ShizukuShell.State.READY -> "Shizuku : prêt"
                    ShizukuShell.State.NO_PERMISSION -> "Shizuku : lancé, permission à accorder (onglet Réglages)"
                    ShizukuShell.State.NOT_RUNNING -> "Shizuku : non démarré (onglet Réglages)"
                },
                color = if (ready) Color(0xFF43A047) else Color(0xFFFFB74D), style = MaterialTheme.typography.titleSmall,
            )
        }
        item { Text("Profil actif : ${ui.active?.title ?: "?"} · ${ui.active?.refreshHz?.toInt() ?: 120} Hz", style = MaterialTheme.typography.bodyMedium) }
        item { Button(vm::boostNow, Modifier.fillMaxWidth(), enabled = ready) { Text("Appliquer le Booster (écran, animations, performance, Doze, batterie)") } }
        item { OutlinedButton(vm::killRam, Modifier.fillMaxWidth(), enabled = ready) { Text("Nettoyer la RAM maintenant") } }
        item { OutlinedButton(vm::restoreOriginal, Modifier.fillMaxWidth(), enabled = ready) { Text("Restaurer les valeurs d'origine") } }
        item { OutlinedButton(vm::restoreConfigBackups, Modifier.fillMaxWidth(), enabled = ready) { Text("Restaurer les configs d'émulateurs (.bak)") } }

        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(ui.allowDebloat, vm::setAllowDebloat)
                Text("allow_debloat : autoriser le gel de paquets (réversible)")
            }
            Text("Liste fermée de 5 paquets. Les paquets com.ayn.* et com.qualcomm.* ne sont jamais touchés.", style = MaterialTheme.typography.bodySmall)
        }
        items(vm.debloatItems) { d ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(d.label + if (d.warning.isNotBlank()) "\n${d.warning}" else "", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                Switch(frozen[d.pkg] == true, { on -> frozen[d.pkg] = on; vm.setDebloat(d.pkg, on) }, enabled = ready && ui.allowDebloat)
            }
        }
        item { androidx.compose.foundation.layout.Spacer(Modifier.padding(4.dp)) }
        item { ResetCard(vm, ui) }
        items(ui.boosterLines) { l -> Text(l.text, color = if (l.error) Color(0xFFFF6B6B) else Color(0xFFD0D0D8), style = MaterialTheme.typography.bodySmall) }
    }
}
