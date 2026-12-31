package app.odinsetup.app

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.odinsetup.autosetup.RomSystems
import app.odinsetup.catalog.CatalogExtras
import app.odinsetup.catalog.ConsoleGroup
import app.odinsetup.catalog.PortCatalog
import app.odinsetup.catalog.PortInfo
import app.odinsetup.library.Game
import app.odinsetup.library.PeanutsBadge

/**
 * Ports : les jeux qui tournent sans émulateur, en trois sous-menus. « Recomp et décomp » : le catalogue des ports, chacun installé depuis le
 * dépôt de son auteur, avec l'état du fichier du jeu de l'utilisateur. « Switch natif » : Peanuts Native. « Jeux PC » : DroidDeck et les autres
 * lanceurs, avec la vérification de l'appareil.
 */
@Composable
internal fun PortsScreen(vm: AppViewModel, ui: AppUi, sub: Int, onDiscover: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        InstallProgress(ui)
        when (sub) {
            0 -> RecompList(vm, ui)
            1 -> SwitchNative(vm, ui, onDiscover)
            else -> PcGames(vm, ui)
        }
    }
}

/** Installation en cours (barre de progression) puis son résultat : la même que dans « Mes applis », affichée ici pour ne pas changer d'écran. */
@Composable
private fun InstallProgress(ui: AppUi) {
    if (ui.appsBusy != null) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Skin.surface).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("${ui.appsBusy} en cours… ${((ui.appsProgress ?: 0f) * 100).toInt()} %", color = Skin.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        LinearProgressIndicator(progress = { ui.appsProgress ?: 0f }, modifier = Modifier.fillMaxWidth(), color = Skin.accent, trackColor = Skin.line)
        ui.appsItem?.let { Text(it + (ui.appsItemProgress?.let { f -> "  ${(f * 100).toInt()} %" } ?: ""), color = Skin.soft, fontSize = 13.sp) }
        Text("Ne quitte pas l'appli. Si Android demande « Installer », valide.", color = Skin.warn, fontSize = 12.5.sp)
    } else ui.appsLog.lastOrNull()?.let { l ->
        Text(l.text, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Skin.surface).padding(horizontal = 12.dp, vertical = 8.dp), color = if (l.error) Color(0xFFFF8A80) else Skin.ok, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

/** Le jeu de la bibliothèque (catégorie Ports) qui correspond à cette appli installée, pour la lancer comme un jeu (temps de jeu, récents). */
private fun libraryPort(ui: AppUi, e: EmuChoice): Game? = ui.library.firstOrNull { it.system == RomSystems.PORTS && ui.portPackages[it.path] in e.packages }

private fun play(vm: AppViewModel, ui: AppUi, e: EmuChoice) { libraryPort(ui, e)?.let(vm::launchGame) ?: vm.launchApp(e.packages.ifEmpty { listOf(e.id) }) }

@Composable
private fun RecompList(vm: AppViewModel, ui: AppUi) {
    // Chaque port retrouve son entrée du catalogue par son identifiant, ou par l'adresse de son dépôt si le pack communautaire le liste déjà sous un autre nom.
    val byId = remember(ui.emulators) {
        val ids = ui.emulators.associateBy { it.id }; val urls = ui.emulators.associateBy { it.url }
        PortCatalog.all.mapNotNull { p -> (ids[p.id] ?: urls[p.url.lowercase()])?.let { p.id to it } }.toMap() + listOfNotNull(ids[CatalogExtras.RECOMPA]?.let { CatalogExtras.RECOMPA to it })
    }
    // Le fichier du jeu d'origine, s'il est déjà dans les dossiers de jeux de l'utilisateur : rien n'est téléchargé, on le lui montre seulement.
    val files = remember(ui.library) {
        val bySystem = ui.library.groupBy { it.system }
        PortCatalog.all.associate { p -> p.id to bySystem[p.system].orEmpty().firstOrNull { PortCatalog.matches(p, it.system, it.fileName) } }
    }
    val ports = remember(byId, files) {
        PortCatalog.all.sortedWith(compareBy({ byId[it.id]?.installedVersion == null }, { files[it.id] == null }, { it.name.lowercase() }))
    }
    var guide by remember { mutableStateOf<PortInfo?>(null) }
    val installed = ports.count { byId[it.id]?.installedVersion != null }
    val busy = ui.appsBusy != null
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Column {
                Text("Des jeux refaits pour tourner sans émulateur", color = Skin.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(
                    "$installed installé(s) sur ${ports.size} au catalogue. Chaque port vient du dépôt de son auteur et demande ta propre copie du jeu : l'appli ne télécharge jamais le jeu.",
                    color = Skin.muted, fontSize = 13.sp, lineHeight = 17.sp,
                )
            }
        }
        items(ports, key = { it.id }) { p ->
            val e = byId[p.id]
            val isIn = e?.installedVersion != null
            val file = files[p.id]
            val update = e != null && vm.appHasUpdate(e)
            val state = when {
                e == null -> "Catalogue en cours de chargement"
                !isIn && file != null -> "Pas installé · ton fichier du jeu est déjà là"
                !isIn -> "Pas installé"
                update -> "Installé · mise à jour disponible"
                file != null -> "Installé · ton fichier du jeu est là"
                p.system.isEmpty() -> "Installé · fichiers du jeu à fournir"
                else -> "Installé · fichier du jeu à fournir"
            }
            PortRow(
                p.name, p.game + (if (p.system.isNotEmpty()) " · " + RomSystems.label(p.system) else " · jeu PC"), state,
                good = isIn && file != null,
            ) {
                if (isIn && e != null) {
                    SkinButton("Jouer", primary = true) { play(vm, ui, e) }
                    if (update) SkinButton("Mettre à jour") { if (!busy) vm.installApps(listOf(e.id)) }
                    SkinButton(if (file != null) "Fichier du jeu" else "Me guider") { guide = p }
                } else {
                    SkinButton("Installer", primary = true) { if (!busy && e != null) vm.installApps(listOf(e.id)) }
                    SkinButton("Détails") { guide = p }
                }
            }
        }
        item {
            val r = byId[CatalogExtras.RECOMPA]
            val isIn = r?.installedVersion != null
            PortRow("Recompa", "Un catalogue bien plus large de ports natifs, dans sa propre appli", if (isIn) "Installé" else "Pas installé", good = false) {
                if (isIn && r != null) SkinButton("Ouvrir") { vm.launchApp(r.packages) }
                else SkinButton("Installer") { if (!busy && r != null) vm.installApps(listOf(CatalogExtras.RECOMPA)) }
            }
        }
        item {
            Text(
                "Sélection reprise du pack Obtainium « Recomp-Decomp » (ports testés à la manette). Les mises à jour se font ici ou dans Découvrir › Mes applis.",
                color = Skin.muted, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(bottom = 12.dp),
            )
        }
    }
    guide?.let { p -> PortGuide(p, byId[p.id]?.installedVersion != null, files[p.id], ui) { guide = null } }
}

