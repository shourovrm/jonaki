package app.jonaki.feature.chat

/** The questions of one ```quiz block in an answer (D-206). */
data class Quiz(val questions: List<QuizQuestion>)

data class QuizQuestion(
    val text: String,
    val options: List<String>,
    val correctIndex: Int,
    /** Why the correct option is right, shown after a pick. */
    val reason: String,
)

/**
 * Reads the block the teach skill describes:
 *
 *     Q: What does DNS return?
 *     - a) A password
 *     - b) An IP address *
 *     Why: DNS turns a name into an IP address.
 *
 * The star marks the correct option. A block with a mistake in it gives
 * null and is shown as plain code, because a quiz with a missing or a
 * second correct option would mark the user's answers wrongly.
 */
object QuizParser {
    private const val QUESTION_START = "Q:"
    private const val REASON_START = "Why:"
    private val optionPattern = Regex("""^[-*]\s+(?:[a-zA-Z][).]\s+)?(.+?)(\s+\*)?$""")

    fun parse(block: String): Quiz? {
        val lines = block.lines().map(String::trim).filter(String::isNotEmpty)
        if (lines.firstOrNull()?.startsWith(QUESTION_START) != true) return null

        val questions = mutableListOf<QuizQuestion>()
        var start = 0
        while (start < lines.size) {
            var end = start + 1
            while (end < lines.size && !lines[end].startsWith(QUESTION_START)) end += 1
            questions += questionFrom(lines.subList(start, end)) ?: return null
            start = end
        }
        return Quiz(questions)
    }

    private fun questionFrom(lines: List<String>): QuizQuestion? {
        val options = mutableListOf<String>()
        val correctIndexes = mutableListOf<Int>()
        var reason = ""
        for (line in lines.drop(1)) {
            if (line.startsWith(REASON_START)) {
                reason = line.removePrefix(REASON_START).trim()
                continue
            }
            val option = optionPattern.matchEntire(line) ?: return null
            if (option.groupValues[2].isNotEmpty()) correctIndexes += options.size
            options += option.groupValues[1]
        }
        if (options.size < 2 || correctIndexes.size != 1) return null
        return QuizQuestion(lines.first().removePrefix(QUESTION_START).trim(), options, correctIndexes.single(), reason)
    }
}

/** What the user picked: the option's index by the question's index. */
object QuizAnswers {
    fun score(quiz: Quiz, picks: Map<Int, Int>): Int =
        quiz.questions.withIndex().count { (index, question) -> picks[index] == question.correctIndex }

    /** The chat message that tells the model the result: "Quiz: 1 ✓, 2 ✗ (I picked a). Score: 1/2". */
    fun message(quiz: Quiz, picks: Map<Int, Int>): String {
        val marks = quiz.questions.mapIndexed { index, question ->
            val pick = picks.getValue(index)
            if (pick == question.correctIndex) "${index + 1} ✓" else "${index + 1} ✗ (I picked ${letterOf(pick)})"
        }
        return "Quiz: ${marks.joinToString(", ")}. Score: ${score(quiz, picks)}/${quiz.questions.size}"
    }

    fun letterOf(optionIndex: Int): Char = 'a' + optionIndex
}
