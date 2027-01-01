package app.odinsetup.app

import app.odinsetup.app.logic.*
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.odinsetup.library.Game
import app.odinsetup.library.LibrarySystems
import app.odinsetup.autosetup.RomSystems

/** Durée de jeu lisible : « 40 min », « 6 h 20 ». */
internal fun playLabel(sec: Long): String = when {
    sec < 60 -> "moins d'une minute"
    sec < 3600 -> "${sec / 60} min"
    else -> "${sec / 3600} h ${"%02d".format((sec % 3600) / 60)}"
}

@Composable
private fun SectionTitle(text: String) = Text(text, color = Skin.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)

/**
 * Accueil : reprendre le dernier jeu en un appui, voir sa semaine de jeu, retrouver les jeux récents et ses consoles.
 * Le temps de jeu est compté par l'appli à chaque retour d'un jeu lancé depuis elle.
 */
@Composable
internal fun AccueilScreen(vm: AppViewModel, ui: AppUi, onOpenGames: () -> Unit, onOpenAtelier: () -> Unit) {
    val byPath = remember(ui.library) { ui.library.associateBy { it.path } }
    val recents = remember(ui.recents, byPath) { ui.recents.mapNotNull { byPath[it] } }
    val last = recents.firstOrNull()
    val cover: (Game) -> String? = { g -> LibrarySystems.coverUrl(g, ui.covers[g.path]) ?: ui.coverUrls[g.path] }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        var day by rememberSaveable { mutableStateOf<String?>(null) }
        val week: @Composable (Modifier) -> Unit = { m -> WeekCard(ui, byPath, m) { day = it } }
        day?.let { d -> DayDialog(d, ui, byPath, cover, { vm.library.openFiche(it) }) { day = null } }
        val consoles = remember(ui.library) { ui.library.groupingBy { it.system }.eachCount().entries.sortedByDescending { it.value } }
        val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp > 700
        if (wide) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ResumeCard(last, last?.let { ui.playTotals[it.path] } ?: 0L, last?.let(cover), ui.library.isEmpty(), Modifier.weight(2f).height(236.dp), { last?.let(vm.launcher::play) }, onOpenGames, onOpenAtelier)
            week(Modifier.weight(1f).height(236.dp))
        } else ResumeCard(last, last?.let { ui.playTotals[it.path] } ?: 0L, last?.let(cover), ui.library.isEmpty(), Modifier.fillMaxWidth(), { last?.let(vm.launcher::play) }, onOpenGames, onOpenAtelier)
        // Les consoles juste dessous : c'est par elles qu'on choisit à quoi jouer.
        if (consoles.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Tes consoles", Modifier.weight(1f), color = Skin.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("${ui.library.size} jeux · ${consoles.size} consoles", color = Skin.muted, fontSize = 13.sp)
            }
            LaunchedEffect(consoles.size, ui.consoleLogos.size) { vm.images.ensureLogos() }
            // Deux rangées dès qu'il y a de quoi les remplir : plus de consoles sous les yeux sans faire défiler.
            val rows = if (!wide && consoles.size > 3) 2 else 1
            androidx.compose.foundation.lazy.grid.LazyHorizontalGrid(
                androidx.compose.foundation.lazy.grid.GridCells.Fixed(rows), Modifier.fillMaxWidth().height(if (rows == 2) 322.dp else 156.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(consoles.size, key = { consoles[it].key }) { i ->
                    val (sys, n) = consoles[i]
                    ConsoleTile(sys, n, ui.consoleLogos[sys], ui.consoleViews[sys]?.let { v -> v["vue"] ?: v["face"] ?: v["fermee"] } ?: ui.consolePhotos[sys]) { vm.library.openConsole(sys); onOpenGames() }
                }
            }
        }
        // Des jeux compressés que l'appli ne lit pas : on le dit dès l'accueil, avec le détail à un appui. Une fois lu, le bandeau se retire.
        ui.archivesToTell.takeIf { it > 0 }?.let { n -> ArchivesBanner(n) { vm.library.showArchives(true) } }
        // Changer de jeu : ceux dont l'émulateur tourne encore en arrière-plan ; on y revient sans rien relancer.
        val open = ui.openGames.mapNotNull { (pkg, path) -> byPath[path]?.let { pkg to it } }
        if (open.isNotEmpty()) {
            SectionTitle("Encore ouverts")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(open, key = { it.first }) { (pkg, g) ->
                    Row(
                        Modifier.clip(RoundedCornerShape(12.dp)).background(Skin.surface).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.width(170.dp)) {
                            Text(g.title, color = Skin.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(g.systemLabel, color = Skin.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        SkinButton("Revenir au jeu", primary = true) { vm.launcher.backToGame(pkg) }
                        SkinButton("Fermer") { vm.launcher.closeOpenGame(pkg) }
                    }
                }
            }
        }
        if (recents.size > 1) {
            SectionTitle("Joués récemment")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(recents.drop(1).take(12), key = { it.path }) { g ->
                    val shape = RoundedCornerShape(12.dp)
                    Column(
                        Modifier.width(124.dp).focusRing(shape).clip(shape).clickable(role = Role.Button) { vm.library.openFiche(g) }.padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(Modifier.fillMaxWidth().height(124.dp), contentAlignment = Alignment.BottomCenter) { GameCase(g.system, g.title, cover(g), 118.dp, maxWidth = 112.dp) }
                        Text(g.title, color = Skin.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(g.systemLabel + (ui.playTotals[g.path]?.let { " · " + playLabel(it) } ?: ""), color = Skin.muted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (!wide) week(Modifier.fillMaxWidth())
        Box(Modifier.height(4.dp))
    }
}

@Composable
private fun ResumeCard(
    game: Game?, played: Long, cover: String?, empty: Boolean, modifier: Modifier,
    onResume: () -> Unit, onOpenGames: () -> Unit, onOpenAtelier: () -> Unit,
) {
    val narrow = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600
    val box = modifier.clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(Skin.surface2, Skin.surface))).padding(if (narrow) 16.dp else 20.dp)
    val texts: @Composable () -> Unit = {
        if (game != null) {
            Text("REPRENDRE · " + game.systemLabel.uppercase(), color = Skin.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(game.title, color = Skin.text, fontSize = if (narrow) 22.sp else 28.sp, lineHeight = if (narrow) 26.sp else 31.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(if (played > 0) playLabel(played) + " de jeu" else "Le temps de jeu se compte à partir de maintenant", color = Skin.soft, fontSize = 14.sp)
        } else {
            Text(if (empty) "BIENVENUE" else "PRÊT À JOUER", color = Skin.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
            Text(if (empty) "Aucun jeu trouvé pour l'instant" else "Lance un jeu, il t'attendra ici", color = Skin.text, fontSize = if (narrow) 22.sp else 26.sp, lineHeight = if (narrow) 26.sp else 30.sp, fontWeight = FontWeight.Bold)
            Text(
                if (empty) "Installe tes émulateurs depuis l'Atelier, pose tes jeux dans le dossier Roms, puis ouvre l'onglet Jeux."
                else "Le dernier jeu lancé s'affiche ici pour le reprendre en un appui.",
                color = Skin.soft, fontSize = 14.sp, lineHeight = 20.sp,
            )
        }
    }
    // Écran étroit : un bouton par ligne, sur toute la largeur, pour que le texte tienne toujours en entier.
    val buttons: @Composable () -> Unit = {
        val w = if (narrow) Modifier.fillMaxWidth() else Modifier
        if (game != null) {
            SkinButton("Reprendre la partie", primary = true, modifier = w, onClick = onResume)
            SkinButton("Tous mes jeux", modifier = w, onClick = onOpenGames)
        } else {
            SkinButton("Ouvrir mes jeux", primary = true, modifier = w, onClick = onOpenGames)
            if (empty) SkinButton("Ouvrir l'Atelier", modifier = w, onClick = onOpenAtelier)
        }
    }
    if (narrow) Column(box, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (game != null) GameCase(game.system, game.title, cover, 104.dp, maxWidth = 104.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) { texts() }
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) { buttons() }
    } else Row(box, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        if (game != null) GameCase(game.system, game.title, cover, 150.dp, maxWidth = 150.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) { texts(); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { buttons() } }
    }
}

/**
 * Une console de « Tes consoles » : la vraie console en grand (vue détourée ou photo), son nom et son nombre de jeux. Sans image, son logo ;
 * sans logo, son nom seul.
 */
@Composable
internal fun ConsoleTile(sys: String, count: Int, logo: String?, photo: String?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val dark by androidx.compose.runtime.produceState(false, logo, photo) {
        value = photo == null && logo != null && kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            photoFrame(logo)?.color?.let { 0.299f * it.red + 0.587f * it.green + 0.114f * it.blue < 0.38f } ?: false
        }
    }
    Column(
        Modifier.width(164.dp).fillMaxSize().focusRing(shape).clip(shape)
            .background(Brush.linearGradient(listOf(Skin.accent.copy(alpha = 0.20f).compositeOver(Skin.surface2), Skin.surface)))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val img = photo ?: logo
        Box(
            Modifier.fillMaxWidth().weight(1f).then(if (dark) Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFFE9ECF2)).padding(8.dp) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (img != null) coil.compose.AsyncImage(java.io.File(img), RomSystems.label(sys), Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
            else Picto(R.drawable.ic_m_sports_esports, Skin.accent, 46.dp)
        }
        Text(sysLabel(sys), color = Skin.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(if (count > 1) "$count jeux" else "$count jeu", color = Skin.muted, fontSize = 12.5.sp)
    }
}

/** Le détail d'un jour : chaque jeu joué, du plus long au plus court. */
@Composable
private fun DayDialog(day: String, ui: AppUi, byPath: Map<String, Game>, cover: (Game) -> String?, onOpen: (Game) -> Unit, onClose: () -> Unit) {
    val date = remember(day) { java.time.LocalDate.parse(day).format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", java.util.Locale.FRANCE)).replaceFirstChar { it.uppercase() } }
    val total = ui.playDays[day] ?: 0L
    val games = remember(ui.playLog, day) { ui.playLog.filterKeys { it.first == day }.map { it.key.second to it.value }.sortedByDescending { it.second } }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onClose, title = { Text(date) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (total > 0) "${playLabel(total)} de jeu" + (if (games.size > 1) " sur ${games.size} jeux" else "") else "Pas de partie ce jour-là.", color = Skin.soft, fontSize = 14.sp)
                games.forEach { (path, sec) ->
                    val g = byPath[path]
                    val shape = RoundedCornerShape(12.dp)
                    Row(
                        Modifier.fillMaxWidth().clip(shape).background(Skin.line).then(if (g != null) Modifier.clickable(role = Role.Button) { onClose(); onOpen(g) } else Modifier).padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(Modifier.width(34.dp).height(44.dp).clip(RoundedCornerShape(6.dp)).background(Skin.surface2), contentAlignment = Alignment.Center) {
                            g?.let(cover)?.let { coil.compose.AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop) }
                        }
                        Column(Modifier.weight(1f)) {
                            Text(g?.title ?: path.substringAfterLast('/').substringBeforeLast('.'), color = Skin.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(g?.systemLabel ?: "n'est plus sur l'appareil", color = Skin.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            // La part du jour prise par ce jeu, d'un coup d'œil.
                            Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Skin.surface2)) {
                                Box(Modifier.fillMaxWidth((sec.toFloat() / games.first().second.coerceAtLeast(1L)).coerceIn(0.03f, 1f)).height(4.dp).background(Skin.accent))
                            }
                        }
                        Text(playLabel(sec), color = Skin.accent, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (total > 0 && games.isEmpty()) Text("Le détail par jeu est noté depuis cette version : il apparaîtra pour tes prochaines parties.", color = Skin.muted, fontSize = 13.sp, lineHeight = 17.sp)
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClose) { Text("Fermer") } },
    )
}

/** Les sept derniers jours en barres, le total de la semaine et la console la plus jouée. */
@Composable
private fun WeekCard(ui: AppUi, byPath: Map<String, Game>, modifier: Modifier, onDay: (String) -> Unit) {
    val today = remember { java.time.LocalDate.now() }
    val days = (6 downTo 0).map { today.minusDays(it.toLong()) }
    val values = days.map { ui.playDays[it.toString()] ?: 0L }
    val max = values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    val week = values.sum()
    val letters = listOf("L", "M", "M", "J", "V", "S", "D")
    // La console la plus jouée de ces sept jours (et non depuis toujours).
    val top = remember(ui.playLog, byPath) {
        val recent = days.map { it.toString() }.toSet()
        ui.playLog.entries.filter { it.key.first in recent }.groupBy { byPath[it.key.second]?.system }.filterKeys { it != null }.mapValues { e -> e.value.sumOf { it.value } }.maxByOrNull { it.value }?.key
    }
    Column(modifier.clip(RoundedCornerShape(22.dp)).background(Skin.surface).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Ta semaine", Modifier.weight(1f), color = Skin.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("touche un jour", color = Skin.muted, fontSize = 12.sp)
        }
        Row(Modifier.fillMaxWidth().height(84.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            days.forEachIndexed { i, d ->
                val shape = RoundedCornerShape(8.dp)
                Column(
                    Modifier.weight(1f).fillMaxSize().focusRing(shape).clip(shape).clickable(onClickLabel = "Voir ce jour", role = Role.Button) { onDay(d.toString()) }
                        .semantics { contentDescription = d.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", java.util.Locale.FRANCE)) + " : " + if (values[i] > 0) playLabel(values[i]) else "pas de partie" },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.Bottom),
                ) {
                    val h = (6f + 58f * values[i] / max).dp
                    Box(Modifier.fillMaxWidth().height(h).clip(RoundedCornerShape(6.dp)).background(if (i == 6) Skin.accent else Skin.line))
                    Text(letters[d.dayOfWeek.value - 1], color = Skin.muted, fontSize = 11.5.sp)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column { Text(if (week > 0) playLabel(week) else "0 min", color = Skin.text, fontSize = 20.sp, fontWeight = FontWeight.Bold); Text("jouées en 7 jours", color = Skin.soft, fontSize = 12.5.sp) }
            Column(horizontalAlignment = Alignment.End) {
                Text(top?.let { RomSystems.label(it) } ?: "—", color = Skin.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("la plus jouée", color = Skin.soft, fontSize = 12.5.sp)
            }
        }
    }
}
