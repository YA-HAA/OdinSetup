package app.odinsetup.catalog

import app.odinsetup.util.attempt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AttemptTests {
    @Test fun `un succes et un echec ordinaire se lisent comme avec runCatching`() {
        assertEquals(4, attempt { 2 + 2 }.getOrNull())
        assertEquals("non", attempt { error("non") }.exceptionOrNull()?.message)
    }

    @Test fun `une tache arretee ne passe pas a l'etape suivante`() = runTest {
        var next = false
        val job = launch {
            attempt { awaitCancellation() }
            next = true
        }
        testScheduler.runCurrent()
        job.cancelAndJoin()
        assertFalse(next)
    }

    @Test fun `un delai depasse reste un echec, pas un arret`() = runTest {
        val r = attempt { withTimeout(50) { delay(1000) } }
        assertTrue(r.isFailure)
    }

    @Test(expected = CancellationException::class) fun `l'annulation remonte`() { attempt { throw CancellationException("stop") } }
}
