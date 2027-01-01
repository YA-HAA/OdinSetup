package app.odinsetup.app.logic

import app.odinsetup.app.*
import app.odinsetup.autosetup.RomSystems
import app.odinsetup.booster.Cmd
import app.odinsetup.catalog.Homebrew
import app.odinsetup.catalog.HomebrewHub
import app.odinsetup.util.attempt
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Jeux gratuits de Homebrew Hub. */
class HomebrewFeature(vm: AppViewModel) : Feature(vm) {
    /** Charge une page du catalogue homebrew. [more] : la page suivante, ajoutée à la liste. */
    fun hbSearch(platform: String = state.value.hb.platform, type: String = state.value.hb.type, query: String = state.value.hb.query, more: Boolean = false) {
        val cur = state.value.hb
        if (cur.loading) return
        val page = if (more) cur.page + 1 else 1
        state.update { it.copy(hb = cur.copy(platform = platform, type = type, query = query, loading = true, error = null, entries = if (more) cur.entries else emptyList())) }
        scope.launch {
            val res = attempt {
                val r = http.get(HomebrewHub.searchUrl(platform, type, query, page), useToken = false)
                if (r.code !in 200..299) throw IllegalStateException("le site a répondu ${r.code}")
                withContext(Dispatchers.Default) { HomebrewHub.parsePage(r.body) }
            }
            state.update { s ->
                val h = s.hb
                res.fold(
                    { p -> s.copy(hb = h.copy(loading = false, entries = (if (more) h.entries else emptyList()) + p.entries.filter { n -> h.entries.none { it.slug == n.slug } || !more }, page = page, pages = p.pages, total = p.total)) },
                    { e -> s.copy(hb = h.copy(loading = false, error = "Catalogue injoignable : ${e.message ?: "pas de réponse"}. Vérifie la connexion puis réessaie.")) },
                )
            }
        }
    }

    /** Télécharge un homebrew chez Homebrew Hub et le range dans le dossier de jeux de sa console. */
    fun hbInstall(h: Homebrew) {
        val system = h.system ?: return
        if (state.value.hb.installing != null || !requireReady()) return
        state.update { it.copy(hb = it.hb.copy(installing = h.slug, error = null)) }
        scope.launch {
            val tmp = File(context.cacheDir, "hb_${System.currentTimeMillis()}.rom")
            try {
                val dest = "${romDir(system)}/${HomebrewHub.fileName(h)}"
                // Une cartouche de ces consoles ne dépasse pas 32 Mo.
                val code = http.fetchToFile(h.fileUrl, tmp, 33L * 1024 * 1024)
                val why = when {
                    code == -1 -> "fichier trop gros pour une cartouche"
                    code == -2 -> "le téléchargement s'est coupé, réessaie"
                    code == -3 -> "pas de réponse de Homebrew Hub, vérifie la connexion"
                    code != 200 -> "Homebrew Hub ne donne pas ce fichier (réponse $code)"
                    !Cmd.validPath(dest) -> "nom de fichier refusé"
                    !shizuku.exec("mkdir -p ${Cmd.quote(dest.substringBeforeLast('/'))}").ok -> "impossible de créer le dossier ${dest.substringBeforeLast('/')}"
                    else -> shizuku.exec("cat > ${Cmd.quote(dest)}", stdin = tmp).let { r -> if (r.ok) null else "copie refusée dans ${dest.substringBeforeLast('/')} (${r.output.trim().take(120).ifEmpty { "code ${r.exitCode}" }})" }
                }
                if (why == null) {
                    val map = state.value.hbInstalled + (h.slug to dest)
                    saveMap("homebrew", map)
                    state.update { it.copy(hbInstalled = map) }
                    remember("Homebrew « ${h.title} » rangé dans ${RomSystems.label(system)}")
                    vm.library.rescanSoon()
                } else {
                    state.update { it.copy(hb = it.hb.copy(error = "« ${h.title} » : $why.")) }
                    remember("Homebrew « ${h.title} » : $why", true)
                }
            } catch (c: CancellationException) { throw c } catch (x: Exception) {
                state.update { it.copy(hb = it.hb.copy(error = "« ${h.title} » : ${x.message}")) }
            } finally {
                tmp.delete()
                state.update { it.copy(hb = it.hb.copy(installing = null)) }
            }
        }
    }

    /** Retire un homebrew installé par l'appli (son fichier seulement). */
    fun hbRemove(slug: String) {
        val path = state.value.hbInstalled[slug] ?: return
        if (!requireReady() || !Cmd.validPath(path)) return
        scope.launch {
            attempt { shizuku.exec("rm -f ${Cmd.quote(path)}") }
            val map = state.value.hbInstalled - slug
            saveMap("homebrew", map)
            // Le jeu disparaît tout de suite de la liste ; la relecture confirme ensuite.
            state.update { it.copy(hbInstalled = map, library = it.library.filter { g -> g.path != path }) }
            vm.library.rescanSoon()
        }
    }

}
