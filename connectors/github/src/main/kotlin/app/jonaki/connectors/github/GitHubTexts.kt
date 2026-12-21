package app.jonaki.connectors.github

import java.util.Base64
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Turns GitHub's JSON answers into plain text for the model. */
internal object GitHubTexts {
    fun repositories(rows: List<JsonObject>): String = linesOrNone(rows, "No repositories.") { row ->
        val visibility = if (row.text("private") == "true") "private" else "public"
        "- ${row.text("full_name")} ($visibility): ${row.text("description") ?: "no description"}"
    }

    fun codeMatches(rows: List<JsonObject>): String = linesOrNone(rows, "No code matches.") { row ->
        "- ${row.child("repository")?.text("full_name")}: ${row.text("path")}"
    }

    /** GitHub counts a pull request as an issue; the repository is named because a search covers many. */
    fun issues(rows: List<JsonObject>): String = linesOrNone(rows, "No issues or pull requests.") { row ->
        val kind = if (isPullRequest(row)) "pull request" else "issue"
        val repository = row.text("repository_url").orEmpty().substringAfter("/repos/")
        "- $repository#${row.text("number")} ($kind, ${row.text("state")}): ${row.text("title")}"
    }

    fun issue(issue: JsonObject, comments: List<JsonObject>): String = buildString {
        val kind = if (isPullRequest(issue)) "Pull request" else "Issue"
        appendLine("$kind #${issue.text("number")} (${issue.text("state")}): ${issue.text("title")}")
        appendLine("By ${authorOf(issue)}, ${issue.text("created_at")}")
        appendLine()
        appendLine(issue.text("body") ?: "(no text)")
        for (comment in comments) {
            appendLine()
            appendLine("Comment by ${authorOf(comment)}, ${comment.text("created_at")}:")
            appendLine(comment.text("body") ?: "(no text)")
        }
    }.trimEnd()

    fun folder(folder: JsonObject): String = linesOrNone(folder["entries"].objects(), "The folder is empty.") { entry ->
        val mark = if (entry.text("type") == "dir") "/" else ""
        "- ${entry.text("path")}$mark"
    }

    /** Null when GitHub left the content out, as it does above 1 MB, or when the path is not a file. */
    fun fileContent(file: JsonObject): String? {
        if (file.text("encoding") != "base64") {
            return null
        }
        return String(Base64.getMimeDecoder().decode(file.text("content").orEmpty()), Charsets.UTF_8)
    }

    fun isPullRequest(issue: JsonObject): Boolean = "pull_request" in issue

    private fun authorOf(row: JsonObject): String = row.child("user")?.text("login") ?: "unknown"

    private fun linesOrNone(rows: List<JsonObject>, none: String, lineOf: (JsonObject) -> String): String {
        if (rows.isEmpty()) {
            return none
        }
        return rows.joinToString("\n") { row -> lineOf(row) }
    }
}

internal fun JsonElement?.objects(): List<JsonObject> = (this as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

internal fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.child(key: String): JsonObject? = this[key] as? JsonObject
