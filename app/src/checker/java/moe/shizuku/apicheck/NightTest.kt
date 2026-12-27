package moe.shizuku.apicheck

import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import moe.shizuku.apicheck.Checks.Status

/**
 * One look at the service during the night test.
 *
 * @param time    on the clock
 * @param boots   how often the phone had started by then
 * @param elapsed in ms since that start, as [started]
 * @param started when the service was started, null if it does not run or does not tell
 */
data class Sample(
    val time: Long,
    val boots: Int,
    val elapsed: Long,
    val answers: Boolean,
    val started: Long?,
    val screenOn: Boolean,
    val charging: Boolean,
    val doze: Boolean,
    val battery: Int,
    /** Without Wi-Fi, wireless debugging ends, and with it maybe the service. */
    val airplane: Boolean = false,
) {
    /** On the clock. */
    val startedAt get() = if (started != null) time - elapsed + started else time

    fun phone(texts: Texts) = listOfNotNull(
        texts.get(if (screenOn) R.string.state_screen_on else R.string.state_screen_off),
        texts.get(if (charging) R.string.state_charging else R.string.state_battery, battery),
        texts.get(if (doze) R.string.state_doze else R.string.state_no_doze),
        if (airplane) texts.get(R.string.state_airplane) else null,
    ).joinToString(", ")

    fun store() = listOf(time, boots, elapsed, answers, started ?: "", screenOn, charging, doze, battery, airplane).joinToString(",")

    companion object {
        fun read(line: String): Sample = line.split(",").let {
            Sample(it[0].toLong(), it[1].toInt(), it[2].toLong(), it[3].toBoolean(), it[4].toLongOrNull(),
                it[5].toBoolean(), it[6].toBoolean(), it[7].toBoolean(), it[8].toInt(), it.getOrNull(9).toBoolean())
        }
    }
}

/** What the samples of a night test say. */
object NightTest {

    /** Until the next alarm. Android may take three quarters of it longer to save power. */
    const val INTERVAL = 20 * 60_000L

    /** Above this, the phone did not let the app run. */
    private const val GAP = 3 * INTERVAL

    /** The service tells how long it has run, and its answer takes a moment. */
    private const val SAME_START = 2_000L

    /** A shorter night says little. */
    const val SHORT = 6 * 60 * 60_000L

    /** When a test ends that began at [start], both on the clock: at seven in the morning, but not before [SHORT] is over. */
    fun end(start: Long): Long {
        val morning = Calendar.getInstance().apply {
            timeInMillis = start
            for (field in intArrayOf(Calendar.MINUTE, Calendar.SECOND, Calendar.MILLISECOND)) set(field, 0)
            set(Calendar.HOUR_OF_DAY, 7)
            if (timeInMillis <= start) add(Calendar.DATE, 1)
        }
        return maxOf(morning.timeInMillis, start + SHORT)
    }

    fun isOver(samples: List<Sample>) = samples.isNotEmpty() && samples.last().time >= end(samples.first().time)

    /** Until the next look, so that the last one comes at the end. */
    fun next(samples: List<Sample>, now: Long) =
        if (samples.isEmpty()) INTERVAL else (end(samples.first().time) - now).coerceIn(60_000, INTERVAL)

    enum class Event { ENDED, BACK, RESTARTED, PHONE_RESTARTED, GAP }

    /** What happened between one sample and the next. */
    fun events(from: Sample, to: Sample): List<Event> = buildList {
        val phoneRestarted = from.boots != to.boots
        if (phoneRestarted) add(Event.PHONE_RESTARTED)
        when {
            // The service ends with the phone.
            to.answers && (phoneRestarted || !from.answers) -> add(Event.BACK)
            !to.answers && from.answers && !phoneRestarted -> add(Event.ENDED)
            to.started != null && from.started != null && abs(to.started - from.started) > SAME_START -> add(Event.RESTARTED)
        }
        // How long the phone was off is not known, and nothing can run then.
        if ((if (phoneRestarted) to.elapsed else to.elapsed - from.elapsed) > GAP) add(Event.GAP)
    }

    fun isShort(samples: List<Sample>) = samples.isEmpty() || samples.last().time - samples.first().time < SHORT

    /** Null if there is nothing to tell, also after a [SHORT] night. That the phone was restarted is no fault of the service. */
    fun status(samples: List<Sample>): Status? = when {
        samples.size < 2 -> null
        !samples.last().answers || samples.zipWithNext(::events).flatten().any { it == Event.ENDED || it == Event.RESTARTED } -> Status.FAILED
        isShort(samples) -> null
        else -> Status.PASSED
    }

    /** @param time how to write a time on the clock */
    fun result(samples: List<Sample>, texts: Texts, time: (Long) -> String): List<String> = buildList {
        if (samples.size < 2) return@buildList
        val events = samples.zipWithNext { from, to -> events(from, to).map { Triple(it, from, to) } }.flatten()
        when {
            samples.none { it.answers } -> add(texts.get(R.string.night_never))
            events.all { it.first == Event.GAP } -> add(texts.get(R.string.night_lived, texts.duration(samples.last().time - samples.first().time), samples.size))
        }
        for ((event, from, to) in events) {
            val a = time(from.time)
            val b = time(to.time)
            add(when (event) {
                Event.ENDED -> texts.get(R.string.night_ended, a, b, to.phone(texts))
                Event.BACK -> texts.get(R.string.night_back, time(to.startedAt))
                Event.RESTARTED -> texts.get(R.string.night_restarted, time(to.startedAt), b, to.phone(texts))
                Event.PHONE_RESTARTED -> texts.get(R.string.night_phone_restarted, a, b)
                Event.GAP -> texts.get(R.string.night_gap, a, b)
            })
        }
        if (samples.any { it.answers } && !samples.last().answers) add(texts.get(R.string.night_not_back))
        if (samples.any { it.answers && it.started == null }) add(texts.get(R.string.night_no_start))
    }

    /** One line per sample, in English. */
    fun details(samples: List<Sample>, time: (Long) -> String): List<String> = samples.map {
        listOfNotNull(
            time(it.time),
            if (it.answers) "running" else "NO ANSWER",
            it.started?.let { _ -> "since " + time(it.startedAt) },
            if (it.screenOn) "screen on" else "screen off",
            if (it.charging) "charging" else "on battery",
            "Doze".takeIf { _ -> it.doze },
            "airplane mode".takeIf { _ -> it.airplane },
            "${it.battery}%",
        ).joinToString(", ")
    }

    /** Time since the start of the test. It tells nothing about the time zone. */
    fun sinceStart(samples: List<Sample>): (Long) -> String = { time ->
        val minutes = (time - (samples.firstOrNull()?.time ?: time)) / 60_000
        String.format(Locale.ROOT, "%s%d:%02d", if (minutes < 0) "-" else "+", abs(minutes) / 60, abs(minutes) % 60)
    }
}
