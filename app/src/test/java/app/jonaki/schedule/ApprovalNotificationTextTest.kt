package app.jonaki.schedule

import org.junit.Assert.assertEquals
import org.junit.Test

class ApprovalNotificationTextTest {
    @Test
    fun questionAndDetailShareOneLine() {
        assertEquals("Write this file? notes/shopping.md", ApprovalNotification.textOf("Write this file?", "notes/shopping.md"))
    }

    @Test
    fun questionAloneWhenThereIsNoDetail() {
        assertEquals("Run this code?", ApprovalNotification.textOf("Run this code?", null))
        assertEquals("Run this code?", ApprovalNotification.textOf("Run this code?", ""))
    }
}
