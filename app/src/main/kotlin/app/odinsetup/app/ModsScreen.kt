package app.odinsetup.app

import app.odinsetup.app.logic.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.odinsetup.autosetup.RomSystems
import app.odinsetup.catalog.ModCatalog
import app.odinsetup.catalog.ModSource
import app.odinsetup.catalog.OnlineLists
import app.odinsetup.library.CheatBook
import app.odinsetup.library.Game

private fun kindIcon(kind: String): Int = when (kind) {
    "traductions" -> R.drawable.ic_m_translate
    "images" -> R.drawable.ic_m_desktop_windows
    "textures" -> R.drawable.ic_m_texture
    "triche" -> R.drawable.ic_m_casino
    "ecran" -> R.drawable.ic_m_image
    else -> R.drawable.ic_m_extension
}

private const val PATCHES = "Mes patchs"
private const val CHEATS = "Mes triches"

/**
 * Découvrir › Mods et packs. Deux choses que l'appli fait elle-même : appliquer un patch sur une copie d'un jeu, et allumer des codes de triche
 * dans RetroArch. Puis les bonnes adresses, rayon par rayon, celles qui servent aux consoles de l'utilisateur d'abord.
 */
@Composable
internal fun ModsScreen(vm: AppViewModel, ui: AppUi) {
    var tab by rememberSaveable { mutableStateOf("Tout") }
    var patching by remember { mutableStateOf<PatchFile?>(null) }
    var cheating by remember { mutableStateOf(false) }
    LaunchedEffect(ui.directFiles) { vm.patches.loadPatches() }
    val byPath = remember(ui.library) { ui.library.associateBy { it.path } }
    val mine = remember(ui.library) { ui.library.map { it.system }.toSet() }
    val kind = ModCatalog.kinds.entries.firstOrNull { it.value == tab }?.key
    val sources = remember(ui.mods, kind, mine) { ModCatalog.pick(kind, mine) }
    // Une console dont aucun jeu ne passe par RetroArch n'a pas de codes ici : un seul essai par console suffit à le savoir.
    val cheatSystems = remember(ui.library, ui.emulators) { ui.library.distinctBy { it.system }.filter { runCatching { vm.cheats.cheatsPossible(it) }.getOrDefault(false) }.map { it.system }.toSet() }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "tete") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (listOf("Tout", PATCHES, CHEATS) + ModCatalog.kinds.values).forEach { t -> Pill(t, tab == t, false) { tab = t } }
                }
            }
        }
        if (tab == "Tout" || tab == PATCHES) {
            item(key = "patchs") {
                SkinBlock("Appliquer un patch", "Pose un fichier .ips, .bps ou .ups dans OdinSetup/Patchs. L'appli retrouve le jeu, vérifie sa version et patche une copie : ton fichier d'origine ne bouge pas.", R.drawable.ic_m_extension) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        SkinButton(if (ui.patchBusy) "Recherche…" else "Chercher mes patchs", primary = ui.patches.isNotEmpty()) { vm.patches.loadPatches() }
                        SkinNote(if (ui.patches.isEmpty()) "aucun pour l'instant" else if (ui.patches.size == 1) "1 trouvé" else "${ui.patches.size} trouvés")
                    }
                    ui.patchMsg?.let { SkinNote(it, Skin.blue) }
                }
            }
            items(ui.patches, key = { "p" + it.path }) { p ->
                val game = p.target?.let { byPath[it] }
                ModCard(
                    R.drawable.ic_m_extension, p.name, if (game != null) "Pour ${game.title} · ${game.systemLabel}" else "Jeu non reconnu : choisis-le toi-même.",
                    if (p.sourceSize != null) "La version du jeu sera vérifiée." else "Ce format ne dit pas pour quelle version il est fait.", warn = game == null,
                ) {
                    if (game != null) SkinButton("Appliquer", primary = true) { vm.patches.applyPatch(p, game.path) }
                    SkinButton(if (game != null) "Un autre jeu" else "Choisir le jeu", primary = game == null) { patching = p }
                }
            }
            items(ui.patched.entries.toList(), key = { "d" + it.key }) { (path, patch) ->
                ModCard(R.drawable.ic_m_check_circle, path.substringAfterLast('/').substringBeforeLast('.'), "Copie patchée avec $patch", if (path in byPath) "Dans ta bibliothèque." else "Le fichier n'est plus là.", warn = path !in byPath) {
                    byPath[path]?.let { g -> SkinButton("Ouvrir sa fiche") { vm.library.openFiche(g) } }
                    SkinButton("Retirer la copie") { vm.patches.removePatched(path) }
                }
            }
        }
        if (tab == "Tout" || tab == CHEATS) {
            item(key = "triches") {
                SkinBlock(
                    "Codes de triche", "Vies infinies, niveaux ouverts, objets… L'appli cherche les codes du jeu, tu allumes ceux que tu veux, RetroArch les applique au lancement.", R.drawable.ic_m_casino,
                ) {
                    if (cheatSystems.isEmpty()) SkinNote("Il faut un jeu rétro lancé par RetroArch (Game Boy, NES, Super Nintendo, Mega Drive…).")
                    else SkinButton("Choisir un jeu", primary = true) { cheating = true }
                }
            }
            items(ui.cheatGames.mapNotNull { byPath[it] }, key = { "t" + it.path }) { g ->
                ModCard(R.drawable.ic_m_casino, g.title, g.systemLabel, "Des codes sont allumés pour ce jeu.") {
                    SkinButton("Modifier") { vm.cheats.openCheats(g) }
                    SkinButton("Tout éteindre") { vm.cheats.removeCheats(g) }
                }
            }
        }
        if (tab == "Tout" || kind != null) {
            if (kind == null) item(key = "adresses") {
                Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Les bonnes adresses", color = Skin.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    SkinNote(if (mine.isEmpty()) "Chaque bouton ouvre la page de l'auteur." else "Celles de tes consoles d'abord. Chaque bouton ouvre la page de l'auteur.")
                }
            }
            items(sources, key = { "s" + it.id }) { m -> SourceCard(m, mine) }
        }
        item(key = "fin") { Box(Modifier.height(14.dp)) }
    }

    patching?.let { p -> GamePicker("Jeu à patcher", ui.library.filter { it.system != RomSystems.PORTS }, { patching = null }) { patching = null; vm.patches.applyPatch(p, it.path) } }
    if (cheating) GamePicker("Pour quel jeu ?", ui.library.filter { it.system in cheatSystems }, { cheating = false }) { cheating = false; vm.cheats.openCheats(it) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModCard(icon: Int, title: String, sub: String, note: String? = null, warn: Boolean = false, isNew: Boolean = false, actions: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Skin.surface).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background((if (warn) Skin.warn else Skin.accent).copy(alpha = 0.13f)), contentAlignment = Alignment.Center) { Picto(icon, if (warn) Skin.warn else Skin.accent, 22.dp) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(title, Modifier.weight(1f, fill = false), color = Skin.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (isNew) Text("Nouveau", color = Skin.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(sub, color = Skin.soft, fontSize = 13.5.sp, lineHeight = 18.sp)
                if (note != null) Text(note, color = if (warn) Skin.warn else Skin.muted, fontSize = 12.5.sp, lineHeight = 16.5.sp)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
    }
}

@Composable
private fun SourceCard(m: ModSource, mine: Set<String>) {
    val uri = LocalUriHandler.current
    // Les consoles de l'utilisateur que cette adresse concerne ; s'il n'en a aucune, toutes celles qu'elle couvre.
    val yours = m.systems.filter { it in mine }
    val labels = (yours.ifEmpty { m.systems }).map { RomSystems.label(it) }
    val consoles = labels.take(4).joinToString(", ") + if (labels.size > 4) " et ${labels.size - 4} autres" else ""
    ModCard(
        kindIcon(m.kind), m.name, m.about, listOfNotNull(consoles.takeIf { it.isNotBlank() }?.let { if (yours.isNotEmpty() || mine.isEmpty()) it else "$it (pas dans ta bibliothèque)" }, m.how.takeIf { it.isNotBlank() }).joinToString("\n"),
        isNew = OnlineLists.isNew(m.added),
    ) { SkinButton("Ouvrir la page") { runCatching { uri.openUri(m.url) } } }
}

/** Choisir un jeu de la bibliothèque, avec une case pour le chercher. */
@Composable
internal fun GamePicker(title: String, games: List<Game>, onClose: () -> Unit, onPick: (Game) -> Unit) {
    var q by remember { mutableStateOf("") }
    val shown = remember(q, games) { games.filter { q.isBlank() || it.title.contains(q.trim(), ignoreCase = true) }.sortedBy { it.title.lowercase() } }
    AlertDialog(
        onDismissRequest = onClose, title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Chercher un jeu") })
                LazyColumn(Modifier.height(320.dp)) {
                    items(shown, key = { it.path }) { g ->
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { onPick(g) }.padding(horizontal = 6.dp, vertical = 8.dp)) {
                            Text(g.title, color = Skin.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(g.systemLabel, color = Skin.muted, fontSize = 12.5.sp)
                        }
                    }
                    if (shown.isEmpty()) item { SkinNote("Aucun jeu à ce nom.") }
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text("Annuler") } },
    )
}

