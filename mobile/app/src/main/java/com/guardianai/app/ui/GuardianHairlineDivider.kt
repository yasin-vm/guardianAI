package com.guardianai.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.material3.MaterialTheme
import com.guardianai.app.ui.theme.GuardianSpacing

@Composable
fun GuardianHairlineDivider(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(GuardianSpacing.hairline)
            .background(MaterialTheme.colorScheme.outlineVariant),
    )
}
