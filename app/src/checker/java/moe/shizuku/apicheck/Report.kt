package moe.shizuku.apicheck

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import java.net.URLEncoder
import moe.shizuku.apicheck.Checks.Group
import moe.shizuku.apicheck.Checks.Status

/** The report for an issue on GitHub, in English whatever the language of the app. */
object Report {

    private const val NEW_ISSUE = "https://github.com/HyperCriSiS/Tsuyu-Check/issues/new"

    /** GitHub and browsers cut off longer ones. */
    const val MAX_URL = 6000

    // IPv4 except for the device itself, then IPv6 and MAC addresses. As in the diagnostics of Tsuyu.
    private val ADDRESS = Regex("\\b(?!127\\.0\\.0\\.1\\b)\\d{1,3}(?:\\.\\d{1,3}){3}\\b|\\b[0-9a-fA-F]{1,4}:[0-9a-fA-F:]*:[0-9a-fA-F:]*")

    // The name of who built it, in the build number of a system that somebody built at home.
    private val BUILDER = Regex("\\beng\\.[^.\\s]+")

    /** The fields of the form device_report.yml by their id. */
    class Device(val device: String, val android: String, val service: String)

    @SuppressLint("WrongConstant") // Android 16 has versions between the ones that lint knows.
    fun device(service: ServiceInfo?): Device {
        val sdk = if (Build.VERSION.SDK_INT >= 36) "${Build.getMajorSdkVersion(Build.VERSION.SDK_INT_FULL)}.${Build.getMinorSdkVersion(Build.VERSION.SDK_INT_FULL)}" else "${Build.VERSION.SDK_INT}"
        return Device(
            "${Build.MANUFACTURER} ${Build.MODEL} (${Build.BRAND})",
            build(Build.VERSION.RELEASE, sdk, Build.DISPLAY, Build.VERSION.SECURITY_PATCH),
            service?.line ?: "none",
        )
    }

    fun build(release: String, sdk: String, display: String, patch: String) =
        "Android $release (SDK $sdk), ${display.replace(BUILDER, "eng.(name)")}, security patch $patch"

    /** Asks the service, so not for the main thread. */
    fun text(context: Context, device: Device, app: String?): String = text(device, Store(context).run {
        app?.let(Logs::system)?.takeIf { it.isNotEmpty() }?.let { system = it }
        if (app != null) {
            Watch.keepRestartLog(context, this)
            val now = System.currentTimeMillis()
            recentLog = Logs.between(maxOf(now - RECENT, Watch.restartEnd(context, this)), now, origin = now)
            // Missing if the service ended in the middle of the test.
            quick?.takeIf { it.overall == Status.FAILED && quickLog.isEmpty() }?.let { quickLog = Logs.between(it.time, it.time + QUICK, mine = true) }
        }
        listOf(
            quick(quick, service("quick"), Texts.english(context)),
            restart(restart, service("restart"), Watch.boots(context), Texts.english(context)),
            night(night, service("night"), Texts.english(context)),
            system.takeIf { it.isNotEmpty() }?.let { Part(emptyList(), listOf("System, and how it treats the app of the service:") + it) },
            // While the test runs, they are still in the file.
            (if (nightRuns) Logs.night(context, night) else nightLog).takeIf { it.isNotEmpty() && night.size > 1 }?.let { Part(emptyList(), listOf("Log before the service ended:") + it) },
            log("Log of the quick test, in s since its start:", quickLog),
            log("Log of the restart, in s since the phone started:", restartLog),
            if (app == null) log("No new log, because the service does not run or gives this app no access. The last one:", recentLog.ifEmpty { listOf("none") })
            else log("Log of the last hour, in s before the report:", recentLog.ifEmpty { listOf("nothing about the service") }),
        )
    })

    private const val RECENT = 60 * 60_000L
    private const val QUICK = 90_000L

    private fun log(title: String, lines: List<String>) = lines.takeIf { it.isNotEmpty() }?.let { Part(emptyList(), listOf(title) + it) }

