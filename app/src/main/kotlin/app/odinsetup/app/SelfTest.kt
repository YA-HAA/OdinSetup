package app.odinsetup.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Pilotage de la bibliothèque par l'auto-test, pour les captures : console à afficher (null : le ruban), insertion à jouer sans lancer le jeu. */
data class Demo(val system: String?, val insert: Boolean = false, val seq: Int = 0, /** Planche des photos de consoles à afficher (numéro de page), ou -1. */ val board: Int = -1)

enum class TestMark(val sign: String) { OK("✓"), WARN("⚠"), KO("✗"), INFO("·") }

/** Une ligne de résultat de l'auto-test. Jamais de nom de jeu dedans : le rapport part sur un dépôt public. */
data class TestLine(val name: String, val mark: TestMark, val detail: String) {
    val text: String get() = "${mark.sign} $name : $detail"
}

/** État de l'auto-test. [stage] : 0 rien, 1 vérifications automatiques, 2 manette, 3 questions, 4 terminé. */
data class SelfTestUi(
    val stage: Int = 0,
    val item: String? = null,
    val fraction: Float? = null,
    val lines: List<TestLine> = emptyList(),
    val sending: Boolean = false,
    val sent: String? = null,
    /** Résultat affiché en plein écran à la fin, jusqu'à « Fermer ». */
    val showResult: Boolean = false,
    /** Une manette a été détectée avant le test des boutons. */
    val padFound: Boolean = true,
    /** Des émulateurs sont en train d'être ouverts : l'écran noir passe par-dessus eux. */
    val launching: Boolean = false,
    /** Captures d'écran en cours : le plein écran de l'auto-test s'efface pour laisser voir la bibliothèque. */
    val capturing: Boolean = false,
) {
    val running: Boolean get() = stage in 1..3
    val failures: Int get() = lines.count { it.mark == TestMark.KO }
    val warnings: Int get() = lines.count { it.mark == TestMark.WARN }
}

/** Boutons demandés pendant le test de manette. Les gâchettes analogiques et Start / Select n'envoient pas toujours de touche : facultatifs. */
internal object PadTest {
    val required: List<Pair<Key, String>> = listOf(
        Key.ButtonA to "A", Key.ButtonB to "B", Key.ButtonX to "X", Key.ButtonY to "Y", Key.ButtonL1 to "L1", Key.ButtonR1 to "R1",
        Key.DirectionUp to "▲", Key.DirectionDown to "▼", Key.DirectionLeft to "◀", Key.DirectionRight to "▶",
    )
    val optional: List<Pair<Key, String>> = listOf(
        Key.ButtonL2 to "L2", Key.ButtonR2 to "R2", Key.ButtonStart to "Start", Key.ButtonSelect to "Select", Key.ButtonThumbLeft to "L3", Key.ButtonThumbRight to "R3",
    )
    const val SECONDS = 30
    /** Aucune manette détectée : on laisse quand même un court moment pour appuyer, sans faire attendre. */
    const val SECONDS_NO_PAD = 15
}

internal val selfTestQuestions = listOf(
    "Jaquettes, cartouches et disques : c'est beau et net ?",
    "L'animation d'insertion du jeu te plaît ?",
    "Le défilement de la bibliothèque est fluide ?",
    "Le volume de la musique et des vidéos est bon ?",
)

@Composable
private fun markColor(m: TestMark): Color = when (m) {
    TestMark.OK -> Color(0xFF7BD88F); TestMark.WARN -> Color(0xFFFFD54F); TestMark.KO -> MaterialTheme.colorScheme.error; TestMark.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
}

