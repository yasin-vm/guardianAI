package com.guardianai.app.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.guardianai.app.ui.theme.GuardianColorTokens.dark
import com.guardianai.app.ui.theme.GuardianColorTokens.light

private val LightColors = lightColorScheme(
    primary = light.accentBrand,
    onPrimary = light.surfacePrimary,
    primaryContainer = light.accentContainer,
    onPrimaryContainer = light.accentContainerContent,
    secondary = light.statusSafe,
    onSecondary = light.surfacePrimary,
    secondaryContainer = light.statusSafeContainer,
    onSecondaryContainer = light.statusSafeContainerContent,
    tertiary = light.statusCaution,
    onTertiary = light.surfacePrimary,
    tertiaryContainer = light.statusCautionContainer,
    onTertiaryContainer = light.statusCautionContainerContent,
    background = light.bgCanvas,
    onBackground = light.textPrimary,
    surface = light.surfacePrimary,
    onSurface = light.textPrimary,
    surfaceVariant = light.surfaceElevated,
    onSurfaceVariant = light.textMuted,
    outline = light.textMuted,
    outlineVariant = light.borderSubtle,
    error = light.statusAlertText,
    onError = light.statusAlertContainerContent,
)

private val DarkColors = darkColorScheme(
    primary = dark.statusSafeText,
    onPrimary = dark.bgCanvas,
    primaryContainer = dark.accentContainer,
    onPrimaryContainer = dark.accentContainerContent,
    secondary = dark.statusSafeText,
    onSecondary = dark.bgCanvas,
    secondaryContainer = dark.statusSafeContainer,
    onSecondaryContainer = dark.statusSafeContainerContent,
    tertiary = dark.statusCaution,
    onTertiary = dark.bgCanvas,
    tertiaryContainer = dark.statusCautionContainer,
    onTertiaryContainer = dark.statusCautionContainerContent,
    background = dark.bgCanvas,
    onBackground = dark.textPrimary,
    surface = dark.surfacePrimary,
    onSurface = dark.textPrimary,
    surfaceVariant = dark.surfaceElevated,
    onSurfaceVariant = dark.textMuted,
    outline = dark.textTertiary,
    outlineVariant = dark.borderSubtle,
    error = dark.statusAlertText,
    onError = dark.statusAlertContainerContent,
)

@Composable
fun GuardianTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = GuardianTypography,
        shapes = MaterialTheme.shapes.copy(
            small = GuardianShapes.chip,
            medium = GuardianShapes.inputEmphasized,
            large = GuardianShapes.cardLarge,
        ),
        content = content,
    )
}

@Composable
fun GuardianCard(
    modifier: Modifier = Modifier,
    tonal: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier,
        shape = GuardianShapes.card,
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant,
        ),
        colors = CardDefaults.cardColors(
            containerColor = if (tonal) {
                MaterialTheme.colorScheme.surfaceVariant
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.5.dp),
        content = content,
    )
}

@Composable
fun StatusPill(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val tint = if (active) {
        MaterialTheme.colorScheme.secondary
    } else {
        MaterialTheme.colorScheme.tertiary
    }
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = tint.copy(alpha = 0.09f),
        contentColor = tint,
        border = BorderStroke(1.dp, tint.copy(alpha = 0.22f)),
    ) {
        Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)) {
            androidx.compose.material3.Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Medium,
                ),
            )
        }
    }
}
