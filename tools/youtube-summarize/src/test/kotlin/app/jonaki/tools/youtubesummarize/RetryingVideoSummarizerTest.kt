package app.jonaki.tools.youtubesummarize

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** D-190: a busy Gemini is asked again after 2, 4 and 8 seconds, then once on the other model. */
class RetryingVideoSummarizerTest {
    private val request = VideoRequest("https://www.youtube.com/watch?v=abc", "Summarise", null, null, false)
    private val waits = mutableListOf<Long>()
    private val busy = VideoAnswer.Failed("Gemini answered HTTP 503: overloaded", retryable = true)
    private val blocked = VideoAnswer.Failed("Gemini answered HTTP 403: PERMISSION_DENIED", retryable = false)

    private fun scripted(answers: List<VideoAnswer>): Pair<VideoSummarizer, () -> Int> {
        var calls = 0
        val summarizer = VideoSummarizer { answers[minOf(calls++, answers.lastIndex)] }
        return summarizer to { calls }
    }

    private fun retrying(primary: VideoSummarizer, fallback: VideoSummarizer? = null) =
        RetryingVideoSummarizer(primary, fallback, fallbackNote = "Used Gemini 3.8 Flash; Gemini 3.5 Flash Lite was busy.", wait = { millis -> waits += millis }, jitter = { it })

    @Test
    fun `busy twice then success waits 2 and 4 seconds`() = runBlocking {
        val (primary, calls) = scripted(listOf(busy, busy, VideoAnswer.Success("done", 10)))
        val answer = retrying(primary).summarize(request)
        assertEquals(VideoAnswer.Success("done", 10), answer)
        assertEquals(3, calls())
        assertEquals(listOf(2_000L, 4_000L), waits)
    }

    @Test
    fun `four busy answers on the first model make one call on the fallback`() = runBlocking {
        val (primary, primaryCalls) = scripted(listOf(busy))
        val (fallback, fallbackCalls) = scripted(listOf(VideoAnswer.Success("lite summary", 5)))
        val answer = retrying(primary, fallback).summarize(request) as VideoAnswer.Success
        assertEquals(4, primaryCalls())
        assertEquals(1, fallbackCalls())
        assertEquals(listOf(2_000L, 4_000L, 8_000L), waits)
        assertTrue(answer.text.startsWith("Used Gemini 3.8 Flash; Gemini 3.5 Flash Lite was busy.\n\n"))
        assertTrue(answer.text.endsWith("lite summary"))
    }

    @Test
    fun `a failure that is not retryable returns at once`() = runBlocking {
        val (primary, calls) = scripted(listOf(blocked))
        val (fallback, fallbackCalls) = scripted(listOf(VideoAnswer.Success("never", null)))
        assertEquals(blocked, retrying(primary, fallback).summarize(request))
        assertEquals(1, calls())
        assertEquals(0, fallbackCalls())
        assertTrue(waits.isEmpty())
    }

    @Test
    fun `a model that hangs leaves time for the fallback`() = runBlocking {
        val hanging = VideoSummarizer { awaitCancellation() }
        val (fallback, fallbackCalls) = scripted(listOf(VideoAnswer.Success("lite summary", 5)))
        val summarizer = RetryingVideoSummarizer(hanging, fallback, fallbackNote = "Used another model.", primaryMillis = 20)
        val answer = summarizer.summarize(request) as VideoAnswer.Success
        assertEquals(1, fallbackCalls())
        assertEquals("Used another model.\n\nlite summary", answer.text)
    }

    @Test
    fun `when the fallback is busy too the last failure comes back`() = runBlocking {
        val (primary, _) = scripted(listOf(busy))
        val fallbackBusy = VideoAnswer.Failed("Gemini answered HTTP 429: RESOURCE_EXHAUSTED", retryable = true)
        val (fallback, _) = scripted(listOf(fallbackBusy))
        assertEquals(fallbackBusy, retrying(primary, fallback).summarize(request))
    }
}