/** Les étapes d'un port, avec ce qui est déjà fait : appli installée, fichier du jeu trouvé, premier lancement, rangement dans la bibliothèque. */
@Composable
private fun PortGuide(p: PortInfo, installed: Boolean, file: Game?, ui: AppUi, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose, title = { Text(p.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Step(installed, "L'appli du port", if (installed) "Installée depuis le dépôt de son auteur (${p.repo})." else "Bouton « Installer » : elle est téléchargée chez son auteur (${p.repo}), puis son paquet est vérifié.")
                when {
                    file != null -> Step(true, "Ton fichier du jeu", "Trouvé : ${file.fileName}, dans ${file.dir.removePrefix(ui.storageBase).trimStart('/')}. C'est le tien, rien n'est téléchargé.")
                    p.system.isNotEmpty() -> Step(false, "Ton fichier du jeu", "Il faut ta copie de ${p.game}. Pose-la dans ton dossier de jeux ${RomSystems.label(p.system)} puis actualise la bibliothèque : elle sera reconnue ici.")
                    else -> Step(false, "Les fichiers du jeu", "Il faut ${p.needs.ifBlank { "les fichiers de ta copie du jeu" }}.")
                }
                Step(
                    null, "Premier lancement",
                    if (p.system.isNotEmpty()) "Le port demande le fichier du jeu une seule fois : choisis celui ci-dessus. Il indique lui-même quelle version du jeu il accepte, puis prépare ses données (une minute environ)."
                    else "Le port demande où sont les fichiers du jeu une seule fois, puis démarre.",
                )
                Step(null, "Ensuite", "Il est rangé dans Jeux (Ports & Natif) et sur l'accueil, avec son temps de jeu.")
            }
        },
        confirmButton = { TextButton(onClose) { Text("Fermer") } },
    )
}

