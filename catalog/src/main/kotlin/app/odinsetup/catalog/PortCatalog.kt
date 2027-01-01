package app.odinsetup.catalog

import kotlinx.serialization.Serializable

/**
 * Un port natif : un jeu refait (recompilation, décompilation ou portage) pour tourner sans émulateur.
 * [system] : dossier de jeux où chercher le fichier du jeu d'origine (« n64 », « psx »…), vide s'il n'y en a pas (jeux PC).
 * [keywords] : mots du titre qui reconnaissent ce fichier, en minuscules et sans accents. [pkg] : nom de paquet connu, vide sinon.
 * [added] : jour où il est entré dans la liste (AAAA-MM-JJ), pour le signaler comme nouveau pendant un mois.
 */
@Serializable
data class PortInfo(
    val id: String, val name: String, val game: String, val system: String = "", val repo: String,
    val keywords: List<String> = emptyList(), val pkg: String = "", val needs: String = "", val added: String = "",
) {
    val url: String get() = "https://github.com/$repo"
}

/**
 * Ports proposés dans l'onglet Ports. Chaque entrée pointe vers le dépôt de son auteur : l'appli est téléchargée là, nulle part ailleurs.
 * Aucun de ces ports ne contient le jeu : chacun demande ta propre copie du jeu d'origine.
 * La liste est un fichier du dépôt d'Odin Setup (lists/ports.json) : une copie est dans l'appli, la dernière version est relue en ligne
 * (voir [OnlineLists]). Sélection de départ reprise du pack Obtainium « Recomp-Decomp » de BBoi34.
 */
object PortCatalog {
    @Volatile var all: List<PortInfo> = OnlineLists.parsePorts(OnlineLists.bundled(OnlineLists.PORTS))
        private set
    @Volatile var byId: Map<String, PortInfo> = all.associateBy { it.id }
        private set
    /** Les mêmes ports au format du catalogue : installés et mis à jour par le circuit habituel (version, empreinte, paquet). */
    @Volatile var apps: List<ObtainiumApp> = all.map(::asApp)
        private set

    /** Remplace la liste par une version plus récente (déjà vérifiée par [OnlineLists]). */
    fun use(list: List<PortInfo>) {
        if (list.isEmpty()) return
        all = list; byId = list.associateBy { it.id }; apps = list.map(::asApp)
    }

    private fun asApp(p: PortInfo) = ObtainiumApp(
        id = p.id, name = "${p.name} (${p.game})", url = p.url, author = p.repo.substringBefore('/'),
        categories = listOf("Ports"), additionalSettings = """{"apkFilterRegEx":"","autoApkFilterByArch":true}""",
    )

    private fun fold(s: String): String = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    /** Le nom de fichier (sans dossier) est-il le jeu d'origine de ce port ? */
    fun matches(p: PortInfo, system: String, fileName: String): Boolean {
        if (p.system.isEmpty() || p.keywords.isEmpty() || system != p.system) return false
        val name = fold(fileName)
        return p.keywords.any { it in name }
    }
}
