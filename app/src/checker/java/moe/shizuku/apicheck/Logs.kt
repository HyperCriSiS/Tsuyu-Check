package moe.shizuku.apicheck

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import moe.shizuku.apicheck.NightTest.Event
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuRemoteProcess

/**
 * What the phone itself says about the end of the service. An app may not read that, but the service may. It cannot be
 * asked any more once it has ended, so during the night test the log goes to a file as it comes in.
 */
object Logs {

    private const val FILE = "watch.log"

    /** Debugging and USB, which the service depends on, who ends apps and why, and the service itself. */
    private const val TAGS = "adbd:I AdbDebuggingManager:D AdbService:D UsbDeviceManager:D ActivityManager:I " +
        "lowmemorykiller:I libprocessgroup:I AndroidRuntime:E DEBUG:F"

    /** The service and its app. Without BinderSender, which tells when any app starts: that says how somebody uses the phone. */
    private val OWN = listOf("ShizukuServer", "ShizukuServiceStarter", "TsuyuService", "EventStreams", "ShizukuManager", "ShizukuStateMachine",
        "ShizukuWatchdog", "AdbMdns", "AdbClient", "AdbKey", "AdbPairClient", "SettingsHelper", "SettingsUtils", "UpdateHelper")

    private val FILTER = TAGS + OWN.joinToString("") { " $it:V" }

    /** Finds the process by a tag that only it has. The shell puts the tag together, or the search would find the shell. */
    private const val MARK = "TsuyuCheck[N]ight:S"

    /** Lines kept per end of the service, and how many ends get theirs. */
    private const val LINES = 60
    private const val ENDS = 3

    private fun file(context: Context) = File(context.getExternalFilesDir(null) ?: context.filesDir, FILE)

    /**
     * Starts writing, unless that still goes on. The end of the service may take it along. Then it goes on after the last
     * line, as far back as the phone still remembers, because the reason for the end may come right after it.
     */
    fun follow(context: Context) {
        // Made by this app, or it could not read what the service writes.
        val file = file(context).apply { createNewFile() }
        val since = runCatching { file.useLines { lines -> lines.mapNotNull(::parse).lastOrNull() } }.getOrNull()?.time ?: System.currentTimeMillis()
        // Not with -f, which writes in blocks and loses the last lines. The limit is for a test that nobody ends.
        shell("NIGHT=Night:S; pgrep -f '$MARK' || (setsid logcat -b main,system,crash -v threadtime -v epoch -T ${since / 1000}.${String.format(Locale.ROOT, "%03d", since % 1000)} -m 200000 $FILTER TsuyuCheck\$NIGHT *:S >> '$file' 2>/dev/null &)")
    }

    fun stop() {
        shell("pkill -f '$MARK'")
    }

    fun clear(context: Context) {
        file(context).delete()
    }

    /** The last lines before each end of the service. Their times count from the start of the test. */
    fun night(context: Context, samples: List<Sample>): List<String> =
        runCatching { file(context).useLines { ends(it, samples) } }.getOrDefault(emptyList())

    /** One line of the log, with the time in ms on the clock. */
    private class Line(val time: Long, val pid: Int, val level: String, val tag: String, val text: String)

    private val LINE = Regex("""\s*(\d+)\.(\d{3})\s+(\d+)\s+\d+\s+([VDIWEF])\s+(.*?)\s*: (.*)""")

    private fun parse(line: String) = LINE.matchEntire(line)?.destructured?.let { (s, ms, pid, level, tag, text) ->
        Line(s.toLong() * 1000 + ms.toLong(), pid.toInt(), level, tag, text)
    }

