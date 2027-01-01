package app.odinsetup.catalog

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Décodeur commun : le pack Obtainium contient des clés que l'on ignore et des valeurs parfois nulles. */
internal val CatalogJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    isLenient = true
    explicitNulls = false
}

// ---------------------------------------------------------------------------------------------
// Format d'export Obtainium (obtainium-emulation-pack-latest.json) : { "apps": [...], "settings": {...} }
// ---------------------------------------------------------------------------------------------

@Serializable
data class ObtainiumPack(val apps: List<ObtainiumApp> = emptyList())

@Serializable
data class ObtainiumApp(
    val id: String,
    val name: String,
    val url: String,
    val author: String = "",
    val categories: List<String> = emptyList(),
    /** "GitHub", "Codeberg", "HTML"… (absent = déduit de l'URL). */
    val overrideSource: String? = null,
    val preferredApkIndex: Int = 0,
    /** Chaîne JSON sérialisée : à décoder une seconde fois (voir [SourceSettings]). */
    val additionalSettings: String = "{}",
)

@Serializable
data class IntermediateLink(
    val customLinkFilterRegex: String = "",
    val filterByLinkText: Boolean = false,
    val skipSort: Boolean = false,
    val reverseSort: Boolean = false,
    val sortByLastLinkSegment: Boolean = false,
)

@Serializable
data class RequestHeader(val requestHeader: String = "")

/** Contenu décodé de [ObtainiumApp.additionalSettings]. Seuls les champs utiles sont lus. */
@Serializable
data class SourceSettings(
    val includePrereleases: Boolean = false,
    val fallbackToOlderReleases: Boolean = true,
    val filterReleaseTitlesByRegEx: String = "",
    val apkFilterRegEx: String = "",
    @SerialName("invertAPKFilter") val invertApkFilter: Boolean = false,
    val autoApkFilterByArch: Boolean = true,
    val trackOnly: Boolean = false,
    val versionExtractionRegEx: String = "",
    val matchGroupToUse: String = "",
    val releaseTitleAsVersion: Boolean = false,
    // Sources "HTML"
    val customLinkFilterRegex: String = "",
    val intermediateLink: List<IntermediateLink> = emptyList(),
    val skipSort: Boolean = false,
    val reverseSort: Boolean = false,
    val sortByLastLinkSegment: Boolean = false,
    val requestHeader: List<RequestHeader> = emptyList(),
) {
    companion object {
        fun parse(raw: String): SourceSettings =
            runCatching { CatalogJson.decodeFromString(SourceSettings.serializer(), raw.ifBlank { "{}" }) }
                .getOrDefault(SourceSettings())
    }
}

/** Entrée du catalogue prête à l'emploi : app brute + réglages décodés + classement par console. */
data class CatalogEntry(
    val app: ObtainiumApp,
    val settings: SourceSettings,
    val group: ConsoleGroup,
) {
    val id: String get() = app.id
    val name: String get() = app.name

    /** Les entrées "Track Only" suivent un dépôt (pilotes, listes…) sans fournir d'APK installable. */
    val installable: Boolean
        get() = !settings.trackOnly && "Track Only" !in app.categories

    /** Noms de paquet à tester pour savoir si l'app est installée. */
    val packageCandidates: List<String>
        get() = PackageAliases.byCatalogId[app.id] ?: CatalogExtras.learned[app.id]?.let { listOf(it) }
            // Port dont le paquet habituel est connu : il sert à reconnaître une installation faite ailleurs (le paquet réellement installé est retenu ensuite).
            ?: PortCatalog.byId[app.id]?.pkg?.takeIf { it.isNotEmpty() }?.let { listOf(it) } ?: listOf(app.id)
}

object PackageAliases {
    /**
     * Pour les sources HTML sans paquet connu, le pack met un identifiant numérique Obtainium
     * (ex. RetroArch = "487343354"). On teste alors les vrais noms de paquet.
     */
    val byCatalogId: Map<String, List<String>> = mapOf(
        "487343354" to listOf("com.retroarch.aarch64", "com.retroarch"),
        // Entrées dont l'APK porte un autre nom de paquet que l'identifiant du pack (lu dans les APK par tools/ci/check_emulators.py).
        "info.cemu.cemu" to listOf("info.cemu.cemu", "info.cemu.cemu.watermelonu", "info.cemu.cemu.debug"),
        "info.cemu.cemu.watermelonu" to listOf("info.cemu.cemu.watermelonu"),
        "xyz.aethersx2.tturnip" to listOf("xyz.aethersx2.tturnip", "xyz.aethersx2.cturnip"),
        "dev.eden.eden_nightly" to listOf("dev.eden.eden_emulator.nightly"),
        "emu.x360mobile.com" to listOf("emu.x360mobile.com", "emu.x360mobile.controller", "emu.x360.mobile"),
    )
}

// ---------------------------------------------------------------------------------------------
// Résultats de résolution
// ---------------------------------------------------------------------------------------------

data class Asset(
    val name: String,
    val url: String,
    val size: Long = 0,
    /** SHA-256 hexadécimal si la forge le fournit (champ "digest" de GitHub). */
    val sha256: String? = null,
)

data class ResolvedRelease(
    /** Version normalisée (sans "v" initial, après extraction par regex). */
    val version: String,
    val tag: String,
    val asset: Asset,
    val prerelease: Boolean = false,
    /** Autres APK de la même release, essayés si le premier n'est pas le bon paquet. */
    val alternatives: List<Asset> = emptyList(),
)

class ResolveException(message: String, cause: Throwable? = null) : Exception(message, cause)

// ---------------------------------------------------------------------------------------------
// JSON des forges (GitHub et Gitea/Forgejo/Codeberg partagent ces champs)
// ---------------------------------------------------------------------------------------------

@Serializable
internal data class ForgeAsset(
    val name: String = "",
    @SerialName("browser_download_url") val url: String = "",
    val size: Long = 0,
    val digest: String? = null,
)

@Serializable
internal data class ForgeRelease(
    @SerialName("tag_name") val tagName: String = "",
    val name: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<ForgeAsset> = emptyList(),
)
