package moe.shizuku.apicheck

import moe.shizuku.apicheck.Checks.Status

/**
 * Whether the service comes back after a restart of the phone. All times are in ms since the phone started.
 *
 * @param bootsBefore how often the phone had started when the test began
 * @param told        when Android told this app about the start, null if it has not
 * @param seen        when this app first saw the service
 * @param started     when the service was started, null if it does not tell
 * @param gaveUp      when this app looked for the last time without finding the service
 * @param byHand      whether the user started the service and not the phone, null until the user has said so
 */
data class RestartTest(
    val bootsBefore: Int,
    val told: Long? = null,
    val seen: Long? = null,
    val started: Long? = null,
    val gaveUp: Long? = null,
    val byHand: Boolean? = null,
) {
    val decided get() = seen != null || gaveUp != null

    val status get() = if (gaveUp != null) Status.FAILED else if (seen != null && byHand != true) Status.PASSED else null

    /** After [LIMIT] the service counts as not back. Until Android tells about the start, the phone may still be locked. */
    val deadline get() = (told ?: 0) + LIMIT

    /** Nothing more to learn, also not from Android telling about the start, which can come after the service. */
    fun over(boots: Int) = decided && (told != null || boots > bootsBefore + 1)

    /** What a look at the service adds, taken [now] in the start number [boots] of the phone. */
    fun look(boots: Int, now: Long, answer: Answer?, booted: Boolean): RestartTest {
        if (boots == bootsBefore || over(boots)) return this
        // Android tells an app that was stopped by force once more when it is opened.
        val next = if (booted && told == null) copy(told = now) else this
        return when {
            decided -> next
            answer != null -> next.copy(seen = now, started = answer.started)
            now >= next.deadline -> next.copy(gaveUp = now)
            else -> next
        }
    }

    fun result(texts: Texts, restarted: Boolean): List<String> = buildList {
        val back = started ?: seen
        when {
            gaveUp != null -> add(texts.get(R.string.restart_not_back, texts.duration(gaveUp)))
            back == null -> add(texts.get(if (restarted) R.string.restart_waiting else R.string.restart_now))
            byHand == true -> add(texts.get(R.string.restart_by_hand, back / 1000))
            // Seen late, it may have been there for long.
            started == null && back > deadline -> add(texts.get(R.string.restart_back_unknown, texts.duration(back)))
            started == null -> add(texts.get(R.string.restart_back_at_most, back / 1000))
            else -> add(texts.get(R.string.restart_back, back / 1000))
        }
        if (decided && told == null && (gaveUp ?: seen!!) > LIMIT) add(texts.get(R.string.restart_not_told))
        if (seen != null && byHand == null) add(texts.get(R.string.restart_who))
    }

    fun store() = listOf(bootsBefore, told, seen, started, gaveUp, byHand).joinToString(",") { it?.toString().orEmpty() }

    companion object {
        const val LIMIT = 10 * 60_000L

        fun read(line: String): RestartTest = line.split(",").let {
            RestartTest(it[0].toInt(), it[1].toLongOrNull(), it[2].toLongOrNull(), it[3].toLongOrNull(), it[4].toLongOrNull(), it[5].toBooleanStrictOrNull())
        }
    }
}
