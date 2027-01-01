package app.odinsetup.autosetup

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Dépose le diagnostic dans une issue du dépôt (privé) de l'appli, pour qu'il puisse être lu sans copier-coller.
 * Le jeton ne part que vers api.github.com. Le rapport est déjà expurgé (jetons, comptes) par DiagnosticsCollector.
 */
class DiagnosticUploader(private val client: OkHttpClient, private val token: String, private val repo: String = REPO) {
    sealed interface Result {
        data class Sent(val number: Int, val url: String) : Result
        data class Failed(val message: String) : Result
    }

    companion object {
        const val REPO = "YA-HAA/OdinSetup"
        const val CHUNK = 60_000 // limite GitHub : 65 536 caractères par message

        /** Découpe sur des fins de ligne pour rester sous la limite d'un message. */
        fun chunks(text: String, max: Int = CHUNK): List<String> {
            val out = mutableListOf<String>()
            val cur = StringBuilder()
            for (line in text.lineSequence()) {
                var l = line
                while (l.length > max) { if (cur.isNotEmpty()) { out += cur.toString(); cur.clear() }; out += l.take(max); l = l.drop(max) }
                if (cur.length + l.length + 1 > max) { out += cur.toString(); cur.clear() }
                cur.append(l).append('\n')
            }
            if (cur.isNotBlank()) out += cur.toString()
            return out
        }

        private val romExt = "nsp|xci|nsz|xcz|gb|gbc|gba|nds|3ds|cia|n64|z64|v64|nes|sfc|smc|md|gen|smd|sms|gg|pce|iso|rvz|gcm|gcz|ciso|wia|wbfs|wua|chd|cue|bin|img|gdi|cdi|m3u|pbp|cso|zip|7z|elf"
        /** Le dépôt est public : remplace les noms de fichiers de jeux (chemins, URI content://) par « jeu.ext » avant l'envoi. */
        fun scrubGameNames(s: String): String =
            Regex("(?i)((?:/|%2F|:)\\s?)([^/\\n'\"%]|%(?!2F)[0-9A-F]{2})+?(?<!\\()\\.($romExt)(?=$|[\\s'\")&?#,;])")
                .replace(s) { m -> m.groupValues[1] + "jeu." + m.groupValues[3].lowercase() }

        private fun fence(s: String) = "```\n" + s.replace("```", "'''") + "\n```"
    }

    private fun post(path: String, json: String): Pair<Int, String> {
        val req = Request.Builder().url("https://api.github.com/repos/$repo/$path")
            .header("Authorization", "Bearer $token").header("Accept", "application/vnd.github+json")
            .header("User-Agent", "OdinSetup/1.0")
            .post(json.toRequestBody("application/json".toMediaType())).build()
        return client.newCall(req).execute().use { it.code to it.body?.string().orEmpty() }
    }

    /** [attachments] : images (légende, JPEG en base64), une par commentaire ; chacune doit tenir sous la limite d'un message. */
    suspend fun send(title: String, note: String, report: String, attachments: List<Pair<String, String>> = emptyList()): Result = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext Result.Failed("Aucun jeton GitHub : colle-le dans Réglages (droit « Issues : lecture et écriture » sur le dépôt).")
        try {
            val parts = chunks(scrubGameNames(report))
            val head = (if (note.isNotBlank()) "Note : ${note.trim()}\n\n" else "") + fence(parts.firstOrNull().orEmpty())
            val (code, body) = post("issues", buildJsonObject { put("title", title.take(200)); put("body", head) }.toString())
            when (code) {
                201 -> Unit
                401 -> return@withContext Result.Failed("Jeton refusé (401) : il est faux ou expiré.")
                403, 404 -> return@withContext Result.Failed("Le jeton n'a pas le droit d'écrire des issues sur $repo ($code).")
                410 -> return@withContext Result.Failed("Les issues sont désactivées sur le dépôt : active-les dans Settings → Features.")
                else -> return@withContext Result.Failed("GitHub a répondu $code.")
            }
            val o = Json.parseToJsonElement(body).jsonObject
            val number = o["number"]!!.jsonPrimitive.content.toInt()
            val url = o["html_url"]!!.jsonPrimitive.content
            for (p in parts.drop(1)) post("issues/$number/comments", buildJsonObject { put("body", fence(p)) }.toString())
            // Une image par message, espacés : GitHub refuse les messages envoyés en rafale (19 captures sur 20 perdues sans cette pause).
            for ((label, b64) in attachments) if (b64.length <= CHUNK) {
                kotlinx.coroutines.delay(1400)
                val json = buildJsonObject { put("body", "Capture : $label\n" + fence(b64)) }.toString()
                if (post("issues/$number/comments", json).first !in 200..299) {
                    kotlinx.coroutines.delay(12_000)
                    post("issues/$number/comments", json)
                }
            }
            Result.Sent(number, url)
        } catch (e: Exception) {
            Result.Failed("Envoi impossible : ${e.message}")
        }
    }
}
