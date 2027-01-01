package app.odinsetup.app

import app.odinsetup.app.logic.*
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.odinsetup.autosetup.RomSystems
import app.odinsetup.library.Game
import app.odinsetup.library.LibrarySystems
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import kotlin.math.abs

/** « Consoles » qui n'en sont pas : jeux favoris et derniers jeux lancés. */
internal const val SYS_FAVORITES = "favoris"
internal const val SYS_RECENTS = "recents"

/** Nom affiché d'une console, y compris Favoris et Récents. */
internal fun sysLabel(key: String?): String = when (key) { SYS_FAVORITES -> "Favoris"; SYS_RECENTS -> "Récents"; else -> RomSystems.label(key).substringBefore(" (") }

/** Couleur d'ambiance de chaque console (fond de sa tuile et halo). */
internal fun tint(system: String): Color = when (system) {
    SYS_FAVORITES -> Color(0xFFE0A526); SYS_RECENTS -> Color(0xFF26A69A)
    "gb", "gbc" -> Color(0xFF8BAC0F); "gba" -> Color(0xFF5B4FCF); "nes" -> Color(0xFFC62828); "snes" -> Color(0xFF7B1FA2)
    "n64" -> Color(0xFF2E7D32); "nds", "n3ds" -> Color(0xFF0097A7); "gc" -> Color(0xFF512DA8); "wii", "wiiu" -> Color(0xFF29B6F6)
    "switch" -> Color(0xFFE53935); "psx", "ps2", "ps3", "psp", "psvita" -> Color(0xFF1565C0); "megadrive", "mastersystem", "gamegear", "saturn", "dreamcast", "sega32x", "segacd" -> Color(0xFF0D47A1)
    "xbox", "xbox360" -> Color(0xFF2E9B3A)
    "pcengine" -> Color(0xFFEF6C00); "arcade" -> Color(0xFFFFB300); else -> Color(0xFF455A64)
}

/**
 * Front-end « skeuomorphisme tactile 2.5D » : ruban des consoles, puis étagère de supports physiques (cartouches, boîtiers, disques)
 * qui s'inclinent sous le doigt ; glisser vers le bas ou appuyer sur A « insère » le jeu et le lance. Fond flouté animé par jeu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FrontEndScreen(onList: () -> Unit, vm: AppViewModel = viewModel(), onGoto: (Int, Int) -> Unit = { _, _ -> }) {
    val ui by vm.ui.collectAsState()
    val resumed by rememberResumed()
    LaunchedEffect(Unit) { vm.firstLaunch.refreshManualSteps(); vm.images.refreshImagesCache() }
    // Lecture de la bibliothèque à l'ouverture, et à chaque retour dans l'appli tant qu'elle n'a pas abouti (Shizuku démarré entre-temps).
    LaunchedEffect(resumed) { if (resumed && !ui.libraryScanned) vm.library.scanLibrary() }
    // Gardée même si Android recrée l'écran (rotation, retour depuis l'accueil, manette branchée) : on retrouve la console où l'on était.
    var system by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    // Dernière console vue au milieu : en revenant d'une console, on la retrouve au lieu de repartir de la première.
    var lastSystem by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(system) { system?.let { lastSystem = it } }
    val gamepad = ui.gamepadConnected
    var selectedGame by remember { mutableStateOf<Game?>(null) }
    var inserting by remember { mutableStateOf<Game?>(null) }
    // Silence juste après un lancement : ni musique ni vidéo pendant que l'émulateur prend la main.
    var hush by remember { mutableStateOf(false) }
    LaunchedEffect(hush) { if (hush) { kotlinx.coroutines.delay(8000); hush = false } }
    val bySystem = remember(ui.library, ui.favorites, ui.recents) {
        val byPath = ui.library.associateBy { it.path }
        val extra = LinkedHashMap<String, List<Game>>()
        ui.recents.mapNotNull { byPath[it] }.takeIf { it.isNotEmpty() }?.let { extra[SYS_RECENTS] = it }
        ui.library.filter { it.path in ui.favorites }.takeIf { it.isNotEmpty() }?.let { extra[SYS_FAVORITES] = it }
        extra + ui.library.groupBy { it.system }
    }
    // Récents et Favoris d'abord, puis Ports & Natif, puis les consoles par ordre alphabétique.
    // Auto-test avec captures : il choisit la console affichée et joue l'insertion au ralenti, sans lancer le jeu.
    var demoInsert by remember { mutableStateOf(false) }
    LaunchedEffect(ui.demo) {
        val d = ui.demo ?: return@LaunchedEffect
        system = d.system; selectedGame = null
        inserting = null; demoInsert = false
        if (d.insert && d.system != null) {
            kotlinx.coroutines.delay(300)
            bySystem[d.system].orEmpty().minByOrNull { it.title.lowercase() }?.let { demoInsert = true; inserting = it }
        }
    }
    val systems = remember(bySystem) { bySystem.keys.sortedBy { when (it) { SYS_RECENTS -> " 0"; SYS_FAVORITES -> " 1"; RomSystems.PORTS -> " 2"; else -> RomSystems.label(it) } } }
    // Une console ouverte qui se vide (dernier favori retiré…) : retour au ruban.
    if (system != null && system !in bySystem) system = null
    val focus = remember { FocusRequester() }
    LaunchedEffect(system) { runCatching { focus.requestFocus() } }
    // Console demandée depuis l'accueil (« Tes consoles ») : on l'ouvre dès qu'elle est connue.
    LaunchedEffect(ui.openSystem, systems) { ui.openSystem?.let { s -> if (s in bySystem) { system = s; selectedGame = null; vm.library.consoleOpened() } } }
    val welcoming = !ui.libraryWelcomed && ui.library.isNotEmpty() && !ui.libraryBusy && ui.demo == null
    var welcomeStep by remember { mutableStateOf(0) }

    // Musique d'ambiance : celle de la console ouverte, sinon celle du menu. Coupée pendant un lancement, quand une vidéo a le son, et quand l'appli n'est plus à l'écran.
    val music = remember { AmbientMusic() }
    DisposableEffect(Unit) { onDispose { music.release() } }
    val track = if (ui.musicOn) (ui.musicFiles[system ?: "menu"] ?: ui.musicFiles["menu"]) else null
    val quiet = inserting != null || ui.insertPath != null || hush || !resumed
    val videoWithSound = ui.previewMode == "sound" && system != null && selectedGame?.let { ui.videos[it.path] } != null
    LaunchedEffect(track, quiet, videoWithSound) { if (track != null && !quiet && !videoWithSound) music.play(track) else music.pause() }

    Box(Modifier.fillMaxSize().background(Color.Black).focusRequester(focus).focusable()
        .onPreviewKeyEvent { e ->
            // Écran de bienvenue affiché : la manette le pilote, et rien ne passe à l'écran qu'il recouvre.
            if (welcoming) {
                val pad = e.key in setOf(Key.ButtonA, Key.ButtonB, Key.ButtonX, Key.ButtonY, Key.Enter, Key.DirectionCenter, Key.Escape, Key.DirectionLeft, Key.DirectionRight,
                    Key.DirectionUp, Key.DirectionDown, Key.ButtonL1, Key.ButtonR1, Key.ButtonL2, Key.ButtonR2)
                if (pad && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) when (e.key) {
                    Key.ButtonB, Key.Escape -> if (ui.ssBusy) vm.images.stopDownload() else vm.images.finishWelcome()
                    Key.ButtonA, Key.Enter, Key.DirectionCenter -> if (!ui.ssBusy) { if (welcomeStep == 0) vm.images.refreshSupports(); vm.images.finishWelcome() }
                    Key.ButtonX -> if (!ui.ssBusy && welcomeStep == 0 && vm.images.ssDevId.isNotBlank() && vm.images.ssDevPass.isNotBlank()) { welcomeStep = 1; vm.images.downloadSupports() }
                    else -> {}
                }
                return@onPreviewKeyEvent pad
            }
            val shoulder = e.key == Key.ButtonL2 || e.key == Key.ButtonR2
            if (e.type == KeyEventType.KeyUp && (e.key == Key.ButtonB || e.key == Key.Escape) && system != null) { system = null; true }
            else if (shoulder && system != null && systems.size > 1) {
                // L2 : console précédente ; R2 : console suivante (L1 / R1 changent d'onglet, partout). Le relâchement est avalé aussi : sinon il changerait de sous-menu.
                if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) {
                    val i = systems.indexOf(system).coerceAtLeast(0); val n = systems.size
                    system = systems[if (e.key == Key.ButtonL2) (i - 1 + n) % n else (i + 1) % n]; selectedGame = null
                }
                true
            } else false
        }) {
        RomReportDialogs(ui, vm)
        Backdrop(ui, vm, system, selectedGame, bySystem, playVideo = !quiet)
        system?.let { FloatingBackground(it, ui.frontBg, ui.customAssets[it], Skin.accent) }
        Column(Modifier.fillMaxSize()) {
            var display by remember { mutableStateOf(false) }
            if (display) DisplayDialog(ui, vm) { display = false }
            val onBar = Color.White.copy(alpha = 0.14f)
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val sys = system
                // Au niveau des consoles : retour à l'accueil. Dans une console : retour aux consoles.
                if (sys == null) RoundIcon(R.drawable.ic_m_home, "Accueil", bg = onBar) { onGoto(0, 0) }
                else RoundIcon(R.drawable.ic_m_arrow_back, "Retour aux consoles", bg = onBar) { system = null }
                Column(Modifier.weight(1f)) {
                    Text(if (sys == null) "Tes consoles" else sysLabel(sys), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (sys != null) Text(bySystem[sys].orEmpty().size.let { if (it > 1) "$it jeux" else "$it jeu" }, color = Color.White.copy(alpha = 0.7f), fontSize = 12.5.sp)
                }
                if (sys == null) RoundIcon(R.drawable.ic_m_search, "Rechercher", bg = onBar) { onGoto(1, 2) }
                else {
                    RoundIcon(R.drawable.ic_m_casino, "Un jeu au hasard", bg = onBar) { bySystem[sys].orEmpty().randomOrNull()?.let { inserting = it } }
                    RoundIcon(R.drawable.ic_m_tune, "Affichage", bg = onBar) { display = true }
                }
                if (sys == null) RoundIcon(R.drawable.ic_m_refresh, "Actualiser", tint = if (ui.libraryBusy) Skin.accent else Color.White, bg = onBar) { if (!ui.libraryBusy && !ui.coversBusy) vm.library.scanLibrary() }
                RoundIcon(R.drawable.ic_m_view_list, "Mode liste", bg = onBar, onClick = onList)
            }
            if (ui.coversBusy) Text(ui.identifyPercent?.let { "Reconnaissance des jeux par leur contenu… $it %" } ?: "Recherche des jaquettes…",
                Modifier.fillMaxWidth().padding(horizontal = 16.dp), color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, textAlign = TextAlign.Center)
            ui.libraryMsg?.takeIf { ui.library.isNotEmpty() }?.let {
                // Un appui efface le message une fois lu.
                Text(it, Modifier.fillMaxWidth().clickable(onClickLabel = "Effacer le message") { vm.library.clearLibraryMsg() }.padding(horizontal = 16.dp, vertical = 2.dp), color = Color(0xFFFFCC80), fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            if (ui.library.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(ui.libraryMsg ?: if (ui.libraryBusy) "Recherche des jeux…" else "Aucun jeu trouvé.", color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(32.dp))
                }
            } else Crossfade(system, Modifier.fillMaxSize(), animationSpec = tween(300), label = "vue") { sys ->
                if (sys == null) ConsoleHub(
                    systems, bySystem, ui, start = lastSystem, gamepad = gamepad, onCenter = { lastSystem = it },
                    onOpen = { vm.library.noteFrontEnd("ouvre la console $it"); system = it; selectedGame = null },
                    onPlay = { vm.library.noteFrontEnd("lance ${it.system} · rangée des consoles"); inserting = it }, onFiche = { vm.library.openFiche(it) },
                )
                else Column(Modifier.fillMaxSize()) {
                    ConsoleStrip(systems, sys, ui) { system = it; selectedGame = null }
                    // Les récents restent dans l'ordre du plus récent au plus ancien ; partout ailleurs, ordre alphabétique.
                    val games = bySystem[sys].orEmpty().let { list -> if (sys == SYS_RECENTS) list else list.sortedBy { it.title.lowercase() } }
                    Shelf(sys, games, ui, vm, gamepad, onRename = { vm.cleanup.planRename(); onList() }, onLaunch = { inserting = it }) { selectedGame = it }
                }
            }
        }
        if (welcoming) WelcomeOverlay(ui, vm, bySystem, welcomeStep) { welcomeStep = it }
        ui.demo?.takeIf { it.board >= 0 }?.let { ConsoleBoard(ui.consolePhotos, it.board) }
        inserting?.let { g ->
            // Une animation par jeu : un autre jeu repart toujours du début (sinon la suivante reprenait là où la précédente en était).
            androidx.compose.runtime.key(g.path, demoInsert) {
                InsertAnimation(
                    g, mediaFor(g, ui), LibrarySystems.coverUrl(g, ui.covers[g.path]) ?: ui.coverUrls[g.path], ui.supportImages[g.path], ui.consolePhotos[g.system],
                    slow = if (demoInsert) 3 else 1, views = ui.consoleViews[g.system], screen = remember(g.path) { vm.images.titleShot(g) },
                    onStart = { ms -> if (demoInsert) vm.selfTest.demoInsertStarted(ms) },
                ) {
                    if (demoInsert) { demoInsert = false; inserting = null } else { hush = true; vm.launcher.launchGame(g); inserting = null }
                }
            }
        }
    }
}

/** Insertion puis lancement depuis un autre écran que le mode console (fiche du jeu) : la même animation, par-dessus tout. */
@Composable
internal fun PlayWithInsert(game: Game, ui: AppUi, vm: AppViewModel, onDone: () -> Unit) {
    InsertAnimation(
        game, mediaFor(game, ui), LibrarySystems.coverUrl(game, ui.covers[game.path]) ?: ui.coverUrls[game.path], ui.supportImages[game.path], ui.consolePhotos[game.system],
        views = ui.consoleViews[game.system], screen = remember(game.path) { vm.images.titleShot(game) },
    ) { vm.launcher.launchGame(game); onDone() }
}

