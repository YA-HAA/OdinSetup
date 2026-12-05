package app.odinsetup.catalog

enum class UpdateState { UP_TO_DATE, UPDATE_AVAILABLE, DIFFERENT_UNKNOWN_ORDER }

object Versions {

    private val numbers = Regex("""\d+""")
    private val groupRef = Regex("""\$(\d+)""")

    fun normalize(v: String): String = v.trim().removePrefix("v").removePrefix("V")

    /**
     * Applique versionExtractionRegEx + matchGroupToUse (ex. "$1$3.$2$4$6$5" pour PPSSPP).
     * Retourne null si la regex est vide ou ne correspond pas.
     */
    fun extract(raw: String, settings: SourceSettings): String? {
        if (settings.versionExtractionRegEx.isBlank()) return null
        val m = runCatching { Regex(settings.versionExtractionRegEx).find(raw) }.getOrNull() ?: return null
        val template = settings.matchGroupToUse
        val out = if (template.isBlank()) {
            if (m.groupValues.size > 1) m.groupValues[1] else m.value
        } else {
            groupRef.replace(template) { r ->
                val i = r.groupValues[1].toInt()
                if (i < m.groups.size) m.groups[i]?.value.orEmpty() else ""
            }
        }
        return normalize(out).ifBlank { null }
    }

    /** Compare les suites de nombres des deux versions. Null si on ne peut pas conclure. */
    fun compare(a: String, b: String): Int? {
        val rawA = numbers.findAll(a).map { it.value.toLongOrNull() }.toList()
        val rawB = numbers.findAll(b).map { it.value.toLongOrNull() }.toList()
        if (rawA.any { it == null } || rawB.any { it == null }) return null
        val na = rawA.filterNotNull()
        val nb = rawB.filterNotNull()
        if (na.isEmpty() || nb.isEmpty()) return null
        // « 0.2.1 » (versionName) face à « 4527 » (numéro de build) : formats incomparables
        if ((na.size >= 2) != (nb.size >= 2)) return null
        for (i in 0 until maxOf(na.size, nb.size)) {
            val x = na.getOrElse(i) { 0 }
            val y = nb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        // mêmes chiffres, texte différent (« 2.0.1 GH », « 1.22.2_GIT », titre de release) : même version
        return if (na.size >= 2 || normalize(a).equals(normalize(b), ignoreCase = true)) 0 else null
    }

    /**
     * Les noms de version Android (versionName) et les tags de release n'ont pas toujours le même
     * format : dans le doute on le dit (DIFFERENT_UNKNOWN_ORDER) plutôt que d'annoncer une mise à jour.
     */
    fun state(installedVersionName: String, remoteVersion: String): UpdateState {
        if (remoteVersion.isBlank()) return UpdateState.DIFFERENT_UNKNOWN_ORDER
        if (normalize(installedVersionName).equals(normalize(remoteVersion), ignoreCase = true)) {
            return UpdateState.UP_TO_DATE
        }
        return when (val c = compare(installedVersionName, remoteVersion)) {
            null -> UpdateState.DIFFERENT_UNKNOWN_ORDER
            0 -> UpdateState.UP_TO_DATE
            else -> if (c < 0) UpdateState.UPDATE_AVAILABLE else UpdateState.UP_TO_DATE
        }
    }
}