    /** The results of a test, and lines for those who look into it. */
    class Part(val results: List<String>, val details: List<String>)

    fun quick(result: QuickTest.Result?, service: String, texts: Texts) = result?.run {
        Part(
            listOf("Quick test with $service", summary(texts)) +
                Group.entries.map { "- ${texts.get(it.title)}: ${texts.get(status(it).title)}" },
            lines.filter { it.status == Status.FAILED }.map { "${it.group}: ${it.text}" },
        )
    }

    fun restart(test: RestartTest?, service: String, boots: Int, texts: Texts) = test?.run {
        Part(
            listOf("Restart test with $service") + result(texts, boots != bootsBefore),
            if (!decided) emptyList() else listOf("Restart test in s since the start: told=${told.seconds()} seen=${seen.seconds()} started=${started.seconds()} gave up=${gaveUp.seconds()}"),
        )
    }

    private fun Long?.seconds() = this?.div(1000)?.toString() ?: "-"

    fun night(samples: List<Sample>, service: String, texts: Texts) = samples.takeIf { it.size > 1 }?.let {
        val time = NightTest.sinceStart(it)
        Part(
            listOf("Night test with $service, times since its start") + NightTest.result(it, texts, time),
            listOf("Night test:") + NightTest.details(it, time),
        )
    }

    /** The details come last, so that they are what a link leaves out. */
    fun text(device: Device, parts: List<Part?>): String {
        val header = listOf("Tsuyu Check ${BuildConfig.VERSION_NAME}", "Service: ${device.service}", "Device: ${device.device}", device.android)
        val details = parts.filterNotNull().flatMap { it.details }
        return (listOf(header) + parts.filterNotNull().map { it.results } + listOf(if (details.isEmpty()) emptyList() else listOf("Details") + details.map { it.replace(ADDRESS, "(address)") }))
            .filter { it.isNotEmpty() }.joinToString("\n\n") { it.joinToString("\n") }
    }

    /** @param complete false if the report did not fit */
    class Link(val url: String, val complete: Boolean)

    fun link(device: Device, report: String): Link {
        val fields = listOf("template" to "device_report.yml", "title" to "Device report: ${device.device}",
            "device" to device.device, "android" to device.android, "service" to device.service, "report" to "")
        val url = NEW_ISSUE + "?" + fields.joinToString("&") { (key, value) -> "$key=${encode(value)}" }
        if (url.length + encode(report).length <= MAX_URL) return Link(url + encode(report), true)
        val cut = "\n(shortened)"
        var room = MAX_URL - url.length - encode(cut).length
        val fitting = StringBuilder()
        for (line in report.lines()) {
            room -= encode(line + "\n").length
            if (room < 0) break
            fitting.append(line).append('\n')
        }
        return Link(url + encode(fitting.toString().trimEnd() + cut), false)
    }

    // The encoder is for forms, where a space is a plus.
    private fun encode(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
}

/** The result in a word, null for what was not tested. */
val Status?.title get() = when (this) {
    Status.PASSED -> R.string.status_passed
    Status.FAILED -> R.string.status_failed
    Status.NOT_OFFERED -> R.string.status_not_offered
    null -> R.string.status_not_tested
}

val Group.title get() = when (this) {
    Group.SERVICE -> R.string.group_service
    Group.RIGHTS -> R.string.group_rights
    Group.USER_SERVICE -> R.string.group_user_service
    Group.COMMANDS -> R.string.group_commands
    Group.EXTENSION -> R.string.group_extension
    Group.INSTALL -> R.string.group_install
    Group.STATES -> R.string.group_states
    Group.COMPONENTS -> R.string.group_components
    Group.HIDE -> R.string.group_hide
    Group.APP_OPS -> R.string.group_app_ops
    Group.PERMISSIONS -> R.string.group_permissions
    Group.DATA -> R.string.group_data
    Group.CACHE -> R.string.group_cache
    Group.SETTINGS -> R.string.group_settings
    Group.EVENTS -> R.string.group_events
}
