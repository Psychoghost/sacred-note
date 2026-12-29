package app.sacrednote

import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import app.sacrednote.ui.LockScreen
import app.sacrednote.ui.NotesApp
import app.sacrednote.ui.NotesViewModel

class MainActivity : FragmentActivity() {

    private val appViewModel: NotesViewModel by viewModels()

    private var locked by mutableStateOf(false)
    private var lockConfig by mutableStateOf(NotesViewModel.LockConfig(false, false))
    private var configLoaded by mutableStateOf(false)

    /** Foreground arrived before the lock config finished loading. */
    private var pendingDecision by mutableStateOf(false)
    private var authInProgress = false

    // NOTE: dispatch passes the ProcessLifecycleOwner instance itself as the
    // owner (the registry is constructed with LifecycleRegistry(this)), so
    // compare against ProcessLifecycleOwner.get(), not .lifecycle.
    private val lifecycleObserver = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            if (owner !== ProcessLifecycleOwner.get()) return
            onForeground()
        }

        override fun onStop(owner: LifecycleOwner) {
            if (owner !== ProcessLifecycleOwner.get()) return
            locked = true
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        ProcessLifecycleOwner.get().lifecycle.addObserver(lifecycleObserver)
        setContent {
            NotesTheme {
                val vm: NotesViewModel = viewModel()
                // Keep the activity's lock-relevant copy in sync with the VM
                // (settings changes happen inside the composition).
                val config by vm.lockConfig.collectAsState()
                val configLoadedFlag by vm.lockConfigLoaded.collectAsState()
                lockConfig = config
                configLoaded = configLoadedFlag
                if (pendingDecision && configLoaded) {
                    pendingDecision = false
                    decideLock()
                }
                when {
                    locked -> LockScreen(
                        passwordSet = lockConfig.hasPassword,
                        biometricEnabled = lockConfig.biometricEnabled,
                        recoveryAvailable = lockConfig.hasRecovery,
                        onBiometricUnlock = { promptUnlock() },
                        onSubmitPassword = { pw ->
                            val ok = vm.verifyPassword(pw)
                            if (ok) locked = false
                            ok
                        },
                        onVerifyRecoveryCode = { code -> vm.verifyRecoveryCode(code) },
                        onCompleteRecovery = { code, pw ->
                            val ok = vm.completeRecovery(code, pw)
                            if (ok) locked = false
                            ok
                        },
                    )
                    else -> NotesApp(viewModel = vm)
                }
            }
        }
    }

    /**
     * App entered the foreground (cold start or return). Decide whether to
     * lock, and if biometrics are on, fire the prompt immediately. On a cold
     * start the config may still be loading from the DB — defer one beat.
     */
    private fun onForeground() {
        if (!configLoaded) {
            pendingDecision = true
            return
        }
        decideLock()
    }

    private fun decideLock() {
        val config = lockConfig
        if (!config.anyLock) {
            locked = false
            return
        }
        locked = true
        if (config.biometricEnabled) {
            // Post to avoid firing BiometricPrompt from inside composition.
            Handler(Looper.getMainLooper()).post { promptUnlock() }
        }
    }

    private fun promptUnlock() {
        if (authInProgress) return
        authInProgress = true

        @Suppress("DEPRECATION")
        val allowed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BIOMETRIC_WEAK or DEVICE_CREDENTIAL
        } else {
            BIOMETRIC_WEAK
        }

        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                locked = false
                authInProgress = false
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                // Dismissed / nothing enrolled: stay on the lock screen.
                // If a password is set, the field is right there.
                authInProgress = false
            }
        }

        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(this, executor, callback)
        val builder = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Sacred Note")
            .setSubtitle("Use your fingerprint or device PIN/password")
            .setAllowedAuthenticators(allowed)
        // setNegativeButtonText is illegal alongside DEVICE_CREDENTIAL
        // (the prompt then offers its own PIN fallback).
        if (allowed == BIOMETRIC_WEAK) {
            builder.setNegativeButtonText("Use password")
        }
        val info = builder.build()

        // Nothing to authenticate with at all — don't trap the user behind an
        // unopenable prompt. (Only reachable if enrollment vanished since the
        // toggle was set; the Settings toggle already blocks that case.)
        val status = BiometricManager.from(this).canAuthenticate(allowed)
        if (status == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED ||
            status == BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE ||
            status == BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE ||
            status == BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED ||
            status == BiometricManager.BIOMETRIC_ERROR_UNSUPPORTED
        ) {
            if (!lockConfig.hasPassword) {
                locked = false
            }
            return
        }

        prompt.authenticate(info)
    }
}

@Composable
fun NotesTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}