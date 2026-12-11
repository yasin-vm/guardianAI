package com.guardianai.app.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object GuardianPalette {
    val Primary = Color(0xFF1E3A5F)
    val Teal = Color(0xFF0D9488)
    val Amber = Color(0xFFD97706)
    val Background = Color(0xFFF8FAFC)
    val DarkSlate = Color(0xFF0F172A)
    val Surface = Color(0xFFFFFFFF)
    val SurfaceTint = Color(0xFFEAF1F7)
    val TextSecondary = Color(0xFF526173)
    val Outline = Color(0xFFD7E0E9)
    val Error = Color(0xFFB42318)
}

private val LightColors = lightColorScheme(
    primary = GuardianPalette.Primary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE8F5),
    onPrimaryContainer = GuardianPalette.DarkSlate,
    secondary = GuardianPalette.Teal,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCFBF1),
    onSecondaryContainer = Color(0xFF134E4A),
    tertiary = GuardianPalette.Amber,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFEDD5),
    onTertiaryContainer = Color(0xFF7C2D12),
    background = GuardianPalette.Background,
    onBackground = GuardianPalette.DarkSlate,
    surface = GuardianPalette.Surface,
    onSurface = GuardianPalette.DarkSlate,
    surfaceVariant = GuardianPalette.SurfaceTint,
    onSurfaceVariant = GuardianPalette.TextSecondary,
    outline = GuardianPalette.Outline,
    outlineVariant = Color(0xFFE5EAF0),
    error = GuardianPalette.Error,
    onError = Color.White,
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFABC7EB),
    onPrimary = GuardianPalette.DarkSlate,
    primaryContainer = GuardianPalette.Primary,
    onPrimaryContainer = Color(0xFFDCE8F5),
    secondary = Color(0xFF5EEAD4),
    onSecondary = Color(0xFF003731),
    secondaryContainer = Color(0xFF115E59),
    onSecondaryContainer = Color(0xFFCCFBF1),
    tertiary = Color(0xFFFDBA74),
    onTertiary = Color(0xFF4A2500),
    tertiaryContainer = Color(0xFF7C2D12),
    onTertiaryContainer = Color(0xFFFFEDD5),
    background = GuardianPalette.DarkSlate,
    onBackground = Color(0xFFE2E8F0),
    surface = Color(0xFF172337),
    onSurface = Color(0xFFE2E8F0),
    surfaceVariant = Color(0xFF26364A),
    onSurfaceVariant = Color(0xFFCBD5E1),
    outline = Color(0xFF526173),
    outlineVariant = Color(0xFF334155),
    error = Color(0xFFFCA5A5),
    onError = Color(0xFF450A0A),
)

@Composable
fun GuardianTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        shapes = MaterialTheme.shapes.copy(
            small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(20.dp),
        ),
        content = content,
    )
}

@Composable
fun GuardianCard(
    modifier: Modifier = Modifier,
    tonal: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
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
        content = content,
    )
}

@Composable
fun StatusPill(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val background = if (active) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.tertiaryContainer
    }
    val foreground = if (active) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onTertiaryContainer
    }
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = background,
        contentColor = foreground,
    ) {
        Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)) {
            androidx.compose.material3.Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}
