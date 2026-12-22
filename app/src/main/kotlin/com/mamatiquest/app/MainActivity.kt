package com.mamatiquest.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.mamatiquest.app.services.AdsManager
import com.mamatiquest.app.services.DeepLinkBus
import com.mamatiquest.app.services.PlayGamesReporter
import com.mamatiquest.app.services.TriviaActivityNotifier
import com.mamatiquest.app.ui.WordQuestApp

class MainActivity : ComponentActivity() {
    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) com.mamatiquest.app.ui.screens.multiplayer.PartyDebugLaunch.read(intent)
        enableEdgeToEdge()
        // Left over from a round that was open when the app was closed.
        if (savedInstanceState == null) TriviaActivityNotifier.cancel(this)

        // Mirrors iOS's RootView `.task` block: authenticate with the game
        // services backend right at launch.
        PlayGamesReporter.attach(this)
        requestNotificationPermissionIfNeeded()
        AdsManager.start(this)

        if (savedInstanceState == null) DeepLinkBus.open(intent?.data)

        setContent {
            WordQuestApp()
        }
    }

    /** Widget / launcher-shortcut links while the app is already open. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        DeepLinkBus.open(intent.data)
    }

    /** Needed for TriviaActivityNotifier's Live-Activity-equivalent notification to actually show. */
    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
