package moe.shizuku.apicheck

import java.util.Calendar
import java.util.GregorianCalendar
import moe.shizuku.apicheck.Checks.Status
import moe.shizuku.apicheck.NightTest.Event
import org.junit.Assert.assertEquals
import org.junit.Test

class NightTestTest {

    private val minute = 60_000L
    private val begin = 1_700_000_000_000L

    /** A look [at] minutes after the start of the test, on a phone that had started ten hours before. */
    private fun sample(at: Long, started: Long? = 0, boots: Int = 3, bootedAt: Long = -600, answers: Boolean = true) = Sample(
        begin + at * minute, boots, (at - bootedAt) * minute, answers, started?.let { (it - bootedAt) * minute }.takeIf { answers },
        screenOn = false, charging = false, doze = true, battery = 62)

    private fun gone(at: Long, boots: Int = 3, bootedAt: Long = -600) = sample(at, boots = boots, bootedAt = bootedAt, answers = false)

    private fun events(samples: List<Sample>) = samples.zipWithNext(NightTest::events).flatten()

    private fun text(samples: List<Sample>) = NightTest.result(samples, EnglishTexts, NightTest.sinceStart(samples)).joinToString(" ")

    @Test
    fun oneLookSaysNothing() {
        assertEquals("", text(emptyList()))
        assertEquals("", text(listOf(sample(0))))
    }

    @Test
    fun serviceLives() {
        val night = (0L..500 step 25).map { sample(it) }
        assertEquals(emptyList<Event>(), events(night))
        assertEquals("The service ran the whole time: 8 h 20 min, 21 checks.", text(night))
    }

    @Test
    fun startTimesMayDifferALittle() {
        val one = sample(0)
        assertEquals(emptyList<Event>(), NightTest.events(one, sample(25).copy(started = one.started!! + 900)))
    }

    @Test
    fun serviceEnds() {
        val night = listOf(sample(0), sample(25), gone(50), gone(75))
        assertEquals(listOf(Event.ENDED), events(night))
        assertEquals("The service stopped answering between +0:25 and +0:50. The phone then: screen off, on battery (62%), deep sleep (Doze). " +
            "At the end the service did not run.", text(night))
    }

    @Test
    fun serviceEndsInAirplaneMode() {
        assertEquals("The service stopped answering between +0:00 and +0:25. The phone then: screen off, on battery (62%), deep sleep (Doze), airplane mode. " +
            "At the end the service did not run.", text(listOf(sample(0), gone(25).copy(airplane = true))))
    }

    @Test
    fun serviceEndsAndComesBack() {
        val night = listOf(sample(0), gone(25), sample(50, started = 41))
        assertEquals(listOf(Event.ENDED, Event.BACK), events(night))
        assertEquals("The service stopped answering between +0:00 and +0:25. The phone then: screen off, on battery (62%), deep sleep (Doze). " +
            "The service ran again at +0:41.", text(night))
    }

    @Test
    fun restartBetweenTwoLooks() {
        val night = listOf(sample(0), sample(25), sample(50, started = 31))
        assertEquals(listOf(Event.RESTARTED), events(night))
        assertEquals("The service was restarted at +0:31. The phone at the check after it, +0:50: screen off, on battery (62%), deep sleep (Doze).", text(night))
    }

    @Test
    fun serviceWithoutStartTime() {
        val night = listOf(sample(0, started = null), sample(25, started = null))
        assertEquals("The service ran the whole time: 25 min, 2 checks. " +
            "This service does not tell when it was started. A short restart between two checks would not show.", text(night))
    }

    @Test
    fun phoneRestarts() {
        // Off from +0:30 to +7:00. Nothing could run then, so nothing was held back.
        val night = listOf(sample(0), sample(25), sample(421, started = 421, boots = 4, bootedAt = 420), sample(446, started = 421, boots = 4, bootedAt = 420))
        assertEquals(listOf(Event.PHONE_RESTARTED, Event.BACK), events(night))
        assertEquals("The phone was restarted between +0:25 and +7:01. The service ran again at +7:01.", text(night))
    }

