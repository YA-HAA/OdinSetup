package app.odinsetup.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.odinsetup.autosetup.RomSystems
import app.odinsetup.catalog.HomebrewHub
import app.odinsetup.catalog.Repos

private val errorRed = Color(0xFFFF8A80)

private fun stamp(at: Long): String =
    java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM HH:mm"))

@Composable
private fun Title(text: String) = Text(text, color = Skin.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)

@Composable
private fun Note(text: String, color: Color = Skin.muted) = Text(text, color = color, fontSize = 13.sp, lineHeight = 17.sp)

@Composable
private fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Skin.surface).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

/** Ligne à deux zones : le texte à gauche, les boutons à droite (ou dessous sur un écran étroit). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ActionRow(title: String, sub: String, state: String? = null, stateColor: Color = Skin.soft, image: String? = null, actions: @Composable () -> Unit) {
    val texts: @Composable () -> Unit = {
        Text(title, color = Skin.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (sub.isNotBlank()) Text(sub, color = Skin.muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (state != null) Text(state, color = stateColor, fontSize = 12.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    val box = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Skin.surface).padding(horizontal = 14.dp, vertical = 10.dp)
    // Vignette (capture d'un homebrew) : petit écran aux coins ronds, à gauche du texte.
    val thumb: @Composable () -> Unit = {
        if (image != null) coil.compose.AsyncImage(
            image, null, Modifier.size(width = 76.dp, height = 68.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black),
            contentScale = androidx.compose.ui.layout.ContentScale.Fit, filterQuality = androidx.compose.ui.graphics.FilterQuality.None,
        )
    }
    if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600) Column(box, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { thumb(); Column(Modifier.weight(1f)) { texts() } }
        // Écran étroit : les boutons passent à la ligne plutôt que de sortir de l'écran.
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
    } else Row(box, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        thumb()
        Column(Modifier.weight(1f)) { texts() }
        actions()
    }
}

/** Découvrir › À la une : les rayons, ce qu'il y a de nouveau, et ce que l'appli vient de faire. */
@Composable
internal fun DecouvrirHub(vm: AppViewModel, ui: AppUi, onOpen: (Int) -> Unit) {
    LaunchedEffect(Unit) { vm.checkRepos(); vm.loadRollbacks() }
    val installed = ui.emulators.filter { it.installedVersion != null }
    val updates = installed.filter { vm.appHasUpdate(it) }
    val fresh = ui.followed.filter { it.isNew }
    val busy = ui.appsBusy != null
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Shelf("Émulateurs", "${installed.size} installé(s)" + if (updates.isNotEmpty()) " · ${updates.size} mise(s) à jour" else "") { onOpen(1) }
                Shelf("Homebrew", "Jeux gratuits : Game Boy, Game Boy Color, GBA") { onOpen(3) }
                Shelf("Mods et packs", "Traductions et patchs sur une copie de tes jeux") { onOpen(4) }
                Shelf("Thèmes", "Les couleurs de l'interface") { onOpen(5) }
                Shelf("Listes GitHub", "Des projets à explorer et à suivre") { onOpen(6) }
            }
        }
        item { Title("Nouveau pour toi") }
        if (updates.isNotEmpty()) item {
            Card {
                Text("MISE À JOUR", color = Skin.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
                Text(updates.joinToString(", ") { it.name.substringBefore(" (") }, color = Skin.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Note(if (ui.keepPrevious) "Installées en un appui. La version d'avant est gardée : retour en arrière possible dans Mes applis." else "Installées en un appui.")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SkinButton("Tout mettre à jour (${updates.size})", primary = true) { if (!busy) vm.updateApps(emptyList()) }
                    SkinButton("Voir le détail") { onOpen(2) }
                }
            }
        }
        items(fresh, key = { "n" + it.key }) { f ->
            ActionRow(f.label, "Dépôt suivi", "Nouvelle version : ${f.latest}", Skin.accent) {
                SkinButton("Voir") { onOpen(6) }
                SkinButton("Vu") { vm.markRepoSeen(f.key) }
            }
        }
        if (updates.isEmpty() && fresh.isEmpty()) item {
            ActionRow("Rien de nouveau", if (ui.appsRemote.isEmpty()) "Les mises à jour n'ont pas encore été vérifiées." else "Tes applis sont à jour.") {
                SkinButton(if (ui.appsChecking || ui.reposBusy) "Vérification…" else "Vérifier") { vm.checkAppUpdates(); vm.checkRepos(force = true) }
            }
        }
        if (ui.rollbacks.isNotEmpty()) item { Note("Retour en arrière possible pour ${ui.rollbacks.size} appli(s) : voir Mes applis.") }
        item { Title("Téléchargements") }
        item {
            Card {
                when {
                    busy -> {
                        Text("${ui.appsBusy} en cours… ${((ui.appsProgress ?: 0f) * 100).toInt()} %", color = Skin.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        LinearProgressIndicator(progress = { ui.appsProgress ?: 0f }, modifier = Modifier.fillMaxWidth(), color = Skin.accent, trackColor = Skin.line)
                        ui.appsItem?.let { Note(it, Skin.soft) }
                    }
                    ui.hb.installing != null -> Text("Homebrew en cours de téléchargement…", color = Skin.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    else -> Note("Rien en cours.")
                }
                if (ui.history.isEmpty()) Note("L'historique est vide : il se remplit à chaque installation, mise à jour ou patch.")
                ui.history.take(8).forEach { h ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stamp(h.at), color = Skin.muted, fontSize = 12.5.sp, modifier = Modifier.width(84.dp))
                        Text(h.text, color = if (h.error) errorRed else Skin.soft, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (ui.history.isNotEmpty()) SkinButton("Effacer l'historique") { vm.clearHistory() }
                Note("Chaque fichier vient du dépôt ou du site de son auteur. Une seule opération à la fois, avec sa barre de progression.")
            }
        }
    }
}

@Composable
private fun Shelf(title: String, sub: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.width(196.dp).height(92.dp).focusRing(shape).clip(shape).background(Skin.surface).clickable(role = Role.Button, onClick = onClick).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, color = Skin.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(sub, color = Skin.muted, fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

/** Découvrir › Homebrew : le catalogue public de Homebrew Hub, toujours disponible, lu page par page. */
@Composable
internal fun HomebrewScreen(vm: AppViewModel, ui: AppUi) {
    val hb = ui.hb
    var query by rememberSaveable { mutableStateOf(hb.query) }
    val uri = LocalUriHandler.current
    LaunchedEffect(Unit) { if (hb.entries.isEmpty() && !hb.loading && hb.error == null) vm.hbSearch() }
    val consoles = listOf("Game Boy" to "GB", "Game Boy Color" to "GBC", "Game Boy Advance" to "GBA", "NES" to "NES")
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Title("Des jeux gratuits, proposés par leurs auteurs")
                Note("Catalogue de Homebrew Hub (hh.gbdev.io). Un appui range le jeu dans le dossier de sa console ; il apparaît dans Jeux comme les autres. Aucun jeu du commerce ici.")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    consoles.forEach { (label, key) -> Pill(label, hb.platform == key, false) { vm.hbSearch(platform = key, query = query) } }
                    Box(Modifier.width(8.dp))
                    HomebrewHub.types.forEach { (label, key) -> Pill(label, hb.type == key, false) { vm.hbSearch(type = key, query = query) } }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(query, { query = it.take(60) }, Modifier.weight(1f), singleLine = true, label = { Text("Titre du homebrew") })
                    SkinButton("Chercher") { vm.hbSearch(query = query) }
                }
                if (hb.total > 0) Note("${hb.total} résultat(s) · page ${hb.page} sur ${hb.pages}")
                hb.error?.let { Note(it, errorRed) }
            }
        }
        items(hb.entries, key = { it.slug }) { h ->
            val path = ui.hbInstalled[h.slug]
            val there = path != null
            ActionRow(
                h.title,
                listOf(h.developer.ifBlank { "auteur non précisé" }, if (h.license.isBlank()) "licence non précisée" else "licence ${h.license}").joinToString(" · ") + if (h.tags.isNotEmpty()) " · " + h.tags.take(3).joinToString(", ") else "",
                if (there) "Installé dans ${h.system?.let(RomSystems::label).orEmpty()}" else null, Skin.ok, image = h.screenshotUrl,
            ) {
                when {
                    hb.installing == h.slug -> SkinButton("Téléchargement…") {}
                    there -> SkinButton("Retirer") { vm.hbRemove(h.slug) }
                    else -> SkinButton("Installer", primary = true) { vm.hbInstall(h) }
                }
                SkinButton("Sa page") { runCatching { uri.openUri(HomebrewHub.pageUrl(h.slug)) } }
            }
        }
        item {
            when {
                hb.loading -> Note("Chargement…")
                hb.entries.isEmpty() && hb.error == null -> Note("Aucun résultat.")
                hb.page < hb.pages -> SkinButton("Charger la suite") { vm.hbSearch(more = true) }
                else -> Box(Modifier.height(1.dp))
            }
        }
        item { Box(Modifier.height(12.dp)) }
    }
}