@Composable
private fun Step(done: Boolean?, title: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(when (done) { true -> "✓"; false -> "•"; null -> "→" }, color = when (done) { true -> Skin.ok; false -> Skin.warn; null -> Skin.muted }, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Column {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp)
            Text(text, fontSize = 13.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
private fun SwitchNative(vm: AppViewModel, ui: AppUi, onDiscover: () -> Unit) {
    val peanuts = ui.emulators.firstOrNull { it.id == CatalogExtras.PEANUTS }
    val isIn = peanuts?.installedVersion != null
    // Chaque jeu converti par Peanuts Native est une appli à part (paquets dev.nxnative… / dev.bananative…).
    val converted = remember(ui.library, ui.portPackages) {
        ui.library.filter { g -> g.system == RomSystems.PORTS && ui.portPackages[g.path].orEmpty().let { it.startsWith("dev.nxnative") || it.startsWith("dev.bananative") } }
    }
    val compatible = remember(ui.library, ui.peanutsBadges) {
        ui.library.mapNotNull { g -> when (val b = ui.peanutsBadges[g.path]) { is PeanutsBadge.Native -> g to "compatible"; is PeanutsBadge.NeedsUpdate -> g to "compatible, mise à jour ${b.game.update.ifBlank { "du jeu" }} à vérifier"; else -> null } }
    }
    LaunchedEffect(Unit) { if (ui.pcCheck == null) vm.checkPc() }
    val busy = ui.appsBusy != null
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Column {
                Text("Tes jeux Switch en natif, sans émulateur", color = Skin.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Peanuts Native convertit un jeu de ta bibliothèque en appli. Il lui faut tes propres clés, ton firmware et tes jeux ; Android 13 ou plus, puce Snapdragon, 12 Go de mémoire.", color = Skin.muted, fontSize = 13.sp, lineHeight = 17.sp)
            }
        }
        item {
            val c = ui.pcCheck
            val device = if (c == null) "Appareil : vérification…" else listOf(
                if (c.sdk >= 33) "Android récent : oui" else "Android 13 demandé",
                if (c.adreno != null) "Snapdragon : oui" else "Snapdragon : non détecté",
                "mémoire : ${c.ramGb} Go" + if (c.ramOk) "" else " (12 demandés)",
            ).joinToString(" · ")
            PortRow("Peanuts Native", device, if (isIn) (if (peanuts != null && vm.appHasUpdate(peanuts)) "Installé · mise à jour disponible" else "Installé") else "Pas installé", good = isIn) {
                if (isIn && peanuts != null) {
                    SkinButton("Ouvrir", primary = true) { vm.launchApp(peanuts.packages) }
                    if (vm.appHasUpdate(peanuts)) SkinButton("Mettre à jour") { if (!busy) vm.installApps(listOf(peanuts.id)) }
                } else SkinButton("Installer", primary = true) { if (!busy && peanuts != null) vm.installApps(listOf(CatalogExtras.PEANUTS)) }
            }
        }
        if (converted.isNotEmpty()) item { Text("Déjà convertis", color = Skin.text, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
        items(converted, key = { "c" + it.path }) { g -> PortRow(g.title, "Appli native", "Prêt à jouer", good = true) { SkinButton("Jouer", primary = true) { vm.launchGame(g) } } }
        item { Text(if (compatible.isEmpty()) "Aucun de tes jeux Switch n'est dans la liste de Peanuts Native pour l'instant." else "Dans ta bibliothèque, compatibles avec Peanuts Native", color = if (compatible.isEmpty()) Skin.muted else Skin.text, fontSize = if (compatible.isEmpty()) 13.sp else 16.sp, fontWeight = if (compatible.isEmpty()) FontWeight.Normal else FontWeight.Bold) }
        items(compatible, key = { "k" + it.first.path }) { (g, why) ->
            PortRow(g.title, "Nintendo Switch", why, good = false) {
                if (isIn && peanuts != null) SkinButton("Convertir dans Peanuts Native") { vm.launchApp(peanuts.packages) }
                SkinButton("Fiche") { vm.openFiche(g) }
            }
        }
        if (ui.peanutsListSize == 0) item { SkinButton("Charger la liste de compatibilité (Découvrir)") { onDiscover() } }
    }
}

@Composable
private fun PcGames(vm: AppViewModel, ui: AppUi) {
    val pc = remember(ui.emulators) { ui.emulators.filter { it.group == ConsoleGroup.PC } }
    val deck = pc.firstOrNull { it.id == "com.droiddeck.launcher" }
    val others = pc.filter { it.id != "com.droiddeck.launcher" }
    LaunchedEffect(Unit) { if (ui.pcCheck == null) vm.checkPc() }
    val busy = ui.appsBusy != null
    val c = ui.pcCheck
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            val isIn = deck?.installedVersion != null
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Skin.surface).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("STEAM SUR TON APPAREIL, SANS STREAMING", color = Skin.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("DroidDeck", color = Skin.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text(
                        when { deck == null -> "Catalogue en cours de chargement"; !isIn -> "Pas installé"; vm.appHasUpdate(deck) -> "Installé · mise à jour disponible"; else -> "Installé" },
                        color = if (isIn) Skin.ok else Skin.muted, fontSize = 13.sp,
                    )
                }
                Text("L'appli vérifie que ton appareil est prêt, fait le réglage Android qui bloque Steam, et installe DroidDeck depuis son dépôt officiel.", color = Skin.muted, fontSize = 13.sp, lineHeight = 17.sp)
                if (c == null) Text("Vérification de l'appareil…", color = Skin.muted, fontSize = 13.sp)
                else {
                    Check(if (c.gpu.isBlank()) null else c.gpuOk, "Carte graphique", when {
                        c.gpu.isBlank() -> "non lue"
                        c.gpuOk -> c.gpu + " : compatible"
                        c.adreno != null -> c.gpu + " : DroidDeck demande une Adreno 730 ou plus récente"
                        else -> c.gpu + " : DroidDeck demande une puce Adreno (Snapdragon)"
                    })
                    Check(c.ramOk, "Mémoire", "${c.ramGb} Go, recommandé : 12 Go ou plus")
                    if (c.childLimitMatters) Check(
                        c.childLimitOff, "Réglage Android « processus enfants »",
                        when (c.childLimitOff) {
                            true -> "limite levée : rien à faire dans les options pour les développeurs"
                            false -> "limite active : Android peut couper Steam en plein jeu"
                            null -> "non lu (Shizuku n'est pas prêt)"
                        },
                    )
                    Check(null, "Pilote graphique", "géré par DroidDeck lui-même")
                    Check(if (c.freeGb >= 30) true else null, "Stockage", "${c.freeGb} Go libres : les jeux PC prennent beaucoup de place")
                    c.note?.let { Text(it, color = Skin.blue, fontSize = 13.sp) }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (isIn && deck != null) {
                        SkinButton("Ouvrir DroidDeck", primary = true) { play(vm, ui, deck) }
                        if (vm.appHasUpdate(deck)) SkinButton("Mettre à jour") { if (!busy) vm.installApps(listOf(deck.id)) }
                    } else SkinButton("Installer DroidDeck", primary = true) { if (!busy && deck != null) vm.installApps(listOf("com.droiddeck.launcher")) }
                    if (c != null && c.childLimitMatters && c.childLimitOff != null)
                        SkinButton(if (c.childLimitOff) "Remettre la limite" else "Lever la limite") { vm.setChildLimit(!c.childLimitOff) }
                    SkinButton(if (ui.pcChecking) "Vérification…" else "Revérifier mon appareil") { vm.checkPc() }
                }
            }
        }
        if (others.isNotEmpty()) item { Text("Autres lanceurs de jeux PC", color = Skin.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp)) }
        items(others, key = { it.id }) { e ->
            val isIn = e.installedVersion != null
            PortRow(e.name, e.why ?: "Jeux PC sur ton appareil", if (isIn) (if (vm.appHasUpdate(e)) "Installé · mise à jour disponible" else "Installé") else "Pas installé", good = isIn) {
                if (isIn) {
                    SkinButton("Ouvrir", primary = true) { play(vm, ui, e) }
                    if (vm.appHasUpdate(e)) SkinButton("Mettre à jour") { if (!busy) vm.installApps(listOf(e.id)) }
                } else SkinButton("Installer") { if (!busy) vm.installApps(listOf(e.id)) }
            }
        }
        item { Text("Seules sources utilisées : les dépôts officiels de chaque projet.", color = Skin.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 12.dp)) }
    }
}

@Composable
private fun Check(ok: Boolean?, label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        Text(when (ok) { true -> "✓"; false -> "!"; null -> "·" }, color = when (ok) { true -> Skin.ok; false -> Skin.warn; null -> Skin.muted }, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Column {
            Text(label, color = Skin.muted, fontSize = 12.sp)
            Text(value, color = Skin.text, fontSize = 14.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun PortRow(title: String, sub: String, state: String, good: Boolean, actions: @Composable () -> Unit) {
    val texts: @Composable () -> Unit = {
        Text(title, color = Skin.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(sub, color = Skin.muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(state, color = if (good) Skin.ok else Skin.soft, fontSize = 12.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    val box = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Skin.surface).padding(horizontal = 14.dp, vertical = 10.dp)
    // Écran étroit (téléphone tenu droit) : les boutons passent sous le texte au lieu de l'écraser.
    if (LocalConfiguration.current.screenWidthDp < 600) Column(box, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column { texts() }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) { actions() }
    } else Row(box, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) { texts() }
        actions()
    }
}
