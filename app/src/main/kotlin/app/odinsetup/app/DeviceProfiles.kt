package app.odinsetup.app

import android.content.Context
import android.hardware.input.InputManager
import android.os.Build
import android.view.InputDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class DeviceMatch(
    val models: List<String> = emptyList(),
    val manufacturers: List<String> = emptyList(),
    val socs: List<String> = emptyList(),
)

@Serializable
data class DeviceProfile(
    val id: String,
    val title: String,
    val subtitle: String = "",
    @SerialName("image_asset") val imageAsset: String? = null,
    @SerialName("image_url") val imageUrl: String? = null,
    val match: DeviceMatch = DeviceMatch(),
    val fallback: Boolean = false,
    val forceRefresh: Boolean = false,
    val refreshHz: Float = 120f,
    val allowDebloatDefault: Boolean = false,
    val useTurnip: Boolean = true,
    /** "high" (3x à 5x) ou "low" (2x). */
    val upscale: String = "high",
    val hideTouchControls: Boolean = false,
)

@Serializable
data class DeviceProfilesFile(val version: Int = 1, val profiles: List<DeviceProfile> = emptyList())

data class DeviceInfo(val model: String, val manufacturer: String, val soc: String) {
    companion object {
        fun fromBuild() = DeviceInfo(
            model = Build.MODEL.orEmpty(),
            manufacturer = Build.MANUFACTURER.orEmpty(),
            soc = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL.orEmpty() else Build.HARDWARE.orEmpty(),
        )
    }
}

object DeviceProfileDetector {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(text: String): DeviceProfilesFile = json.decodeFromString(DeviceProfilesFile.serializer(), text)

    /** Premier profil dont le modèle, le fabricant ou le SoC correspond ; sinon le profil « fallback ». */
    fun detect(profiles: List<DeviceProfile>, info: DeviceInfo): DeviceProfile? {
        profiles.firstOrNull { p ->
            !p.fallback && (
                p.match.models.any { info.model.contains(it, ignoreCase = true) } ||
                    p.match.manufacturers.any { info.manufacturer.equals(it, ignoreCase = true) } ||
                    p.match.socs.any { info.soc.equals(it, ignoreCase = true) }
                )
        }?.let { return it }
        return profiles.firstOrNull { it.fallback } ?: profiles.lastOrNull()
    }
}

enum class ControlMode(val label: String) { AUTO("Auto (détection manette)"), GAMEPAD("Manette forcée"), TOUCH("Tactile forcé") }

object ControlsResolver {
    /** true = laisser les boutons tactiles des émulateurs. */
    fun touchOverlays(mode: ControlMode, profile: DeviceProfile?, gamepadConnected: Boolean): Boolean = when (mode) {
        ControlMode.GAMEPAD -> false
        ControlMode.TOUCH -> true
        ControlMode.AUTO -> !(gamepadConnected || profile?.hideTouchControls == true)
    }
}

/** Profils : cache téléchargé > fichier embarqué. L'URL Raw GitHub est réglable dans les Réglages. */
class DeviceProfileRepository(private val context: Context) {
    private val cache get() = File(context.filesDir, "device_profiles.json")

    suspend fun load(): List<DeviceProfile> = withContext(Dispatchers.IO) {
        val fromCache = cache.takeIf { it.exists() }?.let { runCatching { DeviceProfileDetector.parse(it.readText()).profiles }.getOrNull() }
        fromCache?.takeIf { it.isNotEmpty() }
            ?: DeviceProfileDetector.parse(context.assets.open("device_profiles.json").bufferedReader().readText()).profiles
    }

    /** Ne remplace le cache que si le JSON téléchargé est lisible et non vide. */
    suspend fun refresh(http: app.odinsetup.catalog.Http, url: String): Result<Int> = runCatching {
        val r = http.get(url)
        check(r.code == 200) { "HTTP ${r.code}" }
        val parsed = DeviceProfileDetector.parse(r.body).profiles
        check(parsed.isNotEmpty()) { "fichier sans profil" }
        withContext(Dispatchers.IO) {
            val tmp = File(cache.path + ".tmp"); tmp.writeText(r.body); check(tmp.renameTo(cache)) { "écriture impossible" }
        }
        parsed.size
    }

    fun assetExists(path: String): Boolean = runCatching { context.assets.open(path).close(); true }.getOrDefault(false)
}

/** Détecte à chaud le branchement / débranchement d'une manette USB-C ou Bluetooth. */
class ControllerMonitor(context: Context) : InputManager.InputDeviceListener {
    private val im = context.getSystemService(Context.INPUT_SERVICE) as InputManager
    private val _names = MutableStateFlow(scan())
    val names: StateFlow<List<String>> = _names.asStateFlow()

    private fun isGamepad(d: InputDevice): Boolean {
        if (d.isVirtual) return false
        val s = d.sources
        return (s and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
            (s and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
    }

    private fun scan(): List<String> =
        im.inputDeviceIds.toList().mapNotNull { im.getInputDevice(it) }.filter(::isGamepad).map { it.name }

    fun start() { im.registerInputDeviceListener(this, null); _names.value = scan() }
    fun stop() = im.unregisterInputDeviceListener(this)

    override fun onInputDeviceAdded(deviceId: Int) { _names.value = scan() }
    override fun onInputDeviceRemoved(deviceId: Int) { _names.value = scan() }
    override fun onInputDeviceChanged(deviceId: Int) { _names.value = scan() }
}
