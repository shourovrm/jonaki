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
 * A ChatGPT card's sign-in, for chats or for pictures, in the place other cards show their key (D-201):
 * signed in with a Sign out button, or a button that opens OpenAI's page in
 * the browser. While the browser is open, a field takes the address the
 * browser shows if its redirect did not reach the app. [explanation] says
 * what the sign-in is used for.
 */
@Composable
internal fun ChatGptSignInField(
    slot: KeySlot,
    signIn: SignInUi,
    explanation: String,
    onSignIn: () -> Unit,
    onCallbackPaste: (address: String) -> Unit,
    onCancel: () -> Unit,
    onSignOut: () -> Unit,
) {
    if (slot.isSet) {
        SignedIn(onSignOut)
        return
    }
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp)) {
        Text(
            explanation,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (signIn.waitingForBrowser) {
            PasteAddress(onCallbackPaste, onCancel)
        } else {
            Button(onClick = onSignIn, modifier = Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.settings_chatgpt_continue))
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
private fun SignedIn(onSignOut: () -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.heightIn(min = 56.dp).padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        ) {
            Text(
                stringResource(R.string.settings_chatgpt_signed_in),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onSignOut) {
                Text(stringResource(R.string.settings_chatgpt_sign_out), color = JonakiTheme.colors.deny)
            }
        }
    }
}

@Composable
private fun PasteAddress(onCallbackPaste: (address: String) -> Unit, onCancel: () -> Unit) {
    var address by rememberSaveable { mutableStateOf("") }
    Text(
        stringResource(R.string.settings_chatgpt_waiting),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(top = 8.dp),
    )
    OutlinedTextField(
        value = address,
        onValueChange = { address = it.trim() },
        label = { Text(stringResource(R.string.settings_chatgpt_paste_label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
        TextButton(onClick = onCancel) {
            Text(stringResource(R.string.settings_cancel))
        }
        TextButton(onClick = { onCallbackPaste(address) }, enabled = address.isNotEmpty()) {
            Text(stringResource(R.string.settings_chatgpt_paste_use))
        }
    }
}
