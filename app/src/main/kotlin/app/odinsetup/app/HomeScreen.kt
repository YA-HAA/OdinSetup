package app.odinsetup.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.odinsetup.autosetup.AspectChoice
import app.odinsetup.autosetup.ConfirmButton
import app.odinsetup.autosetup.MenuTheme
import app.odinsetup.autosetup.ShaderChoice
import coil.compose.SubcomposeAsyncImage

@Composable
internal fun <T> Choice(
    title: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    recommended: Pair<T, String>? = null,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        options.chunked(2).forEach { rowOpts ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowOpts.forEach { o ->
                    FilterChip(
                        selected = o == selected, onClick = { onSelect(o) },
                        label = { Text(label(o) + if (recommended?.first == o) "  ★" else "") },
                    )
                }
            }
        }
        recommended?.let { (o, why) ->
            Text("★ Recommandé : ${label(o)}. $why", style = MaterialTheme.typography.bodySmall, color = Color(0xFFFFD54F))
        }
    }
}

@Composable
fun DeviceIllustration(profileId: String, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val handheld = profileId.contains("odin")
        if (handheld) {
            drawRoundRect(Color(0xFF2B2F3A), Offset(size.width * 0.05f, size.height * 0.2f), Size(size.width * 0.9f, size.height * 0.6f), CornerRadius(24f))
            drawRoundRect(Color(0xFF05070B), Offset(size.width * 0.25f, size.height * 0.26f), Size(size.width * 0.5f, size.height * 0.48f), CornerRadius(8f))
            drawCircle(Color(0xFF6EA8FF), size.height * 0.07f, Offset(size.width * 0.14f, size.height * 0.4f))
            drawCircle(Color(0xFF6EA8FF), size.height * 0.07f, Offset(size.width * 0.86f, size.height * 0.6f))
        } else {
            val w = size.width * 0.3f
            drawRoundRect(Color(0xFF2B2F3A), Offset((size.width - w) / 2f, size.height * 0.05f), Size(w, size.height * 0.9f), CornerRadius(24f))
            drawRoundRect(Color(0xFF05070B), Offset((size.width - w) / 2f + 6f, size.height * 0.1f), Size(w - 12f, size.height * 0.8f), CornerRadius(14f))
        }
    }
}

@Composable
internal fun DeviceCard(ui: AppUi, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val repo = remember { DeviceProfileRepository(ctx) }
    val p = ui.active
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF14161B)).clickable(onClick = onClick).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        val fallback: @Composable () -> Unit = { DeviceIllustration(p?.id.orEmpty(), Modifier.size(96.dp)) }
        val model: String? = p?.imageAsset?.takeIf { repo.assetExists(it) }?.let { "file:///android_asset/$it" } ?: p?.imageUrl
        Box(Modifier.size(96.dp)) {
            if (model == null) fallback()
            else SubcomposeAsyncImage(model, p?.title, Modifier.size(96.dp), loading = { fallback() }, error = { fallback() })
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(p?.title ?: "Appareil inconnu", style = MaterialTheme.typography.titleMedium)
            Text(p?.subtitle.orEmpty(), style = MaterialTheme.typography.bodySmall)
            Text(ui.info.displayName, style = MaterialTheme.typography.bodyMedium)
            Text(ui.info.socLabel, style = MaterialTheme.typography.bodySmall)
            if (ui.info.marketName.isNotBlank()) Text("Modèle : ${ui.info.manufacturer} ${ui.info.model}", style = MaterialTheme.typography.labelSmall, color = Color(0xFF8A8A94))
            Text(
                if (ui.gamepadConnected) "Manette : ${ui.controllers.first()}" else "Manette : aucune détectée",
                style = MaterialTheme.typography.bodySmall,
                color = if (ui.gamepadConnected) Color(0xFF43A047) else Color(0xFFB0B0BA),
            )
            Text(if (ui.manualProfileId != null) "Profil choisi à la main · toucher pour changer" else "Profil détecté · toucher pour changer", style = MaterialTheme.typography.labelSmall)
        }
    }
}
