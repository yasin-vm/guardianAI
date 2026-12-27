package com.guardianai.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

internal fun feedbackAutoDismissMillis(tone: FeedbackTone): Long =
    if (tone == FeedbackTone.ERROR) 4_000L else 2_800L

@Composable
fun FloatingFeedbackBanner(
    message: String?,
    tone: FeedbackTone,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val visibleMessage = message?.takeIf {
        it.isNotBlank() && it != "Access Paused by Child Consent"
    }
    LaunchedEffect(visibleMessage, tone) {
        if (visibleMessage != null) {
            delay(feedbackAutoDismissMillis(tone))
            onDismiss()
        }
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedVisibility(
            visible = visibleMessage != null,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
        ) {
            val (containerColor, contentColor) = when (tone) {
                FeedbackTone.SUCCESS -> MaterialTheme.colorScheme.secondaryContainer to
                    MaterialTheme.colorScheme.onSecondaryContainer
                FeedbackTone.ERROR -> MaterialTheme.colorScheme.errorContainer to
                    MaterialTheme.colorScheme.onErrorContainer
                FeedbackTone.INFO -> MaterialTheme.colorScheme.tertiaryContainer to
                    MaterialTheme.colorScheme.onTertiaryContainer
            }
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = containerColor,
                contentColor = contentColor,
                shadowElevation = 6.dp,
                tonalElevation = 4.dp,
                modifier = Modifier.clickable { onDismiss() },
            ) {
                Text(
                    text = visibleMessage.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }
    }
}
