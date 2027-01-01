package app.odinsetup.app

import app.odinsetup.app.logic.*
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
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.odinsetup.booster.ShizukuShell

/** Bloc de l'écran Optimisation : un titre, une explication courte, puis ses boutons. */
@Composable
private fun Block(title: String, note: String, content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Skin.surface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, color = Skin.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(note, color = Skin.muted, fontSize = 13.sp, lineHeight = 17.sp)
        content()
    }
}

/** Atelier › Optimisation : préparer Android pour le jeu, et tout remettre comme avant. */
@Composable
fun BoosterScreen(vm: AppViewModel = viewModel()) {
    val ui by vm.ui.collectAsState()
    val frozen = remember { mutableStateMapOf<String, Boolean>() }
    val ready = ui.shizuku == ShizukuShell.State.READY

    LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(
                when (ui.shizuku) {
                    ShizukuShell.State.READY -> "Shizuku prêt · profil ${ui.active?.title ?: "?"} · ${ui.active?.refreshHz?.toInt() ?: 120} Hz"
                    ShizukuShell.State.NO_PERMISSION -> "Shizuku est lancé mais attend ta permission (Réglages, Démarrage et Shizuku)"
                    ShizukuShell.State.NOT_RUNNING -> "Shizuku n'est pas démarré (Réglages, Démarrage et Shizuku)"
                },
                color = if (ready) Skin.ok else Skin.warn, fontSize = 14.sp, fontWeight = FontWeight.Medium,
            )
        }
        item {
            Block("Avant de jouer", "Règle l'écran sur sa fréquence la plus haute, coupe les animations d'Android, passe en mode performance et empêche la mise en veille des émulateurs.") {
                SkinButton("Appliquer le Booster", primary = true, modifier = Modifier.fillMaxWidth()) { if (ready) vm.setup.boostNow() }
                SkinButton("Nettoyer la mémoire maintenant", modifier = Modifier.fillMaxWidth()) { if (ready) vm.setup.killRam() }
            }
        }
        item {
            Block("Revenir en arrière", "Remet Android comme il était avant le Booster, ou rend aux émulateurs leurs réglages d'avant (fichiers .bak).") {
                SkinButton("Restaurer les valeurs d'origine", modifier = Modifier.fillMaxWidth()) { if (ready) vm.setup.restoreOriginal() }
                SkinButton("Restaurer les configs d'émulateurs", modifier = Modifier.fillMaxWidth()) { if (ready) vm.setup.restoreConfigBackups() }
            }
        }
        item {
            Block("Applis mises en veille", "Cinq applis du système, pas une de plus, peuvent être gelées pour libérer de la mémoire. C'est réversible ; les paquets com.ayn.* et com.qualcomm.* ne sont jamais touchés.") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Switch(ui.allowDebloat, vm.settings::setAllowDebloat)
                    Text("Autoriser la mise en veille", color = Skin.text, fontSize = 14.sp)
                }
                vm.setup.debloatItems.forEach { d ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(d.label + if (d.warning.isNotBlank()) "\n${d.warning}" else "", Modifier.weight(1f), color = Skin.soft, fontSize = 13.sp, lineHeight = 17.sp)
                        Switch(frozen[d.pkg] == true, { on -> frozen[d.pkg] = on; vm.setup.setDebloat(d.pkg, on) }, enabled = ready && ui.allowDebloat)
                    }
                }
            }
        }
        item { ResetCard(vm, ui) }
        items(ui.boosterLines) { l -> Text(l.text, color = if (l.error) Color(0xFFFF7A7A) else Skin.soft, fontSize = 12.5.sp, lineHeight = 16.sp) }
        item { androidx.compose.foundation.layout.Spacer(Modifier.padding(6.dp)) }
    }
}
