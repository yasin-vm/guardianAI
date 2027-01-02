package com.guardianai.app.ui.theme

import androidx.compose.ui.graphics.Color

data class GuardianSemanticColors(
    val bgCanvas: Color,
    val surfacePrimary: Color,
    val surfaceElevated: Color,
    val borderSubtle: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val textTertiary: Color,
    val accentBrand: Color,
    val accentContainer: Color,
    val accentContainerContent: Color,
    val statusSafe: Color,
    val statusSafeText: Color,
    val statusSafeContainer: Color,
    val statusSafeContainerContent: Color,
    val statusCaution: Color,
    val statusCautionContainer: Color,
    val statusCautionContainerContent: Color,
    val statusAlert: Color,
    val statusAlertText: Color,
    val statusAlertContainerContent: Color,
    val statusNeutral: Color,
)

object GuardianColorTokens {
    val light = GuardianSemanticColors(
        bgCanvas = Color(0xFFF4F7FA),
        surfacePrimary = Color(0xFFFFFFFF),
        surfaceElevated = Color(0xFFFCFDFE),
        borderSubtle = Color(0xFFD8E0E8),
        textPrimary = Color(0xFF0B131E),
        textMuted = Color(0xFF475569),
        textTertiary = Color(0xFF69788A),
        accentBrand = Color(0xFF0F766E),
        accentContainer = Color(0xFFCCFBF1),
        accentContainerContent = Color(0xFF134E4A),
        statusSafe = Color(0xFF0F766E),
        statusSafeText = Color(0xFF0F766E),
        statusSafeContainer = Color(0xFFCCFBF1),
        statusSafeContainerContent = Color(0xFF134E4A),
        statusCaution = Color(0xFF9A5B00),
        statusCautionContainer = Color(0xFFFFEDD5),
        statusCautionContainerContent = Color(0xFF7C2D12),
        statusAlert = Color(0xFFDC2626),
        statusAlertText = Color(0xFF991B1B),
        statusAlertContainerContent = Color(0xFFFFFFFF),
        statusNeutral = Color(0xFF526171),
    )

    val dark = GuardianSemanticColors(
        bgCanvas = Color(0xFF061017),
        surfacePrimary = Color(0xFF0B131E),
        surfaceElevated = Color(0xFF121E2E),
        borderSubtle = Color(0x14FFFFFF),
        textPrimary = Color(0xFFF2F6FB),
        textMuted = Color(0xFF9AA8B8),
        textTertiary = Color(0xFF8695A8),
        accentBrand = Color(0xFF0F766E),
        accentContainer = Color(0xFF0F766E),
        accentContainerContent = Color(0xFFF2F6FB),
        statusSafe = Color(0xFF0F766E),
        statusSafeText = Color(0xFF5EEAD4),
        statusSafeContainer = Color(0xFF115E59),
        statusSafeContainerContent = Color(0xFFCCFBF1),
        statusCaution = Color(0xFFFFCB70),
        statusCautionContainer = Color(0xFF7C2D12),
        statusCautionContainerContent = Color(0xFFFFEDD5),
        statusAlert = Color(0xFFDC2626),
        statusAlertText = Color(0xFFFF7774),
        statusAlertContainerContent = Color(0xFF3B0808),
        statusNeutral = Color(0xFF9AA8B8),
    )
}

object GuardianPalette {
    val Primary = Color(0xFF0F172A)
    val Teal = GuardianColorTokens.light.accentBrand
    val Indigo = Color(0xFF4F46E5)
    val Other = Color(0xFF64748B)
    val Amber = GuardianColorTokens.light.statusCaution
    val Background = GuardianColorTokens.light.bgCanvas
    val DarkSlate = GuardianColorTokens.dark.bgCanvas
    val Surface = GuardianColorTokens.light.surfacePrimary
    val SurfaceTint = GuardianColorTokens.light.bgCanvas
    val TextSecondary = GuardianColorTokens.light.textMuted
    val Outline = GuardianColorTokens.light.borderSubtle
    val Error = GuardianColorTokens.light.statusAlert

    val bgCanvas = GuardianColorTokens.light.bgCanvas
    val surfacePrimary = GuardianColorTokens.light.surfacePrimary
    val surfaceElevated = GuardianColorTokens.light.surfaceElevated
    val borderSubtle = GuardianColorTokens.light.borderSubtle
    val textPrimary = GuardianColorTokens.light.textPrimary
    val textMuted = GuardianColorTokens.light.textMuted
    val accentBrand = GuardianColorTokens.light.accentBrand
    val statusSafe = GuardianColorTokens.light.statusSafe
    val statusCaution = GuardianColorTokens.light.statusCaution
    val statusAlert = GuardianColorTokens.light.statusAlert
    val statusNeutral = GuardianColorTokens.light.statusNeutral
}
