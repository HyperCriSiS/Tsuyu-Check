package moe.shizuku.apicheck

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import kotlin.concurrent.thread
import moe.shizuku.apicheck.Checks.Group
import moe.shizuku.apicheck.Checks.Status

/** The quick test. It runs apart from its screen, so that a rotation does not end it. */
object QuickTest {

    data class Line(val group: Group, val status: Status, val text: String)

    /** @param finished false if the user left before the end */
    class Result(val time: Long, val finished: Boolean, val lines: List<Line>) {

        /** Null if nothing of it was tested. A group is about one thing, so one line decides that it is not offered. */
        fun status(group: Group): Status? = lines.filter { it.group == group }.map(Line::status).let { found ->
            listOf(Status.FAILED, Status.NOT_OFFERED, Status.PASSED).firstOrNull(found::contains)
        }

        /** Null if it was ended early. */
        val overall get() = if (count(Status.FAILED) > 0) Status.FAILED else if (finished) Status.PASSED else null

        fun count(status: Status?) = Group.entries.count { status(it) == status }

        fun summary(texts: Texts): String = listOfNotNull(
            texts.get(R.string.quick_count, count(Status.PASSED), count(Status.FAILED), count(Status.NOT_OFFERED)),
            count(null).takeIf { it > 0 }?.let { texts.get(R.string.quick_count_untested, it) },
            if (finished) null else texts.get(R.string.quick_unfinished),
        ).joinToString(" ")

        /** Every check starts a line, and what else it says follows after a tab. */
        fun store() = (listOf("$time $finished") + lines.map { "${it.group} ${it.status} ${it.text.replace("\n", "\n\t")}" }).joinToString("\n")

        companion object {
            fun read(text: String): Result {
                val lines = text.split(Regex("\n(?!\t)"))
                val (time, finished) = lines[0].split(" ")
                return Result(time.toLong(), finished.toBoolean(), lines.drop(1).mapNotNull { line ->
                    val (name, status, rest) = line.split(" ", limit = 3)
                    // An update of this app may have dropped the group.
                    val group = Group.entries.find { it.name == name } ?: return@mapNotNull null
                    Line(group, Status.valueOf(status), rest.replace("\n\t", "\n"))
                })
            }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var checks: Checks? = null

    val running get() = checks != null

    /** The result so far while it runs. */
    var result: Result? = null
        private set

    /** The screen, told on the main thread. */
    var onChange: () -> Unit = {}

    /** Whose lines the screen shows. Here for the same reason. */
    val opened = mutableSetOf<Group>()

    /** @param all the other tests follow */
    fun start(context: Context, all: Boolean) {
        if (running) return
        val app = context.applicationContext
        val apk = File(app.cacheDir, "target.apk")
        val time = System.currentTimeMillis()
        val lines = mutableListOf<Line>()
        fun show(finished: Boolean, over: Boolean) {
            val next = Result(time, finished, lines.toList())
            main.post {
                result = next
                if (over) checks = null
                onChange()
            }
        }
        val checks = Checks(app, apk, object : Checks.Output {
            override fun check(group: Group, status: Status, line: String) {
                lines += Line(group, status, line)
                show(finished = false, over = false)
            }

            override fun note(line: String) = Unit
        })
        this.checks = checks
        result = Result(time, false, emptyList())
        opened.clear()
        thread {
            val store = Store(app)
            val service = ServiceInfo.read(app).line
            store.setService("quick", service)
            // Without it a check fails and says so.
            runCatching { app.assets.open("target.apk").use { from -> apk.outputStream().use { from.copyTo(it) } } }
            synchronized(this) { checks.runForUser() }
            apk.delete()
            val finished = !checks.isCanceled
            store.quick = Result(time, finished, lines)
            store.quickLog = if (lines.any { it.status == Status.FAILED }) Logs.between(time, System.currentTimeMillis(), mine = true) else emptyList()
            if (all && finished) Watch.beginRestart(app, service, all = true)
            show(finished, over = true)
        }
    }

    fun cancel() {
        checks?.cancel()
    }

    /** Puts back what a test left that was cut off, for example with the phone. Not for the main thread. */
    fun cleanUp(context: Context) {
        if (running) return
        synchronized(this) {
            if (Checks.leftBehind(context)) Checks(context.applicationContext, null, null).cleanUp()
        }
    }
}
