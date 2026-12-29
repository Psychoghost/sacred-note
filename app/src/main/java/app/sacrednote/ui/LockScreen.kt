package app.sacrednote.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Full-screen lock. Three configurations:
 * - password only      → password field
 * - biometric only     → "Unlock" button (MainActivity also auto-prompts)
 * - both               → password field + "Use fingerprint" button
 */
@Composable
fun LockScreen(
    passwordSet: Boolean,
    biometricEnabled: Boolean,
    onBiometricUnlock: () -> Unit,
    onSubmitPassword: suspend (String) -> Boolean,
) {
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                Icons.Filled.Lock,
                contentDescription = null,
                modifier = Modifier.size(72.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                "Sacred Note",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(top = 16.dp),
            )
            Text(
                "Your notes are locked.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp),
            )

            if (passwordSet) {
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; error = null },
                    label = { Text("Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(
                        onGo = {
                            scope.launch {
                                val ok = onSubmitPassword(password)
                                password = ""
                                if (!ok) error = "Wrong password"
                            }
                        },
                    ),
                    singleLine = true,
                    isError = error != null,
                    supportingText = error?.let { { Text(it) } },
                    modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
                )
                Button(
                    onClick = {
                        scope.launch {
                            val ok = onSubmitPassword(password)
                            password = ""
                            if (!ok) error = "Wrong password"
                        }
                    },
                    modifier = Modifier.padding(top = 16.dp),
                ) {
                    Text("Unlock")
                }
                if (biometricEnabled) {
                    TextButton(onClick = onBiometricUnlock) {
                        Icon(Icons.Filled.Fingerprint, null)
                        Text("  Use fingerprint", modifier = Modifier.padding(start = 8.dp))
                    }
                }
            } else if (biometricEnabled) {
                Button(
                    onClick = onBiometricUnlock,
                    modifier = Modifier.padding(top = 32.dp),
                ) {
                    Icon(Icons.Filled.Fingerprint, null)
                    Text("  Unlock", modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}