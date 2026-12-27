package moe.shizuku.apicheck

import moe.shizuku.apicheck.Checks.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestartTestTest {

    private val minute = 60_000L
    private val begun = RestartTest(bootsBefore = 4)

    private fun RestartTest.text(restarted: Boolean = true) = result(EnglishTexts, restarted).joinToString(" ")

    @Test
    fun nothingCountsBeforeTheRestart() {
        assertEquals(begun, begun.look(4, 90 * minute, Answer(minute), false))
        assertEquals("Now restart the phone and unlock it. The result is here after ten minutes at the latest.", begun.text(restarted = false))
    }

    @Test
    fun serviceComesBack() {
        val waiting = begun.look(5, 30_000, null, true)
        assertFalse(waiting.decided)
        assertEquals("The phone has restarted. The service is not back yet.", waiting.text())
        val back = waiting.look(5, 50_000, Answer(47_300), false)
        assertTrue(back.over(5))
        assertEquals("The service came back 47 seconds after the phone started. The service does not tell who started it.", back.text())
        // What comes later does not change it.
        assertEquals(back, back.look(5, 30 * minute, null, false))
    }

    @Test
    fun serviceThatDoesNotTellItsStart() {
        val back = begun.look(5, 30_000, null, true).look(5, 50_000, Answer(null), false)
        assertEquals("The service was back 50 seconds after the phone started, or earlier. The service does not tell who started it.", back.text())
    }

    @Test
    fun serviceStaysAway() {
        val told = begun.look(5, 2 * minute, null, true)
        // The phone was locked for two minutes, and only then the ten begin.
        assertFalse(told.look(5, 11 * minute, null, false).decided)
        val away = told.look(5, 12 * minute, null, false)
        assertEquals("The service did not come back. 12 min after the phone started it was still missing.", away.text())
        assertEquals(Status.FAILED, away.status)
        assertEquals(away, away.look(5, 20 * minute, Answer(19 * minute), false))
    }

    @Test
    fun androidTellsTwiceAboutTheStart() {
        val told = begun.look(5, 2 * minute, null, true)
        assertEquals(told, told.look(5, 7 * minute, null, true))
        assertEquals(Status.FAILED, told.look(5, 12 * minute, null, true).status)
    }

    @Test
    fun androidTellsAboutTheStartAfterTheServiceIsThere() {
        val seen = begun.look(5, 25_000, Answer(24_000), false)
        assertTrue(seen.decided)
        assertFalse(seen.over(5))
        val told = seen.look(5, 31_000, Answer(24_000), true)
        assertEquals(seen.copy(told = 31_000), told)
        assertTrue(told.over(5))
        // If it never does, the next start of the phone is the end of it.
        assertTrue(seen.over(6))
        assertEquals(seen, seen.look(6, 31_000, null, true))
    }

    @Test
    fun phoneKeepsTheAppFromLooking() {
        assertEquals("The service did not come back. 1 h 30 min after the phone started it was still missing. " +
            "The phone did not tell this app that it had started. That is a finding too.", begun.look(5, 90 * minute, null, false).text())
        assertEquals("The service runs again, but this app could look only 1 h 30 min after the phone started. When the service came back is not known. " +
            "The phone did not tell this app that it had started. That is a finding too. The service does not tell who started it.",
            begun.look(5, 90 * minute, Answer(null), false).text())
        assertEquals("The service came back 40 seconds after the phone started. " +
            "The phone did not tell this app that it had started. That is a finding too. The service does not tell who started it.",
            begun.look(5, 90 * minute, Answer(40_000), false).text())
    }

    @Test
    fun startedByHand() {
        val back = begun.look(5, 30_000, null, true).look(5, 200_000, Answer(199_000), false).copy(byHand = true)
        assertEquals("This does not count: you started the service yourself, 199 seconds after the phone started.", back.text())
        // Until the user has said so, the result says that it is not known.
        assertEquals("The service came back 199 seconds after the phone started. The service does not tell who started it.", back.copy(byHand = null).text())
        assertEquals("The service came back 199 seconds after the phone started.", back.copy(byHand = false).text())
        assertEquals(Status.PASSED, back.copy(byHand = false).status)
        assertEquals(null, back.status)
    }

    @Test
    fun storing() {
        for (test in listOf(begun, RestartTest(4, 1, 2, 3, null, true), RestartTest(4, 1, 2, 3, null, false), RestartTest(4, null, null, null, 5))) assertEquals(test, RestartTest.read(test.store()))
    }
}
