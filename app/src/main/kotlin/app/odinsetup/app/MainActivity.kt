package app.odinsetup.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import app.odinsetup.catalog.CatalogScreen

private val OledDark = darkColorScheme(
    background = Color.Black, surface = Color.Black, surfaceVariant = Color(0xFF14161B),
    primary = Color(0xFF6EA8FF), onPrimary = Color.Black,
)

class MainActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        runCatching { androidx.lifecycle.ViewModelProvider(this)[AppViewModel::class.java].onAppResumed() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Écran 120 Hz (ou plus) : Android laisse souvent les applis à 60 Hz tant qu'elles ne demandent rien. On demande le mode le plus rapide
        // à la définition actuelle, pour un défilement fluide de la bibliothèque.
        runCatching {
            val d = if (android.os.Build.VERSION.SDK_INT >= 30) display else @Suppress("DEPRECATION") windowManager.defaultDisplay
            val now = d?.mode
            val best = d?.supportedModes?.filter { it.physicalWidth == now?.physicalWidth && it.physicalHeight == now?.physicalHeight }?.maxByOrNull { it.refreshRate }
            if (best != null && now != null && best.refreshRate > now.refreshRate + 1f) window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId; preferredRefreshRate = best.refreshRate }
        }
        setContent { MaterialTheme(colorScheme = OledDark) { Surface(Modifier.fillMaxSize(), color = Color.Black) { Root(); BusyOverlay(); SelfTestOverlay() } } }
    }
}

