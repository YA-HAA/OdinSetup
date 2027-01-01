package app.odinsetup.catalog

import kotlinx.serialization.builtins.ListSerializer
import java.net.URI

/** Point d'entrée : choisit la bonne stratégie selon la source déclarée dans le pack. */
class ReleaseResolver(http: Http, abis: List<String>) {
    private val forge = ForgeResolver(http, abis)
    private val html = HtmlResolver(http, abis)

    suspend fun resolve(entry: CatalogEntry): ResolvedRelease {
        if (!entry.installable) throw ResolveException("${entry.name} : suivi seul, pas d'APK à installer.")
        return when (entry.app.overrideSource?.lowercase()) {
            "html" -> html.resolve(entry)
            "gitlab" -> forge.resolveGitLab(entry)
            else -> forge.resolve(entry) // GitHub, Codeberg, Gitea/Forgejo
        }
    }
}

// ---------------------------------------------------------------------------------------------
// GitHub + Gitea/Forgejo (Codeberg…) : même forme de JSON pour les releases.
// ---------------------------------------------------------------------------------------------

internal class ForgeResolver(private val http: Http, private val abis: List<String>) {

    suspend fun resolve(entry: CatalogEntry): ResolvedRelease {
        val uri = URI(entry.app.url)
        val parts = uri.path.trim('/').split('/')
        if (parts.size < 2) throw ResolveException("URL de dépôt invalide : ${entry.app.url}")
        val owner = parts[0]
        val repo = parts[1].removeSuffix(".git")
        val isGithub = uri.host.equals("github.com", ignoreCase = true)
        val base = if (isGithub) "https://api.github.com/repos/$owner/$repo"
        else "https://${uri.host}/api/v1/repos/$owner/$repo"
        val listUrl = if (isGithub) "$base/releases?per_page=30" else "$base/releases?limit=30"
        val s = entry.settings

        if (!s.includePrereleases) {
            fetchOne("$base/releases/latest")?.let { latest -> pick(listOf(latest), entry)?.let { return it } }
            if (!s.fallbackToOlderReleases) {
                throw ResolveException("${entry.name} : la dernière release n'a pas d'APK compatible.")
            }
        }
        val all = fetchList(listUrl)
        return pick(all, entry)
            ?: throw ResolveException("${entry.name} : aucun APK compatible (arm64) trouvé dans les releases.")
    }

    /** GitLab : les fichiers d'une version sont des « liens », et certains auteurs ne les mettent que dans le texte de la version. */
    suspend fun resolveGitLab(entry: CatalogEntry): ResolvedRelease {
        val uri = URI(entry.app.url)
        val path = uri.path.trim('/').removeSuffix(".git")
        if (path.count { it == '/' } < 1) throw ResolveException("URL de dépôt invalide : ${entry.app.url}")
        val project = java.net.URLEncoder.encode(path, "UTF-8")
        val r = http.get("https://${uri.host}/api/v4/projects/$project/releases?per_page=20")
        if (r.code !in 200..299) throw ResolveException("HTTP ${r.code} pour ${entry.app.url}")
        return pick(GitLabReleases.parse(r.body, "https://${uri.host}/$path"), entry)
            ?: throw ResolveException("${entry.name} : aucun APK compatible (arm64) trouvé dans les releases.")
    }

    private suspend fun fetchOne(url: String): ForgeRelease? {
        val r = http.get(url)
        return when {
            r.code == 404 -> null
            r.code == 403 || r.code == 429 -> throw rateLimited()
            r.code !in 200..299 -> throw ResolveException("HTTP ${r.code} pour $url")
            else -> CatalogJson.decodeFromString(ForgeRelease.serializer(), r.body)
        }
    }

    private suspend fun fetchList(url: String): List<ForgeRelease> {
        val r = http.get(url)
        if (r.code == 403 || r.code == 429) throw rateLimited()
        if (r.code !in 200..299) throw ResolveException("HTTP ${r.code} pour $url")
        return CatalogJson.decodeFromString(ListSerializer(ForgeRelease.serializer()), r.body)
    }

    private fun rateLimited() = ResolveException(
        "Limite de l'API atteinte (60 requêtes/heure sans jeton). Ajoute un jeton GitHub dans les réglages ou réessaie plus tard."
    )