    @Test
    fun serviceStaysAwayAfterThePhoneRestarts() {
        val night = listOf(sample(0), gone(26, boots = 4, bootedAt = 25), gone(51, boots = 4, bootedAt = 25))
        assertEquals("The phone was restarted between +0:00 and +0:26. At the end the service did not run.", text(night))
        assertEquals(listOf(Event.PHONE_RESTARTED, Event.BACK), events(night.take(2) + sample(51, started = 40, boots = 4, bootedAt = 25)))
    }

    @Test
    fun phoneKeepsTheAppFromLooking() {
        val night = listOf(sample(0), sample(60), sample(300))
        assertEquals("The service ran the whole time: 5 h 0 min, 3 checks. " +
            "The phone did not let this app check between +1:00 and +5:00. That is a finding too.", text(night))
        // After a restart of the phone only the time since then counts.
        assertEquals(listOf(Event.PHONE_RESTARTED, Event.BACK, Event.GAP), NightTest.events(sample(0), sample(200, started = 31, boots = 4, bootedAt = 30)))
    }

    @Test
    fun serviceNeverAnswers() {
        assertEquals("The service did not answer at any check.", text(listOf(gone(0), gone(25))))
    }

    @Test
    fun status() {
        assertEquals(null, NightTest.status(listOf(sample(0))))
        assertEquals(Status.PASSED, NightTest.status(listOf(sample(0), sample(60), sample(360))))
        // Six hours are not over.
        assertEquals(null, NightTest.status(listOf(sample(0), sample(60), sample(300))))
        assertEquals(Status.FAILED, NightTest.status(listOf(sample(0), gone(25), sample(50, started = 41))))
        assertEquals(Status.FAILED, NightTest.status(listOf(sample(0), sample(25), sample(50, started = 31))))
        assertEquals(Status.FAILED, NightTest.status(listOf(gone(0), gone(25))))
        // The phone was restarted, and the service took a moment.
        assertEquals(Status.PASSED, NightTest.status(listOf(sample(0), gone(26, boots = 4, bootedAt = 25), sample(400, started = 27, boots = 4, bootedAt = 25))))
    }

    @Test
    fun details() {
        val night = listOf(sample(0, started = -90), gone(25).copy(screenOn = true, charging = true, doze = false))
        assertEquals(listOf("+0:00, running, since -1:30, screen off, on battery, Doze, 62%", "+0:25, NO ANSWER, screen on, charging, 62%"),
            NightTest.details(night, NightTest.sinceStart(night)))
    }

    /** On the clock of this computer. */
    private fun at(day: Int, hour: Int, minute: Int = 0) = GregorianCalendar(2026, Calendar.DECEMBER, day, hour, minute).timeInMillis

    private fun night(vararg times: Long) = times.map { sample(0).copy(time = it) }

    @Test
    fun endsInTheMorning() {
        assertEquals(at(24, 7), NightTest.end(at(23, 21, 16)))
        assertEquals(at(24, 7), NightTest.end(at(24, 0, 30)))
        // Begun during the day, it still covers the night.
        assertEquals(at(24, 7), NightTest.end(at(23, 7)))
        // Begun late, it takes six hours.
        assertEquals(at(24, 9), NightTest.end(at(24, 3)))
        assertEquals(false, NightTest.isOver(emptyList()))
        assertEquals(false, NightTest.isOver(night(at(23, 21), at(24, 6, 59))))
        assertEquals(true, NightTest.isOver(night(at(23, 21), at(24, 7))))
    }

    @Test
    fun lastLookComesAtTheEnd() {
        assertEquals(20 * minute, NightTest.next(emptyList(), at(23, 21)))
        assertEquals(20 * minute, NightTest.next(night(at(23, 21)), at(23, 21)))
        assertEquals(8 * minute, NightTest.next(night(at(23, 21)), at(24, 6, 52)))
        assertEquals(minute, NightTest.next(night(at(23, 21)), at(24, 7, 30)))
    }

    @Test
    fun storing() {
        for (sample in listOf(sample(0), sample(5, started = null), gone(9), sample(0).copy(airplane = true))) assertEquals(sample, Sample.read(sample.store()))
        // As the first version wrote it.
        assertEquals(sample(0), Sample.read(sample(0).store().substringBeforeLast(',')))
    }
}
