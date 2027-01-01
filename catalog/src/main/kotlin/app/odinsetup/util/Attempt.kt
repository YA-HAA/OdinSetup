package app.odinsetup.util

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException

/**
 * Comme [runCatching], sans avaler l'annulation : un « Arrêter » interrompt vraiment la tâche au lieu de la laisser passer à l'étape suivante.
 * Un délai dépassé reste, lui, un échec ordinaire.
 */
inline fun <T> attempt(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: TimeoutCancellationException) {
    Result.failure(e)
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e)
}