/** Codes de triche d'un jeu : la liste, un interrupteur par code, et l'avertissement quand elle est faite pour une autre version du jeu. */
@Composable
internal fun CheatsDialog(vm: AppViewModel, c: CheatUi) {
    var q by remember(c.list) { mutableStateOf("") }
    val shown = remember(q, c.cheats) { if (q.isBlank()) c.cheats else c.cheats.filter { it.name.contains(q.trim(), ignoreCase = true) } }
    AlertDialog(
        onDismissRequest = { vm.cheats.closeCheats() }, title = { Text("Codes de triche") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SkinNote(c.game.title + if (c.on.isNotEmpty()) " · ${nb(c.on.size, "allumé")}" else "", Skin.text)
                if (c.lists.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    c.lists.take(8).forEach { l -> Pill(CheatBook.label(l), c.list == l, true) { vm.cheats.pickCheatList(l) } }
                }
                c.list?.takeIf { CheatBook.otherRegion(c.game.baseName, it) }?.let { SkinNote("Ces codes sont faits pour une autre version du jeu (${CheatBook.label(it)}) : certains ne marcheront pas.", Skin.warn) }
                c.error?.let { SkinNote(it, Skin.warn) }
                if (c.busy && c.cheats.isEmpty()) SkinNote("Recherche des codes…")
                if (c.cheats.size > 12) OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Chercher parmi ${c.cheats.size} codes") })
                if (c.cheats.isNotEmpty()) LazyColumn(Modifier.height(300.dp)) {
                    items(shown, key = { it.index }) { code -> CheckLine(code.name, checked = code.index in c.on, enabled = !c.busy) { vm.cheats.toggleCheat(code.index) } }
                }
                if (c.cheats.isNotEmpty()) SkinNote("Un code peut bloquer un jeu ou abîmer une sauvegarde : garde une sauvegarde à part. Appliqués au prochain lancement.")
            }
        },
        confirmButton = { if (c.cheats.isNotEmpty()) TextButton({ vm.cheats.saveCheats() }, enabled = !c.busy && c.changed) { Text("Enregistrer") } },
        dismissButton = { TextButton({ vm.cheats.closeCheats() }) { Text("Fermer") } },
    )
}