/** Fond : jaquettes qui flottent doucement derrière un voile ; sur l'étagère, capture du jeu choisi, floutée et en lent zoom. */
@Composable
private fun Backdrop(ui: AppUi, vm: AppViewModel, system: String?, game: Game?, bySystem: Map<String, List<Game>>, playVideo: Boolean = true) {
    // Ces deux horloges ne sont lues que dans des calques, trente fois par seconde : le fond bouge sans faire retravailler l'écran.
    val c1 = rememberClock(80000, fps = 30)
    val c2 = rememberClock(28000, fps = 30)
    fun drift() = 1f - abs(2f * c1.value - 1f)
    fun zoom() = 1.08f + 0.14f * (1f - abs(2f * c2.value - 1f))
    // Le fond du thème choisi, plus sombre vers le bas pour que les jeux ressortent.
    Box(Modifier.fillMaxSize().themeBackdrop())
    if (game != null) {
        val url = LibrarySystems.snapUrl(game, ui.covers[game.path]) ?: LibrarySystems.coverUrl(game, ui.covers[game.path])
        Crossfade(url, Modifier.fillMaxSize(), animationSpec = tween(700), label = "snap") { u ->
            if (u != null) AsyncImage(u, null, Modifier.fillMaxSize().graphicsLayer { val z = zoom(); scaleX = z; scaleY = z; translationX = (drift() - 0.5f) * 60f; alpha = 0.55f }.blur(28.dp), contentScale = ContentScale.Crop)
        }
        // Vidéo d'aperçu (téléchargée depuis ScreenScraper) : elle remplace le fond dès que le jeu reste choisi un instant.
        val video = if (playVideo && ui.previewMode != "off") ui.videos[game.path] else null
        if (video != null) {
            var show by remember(video) { mutableStateOf(false) }
            LaunchedEffect(video) { kotlinx.coroutines.delay(900); show = true }
            if (show) VideoPreview(video, sound = ui.previewMode == "sound", modifier = Modifier.fillMaxSize().alpha(0.85f))
        }
    } else {
        // Jaquettes flottantes : quelques-unes, très floues, qui dérivent lentement.
        val covers = remember(ui.library, system, ui.covers) {
            (if (system != null) bySystem[system].orEmpty() else ui.library).shuffled().take(6).mapNotNull { g -> LibrarySystems.coverUrl(g, ui.covers[g.path])?.let { g to it } }
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            covers.forEachIndexed { i, (g, u) ->
                AsyncImage(
                    u, null,
                    Modifier.size(220.dp).graphicsLayer { val phase = (i * 0.37f + drift()) % 1f; translationX = (i * 190f + phase * 260f) % (maxWidth.toPx() + 200f) - 100f; translationY = (i % 3) * 260f + phase * 80f; rotationZ = (i - 3) * 6f + phase * 8f }
                        .blur(6.dp).alpha(0.32f),
                    contentScale = ContentScale.Crop,
                )
            }
        }
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x66000000), Color(0xCC000000)))))
}

