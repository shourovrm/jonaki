package app.jonaki.tools.youtubesummarize

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

/**
 * Asks [primary] again when it says the service is busy, waiting 2, 4 and
 * 8 seconds between tries, and then once on [fallback], another model with
 * its own quota (D-190). A failure that is not retryable, such as a private
 * video, comes back at once. All tries on [primary] share [primaryMillis]:
 * a model that hangs must leave [fallback] part of the tool's 180 s.
 */
class RetryingVideoSummarizer(
    private val primary: VideoSummarizer,
    private val fallback: VideoSummarizer?,
    /** Put before the summary when [fallback] answered, so the model and the user know. */
    private val fallbackNote: String,
    private val primaryMillis: Long = PRIMARY_MILLIS,
    private val wait: suspend (millis: Long) -> Unit = { millis -> delay(millis) },
    /** Spreads the waits by up to a quarter either way so many phones do not retry in the same second. */
    private val jitter: (millis: Long) -> Long = { millis -> millis + Random.nextLong(-millis / 4, millis / 4 + 1) },
) : VideoSummarizer {

    override suspend fun summarize(request: VideoRequest): VideoAnswer {
        val answer = withTimeoutOrNull(primaryMillis) { askPrimary(request) }
            ?: VideoAnswer.Failed("no answer in ${primaryMillis / 1_000} seconds", retryable = true)
        if (!isBusy(answer) || fallback == null) {
            return answer
        }
        return when (val fallbackAnswer = fallback.summarize(request)) {
            is VideoAnswer.Success -> fallbackAnswer.copy(text = "$fallbackNote\n\n${fallbackAnswer.text}")
            is VideoAnswer.Failed -> fallbackAnswer
        }
    }

    private suspend fun askPrimary(request: VideoRequest): VideoAnswer {
        var answer = primary.summarize(request)
        for (waitMillis in WAITS_MILLIS) {
            if (!isBusy(answer)) {
                return answer
            }
            wait(jitter(waitMillis))
            answer = primary.summarize(request)
        }
        return answer
    }

    private fun isBusy(answer: VideoAnswer): Boolean = answer is VideoAnswer.Failed && answer.retryable

    companion object {
        const val PRIMARY_MILLIS = 100_000L
        val WAITS_MILLIS: List<Long> = listOf(2_000L, 4_000L, 8_000L)
    }
}