    fun ends(log: Sequence<String>, samples: List<Sample>): List<String> {
        val windows = samples.zipWithNext().mapNotNull { (from, to) ->
            val events = NightTest.events(from, to)
            when {
                // The new one started right after the end of the old one.
                Event.RESTARTED in events -> from.time..to.startedAt + 15_000
                Event.ENDED in events -> from.time..to.time
                else -> null
            }
        }.take(ENDS)
        if (windows.isEmpty()) return emptyList()
        val lines = log.distinct().mapNotNull(::parse).filter { line -> windows.any { line.time in it } }.toList()
        val own = own(lines)
        val time = NightTest.sinceStart(samples)
        return windows.flatMap { window ->
            lines.filter { it.time in window && isAbout(it, own) }.takeLast(LINES).map {
                // With a point, or the report takes it for an address.
                "${time(it.time)}.${String.format(Locale.ROOT, "%02d", (it.time - samples.first().time) / 1000 % 60)} ${it.level} ${it.tag}: ${clean(it.text)}"
            }.ifEmpty { listOf("${time(window.first)} nothing in the log until ${time(window.last)}") }
        }
    }

    private fun own(lines: List<Line>) = lines.filter { it.tag in OWN }.mapTo(HashSet()) { it.pid }

    /**
     * The last lines about the service between two times on the clock, with the seconds since [origin]. Empty if the
     * service does not answer.
     *
     * @param mine also those that name this app, for a test that calls the service
     */
    fun between(from: Long, to: Long, mine: Boolean = false, origin: Long = from): List<String> =
        // Read in here and not written anywhere, so what is private never gets into a file.
        shell("logcat -d -b main,system,crash -v threadtime -v epoch -T ${from / 1000}.${String.format(Locale.ROOT, "%03d", from % 1000)} $FILTER '*:S' | tail -n 5000")
            ?.let { pick(it.lineSequence(), from, to, mine, origin) }.orEmpty()

    fun pick(log: Sequence<String>, from: Long, to: Long, mine: Boolean, origin: Long = from): List<String> {
        val lines = log.distinct().mapNotNull(::parse).filter { it.time in from..to }.toList()
        val own = own(lines)
        return lines.filter { isAbout(it, own, mine) }.takeLast(LINES)
            .map { "${String.format(Locale.ROOT, "%.1f", (it.time - origin) / 1000.0)} ${it.level} ${it.tag}: ${clean(it.text)}" }
    }

    /** The commands of whoever uses adb, this app itself, and what adb always says. */
    private val NOISE = listOf("service requested", "jdwp connection", "MultiCast lock", "adbd_auth: ", "egistered service", "egistering service",
        "egister service", "Remote process closed", "ing socket", "Socket connected", "Recv packet", "connection terminated")

    private fun isAbout(line: Line, own: Set<Int>, mine: Boolean = false) = when {
        // An exception of Android at every start of some devices. Its first line is enough.
        line.tag == "UsbDeviceManager" && line.text.trimStart().startsWith("at ") -> false
        NOISE.any { it in line.text } || !mine && "io.github.hypercrisis.tsuyucheck" in line.text -> false
        line.tag == "adbd" || line.tag.startsWith("Adb") || line.tag == "UsbDeviceManager" || line.tag in OWN -> true
        else -> line.pid in own || line.text.contains("shizuku", true) || line.text.contains("tsuyu", true)
    }

    // Android, the service, and the managers of the manufacturers, which end apps. Other names are apps of the user.
    private val SYSTEM = listOf("android.", "androidx.", "com.android.", "java.", "javax.", "kotlin.", "dalvik.", "libcore.", "rikka.", "moe.shizuku.", "io.github.hypercrisis.tsuyucheck",
        "com.miui.", "com.xiaomi.", "com.samsung.", "com.sec.", "com.oplus.", "com.coloros.", "com.oppo.", "com.oneplus.", "com.vivo.", "com.iqoo.",
        "com.huawei.", "com.hihonor.", "com.transsion.", "com.google.android.gms",
        // Settings of the system
        "persist.", "service.", "sys.", "ro.", "init.")
    private val DOTTED = Regex("""(?<![\w.])[a-z]\w*(?:\.\w+)+""")
    private val DOMAIN = Regex("""(?:com|org|net|de|io|me|app)\..*""")