/** Étagère : supports posés côte à côte, le support centré est mis en avant, incliné par le doigt, et s'« insère » en glissant vers le bas. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CarouselShelf(games: List<Game>, ui: AppUi, vm: AppViewModel, gamepad: Boolean, onRename: () -> Unit, onLaunch: (Game) -> Unit, onSelect: (Game?) -> Unit) {
    val state = rememberLazyListState()
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val centered by remember(state) { androidx.compose.runtime.derivedStateOf {
        val info = state.layoutInfo
        val mid = (info.viewportStartOffset + info.viewportEndOffset) / 2f
        info.visibleItemsInfo.minByOrNull { abs((it.offset + it.size / 2f) - mid) }?.index ?: 0
    } }
    LaunchedEffect(centered, games) {
        onSelect(games.getOrNull(centered))
        // La liste peut raccourcir d'un coup (ROMs isolées, favori retiré) : la plage reste toujours valide.
        val from = (centered - 3).coerceIn(0, games.size)
        vm.images.loadSupports(games.subList(from, (centered + 4).coerceIn(from, games.size)))
    }
    val focus = remember { FocusRequester() }
    // Au premier affichage, puis chaque fois que la fiche d'un jeu ou le diagnostic de lancement se referme : la manette revient ici.
    LaunchedEffect(ui.fiche == null && ui.launchDiag == null) { if (ui.fiche == null && ui.launchDiag == null) runCatching { focus.requestFocus() } }
    BoxWithConstraints(Modifier.fillMaxSize().focusRequester(focus).focusable().onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (e.key) {
            Key.DirectionRight -> { scope.launch { state.animateScrollToItem((centered + 1).coerceAtMost(games.lastIndex).coerceAtLeast(0)) }; true }
            Key.DirectionLeft -> { scope.launch { state.animateScrollToItem((centered - 1).coerceAtLeast(0)) }; true }
            // Seul un nouvel appui lance le jeu : A resté enfoncé depuis le ruban des consoles ne compte pas.
            Key.ButtonA, Key.Enter, Key.DirectionCenter -> { if (e.nativeKeyEvent.repeatCount == 0) games.getOrNull(centered)?.let { vm.library.noteFrontEnd("lance ${it.system} · bouton A"); onLaunch(it) }; true }
            Key.ButtonY -> { if (e.nativeKeyEvent.repeatCount == 0) games.getOrNull(centered)?.let(vm.library::toggleFavorite); true }
            Key.ButtonX -> { if (e.nativeKeyEvent.repeatCount == 0) games.getOrNull(centered)?.let(vm.library::openFiche); true }
            else -> false
        }
    }) {
        // Écran large (console portable, téléphone couché) : les jeux à gauche, le titre et les actions à droite. Écran haut : l'un sous l'autre.
        val wide = maxWidth > maxHeight * 1.25f
        val strip: @Composable (Modifier) -> Unit = { m ->
            BoxWithConstraints(m) {
                // Les supports sont dessinés en 250 × 320 : agrandis quand il y a la place, réduits quand la hauteur manque.
                val s = minOf(maxHeight / 330.dp, maxWidth / 300.dp).coerceIn(0.45f, 1.45f)
                val pad = ((maxWidth - 250.dp * s) / 2).coerceAtLeast(0.dp)
                LazyRow(
                    state = state, modifier = Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = pad),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, flingBehavior = rememberSnapFlingBehavior(state),
                ) {
                    itemsIndexed(games, key = { _, g -> g.path }) { index, g ->
                        // Écart au centre (-1 à 1), lu au moment de dessiner : faire défiler ne recompose pas les supports, seuls leurs calques bougent.
                        val dist = remember(state, index) { {
                            val l = state.layoutInfo
                            val half = (l.viewportEndOffset - l.viewportStartOffset) / 2f
                            val me = l.visibleItemsInfo.firstOrNull { it.index == index }
                            if (me == null || half <= 0f) 1f else ((me.offset + me.size / 2f) - (l.viewportStartOffset + half)) / half
                        } }
                        Box(Modifier.size(250.dp * s, 320.dp * s), contentAlignment = Alignment.Center) {
                            Box(Modifier.requiredSize(250.dp, 320.dp).graphicsLayer { scaleX = s; scaleY = s }, contentAlignment = Alignment.Center) {
                                SupportFor(g, ui, vm, dist, selected = index == centered, onTap = {
                                    if (index == centered) { vm.library.noteFrontEnd("lance ${g.system} · toucher"); onLaunch(g) } else scope.launch { state.animateScrollToItem(index) }
                                }, onInsert = { vm.library.noteFrontEnd("lance ${g.system} · glissement (support ${LibrarySystems.media(g.system)})"); onLaunch(g) })
                            }
                        }
                    }
                }
            }
        }
        val details: @Composable () -> Unit = {
            val g = games.getOrNull(centered)
            Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = if (wide) 4.dp else 18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val fav = g != null && g.path in ui.favorites
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(g?.title.orEmpty(), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 23.sp, lineHeight = 28.sp, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
                    Text("${centered + 1} sur ${games.size}" + (g?.let { ui.playTotals[it.path] }?.takeIf { it > 0 }?.let { " · ${playLabel(it)} de jeu" } ?: ""), color = Color.White.copy(alpha = 0.65f), fontSize = 13.5.sp)
                }
                // Ce qu'il faut savoir avant de lancer : fichier abîmé, mauvais format, jeu signalé, ou façon dont un jeu Switch sera lancé.
                g?.let { ui.issueOf(it.path) }?.let { Text(it, color = Skin.warn, fontSize = 13.sp, lineHeight = 17.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                when (val b = g?.let { ui.peanutsBadges[it.path] }) {
                    is app.odinsetup.library.PeanutsBadge.Native -> Text("Tourne sans émulateur, avec Peanuts · version ${b.game.update.ifBlank { "à vérifier" }}", color = Skin.ok, fontSize = 13.sp, textAlign = TextAlign.Center)
                    is app.odinsetup.library.PeanutsBadge.NeedsUpdate -> Text("Sans émulateur après la mise à jour ${b.game.update.ifBlank { "du jeu" }}", color = Skin.warn, fontSize = 13.sp, textAlign = TextAlign.Center)
                    else -> {}
                }
                if (g != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val round = Color.White.copy(alpha = 0.14f)
                    RoundIcon(if (fav) R.drawable.ic_m_star else R.drawable.ic_m_star_outline, if (fav) "Retirer des favoris" else "Mettre en favori", tint = if (fav) Skin.accent else Color.White, bg = round, size = 50.dp) { vm.library.toggleFavorite(g) }
                    SkinButton("Jouer", primary = true, modifier = Modifier.weight(1f)) { vm.library.noteFrontEnd("lance ${g.system} · bouton Jouer"); onLaunch(g) }
                    RoundIcon(R.drawable.ic_m_info, "Fiche du jeu", tint = Color.White, bg = round, size = 50.dp) { vm.library.openFiche(g) }
                    var tools by remember { mutableStateOf(false) }
                    Box {
                        RoundIcon(R.drawable.ic_m_more_vert, "Outils", tint = Color.White, bg = round, size = 50.dp) { tools = true }
                        androidx.compose.material3.DropdownMenu(tools, { tools = false }) {
                            androidx.compose.material3.DropdownMenuItem({ Text("Mettre de côté") }, { tools = false; vm.library.setAside(listOf(g), true) })
                            androidx.compose.material3.DropdownMenuItem({ Text("Supprimer") }, { tools = false; vm.cleanup.askDelete(listOf(g)) })
                            if (ui.romChecks.isNotEmpty()) androidx.compose.material3.DropdownMenuItem({ Text("Analyser les jeux") }, { tools = false; vm.cleanup.openRomReport(true) })
                            if (ui.covers.isNotEmpty() && !ui.libraryBusy) androidx.compose.material3.DropdownMenuItem({ Text("Renommer d'après les jaquettes") }, { tools = false; onRename() })
                        }
                    }
                }
                Text(
                    if (gamepad) "A jouer · X fiche · Y favori · L2 R2 console voisine · B retour" else "Glisse le jeu vers le bas pour l'insérer",
                    color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp, textAlign = TextAlign.Center,
                )
            }
        }
        if (wide) Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            strip(Modifier.weight(1f).fillMaxHeight())
            Box(Modifier.width(320.dp).fillMaxHeight().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) { details() }
        } else Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            strip(Modifier.fillMaxWidth().weight(1f))
            details()
        }
    }
}

/** Étagère : la vue choisie dans « Affichage » (carrousel, grille ou liste). */
@Composable
private fun Shelf(system: String, games: List<Game>, ui: AppUi, vm: AppViewModel, gamepad: Boolean, onRename: () -> Unit, onLaunch: (Game) -> Unit, onSelect: (Game?) -> Unit) {
    when (ui.frontView) {
        "grid" -> { LaunchedEffect(system) { onSelect(null) }; GridShelf(games, ui, vm, onLaunch, onSelect) }
        "list" -> ListShelf(games, ui, vm, onLaunch, onSelect)
        else -> CarouselShelf(games, ui, vm, gamepad, onRename, onLaunch, onSelect)
    }
}

/** « Affichage » : tout ce qui change l'allure du mode console, au même endroit et appliqué tout de suite. */
@Composable
private fun DisplayDialog(ui: AppUi, vm: AppViewModel, onClose: () -> Unit) {
    @Composable
    fun choice(title: String, options: List<Pair<String, String>>, current: String, pick: (String) -> Unit) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, color = Skin.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { options.forEach { (k, label) -> Pill(label, current == k, true) { pick(k) } } }
        }
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onClose, title = { Text("Affichage") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                choice("Présentation des jeux", listOf("carousel" to "Carrousel", "grid" to "Grille", "list" to "Liste"), ui.frontView) { vm.settings.setFrontView(it) }
                choice("Style", listOf("supports" to "Boîtes et supports", "verre" to "Verre"), if (ui.glassStyle) "verre" else "supports") { vm.settings.setGlassStyle(it == "verre") }
                choice("Fond animé", listOf("mix" to "Tout", "buttons" to "Boutons", "logo" to "Logo", "none" to "Aucun"), ui.frontBg) { vm.settings.setFrontBg(it) }
                choice("Vidéo du jeu choisi", listOf("sound" to "Avec le son", "mute" to "Muette", "off" to "Aucune"), ui.previewMode) { vm.images.setPreviewMode(it) }
            }
        },
        confirmButton = { TextButton(onClose) { Text("Fermer") } },
    )
}

/** Arguments communs d'un support dessiné pour un jeu (textures perso, overlay, style). */
@Composable
private fun SupportFor(g: Game, ui: AppUi, vm: AppViewModel, dist: () -> Float, selected: Boolean, onTap: () -> Unit, onInsert: () -> Unit) {
    Support(
        g, mediaFor(g, ui), ui.glassStyle, ui.supportImages[g.path], ui.customAssets["overlay:${g.system}"], ui.covers[g.path], ui.coverUrls[g.path],
        ui.customAssets[g.system + (when (LibrarySystems.media(g.system)) { "disc" -> "_boitier"; "box" -> "_boitier"; else -> "_cartouche" })],
        ui.customAssets[g.system + "_disque"], dist, selected, onTap, onInsert, vm.images::coverFailed,
    )
}

