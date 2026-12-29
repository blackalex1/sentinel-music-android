package com.sentinel.music.presentation.auth.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sentinel.music.ui.theme.SentinelTheme

@Composable
fun ManualLoginForm(
    serverUrl: String,
    onServerUrlChange: (String) -> Unit,
    username: String,
    onUsernameChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    isRegisterMode: Boolean,
    isLoading: Boolean,
    errorMessage: String?,
    infoMessage: String?,
    onSubmit: () -> Unit,
    onOpenQrDialog: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = SentinelTheme.colors
    var isPasswordVisible by remember { mutableStateOf(false) }
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = c.primary,
        unfocusedBorderColor = c.borderColor,
        focusedTextColor = c.textPrimary,
        unfocusedTextColor = c.textPrimary,
        focusedContainerColor = c.bgWell,
        unfocusedContainerColor = c.bgWell,
        focusedLabelColor = c.primarySoft,
        unfocusedLabelColor = c.textMuted
    )

    Column(modifier = modifier.fillMaxWidth()) {
        // Поле: URL сервера
        OutlinedTextField(
            value = serverUrl,
            onValueChange = onServerUrlChange,
            label = { Text("Адрес сервера (URL)") },
            placeholder = { Text("https://...") },
            leadingIcon = {
                Icon(Icons.Filled.Dns, contentDescription = null, tint = c.primarySoft)
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Next,
                autoCorrectEnabled = false
            ),
            colors = fieldColors,
            shape = RoundedCornerShape(12.dp)
        )

        Spacer(Modifier.height(12.dp))

        // Поле: Логин
        OutlinedTextField(
            value = username,
            onValueChange = onUsernameChange,
            label = { Text("Имя пользователя (Логин)") },
            leadingIcon = {
                Icon(Icons.Filled.Person, contentDescription = null, tint = c.primarySoft)
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Text,
                imeAction = ImeAction.Next,
                autoCorrectEnabled = false
            ),
            colors = fieldColors,
            shape = RoundedCornerShape(12.dp)
        )

        Spacer(Modifier.height(12.dp))

        // Поле: Пароль
        OutlinedTextField(
            value = password,
            onValueChange = onPasswordChange,
            label = { Text("Пароль") },
            leadingIcon = {
                Icon(Icons.Filled.Lock, contentDescription = null, tint = c.primarySoft)
            },
            trailingIcon = {
                IconButton(onClick = { isPasswordVisible = !isPasswordVisible }) {
                    Icon(
                        imageVector = if (isPasswordVisible) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                        contentDescription = "Скрыть/Показать пароль",
                        tint = c.textMuted
                    )
                }
            },
            visualTransformation = if (isPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
                autoCorrectEnabled = false
            ),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
            colors = fieldColors,
            shape = RoundedCornerShape(12.dp)
        )

        // Блок сообщений об ошибке или инфо
        AnimatedVisibility(visible = errorMessage != null) {
            Surface(
                color = c.accentRose.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, c.accentRose.copy(alpha = 0.36f)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = c.accentRose)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = errorMessage ?: "",
                        color = c.textPrimary,
                        fontSize = 13.sp
                    )
                }
            }
        }

        AnimatedVisibility(visible = infoMessage != null) {
            Surface(
                color = c.accentGreen.copy(alpha = 0.15f),
                border = BorderStroke(1.dp, c.accentGreen.copy(alpha = 0.38f)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = c.accentGreen)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = infoMessage ?: "",
                        color = c.textPrimary,
                        fontSize = 13.sp
                    )
                }
            }
        }

        Spacer(Modifier.height(24.dp))

        // Основная кнопка "Войти" / "Зарегистрироваться"
        Button(
            onClick = onSubmit,
            enabled = !isLoading,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = c.primary,
                contentColor = c.textOnAccent
            ),
            shape = RoundedCornerShape(12.dp)
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    color = c.textOnAccent,
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.dp
                )
            } else {
                Text(
                    text = if (isRegisterMode) "Создать аккаунт" else "Подключиться и войти",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.textOnAccent
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        // Кнопка входа по QR-коду
        OutlinedButton(
            onClick = onOpenQrDialog,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, c.borderColor),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = c.textPrimary,
                containerColor = c.bgSubtle
            )
        ) {
            Icon(Icons.Filled.QrCodeScanner, contentDescription = null, tint = c.accentGreen)
            Spacer(Modifier.width(8.dp))
            Text("Вход по QR-коду / Токену")
        }
    }
}
