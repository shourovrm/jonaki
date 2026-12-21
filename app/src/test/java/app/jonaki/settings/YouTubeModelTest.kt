package app.jonaki.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class YouTubeModelTest {
    @Test
    fun noChoiceOrARetiredModelGivesTheDefault() {
        assertEquals(YouTubeModel.DEFAULT, YouTubeModel.fromId(null))
        assertEquals(YouTubeModel.DEFAULT, YouTubeModel.fromId("gemini-2.5-flash"))
        assertEquals(YouTubeModel.FLASH_3_8, YouTubeModel.fromId("gemini-3.8-flash"))
    }

    @Test
    fun everyModelFallsBackToAnotherOne() {
        for (model in YouTubeModel.entries) {
            assertNotEquals(model, model.fallback)
        }
    }
}
