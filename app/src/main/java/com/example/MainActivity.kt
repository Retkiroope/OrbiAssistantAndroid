package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.example.orbi.OrbiViewModel
import com.example.orbi.ui.OrbiApp
import com.example.ui.theme.OrbiTheme

class MainActivity : ComponentActivity() {
    private val vm: OrbiViewModel by viewModels()
    private var pendingMicAction: (() -> Unit)? = null

    private val micPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) pendingMicAction?.invoke()
            pendingMicAction = null
        }

    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        requestNotificationPermissionIfNeeded()

        setContent {
            OrbiTheme {
                OrbiApp(
                    vm = vm,
                    withMic = { action -> runWithMicPermission(action, autoInvokeAfterGrant = false) },
                )
            }
        }
        handleVoiceIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        vm.setAppInForeground(true)
    }

    override fun onPause() {
        super.onPause()
        vm.setAppInForeground(false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleVoiceIntent(intent)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun handleVoiceIntent(intent: Intent?) {
        if (intent?.getBooleanExtra("start_voice", false) == true) {
            runWithMicPermission({ vm.talkStart() }, autoInvokeAfterGrant = true)
        }
    }

    private fun runWithMicPermission(action: () -> Unit, autoInvokeAfterGrant: Boolean): Boolean {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            action()
            return true
        }
        pendingMicAction = if (autoInvokeAfterGrant) action else null
        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        return false
    }
}
