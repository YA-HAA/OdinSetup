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

private val tabs = listOf("Ma Bibliothèque", "Émulateurs", "Mes applis", "Optimisation", "Réglages")

/** L'installateur occupe tout l'écran ; les outils (anciens onglets) s'ouvrent à part. */
@Composable
private fun Root() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var tools by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Prefs(context).startOnLibrary) }
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    // Captures de l'auto-test : la bibliothèque passe à l'écran, puis on revient où l'on était.
    val demoVm: AppViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val demoOn = demoVm.ui.collectAsState().value.demo != null
    val consoleMode = demoVm.ui.collectAsState().value.immersive
    var tabBeforeDemo by remember { mutableIntStateOf(-1) }
    androidx.compose.runtime.LaunchedEffect(demoOn) {
        if (demoOn) { tabBeforeDemo = tab; tools = true; tab = 0 } else if (tabBeforeDemo >= 0) { tab = tabBeforeDemo; tabBeforeDemo = -1 }
    }
    if (!tools) {
        HomeScreen(onOpenTools = { tools = true })
        return
    }
    BackHandler { tools = false }
    Column(
        Modifier.fillMaxSize().onKeyEvent { e ->
            // L1 / R1 : onglet précédent / suivant. Écoute après l'écran affiché : dans une console de la bibliothèque, ces boutons changent de console.
            if (e.type != KeyEventType.KeyUp || (tab == 0 && consoleMode)) return@onKeyEvent false
            when (e.key) {
                Key.ButtonL1 -> { tab = (tab + tabs.size - 1) % tabs.size; true }
                Key.ButtonR1 -> { tab = (tab + 1) % tabs.size; true }
                else -> false
            }
        },
    ) {
        // Mode console de la bibliothèque : tout l'écran est pour lui (le bouton « Liste » ramène les onglets).
        if (!(tab == 0 && consoleMode)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton({ tools = false }) { Text("◀ Installateur") }
                Text("Outils", style = MaterialTheme.typography.titleMedium)
            }
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
                tabs.forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t, maxLines = 1, softWrap = false) }) }
            }
        }
        when (tab) {
            0 -> LibraryScreen()
            1 -> CatalogScreen()
            2 -> AppsScreen()
            3 -> BoosterScreen()
            else -> SettingsScreen()
        }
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
