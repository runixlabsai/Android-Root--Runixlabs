package com.example.system

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * Zero-permission, zero-dependency system device-credential confirmation gate
 * (PIN, pattern, password, or biometric depending on device lock screen settings).
 * Falls back gracefully if the device has no secure lock screen configured.
 */
object DeviceAuthGate {

    fun isDeviceSecure(context: Context): Boolean {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return false
        return km.isDeviceSecure
    }

    @Suppress("DEPRECATION")
    fun createCredentialIntent(context: Context, title: String, description: String): Intent? {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return null
        if (!km.isDeviceSecure) return null
        return km.createConfirmDeviceCredentialIntent(title, description)
    }
}

class CredentialGateState internal constructor(
    private val launchConfirm: (title: String, description: String, onConfirmed: () -> Unit) -> Unit
) {
    fun confirm(title: String, description: String, requireAuth: Boolean = true, onConfirmed: () -> Unit) {
        if (!requireAuth) {
            onConfirmed()
            return
        }
        launchConfirm(title, description, onConfirmed)
    }
}

@Composable
fun rememberCredentialGate(): CredentialGateState {
    val context = LocalContext.current
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val action = pendingAction
        pendingAction = null
        if (result.resultCode == Activity.RESULT_OK) {
            action?.invoke()
        }
    }

    return remember(context, launcher) {
        CredentialGateState { title, description, onConfirmed ->
            val intent = DeviceAuthGate.createCredentialIntent(context, title, description)
            if (intent == null) {
                // No device lock screen configured; don't trap the user out of their own app
                onConfirmed()
            } else {
                pendingAction = onConfirmed
                launcher.launch(intent)
            }
        }
    }
}
