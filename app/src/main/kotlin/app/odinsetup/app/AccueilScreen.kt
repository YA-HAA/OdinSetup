package app.odinsetup.app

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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth > 700.dp) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ResumeCard(last, last?.let { ui.playTotals[it.path] } ?: 0L, last?.let(cover), ui.library.isEmpty(), Modifier.weight(2f).height(236.dp), { last?.let(vm::launchGame) }, onOpenGames, onOpenAtelier)
                WeekCard(ui, byPath, Modifier.weight(1f).height(236.dp))
            } else Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ResumeCard(last, last?.let { ui.playTotals[it.path] } ?: 0L, last?.let(cover), ui.library.isEmpty(), Modifier.fillMaxWidth(), { last?.let(vm::launchGame) }, onOpenGames, onOpenAtelier)
                WeekCard(ui, byPath, Modifier.fillMaxWidth())
            }
        }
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
                        SkinButton("Revenir au jeu", primary = true) { vm.backToGame(pkg) }
                        SkinButton("Fermer") { vm.closeOpenGame(pkg) }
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
                        Modifier.width(124.dp).focusRing(shape).clip(shape).clickable(role = Role.Button) { vm.openFiche(g) }.padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(Modifier.fillMaxWidth().height(124.dp), contentAlignment = Alignment.BottomCenter) { GameCase(g.system, g.title, cover(g), 118.dp, maxWidth = 112.dp) }
                        Text(g.title, color = Skin.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(g.systemLabel + (ui.playTotals[g.path]?.let { " · " + playLabel(it) } ?: ""), color = Skin.muted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        val consoles = remember(ui.library) { ui.library.groupingBy { it.system }.eachCount().entries.sortedByDescending { it.value } }
        if (consoles.isNotEmpty()) {
            SectionTitle("Tes consoles")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(consoles, key = { it.key }) { (sys, n) ->
                    val shape = RoundedCornerShape(12.dp)
                    Row(
                        Modifier.focusRing(shape).clip(shape).background(Skin.surface).clickable(role = Role.Button) { vm.openConsole(sys); onOpenGames() }.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(RomSystems.label(sys), color = Skin.text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                        Text(n.toString(), color = Skin.muted, fontSize = 13.sp)
                    }
                }
            }
        }
        Text("${ui.library.size} jeux · ${consoles.size} consoles", color = Skin.muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 10.dp))
    }
}

@Composable
private fun ResumeCard(
    game: Game?, played: Long, cover: String?, empty: Boolean, modifier: Modifier,
    onResume: () -> Unit, onOpenGames: () -> Unit, onOpenAtelier: () -> Unit,
) {
    Row(
        modifier.clip(RoundedCornerShape(22.dp)).background(Color(0xFF16233F)).padding(20.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        if (game != null) GameCase(game.system, game.title, cover, 150.dp, maxWidth = 150.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (game != null) {
                Text("REPRENDRE · " + game.systemLabel.uppercase(), color = Skin.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(game.title, color = Skin.text, fontSize = 28.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(if (played > 0) playLabel(played) + " de jeu" else "Le temps de jeu se compte à partir de maintenant", color = Skin.soft, fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SkinButton("Reprendre la partie", primary = true, onClick = onResume)
                    SkinButton("Tous mes jeux", onClick = onOpenGames)
                }
            } else {
                Text(if (empty) "BIENVENUE" else "PRÊT À JOUER", color = Skin.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
                Text(if (empty) "Aucun jeu trouvé pour l'instant" else "Lance un jeu, il t'attendra ici", color = Skin.text, fontSize = 26.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (empty) "Installe tes émulateurs depuis l'Atelier, pose tes jeux dans le dossier Roms, puis ouvre l'onglet Jeux."
                    else "Le dernier jeu lancé s'affiche ici pour le reprendre en un appui.",
                    color = Skin.soft, fontSize = 14.sp, lineHeight = 20.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SkinButton("Ouvrir mes jeux", primary = true, onClick = onOpenGames)
                    if (empty) SkinButton("Ouvrir l'Atelier", onClick = onOpenAtelier)
                }
            }
        }
    }
}

/** Les sept derniers jours en barres, le total de la semaine et la console la plus jouée. */
@Composable
private fun WeekCard(ui: AppUi, byPath: Map<String, Game>, modifier: Modifier) {
    val today = remember { java.time.LocalDate.now() }
    val days = (6 downTo 0).map { today.minusDays(it.toLong()) }
    val values = days.map { ui.playDays[it.toString()] ?: 0L }
    val max = values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    val week = values.sum()
    val letters = listOf("L", "M", "M", "J", "V", "S", "D")
    val top = remember(ui.playTotals, byPath) {
        ui.playTotals.entries.groupBy { byPath[it.key]?.system }.filterKeys { it != null }.mapValues { e -> e.value.sumOf { it.value } }.maxByOrNull { it.value }?.key
    }
    Column(modifier.clip(RoundedCornerShape(22.dp)).background(Skin.surface).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Ta semaine", color = Skin.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth().height(84.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            days.forEachIndexed { i, d ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val h = (6f + 58f * values[i] / max).dp
                    Box(Modifier.fillMaxWidth().height(h).clip(RoundedCornerShape(6.dp)).background(if (i == 6) Skin.accent else Color(0xFF2A3142)))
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
