package app.odinsetup.app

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
internal fun sysLabel(key: String?): String = when (key) { SYS_FAVORITES -> "Favoris"; SYS_RECENTS -> "Récents"; else -> RomSystems.label(key) }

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
    LaunchedEffect(Unit) { vm.refreshManualSteps(); vm.refreshImagesCache() }
    // Lecture de la bibliothèque à l'ouverture, et à chaque retour dans l'appli tant qu'elle n'a pas abouti (Shizuku démarré entre-temps).
    LaunchedEffect(resumed) { if (resumed && !ui.libraryScanned) vm.scanLibrary() }
    // Gardée même si Android recrée l'écran (rotation, retour depuis l'accueil, manette branchée) : on retrouve la console où l'on était.
    var system by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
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
    LaunchedEffect(ui.openSystem, systems) { ui.openSystem?.let { s -> if (s in bySystem) { system = s; selectedGame = null; vm.consoleOpened() } } }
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
                    Key.ButtonB, Key.Escape -> if (ui.ssBusy) vm.stopDownload() else vm.finishWelcome()
                    Key.ButtonA, Key.Enter, Key.DirectionCenter -> if (!ui.ssBusy) { if (welcomeStep == 0) vm.refreshSupports(); vm.finishWelcome() }
                    Key.ButtonX -> if (!ui.ssBusy && welcomeStep == 0 && vm.ssDevId.isNotBlank() && vm.ssDevPass.isNotBlank()) { welcomeStep = 1; vm.downloadSupports() }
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
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (system != null) TextButton({ system = null }) { Text("◀ Consoles", color = Color.White) }
                Text(if (system == null) "Ma Bibliothèque" else sysLabel(system), Modifier.weight(1f), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                TextButton({ vm.scanLibrary() }, enabled = !ui.libraryBusy && !ui.coversBusy) { Text(if (ui.libraryBusy) "…" else "Actualiser", color = Color.White) }
                TextButton(onList) { Text("Liste", color = Color.White) }
            }
            // Le mode console occupe tout l'écran : au niveau du ruban, ces pastilles mènent au reste de l'appli sans manette.
            if (system == null && !welcoming && ui.demo == null) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Accueil", false, false) { onGoto(0, 0) }
                Pill("Collections", false, false) { onGoto(1, 1) }
                Pill("Recherche", false, false) { onGoto(1, 2) }
            }
            if (ui.coversBusy) Text(ui.identifyPercent?.let { "Reconnaissance des jeux par leur contenu… $it %" } ?: "Recherche des jaquettes…",
                Modifier.fillMaxWidth().padding(horizontal = 16.dp), color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, textAlign = TextAlign.Center)
            ui.libraryMsg?.takeIf { ui.library.isNotEmpty() }?.let {
                Text(it, Modifier.fillMaxWidth().padding(horizontal = 16.dp), color = Color(0xFFFFCC80), fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            if (ui.library.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(ui.libraryMsg ?: if (ui.libraryBusy) "Recherche des jeux…" else "Aucun jeu trouvé.", color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(32.dp))
                }
            } else Crossfade(system, Modifier.fillMaxSize(), animationSpec = tween(300), label = "vue") { sys ->
                if (sys == null) ConsoleRibbon(
                    systems, bySystem, ui.consolePhotos + ui.customAssets,
                    portIcons = remember(ui.portIcons) { ui.portIcons.values.take(4) },
                ) { vm.noteFrontEnd("ouvre la console $it"); system = it; selectedGame = null }
                else Column(Modifier.fillMaxSize()) {
                    SystemPills(systems, sys) { system = it; selectedGame = null }
                    // Les récents restent dans l'ordre du plus récent au plus ancien ; partout ailleurs, ordre alphabétique.
                    val games = bySystem[sys].orEmpty().let { list -> if (sys == SYS_RECENTS) list else list.sortedBy { it.title.lowercase() } }
                    Shelf(sys, games, ui, vm, selectedGame, onRename = { vm.planRename(); onList() }, onLaunch = { inserting = it }) { selectedGame = it }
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
                    slow = if (demoInsert) 3 else 1, views = remember(g.system) { scanConsoleViews()[g.system] }, screen = remember(g.path) { vm.titleShot(g) },
                    onStart = { ms -> if (demoInsert) vm.demoInsertStarted(ms) },
                ) {
                    if (demoInsert) { demoInsert = false; inserting = null } else { hush = true; vm.launchGame(g); inserting = null }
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
        views = remember(game.system) { scanConsoleViews()[game.system] }, screen = remember(game.path) { vm.titleShot(game) },
    ) { vm.launchGame(game); onDone() }
}

/** Fond : jaquettes qui flottent doucement derrière un voile ; sur l'étagère, capture du jeu choisi, floutée et en lent zoom. */
@Composable
private fun Backdrop(ui: AppUi, vm: AppViewModel, system: String?, game: Game?, bySystem: Map<String, List<Game>>, playVideo: Boolean = true) {
    val c1 by rememberClock(80000)
    val c2 by rememberClock(28000)
    val drift = 1f - abs(2f * c1 - 1f)
    val zoom = 1.08f + 0.14f * (1f - abs(2f * c2 - 1f))
    // Le fond du thème choisi, plus sombre vers le bas pour que les jeux ressortent.
    Box(Modifier.fillMaxSize().themeBackdrop())
    if (game != null) {
        val url = LibrarySystems.snapUrl(game, ui.covers[game.path]) ?: LibrarySystems.coverUrl(game, ui.covers[game.path])
        Crossfade(url, Modifier.fillMaxSize(), animationSpec = tween(700), label = "snap") { u ->
            if (u != null) AsyncImage(u, null, Modifier.fillMaxSize().blur(28.dp).graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = (drift - 0.5f) * 60f }.alpha(0.55f), contentScale = ContentScale.Crop)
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
                val phase = (i * 0.37f + drift) % 1f
                AsyncImage(
                    u, null,
                    Modifier.size(220.dp).graphicsLayer { translationX = (i * 190f + phase * 260f) % (maxWidth.toPx() + 200f) - 100f; translationY = (i % 3) * 260f + phase * 80f; rotationZ = (i - 3) * 6f + phase * 8f }
                        .blur(6.dp).alpha(0.32f),
                    contentScale = ContentScale.Crop,
                )
            }
        }
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x66000000), Color(0xCC000000)))))
}

