package app.odinsetup.app.logic

import app.odinsetup.app.*
import app.odinsetup.autosetup.RomSystems
import app.odinsetup.library.RomPatch
import app.odinsetup.util.attempt
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Patchs (traductions, corrections) appliqués à une copie du jeu. */
class PatchesFeature(vm: AppViewModel) : Feature(vm) {
    val patchDir: String get() = "${state.value.storageBase}/OdinSetup/Patchs"

    /** Liste les patchs posés dans OdinSetup/Patchs et cherche le jeu de chacun : par son empreinte (BPS, UPS), sinon par son nom. */
    fun loadPatches() {
        if (state.value.patchBusy) return
        if (!state.value.directFiles) { state.update { it.copy(patches = emptyList(), patchMsg = "Active « Lecture directe des fichiers » dans Atelier › Réglages : l'appli en a besoin pour lire tes patchs et écrire la copie du jeu.") }; return }
        state.update { it.copy(patchBusy = true, patchMsg = null) }
        scope.launch {
            val found = withContext(Dispatchers.IO) {
                attempt {
                    val dir = File(patchDir).also { it.mkdirs() }
                    val games = state.value.library.filter { it.system != RomSystems.PORTS }
                    dir.listFiles().orEmpty().filter { it.isFile && it.extension.lowercase() in setOf("ips", "bps", "ups") && it.length() <= 64L * 1024 * 1024 }.sortedBy { it.name.lowercase() }.mapNotNull { f ->
                        val info = RomPatch.info(f.readBytes()) ?: return@mapNotNull null
                        // Jeu attendu : même taille puis même empreinte ; à défaut, le jeu dont le titre ressemble le plus au nom du patch.
                        val exact = if (info.sourceSize != null && info.sourceCrc != null)
                            games.asSequence().filter { g -> File(g.path).let { it.isFile && it.length() == info.sourceSize } }.take(60).firstOrNull { g -> crcOfFile(File(g.path)) == info.sourceCrc }
                        else null
                        val words = f.nameWithoutExtension.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 3 }.toSet()
                        val byName = if (exact != null || info.sourceSize != null) null else games.map { g -> g to g.title.lowercase().split(Regex("[^a-z0-9]+")).count { it in words } }.filter { it.second >= 2 }.maxByOrNull { it.second }?.first
                        PatchFile(f.absolutePath, f.name, info.format.name, info.sourceSize, info.sourceCrc, (exact ?: byName)?.path)
                    }
                }.getOrDefault(emptyList())
            }
            state.update { it.copy(patches = found, patchBusy = false) }
        }
    }

    /** Applique un patch à une copie du jeu : l'original ne bouge pas, la copie est rangée à côté avec le nom du patch entre crochets. */
    fun applyPatch(patch: PatchFile, gamePath: String) {
        if (state.value.patchBusy || !state.value.directFiles) return
        val game = state.value.library.firstOrNull { it.path == gamePath } ?: return
        state.update { it.copy(patchBusy = true, patchMsg = "Application de ${patch.name}…") }
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                attempt {
                    val src = File(game.path)
                    if (!src.isFile || src.length() > RomPatch.MAX_SIZE) throw RomPatch.PatchException("ce jeu est trop gros ou illisible pour être patché ici")
                    val out = RomPatch.apply(src.readBytes(), File(patch.path).readBytes())
                    val tag = patch.name.substringBeforeLast('.').replace(Regex("[\\\\/:*?\"<>|\\[\\]\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().take(40).ifEmpty { "patch" }
                    val dest = File(src.parentFile, "${src.nameWithoutExtension} [$tag].${src.extension}")
                    if (dest.exists()) throw RomPatch.PatchException("la copie « ${dest.name} » existe déjà")
                    dest.writeBytes(out)
                    dest
                }
            }
            result.fold(
                { dest ->
                    val map = state.value.patched + (dest.absolutePath to patch.name)
                    saveMap("patched", map)
                    state.update { it.copy(patched = map, patchBusy = false, patchMsg = "Fait : « ${dest.name} » est rangé à côté de l'original, qui n'a pas bougé.") }
                    remember("Patch ${patch.name} appliqué à une copie de « ${game.title} »")
                    vm.library.rescanSoon()
                },
                { e -> state.update { it.copy(patchBusy = false, patchMsg = "${patch.name} : ${e.message ?: "échec"}. Rien n'a été modifié.") } },
            )
        }
    }

    /** Retire une copie patchée (jamais l'original). */
    fun removePatched(path: String) {
        if (path !in state.value.patched || !state.value.directFiles) return
        scope.launch {
            withContext(Dispatchers.IO) { attempt { File(path).delete() } }
            val map = state.value.patched - path
            saveMap("patched", map)
            state.update { it.copy(patched = map, patchMsg = "Copie retirée.", library = it.library.filter { g -> g.path != path }) }
            vm.library.rescanSoon()
        }
    }

}

/** Empreinte CRC32 d'un fichier, lue par morceaux. */
private fun crcOfFile(f: File): Long = runCatching {
    val crc = java.util.zip.CRC32()
    f.inputStream().use { input -> val buf = ByteArray(1 shl 16); while (true) { val n = input.read(buf); if (n < 0) break; crc.update(buf, 0, n) } }
    crc.value
}.getOrDefault(-1L)
