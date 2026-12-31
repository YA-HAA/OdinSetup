package app.odinsetup.catalog

/**
 * Un port natif : un jeu refait (recompilation, décompilation ou portage) pour tourner sans émulateur.
 * [system] : dossier de jeux où chercher le fichier du jeu d'origine (« n64 », « psx »…), vide s'il n'y en a pas (jeux PC).
 * [keywords] : mots du titre qui reconnaissent ce fichier, en minuscules et sans accents. [pkg] : nom de paquet connu, vide sinon.
 */
data class PortInfo(
    val id: String, val name: String, val game: String, val system: String, val repo: String,
    val keywords: List<String>, val pkg: String = "", val needs: String = "",
) {
    val url: String get() = "https://github.com/$repo"
}

/**
 * Ports proposés dans l'onglet Ports. Chaque entrée pointe vers le dépôt de son auteur : l'appli est téléchargée là, nulle part ailleurs.
 * Aucun de ces ports ne contient le jeu : chacun demande ta propre copie du jeu d'origine.
 * Sélection reprise du pack Obtainium « Recomp-Decomp » de BBoi34 (ports testés à la manette), une ligne par port.
 */
object PortCatalog {
    private fun port(id: String, name: String, game: String, system: String, repo: String, keywords: String, pkg: String = "", needs: String = "") =
        PortInfo(id, name, game, system, repo, keywords.split('|').map { it.trim() }.filter { it.isNotEmpty() }, pkg, needs)

    val all: List<PortInfo> = listOf(
        port("extra.shipofharkinian", "Ship of Harkinian", "Zelda : Ocarina of Time", "n64", "Waterdish/Shipwright-Android", "ocarina"),
        port("extra.2ship2harkinian", "2Ship2Harkinian", "Zelda : Majora's Mask", "n64", "Waterdish/2ship2harkinian-Android", "majora"),
        port("extra.spaghettikart", "SpaghettiKart", "Mario Kart 64", "n64", "izzy2lost/SpaghettiKart", "mario kart 64"),
        port("extra.starship", "Starship", "Star Fox 64", "n64", "izzy2lost/Starship", "star fox 64|starfox 64|lylat wars"),
        port("extra.ghostship", "Ghostship", "Super Mario 64", "n64", "izzy2lost/Ghostship", "super mario 64"),
        port("extra.perfectdark", "Perfect Dark", "Perfect Dark", "n64", "izzy2lost/perfect_dark", "perfect dark"),
        port("extra.battleship", "BattleShip", "Super Smash Bros.", "n64", "JRickey/BattleShip", "smash bros"),
        port("extra.banjorecomp", "Banjo Recomp", "Banjo-Kazooie", "n64", "AurelioB/BanjoRecomp-Android", "banjo-kazooie|banjo kazooie"),
        port("extra.goemon64", "Goemon 64 Recomp", "Mystical Ninja Starring Goemon", "n64", "ogdanimal/Goemon64Recomp-Android", "goemon|mystical ninja"),
        port("extra.harvestmoon64", "Harvest Moon 64 Recomp", "Harvest Moon 64", "n64", "igawa6/HarvestMoon64Recomp", "harvest moon 64"),
        port("extra.cvlod", "Castlevania LoD Recomp", "Castlevania : Legacy of Darkness", "n64", "sergiomanzur/cvlod_recomp", "legacy of darkness"),
        port("extra.symphony", "Symphony Recomp", "Castlevania : Symphony of the Night", "psx", "sergiomanzur/SymphonyRecomp", "symphony of the night"),
        port("extra.crash", "Crash Bandicoot", "Crash Bandicoot", "psx", "Matteo842/CrashBandicoot-Launcher", "crash bandicoot"),
        port("extra.ctr", "CTR natif", "Crash Team Racing", "psx", "Simon358/ctr-native-android", "crash team racing"),
        port("extra.silenthill", "Silent Hill", "Silent Hill", "psx", "SlickAmogus/silent-hill-decomp", "silent hill"),
        port("extra.supermetroid", "Super Metroid", "Super Metroid", "snes", "Raekwon1603/super_metroid-android", "super metroid"),
        port("extra.zelda3", "Zelda 3", "Zelda : A Link to the Past", "snes", "samyost1/zelda3-android", "link to the past"),
        port("extra.minishcap", "The Minish Cap", "Zelda : The Minish Cap", "gba", "samyost1/tmc-android", "minish cap"),
        port("extra.pokemongen1", "Pokémon Gen 1 Recomp", "Pokémon Rouge et Bleu", "gb", "bryanthaboi/gen1recomp", "pokemon red|pokemon blue|pokemon rouge|pokemon bleu|pokemon - version rouge|pokemon - version bleue|pokemon - red|pokemon - blue"),
        port("extra.pokemongen2", "Gen 2 Recomped", "Pokémon Or, Argent et Cristal", "gbc", "UNDERdecoded/Gen2Recomped", "pokemon gold|pokemon silver|pokemon crystal|pokemon or|pokemon argent|pokemon cristal|pokemon - version or|pokemon - version argent|pokemon - version cristal|pokemon - gold|pokemon - silver|pokemon - crystal"),
        port("extra.dusklight", "Dusklight", "Zelda : Twilight Princess", "gc", "TwilitRealm/dusklight", "twilight princess"),
        port("extra.kartpad", "KartPad", "Mario Kart Wii", "wii", "chrissotraidis/kartpad", "mario kart wii"),
        port("extra.devilutionx", "DevilutionX", "Diablo", "", "diasurgical/DevilutionX", "", needs = "le fichier DIABDAT.MPQ de ta copie de Diablo"),
        port("extra.openmw", "OpenMW", "The Elder Scrolls III : Morrowind", "", "xyzz/openmw-android", "", needs = "le dossier « Data Files » de ta copie de Morrowind"),
        port("extra.simpsons", "The Simpsons : Hit & Run", "The Simpsons : Hit & Run", "", "Carlox33/The-Simpsons-Hit-and-Run-Android", "", needs = "les fichiers de ta copie PC du jeu"),
    )

    val byId: Map<String, PortInfo> = all.associateBy { it.id }

    /** Les mêmes ports au format du catalogue : installés et mis à jour par le circuit habituel (version, empreinte, paquet). */
    val apps: List<ObtainiumApp> = all.map { p ->
        ObtainiumApp(
            id = p.id, name = "${p.name} (${p.game})", url = p.url, author = p.repo.substringBefore('/'),
            categories = listOf("Ports"), additionalSettings = """{"apkFilterRegEx":"","autoApkFilterByArch":true}""",
        )
    }

    private fun fold(s: String): String = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    /** Le nom de fichier (sans dossier) est-il le jeu d'origine de ce port ? */
    fun matches(p: PortInfo, system: String, fileName: String): Boolean {
        if (p.system.isEmpty() || p.keywords.isEmpty() || system != p.system) return false
        val name = fold(fileName)
        return p.keywords.any { it in name }
    }
}
