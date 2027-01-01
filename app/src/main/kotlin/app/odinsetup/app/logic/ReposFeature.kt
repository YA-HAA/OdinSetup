package app.odinsetup.app.logic

import app.odinsetup.app.*
import app.odinsetup.catalog.CatalogExtras
import app.odinsetup.catalog.RepoRef
import app.odinsetup.catalog.Repos
import app.odinsetup.util.attempt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Dépôts GitHub suivis et applis reliées. */
class ReposFeature(vm: AppViewModel) : Feature(vm) {
    internal fun saveFollowed(list: List<Followed>) {
        prefs.setLines("followed", list.map { "${it.key}\t${it.seen}\t${it.latest}\t${it.checkedAt}" })
        state.update { it.copy(followed = list) }
    }

    private suspend fun latestOf(ref: RepoRef): Result<String?> = attempt {
        val r = http.get(ref.latestUrl)
        when {
            r.code == 404 -> null
            r.code == 403 || r.code == 429 -> throw IllegalStateException("limite de demandes atteinte, réessaie plus tard")
            r.code !in 200..299 -> throw IllegalStateException("réponse ${r.code}")
            else -> Repos.latestTag(r.body)
        }
    }

    /** Suit un dépôt (« auteur/depot » ou son adresse) : l'appli retient sa dernière version et signalera la suivante. */
    fun followRepo(input: String) {
        val ref = Repos.parse(input)
        if (ref == null) { state.update { it.copy(reposMsg = "Dépôt non reconnu. Écris « auteur/depot » ou colle son adresse GitHub ou Codeberg.") }; return }
        if (state.value.followed.any { it.key == ref.key }) { state.update { it.copy(reposMsg = "${ref.label} est déjà suivi.") }; return }
        if (state.value.reposBusy) return
        state.update { it.copy(reposBusy = true, reposMsg = null) }
        scope.launch {
            val res = latestOf(ref)
            val msg = res.fold(
                { tag ->
                    if (tag == null) "${ref.label} ne publie pas de versions : il n'y a rien à suivre. Tu peux toujours ouvrir sa page."
                    else {
                        saveFollowed(state.value.followed + Followed(ref.key, tag, tag, System.currentTimeMillis()))
                        // Un dépôt que tu ajoutes toi-même devient aussi une appli du catalogue : on peut l'installer d'ici ou le relier à une appli déjà là.
                        if (Repos.curated.none { it.ref.key == ref.key }) { CatalogExtras.addCustom(ref); vm.catalogue.loadEmulators() }
                        "${ref.label} suivi. Dernière version : $tag."
                    }
                },
                { e -> "${ref.label} : ${e.message ?: "pas de réponse"}." },
            )
            state.update { it.copy(reposBusy = false, reposMsg = msg) }
        }
    }

    /** Les dépôts que l'utilisateur avait ajoutés avant que l'appli sache les relier à une appli deviennent eux aussi des applis du catalogue. */
    fun adoptOwnRepos() {
        val curated = Repos.curated.map { it.ref.key }.toSet()
        val known = CatalogExtras.customApps.map { it.id }.toSet()
        readFollowed(prefs).filter { it.key !in curated }.mapNotNull { Repos.parse(it.key) }
            .filter { CatalogExtras.customId(it) !in known }.forEach { CatalogExtras.addCustom(it) }
    }

    fun unfollowRepo(key: String) {
        saveFollowed(state.value.followed.filter { it.key != key })
        Repos.parse(key)?.let { ref ->
            if (CatalogExtras.customApps.any { it.id == CatalogExtras.customId(ref) }) { CatalogExtras.removeCustom(ref); scope.launch { vm.catalogue.loadEmulators() } }
        }
    }

    /** Liste les applis installées par l'utilisateur (hors système), pour choisir celle qu'on relie à un dépôt. */
    fun loadUserApps() {
        scope.launch {
            val list = withContext(Dispatchers.IO) {
                val pm = context.packageManager
                attempt {
                    @Suppress("DEPRECATION") pm.getInstalledApplications(0)
                        .filter { (it.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0 && it.packageName != "app.odinsetup" }
                        .map { pm.getApplicationLabel(it).toString() to it.packageName }.sortedBy { it.first.lowercase() }
                }.getOrDefault(emptyList())
            }
            state.update { it.copy(userApps = list) }
        }
    }

    /** Relie un dépôt ajouté par l'utilisateur à une appli déjà installée : l'appli connaît alors sa version et sait la mettre à jour depuis ce dépôt. */
    fun linkRepoApp(key: String, pkg: String?) {
        val ref = Repos.parse(key) ?: return
        val id = CatalogExtras.customId(ref)
        if (pkg == null) CatalogExtras.unlink(id) else CatalogExtras.link(id, pkg)
        scope.launch {
            vm.catalogue.loadEmulators()
            state.update { it.copy(reposMsg = if (pkg == null) "${ref.label} n'est plus relié à une appli." else "${ref.label} est relié à $pkg.") }
        }
    }

    /** L'utilisateur a vu la nouvelle version : elle n'est plus signalée. */
    fun markRepoSeen(key: String) = saveFollowed(state.value.followed.map { if (it.key == key) it.copy(seen = it.latest) else it })

    /** Regarde si les dépôts suivis ont sorti une version. Sans [force], pas plus d'une fois toutes les six heures. */
    fun checkRepos(force: Boolean = false) {
        val list = state.value.followed
        if (list.isEmpty() || state.value.reposBusy) return
        val now = System.currentTimeMillis()
        if (!force && list.all { now - it.checkedAt < 6 * 3600_000L }) return
        state.update { it.copy(reposBusy = true, reposMsg = null) }
        scope.launch {
            var failed = 0
            val out = list.map { f ->
                val ref = Repos.parse(f.key) ?: return@map f
                latestOf(ref).fold({ tag -> f.copy(latest = tag ?: f.latest, checkedAt = now) }, { failed++; f })
            }
            saveFollowed(out)
            val fresh = out.count { it.isNew }
            state.update { it.copy(reposBusy = false, reposMsg = when { failed > 0 -> "$failed dépôt(s) n'ont pas répondu."; fresh > 0 -> "$fresh nouvelle(s) version(s)."; else -> "Rien de nouveau." }) }
        }
    }
}
