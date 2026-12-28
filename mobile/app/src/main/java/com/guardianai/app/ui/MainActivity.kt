package com.guardianai.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.guardianai.app.data.UserRole
import com.guardianai.app.ui.theme.GuardianTheme

class MainActivity : ComponentActivity() {
    private val openFocusNonce = mutableLongStateOf(0L)
    private val openSosNonce = mutableLongStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleLaunchIntent(intent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
        setContent {
            val guardianViewModel: GuardianViewModel = viewModel(
                factory = GuardianViewModel.Factory(application),
            )
            val focusNonce by openFocusNonce
            val sosNonce by openSosNonce
            GuardianApp(
                guardianViewModel,
                openFocusNonce = focusNonce,
                openSosNonce = sosNonce,
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntent(intent)
    }

    private fun handleLaunchIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_FOCUS_MODE, false) == true) {
            openFocusNonce.longValue = System.currentTimeMillis()
        }
        if (intent?.getBooleanExtra(EXTRA_OPEN_SOS_ALERT, false) == true) {
            openSosNonce.longValue = System.currentTimeMillis()
        }
    }

    companion object {
        const val EXTRA_OPEN_FOCUS_MODE = "com.guardianai.app.extra.OPEN_FOCUS_MODE"
        const val EXTRA_OPEN_SOS_ALERT = "com.guardianai.app.extra.OPEN_SOS_ALERT"
    }
}

@Composable
private fun GuardianApp(
    viewModel: GuardianViewModel,
    openFocusNonce: Long = 0L,
    openSosNonce: Long = 0L,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showSplash by rememberSaveable { mutableStateOf(true) }
    GuardianTheme {
        Box(modifier = Modifier.fillMaxSize()) {
            Surface(
                modifier = Modifier.fillMaxSize(),
            ) {
                val session = state.session
                when {
                    session == null -> AuthScreen(state, viewModel)
                    session.role == UserRole.CHILD && session.deviceId == null ->
                        PairingScreen(state, viewModel)
                    session.role == UserRole.CHILD ->
                        ChildHomeScreen(state, viewModel, openFocusNonce = openFocusNonce)
                    session.role == UserRole.PARENT ->
                        ParentHomeScreen(state, viewModel, openSosNonce = openSosNonce)
                    else -> Box(modifier = Modifier.fillMaxSize())
                }
            }
            if (showSplash) {
                GuardianSplashOverlay(onFinished = { showSplash = false })
            }
        }
    }
}