/** Petit support (vue grille) : même rendu que l'étagère, en réduit et sans animation. Appui long : fiche du jeu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MiniSupport(g: Game, ui: AppUi, vm: AppViewModel, selected: Boolean = false, onTap: () -> Unit) {
    val media = mediaFor(g, ui)
    val overlayFile = ui.customAssets["overlay:${g.system}"]
    val ov = overlayFile?.let { OverlayTable.all[g.system] }
    val scan = ui.supportImages[g.path]
    LaunchedEffect(g.path) { vm.images.loadSupports(listOf(g)) }
    val url = ui.coverUrls[g.path] ?: LibrarySystems.coverUrl(g, ui.covers[g.path])
    Column(
        Modifier.padding(2.dp).clip(RoundedCornerShape(12.dp))
            .background(if (selected) Color.White.copy(alpha = 0.14f) else Color.Transparent)
            .border(2.dp, if (selected) Color.White.copy(alpha = 0.9f) else Color.Transparent, RoundedCornerShape(12.dp))
            .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onLongClick = { vm.library.openFiche(g) }, onClick = onTap).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(112.dp), contentAlignment = Alignment.Center) {
            when {
                ui.glassStyle -> if (media == "disc" || ov?.disc == true) GlassBubble(url, g.title, 104.dp, 0.5f, 0.5f, Modifier, vm.images::coverFailed) else GlassTile(url, g.title, 100.dp, 0f, 0.5f, 0.5f, Modifier, vm.images::coverFailed)
                // Jaquette reconnue : la grille montre les boîtiers, comme une étagère de jeux.
                media != "box" && (ui.covers[g.path] != null || ui.coverUrls[g.path] != null) -> GameCase(g.system, g.title, url, 106.dp, maxWidth = 108.dp, onCoverError = vm.images::coverFailed)
                scan != null -> ScanView(scan, media == "disc" || ov?.disc == true, 104.dp, NoSpin, Modifier)
                ov != null && overlayFile != null -> OverlayView(ov, overlayFile, url, g.title, if (ov.disc) 104.dp else if (ov.ratio > 1f) 78.dp else 104.dp, NoSpin, 0f, 0.5f, Modifier, vm.images::coverFailed)
                media == "disc" -> DiscView(url, null, g.title, NoSpin, Modifier.size(104.dp))
                media == "cart" -> CartridgeView(g.system, g.title, url, null, (cartSpec(g.system).width * 0.5f).dp, 0f, 0.5f, Modifier, vm.images::coverFailed)
                else -> Box(Modifier.width(80.dp).height(104.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFF242932))) {
                    url?.let { AsyncImage(it, g.title, Modifier.fillMaxSize(), contentScale = if (g.system == RomSystems.PORTS) ContentScale.Fit else ContentScale.Crop, onError = { e -> vm.images.coverFailed(e.result.throwable.toString()) }) }
                }
            }
        }
        Text((if (g.path in ui.favorites) "★ " else "") + g.title, color = Color.White, fontSize = 11.sp, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp).width(112.dp))
    }
}

/** Vue grille : tous les jeux de la console d'un coup ; toucher un jeu l'insère et le lance. Manette : croix pour se déplacer, A pour lancer, Y pour les favoris. */
@Composable
private fun GridShelf(games: List<Game>, ui: AppUi, vm: AppViewModel, onLaunch: (Game) -> Unit, onSelect: (Game?) -> Unit) {
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    // Le cadre de sélection n'apparaît qu'à partir du premier appui sur la manette : au doigt, il ne sert à rien.
    var sel by remember(games) { mutableStateOf(-1) }
    val focus = remember { FocusRequester() }
    // Au premier affichage, puis chaque fois que la fiche d'un jeu ou le diagnostic de lancement se referme : la manette revient ici.
    LaunchedEffect(ui.fiche == null && ui.launchDiag == null) { if (ui.fiche == null && ui.launchDiag == null) runCatching { focus.requestFocus() } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cols = ((maxWidth - 16.dp) / 124.dp).toInt().coerceAtLeast(1)
        fun move(delta: Int) {
            if (games.isEmpty()) return
            val next = if (sel < 0) 0 else (sel + delta).coerceIn(0, games.lastIndex)
            sel = next
            onSelect(games[next])
            // On ne fait défiler que si le jeu choisi sort de l'écran.
            if (grid.layoutInfo.visibleItemsInfo.none { it.index == next }) scope.launch { grid.animateScrollToItem((next - cols).coerceAtLeast(0)) }
        }
        LazyVerticalGrid(
            GridCells.Fixed(cols), Modifier.fillMaxSize().focusRequester(focus).focusable().onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionRight -> { move(1); true }
                    Key.DirectionLeft -> { move(-1); true }
                    Key.DirectionDown -> { move(cols); true }
                    Key.DirectionUp -> { move(-cols); true }
                    Key.ButtonA, Key.Enter, Key.DirectionCenter -> {
                        // Premier appui sans jeu choisi : il choisit le premier ; ensuite A lance le jeu encadré.
                        if (e.nativeKeyEvent.repeatCount == 0) { if (sel < 0) move(0) else games.getOrNull(sel)?.let { vm.library.noteFrontEnd("lance ${it.system} · bouton A (grille)"); onLaunch(it) } }
                        true
                    }
                    Key.ButtonY -> { if (e.nativeKeyEvent.repeatCount == 0) games.getOrNull(sel)?.let(vm.library::toggleFavorite); true }
                    Key.ButtonX -> { if (e.nativeKeyEvent.repeatCount == 0) games.getOrNull(sel)?.let(vm.library::openFiche); true }
                    else -> false
                }
            },
            state = grid, contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp),
        ) {
            gridItemsIndexed(games, key = { _, g -> g.path }) { i, g -> MiniSupport(g, ui, vm, selected = i == sel) { onLaunch(g) } }
        }
    }
}

/** Vue liste : titres à gauche, support du jeu sélectionné en grand à droite (comme RetroHrai!). Appui long sur un titre : sa fiche. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ListShelf(games: List<Game>, ui: AppUi, vm: AppViewModel, onLaunch: (Game) -> Unit, onSelect: (Game?) -> Unit) {
    var sel by remember(games) { mutableStateOf(0) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val g = games.getOrNull(sel)
    LaunchedEffect(sel, games) { onSelect(games.getOrNull(sel)); games.getOrNull(sel)?.let { vm.images.loadSupports(listOf(it)) } }
    val focus = remember { FocusRequester() }
    // Au premier affichage, puis chaque fois que la fiche d'un jeu ou le diagnostic de lancement se referme : la manette revient ici.
    LaunchedEffect(ui.fiche == null && ui.launchDiag == null) { if (ui.fiche == null && ui.launchDiag == null) runCatching { focus.requestFocus() } }
    Row(Modifier.fillMaxSize().focusRequester(focus).focusable().onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (e.key) {
            Key.DirectionDown -> { sel = (sel + 1).coerceAtMost(games.lastIndex).coerceAtLeast(0); scope.launch { listState.animateScrollToItem((sel - 2).coerceAtLeast(0)) }; true }
            Key.DirectionUp -> { sel = (sel - 1).coerceAtLeast(0); scope.launch { listState.animateScrollToItem((sel - 2).coerceAtLeast(0)) }; true }
            Key.ButtonA, Key.Enter, Key.DirectionCenter -> { if (e.nativeKeyEvent.repeatCount == 0) g?.let(onLaunch); true }
            Key.ButtonY -> { if (e.nativeKeyEvent.repeatCount == 0) g?.let(vm.library::toggleFavorite); true }
            Key.ButtonX -> { if (e.nativeKeyEvent.repeatCount == 0) g?.let(vm.library::openFiche); true }
            else -> false
        }
    }) {
        LazyColumn(Modifier.weight(0.5f).fillMaxSize(), state = listState, contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp, horizontal = 8.dp)) {
            itemsIndexed(games, key = { _, x -> x.path }) { i, x ->
                val on = i == sel
                Text(
                    (if (x.path in ui.favorites) "★ " else "") + x.title, color = if (on) Skin.onAccent else Color.White, fontSize = 15.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (on) Skin.accent else Color.Transparent)
                        .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onLongClick = { vm.library.openFiche(x) }) { if (on) onLaunch(x) else sel = i }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }
        BoxWithConstraints(Modifier.weight(0.5f).fillMaxSize(), contentAlignment = Alignment.Center) {
            // Le support garde sa taille de dessin (250 × 320) et il est réduit pour tenir dans la colonne, au lieu de déborder de l'écran.
            val s = minOf(1f, maxWidth / 262.dp, maxHeight / 336.dp)
            if (g != null) Box(Modifier.requiredSize(250.dp, 320.dp).graphicsLayer { scaleX = s; scaleY = s }, contentAlignment = Alignment.Center) {
                SupportFor(g, ui, vm, { 0f }, true, onTap = { onLaunch(g) }, onInsert = { onLaunch(g) })
            }
        }
    }
}

/** Support dessiné pour ce jeu : un jeu Switch compilé en natif (Peanuts) est un jeu PC, donc un boîtier ; sinon selon la console. */
private fun mediaFor(g: Game, ui: AppUi): String {
    if (g.system == "switch") { val b = ui.peanutsBadges[g.path]; if (b is app.odinsetup.library.PeanutsBadge.Native || b is app.odinsetup.library.PeanutsBadge.NeedsUpdate) return "box" }
    // PC Engine : une HuCard est une carte ; seuls les jeux CD sont des disques.
    if (g.system == "pcengine" && g.path.substringAfterLast('.').lowercase() !in setOf("chd", "cue", "iso", "ccd", "img", "bin", "m3u")) return "cart"
    return LibrarySystems.media(g.system)
}

