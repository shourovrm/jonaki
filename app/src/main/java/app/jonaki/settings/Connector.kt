package app.jonaki.settings

import androidx.annotation.StringRes
import app.jonaki.R

/**
 * The user's accounts at other services, on Settings > Connectors (D-215).
 * Each has one module under connectors/ whose tool is offered while its token is saved.
 */
enum class Connector(
    val displayName: String,
    @StringRes val what: Int,
    val secret: SecretName,
    /** Where the user makes the token, filled in with what the connector needs. */
    val tokenPageUrl: String,
) {
    GITHUB(
        displayName = "GitHub",
        what = R.string.connector_github_what,
        secret = SecretName.GITHUB,
        tokenPageUrl = "https://github.com/settings/personal-access-tokens/new" +
            "?name=Jonaki&contents=read&issues=write&pull_requests=write",
    ),
}