/** Ruban horizontal des consoles : la tuile centrale grossit, les autres s'écartent en perspective. Manette : ◀ ▶ pour choisir, A pour ouvrir. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConsoleRibbon(systems: List<String>, bySystem: Map<String, List<Game>>, assets: Map<String, String>, portIcons: List<String>, onOpen: (String) -> Unit) {
    val state = rememberLazyListState()
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val centered by remember(state) { androidx.compose.runtime.derivedStateOf {
        val info = state.layoutInfo
        val mid = (info.viewportStartOffset + info.viewportEndOffset) / 2f
        info.visibleItemsInfo.minByOrNull { abs((it.offset + it.size / 2f) - mid) }?.index ?: 0
    } }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    BoxWithConstraints(Modifier.fillMaxSize().focusRequester(focus).focusable().onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (e.key) {
            Key.DirectionRight -> { scope.launch { state.animateScrollToItem((centered + 1).coerceAtMost(systems.lastIndex).coerceAtLeast(0)) }; true }
            Key.DirectionLeft -> { scope.launch { state.animateScrollToItem((centered - 1).coerceAtLeast(0)) }; true }
            Key.ButtonA, Key.Enter, Key.DirectionCenter -> { if (e.nativeKeyEvent.repeatCount == 0) systems.getOrNull(centered)?.let(onOpen); true }
            else -> false
        }
    }) {
        val half = with(density) { maxWidth.toPx() / 2f }
        val pad = (maxWidth - 190.dp) / 2
        LazyRow(
            state = state, modifier = Modifier.align(Alignment.Center), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = pad),
            horizontalArrangement = Arrangement.spacedBy(14.dp), flingBehavior = rememberSnapFlingBehavior(state),
        ) {
            itemsIndexed(systems, key = { _, s -> s }) { _, s ->
                val info = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == s }
                val dist = if (info == null) 1f else ((info.offset + info.size / 2f) - half) / half   // -1 .. 1 autour du centre
                val near = 1f - abs(dist).coerceIn(0f, 1f)
                Box(
                    Modifier.width(190.dp).height(240.dp)
                        .graphicsLayer { cameraDistance = 14f * density.density; rotationY = -dist * 38f; val sc = 0.72f + 0.38f * near; scaleX = sc; scaleY = sc; alpha = 0.45f + 0.55f * near }
                        .clip(RoundedCornerShape(22.dp))
                        .background(Brush.linearGradient(listOf(Skin.accent.copy(alpha = 0.85f).compositeOver(Skin.surface2), Skin.line, Skin.surface)))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onOpen(s) },
                    contentAlignment = Alignment.Center,
                ) {
                    // Reflet qui glisse avec la position de la tuile.
                    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.22f), Color.Transparent), start = Offset(dist * 300f, 0f), end = Offset(dist * 300f + 260f, 480f))))
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(12.dp)) {
                        val logo = assets[s]
                        val art = Modifier.width(150.dp).height(120.dp).graphicsLayer { translationY = -dist * 10f }
                        when {
                            logo != null -> AsyncImage(java.io.File(logo), sysLabel(s), modifier = art, imageLoader = svgLoader(), contentScale = ContentScale.Fit)
                            s == SYS_FAVORITES || s == SYS_RECENTS -> Box(art, contentAlignment = Alignment.Center) { Text(if (s == SYS_FAVORITES) "⭐" else "🕘", fontSize = 72.sp) }
                            // Ports & Natif : mosaïque des icônes des applis installées.
                            s == RomSystems.PORTS && portIcons.isNotEmpty() -> Box(art, contentAlignment = Alignment.Center) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    portIcons.chunked(2).forEach { row ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            row.forEach { icon -> AsyncImage(java.io.File(icon), null, Modifier.size(if (portIcons.size <= 2) 68.dp else 54.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Fit) }
                                        }
                                    }
                                }
                            }
                            else -> ConsoleArt(s, art)
                        }
                        Text(sysLabel(s), color = Color.White, fontWeight = FontWeight.Black, fontSize = 20.sp, textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.padding(top = 10.dp))
                        Text("${bySystem[s]?.size ?: 0} jeu(x)", color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
        Text("◀ ▶ pour choisir · toucher ou A pour ouvrir", Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
    }
}

/** Étagère : supports posés côte à côte, le support centré est mis en avant, incliné par le doigt, et s'« insère » en glissant vers le bas. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CarouselShelf(games: List<Game>, ui: AppUi, vm: AppViewModel, onRename: () -> Unit, onLaunch: (Game) -> Unit, onSelect: (Game?) -> Unit) {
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
        vm.loadSupports(games.subList(from, (centered + 4).coerceIn(from, games.size)))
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
            Key.ButtonA, Key.Enter, Key.DirectionCenter -> { if (e.nativeKeyEvent.repeatCount == 0) games.getOrNull(centered)?.let { vm.noteFrontEnd("lance ${it.system} · bouton A"); onLaunch(it) }; true }
            Key.ButtonY -> { if (e.nativeKeyEvent.repeatCount == 0) games.getOrNull(centered)?.let(vm::toggleFavorite); true }
            Key.ButtonX -> { if (e.nativeKeyEvent.repeatCount == 0) games.getOrNull(centered)?.let(vm::openFiche); true }
            else -> false
        }
    }) {
        // Écran large (console portable, téléphone couché) : les jeux à gauche, le titre et les actions à droite. Écran haut : l'un sous l'autre.
        val wide = maxWidth > maxHeight * 1.25f
        val strip: @Composable (Modifier) -> Unit = { m ->
            BoxWithConstraints(m) {
                // Les supports sont dessinés en 250 × 320 : on les réduit quand la hauteur manque, au lieu de les couper.
                val s = (maxHeight / 330.dp).coerceIn(0.45f, 1f)
                val half = with(density) { maxWidth.toPx() / 2f }
                val pad = ((maxWidth - 250.dp * s) / 2).coerceAtLeast(0.dp)
                LazyRow(
                    state = state, modifier = Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = pad),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, flingBehavior = rememberSnapFlingBehavior(state),
                ) {
                    itemsIndexed(games, key = { _, g -> g.path }) { index, g ->
                        val info = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
                        val dist = if (info == null) 1f else ((info.offset + info.size / 2f) - half) / half
                        Box(Modifier.size(250.dp * s, 320.dp * s), contentAlignment = Alignment.Center) {
                            Box(Modifier.requiredSize(250.dp, 320.dp).graphicsLayer { scaleX = s; scaleY = s }, contentAlignment = Alignment.Center) {
                                SupportFor(g, ui, vm, dist, selected = index == centered, onTap = {
                                    if (index == centered) { vm.noteFrontEnd("lance ${g.system} · toucher"); onLaunch(g) } else scope.launch { state.animateScrollToItem(index) }
                                }, onInsert = { vm.noteFrontEnd("lance ${g.system} · glissement (support ${LibrarySystems.media(g.system)})"); onLaunch(g) })
                            }
                        }
                    }
                }
            }
        }
        val details: @Composable () -> Unit = {
            val g = games.getOrNull(centered)
            Column(Modifier.padding(bottom = if (wide) 4.dp else 18.dp, start = 16.dp, end = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val fav = g != null && g.path in ui.favorites
                Text((if (fav) "★ " else "") + g?.title.orEmpty(), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 22.sp, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
                Text("${centered + 1} / ${games.size} · glisser vers le bas ou A pour insérer", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                if (g != null) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Pill(if (fav) "★ Favori" else "☆ Favori", fav, true) { vm.toggleFavorite(g) }
                    Pill("Fiche du jeu", false, false) { vm.openFiche(g) }
                }
                when (g?.let { ui.romChecks[it.path] }) {
                    is app.odinsetup.library.RomCheck.Broken -> Text("⚠️ ROM abîmée : voir « Analyser les ROMs » dans la liste", color = Color(0xFFFF8A80), fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                    is app.odinsetup.library.RomCheck.Unknown -> Text("❔ Non reconnue (traduction, hack ou fichier abîmé)", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                    else -> {}
                }
                when (val b = g?.let { ui.peanutsBadges[it.path] }) {
                    is app.odinsetup.library.PeanutsBadge.Native -> Text("🟢 Natif Peanuts · ${b.game.update.ifBlank { "version à vérifier" }}", color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                    is app.odinsetup.library.PeanutsBadge.NeedsUpdate -> Text("🟡 Natif Peanuts · MàJ ${b.game.update.ifBlank { "?" }} requise", color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                    app.odinsetup.library.PeanutsBadge.Emulator -> Text("🔵 Émulateur (Eden / Sudachi)", color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                    null -> {}
                }
                // Outils de la bibliothèque : rangés dans un seul bouton, au lieu de trois lignes sous chaque jeu.
                if (!ui.libraryBusy) {
                    var tools by remember { mutableStateOf(false) }
                    Box(Modifier.padding(top = 10.dp)) {
                        Pill("Outils", false, false) { tools = true }
                        androidx.compose.material3.DropdownMenu(tools, { tools = false }) {
                            if (ui.romChecks.isNotEmpty()) androidx.compose.material3.DropdownMenuItem({ Text("Analyser les ROMs") }, { tools = false; vm.openRomReport(true) })
                            if (ui.canRestoreRoms) androidx.compose.material3.DropdownMenuItem({ Text("Remettre les ROMs isolées") }, { tools = false; vm.restoreIsolated() })
                            if (ui.covers.isNotEmpty()) androidx.compose.material3.DropdownMenuItem({ Text("Renommer d'après les jaquettes") }, { tools = false; onRename() })
                            androidx.compose.material3.DropdownMenuItem({ Text("Fichiers compressés : zip, 7z, rar") }, { tools = false; vm.showArchives(true) })
                        }
                    }
                }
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

/** Étagère : choisit la vue (carrousel, grille ou liste) et ajoute la barre d'actions en bas. */
@Composable
private fun Shelf(system: String, games: List<Game>, ui: AppUi, vm: AppViewModel, selected: Game?, onRename: () -> Unit, onLaunch: (Game) -> Unit, onSelect: (Game?) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            when (ui.frontView) {
                "grid" -> { LaunchedEffect(system) { onSelect(null) }; GridShelf(games, ui, vm, onLaunch, onSelect) }
                "list" -> ListShelf(games, ui, vm, onLaunch, onSelect)
                else -> CarouselShelf(games, ui, vm, onRename, onLaunch, onSelect)
            }
        }
        ShelfBar(games, ui, vm, selected, onLaunch)
    }
}