/** Un support physique : cartouche, boîtier ou boîtier + disque qui tourne. */
@Composable
private fun Support(
    game: Game, media: String, glass: Boolean, scanFile: String?, overlayFile: String?, cover: String?, coverUrl: String?, texture: String?, discTexture: String?, dist: () -> Float, selected: Boolean,
    onTap: () -> Unit, onInsert: () -> Unit, onCoverError: (String) -> Unit,
) {
    val density = LocalDensity.current
    val tiltX = remember { Animatable(0f) }; val tiltY = remember { Animatable(0f) }; val insert = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    // Ombres et reflets : deux états seulement (choisi ou non) ; la taille et l'inclinaison, elles, suivent le doigt dans le calque ci-dessous.
    val near = if (selected) 1f else 0.45f
    val w = 190.dp
    val h = 260.dp
    val url = coverUrl ?: LibrarySystems.coverUrl(game, cover)
    val ctx = LocalContext.current
    var halo by remember(url) { mutableStateOf(Skin.accent) }
    LaunchedEffect(url, selected) {
        if (selected && url != null) runCatching {
            val res = sharedLoader(ctx).execute(coil.request.ImageRequest.Builder(ctx).data(url).allowHardware(false).size(96).build())
            val bmp = (res.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
            if (bmp != null) { val pal = androidx.palette.graphics.Palette.from(bmp).generate(); halo = Color(pal.getVibrantColor(pal.getDominantColor(halo.toArgb()))) }
        }
    }
    val haloAlpha by androidx.compose.animation.core.animateFloatAsState(if (selected) 0.6f else 0f, tween(400), label = "halo")
    // Un tour en 9 secondes : le disque tourne doucement, on a le temps de lire son étiquette.
    val spinClock = rememberClock(9000, running = selected)
    val spin: () -> Float = { if (selected) spinClock.value * 360f else 0f }
    val shineClock = rememberClock(4200, running = selected && glass)
    // Seul le style Verre suit cette horloge en composant ; les autres styles ne la lisent jamais.
    val shine = if (glass && selected) shineClock.value else 0.5f
    val ov = overlayFile?.let { OverlayTable.all[game.system] }
    // Mode d'affichage : verre (si choisi), overlay (si le pack est installé), sinon support dessiné selon la console.
    val mode = when { glass -> if (media == "disc" || ov?.disc == true) "gbubble" else "gtile"; scanFile != null -> "scan"; ov != null -> "overlay"; else -> media }
    Box(
        Modifier.width(250.dp).height(320.dp)
            .graphicsLayer {
                cameraDistance = 16f * density.density
                val d = dist()
                val close = 1f - abs(d).coerceIn(0f, 1f)
                val sc = 0.7f + 0.4f * close; scaleX = sc; scaleY = sc; alpha = 0.5f + 0.5f * close
                rotationY = -d * 32f + tiltY.value; rotationX = tiltX.value; translationY = insert.value
            }
            .pointerInput(selected) {
                if (!selected) return@pointerInput
                detectDragGestures(
                    onDrag = { c, d ->
                        c.consume()
                        scope.launch { tiltY.snapTo((tiltY.value + d.x * 0.15f).coerceIn(-22f, 22f)); tiltX.snapTo((tiltX.value - d.y * 0.1f).coerceIn(-14f, 14f)); if (d.y > 0) insert.snapTo((insert.value + d.y).coerceAtLeast(0f)) }
                    },
                    onDragEnd = {
                        scope.launch {
                            if (insert.value > 140f) { kotlinx.coroutines.withContext(FixedMotion) { insert.animateTo(420f, tween(180)) }; onInsert(); insert.snapTo(0f) }
                            launch { tiltX.animateTo(0f, spring(Spring.DampingRatioMediumBouncy)) }; launch { tiltY.animateTo(0f, spring(Spring.DampingRatioMediumBouncy)) }; launch { insert.animateTo(0f, spring(Spring.DampingRatioLowBouncy)) }
                        }
                    },
                    onDragCancel = { scope.launch { tiltX.animateTo(0f); tiltY.animateTo(0f); insert.animateTo(0f) } },
                )
            }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onTap),
        contentAlignment = Alignment.Center,
    ) {
        // Halo lumineux aux couleurs de la jaquette sélectionnée.
        if (haloAlpha > 0f) Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(halo.copy(alpha = haloAlpha), Color.Transparent))))
        if (mode == "gbubble") GlassBubble(url, game.title, 230.dp, near, shine, Modifier.align(Alignment.Center), onCoverError)
        if (mode == "gtile") GlassTile(url, game.title, 210.dp, tiltY.value, near, shine, Modifier.align(Alignment.Center), onCoverError)
        // Jaquette reconnue : elle est montrée dans son boîtier, et le support (cartouche ou disque) en sort devant, en plus petit.
        val cased = !glass && media != "box" && (cover != null || coverUrl != null) && (mode == "scan" || mode == "disc" || mode == "cart")
        // Le support est calé contre le bord droit du cadre : il sort un peu plus du boîtier quand le jeu est choisi, sans jamais dépasser du cadre
        // (un support qui dépasse est coupé net).
        val tuck by androidx.compose.animation.core.animateDpAsState(if (selected) 0.dp else 16.dp, tween(350), label = "sortie")
        if (cased) {
            GameCase(game.system, game.title, url, 218.dp, Modifier.align(Alignment.CenterStart).padding(start = 8.dp).offset(y = (-16).dp), maxWidth = 164.dp, tiltY = tiltY.value, onCoverError = onCoverError)
            val front = Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 42.dp).offset(x = -tuck)
            val isDisc = media == "disc" || ov?.disc == true
            if (mode == "scan" && scanFile != null) ScanView(scanFile, isDisc, if (isDisc) 126.dp else 116.dp, spin, front)
            else if (mode == "disc") DiscView(url, discTexture, game.title, spin, front.size(122.dp).shadow(8.dp, androidx.compose.foundation.shape.CircleShape, clip = false))
            else if (mode == "cart") CartridgeView(game.system, game.title, url, texture, (cartSpec(game.system).width * 0.52f).dp, tiltY.value, near, front, onCoverError)
        }
        if (!cased && mode == "scan" && scanFile != null) ScanView(scanFile, media == "disc" || ov?.disc == true, 240.dp, spin, Modifier.align(Alignment.Center))
        if (mode == "overlay" && ov != null && overlayFile != null) OverlayView(
            ov, overlayFile, url, game.title, if (ov.disc) 240.dp else (if (ov.ratio > 1f) 170.dp else 220.dp), spin, tiltY.value, near, Modifier.align(Alignment.Center), onCoverError,
        )
        if (!cased && mode == "disc") DiscView(
            url, discTexture, game.title, spin,
            Modifier.size(h - 20.dp).align(Alignment.Center).shadow((3f + 17f * near).dp, androidx.compose.foundation.shape.CircleShape, clip = false),
        )
        if (!cased && mode == "cart") CartridgeView(
            game.system, game.title, url, texture, cartSpec(game.system).width.dp, tiltY.value, near,
            Modifier.align(Alignment.Center), onCoverError,
        )
        if (mode == "box") Box(
            Modifier.width(w).height(h).align(Alignment.Center)
                .shadow((3f + 17f * near).dp, RoundedCornerShape(6.dp), clip = false)
                .clip(RoundedCornerShape(6.dp))
                .background(Brush.horizontalGradient(listOf(Color(0xFF14171C), Color(0xFF242932)))),
        ) {
            if (true) {
                Box(Modifier.fillMaxSize()) {
                    Text(game.title, Modifier.align(Alignment.Center).padding(12.dp), color = Color.White, textAlign = TextAlign.Center, fontSize = 14.sp, maxLines = 5)
                    url?.let { AsyncImage(it, game.title, Modifier.fillMaxSize().padding(start = 12.dp), contentScale = if (game.system == RomSystems.PORTS) ContentScale.Fit else ContentScale.Crop, onError = { e -> onCoverError(e.result.throwable.toString()) }) }
                    Box(Modifier.width(12.dp).fillMaxSize().background(Color(0xCC000000)))   // tranche du boîtier
                }
            }
            // Reflet vitré : bande diagonale nette qui glisse avec l'inclinaison.
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(0.30f to Color.Transparent, 0.42f to Color.White.copy(alpha = 0.16f), 0.48f to Color.White.copy(alpha = 0.05f), 0.52f to Color.Transparent, start = Offset(-tiltY.value * 14f, 0f), end = Offset(300f - tiltY.value * 14f, 400f))))
            // Reflet lumineux qui bouge avec l'inclinaison.
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.18f + abs(tiltY.value) / 120f), Color.Transparent, Color.White.copy(alpha = 0.06f)), start = Offset(tiltY.value * 6f, 0f), end = Offset(300f + tiltY.value * 6f, 600f))))
        }
    }
}


private enum class Body { HANDHELD, TABLET, CART_BOX, DISC_BOX, PAD }

private fun bodyOf(system: String) = when (system) {
    "gb", "gbc", "gba", "gamegear", "nds", "n3ds", "psp", "psvita" -> Body.HANDHELD
    "switch", "wiiu" -> Body.TABLET
    "nes", "snes", "n64", "megadrive", "mastersystem", "pcengine", "arcade" -> Body.CART_BOX
    "psx", "ps2", "ps3", "gc", "wii", "saturn", "dreamcast", "segacd", "xbox", "xbox360" -> Body.DISC_BOX
    else -> Body.PAD
}

