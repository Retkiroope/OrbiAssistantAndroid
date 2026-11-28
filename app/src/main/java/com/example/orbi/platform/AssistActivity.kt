package com.example.orbi.platform

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.example.orbi.OrbiApplication

class AssistActivity : ComponentActivity() {
    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchAssistOverlay() else finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            launchAssistOverlay()
        } else {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun launchAssistOverlay() {
        val appCtx = applicationContext
        val engine = (application as OrbiApplication).engine
        val lang = engine.uiState.value.lang
        engine.setAssistMode(true)
        OrbiForegroundService.startIfPermitted(appCtx, lang.t("Listening…", "Kuunnellaan…"))
        OrbiFloatingOverlay.show(appCtx, engine)
        finish()
        // Wait briefly for AssistActivity transition to complete so Android SpeechRecognizer
        // binds cleanly without throwing ERROR_SERVER_DISCONNECTED (11).
        Handler(Looper.getMainLooper()).postDelayed({
            engine.talkStart()
        }, 200L)
    }
}