/** Barre du bas : jeu au hasard, changement de vue et de style, rappel des boutons L2/R2. */
@Composable
private fun ShelfBar(games: List<Game>, ui: AppUi, vm: AppViewModel, selected: Game?, onLaunch: (Game) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            TextButton({ games.randomOrNull()?.let(onLaunch) }) { Text("🎲 Aléatoire", color = Color.White, fontSize = 13.sp) }
            TextButton({ vm.setFrontView(when (ui.frontView) { "carousel" -> "grid"; "grid" -> "list"; else -> "carousel" }) }) {
                Text("Vue : " + when (ui.frontView) { "grid" -> "Grille"; "list" -> "Liste"; else -> "Carrousel" }, color = Color.White, fontSize = 13.sp)
            }
            TextButton({ vm.setGlassStyle(!ui.glassStyle) }) { Text("Style : " + if (ui.glassStyle) "Verre" else "Supports", color = Color.White, fontSize = 13.sp) }
            if (selected != null && ui.frontView != "carousel") Pill("Fiche du jeu", false, false) { vm.openFiche(selected) }
        }
        Text("L2 / R2 : console voisine · X : fiche · Y ou appui long : favori · B : retour", color = Color.White.copy(alpha = 0.5f), fontSize = 11.sp)
    }
}