/** Silhouette dessinée de la console (portable, tablette, console à cartouche, à disque, manette), aux couleurs de la console. */
@Composable
internal fun ConsoleArt(system: String, modifier: Modifier = Modifier) {
    val c = tint(system)
    Canvas(modifier) {
        val w = size.width; val h = size.height
        val dark = Color(0xFF15181D); val mid = Color(0xFF2B3038); val light = Color(0xFFE8EAED)
        when (bodyOf(system)) {
            Body.HANDHELD -> {
                val bw = w * 0.52f; val bh = h * 0.96f; val x0 = (w - bw) / 2f; val y0 = (h - bh) / 2f
                drawRoundRect(c, Offset(x0, y0), Size(bw, bh), CornerRadius(bw * 0.12f))
                drawRoundRect(dark, Offset(x0 + bw * 0.1f, y0 + bh * 0.07f), Size(bw * 0.8f, bh * 0.45f), CornerRadius(bw * 0.05f))
                drawRoundRect(light.copy(alpha = 0.25f), Offset(x0 + bw * 0.16f, y0 + bh * 0.11f), Size(bw * 0.68f, bh * 0.37f), CornerRadius(bw * 0.03f))
                drawRect(dark, Offset(x0 + bw * 0.12f, y0 + bh * 0.68f), Size(bw * 0.26f, bw * 0.08f))
                drawRect(dark, Offset(x0 + bw * 0.21f, y0 + bh * 0.62f), Size(bw * 0.08f, bw * 0.2f))
                drawCircle(dark, bw * 0.065f, Offset(x0 + bw * 0.68f, y0 + bh * 0.72f))
                drawCircle(dark, bw * 0.065f, Offset(x0 + bw * 0.82f, y0 + bh * 0.65f))
            }
            Body.TABLET -> {
                val bw = w * 0.9f; val bh = h * 0.62f; val x0 = (w - bw) / 2f; val y0 = (h - bh) / 2f
                drawRoundRect(Color(0xFF0E5FB5), Offset(x0, y0), Size(bw * 0.14f, bh), CornerRadius(bh * 0.14f))
                drawRoundRect(Color(0xFFD7263D), Offset(x0 + bw * 0.86f, y0), Size(bw * 0.14f, bh), CornerRadius(bh * 0.14f))
                drawRoundRect(dark, Offset(x0 + bw * 0.13f, y0), Size(bw * 0.74f, bh), CornerRadius(bh * 0.06f))
                drawRoundRect(light.copy(alpha = 0.22f), Offset(x0 + bw * 0.16f, y0 + bh * 0.07f), Size(bw * 0.68f, bh * 0.86f), CornerRadius(bh * 0.04f))
                drawCircle(dark, bh * 0.09f, Offset(x0 + bw * 0.07f, y0 + bh * 0.3f)); drawCircle(dark, bh * 0.09f, Offset(x0 + bw * 0.93f, y0 + bh * 0.62f))
            }
            Body.CART_BOX -> {
                val bw = w * 0.92f; val bh = h * 0.5f; val x0 = (w - bw) / 2f; val y0 = h * 0.4f
                drawRoundRect(mid, Offset(x0, y0), Size(bw, bh), CornerRadius(bh * 0.12f))
                drawRoundRect(c, Offset(x0, y0), Size(bw, bh * 0.22f), CornerRadius(bh * 0.1f))
                drawRoundRect(dark, Offset(x0 + bw * 0.22f, y0 - h * 0.08f), Size(bw * 0.56f, h * 0.14f), CornerRadius(6f))
                drawRect(Color.Black, Offset(x0 + bw * 0.27f, y0 - h * 0.02f), Size(bw * 0.46f, h * 0.05f))
                drawCircle(dark, bh * 0.08f, Offset(x0 + bw * 0.12f, y0 + bh * 0.62f)); drawRect(dark, Offset(x0 + bw * 0.62f, y0 + bh * 0.52f), Size(bw * 0.26f, bh * 0.14f))
            }
            Body.DISC_BOX -> {
                val bw = w * 0.92f; val bh = h * 0.5f; val x0 = (w - bw) / 2f; val y0 = h * 0.3f
                drawRoundRect(mid, Offset(x0, y0), Size(bw, bh), CornerRadius(bh * 0.16f))
                drawRoundRect(c, Offset(x0, y0), Size(bw * 0.04f, bh), CornerRadius(8f))
                drawRect(dark, Offset(x0 + bw * 0.12f, y0 + bh * 0.3f), Size(bw * 0.76f, bh * 0.1f))
                drawCircle(light.copy(alpha = 0.8f), bh * 0.07f, Offset(x0 + bw * 0.86f, y0 + bh * 0.75f))
                drawCircle(dark, bh * 0.05f, Offset(x0 + bw * 0.74f, y0 + bh * 0.75f))
            }
            Body.PAD -> {
                val bw = w * 0.82f; val bh = h * 0.56f; val x0 = (w - bw) / 2f; val y0 = (h - bh) / 2f
                drawRoundRect(mid, Offset(x0, y0), Size(bw, bh), CornerRadius(bh * 0.45f))
                drawCircle(dark, bh * 0.17f, Offset(x0 + bw * 0.28f, y0 + bh * 0.42f)); drawCircle(dark, bh * 0.17f, Offset(x0 + bw * 0.62f, y0 + bh * 0.65f))
                drawCircle(c, bh * 0.07f, Offset(x0 + bw * 0.78f, y0 + bh * 0.3f)); drawCircle(c, bh * 0.07f, Offset(x0 + bw * 0.88f, y0 + bh * 0.42f))
            }
        }
    }
}

/**
 * Animation d'insertion. La console reste en bas ; au-dessus, un gros plan rond montre son mécanisme, pour qu'on voie vraiment le jeu entrer :
 * - console à couvercle (GameCube, PlayStation, Saturn, Dreamcast…) : le couvercle se lève, le disque se pose sur l'axe, le couvercle se referme ;
 * - autre console à disque : le tiroir sort, le disque se pose dessus, le tiroir rentre ;
 * - cartouche : le volet de la fente s'ouvre, la cartouche descend et s'enfonce d'un coup sec.
 * Le gros plan rentre ensuite dans la console, qui s'allume, puis l'écran passe au noir et le jeu se lance.
 */
