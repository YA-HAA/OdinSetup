package app.odinsetup.catalog

import java.util.concurrent.ConcurrentHashMap

/**
 * Applis ajoutées au pack communautaire (ports natifs, Pokémon). Dépôts vérifiés à la main ; aucune ne contient de jeu :
 * chaque port demande ta propre ROM.
 */
object CatalogExtras {
    private fun gh(id: String, name: String, repo: String, apkFilter: String = "") = ObtainiumApp(
        id = id, name = name, url = "https://github.com/$repo", author = repo.substringBefore('/'),
        categories = listOf("Ports"),
        additionalSettings = """{"apkFilterRegEx":"$apkFilter","autoApkFilterByArch":true}""",
    )

    const val FULLDEX = "extra.fulldex"
    const val RECOMPA = "io.github.kalasyan.recompa"
    const val SOH = "extra.shipofharkinian"
    const val TWOSHIP = "extra.2ship2harkinian"

    val apps: List<ObtainiumApp> = listOf(
        gh(FULLDEX, "FullDex (Pokémon DS/3DS en 16:9)", "mamesj/fulldex", "android"),
        gh(RECOMPA, "Recompa (catalogue de ports natifs)", "kalasyan/recompa"),
        gh(SOH, "Ship of Harkinian (Zelda OoT, port Android)", "Waterdish/Shipwright-Android"),
        gh(TWOSHIP, "2Ship2Harkinian (Zelda MM, port Android)", "Waterdish/2ship2harkinian-Android"),
    )

    /** Entrées dont le nom de paquet n'est pas connu d'avance : il est retenu à la première installation. */
    val learnable: Set<String> = setOf(FULLDEX, SOH, TWOSHIP)

    val learned = ConcurrentHashMap<String, String>()
    @Volatile var onLearn: (String, String) -> Unit = { _, _ -> }

    /** Recharge les paquets retenus et les enregistre dans les préférences partagées de l'appli. */
    fun bind(prefs: android.content.SharedPreferences) {
        prefs.all.forEach { (k, v) -> if (k.startsWith("pkg_") && v is String) learned[k.removePrefix("pkg_")] = v }
        onLearn = { id, pkg -> prefs.edit().putString("pkg_$id", pkg).apply() }
    }

    fun learn(id: String, pkg: String) { if (learned.put(id, pkg) != pkg) onLearn(id, pkg) }

    // Presets (ids du pack ; ceux absents du catalogue chargé sont ignorés)
    val retroOnly: List<String> get() = ConsoleMap.odinPortalPreset - "de.langerhans.odintools"
    val streamingAndPorts: List<String> = listOf("com.limelight.noir", "com.limelight", RECOMPA, FULLDEX, SOH, TWOSHIP)
    val fullPortal: List<String> get() = ConsoleMap.odinPortalPreset + listOf("com.limelight.noir", FULLDEX, RECOMPA)
}

/**
 * L'APK téléchargé est-il bien celui attendu ? Paquet connu : il doit correspondre. Paquet à apprendre : on accepte un nom
 * valide qui n'appartient à aucune autre entrée (Android refuse de toute façon de remplacer une appli signée autrement).
 */
fun CatalogEntry.acceptsPackage(pkg: String?, others: Collection<CatalogEntry> = emptyList()): Boolean {
    if (pkg == null) return false
    if (pkg in packageCandidates) return true
    if (id !in CatalogExtras.learnable || CatalogExtras.learned[id] != null) return false
    if (pkg == "app.odinsetup" || !Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$").matches(pkg)) return false
    if (others.any { it.id != id && pkg in it.packageCandidates }) return false
    CatalogExtras.learn(id, pkg)
    return true
}
