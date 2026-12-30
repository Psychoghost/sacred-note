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
import androidx.compose.material3.AlertDialog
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
 * Full-screen lock. Configurations:
 * - password only      → password field
 * - biometric only     → "Unlock" button (MainActivity also auto-prompts)
 * - both               → password field + "Use fingerprint" button
 *
 * With a recovery code configured, "Forgot password?" opens recovery mode:
 * enter the code (verified against the stored check blob), then choose a
 * fresh password. No plaintext code is ever stored — only a code-derived
 * wrapped copy of the DB key.
 */
@Composable
fun LockScreen(
    passwordSet: Boolean,
    biometricEnabled: Boolean,
    recoveryAvailable: Boolean = false,
    onBiometricUnlock: () -> Unit,
    onSubmitPassword: suspend (String) -> Boolean,
    onVerifyRecoveryCode: suspend (String) -> Boolean = { false },
    onCompleteRecovery: suspend (code: String, newPassword: String) -> Boolean = { _, _ -> false },
) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(LockMode.PASSWORD) }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var codeInput by remember { mutableStateOf("") }
    var acceptedCode by remember { mutableStateOf("") }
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
                when (mode) {
                    LockMode.PASSWORD -> "Your notes are locked."
                    LockMode.RECOVERY_CODE ->
                        "Enter your recovery code\nto reset the password."
                    LockMode.RECOVERY_NEW_PASSWORD ->
                        "Recovery code accepted.\nChoose a new password."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp),
            )

            when (mode) {
                LockMode.PASSWORD -> {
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
                        if (recoveryAvailable) {
                            TextButton(
                                onClick = {
                                    mode = LockMode.RECOVERY_CODE
                                    password = ""
                                    error = null
                                },
                            ) {
                                Text("Forgot password?")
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

                LockMode.RECOVERY_CODE -> {
                    OutlinedTextField(
                        value = codeInput,
                        onValueChange = { codeInput = it.uppercase(); error = null },
                        label = { Text("Recovery code") },
                        placeholder = { Text("XXXX-XXXX-XXXX-…") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Text,
                            imeAction = ImeAction.Go,
                        ),
                        keyboardActions = KeyboardActions(
                            onGo = {
                                scope.launch {
                                    if (onVerifyRecoveryCode(codeInput)) {
                                        acceptedCode = codeInput
                                        codeInput = ""
                                        mode = LockMode.RECOVERY_NEW_PASSWORD
                                    } else {
                                        error = "Wrong recovery code"
                                    }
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
                                if (onVerifyRecoveryCode(codeInput)) {
                                    acceptedCode = codeInput
                                    codeInput = ""
                                    mode = LockMode.RECOVERY_NEW_PASSWORD
                                } else {
                                    error = "Wrong recovery code"
                                }
                            }
                        },
                        modifier = Modifier.padding(top = 16.dp),
                    ) {
                        Text("Continue")
                    }
                    TextButton(
                        onClick = {
                            mode = LockMode.PASSWORD
                            codeInput = ""
                            error = null
                        },
                    ) {
                        Text("Back")
                    }
                }

                LockMode.RECOVERY_NEW_PASSWORD -> {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it; error = null },
                        label = { Text("New password") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
                    )
                    OutlinedTextField(
                        value = confirm,
                        onValueChange = { confirm = it; error = null },
                        label = { Text("Confirm password") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        isError = error != null,
                        supportingText = error?.let { { Text(it) } },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                    Button(
                        onClick = {
                            when {
                                password.length < 4 -> error = "At least 4 characters"
                                password != confirm -> error = "Passwords don't match"
                                else -> scope.launch {
                                    // On success MainActivity flips `locked` and this
                                    // screen leaves the composition.
                                    val ok = onCompleteRecovery(acceptedCode, password)
                                    password = ""
                                    confirm = ""
                                    if (!ok) {
                                        error = "Recovery failed — try again"
                                        mode = LockMode.RECOVERY_CODE
                                    }
                                }
                            }
                        },
                        modifier = Modifier.padding(top = 16.dp),
                    ) {
                        Text("Set password & unlock")
                    }
                    TextButton(
                        onClick = {
                            mode = LockMode.RECOVERY_CODE
                            password = ""
                            confirm = ""
                            error = null
                        },
                    ) {
                        Text("Back")
                    }
                }
            }
        }
    }
}

private enum class LockMode { PASSWORD, RECOVERY_CODE, RECOVERY_NEW_PASSWORD }

/**
 * Shared single-password prompt dialog (export backup password, encrypted
 * import password). Empty passwords are allowed — callers decide (e.g. an
 * empty field on export means "export unencrypted").
 */
@Composable
fun PasswordPromptDialog(
    title: String,
    message: String,
    confirmLabel: String = "Continue",
    initialError: String? = null,
    onDismiss: () -> Unit,
    onConfirm: suspend (String) -> Boolean,
) {
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(initialError) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(message, style = MaterialTheme.typography.bodyMedium)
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
                            if (!busy) scope.launch {
                                busy = true
                                if (onConfirm(password)) password = "" else error = "Wrong password"
                                busy = false
                            }
                        },
                    ),
                    singleLine = true,
                    isError = error != null,
                    supportingText = error?.let { { Text(it) } },
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = {
                    scope.launch {
                        busy = true
                        if (onConfirm(password)) password = ""
                        busy = false
                    }
                },
            ) { Text(if (busy) "Working…" else confirmLabel) }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") }
        },
    )
}