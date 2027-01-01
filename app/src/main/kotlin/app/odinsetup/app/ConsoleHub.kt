package app.odinsetup.app

import app.odinsetup.app.logic.*
import android.content.Context
import android.hardware.input.InputManager
import android.view.InputDevice
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.odinsetup.autosetup.RomSystems
import app.odinsetup.library.Game
import app.odinsetup.library.LibrarySystems
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Vrai si une manette (ou les boutons d'une console portable) est branchée : les rappels de boutons ne s'affichent qu'à ce moment-là. */
@Composable
internal fun rememberGamepad(): Boolean {
    val ctx = LocalContext.current
    fun here() = runCatching {
        InputDevice.getDeviceIds().any { id -> InputDevice.getDevice(id)?.let { !it.isVirtual && it.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD } == true }
    }.getOrDefault(false)
    var pad by remember { mutableStateOf(here()) }
    DisposableEffect(Unit) {
        val im = ctx.getSystemService(Context.INPUT_SERVICE) as? InputManager
        val l = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) { pad = here() }
            override fun onInputDeviceRemoved(deviceId: Int) { pad = here() }
            override fun onInputDeviceChanged(deviceId: Int) { pad = here() }
        }
        im?.registerInputDeviceListener(l, null)
        onDispose { im?.unregisterInputDeviceListener(l) }
    }
    return pad
}

/** L'image d'une console : la vraie vue détourée, sinon l'image de l'utilisateur, sinon la photo ; null s'il faut la dessiner. */
internal fun consoleImage(ui: AppUi, system: String): String? =
    ui.consoleViews[system]?.let { it["vue"] ?: it["face"] ?: it["fermee"] } ?: ui.customAssets[system] ?: ui.consolePhotos[system]

/** La console en image, à n'importe quelle taille ; Favoris, Récents et Ports ont leur propre dessin. */
@Composable
internal fun ConsolePicture(ui: AppUi, system: String, modifier: Modifier) {
    val img = consoleImage(ui, system)
    when {
        system == SYS_FAVORITES || system == SYS_RECENTS -> Box(modifier.semantics { contentDescription = sysLabel(system) }, contentAlignment = Alignment.Center) {
            BoxWithConstraints(contentAlignment = Alignment.Center) {
                val s = minOf(maxWidth, maxHeight) * 0.74f
                Box(Modifier.size(s).clip(CircleShape).background(Brush.linearGradient(listOf(Skin.accent, Skin.accent.copy(alpha = 0.55f)))), contentAlignment = Alignment.Center) {
                    Picto(if (system == SYS_FAVORITES) R.drawable.ic_m_star else R.drawable.ic_m_schedule, Skin.onAccent, s * 0.56f)
                }
            }
        }
        img != null -> AsyncImage(java.io.File(img), sysLabel(system), modifier = modifier, imageLoader = svgLoader(), contentScale = ContentScale.Fit)
        system == RomSystems.PORTS && ui.portIcons.isNotEmpty() -> Box(modifier, contentAlignment = Alignment.Center) {
            val icons = remember(ui.portIcons) { ui.portIcons.values.take(4) }
            BoxWithConstraints(contentAlignment = Alignment.Center) {
                val s = minOf(maxWidth, maxHeight) * (if (icons.size <= 1) 0.66f else 0.40f)
                Column(verticalArrangement = Arrangement.spacedBy(s * 0.12f)) {
                    icons.chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(s * 0.12f)) { row.forEach { icon -> AsyncImage(java.io.File(icon), null, Modifier.size(s).clip(RoundedCornerShape(s * 0.22f)), contentScale = ContentScale.Fit) } }
                    }
                }
            }
        }
        else -> ConsoleArt(system, modifier)
    }
}

/** Les jeux d'une console dans l'ordre où l'on a envie de les voir : les derniers joués, puis les favoris, puis les autres. */
internal fun gamesToShow(games: List<Game>, ui: AppUi, max: Int = 16): List<Game> =
    games.sortedWith(compareByDescending<Game> { ui.playLast[it.path] ?: 0L }.thenByDescending { it.path in ui.favorites }.thenBy { it.title.lowercase() }).take(max)

