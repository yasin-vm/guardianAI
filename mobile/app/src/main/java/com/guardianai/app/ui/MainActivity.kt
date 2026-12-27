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
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.guardianai.app.data.UserRole
import com.guardianai.app.ui.theme.GuardianTheme

class MainActivity : ComponentActivity() {
    private val openFocusNonce = mutableLongStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleFocusIntent(intent)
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
            val nonce by openFocusNonce
            GuardianApp(guardianViewModel, openFocusNonce = nonce)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleFocusIntent(intent)
    }

    private fun handleFocusIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_FOCUS_MODE, false) == true) {
            openFocusNonce.longValue = System.currentTimeMillis()
        }
    }

    companion object {
        const val EXTRA_OPEN_FOCUS_MODE = "com.guardianai.app.extra.OPEN_FOCUS_MODE"
    }
}

@Composable
private fun GuardianApp(
    viewModel: GuardianViewModel,
    openFocusNonce: Long = 0L,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    GuardianTheme {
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
                    ParentHomeScreen(state, viewModel)
                else -> Box(modifier = Modifier.fillMaxSize())
            }
        }
    }
}
