package com.guardianai.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.guardianai.app.data.UserRole

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val guardianViewModel: GuardianViewModel = viewModel(
                factory = GuardianViewModel.Factory(application),
            )
            GuardianApp(guardianViewModel)
        }
    }
}

@Composable
private fun GuardianApp(viewModel: GuardianViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    MaterialTheme(colorScheme = lightColorScheme()) {
        Surface(
            modifier = androidx.compose.ui.Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            val session = state.session
            when {
                session == null -> AuthScreen(state, viewModel)
                session.role == UserRole.CHILD && session.deviceId == null ->
                    PairingScreen(state, viewModel)
                session.role == UserRole.CHILD ->
                    ChildHomeScreen(state, viewModel)
                session.role == UserRole.PARENT ->
                    ParentHomeScreen(state, viewModel)
                else -> Box(modifier = androidx.compose.ui.Modifier.fillMaxSize())
            }
        }
    }
}
