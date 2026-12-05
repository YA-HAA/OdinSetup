package app.odinsetup.app

import android.os.Bundle
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.nativeKeyEvent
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

private val tabs = listOf("Accueil", "Émulateurs", "Optimisation", "Réglages")

@Composable
private fun Root() {
    var tab by remember { mutableIntStateOf(0) }
    Column(
        Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            // L1 / R1 : onglet précédent / suivant, à la manette comme au clavier
            if (e.type != KeyEventType.KeyUp) return@onPreviewKeyEvent false
            when (e.nativeKeyEvent.keyCode) {
                AndroidKeyEvent.KEYCODE_BUTTON_L1 -> { tab = (tab + tabs.size - 1) % tabs.size; true }
                AndroidKeyEvent.KEYCODE_BUTTON_R1 -> { tab = (tab + 1) % tabs.size; true }
                else -> false
            }
        },
    ) {
        TabRow(selectedTabIndex = tab) { tabs.forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) } }
        when (tab) {
            0 -> HomeScreen()
            1 -> CatalogScreen()
            2 -> BoosterScreen()
            else -> SettingsScreen()
        }
    }
}