/** Arguments communs d'un support dessiné pour un jeu (textures perso, overlay, style). */
@Composable
private fun SupportFor(g: Game, ui: AppUi, vm: AppViewModel, dist: Float, selected: Boolean, onTap: () -> Unit, onInsert: () -> Unit) {
    Support(
        g, mediaFor(g, ui), ui.glassStyle, ui.supportImages[g.path], ui.customAssets["overlay:${g.system}"], ui.covers[g.path], ui.coverUrls[g.path],
        ui.customAssets[g.system + (when (LibrarySystems.media(g.system)) { "disc" -> "_boitier"; "box" -> "_boitier"; else -> "_cartouche" })],
        ui.customAssets[g.system + "_disque"], dist, selected, onTap, onInsert, vm::coverFailed,
    )
}

/** Petit support (vue grille) : même rendu que l'étagère, en réduit et sans animation. Appui long : favori. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MiniSupport(g: Game, ui: AppUi, vm: AppViewModel, selected: Boolean = false, onTap: () -> Unit) {
    val media = mediaFor(g, ui)
    val overlayFile = ui.customAssets["overlay:${g.system}"]
    val ov = overlayFile?.let { OverlayTable.all[g.system] }
    val scan = ui.supportImages[g.path]
    LaunchedEffect(g.path) { vm.loadSupports(listOf(g)) }
    val url = ui.coverUrls[g.path] ?: LibrarySystems.coverUrl(g, ui.covers[g.path])
    Column(
        Modifier.padding(2.dp).clip(RoundedCornerShape(12.dp))
            .background(if (selected) Color.White.copy(alpha = 0.14f) else Color.Transparent)
            .border(2.dp, if (selected) Color.White.copy(alpha = 0.9f) else Color.Transparent, RoundedCornerShape(12.dp))
            .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onLongClick = { vm.toggleFavorite(g) }, onClick = onTap).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(112.dp), contentAlignment = Alignment.Center) {
            when {
                ui.glassStyle -> if (media == "disc" || ov?.disc == true) GlassBubble(url, g.title, 104.dp, 0.5f, 0.5f, Modifier, vm::coverFailed) else GlassTile(url, g.title, 100.dp, 0f, 0.5f, 0.5f, Modifier, vm::coverFailed)
                // Jaquette reconnue : la grille montre les boîtiers, comme une étagère de jeux.
                media != "box" && (ui.covers[g.path] != null || ui.coverUrls[g.path] != null) -> GameCase(g.system, g.title, url, 106.dp, maxWidth = 108.dp, onCoverError = vm::coverFailed)
                scan != null -> ScanView(scan, media == "disc" || ov?.disc == true, 104.dp, 0f, Modifier)
                ov != null && overlayFile != null -> OverlayView(ov, overlayFile, url, g.title, if (ov.disc) 104.dp else if (ov.ratio > 1f) 78.dp else 104.dp, 0f, 0f, 0.5f, Modifier, vm::coverFailed)
                media == "disc" -> DiscView(url, null, g.title, 0f, Modifier.size(104.dp))
                media == "cart" -> CartridgeView(g.system, g.title, url, null, (cartSpec(g.system).width * 0.5f).dp, 0f, 0.5f, Modifier, vm::coverFailed)
                else -> Box(Modifier.width(80.dp).height(104.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFF242932))) {
                    url?.let { AsyncImage(it, g.title, Modifier.fillMaxSize(), contentScale = if (g.system == RomSystems.PORTS) ContentScale.Fit else ContentScale.Crop, onError = { e -> vm.coverFailed(e.result.throwable.toString()) }) }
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
                        if (e.nativeKeyEvent.repeatCount == 0) { if (sel < 0) move(0) else games.getOrNull(sel)?.let { vm.noteFrontEnd("lance ${it.system} · bouton A (grille)"); onLaunch(it) } }
                        true
                    }
                    Key.ButtonY -> { if (e.nativeKeyEvent.repeatCount == 0) games.getOrNull(sel)?.let(vm::toggleFavorite); true }
                    Key.ButtonX -> { if (e.nativeKeyEvent.repeatCount == 0) games.getOrNull(sel)?.let(vm::openFiche); true }
                    else -> false
                }
            },
            state = grid, contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp),
        ) {
            gridItemsIndexed(games, key = { _, g -> g.path }) { i, g -> MiniSupport(g, ui, vm, selected = i == sel) { onLaunch(g) } }
        }
    }
}

/** Vue liste : titres à gauche, support du jeu sélectionné en grand à droite (comme RetroHrai!). Appui long sur un titre : favori. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ListShelf(games: List<Game>, ui: AppUi, vm: AppViewModel, onLaunch: (Game) -> Unit, onSelect: (Game?) -> Unit) {
    var sel by remember(games) { mutableStateOf(0) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val g = games.getOrNull(sel)
    LaunchedEffect(sel, games) { onSelect(games.getOrNull(sel)); games.getOrNull(sel)?.let { vm.loadSupports(listOf(it)) } }
    val focus = remember { FocusRequester() }
    // Au premier affichage, puis chaque fois que la fiche d'un jeu ou le diagnostic de lancement se referme : la manette revient ici.
    LaunchedEffect(ui.fiche == null && ui.launchDiag == null) { if (ui.fiche == null && ui.launchDiag == null) runCatching { focus.requestFocus() } }
    Row(Modifier.fillMaxSize().focusRequester(focus).focusable().onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (e.key) {
            Key.DirectionDown -> { sel = (sel + 1).coerceAtMost(games.lastIndex).coerceAtLeast(0); scope.launch { listState.animateScrollToItem((sel - 2).coerceAtLeast(0)) }; true }
            Key.DirectionUp -> { sel = (sel - 1).coerceAtLeast(0); scope.launch { listState.animateScrollToItem((sel - 2).coerceAtLeast(0)) }; true }
            Key.ButtonA, Key.Enter, Key.DirectionCenter -> { if (e.nativeKeyEvent.repeatCount == 0) g?.let(onLaunch); true }
            Key.ButtonY -> { if (e.nativeKeyEvent.repeatCount == 0) g?.let(vm::toggleFavorite); true }
            Key.ButtonX -> { if (e.nativeKeyEvent.repeatCount == 0) g?.let(vm::openFiche); true }
            else -> false
        }
    }) {
        LazyColumn(Modifier.weight(0.5f).fillMaxSize(), state = listState, contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp, horizontal = 8.dp)) {
            itemsIndexed(games, key = { _, x -> x.path }) { i, x ->
                val on = i == sel
                Text(
                    (if (x.path in ui.favorites) "★ " else "") + x.title, color = if (on) Color.Black else Color.White, fontSize = 15.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (on) Color(0xFFE9B97B) else Color.Transparent)
                        .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onLongClick = { vm.toggleFavorite(x) }) { if (on) onLaunch(x) else sel = i }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }
        BoxWithConstraints(Modifier.weight(0.5f).fillMaxSize(), contentAlignment = Alignment.Center) {
            // Le support garde sa taille de dessin (250 × 320) et il est réduit pour tenir dans la colonne, au lieu de déborder de l'écran.
            val s = minOf(1f, maxWidth / 262.dp, maxHeight / 336.dp)
            if (g != null) Box(Modifier.requiredSize(250.dp, 320.dp).graphicsLayer { scaleX = s; scaleY = s }, contentAlignment = Alignment.Center) {
                SupportFor(g, ui, vm, 0f, true, onTap = { onLaunch(g) }, onInsert = { onLaunch(g) })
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
    game: Game, media: String, glass: Boolean, scanFile: String?, overlayFile: String?, cover: String?, coverUrl: String?, texture: String?, discTexture: String?, dist: Float, selected: Boolean,
    onTap: () -> Unit, onInsert: () -> Unit, onCoverError: (String) -> Unit,
) {
    val density = LocalDensity.current
    val tiltX = remember { Animatable(0f) }; val tiltY = remember { Animatable(0f) }; val insert = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val near = 1f - abs(dist).coerceIn(0f, 1f)
    val w = 190.dp
    val h = 260.dp
    val url = coverUrl ?: LibrarySystems.coverUrl(game, cover)
    val ctx = LocalContext.current
    var halo by remember(url) { mutableStateOf(Skin.accent) }
    LaunchedEffect(url, selected) {
        if (selected && url != null) runCatching {
            val res = coil.ImageLoader(ctx).execute(coil.request.ImageRequest.Builder(ctx).data(url).allowHardware(false).size(96).build())
            val bmp = (res.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
            if (bmp != null) { val pal = androidx.palette.graphics.Palette.from(bmp).generate(); halo = Color(pal.getVibrantColor(pal.getDominantColor(halo.toArgb()))) }
        }
    }
    val haloAlpha by androidx.compose.animation.core.animateFloatAsState(if (selected) 0.6f else 0f, tween(400), label = "halo")
    // Un tour en 9 secondes : le disque tourne doucement, on a le temps de lire son étiquette.
    val spinClock by rememberClock(9000)
    val spin = spinClock * 360f
    val shineClock by rememberClock(4200)
    val ov = overlayFile?.let { OverlayTable.all[game.system] }
    // Mode d'affichage : verre (si choisi), overlay (si le pack est installé), sinon support dessiné selon la console.
    val mode = when { glass -> if (media == "disc" || ov?.disc == true) "gbubble" else "gtile"; scanFile != null -> "scan"; ov != null -> "overlay"; else -> media }
    Box(
        Modifier.width(250.dp).height(320.dp)
            .graphicsLayer {
                cameraDistance = 16f * density.density
                val sc = 0.7f + 0.4f * near; scaleX = sc; scaleY = sc; alpha = 0.5f + 0.5f * near
                rotationY = -dist * 32f + tiltY.value; rotationX = tiltX.value; translationY = insert.value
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
        if (mode == "gbubble") GlassBubble(url, game.title, 230.dp, near, if (selected) shineClock else 0.5f, Modifier.align(Alignment.Center), onCoverError)
        if (mode == "gtile") GlassTile(url, game.title, 210.dp, tiltY.value, near, if (selected) shineClock else 0.5f, Modifier.align(Alignment.Center), onCoverError)
        // Jaquette reconnue : elle est montrée dans son boîtier, et le support (cartouche ou disque) en sort devant, en plus petit.
        val cased = !glass && media != "box" && (cover != null || coverUrl != null) && (mode == "scan" || mode == "disc" || mode == "cart")
        // Le support est calé contre le bord droit du cadre : il sort un peu plus du boîtier quand le jeu est choisi, sans jamais dépasser du cadre
        // (un support qui dépasse est coupé net).
        val tuck by androidx.compose.animation.core.animateDpAsState(if (selected) 0.dp else 16.dp, tween(350), label = "sortie")
        if (cased) {
            GameCase(game.system, game.title, url, 218.dp, Modifier.align(Alignment.CenterStart).padding(start = 8.dp).offset(y = (-16).dp), maxWidth = 164.dp, tiltY = tiltY.value, onCoverError = onCoverError)
            val front = Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 42.dp).offset(x = -tuck)
            val isDisc = media == "disc" || ov?.disc == true
            if (mode == "scan" && scanFile != null) ScanView(scanFile, isDisc, if (isDisc) 126.dp else 116.dp, if (selected) spin else 0f, front)
            else if (mode == "disc") DiscView(url, discTexture, game.title, if (selected) spin else 0f, front.size(122.dp).shadow(8.dp, androidx.compose.foundation.shape.CircleShape, clip = false))
            else if (mode == "cart") CartridgeView(game.system, game.title, url, texture, (cartSpec(game.system).width * 0.52f).dp, tiltY.value, near, front, onCoverError)
        }
        if (!cased && mode == "scan" && scanFile != null) ScanView(scanFile, media == "disc" || ov?.disc == true, 240.dp, if (selected) spin else 0f, Modifier.align(Alignment.Center))
        if (mode == "overlay" && ov != null && overlayFile != null) OverlayView(
            ov, overlayFile, url, game.title, if (ov.disc) 240.dp else (if (ov.ratio > 1f) 170.dp else 220.dp), if (selected) spin else 0f, tiltY.value, near, Modifier.align(Alignment.Center), onCoverError,
        )
        if (!cased && mode == "disc") DiscView(
            url, discTexture, game.title, if (selected) spin else 0f,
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
private fun ConsoleArt(system: String, modifier: Modifier = Modifier) {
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
        val support: @Composable (Dp, Modifier) -> Unit = { w, m ->
            // Disque : dans son carré, il tourne. Cartouche : cadrée au plus juste, pour avoir exactement la largeur de la fente.
            if (scanFile != null && asDisc) ScanView(scanFile, true, w, turn, m)
            else if (scanFile != null && asCart) TightScan(scanFile, w, m)
            else if (scanFile != null) ScanView(scanFile, false, w, turn, m)
            else if (asDisc) DiscView(url, null, game.title, turn, m.size(w))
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

/** Chargeur d'images qui sait lire les .svg (assets perso). */
@Composable
internal fun svgLoader(): coil.ImageLoader {
    val ctx = LocalContext.current
    return remember { coil.ImageLoader.Builder(ctx).components { add(coil.decode.SvgDecoder.Factory()); add(coil.decode.ImageDecoderDecoder.Factory()) }.build() }
}


