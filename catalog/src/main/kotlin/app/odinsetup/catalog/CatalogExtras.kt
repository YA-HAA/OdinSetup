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
    const val PEANUTS = "extra.peanutsnative"

    /** FullDex, Recompa et Peanuts Native, puis les ports de [PortCatalog] (dont Ship of Harkinian et 2 Ship 2 Harkinian). */
    private val own: List<ObtainiumApp> = listOf(
        gh(FULLDEX, "FullDex (Pokémon DS/3DS en 16:9)", "mamesj/fulldex", "android"),
        gh(RECOMPA, "Recompa (catalogue de ports natifs)", "kalasyan/recompa"),
        // Jeux Switch recompilés en natif (pas un émulateur). Demande tes propres clés, firmware et jeux ; Android 13+, Snapdragon, 12 Go de RAM.
        gh(PEANUTS, "Peanuts Native (jeux Switch en natif)", "igawa6/peanuts-native"),
    )
    val apps: List<ObtainiumApp> get() = own + PortCatalog.apps

    /** Entrées dont le nom de paquet n'est pas connu d'avance : il est retenu à la première installation. */
    val learnable: Set<String> get() = setOf(FULLDEX, PEANUTS) + PortCatalog.byId.keys

    /** Vrai si le paquet de cette entrée s'apprend à l'installation : les ports ci-dessus et les dépôts ajoutés par l'utilisateur. */
    fun isLearnable(id: String): Boolean = id in learnable || isCustom(id)

    val learned = ConcurrentHashMap<String, String>()
    @Volatile var onLearn: (String, String) -> Unit = { _, _ -> }
    @Volatile private var onForget: (String) -> Unit = { }

    // ---- Dépôts ajoutés par l'utilisateur (Découvrir › Listes GitHub) : chacun devient une appli du catalogue, rangée dans « Mes dépôts ». ----

    const val CUSTOM_PREFIX = "perso."
    private const val CUSTOM_KEY = "custom_repos"
    private val custom = java.util.concurrent.CopyOnWriteArrayList<ObtainiumApp>()
    @Volatile private var saveCustom: (List<String>) -> Unit = { }

    /** Les applis que l'utilisateur a ajoutées lui-même, sous la forme du catalogue. */
    val customApps: List<ObtainiumApp> get() = custom.toList()

    fun isCustom(id: String): Boolean = id.startsWith(CUSTOM_PREFIX)

    /** Identifiant stable d'un dépôt ajouté par l'utilisateur (ce n'est pas un nom de paquet : le vrai paquet est appris ou choisi ensuite). */
    fun customId(ref: RepoRef): String = CUSTOM_PREFIX + ref.key.lowercase().replace(Regex("[^a-z0-9]+"), "_")

    private fun customApp(ref: RepoRef, apkFilter: String) = ObtainiumApp(
        id = customId(ref), name = ref.name, url = ref.pageUrl, author = ref.owner, categories = listOf("Perso"),
        overrideSource = if (ref.host == "codeberg.org") "Codeberg" else "GitHub",
        additionalSettings = CatalogJson.encodeToString(SourceSettings.serializer(), SourceSettings(apkFilterRegEx = apkFilter, autoApkFilterByArch = true)),
    )

    /** Ajoute (ou remplace) un dépôt de l'utilisateur. [apkFilter] : expression qui choisit le bon APK quand le dépôt en publie plusieurs. */
    fun addCustom(ref: RepoRef, apkFilter: String = "") {
        custom.removeAll { it.id == customId(ref) }
        custom.add(customApp(ref, apkFilter))
        persistCustom()
    }

    /** Retire un dépôt de l'utilisateur et oublie l'appli qui lui était liée (l'appli elle-même n'est pas désinstallée). */
    fun removeCustom(ref: RepoRef) {
        val id = customId(ref)
        if (custom.removeAll { it.id == id }) persistCustom()
        unlink(id)
    }

    private fun persistCustom() = saveCustom(custom.map { app ->
        val filter = SourceSettings.parse(app.additionalSettings).apkFilterRegEx
        app.url.removePrefix("https://") + "\t" + filter
    })

    /** Relie une entrée à une appli déjà installée (choisie par l'utilisateur), ou change ce lien. */
    fun link(id: String, pkg: String) { learned[id] = pkg; onLearn(id, pkg) }

    fun unlink(id: String) { if (learned.remove(id) != null) onForget(id) }

    /** Recharge les paquets retenus et les dépôts de l'utilisateur, et les enregistre dans les préférences partagées de l'appli. */
    fun bind(prefs: android.content.SharedPreferences) {
        prefs.all.forEach { (k, v) -> if (k.startsWith("pkg_") && v is String) learned[k.removePrefix("pkg_")] = v }
        onLearn = { id, pkg -> prefs.edit().putString("pkg_$id", pkg).apply() }
        onForget = { id -> prefs.edit().remove("pkg_$id").apply() }
        saveCustom = { lines -> prefs.edit().putString(CUSTOM_KEY, lines.joinToString("\n")).apply() }
        val saved = prefs.getString(CUSTOM_KEY, "").orEmpty().lines().mapNotNull { line ->
            val parts = line.split('\t')
            Repos.parse(parts[0])?.let { customApp(it, parts.getOrElse(1) { "" }) }
        }
        custom.clear(); custom.addAll(saved.distinctBy { it.id })
        InstalledTags.bind(prefs)
    }

    fun learn(id: String, pkg: String) { if (learned.put(id, pkg) != pkg) onLearn(id, pkg) }

    // Presets (ids du pack ; ceux absents du catalogue chargé sont ignorés)
    val retroOnly: List<String> get() = ConsoleMap.odinPortalPreset - "de.langerhans.odintools"
    val streamingAndPorts: List<String> = listOf("com.limelight.noir", RECOMPA, FULLDEX, SOH, TWOSHIP)
    val fullPortal: List<String> get() = ConsoleMap.odinPortalPreset + listOf("com.limelight.noir", FULLDEX, RECOMPA)
}