    private val SECRETS = listOf(
        Regex("""(?<!\w)adb-[A-Za-z0-9]+(?:-[A-Za-z0-9]+)?""") to "adb-(device)",
        Regex("""(?i)(\b[b]?ssid\b["']?\s*[:=]?\s*)(?:"[^"]*"|[^,}]+)""") to "$1(network)",
        Regex("""(?i)(\bhost ?name\b\s*[:=]?\s*)[^\s,}]+""") to "$1(name)",
        // Whatever somebody has named, such as a network, a device or a file.
        Regex(""""[^"]*"""") to "(text)",
        Regex("""/(?:storage|sdcard|mnt|data/media)/[^,}\])]*""") to "(file)",
        Regex("""\S+@\S+""") to "(name)",
        Regex("""[A-Za-z0-9+/=]{32,}""") to "(key)",
    )

    fun clean(text: String): String = DOTTED.replace(SECRETS.fold(text) { t, (what, with) -> what.replace(t, with) }) {
        val name = it.value
        if (SYSTEM.none(name::startsWith) && (name.count { c -> c == '.' } > 1 || DOMAIN.matches(name))) "(app)" else name
    }.take(220)

    /** How the phone treats the app of the service, and how its last processes ended. Empty if the service does not say. */
    fun system(app: String, now: Long = System.currentTimeMillis()): List<String> = shell("""
        for p in ro.mi.os.version.name ro.miui.ui.version.name ro.build.version.oneui ro.build.version.oplusrom.display ro.build.version.oplusrom ro.vivo.os.version ro.build.version.emui ro.build.version.magic ro.tranos.version persist.sys.usb.config sys.usb.config sys.usb.state service.adb.tcp.port; do v=${'$'}(getprop ${'$'}p); [ -n "${'$'}v" ] && echo "${'$'}p=${'$'}v"; done
        for s in development_settings_enabled adb_enabled adb_wifi_enabled adb_allowed_connection_time low_power; do echo "${'$'}s=${'$'}(settings get global ${'$'}s)"; done
        echo "exempt from battery optimization: ${'$'}(dumpsys deviceidle whitelist | grep -q ',$app,' && echo yes || echo no)"
        echo "standby bucket: ${'$'}(am get-standby-bucket $app)"
        cmd appops get $app | grep -E 'RUN_|START_FOREGROUND|MIUIOP|AUTO_START'
        dumpsys activity exit-info $app | grep -E 'timestamp=|reason=|description=' | head -15
    """.trimIndent())?.let { exits(it.lines(), now) }.orEmpty()

    private val EXIT = Regex("""timestamp=(\S+ \S+) .*""")

    /** Puts the lines of each end of a process into one, with the time that has passed since. */
    fun exits(lines: List<String>, now: Long): List<String> = buildList {
        for (line in lines.map(String::trim).filter(String::isNotEmpty)) {
            val time = EXIT.matchEntire(line)?.run { runCatching { SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT).parse(groupValues[1]) }.getOrNull() }
            when {
                time != null -> add("ended ${(now - time.time) / 60_000} min before this:")
                line.startsWith("process=") -> add(removeAt(lastIndex) + " " + line.substringAfter(' '))
                line.startsWith("description=") -> add(removeAt(lastIndex) + ", " + clean(line.substringAfter('=')))
                else -> add(line)
            }
        }
    }

    /** What a command prints with the rights of the service, null if there is no answer in time. */
    private fun shell(command: String): String? {
        val task = FutureTask {
            // For old apps only, but a user service would be one more process for each look.
            val start = Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
            start.isAccessible = true
            (start.invoke(null, arrayOf("sh", "-c", command), null, null) as ShizukuRemoteProcess).run {
                inputStream.bufferedReader().use { it.readText() }.trim()
            }
        }
        thread(isDaemon = true) { task.run() }
        return runCatching { task.get(6, TimeUnit.SECONDS) }.getOrNull()
    }
}
