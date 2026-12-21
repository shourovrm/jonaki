package app.jonaki.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuizTest {
    private val block = """
        Q: What does DNS return?
        - a) A password
        - b) An IP address *
        - c) The full page
        Why: DNS turns a name into an IP address.

        Q: Who asks the resolver?
        - a) Your browser *
        - b) The website
        Why: The browser needs the address first.
    """.trimIndent()

    @Test
    fun readsQuestionsOptionsAnswersAndReasons() {
        val quiz = QuizParser.parse(block)!!

        assertEquals(2, quiz.questions.size)
        assertEquals(
            QuizQuestion("What does DNS return?", listOf("A password", "An IP address", "The full page"), 1, "DNS turns a name into an IP address."),
            quiz.questions[0],
        )
        assertEquals(0, quiz.questions[1].correctIndex)
    }

    @Test
    fun aQuestionWithoutExactlyOneCorrectOptionIsNoQuiz() {
        assertNull(QuizParser.parse("Q: One?\n- a) x\n- b) y"))
        assertNull(QuizParser.parse("Q: Two?\n- a) x *\n- b) y *"))
    }

    @Test
    fun otherTextIsNoQuiz() {
        assertNull(QuizParser.parse(""))
        assertNull(QuizParser.parse("- a) x *\n- b) y"))
        assertNull(QuizParser.parse("Q: One?\n- a) x *\n- b) y\nsome other line"))
    }

    @Test
    fun theMessageNamesTheWrongPicksAndTheScore() {
        val quiz = QuizParser.parse(block)!!

        assertEquals("Quiz: 1 ✗ (I picked c), 2 ✓. Score: 1/2", QuizAnswers.message(quiz, mapOf(0 to 2, 1 to 0)))
    }
}
