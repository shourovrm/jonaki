package app.jonaki.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.jonaki.core.ui.JonakiTheme

/**
 * The Claude card's sign-in, in the place other cards show their key (D-202):
 * signed in with a Sign out button, or a button that opens Claude's page in
 * the browser. While the browser is open, a field takes the code Claude shows.
 */
@Composable
internal fun ClaudeSignInField(slot: KeySlot, signIn: SignInUi, actions: SettingsActions) {
    if (slot.isSet) {
        ClaudeSignedIn(onSignOut = { actions.onKeyClear(slot.id) })
        return
    }
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp)) {
        Text(
            stringResource(R.string.settings_claude_explain),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (signIn.waitingForBrowser) {
            PasteCode(actions)
        } else {
            Button(onClick = actions.onClaudeSignIn, modifier = Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.settings_claude_continue))
            }
        }
        val error = signIn.error
        if (error != null) {
            Text(
                error,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun ClaudeSignedIn(onSignOut: () -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.heightIn(min = 56.dp).padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        ) {
            Text(
                stringResource(R.string.settings_claude_signed_in),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onSignOut) {
                Text(stringResource(R.string.settings_claude_sign_out), color = JonakiTheme.colors.deny)
            }
        }
    }
}

@Composable
private fun PasteCode(actions: SettingsActions) {
    var code by rememberSaveable { mutableStateOf("") }
    Text(
        stringResource(R.string.settings_claude_waiting),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(top = 8.dp),
    )
    OutlinedTextField(
        value = code,
        onValueChange = { code = it.trim() },
        label = { Text(stringResource(R.string.settings_claude_code_label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
        TextButton(onClick = actions.onClaudeSignInCancel) {
            Text(stringResource(R.string.settings_cancel))
        }
        TextButton(onClick = { actions.onClaudeCodePaste(code) }, enabled = code.isNotEmpty()) {
            Text(stringResource(R.string.settings_claude_code_use))
        }
    }
}
