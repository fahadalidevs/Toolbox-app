package com.example.toolbox

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.IntentCompat
import androidx.core.content.ContextCompat
import androidx.navigation.compose.rememberNavController
import com.example.toolbox.core.PendingInputStore
import com.example.toolbox.core.ui.theme.ToolBoxTheme
import com.example.toolbox.navigation.AppNavigation
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Single activity host. All it does is:
 *  - hand share-sheet media to [PendingInputStore] (gallery -> "send to Video Toolkit"),
 *  - ask for the notification permission the progress notification needs (Android 13+),
 *  - render the Compose navigation graph.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var pendingInputs: PendingInputStore

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
            // Denial is fine: the in-app progress UI still works, only the system
            // notification banner is suppressed.
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        consumeShareIntent(intent)
        requestNotificationPermissionIfNeeded()

        setContent {
            ToolBoxTheme {
                val navController = rememberNavController()
                AppNavigation(navController = navController)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeShareIntent(intent)
    }

    /** `ACTION_SEND` / `ACTION_SEND_MULTIPLE` from any app that can play video. */
    private fun consumeShareIntent(intent: Intent?) {
        if (intent == null) return
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_SEND -> {
                val single: Uri? = IntentCompat.getParcelableExtra(
                    intent, Intent.EXTRA_STREAM, Uri::class.java,
                )
                listOfNotNull(single)
            }

            Intent.ACTION_SEND_MULTIPLE -> {
                IntentCompat.getParcelableArrayListExtra(
                    intent, Intent.EXTRA_STREAM, Uri::class.java,
                )?.toList().orEmpty()
            }

            else -> emptyList()
        }
        if (uris.isNotEmpty()) pendingInputs.publish(uris)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