/** Carte « Auto-test » des Réglages : l'appli vérifie elle-même ce qui se teste à la main, puis envoie le résultat. */
@Composable
fun SelfTestCard(vm: AppViewModel, ui: AppUi) {
    val st = ui.selfTest
    var launch by remember { mutableStateOf(false) }
    var captures by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Auto-test", style = MaterialTheme.typography.titleMedium)
        Text(
            "L'appli vérifie elle-même Shizuku, la lecture de ta bibliothèque, les émulateurs, ScreenScraper, les images, vidéos et musiques, " +
                "l'analyse des ROMs et la fluidité. Ensuite : 30 secondes de manette et 4 questions. Rien n'est modifié.",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(launch, { launch = it }, enabled = !st.running)
            Text("Lancer aussi un jeu par console (chaque émulateur s'ouvre quelques secondes)", style = MaterialTheme.typography.bodySmall)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(captures, { captures = it }, enabled = !st.running)
            Text("Joindre des captures d'écran de la bibliothèque (ruban, vues, insertion). Elles sont publiques sur GitHub, avec tes jaquettes et titres : ne touche pas l'écran pendant qu'elles se font.", style = MaterialTheme.typography.bodySmall)
        }
        Button({ vm.runSelfTest(launch, captures) }, enabled = !st.running && !ui.diagRunning && !ui.running) { Text(if (st.running) "Auto-test en cours…" else "Lancer l'auto-test") }
        if (st.stage == 4) {
            Text("Résultat : ${st.lines.count { it.mark == TestMark.OK }} réussi(s), ${st.warnings} à regarder, ${st.failures} échec(s)", style = MaterialTheme.typography.titleSmall)
            st.lines.forEach { Text(it.text, style = MaterialTheme.typography.bodySmall, color = markColor(it.mark)) }
            OutlinedTextField(note, { note = it }, label = { Text("Note pour Claude (facultatif)") }, modifier = Modifier.fillMaxWidth())
            Button({ vm.sendSelfTest(note) }, enabled = !st.sending) { Text(if (st.sending) "Envoi…" else "Envoyer le résultat à Claude (GitHub)") }
            st.sent?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

/** Plein écran pendant l'auto-test : progression, puis test de manette, puis questions. Recouvre tout et garde les touches pour lui. */
@Composable
fun SelfTestOverlay(vm: AppViewModel = androidx.lifecycle.viewmodel.compose.viewModel()) {
    val ui by vm.ui.collectAsState()
    val st = ui.selfTest
    if ((!st.running && !st.showResult) || st.capturing) return
    val focus = remember { FocusRequester() }
    var pressed by remember(st.stage) { mutableStateOf(setOf<Key>()) }
    var left by remember(st.stage) { mutableIntStateOf(if (st.padFound) PadTest.SECONDS else PadTest.SECONDS_NO_PAD) }
    var question by remember(st.stage) { mutableIntStateOf(0) }
    var answers by remember(st.stage) { mutableStateOf(listOf<Boolean?>()) }
    // Un appui trop rapide après un changement d'écran (double appui, doigt resté posé) ne doit pas répondre à l'écran suivant.
    val shownAt = remember(st.stage, question) { android.os.SystemClock.uptimeMillis() }
    fun settled() = android.os.SystemClock.uptimeMillis() - shownAt > 700
    fun answer(v: Boolean?) {
        if (!settled()) return
        val all = answers + v
        if (question >= selfTestQuestions.lastIndex) vm.selfTestAnswers(all) else { answers = all; question++ }
    }
    LaunchedEffect(st.stage) { runCatching { focus.requestFocus() } }
    if (st.stage == 2) {
        LaunchedEffect(Unit) { while (left > 0) { kotlinx.coroutines.delay(1000); left-- }; vm.selfTestPad(pressed) }
        LaunchedEffect(pressed) { if (PadTest.required.all { it.first in pressed }) { kotlinx.coroutines.delay(1200); vm.selfTestPad(pressed) } }
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black).focusRequester(focus).focusable()
            .onPreviewKeyEvent { e ->
                if (st.stage == 2 && e.type == KeyEventType.KeyDown) (PadTest.required + PadTest.optional).firstOrNull { it.first == e.key }?.let { pressed = pressed + it.first }
                if (st.stage == 3 && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) when (e.key) {
                    Key.ButtonA -> answer(true); Key.ButtonB -> answer(false); Key.ButtonX -> answer(null); else -> {}
                }
                if (st.stage == 4 && e.type == KeyEventType.KeyUp && (e.key == Key.ButtonB || e.key == Key.Escape) && settled()) vm.closeSelfTestResult()
                // Tout est avalé : pendant le test, aucune touche ne doit agir sur l'écran recouvert (ni « Retour » avec B).
                e.key != Key.VolumeUp && e.key != Key.VolumeDown
            }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            when (st.stage) {
                1 -> {
                    Text("Auto-test", style = MaterialTheme.typography.headlineMedium, color = Color.White)
                    val f = st.fraction
                    if (f != null) {
                        Text("${(f * 100).toInt().coerceIn(0, 100)} %", style = MaterialTheme.typography.displayLarge, color = Color.White)
                        LinearProgressIndicator(progress = { f.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    } else LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(st.item.orEmpty(), style = MaterialTheme.typography.bodyLarge, color = Color(0xFFCCCCCC), textAlign = TextAlign.Center)
                    TextButton({ vm.stopSelfTest() }) { Text("Arrêter", color = Color.White) }
                }
                2 -> {
                    Text("Test de la manette", style = MaterialTheme.typography.headlineMedium, color = Color.White)
                    Text((if (st.padFound) "" else "Aucune manette détectée. Si tu en as une, branche-la et appuie. ") + "Appuie une fois sur chaque bouton · $left s",
                        style = MaterialTheme.typography.bodyLarge, color = Color(0xFFCCCCCC), textAlign = TextAlign.Center)
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        PadTest.required.forEach { (k, label) -> Text(label, fontSize = 30.sp, color = if (k in pressed) Color(0xFF7BD88F) else Color(0xFF666666)) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        PadTest.optional.forEach { (k, label) -> Text(label, fontSize = 18.sp, color = if (k in pressed) Color(0xFF7BD88F) else Color(0xFF444444)) }
                    }
                    Text("Ligne du bas : facultatif (gâchettes analogiques, Start, Select, sticks).", style = MaterialTheme.typography.bodySmall, color = Color(0xFF888888))
                    OutlinedButton({ if (settled()) vm.selfTestPad(pressed) }) { Text("Passer (pas de manette)", color = Color.White) }
                }
                4 -> {
                    Text("Auto-test terminé", style = MaterialTheme.typography.headlineMedium, color = Color.White)
                    Text("${st.lines.count { it.mark == TestMark.OK }} réussi(s) · ${st.warnings} à regarder · ${st.failures} échec(s)", style = MaterialTheme.typography.titleLarge,
                        color = if (st.failures > 0) Color(0xFFFF8A80) else Color(0xFF7BD88F))
                    Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        st.lines.forEach { Text(it.text, style = MaterialTheme.typography.bodyMedium, color = if (it.mark == TestMark.INFO) Color(0xFFBBBBBB) else markColor(it.mark)) }
                    }
                    st.sent?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Color.White, textAlign = TextAlign.Center) }
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Button({ vm.sendSelfTest("") }, enabled = !st.sending) { Text(if (st.sending) "Envoi…" else "Envoyer le résultat à Claude") }
                        OutlinedButton({ vm.closeSelfTestResult() }) { Text("Fermer (B)", color = Color.White) }
                    }
                }
                else -> {
                    Text("Question ${question + 1} / ${selfTestQuestions.size}", style = MaterialTheme.typography.titleMedium, color = Color(0xFFCCCCCC))
                    Text(selfTestQuestions[question.coerceIn(0, selfTestQuestions.lastIndex)], style = MaterialTheme.typography.headlineSmall, color = Color.White, textAlign = TextAlign.Center)
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        Button({ answer(true) }) { Text("Oui (A)", fontSize = 20.sp) }
                        OutlinedButton({ answer(false) }) { Text("Non (B)", fontSize = 20.sp, color = Color.White) }
                        OutlinedButton({ answer(null) }) { Text("Je ne sais pas (X)", fontSize = 20.sp, color = Color(0xFFCCCCCC)) }
                    }
                }
            }
        }
    }
}
