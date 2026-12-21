package app.jonaki.connectors.github

import app.jonaki.core.toolapi.Capability
import app.jonaki.core.toolapi.SideEffect
import app.jonaki.core.toolapi.Tool
import app.jonaki.core.toolapi.ToolContext
import app.jonaki.core.toolapi.ToolOutput
import app.jonaki.core.toolapi.intArgument
import app.jonaki.core.toolapi.stringArgument
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * The user's GitHub account through a token they made (D-215). Reading runs
 * at once; creating an issue and commenting are public to others, so they
 * ask each time. The token's own permissions limit what GitHub allows.
 */
class GitHubTool(private val token: String, private val baseUrl: String = "https://api.github.com") : Tool {
    override val name: String = "github"

    override val promptLine: String =
        "github: the user's GitHub account: list and search repositories, read files, issues and pull requests, create an issue, comment"

    override val guidelines: List<String> = listOf(
        "For a repository on GitHub use github, not web_fetch: it also reaches the user's private repositories.",
    )

    override val parameterSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("action") {
                put("type", "string")
                putJsonArray("enum") {
                    for (action in Action.entries) {
                        add(action.argument)
                    }
                }
            }
            putJsonObject("repo") {
                put("type", "string")
                put("description", "owner/name; for every action except repos and the searches")
            }
            putJsonObject("query") {
                put("type", "string")
                put("description", "search_repos, search_code, search_issues: words and GitHub qualifiers such as repo:owner/name or is:open")
            }
            putJsonObject("path") {
                put("type", "string")
                put("description", "read: a file or a folder; the top folder when left out")
            }
            putJsonObject("ref") {
                put("type", "string")
                put("description", "read: a branch, tag or commit; the default branch when left out")
            }
            putJsonObject("number") {
                put("type", "integer")
                put("description", "issue, comment: the number of the issue or pull request")
            }
            putJsonObject("state") {
                put("type", "string")
                put("description", "issues: open (default), closed or all")
            }
            putJsonObject("title") {
                put("type", "string")
                put("description", "create_issue")
            }
            putJsonObject("body") {
                put("type", "string")
                put("description", "create_issue, comment: the text, in Markdown")
            }
        }
        putJsonArray("required") { add("action") }
    }

    override val sideEffect: SideEffect = SideEffect.CHANGES
    override val requiredCapabilities: Set<Capability> = emptySet()
    override val timeLimit: Duration = 60.seconds

    override fun sideEffectOf(arguments: JsonObject): SideEffect {
        val action = Action.fromArgument(arguments.stringArgument("action"))
        if (action == Action.CREATE_ISSUE || action == Action.COMMENT) {
            return SideEffect.CHANGES
        }
        return SideEffect.READ_ONLY
    }

    /** A post can be read by others and may send them a message. */
    override fun isVeryRiskyOf(arguments: JsonObject): Boolean = sideEffectOf(arguments) == SideEffect.CHANGES

    /** Anyone can write in an issue or a public repository. */
    override fun outsideContentSourceOf(arguments: JsonObject): String =
        listOfNotNull("github.com", arguments.stringArgument("repo")).joinToString("/")

    override fun actionOf(arguments: JsonObject): String? = arguments.stringArgument("action")

    override val ruleActions: List<String> = listOf(Action.CREATE_ISSUE.argument, Action.COMMENT.argument)

    private enum class Action(val argument: String) {
        REPOS("repos"),
        SEARCH_REPOS("search_repos"),
        SEARCH_CODE("search_code"),
        SEARCH_ISSUES("search_issues"),
        READ("read"),
        ISSUES("issues"),
        ISSUE("issue"),
        CREATE_ISSUE("create_issue"),
        COMMENT("comment"),
        ;

        companion object {
            fun fromArgument(argument: String?): Action? = entries.firstOrNull { action -> action.argument == argument }
        }
    }

    override suspend fun run(arguments: JsonObject, context: ToolContext): ToolOutput {
        val api = GitHubApi(token, context.httpClient, baseUrl)
        return try {
            val text = textFor(arguments, api)
            ToolOutput.success(context.outputLimiter.limit(text, MAX_OUTPUT_CHARACTERS, name))
        } catch (wrongArgument: WrongArgument) {
            ToolOutput.error(wrongArgument.whatFailed, wrongArgument.whatToTryNext)
        } catch (failure: GitHubFailure) {
            ToolOutput.error(failure.message.orEmpty(), nextStepAfter(failure))
        }
    }

    private suspend fun textFor(arguments: JsonObject, api: GitHubApi): String =
        when (Action.fromArgument(arguments.stringArgument("action"))) {
            Action.REPOS -> {
                val rows = api.getJson("user/repos", mapOf("sort" to "pushed", "per_page" to ROWS))
                GitHubTexts.repositories(rows.objects())
            }
            Action.SEARCH_REPOS -> GitHubTexts.repositories(search("repositories", arguments, api))
            Action.SEARCH_CODE -> GitHubTexts.codeMatches(search("code", arguments, api))
            Action.SEARCH_ISSUES -> GitHubTexts.issues(search("issues", arguments, api))
            Action.READ -> read(arguments, api)
            Action.ISSUES -> {
                val state = arguments.stringArgument("state") ?: "open"
                val rows = api.getJson("${repositoryPath(arguments)}/issues", mapOf("state" to state, "per_page" to ROWS))
                GitHubTexts.issues(rows.objects())
            }
            Action.ISSUE -> issue(arguments, api)
            Action.CREATE_ISSUE -> createIssue(arguments, api)
            Action.COMMENT -> comment(arguments, api)
            null -> throw WrongArgument("action is missing or unknown", "Use one of: ${Action.entries.joinToString(", ") { it.argument }}.")
        }

    private suspend fun search(kind: String, arguments: JsonObject, api: GitHubApi): List<JsonObject> {
        val answer = api.getJson("search/$kind", mapOf("q" to required("query", arguments), "per_page" to ROWS))
        return answer.jsonObject["items"].objects()
    }

    private suspend fun read(arguments: JsonObject, api: GitHubApi): String {
        val path = arguments.stringArgument("path").orEmpty().trim('/')
        // ".." would climb out of the repository's address.
        if (".." in path.split('/')) {
            throw WrongArgument("path may not contain ..", "Give the path from the repository's top folder.")
        }
        val query = arguments.stringArgument("ref")?.let { ref -> mapOf("ref" to ref) }.orEmpty()
        val answer = api.getJson("${repositoryPath(arguments)}/contents/$path".trimEnd('/'), query, GitHubApi.ACCEPT_OBJECT).jsonObject
        if ("entries" in answer) {
            return GitHubTexts.folder(answer)
        }
        return GitHubTexts.fileContent(answer)
            ?: throw WrongArgument("$path is over 1 MB or not a plain file", "Read another file.")
    }

    /** The text and comments, and for a pull request its changes as a diff. */
    private suspend fun issue(arguments: JsonObject, api: GitHubApi): String {
        val number = numberIn(arguments)
        val repository = repositoryPath(arguments)
        val issue = api.getJson("$repository/issues/$number").jsonObject
        val comments = api.getJson("$repository/issues/$number/comments", mapOf("per_page" to ROWS)).objects()
        val text = GitHubTexts.issue(issue, comments)
        if (!GitHubTexts.isPullRequest(issue)) {
            return text
        }
        val diff = api.getText("$repository/pulls/$number", accept = GitHubApi.ACCEPT_DIFF)
        return "$text\n\nChanges:\n$diff"
    }

    private suspend fun createIssue(arguments: JsonObject, api: GitHubApi): String {
        val post = buildJsonObject {
            put("title", required("title", arguments))
            put("body", arguments.stringArgument("body").orEmpty())
        }
        val created = api.postJson("${repositoryPath(arguments)}/issues", post).jsonObject
        return "Issue #${created.text("number")} created: ${created.text("html_url")}"
    }

    private suspend fun comment(arguments: JsonObject, api: GitHubApi): String {
        val post = buildJsonObject { put("body", required("body", arguments)) }
        val created = api.postJson("${repositoryPath(arguments)}/issues/${numberIn(arguments)}/comments", post).jsonObject
        return "Comment posted: ${created.text("html_url")}"
    }

    private fun repositoryPath(arguments: JsonObject): String {
        val repository = required("repo", arguments)
        if (!REPOSITORY.matches(repository)) {
            throw WrongArgument("repo \"$repository\" is not owner/name", "Write it like square/okhttp; action=repos lists the user's own.")
        }
        return "repos/$repository"
    }

    private fun numberIn(arguments: JsonObject): Int =
        arguments.intArgument("number") ?: throw WrongArgument("argument number is missing", "Find it with action=issues.")

    private fun required(argument: String, arguments: JsonObject): String {
        val value = arguments.stringArgument(argument)?.trim()
        if (value.isNullOrEmpty()) {
            throw WrongArgument("argument $argument is missing", "Call github again with it.")
        }
        return value
    }

    private fun nextStepAfter(failure: GitHubFailure): String = when (failure.status) {
        null -> "Check the connection and try again."
        401 -> "Ask the user to save a new token in Settings > Connectors; the saved one is wrong or has expired."
        403, 404 -> "Check the name. Otherwise the user's token may not cover this repository or action, or a rate limit was reached; tell the user."
        429 -> "GitHub's rate limit was reached; try again in a few minutes."
        else -> "Fix the arguments, or tell the user what GitHub said."
    }

    private class WrongArgument(val whatFailed: String, val whatToTryNext: String) : Exception(whatFailed)

    private companion object {
        const val ROWS = "50"
        const val MAX_OUTPUT_CHARACTERS = 30_000

        /** Neither part starts with a dot, so ".." cannot climb out of the address. */
        val REPOSITORY = Regex("""[\w-][\w.-]*/[\w-][\w.-]*""")
    }
}
