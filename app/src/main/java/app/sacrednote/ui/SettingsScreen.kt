package app.sacrednote.ui

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalClipboardManager
import kotlinx.coroutines.launch

/**
 * Unified settings, reached from the ⋮ menu:
 * - App lock: password (set/change/remove) + biometric toggle
 * - Import notes / Export notes
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: NotesViewModel,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val config by viewModel.lockConfig.collectAsState()
    var passwordDialog by remember { mutableStateOf(false) }
    var recoveryCode by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            SectionHeader("App lock")
            ListItem(
                headlineContent = { Text("Password") },
                supportingContent = {
                    Text(
                        if (config.hasPassword) "Set — tap to change"
                        else "Not set — lock the app with a password"
                    )
                },
                leadingContent = { Icon(Icons.Filled.Lock, null) },
                modifier = Modifier.clickable { passwordDialog = true },
            )
            ListItem(
                headlineContent = { Text("Use biometrics") },
                supportingContent = {
                    Text(
                        if (config.biometricEnabled) "Fingerprint or device credential unlocks the app"
                        else "Unlock with fingerprint (falls back to device PIN)"
                    )
                },
                leadingContent = { Icon(Icons.Filled.Fingerprint, null) },
                trailingContent = {
                    Switch(
                        checked = config.biometricEnabled,
                        onCheckedChange = { checked ->
                            scope.launch {
                                if (checked) {
                                    val allowed = BIOMETRIC_WEAK or DEVICE_CREDENTIAL
                                    val status = BiometricManager.from(context).canAuthenticate(allowed)
                                    if (status == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED) {
                                        snackbar.showSnackbar(
                                            "No fingerprint or screen lock is set up on this device yet"
                                        )
                                        return@launch
                                    }
                                }
                                viewModel.setBiometricEnabled(checked)
                                snackbar.showSnackbar(
                                    if (checked) "Biometric unlock on" else "Biometric unlock off"
                                )
                            }
                        },
                    )
                },
                modifier = Modifier.clickable { /* headline tap does nothing; switch is the control */ },
            )

            ListItem(
                headlineContent = { Text("Recovery code") },
                supportingContent = {
                    Text(
                        if (config.hasRecovery)
                            "Set — tap to view or regenerate"
                        else "Not set — generate one to recover a forgotten password"
                    )
                },
                leadingContent = { Icon(Icons.Filled.Key, null) },
                modifier = Modifier.clickable {
                    scope.launch { recoveryCode = viewModel.ensureRecoveryCode() }
                },
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader("Notes")
            ListItem(
                headlineContent = { Text("Import notes") },
                supportingContent = { Text("Keep Takeout, txt, md, or Sacred Note JSON") },
                leadingContent = { Icon(Icons.Filled.ContentPaste, null) },
                modifier = Modifier.clickable(onClick = onImport),
            )
            ListItem(
                headlineContent = { Text("Export notes") },
                supportingContent = { Text("Save all notes as a JSON backup") },
                leadingContent = { Icon(Icons.Filled.Share, null) },
                modifier = Modifier.clickable(onClick = onExport),
            )
            ListItem(
                headlineContent = { Text("Encrypt backups") },
                supportingContent = {
                    Text(
                        when {
                            !config.hasPassword ->
                                "Needs an app password — export stays unencrypted"
                            config.backupAskPassword ->
                                "Ask for the app password on export and encrypt the backup file"
                            else -> "Off — backups export unencrypted"
                        },
                    )
                },
                leadingContent = { Icon(Icons.Filled.Lock, null) },
                trailingContent = {
                    Switch(
                        enabled = config.hasPassword,
                        checked = config.backupAskPassword,
                        onCheckedChange = { checked ->
                            scope.launch {
                                viewModel.setBackupAskPassword(checked)
                                snackbar.showSnackbar(
                                    if (checked) "Backups will ask for a password"
                                    else "Backups will export unencrypted",
                                )
                            }
                        },
                    )
                },
                modifier = Modifier.clickable { /* the switch is the control */ },
            )
        }
    }

    recoveryCode?.let { code ->
        RecoveryCodeDialog(
            code = code,
            onDismiss = { recoveryCode = null },
            onRegenerate = {
                scope.launch {
                    recoveryCode = viewModel.regenerateRecoveryCode()
                    snackbar.showSnackbar("New recovery code — old one no longer works")
                }
            },
        )
    }

    if (passwordDialog) {
        PasswordDialog(
            hasPassword = config.hasPassword,
            onDismiss = { passwordDialog = false },
            verify = { pw -> viewModel.verifyPassword(pw) },
            onSet = { pw ->
                scope.launch {
                    viewModel.setPassword(pw)
                    passwordDialog = false
                    snackbar.showSnackbar("Password changed")
                }
            },
            onRemove = {
                scope.launch {
                    viewModel.removePassword()
                    passwordDialog = false
                    snackbar.showSnackbar("Password removed")
                }
            },
        )
    }
}

@Composable
private fun RecoveryCodeDialog(
    code: String,
    onDismiss: () -> Unit,
    onRegenerate: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var confirmRegenerate by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Recovery code") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Write this down and keep it somewhere safe. " +
                        "It's the only way back in if you forget your password — " +
                        "it's never stored in plain text, and regenerating " +
                        "invalidates the old code.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                SelectionContainer {
                    Text(
                        code,
                        style = MaterialTheme.typography.headlineSmall.copy(
                            letterSpacing = 2.sp,
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
                TextButton(
                    onClick = { clipboard.setText(AnnotatedString(code)) },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text("Copy")
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (confirmRegenerate) onRegenerate()
                    else confirmRegenerate = true
                },
            ) {
                Text(
                    if (confirmRegenerate) "Yes, replace it" else "Regenerate",
                    color = if (confirmRegenerate) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary,
                    style = if (confirmRegenerate)
                        MaterialTheme.typography.labelLarge.copy(textDecoration = TextDecoration.Underline)
                    else MaterialTheme.typography.labelLarge,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun PasswordDialog(
    hasPassword: Boolean,
    onDismiss: () -> Unit,
    verify: suspend (String) -> Boolean,
    onSet: (String) -> Unit,
    onRemove: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (hasPassword) "Change password" else "Set password") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasPassword) {
                    OutlinedTextField(
                        value = current,
                        onValueChange = { current = it; error = null },
                        label = { Text("Current password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                    )
                }
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; error = null },
                    label = { Text(if (hasPassword) "New password" else "Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = confirm,
                    onValueChange = { confirm = it; error = null },
                    label = { Text("Confirm password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    isError = error != null,
                    supportingText = error?.let { { Text(it) } },
                )
                if (hasPassword) {
                    TextButton(onClick = {
                        // Removing also requires proving the current password.
                        scope.launch {
                            when {
                                current.isBlank() -> error = "Enter the current password"
                                !verify(current) -> error = "Wrong current password"
                                else -> onRemove()
                            }
                        }
                    }) {
                        Text("Remove password", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when {
                    hasPassword && current.isBlank() -> error = "Enter the current password"
                    password.length < 4 -> error = "At least 4 characters"
                    password != confirm -> error = "Passwords don't match"
                    else -> scope.launch {
                        if (hasPassword && !verify(current)) {
                            error = "Wrong current password"
                        } else {
                            onSet(password)
                        }
                    }
                }
            }) { Text(if (hasPassword) "Change" else "Set") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}