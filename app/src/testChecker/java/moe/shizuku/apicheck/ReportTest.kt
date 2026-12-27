package moe.shizuku.apicheck

import java.net.URLDecoder
import moe.shizuku.apicheck.Checks.Group
import moe.shizuku.apicheck.Checks.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportTest {

    private val device = Report.Device("Example One (example)", Report.build("16", "36.1", "ABC1.250101.001", "2026-01-05"), "Tsuyu 1.2.3-tsuyu, started with adb")

    private val quick = QuickTest.Result(1, true, listOf(
        QuickTest.Line(Group.SERVICE, Status.PASSED, "binder -> version 13"),
        QuickTest.Line(Group.INSTALL, Status.PASSED, "installPackage dry run -> result 0"),
        QuickTest.Line(Group.INSTALL, Status.FAILED, "no exception -> java.io.IOException: no route to 10.0.0.7\n\tat Example.run(Example.java:7)"),
        QuickTest.Line(Group.HIDE, Status.NOT_OFFERED, "setAppHidden on -> result 1"),
    ))

    private fun url(link: Report.Link) = link.url.substringAfter('?').split("&").associate {
        URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
    }

    @Test
    fun reportWithoutResults() {
        assertEquals("Tsuyu Check ${BuildConfig.VERSION_NAME}\nService: Tsuyu 1.2.3-tsuyu, started with adb\nDevice: Example One (example)\n" +
            "Android 16 (SDK 36.1), ABC1.250101.001, security patch 2026-01-05", Report.text(device, listOf(null, null, null)))
    }

    @Test
    fun reportWithResults() {
        val restart = RestartTest(4, told = 30_000, seen = 50_000, started = 47_300)
        val night = listOf(Sample(1_700_000_000_000, 5, 600_000, true, 60_000, false, true, false, 80), Sample(1_700_001_500_000, 5, 2_100_000, true, 60_000, false, true, true, 81))
        val text = Report.text(device, listOf(
            Report.quick(quick, "Tsuyu 1", EnglishTexts), Report.restart(restart, "Tsuyu 2", 5, EnglishTexts), Report.night(night, "Tsuyu 3", EnglishTexts)))
        assertEquals("""
            Quick test with Tsuyu 1
            Passed: 1. Failed: 1. Not available: 1. Not tested: 12.
            - The service answers: Passed
            - The service may give access to apps: Not tested
            - Apps can run their own code: Not tested
            - Apps can run shell commands: Not tested
            - The functions of Tsuyu answer: Not tested
            - Install, update and remove an app: Failed
            - Switch off, suspend and stop an app: Not tested
            - Switch off a part of an app: Not tested
            - Hide an app: Not available here
            - Change app operations: Not tested
            - Grant and revoke a permission: Not tested
            - Clear the data of an app: Not tested
            - Clear the cache of an app: Not tested
            - Change a protected setting: Not tested
            - Notice changes to apps: Not tested

            Restart test with Tsuyu 2
            The service came back 47 seconds after the phone started.
            The service does not tell who started it.

            Night test with Tsuyu 3, times since its start
            The service ran the whole time: 25 min, 2 checks.

            Details
            INSTALL: no exception -> java.io.IOException: no route to (address)
            ${"\t"}at Example.run(Example.java:7)
            Restart test in s since the start: told=30 seen=50 started=47 gave up=-
            Night test:
            +0:00, running, since -0:09, screen off, charging, 80%
            +0:25, running, since -0:09, screen off, charging, Doze, 81%
        """.trimIndent(), text.substringAfter("\n\n"))
    }

    @Test
    fun addressesAreMasked() {
        for (address in listOf("fe80::1a2b:3c4d", "00:11:22:33:44:55", "10.0.0.7")) {
            val text = Report.text(device, listOf(Report.Part(emptyList(), listOf("failed to reach $address now"))))
            assertFalse(address, address in text)
            assertTrue(text, text.endsWith("failed to reach (address) now"))
        }
        assertTrue("127.0.0.1" in Report.text(device, listOf(Report.Part(emptyList(), listOf("127.0.0.1")))))
    }

    @Test
    fun nameOfTheBuilderIsMasked() {
        assertEquals("Android 16 (SDK 36), example-userdebug 16 ABC1 eng.(name).20260101 test-keys, security patch 2026-01-05",
            Report.build("16", "36", "example-userdebug 16 ABC1 eng.max.20260101 test-keys", "2026-01-05"))
    }

    @Test
    fun linkCarriesTheFields() {
        val report = "50% & more\n+0:25 #1 ä"
        val link = Report.link(device, report)
        assertTrue(link.complete)
        assertTrue(link.url.startsWith("https://github.com/HyperCriSiS/Tsuyu-Check/issues/new?template=device_report.yml&"))
        assertFalse("+" in link.url)
        assertEquals(mapOf("template" to "device_report.yml", "title" to "Device report: Example One (example)", "device" to device.device,
            "android" to device.android, "service" to device.service, "report" to report), url(link))
    }

    @Test
    fun longReportIsShortened() {
        val report = "First\n" + "a line with ä\n".repeat(1000)
        val link = Report.link(device, report)
        assertFalse(link.complete)
        assertTrue(link.url.length in Report.MAX_URL - 100..Report.MAX_URL)
        val sent = url(link).getValue("report")
        assertTrue(sent.startsWith("First\na line with ä\n"))
        assertTrue(sent.endsWith("\na line with ä\n(shortened)"))
    }

    @Test
    fun longestReportThatFits() {
        val rest = Report.MAX_URL - Report.link(device, "").url.length
        assertTrue(Report.link(device, "a".repeat(rest)).run { complete && url.length == Report.MAX_URL })
        assertFalse(Report.link(device, "a".repeat(rest + 1)).complete)
    }
}