@Composable
private fun InsertAnimation(
    game: Game, media: String, url: String?, scanFile: String?, consolePhoto: String?, slow: Int = 1, views: Map<String, String>? = null,
    /** Écran-titre du jeu : ce que l'écran de la console affiche au démarrage (à défaut, la jaquette). */
    screen: String? = null,
    /** Prévenu au départ, avec la durée totale de l'animation (pour les captures de l'auto-test). */
    onStart: (Long) -> Unit = {},
    onDone: () -> Unit,
) {
    val p = remember { Animatable(0f) }
    val isDisc = media == "disc"
    val topLoad = isDisc && game.system in setOf("gc", "psx", "saturn", "dreamcast", "pcengine", "segacd")
    val color = Skin.accent
    // Photo de la console et emplacement connu du couvercle ou de la fente : c'est la vraie console qui s'ouvre. Sinon, gros plan dessiné.
    val frame = remember(consolePhoto) { consolePhoto?.let { photoFrame(it) } }
    val zone = photoZone(game.system)?.takeIf { z -> if (z.kind == ZoneKind.LID) isDisc else media == "cart" }
    // Vues détourées fournies pour cette console (face, dos, tranche ou fermée, ouverte) : elles passent avant la photo unique.
    val slot = slotSpec(game.system)
    val mode = viewMode(game.system, views)?.takeIf {
        when (it) {
            "couvercle", "tiroir" -> isDisc
            "fente" -> slot != null && (slot.coin || slot.disc || media == "cart")
            // Un jeu Switch compilé en natif est rangé dans un boîtier sur l'étagère, mais c'est bien une carte qu'on glisse dans la console.
            else -> media == "cart" || (game.system == "switch" && media == "box")
        }
    }
    val asCart = media == "cart" || mode == "portable"
    // Sur une vue dont la fente avale un disque (Wii U…), c'est un disque qui entre, même si le jeu est rangé dans un boîtier.
    val asDisc = isDisc || (mode == "fente" && slot?.disc == true)
    val real = mode == null && consolePhoto != null && frame != null && zone != null
    val flips = mode == "portable" || (real && zone?.kind == ZoneKind.FLIP)
    val screened = mode == "portable" || (mode == "fente" && slot?.screen != null) || (real && zone?.screen != null)
    val length = (if (flips) 4600 else if (asDisc) 3900 else 2900) + (if (screened) 900 else 0)
    LaunchedEffect(Unit) { onStart(length.toLong() * slow); kotlinx.coroutines.withContext(FixedMotion) { p.animateTo(1f, tween(length * slow, easing = LinearEasing)) }; onDone() }
    fun seg(a: Float, b: Float): Float = ((p.value - a) / (b - a)).coerceIn(0f, 1f)
    fun ease(x: Float): Float = x * x * (3f - 2f * x)
    BoxWithConstraints(
        Modifier.fillMaxSize().themeBackdrop(strength = 0.8f).pointerInput(Unit) { detectDragGestures { c, _ -> c.consume() } }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        // La scène est dessinée en 340 × 600 et réduite si l'écran est plus petit (console portable en paysage).
        val fit = minOf(1f, maxHeight / 600.dp, maxWidth / 340.dp)
        val pop = ease(seg(0f, 0.10f))          // le gros plan apparaît
        val open = ease(seg(0.10f, 0.26f))      // couvercle, tiroir ou volet qui s'ouvre
        val drop = ease(seg(0.26f, 0.56f))      // le jeu descend
        val click = seg(0.56f, 0.64f)           // il se cale
        val close = ease(seg(0.64f, 0.80f))     // ça se referme
        val merge = ease(seg(0.82f, 0.92f))     // le gros plan rentre dans la console
        val boot = seg(0.80f, 0.93f)            // l'écran de la console s'allume (consoles dont l'écran est repéré sur la photo)
        val fade = seg(0.92f, 1f)               // passage au noir
        val lit = kotlin.math.sin(seg(0.80f, 0.97f) * Math.PI).toFloat()
        val turn = if (asDisc) click * 60f + close * 500f + merge * 400f else 0f
        // Le vrai support scanné s'il existe (le même que sur l'étagère), sinon le dessin.
        // Carte PC Engine sur la photo ou dans le gros plan dessiné : elle entre par le haut de son étiquette (dans une vue, c'est SlotInsert qui la tourne).
        val topFirst = game.system == "pcengine" && asCart && mode == null
        val support: @Composable (Dp, Modifier) -> Unit = { w, given ->
            val m = if (topFirst) given.graphicsLayer { rotationZ = 180f } else given
            // Disque : dans son carré, il tourne. Cartouche : cadrée au plus juste, pour avoir exactement la largeur de la fente.
            if (scanFile != null && asDisc) ScanView(scanFile, true, w, { turn }, m)
            else if (scanFile != null && asCart) TightScan(scanFile, w, m)
            else if (scanFile != null) ScanView(scanFile, false, w, NoSpin, m)
            else if (asDisc) DiscView(url, null, game.title, { turn }, m.size(w))
            else if (asCart) CartridgeView(game.system, game.title, url, null, w, 0f, 0.5f, m)
            else Box(m.width(w * 0.8f).height(w).clip(RoundedCornerShape(8.dp)).background(Color(0xFF3A414B))) {
                Text(game.title, Modifier.align(Alignment.Center).padding(8.dp), color = Color.White, textAlign = TextAlign.Center, fontSize = 12.sp, maxLines = 4)
                url?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = if (game.system == RomSystems.PORTS) ContentScale.Fit else ContentScale.Crop) }
            }
        }
        Box(Modifier.requiredSize(340.dp, 600.dp).graphicsLayer { scaleX = fit; scaleY = fit }) {
            // Lueur autour de la console quand elle démarre.
            Box(Modifier.align(Alignment.BottomCenter).size(380.dp).offset(y = 50.dp).graphicsLayer { alpha = lit * 0.6f }.background(Brush.radialGradient(listOf(color, Color.Transparent))))
            val shake = if (p.value in 0.56f..0.66f) kotlin.math.sin(click * Math.PI * 3).toFloat() * 3f else 0f
            val stage = Modifier.align(Alignment.Center).offset(y = 20.dp).size(336.dp, 470.dp).graphicsLayer { translationY = shake * density }
            if (mode == "portable") HandheldInsert(views!!, handheldSpec(game.system)!!, open, drop, click, close, boot, fade, game.title, screen ?: url, stage, support)
            if (mode == "couvercle") LidInsert(views!!, lidSpec(game.system)!!, open, drop, click, close, fade, stage, support)
            if (mode == "tiroir") TrayInsert(views!!, traySpec(game.system)!!, open, drop, click, close, fade, stage, support)
            if (mode == "fente") SlotInsert(views!!, slot!!, open, drop, click, close, boot, fade, game.title, screen ?: url, stage, support)
            if (real) PhotoInsert(
                consolePhoto!!, frame!!, zone!!, open, drop, click, close, boot, fade, game.title, screen ?: url,
                Modifier.align(Alignment.Center).offset(y = 30.dp).size(336.dp, 380.dp).graphicsLayer { translationY = shake * density; val sc = 1f + 0.03f * lit; scaleX = sc; scaleY = sc },
                support,
            )
            val consoleBox = Modifier.align(Alignment.BottomCenter).padding(bottom = 34.dp).width(300.dp).height(232.dp).graphicsLayer { translationY = shake * density; val sc = 1f + 0.03f * lit; scaleX = sc; scaleY = sc }
            if (!real && mode == null) { if (consolePhoto != null) AsyncImage(java.io.File(consolePhoto), null, consoleBox, contentScale = ContentScale.Fit) else ConsoleArt(game.system, consoleBox) }
            // Gros plan rond sur le mécanisme.
            if (!real && mode == null) Box(
                Modifier.align(Alignment.TopCenter).padding(top = 18.dp).size(290.dp)
                    .graphicsLayer { val sc = pop * (1f - 0.75f * merge); scaleX = sc; scaleY = sc; translationY = merge * 300f * density; alpha = 1f - merge }
                    .clip(CircleShape).background(Brush.radialGradient(listOf(Color(0xFF303644), Color(0xFF0D0F13)))).border(2.dp, color.copy(alpha = 0.85f), CircleShape),
            ) {
                when {
                    topLoad -> LidScene(color, open, drop, click, close, support)
                    isDisc -> TrayScene(color, open, drop, click, close, lit, support)
                    else -> SlotScene(color, open, drop, click, lit, support)
                }
            }
            Text(
                when { p.value < 0.26f -> if (flips) "On retourne la console…" else if (mode == "fente" && views?.containsKey("vue") == true) "Insertion…" else "Ouverture…"; p.value < 0.80f -> "Insertion…"; else -> "Démarrage…" },
                Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp), color = Color.White.copy(alpha = 0.8f * (1f - fade)), fontSize = 15.sp,
            )
        }
        if (fade > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = fade)))
    }
}

/** Gros plan d'une console à couvercle, vue de trois quarts : le couvercle se lève vers l'arrière, le disque se pose à plat sur l'axe, le couvercle retombe. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.LidScene(color: Color, open: Float, drop: Float, click: Float, close: Float, support: @Composable (Dp, Modifier) -> Unit) {
    val up = open * (1f - close)          // 0 : couvercle fermé, 1 : levé
    fun androidx.compose.ui.graphics.drawscope.DrawScope.lid() {
        val d = density
        val cx = size.width / 2f
        val cy = (176f - up * 78f) * d
        val rx = 112f * d
        val ry = (50f * (1f - 0.8f * up) + 4f) * d
        drawOval(Brush.verticalGradient(listOf(lerp(color, Color.White, 0.35f), lerp(color, Color.Black, 0.25f)), startY = cy - ry, endY = cy + ry), Offset(cx - rx, cy - ry), androidx.compose.ui.geometry.Size(rx * 2, ry * 2))
        drawOval(Color.White.copy(alpha = 0.18f), Offset(cx - rx * 0.6f, cy - ry * 0.7f), androidx.compose.ui.geometry.Size(rx * 1.2f, ry * 0.5f))
    }
    Canvas(Modifier.fillMaxSize()) {
        val d = density
        val cx = size.width / 2f
        // Dessus de la console, puis la cuve du lecteur avec son axe.
        drawOval(lerp(color, Color.Black, 0.45f), Offset(cx - 170f * d, 96f * d), androidx.compose.ui.geometry.Size(340f * d, 190f * d))
        drawOval(Color(0xFF07080A), Offset(cx - 108f * d, 128f * d), androidx.compose.ui.geometry.Size(216f * d, 96f * d))
        drawOval(Color(0xFF1B1E24), Offset(cx - 96f * d, 136f * d), androidx.compose.ui.geometry.Size(192f * d, 80f * d))
        drawOval(Color(0xFF8E95A3), Offset(cx - 15f * d, 169f * d), androidx.compose.ui.geometry.Size(30f * d, 13f * d))
        if (close < 0.5f) lid()            // couvercle levé : il est derrière le disque
    }
    // Le disque arrive d'en haut, déjà couché, et se pose sur l'axe avec un petit tassement.
    val settle = kotlin.math.sin(click * Math.PI).toFloat() * 3f
    support(150.dp, Modifier.align(Alignment.TopCenter).graphicsLayer {
        cameraDistance = 16f * density
        rotationX = 64f
        translationY = (-250f * (1f - drop) + 100f + settle) * density
    })
    Canvas(Modifier.fillMaxSize()) { if (close >= 0.5f) lid() }   // couvercle qui retombe : il passe devant le disque et le recouvre
}

/** Gros plan d'une console à tiroir : le tiroir sort de la façade, le disque se pose dessus, le tiroir rentre. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.TrayScene(color: Color, open: Float, drop: Float, click: Float, close: Float, lit: Float, support: @Composable (Dp, Modifier) -> Unit) {
    val out = open * (1f - close)         // 0 : tiroir rentré, 1 : sorti
    val settle = kotlin.math.sin(click * Math.PI).toFloat() * 3f
    val landed = drop >= 1f
    val disc: @Composable () -> Unit = {
        support(146.dp, Modifier.align(Alignment.TopCenter).graphicsLayer {
            cameraDistance = 16f * density
            rotationX = 64f
            // Avant de se poser il tombe d'en haut ; une fois posé il suit le tiroir.
            translationY = (if (landed) 62f + out * 84f + settle else -250f * (1f - drop) + (62f + 84f) * drop) * density
        })
    }
    Canvas(Modifier.fillMaxSize()) {
        val d = density
        val cx = size.width / 2f
        val y = (118f + out * 84f) * d
        drawRoundRect(Color(0xFF14161A), Offset(cx - 96f * d, y), androidx.compose.ui.geometry.Size(192f * d, 92f * d), androidx.compose.ui.geometry.CornerRadius(10f * d))
        drawOval(Color(0xFF24272E), Offset(cx - 80f * d, y + 12f * d), androidx.compose.ui.geometry.Size(160f * d, 68f * d))
    }
    if (landed) disc()
    Canvas(Modifier.fillMaxSize()) {
        val d = density
        val cx = size.width / 2f
        // Façade de la console : elle cache le tiroir quand il est rentré.
        drawRoundRect(Brush.verticalGradient(listOf(lerp(color, Color.White, 0.2f), lerp(color, Color.Black, 0.35f))), Offset(cx - 150f * d, 70f * d), androidx.compose.ui.geometry.Size(300f * d, 78f * d), androidx.compose.ui.geometry.CornerRadius(12f * d))
        drawRoundRect(Color(0xFF07080A), Offset(cx - 100f * d, 132f * d), androidx.compose.ui.geometry.Size(200f * d, 10f * d), androidx.compose.ui.geometry.CornerRadius(4f * d))
        drawCircle(lerp(Color(0xFF3A3F49), Color(0xFF6CFF8E), lit), 5f * d, Offset(cx + 122f * d, 98f * d))
    }
    if (!landed) disc()
}

/** Gros plan d'une fente à cartouche, vue de face : le volet s'écarte, la cartouche descend, puis s'enfonce d'un coup sec. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.SlotScene(color: Color, open: Float, drop: Float, click: Float, lit: Float, support: @Composable (Dp, Modifier) -> Unit) {
    Canvas(Modifier.fillMaxSize()) {
        val d = density
        val cx = size.width / 2f
        // Fond de la fente (derrière la cartouche) : il s'élargit quand le volet s'ouvre.
        val w = (40f + 150f * open) * d
        drawRoundRect(Color(0xFF050607), Offset(cx - w / 2f, 176f * d), androidx.compose.ui.geometry.Size(w, 30f * d), androidx.compose.ui.geometry.CornerRadius(6f * d))
    }
    // Descente jusqu'au bord de la fente, puis enfoncement rapide avec un petit rebond.
    val push = (click * 2.2f).coerceAtMost(1f)
    val bounce = if (click > 0.45f) kotlin.math.sin((click - 0.45f) / 0.55f * Math.PI).toFloat() * -4f else 0f
    support(150.dp, Modifier.align(Alignment.TopCenter).graphicsLayer { translationY = (-240f * (1f - drop) + 34f + push * 52f + bounce) * density })
    Canvas(Modifier.fillMaxSize()) {
        val d = density
        val cx = size.width / 2f
        // Dessus de la console, devant la cartouche : il en cache le bas une fois enfoncée.
        drawRoundRect(Brush.verticalGradient(listOf(lerp(color, Color.White, 0.22f), lerp(color, Color.Black, 0.4f)), startY = 190f * d, endY = 300f * d), Offset(cx - 160f * d, 190f * d), androidx.compose.ui.geometry.Size(320f * d, 130f * d), androidx.compose.ui.geometry.CornerRadius(16f * d))
        drawRoundRect(Color.White.copy(alpha = 0.25f + 0.5f * kotlin.math.sin(click * Math.PI).toFloat()), Offset(cx - 96f * d, 190f * d), androidx.compose.ui.geometry.Size(192f * d, 3f * d), androidx.compose.ui.geometry.CornerRadius(2f * d))
        drawCircle(lerp(Color(0xFF3A3F49), Color(0xFFFF5A5A), lit), 5f * d, Offset(cx + 118f * d, 226f * d))
    }
}


/** Couleur du plastique de la cartouche, selon la console. */
internal fun plastic(system: String): Color = when (system) {
    "gb" -> Color(0xFFA9A9A1); "gbc" -> Color(0xFF7E57C2); "gba" -> Color(0xFF6C63B8); "nes" -> Color(0xFF9A9A9A); "snes" -> Color(0xFFB0B0B0)
    "n64" -> Color(0xFF6B6B6B); "nds", "n3ds" -> Color(0xFF34363B); "switch" -> Color(0xFF3F4046); "megadrive", "mastersystem", "gamegear" -> Color(0xFF26282C)
    "pcengine" -> Color(0xFFD7D2C4); "arcade" -> Color(0xFF8D6E3F); else -> Color(0xFF8E9AA6)
}