/** Découvrir › Mods et packs : les patchs posés par l'utilisateur, appliqués sur une copie de ses jeux ; et les sources à connaître. */
@Composable
internal fun ModsScreen(vm: AppViewModel, ui: AppUi) {
    val uri = LocalUriHandler.current
    var choosing by remember { mutableStateOf<PatchFile?>(null) }
    LaunchedEffect(ui.directFiles) { vm.loadPatches() }
    val byPath = remember(ui.library) { ui.library.associateBy { it.path } }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Title("Traductions, corrections, améliorations")
                Note("Pose tes patchs (.ips, .bps ou .ups) dans le dossier OdinSetup/Patchs. L'appli retrouve le jeu, vérifie que c'est la bonne version, applique le patch sur une copie et la range à côté. Ton fichier d'origine ne bouge jamais.")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SkinButton(if (ui.patchBusy) "Recherche…" else "Actualiser") { vm.loadPatches() }
                    Note("${ui.patches.size} patch(s) trouvé(s)")
                }
                ui.patchMsg?.let { Note(it, Skin.blue) }
            }
        }
        items(ui.patches, key = { it.path }) { p ->
            val game = p.target?.let { byPath[it] }
            ActionRow(
                p.name, "Patch ${p.format}" + if (p.sourceSize != null) " · vérifie la version du jeu" else " · ne vérifie pas la version : choisis bien le jeu",
                if (game != null) "Pour : ${game.title} (${game.systemLabel})" else "Jeu non reconnu dans ta bibliothèque", if (game != null) Skin.ok else Skin.warn,
            ) {
                if (game != null) SkinButton("Appliquer", primary = true) { vm.applyPatch(p, game.path) }
                SkinButton(if (game != null) "Autre jeu" else "Choisir le jeu") { choosing = p }
            }
        }
        if (ui.patched.isNotEmpty()) item { Title("Copies patchées") }
        items(ui.patched.entries.toList(), key = { "d" + it.key }) { (path, patch) ->
            ActionRow(path.substringAfterLast('/'), "Patch : $patch", if (path in byPath) "Dans ta bibliothèque" else "Fichier absent", Skin.soft) {
                byPath[path]?.let { g -> SkinButton("Fiche") { vm.openFiche(g) } }
                SkinButton("Retirer") { vm.removePatched(path) }
            }
        }
        item { Title("À connaître") }
        item { Note("Pour ces sources, l'appli t'emmène à la bonne page. L'installation automatique dans chaque émulateur n'est pas encore faite.") }
        items(Repos.curated.filter { it.category == "Mods" }, key = { "m" + it.ref.key }) { c ->
            ActionRow(c.ref.label, c.about, c.role) { SkinButton("Ouvrir la page") { runCatching { uri.openUri(c.ref.pageUrl) } } }
        }
        item { Box(Modifier.height(12.dp)) }
    }
    choosing?.let { p ->
        var q by remember { mutableStateOf("") }
        val games = remember(q, ui.library) { ui.library.filter { it.system != RomSystems.PORTS && (q.isBlank() || it.title.contains(q.trim(), ignoreCase = true)) }.take(40) }
        AlertDialog(
            onDismissRequest = { choosing = null }, title = { Text("Jeu à patcher") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(q, { q = it }, singleLine = true, label = { Text("Chercher dans ta bibliothèque") })
                    LazyColumn(Modifier.height(240.dp)) {
                        items(games, key = { it.path }) { g ->
                            Text("${g.title} · ${g.systemLabel}", Modifier.fillMaxWidth().clickable { choosing = null; vm.applyPatch(p, g.path) }.padding(vertical = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            },
            confirmButton = { TextButton({ choosing = null }) { Text("Annuler") } },
        )
    }
}

/** Découvrir › Thèmes : les couleurs de l'interface, changées d'un appui. */
@Composable
internal fun ThemesScreen(vm: AppViewModel, ui: AppUi) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Title("Les couleurs de l'interface")
                Note("Un appui change tout de suite le fond, les cartes et l'accent, partout : onglets, accueil, listes, fiches, mode console et insertion du jeu.")
            }
        }
        items(palettes, key = { it.name }) { p ->
            val current = ui.theme == p.name
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).themeBackdrop(p.top, p.bg, p.glow).padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Les trois teintes du thème, qui se chevauchent pour laisser la place au texte sur un téléphone.
                Row(horizontalArrangement = Arrangement.spacedBy((-9).dp)) {
                    listOf(p.surface, p.line, p.accent).forEach { c ->
                        Box(Modifier.size(26.dp).clip(CircleShape).background(c).border(1.5.dp, Color.White.copy(alpha = 0.22f), CircleShape))
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(p.name, color = Skin.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(p.about, color = Skin.muted, fontSize = 13.sp)
                }
                if (current) Text("Thème actuel", color = p.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                else SkinButton("Appliquer") { vm.setTheme(p.name) }
            }
        }
        item { Note("Images des consoles, style Verre ou Supports, musique : ces réglages restent dans Atelier › Réglages et dans le dossier OdinSetup/Assets.") }
        item { Box(Modifier.height(12.dp)) }
    }
}

