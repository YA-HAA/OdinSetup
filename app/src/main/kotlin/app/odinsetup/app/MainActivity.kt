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
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import app.odinsetup.catalog.CatalogScreen

private val OledDark = darkColorScheme(
    background = Color.Black, surface = Color.Black, surfaceVariant = Color(0xFF14161B),
    primary = Color(0xFF6EA8FF), onPrimary = Color.Black,
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = OledDark) { Surface(Modifier.fillMaxSize(), color = Color.Black) { Root() } } }
    }
}

private val tabs = listOf("Ma Bibliothèque", "Émulateurs", "Mes applis", "Optimisation", "Réglages")

/** L'installateur occupe tout l'écran ; les outils (anciens onglets) s'ouvrent à part. */
@Composable
private fun Root() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var tools by remember { mutableStateOf(Prefs(context).startOnLibrary) }
    if (!tools) {
        HomeScreen(onOpenTools = { tools = true })
        return
    }
    BackHandler { tools = false }
    var tab by remember { mutableIntStateOf(0) }
    Column(
        Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            // L1 / R1 : onglet précédent / suivant
            if (e.type != KeyEventType.KeyUp) return@onPreviewKeyEvent false
            when (e.key) {
                Key.ButtonL1 -> { tab = (tab + tabs.size - 1) % tabs.size; true }
                Key.ButtonR1 -> { tab = (tab + 1) % tabs.size; true }
                else -> false
            }
        },
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ tools = false }) { Text("◀ Installateur") }
            Text("Outils", style = MaterialTheme.typography.titleMedium)
        }
        ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
            tabs.forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t, maxLines = 1, softWrap = false) }) }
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