/** Disque : reflet holographique (arc-en-ciel qui glisse), trou central réellement transparent, anneau translucide autour. À dessiner sur un calque « Offscreen ». */
private fun DrawScope.drawDisc(spin: Float) {
    val r = size.minDimension / 2f; val c = Offset(size.width / 2f, size.height / 2f)
    drawCircle(Brush.sweepGradient(listOf(Color(0xFFE6E8EB), Color(0xFF9AA3AD), Color(0xFFF7F8FA), Color(0xFF7E8A97), Color(0xFFE6E8EB))), r, c)
    rotate(-spin * 1.7f, c) {
        drawCircle(Brush.sweepGradient(listOf(Color(0x55FF4D9D), Color(0x5544D7FF), Color(0x55B6FF4D), Color(0x55FFD34D), Color(0x55B04DFF), Color(0x55FF4D9D)), c), r, c)
    }
    drawCircle(Color.White.copy(alpha = 0.35f), r * 0.34f, c, style = androidx.compose.ui.graphics.drawscope.Stroke(r * 0.1f))
    drawCircle(Color.White.copy(alpha = 0.5f), r, c, style = androidx.compose.ui.graphics.drawscope.Stroke(2f))
    drawCircle(Color.Black, r * 0.17f, c, blendMode = BlendMode.Clear)
}

@Volatile private var loader: coil.ImageLoader? = null

/** Un seul chargeur d'images pour toute l'appli : une image déjà lue l'est une fois pour tous les écrans (avant, chaque case avait le sien). */
internal fun sharedLoader(ctx: android.content.Context): coil.ImageLoader = loader ?: synchronized(FixedMotion) {
    loader ?: coil.ImageLoader.Builder(ctx.applicationContext).components { add(coil.decode.SvgDecoder.Factory()); add(coil.decode.ImageDecoderDecoder.Factory()) }.build().also { loader = it }
}

/** Chargeur d'images qui sait lire les .svg (assets perso). */
@Composable
internal fun svgLoader(): coil.ImageLoader = sharedLoader(LocalContext.current)


/** Disque rond : la jaquette découpée en cercle sur un disque (reflet holographique, trou central transparent). Tourne quand il est sélectionné. */
@Composable
private fun DiscView(url: String?, texture: String?, title: String, spin: () -> Float, modifier: Modifier) {
    Box(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen; rotationZ = spin() }.clip(androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
        if (texture != null) AsyncImage(java.io.File(texture), null, modifier = Modifier.fillMaxSize(), imageLoader = svgLoader(), contentScale = ContentScale.Fit)
        else Canvas(Modifier.fillMaxSize()) { drawDisc(0f) }
        Box(Modifier.fillMaxSize(0.9f).clip(androidx.compose.foundation.shape.CircleShape).background(Color(0xFF1B1E24)), contentAlignment = Alignment.Center) {
            Text(title, color = Color.White, textAlign = TextAlign.Center, fontSize = 11.sp, maxLines = 4, modifier = Modifier.padding(20.dp))
            url?.let { AsyncImage(it, title, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        // Reflet holographique et anneaux par-dessus la jaquette, puis trou central réellement transparent.
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f; val c = Offset(size.width / 2f, size.height / 2f)
            // Le calque tourne avec le disque : on annule cette rotation pour que les reflets restent immobiles.
            rotate(-spin(), c) {
                drawCircle(Brush.sweepGradient(listOf(Color(0x22FF4D9D), Color(0x2244D7FF), Color(0x22B6FF4D), Color(0x22FFD34D), Color(0x22B04DFF), Color(0x22FF4D9D)), c), r * 0.9f, c)
                discSheen()
            }
            drawCircle(Color.White.copy(alpha = 0.55f), r * 0.2f, c, style = androidx.compose.ui.graphics.drawscope.Stroke(r * 0.12f))
            drawCircle(Color.White.copy(alpha = 0.6f), r * 0.9f, c, style = androidx.compose.ui.graphics.drawscope.Stroke(2f))
            drawCircle(Color.Black, r * 0.1f, c, blendMode = BlendMode.Clear)
        }
    }
}


/** Premier lancement de la bibliothèque : nombre de jeux par console, puis choix des images (télécharger, mon dossier, passer). Gros texte plein écran. */
@Composable
private fun WelcomeOverlay(ui: AppUi, vm: AppViewModel, bySystem: Map<String, List<Game>>, step: Int, setStep: (Int) -> Unit) {
    Box(Modifier.fillMaxSize().background(Color(0xF5000000)).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}, contentAlignment = Alignment.Center) {
        Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (ui.ssBusy || step == 1) {
                Text(if (ui.ssBusy) "Téléchargement des images" else "Images téléchargées", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
                Text(ui.ssMsg ?: "…", color = Color.White, fontSize = 20.sp, textAlign = TextAlign.Center)
                if (!ui.ssBusy) FilledAction({ vm.images.finishWelcome() }) { Text("C'est parti") }
                else TextButton({ vm.images.stopDownload() }) { Text("Arrêter (la suite se reprend dans Réglages)", color = Color.White, fontSize = 15.sp) }
                Text(if (ui.ssBusy) "Manette : B pour arrêter" else "Manette : A pour continuer", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
                return@Column
            }
            Text("${ui.library.size} jeux trouvés", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black)
            Text(bySystem.entries.filter { it.key != SYS_FAVORITES && it.key != SYS_RECENTS }.sortedByDescending { it.value.size }.joinToString("  ·  ") { "${RomSystems.label(it.key)} ${it.value.size}" },
                color = Color.White.copy(alpha = 0.85f), fontSize = 16.sp, textAlign = TextAlign.Center)
            Text("Images des vrais disques, cartouches et consoles :", color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp))
            val ready = vm.images.ssDevId.isNotBlank() && vm.images.ssDevPass.isNotBlank()
            FilledAction({ setStep(1); vm.images.downloadSupports() }, enabled = ready) { Text("Télécharger les images") }
            if (!ready) Text("Il faut d'abord tes identifiants ScreenScraper (Réglages > Images, vidéos et musique).", color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp, textAlign = TextAlign.Center)
            PlainAction({ vm.images.refreshSupports(); vm.images.finishWelcome() }) { Text("Utiliser mon dossier d'images") }
            Text("(OdinSetup/Supports ou ES-DE/downloaded_media)", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
            TextButton({ vm.images.finishWelcome() }) { Text("Passer", color = Color.White, fontSize = 16.sp) }
            Text("Manette : " + (if (ready) "X télécharger · " else "") + "A mon dossier d'images · B passer", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
        }
    }
}
