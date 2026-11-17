package app.jonaki.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ApprovalTitleResourceTest {
    @Test
    fun writeFileHasItsOwnTitle() {
        assertEquals(R.string.chat_approval_title_write_file, approvalTitleResource("write_file"))
    }

    @Test
    fun unknownToolHasNoTitleOfItsOwn() {
        assertNull(approvalTitleResource("no_such_tool"))
    }
}
