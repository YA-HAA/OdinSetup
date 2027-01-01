package app.odinsetup.app.logic

import app.odinsetup.app.*
import app.odinsetup.autosetup.LanServer
import app.odinsetup.autosetup.TransferBundle
import app.odinsetup.booster.Cmd
import app.odinsetup.util.attempt
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.security.SecureRandom
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Copie du dossier Gaming et des réglages vers un autre appareil, sur le réseau local. */
class ShareFeature(vm: AppViewModel) : Feature(vm) {
    private var lanServer: LanServer? = null

    private var shareJob: Job? = null

    private fun wifiAddress(): InetAddress? = attempt {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }.sortedBy { if (it.name.startsWith("wlan")) 0 else 1 }
            .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>().firstOrNull { it.isSiteLocalAddress }
    }.getOrNull()

    /** Réglages d'Odin Setup écrits dans le dossier Gaming, pour partir avec lui. Aucun mot de passe, aucune clé. */
    private fun transferBundle(): TransferBundle {
        val s = state.value
        return TransferBundle(
            theme = s.theme, powerProfile = s.powerProfile, salonMode = s.salonMode,
            emulators = s.emulators.filter { it.installedVersion != null }.map { it.id },
            favorites = s.favorites.toList(), finished = s.finished.toList(), collections = s.collections,
            playTotals = s.playTotals, playCounts = s.playCounts, playLast = s.playLast, playDays = s.playDays, followed = s.followed.map { it.key },
        ).mapPaths { TransferBundle.portable(it, s.storageBase) }
    }

    /**
     * Partage le dossier Gaming sur le réseau local : l'autre appareil le récupère avec « Récupérer depuis le PC » en tapant l'adresse et le code
     * affichés ici. [withGames] : avec ou sans le dossier des jeux. S'arrête tout seul au bout de trente minutes.
     */
    fun shareStart(withGames: Boolean) {
        if (state.value.share != null) return
        if (!state.value.directFiles) { state.update { it.copy(shareMsg = "Active « Lecture directe des fichiers » dans Atelier › Réglages : l'appli en a besoin pour lire le dossier Gaming.") }; return }
        val ip = wifiAddress()
        if (ip == null) { state.update { it.copy(shareMsg = "Pas de réseau local : connecte cet appareil au même Wi-Fi que l'autre, puis réessaie.") }; return }
        state.update { it.copy(shareMsg = "Préparation…") }
        shareJob?.cancel()
        shareJob = scope.launch {
            val s = state.value
            val started = withContext(Dispatchers.IO) {
                attempt {
                    val root = File(s.gamingRoot)
                    File(root, TransferBundle.FILE).apply { parentFile?.mkdirs() }.writeText(TransferBundle.encode(transferBundle()))
                    val roms = if (s.romsRoot.startsWith(s.gamingRoot + "/")) s.romsRoot.removePrefix(s.gamingRoot + "/") else null
                    val code = String.format(Locale.ROOT, "%06d", SecureRandom().nextInt(1_000_000))
                    val server = LanServer(root, code, include = { withGames || roms == null || !(it == roms || it.startsWith("$roms/")) })
                    val port = attempt { server.start(8765, ip) }.getOrElse { server.start(0, ip) }
                    val files = server.list()
                    lanServer = server
                    ShareUi("${ip.hostAddress}:$port", code, files.size, files.values.sum(), withGames)
                }
            }
            started.fold(
                { u -> state.update { it.copy(share = u, shareMsg = null) }; remember("Partage du dossier Gaming ouvert sur le réseau local") },
                { e -> state.update { it.copy(shareMsg = "Partage impossible : ${e.message ?: e.javaClass.simpleName}") } },
            )
            // Suivi de ce qui part, puis arrêt automatique.
            val until = System.currentTimeMillis() + 30 * 60_000L
            while (lanServer?.running == true && System.currentTimeMillis() < until) {
                delay(2000)
                val srv = lanServer ?: break
                state.update { u -> u.copy(share = u.share?.copy(sentFiles = srv.sentFiles.get(), sentBytes = srv.sentBytes.get())) }
            }
            shareStop(if (System.currentTimeMillis() >= until) "Partage arrêté au bout de trente minutes." else null)
        }
    }

    fun shareStop(msg: String? = "Partage arrêté.") {
        val sent = lanServer?.sentFiles?.get() ?: 0
        attempt { lanServer?.stop() }
        lanServer = null
        if (state.value.share != null) state.update { it.copy(share = null, shareMsg = msg?.let { m -> "$m $sent fichier(s) envoyé(s)." }) }
    }

    /** Sur l'appareil qui reçoit : reprend les réglages d'Odin Setup arrivés avec le dossier Gaming (favoris, collections, temps de jeu, thème, profil). */
    fun importTransfer() {
        scope.launch {
            val s = state.value
            val text = withContext(Dispatchers.IO) {
                val path = "${s.gamingRoot}/${TransferBundle.FILE}"
                if (s.directFiles) attempt { File(path).readText() }.getOrNull()
                else attempt { shizuku.exec("cat ${Cmd.quote(path)} 2>/dev/null").output }.getOrNull()
            }
            val b = text?.let { TransferBundle.decode(it) }?.mapPaths { TransferBundle.local(it, s.storageBase) }
            if (b == null) { state.update { it.copy(shareMsg = "Aucun réglage à reprendre : le fichier ${TransferBundle.FILE} n'est pas dans ton dossier Gaming.") }; return@launch }
            // On ajoute à ce qui existe déjà ici, on n'efface rien.
            val fav = prefs.favorites + b.favorites; val fin = prefs.finished + b.finished
            val cols = prefs.collections + b.collections.mapValues { (name, paths) -> (prefs.collections[name].orEmpty() + paths).distinct() }
            val totals = b.playTotals + prefs.playTotals.mapValues { (k, v) -> maxOf(v, b.playTotals[k] ?: 0L) }
            val counts = b.playCounts + prefs.playCounts.mapValues { (k, v) -> maxOf(v, b.playCounts[k] ?: 0L) }
            val last = b.playLast + prefs.playLast.mapValues { (k, v) -> maxOf(v, b.playLast[k] ?: 0L) }
            prefs.favorites = fav; prefs.finished = fin; prefs.collections = cols; prefs.playTotals = totals; prefs.playCounts = counts; prefs.playLast = last
            if (b.theme.isNotBlank()) prefs.theme = b.theme
            if (b.powerProfile.isNotBlank()) prefs.powerProfile = b.powerProfile
            if (b.salonMode.isNotBlank()) prefs.salonMode = b.salonMode
            val follow = (state.value.followed + b.followed.filter { k -> state.value.followed.none { it.key == k } }.map { Followed(it, "", "", 0L) })
            vm.repos.saveFollowed(follow)
            val known = state.value.emulators.map { it.id }.toSet()
            state.update {
                it.copy(
                    favorites = fav, finished = fin, collections = cols, playTotals = totals, playCounts = counts, playLast = last,
                    theme = prefs.theme, powerProfile = prefs.powerProfile, salonMode = prefs.salonMode,
                    selectedEmus = it.selectedEmus + b.emulators.filter { id -> id in known },
                    shareMsg = "Réglages repris : ${b.favorites.size} favori(s), ${b.collections.size} collection(s), ${b.emulators.size} émulateur(s) cochés dans Installation.",
                )
            }
            vm.atelier.refreshSalon()
            remember("Réglages repris d'un autre appareil")
        }
    }

    // Découvrir : thèmes, historique, retour en arrière, homebrew, patchs, dépôts suivis

    /** L'appli se ferme : plus personne ne doit pouvoir lire le dossier. */
    fun close() { runCatching { lanServer?.stop() } }
}