/**
 * Mode console, premier écran : une console à la fois, en grand et en vrai ; dessous, ses jeux prêts à lancer. Glisser (ou ◀ ▶) change de console ;
 * la rangée de vignettes du bas saute directement à une autre. À la manette, ▼ descend dans les jeux et ▲ remonte.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ConsoleHub(
    systems: List<String>, bySystem: Map<String, List<Game>>, ui: AppUi, start: String?, gamepad: Boolean,
    onCenter: (String) -> Unit, onOpen: (String) -> Unit, onPlay: (Game) -> Unit, onFiche: (Game) -> Unit,
) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = systems.indexOf(start).coerceAtLeast(0))
    val scope = rememberCoroutineScope()
    val centered by remember(state) { derivedStateOf {
        val info = state.layoutInfo
        val mid = (info.viewportStartOffset + info.viewportEndOffset) / 2f
        info.visibleItemsInfo.minByOrNull { abs((it.offset + it.size / 2f) - mid) }?.index ?: state.firstVisibleItemIndex
    } }
    val sys = systems.getOrNull(centered) ?: systems.firstOrNull() ?: return
    LaunchedEffect(sys) { onCenter(sys) }
    val games = remember(sys, bySystem, ui.playLast, ui.favorites) { if (sys == SYS_RECENTS) bySystem[sys].orEmpty().take(16) else gamesToShow(bySystem[sys].orEmpty(), ui) }
    val rowState = rememberLazyListState()
    // Jeu choisi à la manette dans la rangée du bas (-1 : c'est la console qui a la main).
    var row by remember(sys) { mutableIntStateOf(-1) }
    LaunchedEffect(row) { if (row >= 0) rowState.animateScrollToItem((row - 1).coerceAtLeast(0)) }
    fun go(i: Int) { scope.launch { state.animateScrollToItem(i.coerceIn(0, systems.lastIndex.coerceAtLeast(0))) } }
    val focus = remember { FocusRequester() }
    LaunchedEffect(ui.fiche == null) { if (ui.fiche == null) runCatching { focus.requestFocus() } }

    BoxWithConstraints(Modifier.fillMaxSize().focusRequester(focus).focusable().onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        val fresh = e.nativeKeyEvent.repeatCount == 0
        when (e.key) {
            Key.DirectionRight -> { if (row >= 0) row = (row + 1).coerceAtMost(games.lastIndex) else go(centered + 1); true }
            Key.DirectionLeft -> { if (row >= 0) row = (row - 1).coerceAtLeast(0) else go(centered - 1); true }
            Key.DirectionDown -> { if (row < 0 && games.isNotEmpty()) row = 0; true }
            Key.DirectionUp -> { row = -1; true }
            Key.ButtonA, Key.Enter, Key.DirectionCenter -> { if (fresh) { games.getOrNull(row)?.let(onPlay) ?: onOpen(sys) }; true }
            Key.ButtonX -> { if (fresh) games.getOrNull(row)?.let(onFiche); true }
            else -> false
        }
    }) {
        val wide = maxWidth > maxHeight * 1.2f
        val total = bySystem[sys].orEmpty().size
        val played = remember(sys, ui.playTotals, bySystem) { bySystem[sys].orEmpty().sumOf { ui.playTotals[it.path] ?: 0L } }
        val stage: @Composable (Modifier) -> Unit = { m ->
            BoxWithConstraints(m) {
                val item = if (wide) maxWidth * 0.62f else maxWidth * 0.80f
                val pad = (maxWidth - item) / 2
                // Halo de la couleur du thème, derrière la console du milieu.
                val glow = Skin.accent
                Box(Modifier.fillMaxSize().drawBehind { drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.26f), Color.Transparent), center = center, radius = size.minDimension * 0.62f), radius = size.minDimension * 0.62f) })
                LazyRow(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(horizontal = pad), flingBehavior = rememberSnapFlingBehavior(state), verticalAlignment = Alignment.CenterVertically) {
                    itemsIndexed(systems, key = { _, s -> s }) { i, s ->
                        Box(
                            Modifier.width(item).fillMaxHeight()
                                // La position est lue au moment de dessiner : glisser ne recompose rien, seul le calque bouge.
                                .graphicsLayer {
                                    val info = state.layoutInfo
                                    val half = (info.viewportEndOffset - info.viewportStartOffset) / 2f
                                    val me = info.visibleItemsInfo.firstOrNull { it.index == i }
                                    val d = if (me == null || half <= 0f) 1f else ((me.offset + me.size / 2f) - (info.viewportStartOffset + half)) / half
                                    val near = 1f - abs(d).coerceIn(0f, 1f)
                                    val sc = 0.58f + 0.42f * near
                                    scaleX = sc; scaleY = sc; alpha = 0.22f + 0.78f * near; translationX = -d * size.width * 0.20f; translationY = (1f - near) * size.height * 0.06f
                                }
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "Ouvrir ${sysLabel(s)}", role = Role.Button) { if (i == centered) onOpen(s) else go(i) }
                                .padding(horizontal = 10.dp, vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) { ConsolePicture(ui, s, Modifier.fillMaxSize()) }
                    }
                }
            }
        }
        val head: @Composable (Modifier, TextAlign) -> Unit = { m, align ->
            Column(m, horizontalAlignment = if (align == TextAlign.Center) Alignment.CenterHorizontally else Alignment.Start, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(sysLabel(sys), color = Color.White, fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.Black, textAlign = align, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text((if (total > 1) "$total jeux" else "$total jeu") + if (played > 0) " · ${playLabel(played)} de jeu" else "", color = Color.White.copy(alpha = 0.75f), fontSize = 14.5.sp, textAlign = align)
            }
        }
        val open: @Composable (Modifier) -> Unit = { m -> SkinButton(if (total > 1) "Voir les $total jeux" else "Voir le jeu", primary = true, modifier = m) { onOpen(sys) } }
        val shelf: @Composable () -> Unit = {
            LazyRow(Modifier.fillMaxWidth(), rowState, contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(games, key = { _, g -> sys + g.path }) { i, g -> HubGame(g, ui, selected = i == row, onPlay = { onPlay(g) }, onFiche = { onFiche(g) }) }
            }
        }
        if (wide) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                stage(Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.width(316.dp).padding(start = 16.dp, end = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    head(Modifier, TextAlign.Start)
                    open(Modifier)
                    if (gamepad) Text("◀ ▶ console · ▼ jeux · A ouvrir", color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
                }
            }
            shelf()
            Box(Modifier.height(4.dp))
        } else Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            stage(Modifier.weight(1f).fillMaxWidth())
            head(Modifier.padding(horizontal = 20.dp), TextAlign.Center)
            open(Modifier.fillMaxWidth().padding(horizontal = 20.dp))
            shelf()
            ConsoleStrip(systems, sys, ui) { go(systems.indexOf(it)) }
        }
    }
}

/** Un jeu de la rangée : sa boîte et son titre. Toucher le lance, appuyer longtemps ouvre sa fiche. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HubGame(g: Game, ui: AppUi, selected: Boolean, onPlay: () -> Unit, onFiche: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.width(104.dp).clip(shape).then(if (selected) Modifier.background(Color.White.copy(alpha = 0.14f)).border(2.dp, Skin.accent, shape) else Modifier)
            .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClickLabel = "Jouer", onLongClickLabel = "Ouvrir la fiche", onLongClick = onFiche, onClick = onPlay).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.height(96.dp), contentAlignment = Alignment.BottomCenter) { GameCase(g.system, g.title, LibrarySystems.coverUrl(g, ui.covers[g.path]) ?: ui.coverUrls[g.path], 92.dp, maxWidth = 92.dp) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            if (g.path in ui.favorites) Picto(R.drawable.ic_m_star, Skin.accent, 12.dp)
            Text(g.title, color = Color.White, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
    }
}

/** Toutes les consoles en petit, sur une ligne : celle du moment est encadrée et nommée, un appui saute à une autre. */
@Composable
internal fun ConsoleStrip(systems: List<String>, current: String, ui: AppUi, modifier: Modifier = Modifier, onPick: (String) -> Unit) {
    val state = rememberLazyListState()
    LaunchedEffect(current) { systems.indexOf(current).takeIf { it >= 0 }?.let { state.animateScrollToItem((it - 2).coerceAtLeast(0)) } }
    LazyRow(modifier.fillMaxWidth().padding(bottom = 10.dp), state, contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(systems, key = { _, s -> s }) { _, s ->
            val on = s == current
            val shape = RoundedCornerShape(14.dp)
            Box(
                Modifier.size(width = 62.dp, height = 50.dp).clip(shape).background(Color.White.copy(alpha = if (on) 0.20f else 0.08f)).then(if (on) Modifier.border(2.dp, Skin.accent, shape) else Modifier)
                    .clickable(role = Role.Tab) { onPick(s) }.semantics { contentDescription = sysLabel(s) }.padding(6.dp),
                contentAlignment = Alignment.Center,
            ) { ConsolePicture(ui, s, Modifier.fillMaxSize()) }
        }
    }
}
