package moe.shizuku.apicheck

import moe.shizuku.apicheck.Checks.Group
import moe.shizuku.apicheck.Checks.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuickResultTest {

    private fun line(group: Group, status: Status, text: String = "check -> 1") = QuickTest.Line(group, status, text)

    @Test
    fun oneFailureCountsForTheGroup() {
        val result = QuickTest.Result(1, false, listOf(
            line(Group.DATA, Status.PASSED), line(Group.DATA, Status.FAILED), line(Group.DATA, Status.PASSED),
            line(Group.EVENTS, Status.PASSED), line(Group.HIDE, Status.NOT_OFFERED), line(Group.HIDE, Status.PASSED)))
        assertEquals(Status.FAILED, result.status(Group.DATA))
        assertEquals(Status.PASSED, result.status(Group.EVENTS))
        assertEquals(Status.NOT_OFFERED, result.status(Group.HIDE))
        assertNull(result.status(Group.INSTALL))
        assertEquals("Passed: 1. Failed: 1. Not available: 1. Not tested: 12. The test was ended early.", result.summary(EnglishTexts))
    }

    @Test
    fun storing() {
        val lines = listOf(line(Group.SERVICE, Status.PASSED), line(Group.INSTALL, Status.FAILED, "a -> b\n\tat c\nd"), line(Group.INSTALL, Status.PASSED, "e -> "))
        for (stored in listOf(lines, emptyList())) {
            val read = QuickTest.Result.read(QuickTest.Result(7, true, stored).store())
            assertEquals(stored, read.lines)
            assertEquals(7, read.time)
            assertEquals(true, read.finished)
        }
        assertEquals(emptyList<QuickTest.Line>(), QuickTest.Result.read("7 true\nGONE PASSED a -> b").lines)
    }
}
