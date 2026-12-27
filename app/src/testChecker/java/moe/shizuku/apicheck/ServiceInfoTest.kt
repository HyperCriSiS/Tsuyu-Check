package moe.shizuku.apicheck

import moe.shizuku.apicheck.ServiceInfo.Kind
import moe.shizuku.apicheck.ServiceInfo.Step
import org.junit.Assert.assertEquals
import org.junit.Test

class ServiceInfoTest {

    private val service = ServiceInfo(Kind.TSUYU, "Tsuyu", "1.2.3-tsuyu", running = true, root = false, access = true, refused = false, "com.example.app")

    @Test
    fun kind() {
        assertEquals(Kind.TSUYU, ServiceInfo.kind(true, null))
        assertEquals(Kind.TSUYU, ServiceInfo.kind(false, "14.3.3-tsuyu"))
        assertEquals(Kind.SHIZUKU, ServiceInfo.kind(false, "13.6.0.r1086.2650830c"))
        assertEquals(Kind.FORK, ServiceInfo.kind(false, "13.6.0.r1349-example"))
        assertEquals(Kind.SHIZUKU, ServiceInfo.kind(false, null))
    }

    @Test
    fun nextStep() {
        assertEquals(Step.NONE, service.next)
        assertEquals(Step.ASK, service.copy(access = false).next)
        assertEquals(Step.OPEN, service.copy(access = false, refused = true).next)
        assertEquals(Step.OPEN, service.copy(running = false, access = false).next)
        assertEquals(Step.INSTALL, service.copy(kind = Kind.NONE, running = false, access = false).next)
    }

    @Test
    fun line() {
        assertEquals("Tsuyu 1.2.3-tsuyu, started with adb", service.line)
        assertEquals("Tsuyu 1.2.3-tsuyu, started with root", service.copy(root = true).line)
        assertEquals("Tsuyu 1.2.3-tsuyu, not running", service.copy(running = false).line)
        assertEquals("Tsuyu 1.2.3-tsuyu, started with adb, start on boot off", service.copy(startsOnBoot = false).line)
        assertEquals("Tsuyu 1.2.3-tsuyu, started with adb, without WRITE_SECURE_SETTINGS", service.copy(changesSettings = false).line)
        assertEquals("Tsuyu 1.2.3-tsuyu, not running", service.copy(running = false, changesSettings = false).line)
    }
}