/** Découvrir › Listes GitHub : des projets à connaître, ceux qu'on suit, et l'ajout d'un dépôt à suivre. */
@Composable
internal fun ReposScreen(vm: AppViewModel, ui: AppUi) {
    val uri = LocalUriHandler.current
    var filter by rememberSaveable { mutableStateOf("Tout") }
    var adding by remember { mutableStateOf(false) }
    var linking by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { vm.checkRepos() }
    val followed = remember(ui.followed) { ui.followed.associateBy { it.key } }
    val curatedKeys = remember { Repos.curated.map { it.ref.key }.toSet() }
    val mine = ui.followed.filter { it.key !in curatedKeys }
    val categories = listOf("Tout", "Suivis") + Repos.curated.map { it.category }.distinct()
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Title("Des projets à connaître")
                Note("Suis un dépôt : l'appli retient sa version et signale la suivante ici et dans « À la une ». Un dépôt que tu ajoutes toi-même peut être relié à son appli : installée d'ici, ou déjà sur l'appareil.")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    categories.forEach { c -> Pill(c, filter == c, false) { filter = c } }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SkinButton("Ajouter un dépôt", primary = true) { adding = true }
                    SkinButton(if (ui.reposBusy) "Vérification…" else "Vérifier les versions") { vm.checkRepos(force = true) }
                }
                ui.reposMsg?.let { Note(it, Skin.blue) }
            }
        }
        if (filter == "Tout" || filter == "Suivis") items(mine, key = { "f" + it.key }) { f ->
            val ref = Repos.parse(f.key)
            // L'appli du catalogue créée pour ce dépôt, et le paquet qui lui est relié (appris à l'installation ou choisi à la main).
            val emu = ref?.let { r -> ui.emulators.firstOrNull { it.id == app.odinsetup.catalog.CatalogExtras.customId(r) } }
            val linked = emu?.packages?.firstOrNull()?.takeIf { !app.odinsetup.catalog.CatalogExtras.isCustom(it) }
            val version = f.latest.ifBlank { f.seen }
            val state = when {
                emu?.installedVersion != null -> "Appli reliée : $linked · installée en ${emu.installedVersion}" + (if (f.isNew) " · nouvelle version $version" else " · dépôt en $version")
                linked != null -> "Reliée à $linked, qui n'est pas installée · dépôt en $version"
                f.isNew -> "Nouvelle version : $version · aucune appli reliée"
                else -> "Suivi · $version · aucune appli reliée"
            }
            ActionRow(f.label, "Ajouté par toi", state, if (f.isNew) Skin.accent else Skin.ok) {
                if (emu != null) {
                    if (emu.installedVersion == null) SkinButton("Installer l'appli", primary = true) { vm.installApps(listOf(emu.id)) }
                    else SkinButton("Mettre à jour", primary = f.isNew) { vm.updateApps(listOf(emu.id)) }
                    SkinButton(if (linked == null) "Relier une appli installée" else "Changer l'appli reliée") { linking = f.key; vm.loadUserApps() }
                }
                if (f.isNew) SkinButton("Vu") { vm.markRepoSeen(f.key) }
                if (ref != null) SkinButton("Ouvrir la page") { runCatching { uri.openUri(ref.pageUrl) } }
                SkinButton("Ne plus suivre") { vm.unfollowRepo(f.key) }
            }
        }
        items(Repos.curated.filter { filter == "Tout" || it.category == filter || (filter == "Suivis" && it.ref.key in followed) }, key = { "c" + it.ref.key }) { c ->
            val f = followed[c.ref.key]
            ActionRow(
                c.ref.label, c.category.uppercase() + " · " + c.about,
                when { f == null -> c.role; f.isNew -> "Nouvelle version : ${f.latest}"; else -> "Suivi · ${f.latest.ifBlank { f.seen }}" },
                when { f == null -> Skin.soft; f.isNew -> Skin.accent; else -> Skin.ok },
            ) {
                if (f != null && f.isNew) SkinButton("Vu") { vm.markRepoSeen(c.ref.key) }
                SkinButton("Ouvrir la page") { runCatching { uri.openUri(c.ref.pageUrl) } }
                if (f == null) SkinButton("Suivre") { vm.followRepo(c.ref.key) } else SkinButton("Ne plus suivre") { vm.unfollowRepo(c.ref.key) }
            }
        }
        item { Box(Modifier.height(12.dp)) }
    }
    linking?.let { key ->
        val current = Repos.parse(key)?.let { app.odinsetup.catalog.CatalogExtras.learned[app.odinsetup.catalog.CatalogExtras.customId(it)] }
        AlertDialog(
            onDismissRequest = { linking = null }, title = { Text("Relier ${Repos.parse(key)?.label ?: key} à une appli") },
            text = {
                LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { Text("Choisis l'appli installée qui vient de ce dépôt. Odin Setup saura alors sa version et pourra la mettre à jour depuis le dépôt.", color = Skin.muted, fontSize = 13.sp) }
                    val apps = ui.userApps
                    if (apps == null) item { Text("Lecture des applis installées…", color = Skin.muted, fontSize = 13.sp) }
                    else if (apps.isEmpty()) item { Text("Aucune appli installée par toi sur cet appareil.", color = Skin.warn, fontSize = 13.sp) }
                    items(apps.orEmpty(), key = { it.second }) { (name, pkg) ->
                        val on = pkg == current
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (on) Skin.line else Skin.surface2)
                                .clickable(role = androidx.compose.ui.semantics.Role.Button) { vm.linkRepoApp(key, pkg); linking = null }.padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(name + if (on) "  ✓" else "", color = if (on) Skin.accent else Skin.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(pkg, color = Skin.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            },
            confirmButton = { TextButton({ linking = null }) { Text("Fermer") } },
            dismissButton = if (current == null) null else ({ TextButton({ vm.linkRepoApp(key, null); linking = null }) { Text("Ne plus relier") } }),
        )
    }
    if (adding) {
        var input by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { adding = false }, title = { Text("Ajouter un dépôt à suivre") },
            text = { OutlinedTextField(input, { input = it.take(200) }, singleLine = true, label = { Text("auteur/depot ou adresse") }) },
            confirmButton = { TextButton({ vm.followRepo(input); adding = false }, enabled = input.isNotBlank()) { Text("Suivre") } },
            dismissButton = { TextButton({ adding = false }) { Text("Annuler") } },
        )
    }
}
