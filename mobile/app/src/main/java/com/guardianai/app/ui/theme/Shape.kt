package com.guardianai.app.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object GuardianShapes {
    val chip = RoundedCornerShape(8.dp)
    val input = RoundedCornerShape(12.dp)
    val inputEmphasized = RoundedCornerShape(16.dp)
    val card = RoundedCornerShape(20.dp)
    val cardLarge = RoundedCornerShape(24.dp)
    val modal = RoundedCornerShape(28.dp)
    val pill = CircleShape
}

fun concentricInnerRadius(outer: Dp, padding: Dp): Dp =
    maxOf(0.dp, outer - padding)