    private fun pick(releases: List<ForgeRelease>, entry: CatalogEntry): ResolvedRelease? {
        val s = entry.settings
        val titleRx = s.filterReleaseTitlesByRegEx.takeIf { it.isNotBlank() }?.let { Regex(it) }
        for (r in releases) {
            if (r.draft) continue
            if (r.prerelease && !s.includePrereleases) continue
            if (titleRx != null && !titleRx.containsMatchIn(r.name ?: r.tagName)) continue
            val assets = r.assets.map {
                Asset(
                    name = it.name,
                    url = it.url,
                    size = it.size,
                    sha256 = it.digest?.takeIf { d -> d.startsWith("sha256:") }
                        ?.removePrefix("sha256:")?.takeIf { h -> h.length == 64 },
                )
            }
            val ranked = ApkSelector.ranked(assets, s, entry.app.preferredApkIndex, abis)
            val asset = ranked.firstOrNull() ?: continue
            val raw = if (s.releaseTitleAsVersion) (r.name ?: r.tagName) else r.tagName
            val version = Versions.extract(raw, s) ?: Versions.normalize(raw)
            return ResolvedRelease(version, r.tagName, asset, r.prerelease, ranked.drop(1).take(4))
        }
        return null
    }
}

/** Versions d'un projet GitLab, ramenées à la forme de celles de GitHub. */
internal object GitLabReleases {
    private val mdLink = Regex("\\[([^\\]]+)\\]\\(([^)\\s]+\\.apk)\\)")

