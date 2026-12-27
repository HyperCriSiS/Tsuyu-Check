package moe.shizuku.apicheck

import java.text.SimpleDateFormat
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class LogsTest {

    private val begin = 1_700_000_000_000L

    private fun sample(minutes: Long, answers: Boolean = true, started: Long? = 0) = Sample(begin + minutes * 60_000, 3, minutes * 60_000, answers,
        started?.times(60_000)?.takeIf { answers }, screenOn = false, charging = false, doze = true, battery = 62)

    private fun line(seconds: Long, pid: Int, tag: String, text: String, level: String = "I") =
        "     ${(begin / 1000) + seconds}.250  $pid  $pid $level $tag    : $text"

    private val log = listOf(
        "--------- beginning of main",
        line(60, 900, "ShizukuServer", "long before"),
        line(1300, 900, "ShizukuServer", "answers"),
        line(1310, 700, "ActivityManager", "Killing 4711:com.example.chat/u0a99 (adj 900): empty"),
        line(1320, 700, "ActivityManager", "Killing 900:moe.shizuku.privileged.api/u0a1 (adj 900): stop com.example.cleaner.pro"),
        line(1330, 300, "adbd", "adbd service requested 'shell:pm list packages'"),
        line(1331, 300, "adbd", "adbd stopping"),
        line(1332, 900, "AndroidRuntime", "FATAL EXCEPTION: main", "E"),
        line(1333, 901, "AndroidRuntime", "FATAL EXCEPTION: main", "E"),
        line(2500, 300, "adbd", "adbd started"),
    )

    @Test
    fun keepsWhatIsAboutTheEnd() {
        assertEquals(listOf(
            "+0:21.40 I ShizukuServer: answers",
            "+0:22.00 I ActivityManager: Killing 900:moe.shizuku.privileged.api/u0a1 (adj 900): stop (app)",
            "+0:22.11 I adbd: adbd stopping",
            "+0:22.12 E AndroidRuntime: FATAL EXCEPTION: main",
        ), Logs.ends(log.asSequence(), listOf(sample(0), sample(20), sample(40, answers = false))))
    }

    @Test
    fun looksUntilTheNewStart() {
        // Restarted after 22 minutes, seen after 40.
        assertEquals(listOf("+0:21.40 I ShizukuServer: answers", "+0:22.00 I ActivityManager: Killing 900:moe.shizuku.privileged.api/u0a1 (adj 900): stop (app)",
            "+0:22.11 I adbd: adbd stopping", "+0:22.12 E AndroidRuntime: FATAL EXCEPTION: main"),
            Logs.ends(log.asSequence(), listOf(sample(20), sample(40, started = 22))).map { it.replace("+0:01", "+0:21").replace("+0:02", "+0:22") })
    }

    @Test
    fun saysNothingAboutAQuietNight() {
        assertEquals(emptyList<String>(), Logs.ends(log.asSequence(), listOf(sample(0), sample(20), sample(40))))
        assertEquals(listOf("+0:00 nothing in the log until +0:20"), Logs.ends(emptySequence(), listOf(sample(0), sample(20, answers = false))))
    }

    @Test
    fun leavesOutWhatIsPrivate() {
        assertEquals("Killing 1:(app)/u0a5: com.miui.powerkeeper", Logs.clean("Killing 1:org.example.diary/u0a5: com.miui.powerkeeper"))
        assertEquals("at com.android.server.am.ActivityManagerService in com.miui.powerkeeper", Logs.clean("at com.android.server.am.ActivityManagerService in com.miui.powerkeeper"))
        assertEquals("connected to adb-(device)._adb-tls-connect._tcp", Logs.clean("connected to adb-1A2B3C4D5E6F7G-abCdEf._adb-tls-connect._tcp"))
        assertEquals("network ssid=(network), bssid: (network)", Logs.clean("network ssid=\"Our home\", bssid: example"))
        assertEquals("hostname: (name), port: 0", Logs.clean("hostname: Android_AB12CD34, port: 0"))
        assertEquals("key of (name) (key)", Logs.clean("key of max@example QAAAAL0fkZ3Jc0Yh1mW2qk5n7r9t0v3x5z7B9D1F3H5J7L9N"))
    }

    @Test
    fun picksWhatIsAboutTheService() {
        val calls = log + line(1334, 900, "ShizukuServer", "call of io.github.hypercrisis.tsuyucheck")
        val from = begin + 1300_000
        assertEquals(listOf("0.3 I ShizukuServer: answers", "20.3 I ActivityManager: Killing 900:moe.shizuku.privileged.api/u0a1 (adj 900): stop (app)",
            "31.3 I adbd: adbd stopping", "32.3 E AndroidRuntime: FATAL EXCEPTION: main"), Logs.pick(calls.asSequence(), from, from + 60_000, mine = false))
        assertEquals("34.3 I ShizukuServer: call of io.github.hypercrisis.tsuyucheck", Logs.pick(calls.asSequence(), from, from + 60_000, mine = true).last())
        assertEquals("-25.8 I ShizukuServer: call of io.github.hypercrisis.tsuyucheck", Logs.pick(calls.asSequence(), from, from + 60_000, mine = true, origin = from + 60_000).last())
        assertEquals(emptyList<String>(), Logs.pick(sequenceOf(line(1301, 700, "UsbDeviceManager", "\tat com.android.server.usb.UsbService.start(UsbService.java:1)")), from, from + 60_000, mine = false))
        assertEquals(emptyList<String>(), Logs.pick(sequenceOf(line(1301, 900, "BinderSender", "Uid 10123 starts")), from, from + 60_000, mine = false))
    }

    @Test
    fun leavesOutNamesThatSomebodyGave() {
        assertEquals("joined (text), not trusted", Logs.clean("joined \"Our home\", not trusted"))
        assertEquals("SSID: (network), BSSID: (network)", Logs.clean("SSID: Our home, BSSID: example"))
        assertEquals("open failed: (file), gone", Logs.clean("open failed: /storage/emulated/0/Documents/my diary.txt, gone"))
        assertEquals("access of (app) and (app)", Logs.clean("access of org.example.diary and com.example"))
    }

    @Test
    fun endsOfTheApp() {
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).parse("2026-12-24 07:00")!!.time
        assertEquals(listOf("sys.usb.config=adb", "ended 90 min before this: reason=10 (USER REQUESTED) subreason=21 (FORCE STOP) status=0, stop moe.shizuku.privileged.api due to from pid 4964"),
            Logs.exits(listOf("sys.usb.config=adb", "", "  timestamp=2026-12-24 05:30:00.000 pid=1 user=0",
                "  process=moe.shizuku.privileged.api reason=10 (USER REQUESTED) subreason=21 (FORCE STOP) status=0",
                "  description=stop moe.shizuku.privileged.api due to from pid 4964"), now))
    }
}