/** Disque rond : la jaquette découpée en cercle sur un disque (reflet holographique, trou central transparent). Tourne quand il est sélectionné. */
@Composable
private fun DiscView(url: String?, texture: String?, title: String, spin: Float, modifier: Modifier) {
    Box(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen; rotationZ = spin }.clip(androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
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
            rotate(-spin, c) {
                drawCircle(Brush.sweepGradient(listOf(Color(0x22FF4D9D), Color(0x2244D7FF), Color(0x22B6FF4D), Color(0x22FFD34D), Color(0x22B04DFF), Color(0x22FF4D9D)), c), r * 0.9f, c)
                discSheen()
            }
            drawCircle(Color.White.copy(alpha = 0.55f), r * 0.2f, c, style = androidx.compose.ui.graphics.drawscope.Stroke(r * 0.12f))
            drawCircle(Color.White.copy(alpha = 0.6f), r * 0.9f, c, style = androidx.compose.ui.graphics.drawscope.Stroke(2f))
            drawCircle(Color.Black, r * 0.1f, c, blendMode = BlendMode.Clear)
        }
    }
}


/** Pastilles de consoles en haut de l'étagère (comme RetroHrai!) : toucher une pastille change de console. */
@Composable
private fun SystemPills(systems: List<String>, current: String, onPick: (String) -> Unit) {
    val state = rememberLazyListState()
    LaunchedEffect(current) { systems.indexOf(current).takeIf { it >= 0 }?.let { state.animateScrollToItem((it - 1).coerceAtLeast(0)) } }
    LazyRow(state = state, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(systems, key = { _, s -> s }) { _, s ->
            val on = s == current
            Text(
                sysLabel(s).uppercase(), color = if (on) Skin.onAccent else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Skin.accent else Color.White.copy(alpha = 0.14f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onPick(s) }.padding(horizontal = 12.dp, vertical = 6.dp),
            )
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
                if (!ui.ssBusy) Button({ vm.finishWelcome() }) { Text("C'est parti", fontSize = 18.sp) }
                else TextButton({ vm.stopDownload() }) { Text("Arrêter (la suite se reprend dans Réglages)", color = Color.White, fontSize = 15.sp) }
                Text(if (ui.ssBusy) "Manette : B pour arrêter" else "Manette : A pour continuer", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
                return@Column
            }
            Text("${ui.library.size} jeux trouvés", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black)
            Text(bySystem.entries.filter { it.key != SYS_FAVORITES && it.key != SYS_RECENTS }.sortedByDescending { it.value.size }.joinToString("  ·  ") { "${RomSystems.label(it.key)} ${it.value.size}" },
                color = Color.White.copy(alpha = 0.85f), fontSize = 16.sp, textAlign = TextAlign.Center)
            Text("Images des vrais disques, cartouches et consoles :", color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp))
            val ready = vm.ssDevId.isNotBlank() && vm.ssDevPass.isNotBlank()
            Button({ setStep(1); vm.downloadSupports() }, enabled = ready) { Text("Télécharger les images", fontSize = 18.sp) }
            if (!ready) Text("Il faut d'abord tes identifiants ScreenScraper (Réglages > Images, vidéos et musique).", color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp, textAlign = TextAlign.Center)
            OutlinedButton({ vm.refreshSupports(); vm.finishWelcome() }) { Text("Utiliser mon dossier d'images", color = Color.White, fontSize = 16.sp) }
            Text("(OdinSetup/Supports ou ES-DE/downloaded_media)", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
            TextButton({ vm.finishWelcome() }) { Text("Passer", color = Color.White, fontSize = 16.sp) }
            Text("Manette : " + (if (ready) "X télécharger · " else "") + "A mon dossier d'images · B passer", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
        }
    }
}
