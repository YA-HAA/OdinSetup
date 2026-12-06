package app.odinsetup.catalog

/** Choix de l'APK à installer parmi les fichiers d'une release. Logique pure, testable sans Android. */
object ApkSelector {

    private val abiTokens: Map<String, List<String>> = mapOf(
        "arm64-v8a" to listOf("arm64", "aarch64", "v8a"),
        "armeabi-v7a" to listOf("armeabi", "armv7", "v7a", "arm32"),
        "x86_64" to listOf("x86_64", "x64", "amd64"),
        "x86" to listOf("x86", "i386", "i686"),
    )

    private fun abisOf(fileName: String): Set<String> {
        val n = fileName.lowercase()
        return abiTokens.filterValues { tokens -> tokens.any { n.contains(it) } }.keys
    }

    /**
     * Garde les fichiers de la première architecture supportée (ordre de [deviceAbis]).
     * Sinon, les fichiers "universels" (sans mention d'architecture). Sinon, tout.
     * Un arm64 écarte donc x86 et armeabi-v7a quand il existe.
     */
    fun filterArch(assets: List<Asset>, deviceAbis: List<String>): List<Asset> {
        if (assets.size <= 1) return assets
        for (abi in deviceAbis) {
            val matching = assets.filter { abi in abisOf(it.name) }
            if (matching.isNotEmpty()) return matching
        }
        return assets.filter { abisOf(it.name).isEmpty() }.ifEmpty { assets }
    }

    /** Variantes à nom de paquet maquillé (GameHub, DroidDeck…) ou APK annexes : jamais en premier. */
    private val variantRx = Regex("antutu|benchmark|ludashi|genshin|pubg|spoof", RegexOption.IGNORE_CASE)

    /** APK candidats, du meilleur au moins bon : le premier est celui qu'on installe, les suivants servent de repli. */
    fun ranked(
        assets: List<Asset>,
        settings: SourceSettings,
        preferredIndex: Int,
        deviceAbis: List<String>,
    ): List<Asset> {
        var c = assets.filter { it.name.substringBefore('?').endsWith(".apk", ignoreCase = true) }

        if (settings.apkFilterRegEx.isNotBlank()) {
            val rx = Regex(settings.apkFilterRegEx)
            c = c.filter { rx.containsMatchIn(it.name) != settings.invertApkFilter }
        }
        if (settings.autoApkFilterByArch) c = filterArch(c, deviceAbis)
        val pool = c

        // Préfère une build "release" à une build "debug" quand les deux existent.
        val release = c.filterNot { it.name.contains("debug", ignoreCase = true) }
        if (release.isNotEmpty()) c = release

        val plain = c.filterNot { variantRx.containsMatchIn(it.name) }
        if (plain.isNotEmpty()) c = plain

        val first = c.getOrNull(preferredIndex) ?: c.firstOrNull() ?: return emptyList()
        return listOf(first) + c.filter { it !== first } + pool.filter { it !in c }
    }

    fun select(
        assets: List<Asset>,
        settings: SourceSettings,
        preferredIndex: Int,
        deviceAbis: List<String>,
    ): Asset? = ranked(assets, settings, preferredIndex, deviceAbis).firstOrNull()
}
