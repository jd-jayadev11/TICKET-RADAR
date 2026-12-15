package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.example.ui.ShowRadarApp
import com.example.viewmodel.RadarViewModel

class MainActivity : ComponentActivity() {

    private val radarViewModel: RadarViewModel by viewModels()
    private var shareIntentCounter by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (savedInstanceState == null) {
            processIncomingIntent(intent)
        }

        setContent {
            ShowRadarApp(
                viewModel = radarViewModel,
                shareIntentEventCount = shareIntentCounter
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        processIncomingIntent(intent)
    }

    private fun processIncomingIntent(incomingIntent: Intent?) {
        if (incomingIntent == null) return

        // Android 15 Boot Recovery tap-to-resume handler
        if (incomingIntent.action == ACTION_AUTO_RESUME_RADAR ||
            incomingIntent.getBooleanExtra(EXTRA_AUTO_RESUME_RADAR, false)
        ) {
            incomingIntent.removeExtra(EXTRA_AUTO_RESUME_RADAR)
            radarViewModel.handleBootAutoResume()
            shareIntentCounter += 1
            return
        }

        if (incomingIntent.action == Intent.ACTION_SEND && incomingIntent.type?.startsWith("text/") == true) {
            val sharedText = incomingIntent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            val sharedSubject = incomingIntent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
            val combined = listOf(sharedSubject, sharedText)
                .filter { it.isNotBlank() }
                .joinToString(" ")
            if (combined.isNotBlank()) {
                radarViewModel.handleSharedIntentText(combined)
                shareIntentCounter += 1
            }
        }
    }

    companion object {
        const val ACTION_AUTO_RESUME_RADAR = "com.example.ACTION_AUTO_RESUME_RADAR"
        const val EXTRA_AUTO_RESUME_RADAR = "extra_auto_resume_radar"
    }
}
