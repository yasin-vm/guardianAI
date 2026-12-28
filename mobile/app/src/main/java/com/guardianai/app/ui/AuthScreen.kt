package com.guardianai.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.guardianai.app.data.UserRole
import com.guardianai.app.ui.theme.GuardianCard
import com.guardianai.app.ui.theme.GuardianPalette

@Composable
fun AuthScreen(state: GuardianUiState, viewModel: GuardianViewModel) {
    var registering by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var familyName by rememberSaveable { mutableStateOf("") }
    var role by rememberSaveable { mutableStateOf(UserRole.PARENT) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Color(0xFF2DD4BF),
        unfocusedBorderColor = Color(0x4D94A3B8),
        focusedLabelColor = Color(0xFF2DD4BF),
        unfocusedLabelColor = Color(0xFFCBD5E1),
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        cursorColor = Color(0xFF10B981),
        focusedTrailingIconColor = Color(0xFF2DD4BF),
        unfocusedTrailingIconColor = Color(0xFFCBD5E1),
    )

    GuardianAuroraBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 20.dp),
            ) {
                GuardianShieldMark(size = 64.dp)
                Text(
                    "GuardianAI",
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                )
                Text(
                    "Calm, Privacy-First Family Wellbeing",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFA7F3D0),
                )
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 480.dp),
                shape = RoundedCornerShape(24.dp),
                color = Color(0xD90A1920),
                border = BorderStroke(1.dp, Color(0x332DD4BF)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AnimatedContent(
                        targetState = registering,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "auth_mode_switch",
                    ) { isRegister ->
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                if (isRegister) "Create an account" else "Sign in",
                                style = MaterialTheme.typography.titleLarge,
                                color = Color.White,
                            )
                            if (isRegister) {
                                OutlinedTextField(
                                    value = name,
                                    onValueChange = { name = it },
                                    label = { Text("Name") },
                                    singleLine = true,
                                    colors = fieldColors,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            OutlinedTextField(
                                value = email,
                                onValueChange = { email = it },
                                label = { Text("Email") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                singleLine = true,
                                colors = fieldColors,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = password,
                                onValueChange = { password = it },
                                label = { Text("Password") },
                                visualTransformation = if (showPassword) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                singleLine = true,
                                colors = fieldColors,
                                modifier = Modifier.fillMaxWidth(),
                                trailingIcon = {
                                    IconButton(onClick = { showPassword = !showPassword }) {
                                        Icon(
                                            imageVector = if (showPassword) {
                                                Icons.Rounded.VisibilityOff
                                            } else {
                                                Icons.Rounded.Visibility
                                            },
                                            contentDescription = if (showPassword) {
                                                "Hide password"
                                            } else {
                                                "Show password"
                                            },
                                        )
                                    }
                                },
                            )
                            if (isRegister) {
                                Text(
                                    "Minimum 10 characters required",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF94A3B8),
                                )
                                Text(
                                    "Choose your role",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(
                                        selected = role == UserRole.PARENT,
                                        onClick = { role = UserRole.PARENT },
                                        colors = RadioButtonDefaults.colors(
                                            selectedColor = Color(0xFF10B981),
                                            unselectedColor = Color(0xFF94A3B8),
                                        ),
                                    )
                                    Text("Parent", color = Color.White)
                                    RadioButton(
                                        selected = role == UserRole.CHILD,
                                        onClick = { role = UserRole.CHILD },
                                        colors = RadioButtonDefaults.colors(
                                            selectedColor = Color(0xFF10B981),
                                            unselectedColor = Color(0xFF94A3B8),
                                        ),
                                    )
                                    Text("Child", color = Color.White)
                                }
                                if (role == UserRole.PARENT) {
                                    OutlinedTextField(
                                        value = familyName,
                                        onValueChange = { familyName = it },
                                        label = { Text("Family name") },
                                        singleLine = true,
                                        colors = fieldColors,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }
                    state.message?.let {
                        Text(it, color = Color(0xFFFCA5A5))
                    }
                    Button(
                        onClick = {
                            if (registering) {
                                viewModel.register(
                                    name = name,
                                    email = email,
                                    password = password,
                                    role = role,
                                    familyName = familyName,
                                )
                            } else {
                                viewModel.signIn(email, password)
                            }
                        },
                        enabled = !state.busy &&
                            email.isNotBlank() &&
                            password.isNotBlank() &&
                            (!registering || (
                                name.isNotBlank() &&
                                    password.length >= 10 &&
                                    (role != UserRole.PARENT || familyName.isNotBlank())
                                )),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF10B981),
                            contentColor = Color(0xFF04221C),
                            disabledContainerColor = Color(0x3310B981),
                            disabledContentColor = Color(0x80FFFFFF),
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (state.busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = Color(0xFF04221C),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Text(if (registering) "Create account" else "Sign in")
                        }
                    }
                    TextButton(
                        onClick = { registering = !registering },
                        enabled = !state.busy,
                    ) {
                        Text(
                            if (registering) "Already have an account? Sign in"
                            else "New to GuardianAI? Register",
                            color = Color(0xFFA7F3D0),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun GuardianShieldLogo(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(56.dp)) {
        val shield = Path().apply {
            moveTo(size.width * 0.5f, size.height * 0.08f)
            lineTo(size.width * 0.88f, size.height * 0.25f)
            lineTo(size.width * 0.84f, size.height * 0.59f)
            cubicTo(
                size.width * 0.81f,
                size.height * 0.77f,
                size.width * 0.66f,
                size.height * 0.91f,
                size.width * 0.5f,
                size.height * 0.96f,
            )
            cubicTo(
                size.width * 0.34f,
                size.height * 0.91f,
                size.width * 0.19f,
                size.height * 0.77f,
                size.width * 0.16f,
                size.height * 0.59f,
            )
            lineTo(size.width * 0.12f, size.height * 0.25f)
            close()
        }
        drawPath(
            path = shield,
            brush = Brush.linearGradient(
                colors = listOf(GuardianPalette.Primary, Color(0xFF334155)),
                start = Offset.Zero,
                end = Offset(size.width, size.height),
            ),
        )
        val spark = Path().apply {
            moveTo(size.width * 0.5f, size.height * 0.32f)
            lineTo(size.width * 0.59f, size.height * 0.47f)
            lineTo(size.width * 0.75f, size.height * 0.53f)
            lineTo(size.width * 0.59f, size.height * 0.59f)
            lineTo(size.width * 0.5f, size.height * 0.75f)
            lineTo(size.width * 0.41f, size.height * 0.59f)
            lineTo(size.width * 0.25f, size.height * 0.53f)
            lineTo(size.width * 0.41f, size.height * 0.47f)
            close()
        }
        drawPath(path = spark, color = GuardianPalette.Teal)
        drawCircle(
            color = Color.White,
            radius = size.minDimension * 0.045f,
            center = Offset(size.width * 0.5f, size.height * 0.535f),
        )
    }
}

@Composable
fun PairingScreen(state: GuardianUiState, viewModel: GuardianViewModel) {
    var code by rememberSaveable { mutableStateOf("") }
    var deviceName by rememberSaveable { mutableStateOf("Android device") }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Pair this device", style = MaterialTheme.typography.headlineSmall)
        Text("Ask your parent for a six-digit family pairing code.")
        OutlinedTextField(
            value = code,
            onValueChange = { code = it.filter(Char::isDigit).take(6) },
            label = { Text("6-digit pairing code") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = deviceName,
            onValueChange = { deviceName = it },
            label = { Text("Device name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        state.message?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
        }
        Button(
            onClick = { viewModel.pairChild(code, deviceName) },
            enabled = !state.busy && code.length == 6 && deviceName.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (state.busy) "Pairing..." else "Pair device")
        }
        TextButton(onClick = viewModel::signOut) {
            Text("Sign out")
        }
    }
}