    fun parse(json: String, projectUrl: String): List<ForgeRelease> {
        val arr = kotlinx.serialization.json.Json.parseToJsonElement(json) as? kotlinx.serialization.json.JsonArray ?: return emptyList()
        fun str(o: kotlinx.serialization.json.JsonObject, k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
        return arr.mapNotNull { it as? kotlinx.serialization.json.JsonObject }.mapNotNull { o ->
            val tag = str(o, "tag_name") ?: return@mapNotNull null
            val links = ((o["assets"] as? kotlinx.serialization.json.JsonObject)?.get("links") as? kotlinx.serialization.json.JsonArray).orEmpty()
                .mapNotNull { it as? kotlinx.serialization.json.JsonObject }.mapNotNull { l ->
                    val url = str(l, "direct_asset_url") ?: str(l, "url") ?: return@mapNotNull null
                    val name = str(l, "name").orEmpty().let { n -> if (n.endsWith(".apk", true)) n else url.substringBefore('?').substringAfterLast('/') }
                    ForgeAsset(name = name, url = url)
                }
            val inText = mdLink.findAll(str(o, "description").orEmpty()).map { m ->
                val u = m.groupValues[2]
                ForgeAsset(name = u.substringAfterLast('/'), url = if (u.startsWith("/")) projectUrl.trimEnd('/') + u else u)
            }.toList()
            ForgeRelease(tagName = tag, name = str(o, "name"), assets = (links + inText).filter { it.url.startsWith("https://") }.distinctBy { it.url })
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Pages web (Dolphin, PPSSPP, RetroArch, DuckStation, ScummVM, Eden, Play!, PokeDaisy)
// Reproduit la logique "HTML" d'Obtainium : liens intermédiaires, regex de filtre, tri naturel.
// À valider sur le terrain : ces sites changent leur HTML sans prévenir.
// ---------------------------------------------------------------------------------------------

internal data class Link(val url: String, val text: String)

internal object Links {
    private val anchor = Regex(
        """<a\s[^>]*?href\s*=\s*["']([^"']+)["'][^>]*>(.*?)</a>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val bare = Regex("""https?://[^\s"'<>\\)]+""")
    private val tags = Regex("<[^>]+>")
    private val chunks = Regex("""\d+|\D+""")

    fun extract(body: String, baseUrl: String): List<Link> {
        val out = LinkedHashMap<String, Link>()
        fun add(raw: String, text: String) {
            val href = raw.replace("&amp;", "&").trim()
            val abs = runCatching { URI(baseUrl).resolve(href).toString() }.getOrNull() ?: return
            if (abs.startsWith("https://")) out.putIfAbsent(abs, Link(abs, text))
        }
        anchor.findAll(body).forEach { add(it.groupValues[1], tags.replace(it.groupValues[2], "").trim()) }
        bare.findAll(body).forEach { add(it.value, "") } // JSON, scripts, texte brut (ex. Eden)
        return out.values.toList()
    }

    val natural = Comparator<String> { a, b ->
        val ca = chunks.findAll(a).map { it.value }.toList()
        val cb = chunks.findAll(b).map { it.value }.toList()
        for (i in 0 until minOf(ca.size, cb.size)) {
            val nx = ca[i].toBigIntegerOrNull()
            val ny = cb[i].toBigIntegerOrNull()
            val c = if (nx != null && ny != null) nx.compareTo(ny) else ca[i].compareTo(cb[i])
            if (c != 0) return@Comparator c
        }
        ca.size.compareTo(cb.size)
    }

    fun lastSegment(url: String): String = url.substringBefore('?').substringAfterLast('/')

    fun pick(
        links: List<Link>,
        regex: String,
        byText: Boolean,
        skipSort: Boolean,
        reverse: Boolean,
        byLastSegment: Boolean,
        requireApk: Boolean,
    ): Link? {
        var c = links
        if (regex.isNotBlank()) {
            val rx = Regex(regex)
            c = c.filter { rx.containsMatchIn(if (byText) it.text else it.url) }
        } else if (requireApk) {
            c = c.filter { it.url.substringBefore('?').endsWith(".apk", ignoreCase = true) }
        }
        if (skipSort) return c.firstOrNull()
        val key: (Link) -> String = { l -> if (byLastSegment) lastSegment(l.url) else l.url }
        val sorted = c.sortedWith(compareBy(natural, key))
        return if (reverse) sorted.firstOrNull() else sorted.lastOrNull() // par défaut : la plus récente
    }
}

internal class HtmlResolver(private val http: Http, private val abis: List<String>) {

    suspend fun resolve(entry: CatalogEntry): ResolvedRelease {
        val s = entry.settings
        val headers = s.requestHeader.mapNotNull { h ->
            h.requestHeader.split(":", limit = 2).takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim() }
        }.toMap()

        var page = fetch(entry.app.url, headers)
        for (step in s.intermediateLink) {
            val next = Links.pick(
                Links.extract(page.body, page.finalUrl), step.customLinkFilterRegex, step.filterByLinkText,
                step.skipSort, step.reverseSort, step.sortByLastLinkSegment, requireApk = false,
            ) ?: throw ResolveException("${entry.name} : lien intermédiaire introuvable (la page a peut-être changé).")
            page = fetch(next.url, headers)
        }

        // 1) filtre du catalogue (ou .apk), 2) seulement ensuite l'architecture : sinon un zip Windows « arm64 »
        //    de la même page écarterait l'APK Android (bug vu sur PPSSPP et Eden).
        val chosen = chooseApk(Links.extract(page.body, page.finalUrl), s, abis)
            ?: throw ResolveException("${entry.name} : aucun lien APK trouvé sur ${entry.app.url}.")

        // La version se lit d'abord dans le lien, sinon dans le texte de la page.
        val version = Versions.extract(chosen.url, s) ?: Versions.extract(page.body, s) ?: ""
        val name = Links.lastSegment(chosen.url)
        return ResolvedRelease(version, version, Asset(name, chosen.url))
    }

    companion object {
        fun chooseApk(all: List<Link>, s: SourceSettings, abis: List<String>): Link? {
            val apkLinks = if (s.customLinkFilterRegex.isNotBlank()) {
                val rx = Regex(s.customLinkFilterRegex)
                all.filter { rx.containsMatchIn(it.url) }
            } else {
                all.filter { it.url.substringBefore('?').endsWith(".apk", ignoreCase = true) }
            }
            val candidates = if (s.autoApkFilterByArch) {
                val archOk = ApkSelector.filterArch(
                    apkLinks.map { Asset(Links.lastSegment(it.url), it.url) }, abis,
                ).map { it.url }.toSet()
                apkLinks.filter { it.url in archOk }
            } else apkLinks
            return Links.pick(
                candidates, "", false, s.skipSort, s.reverseSort, s.sortByLastLinkSegment,
                requireApk = s.customLinkFilterRegex.isBlank(),
            )
        }
    }

    private suspend fun fetch(url: String, headers: Map<String, String>): Http.Response {
        val r = http.get(url, headers)
        if (r.code !in 200..299) throw ResolveException("HTTP ${r.code} pour $url")
        return r
    }
}
