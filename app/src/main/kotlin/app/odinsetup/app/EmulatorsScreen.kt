package app.odinsetup.app

import app.odinsetup.app.logic.*
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.odinsetup.booster.ShizukuShell
import app.odinsetup.catalog.CatalogExtras
import app.odinsetup.catalog.ConsoleGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MINE = "Pour tes consoles"
private const val ALL = "Tout"
private const val THERE = "Installés"

/** Le nom sans la précision entre parenthèses (« RetroArch (AArch64) » → « RetroArch »). */
internal fun EmuChoice.shortName(): String = name.substringBefore(" (").ifBlank { name }

/** Un groupe d'applis tout prêt, proposé d'un appui. */
private data class Pack(val name: String, val note: String, val ids: List<String>)

/**
 * Découvrir › Émulateurs : le catalogue, rangé par console. Ce qui sert aux jeux de l'utilisateur d'abord ; une ligne par appli, avec ce qu'elle
 * fait et un seul bouton (installer, mettre à jour ou ouvrir). Toucher la ligne donne le détail.
 */
@Composable
internal fun EmulatorsScreen(vm: AppViewModel, ui: AppUi, onFix: () -> Unit) {
    val systems = remember(ui.library) { ui.library.map { it.system }.toSet() }
    var filter by rememberSaveable { mutableStateOf(MINE) }
    var detail by rememberSaveable { mutableStateOf<String?>(null) }
    var pack by remember { mutableStateOf<Pack?>(null) }
    LaunchedEffect(Unit) { if (ui.appsRemote.isEmpty()) vm.apps.checkAppUpdates() }
    // Les ports ont leur propre onglet, et les dépôts ajoutés à la main le leur : ici, seulement ce qui fait tourner ou accompagne les jeux.
    val apps = remember(ui.emulators) { ui.emulators.filter { it.group != ConsoleGroup.PORTS && it.group != ConsoleGroup.PERSO } }
    val mine = remember(apps, systems) {
        if (systems.isEmpty()) apps.filter { it.recommended }
        else apps.filter { e -> e.group.systems.any { it in systems } || e.recommended && e.group == ConsoleGroup.MULTI }
    }
    val there = apps.filter { it.installedVersion != null }
    val updates = there.filter { vm.apps.appHasUpdate(it) }
    val groups = remember(apps) { ConsoleGroup.entries.filter { g -> apps.any { it.group == g } } }
    val shown = when (filter) { MINE -> mine; ALL -> apps; THERE -> there; else -> apps.filter { it.group.label == filter } }
    val busy = ui.appsBusy != null
    val sections = remember(shown) { shown.groupBy { it.group }.toSortedMap(compareBy { it.ordinal }).toList() }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "tete") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("${nb(there.size, "installée")} sur ${apps.size}", color = Skin.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text(
                            ui.catalogMsg ?: when {
                                ui.catalogBusy -> "Lecture du catalogue…"
                                ui.appsChecking -> "Recherche des nouvelles versions…"
                                else -> "Le catalogue se met à jour tout seul" + (ui.catalogAt?.let { " · relu le " + java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM")) } ?: "")
                            },
                            color = Skin.muted, fontSize = 13.sp, lineHeight = 17.sp,
                        )
                    }
                    SkinButton(if (ui.catalogBusy) "…" else "Actualiser") { vm.catalogue.refreshCatalog() }
                }
                if (ui.shizuku != ShizukuShell.State.READY) SkinBlock("Shizuku n'est pas prêt", "L'appli s'en sert pour installer. Il s'arrête à chaque redémarrage de l'appareil.", R.drawable.ic_m_warning) { SkinButton("Le relancer", primary = true, onClick = onFix) }
                if (updates.isNotEmpty() && !busy) SkinButton("Tout mettre à jour (${updates.size})", primary = true, modifier = Modifier.fillMaxWidth()) { vm.apps.updateApps(emptyList()) }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (listOf(MINE, ALL, THERE) + groups.map { it.label }).forEach { f -> Pill(f, filter == f, false) { filter = f } }
                }
            }
        }
        if (filter == ALL || there.isEmpty() && filter == MINE) item(key = "packs") {
            val packs = listOf(
                Pack("Pack complet", "Un émulateur par console, plus le streaming", CatalogExtras.fullPortal),
                Pack("Rétro seul", "Les émulateurs, sans le reste", CatalogExtras.retroOnly),
                Pack("Streaming et ports", "Jeux du PC à distance et jeux refaits", CatalogExtras.streamingAndPorts),
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                packs.forEach { p ->
                    val left = p.ids.count { id -> ui.emulators.any { it.id == id && it.installedVersion == null } }
                    val shape = RoundedCornerShape(16.dp)
                    Column(
                        Modifier.width(210.dp).focusRing(shape).clip(shape).background(Skin.accent.copy(alpha = 0.13f)).clickable(role = Role.Button) { pack = p }.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(p.name, color = Skin.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text(p.note, color = Skin.muted, fontSize = 12.5.sp, lineHeight = 16.sp, minLines = 2)
                        Text(if (left == 0) "Tout est installé" else "$left à installer", color = if (left == 0) Skin.ok else Skin.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        if (shown.isEmpty()) item(key = "vide") {
            SkinNote(if (ui.emulators.isEmpty()) "Chargement du catalogue…" else if (filter == THERE) "Rien d'installé depuis ce catalogue pour l'instant." else "Aucune appli dans ce rayon.")
        }
        sections.forEach { (group, list) ->
            item(key = "g" + group.name) {
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val view = group.systems.firstNotNullOfOrNull { s -> ui.consoleViews[s]?.let { it["vue"] ?: it["face"] ?: it["fermee"] } ?: ui.consolePhotos[s] }
                    if (view != null && group != ConsoleGroup.MULTI) coil.compose.AsyncImage(java.io.File(view), null, Modifier.size(width = 54.dp, height = 36.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                    Text(group.label, Modifier.weight(1f), color = Skin.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    val games = ui.library.count { it.system in group.systems }
                    if (games > 0) Text(if (games > 1) "$games jeux" else "1 jeu", color = Skin.muted, fontSize = 12.5.sp)
                }
            }
            items(list, key = { it.id }) { e -> AppLine(vm, ui, e, busy) { detail = e.id } }
        }
        item(key = "fin") { Box(Modifier.height(14.dp)) }
    }

    detail?.let { id -> ui.emulators.firstOrNull { it.id == id }?.let { AppDetail(vm, ui, it, busy) { detail = null } } }
    pack?.let { p ->
        val all = p.ids.mapNotNull { id -> ui.emulators.firstOrNull { it.id == id } }
        val left = all.filter { it.installedVersion == null }
        AlertDialog(
            onDismissRequest = { pack = null }, title = { Text(p.name) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SkinNote(if (left.isEmpty()) "Tout ce pack est déjà installé." else "Ce qui manque s'installe d'un coup, l'un après l'autre. Ce qui est déjà là n'est pas touché.")
                    all.forEach { e ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            AppIcon(e, 32.dp)
                            Text(e.shortName(), Modifier.weight(1f), color = Skin.text, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (e.installedVersion != null) "installé" else "à installer", color = if (e.installedVersion != null) Skin.muted else Skin.accent, fontSize = 12.5.sp)
                        }
                    }
                }
            },
            confirmButton = { if (left.isNotEmpty()) TextButton({ pack = null; if (!busy) vm.apps.installApps(left.map { it.id }) }) { Text("Installer (${left.size})") } else TextButton({ pack = null }) { Text("Fermer") } },
            dismissButton = { if (left.isNotEmpty()) TextButton({ pack = null }) { Text("Annuler") } },
        )
    }
}

/** L'icône de l'appli si elle est installée, sinon sa première lettre sur un carré de la couleur du thème. */
@Composable
internal fun AppIcon(e: EmuChoice, size: Dp) {
    val ctx = LocalContext.current
    val icon by produceState<ImageBitmap?>(null, e.id, e.installedVersion) {
        value = if (e.installedVersion == null) null else withContext(Dispatchers.IO) {
            e.packages.firstNotNullOfOrNull { p ->
                runCatching {
                    val d = ctx.packageManager.getApplicationIcon(p)
                    val bmp = android.graphics.Bitmap.createBitmap(144, 144, android.graphics.Bitmap.Config.ARGB_8888)
                    d.setBounds(0, 0, 144, 144); d.draw(android.graphics.Canvas(bmp)); bmp.asImageBitmap()
                }.getOrNull()
            }
        }
    }
    val shape = RoundedCornerShape(size * 0.26f)
    Box(Modifier.size(size).clip(shape).background(Skin.line), contentAlignment = Alignment.Center) {
        val b = icon
        if (b != null) Image(b, null, Modifier.fillMaxSize())
        else Text(e.name.take(1).uppercase(), color = Skin.soft, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Badge(text: String, color: Color) =
    Text(text, Modifier.clip(RoundedCornerShape(6.dp)).background(color.copy(alpha = 0.16f)).padding(horizontal = 7.dp, vertical = 2.dp), color = color, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)

@Composable
private fun AppLine(vm: AppViewModel, ui: AppUi, e: EmuChoice, busy: Boolean, onOpen: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val update = vm.apps.appHasUpdate(e)
    val now = busy && ui.appsItem?.startsWith(e.shortName()) == true
    Row(
        Modifier.fillMaxWidth().focusRing(shape).clip(shape).background(Skin.surface).clickable(role = Role.Button, onClick = onOpen).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppIcon(e, 44.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(e.shortName(), Modifier.weight(1f, fill = false), color = Skin.text, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (update) Badge("Mise à jour", Skin.warn) else if (e.recommended) Badge("Conseillé", Skin.accent)
            }
            if (e.about.isNotBlank()) Text(e.about, color = Skin.muted, fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        when {
            now -> Text("En cours", color = Skin.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            update -> RoundIcon(R.drawable.ic_m_download, "Mettre à jour ${e.shortName()}", bg = Skin.warn, tint = Color.Black) { if (!busy) vm.apps.updateApps(listOf(e.id)) }
            e.installedVersion != null -> RoundIcon(R.drawable.ic_m_play_arrow, "Ouvrir ${e.shortName()}") { vm.core.launchApp(e.packages) }
            else -> RoundIcon(R.drawable.ic_m_download, "Installer ${e.shortName()}", bg = Skin.accent, tint = Skin.onAccent) { if (!busy) vm.apps.installApps(listOf(e.id)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppDetail(vm: AppViewModel, ui: AppUi, e: EmuChoice, busy: Boolean, onClose: () -> Unit) {
    val uri = LocalUriHandler.current
    val there = e.installedVersion != null
    val update = vm.apps.appHasUpdate(e)
    var removing by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { AppIcon(e, 44.dp); Text(e.shortName()) } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (removing) {
                    SkinNote("${e.shortName()} sera désinstallé, avec ses réglages et les sauvegardes gardées dans l'appli elle-même. Tes jeux ne sont pas touchés.", Skin.text)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledAction({ onClose(); vm.apps.uninstallApps(listOf(e.id)) }, danger = true) { Text("Désinstaller") }
                        PlainAction({ removing = false }) { Text("Annuler") }
                    }
                } else {
                    if (e.about.isNotBlank()) Text(e.about, color = Skin.text, fontSize = 15.sp, lineHeight = 20.sp)
                    e.why?.takeIf { it != e.about }?.let { SkinNote(it) }
                    SkinNote(
                        when {
                            !there -> "${e.group.label} · pas installé"
                            update -> "${e.group.label} · version ${e.installedVersion} installée, ${ui.appsRemote[e.id]} disponible"
                            else -> "${e.group.label} · version ${e.installedVersion} installée"
                        },
                        if (update) Skin.warn else Skin.muted,
                    )
                    Reco.afterInstall[e.id]?.let { SkinNote("Après l'installation : " + it.substringAfter(" : ")) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (!there) FilledAction({ onClose(); if (!busy) vm.apps.installApps(listOf(e.id)) }, enabled = !busy) { Text("Installer") }
                        if (update) FilledAction({ onClose(); vm.apps.updateApps(listOf(e.id)) }, enabled = !busy) { Text("Mettre à jour") }
                        if (there) PlainAction({ onClose(); vm.core.launchApp(e.packages) }) { Text("Ouvrir") }
                        PlainAction({ runCatching { uri.openUri(e.page) } }) { Text("Page de l'auteur") }
                        if (there) PlainAction({ removing = true }, enabled = !busy) { Text("Désinstaller") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text("Fermer") } },
    )
}
