package app.jonaki.run

import app.jonaki.feature.chat.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaModeCallTest {
    private val everything = MediaCallOptions(
        isHighQuality = true,
        aspectRatio = "16:9",
        durationSeconds = 6,
        resolution = "720p",
    )

    @Test
    fun withNoSettingOnlyThePromptIsSent() {
        assertEquals("""{"prompt":"a blue door"}""", MediaModeCall.arguments("  a blue door \n", MediaKind.PICTURE).toString())
    }

    @Test
    fun aPictureTakesQualityAndShapeButNoVideoSetting() {
        assertEquals(
            """{"prompt":"a door","quality":"high","aspect_ratio":"16:9"}""",
            MediaModeCall.arguments("a door", MediaKind.PICTURE, everything).toString(),
        )
    }

    @Test
    fun attachedPicturesGoAlongWithAPictureOnly() {
        val options = MediaCallOptions(referenceImages = listOf("inbox/photo.jpg"))

        assertEquals(
            """{"prompt":"make it night","reference_images":["inbox/photo.jpg"]}""",
            MediaModeCall.arguments("make it night", MediaKind.PICTURE, options).toString(),
        )
        assertEquals("""{"prompt":"make it night"}""", MediaModeCall.arguments("make it night", MediaKind.VIDEO, options).toString())
    }

    @Test
    fun standardQualityIsSentWhenTheUserChoseIt() {
        val arguments = MediaModeCall.arguments("a door", MediaKind.PICTURE, MediaCallOptions(isHighQuality = false))

        assertEquals("""{"prompt":"a door","quality":"standard"}""", arguments.toString())
    }

    @Test
    fun aVectorImageTakesShapeButNoQuality() {
        assertEquals(
            """{"prompt":"a logo","aspect_ratio":"16:9"}""",
            MediaModeCall.arguments("a logo", MediaKind.VECTOR, everything).toString(),
        )
    }

    @Test
    fun aVideoTakesLengthAndSizeButNoPictureSetting() {
        assertEquals(
            """{"prompt":"a river","duration_seconds":6,"resolution":"720p"}""",
            MediaModeCall.arguments("a river", MediaKind.VIDEO, everything).toString(),
        )
    }
}
