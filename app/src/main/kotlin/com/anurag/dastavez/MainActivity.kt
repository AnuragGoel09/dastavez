package com.anurag.dastavez

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.fragment.app.FragmentActivity
import com.anurag.dastavez.data.SetupStep
import com.anurag.dastavez.diagnostics.RescueActivity
import com.anurag.dastavez.ui.DastavezRoot
import com.anurag.dastavez.ui.MainViewModel
import com.anurag.dastavez.ui.Screen

class MainActivity : FragmentActivity() {
    private val viewModel: MainViewModel by viewModels { MainViewModel.Factory }
    private var unlocked by mutableStateOf(false)
    private var stoppedAt = 0L
    private val guard get() = (application as DastavezApp).guard
    private val staysOpen = Runnable { guard.opened() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (guard.needsRescue) {
            startActivity(Intent(this, RescueActivity::class.java))
            finish()
            return
        }
        guard.opening()
        // Hides documents from screenshots and the recent apps screen.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        setContent { DastavezRoot(viewModel, unlocked, onUnlock = ::unlock) }
        // A new user meets the welcome screen first. There are no papers to protect yet.
        if (viewModel.setupStep == SetupStep.WELCOME) unlocked = true else unlock()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onStop() {
        super.onStop()
        window.decorView.removeCallbacks(staysOpen)
        stoppedAt = SystemClock.elapsedRealtime()
        if (!guard.needsRescue) viewModel.finishDeleting()
    }

    override fun onResume() {
        super.onResume()
        window.decorView.postDelayed(staysOpen, 8_000)
        viewModel.refreshAccess()
    }

    override fun onStart() {
        super.onStart()
        // A short pause, such as choosing a file, does not lock the app.
        if (unlocked && viewModel.needsLock && SystemClock.elapsedRealtime() - stoppedAt > viewModel.lockAfterSeconds * 1000L) {
            unlocked = false
            unlock()
        }
    }

    private fun unlock() {
        val allowed = BIOMETRIC_WEAK or DEVICE_CREDENTIAL
        when (BiometricManager.from(this).canAuthenticate(allowed)) {
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED, BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> {
                unlocked = true
                viewModel.showMessage("Set a screen lock on your phone to protect your documents.")
                return
            }
        }
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                unlocked = true
            }
        }
        BiometricPrompt(this, ContextCompat.getMainExecutor(this), callback).authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock Tuck")
                .setAllowedAuthenticators(allowed)
                .build(),
        )
    }

    private fun handle(intent: Intent) {
        val path = intent.getStringExtra(OPEN_FILE)
        val document = intent.getLongExtra(OPEN_DOCUMENT, 0)
        when {
            path != null -> viewModel.openFound(path)
            document > 0 -> viewModel.screen = Screen.Viewer(document, Screen.Home)
            intent.getBooleanExtra(OPEN_FOUND, false) -> viewModel.screen = Screen.Found
        }
        importShared(intent)
    }

    private fun importShared(intent: Intent) {
        val uris = when (intent.action) {
            Intent.ACTION_SEND ->
                listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
        // Only content:// is accepted, so another app cannot point at this app's private files by path.
        if (uris.isNotEmpty()) viewModel.import(uris.filter { it.scheme == "content" && it.authority != "$packageName.files" })
    }

    companion object {
        const val OPEN_FOUND = "open_found"
        const val OPEN_FILE = "open_file"
        const val OPEN_DOCUMENT = "open_document"
    }
}
