package app.jonaki.feature.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.jonaki.core.ui.CodeBlockView
import app.jonaki.core.ui.JonakiTheme
import app.jonaki.core.ui.MarkdownBlock
import app.jonaki.core.ui.ThemeMode

private const val QUIZ_LANGUAGE = "quiz"

/** A code block of an answer: a ```quiz block becomes a card to tap, any other one stays code. */
@Composable
internal fun AnswerCodeBlock(block: MarkdownBlock.CodeBlock, isStreaming: Boolean, onSendQuiz: (String) -> Unit) {
    if (block.language != QUIZ_LANGUAGE) {
        CodeBlockView(block.code, block.language)
        return
    }
    // Half a quiz would show its answer key as code, so it waits for the whole answer.
    if (isStreaming) return
    val quiz = remember(block.code) { QuizParser.parse(block.code) }
    if (quiz == null) {
        CodeBlockView(block.code, block.language)
    } else {
        QuizCard(quiz, onSendQuiz)
    }
}

/**
 * Questions with options to tap. The first pick counts and is marked at once
 * on the phone; after the last question the result can be sent to the model.
 */
@Composable
internal fun QuizCard(quiz: Quiz, onSend: (String) -> Unit) {
    var picks by rememberSaveable(quiz) { mutableStateOf(emptyMap<Int, Int>()) }
    var isSent by rememberSaveable(quiz) { mutableStateOf(false) }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            quiz.questions.forEachIndexed { index, question ->
                QuizQuestionView(
                    number = index + 1,
                    question = question,
                    pick = picks[index],
                    onPick = { optionIndex -> picks = picks + (index to optionIndex) },
                )
            }
            if (picks.size == quiz.questions.size) {
                Text(
                    stringResource(R.string.chat_quiz_score, QuizAnswers.score(quiz, picks), quiz.questions.size),
                    style = MaterialTheme.typography.titleMedium,
                )
                Button(
                    enabled = !isSent,
                    onClick = {
                        isSent = true
                        onSend(QuizAnswers.message(quiz, picks))
                    },
                ) {
                    Text(stringResource(if (isSent) R.string.chat_quiz_sent else R.string.chat_quiz_send))
                }
            }
        }
    }
}

@Composable
private fun QuizQuestionView(number: Int, question: QuizQuestion, pick: Int?, onPick: (Int) -> Unit) {
    Column(Modifier.selectableGroup()) {
        Text(
            "$number. ${question.text}",
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
        )
        question.options.forEachIndexed { index, option ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .selectable(
                        selected = pick == index,
                        enabled = pick == null,
                        role = Role.RadioButton,
                        onClick = { onPick(index) },
                    ),
            ) {
                RadioButton(selected = pick == index, onClick = null)
                Text("${QuizAnswers.letterOf(index)}) $option", style = MaterialTheme.typography.bodyLarge)
            }
        }
        if (pick != null) {
            QuizFeedback(question, isCorrect = pick == question.correctIndex)
        }
    }
}

@Composable
private fun QuizFeedback(question: QuizQuestion, isCorrect: Boolean) {
    val verdict = if (isCorrect) {
        stringResource(R.string.chat_quiz_correct)
    } else {
        stringResource(R.string.chat_quiz_wrong, QuizAnswers.letterOf(question.correctIndex).toString())
    }
    Text(
        "$verdict ${question.reason}".trim(),
        style = MaterialTheme.typography.bodyMedium,
        color = if (isCorrect) MaterialTheme.colorScheme.primary else JonakiTheme.colors.deny,
    )
}

// D-029 check: 360 dp wide, font scale 1.3, an option that wraps.
@Preview(name = "Quiz", widthDp = 360, fontScale = 1.3f)
@Composable
private fun QuizCardPreview() {
    val question = QuizQuestion(
        text = "What does DNS return?",
        options = listOf("A password", "An IP address, the number of the server", "The full page"),
        correctIndex = 1,
        reason = "DNS turns a name into an IP address.",
    )
    JonakiTheme(ThemeMode.DARK) {
        QuizCard(Quiz(listOf(question)), onSend = {})
    }
}