/** Cinq onglets (Accueil, Jeux, Ports, Découvrir, Atelier) ; les écrans d'avant sont rangés dans leurs sous-menus. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun Root() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val vm: AppViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val ui by vm.ui.collectAsState()
    // Thème de couleurs : appliqué avant le premier dessin, puis à chaque changement.
    remember(ui.theme) { Skin.use(ui.theme); ui.theme }
    // Première ouverture (rien d'installé) : l'installateur, rangé dans l'Atelier. Ensuite : l'accueil.
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(if (Prefs(context).startOnLibrary) 0 else 4) }
    // Atelier : à la première ouverture on arrive sur l'installation, ensuite sur « À régler ».
    var subs by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(IntArray(mainTabs.size).also { if (!Prefs(context).startOnLibrary) it[4] = 2 }) }
    val sub = subs[tab]
    val goto: (Int, Int) -> Unit = { t, s -> subs = subs.copyOf().also { it[t] = s }; tab = t }
    val pickSub: (Int) -> Unit = { i -> goto(tab, i) }
    // Captures de l'auto-test : la bibliothèque passe à l'écran, puis on revient où l'on était.
    val demoOn = ui.demo != null
    var tabBeforeDemo by remember { mutableIntStateOf(-1) }
    androidx.compose.runtime.LaunchedEffect(demoOn) {
        if (demoOn) { tabBeforeDemo = tab; goto(1, 0) } else if (tabBeforeDemo >= 0) { tab = tabBeforeDemo; tabBeforeDemo = -1 }
    }
    // L'accueil et les ports ont besoin de la bibliothèque dès l'ouverture, sans attendre un passage par l'onglet Jeux.
    androidx.compose.runtime.LaunchedEffect(Unit) { if (Prefs(context).startOnLibrary && !ui.libraryScanned) vm.scanLibrary() }
    // Mode console de la bibliothèque : tout l'écran est pour lui (le bouton « Liste » ramène les onglets).
    val immersive = tab == 1 && sub == 0 && ui.immersive
    // La racine garde le focus quand l'écran affiché n'en demande pas : sans lui, la manette ne ferait rien sur l'accueil.
    val rootFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val playFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(tab, sub) { runCatching { rootFocus.requestFocus() } }
    // Fiche de jeu : on retient où était le focus avant de l'ouvrir, pour le rendre à la fermeture (la console reprend la manette).
    var ficheWasOpen by remember { mutableStateOf(false) }
    // La fiche et le diagnostic de lancement se posent par-dessus l'écran : même traitement pour les deux.
    val overlayOpen = ui.fiche != null || ui.launchDiag != null
    androidx.compose.runtime.LaunchedEffect(overlayOpen) {
        if (overlayOpen) { runCatching { rootFocus.saveFocusedChild() }; ficheWasOpen = true }
        else if (ficheWasOpen) { ficheWasOpen = false; if (runCatching { rootFocus.restoreFocusedChild() }.getOrDefault(false) != true) runCatching { rootFocus.requestFocus() } }
    }
    val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    BackHandler(enabled = tab != 0) { tab = 0 }
    // Mode Salon : tout est affiché plus grand (sauf le mode console, déjà fait pour être vu de loin).
    val baseDensity = androidx.compose.ui.platform.LocalDensity.current
    val density = if (ui.salonActive && !immersive) androidx.compose.ui.unit.Density(baseDensity.density * 1.18f, baseDensity.fontScale) else baseDensity
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides density) {
    Column(
        // Pendant une insertion jouée par-dessus l'écran, la manette ne touche à rien dessous.
        Modifier.fillMaxSize().background(Skin.bg).focusRequester(rootFocus).focusable().onPreviewKeyEvent { ui.insertPath != null }.onKeyEvent { e ->
            // L1 / R1 : onglet précédent / suivant ; L2 / R2 : sous-menu (dans une console, la bibliothèque les prend pour la console voisine) ;
            // Start : recherche. Rien de tout cela pendant l'auto-test, qui écoute lui-même la manette.
            if (e.type != KeyEventType.KeyUp || ui.selfTest.stage != 0 || ui.fiche != null || ui.launchDiag != null) return@onKeyEvent false
            val n = subTabs[tab].size
            when (e.key) {
                Key.ButtonL1 -> { tab = (tab + mainTabs.size - 1) % mainTabs.size; true }
                Key.ButtonR1 -> { tab = (tab + 1) % mainTabs.size; true }
                Key.ButtonL2 -> if (n > 1) { pickSub((sub + n - 1) % n); true } else false
                Key.ButtonR2 -> if (n > 1) { pickSub((sub + 1) % n); true } else false
                Key.ButtonStart -> { goto(1, 2); true }
                else -> false
            }
        },
    ) {
        if (!immersive) {
            androidx.compose.foundation.layout.BoxWithConstraints { TopBar(tab, maxWidth > 600.dp) { tab = it } }
            if (subTabs[tab].size > 1) SubBar(subTabs[tab], sub, pickSub)
        }
        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
            // Chaque écran garde son état quand on change d'onglet : on retrouve la console où l'on était.
            holder.SaveableStateProvider("$tab-$sub") {
                when (tab) {
                    0 -> AccueilScreen(vm, ui, onOpenGames = { goto(1, 0) }, onOpenAtelier = { goto(4, 2) })
                    1 -> when (sub) { 0 -> LibraryScreen(vm, goto); 1 -> CollectionsScreen(vm, ui); else -> SearchScreen(vm, ui, goto) }
                    2 -> PortsScreen(vm, ui, sub, onDiscover = { goto(3, 1) })
                    3 -> when (sub) {
                        0 -> DecouvrirHub(vm, ui) { goto(3, it) }
                        1 -> CatalogScreen()
                        2 -> AppsScreen()
                        3 -> HomebrewScreen(vm, ui)
                        4 -> ModsScreen(vm, ui)
                        5 -> ThemesScreen(vm, ui)
                        else -> ReposScreen(vm, ui)
                    }
                    else -> when (sub) {
                        0 -> AReglerScreen(vm, ui, goto)
                        1 -> AppareilScreen(vm, ui)
                        2 -> HomeScreen(onOpenTools = { tab = 0 })
                        3 -> BoosterScreen()
                        else -> SettingsScreen()
                    }
                }
            }
        }
    }
    ui.fiche?.let { path -> ui.library.firstOrNull { it.path == path }?.let { GameFiche(vm, ui, it, playFocus) } }
    ui.insertPath?.let { path ->
        val g = ui.library.firstOrNull { it.path == path }
        if (g != null) androidx.compose.runtime.key(path) { PlayWithInsert(g, ui, vm) { vm.endInsert() } }
        else androidx.compose.runtime.LaunchedEffect(path) { vm.endInsert() }
    }
    ui.launchDiag?.let { d -> LaunchDiagOverlay(vm, d, goto) }
    }
}


/**
 * Écran noir plein écran avec gros titre, détail et pourcentage, pour les opérations longues (test des cœurs, mise à jour de l'appli).
 * Recouvre tout : pendant ce temps, rien d'autre n'est touchable.
 */
@Composable
private fun BusyOverlay(vm: AppViewModel = androidx.lifecycle.viewmodel.compose.viewModel()) {
    val ui by vm.ui.collectAsState()
    val (title, detail, fraction) = when {
        ui.coresTest != null -> Triple("Test des cœurs RetroArch", "En cours : ${ui.coresTest}\nRetroArch s'affiche un instant, c'est normal. L'appli revient toute seule.", ui.coresFraction)
        ui.selfUpdateRunning -> Triple("Mise à jour d'Odin Setup", ui.selfUpdateMsg.orEmpty(), ui.selfUpdateProgress)
        else -> return
    }
    androidx.compose.foundation.layout.Box(
        Modifier.fillMaxSize().background(Color.Black).clickable(enabled = true, indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(20.dp)) {
            Text(title, style = MaterialTheme.typography.headlineMedium, color = Color.White)
            if (fraction != null) {
                Text("${(fraction * 100).toInt().coerceIn(0, 100)} %", style = MaterialTheme.typography.displayLarge, color = Color.White)
                androidx.compose.material3.LinearProgressIndicator(progress = { fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            } else androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(detail, style = MaterialTheme.typography.bodyLarge, color = Color(0xFFCCCCCC), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}