/**
 * L'APK téléchargé est-il bien celui attendu ? Paquet connu : il doit correspondre. Paquet à apprendre : on accepte un nom
 * valide qui n'appartient à aucune autre entrée (Android refuse de toute façon de remplacer une appli signée autrement).
 */
fun CatalogEntry.acceptsPackage(pkg: String?, others: Collection<CatalogEntry> = emptyList()): Boolean {
    if (pkg == null) return false
    if (pkg in packageCandidates) return true
    if (!CatalogExtras.isLearnable(id) || CatalogExtras.learned[id] != null) return false
    if (pkg == "app.odinsetup" || !Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$").matches(pkg)) return false
    if (others.any { it.id != id && pkg in it.packageCandidates }) return false
    CatalogExtras.learn(id, pkg)
    return true
}

/**
 * Certaines applis gardent le même nom de version entre deux releases (tag « 1.1.2P1 », appli « 1.1.2 ») : la comparaison
 * dirait « mise à jour disponible » pour toujours. On retient donc la release installée par l'appli.
 */
object InstalledTags {
    private val seen = ConcurrentHashMap<String, String>()
    @Volatile private var save: (String, String) -> Unit = { _, _ -> }

    fun bind(prefs: android.content.SharedPreferences) {
        prefs.all.forEach { (k, v) -> if (k.startsWith("tag_") && v is String) seen[k.removePrefix("tag_")] = v }
        save = { id, v -> prefs.edit().putString("tag_$id", v).apply() }
    }

    /** À appeler après une installation réussie de la release [remote] ; [local] = version lue ensuite sur l'appareil. */
    fun mark(id: String, local: String?, remote: String) {
        if (local == null) return
        val v = "$local|$remote"
        if (seen.put(id, v) != v) save(id, v)
    }

    fun isCurrent(id: String, local: String, remote: String): Boolean = seen[id] == "$local|$remote"

    fun state(id: String, local: String, remote: String): UpdateState =
        if (isCurrent(id, local, remote)) UpdateState.UP_TO_DATE else Versions.state(local, remote)
}

/** Dernières erreurs des onglets Émulateurs et Mes applis, horodatées, pour le diagnostic. */
object RecentErrors {
    private val lines = java.util.concurrent.ConcurrentLinkedDeque<String>()

    fun add(text: String?) {
        if (text.isNullOrBlank()) return
        val t = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.FRANCE).format(java.util.Date())
        lines.addLast("$t  $text")
        while (lines.size > 40) lines.pollFirst()
    }

    fun snapshot(): List<String> = lines.toList()
}
