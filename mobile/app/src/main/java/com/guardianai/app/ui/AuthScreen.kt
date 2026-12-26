package com.guardianai.app.ui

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        GuardianCard(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 480.dp),
            tonal = false,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                GuardianShieldLogo()
                Text(
                    "GuardianAI",
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    "Thoughtful guidance. Stronger privacy.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    if (registering) "Create an account" else "Sign in",
                    style = MaterialTheme.typography.titleLarge,
                )
                if (registering) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    singleLine = true,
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
                if (registering) {
                    Text(
                        "Minimum 10 characters required",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text("Choose your role", style = MaterialTheme.typography.titleMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = role == UserRole.PARENT,
                            onClick = { role = UserRole.PARENT },
                        )
                        Text("Parent")
                        RadioButton(
                            selected = role == UserRole.CHILD,
                            onClick = { role = UserRole.CHILD },
                        )
                        Text("Child")
                    }
                    if (role == UserRole.PARENT) {
                        OutlinedTextField(
                            value = familyName,
                            onValueChange = { familyName = it },
                            label = { Text("Family name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                state.message?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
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
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (state.busy) {
                        CircularProgressIndicator()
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
                    )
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
