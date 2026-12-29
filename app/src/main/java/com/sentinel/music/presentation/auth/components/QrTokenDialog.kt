package com.sentinel.music.presentation.auth.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sentinel.music.ui.theme.SentinelTheme

@Composable
fun QrTokenDialog(
    onDismiss: () -> Unit,
    onApplyPayload: (String) -> Unit
) {
    var qrInputText by remember { mutableStateOf("") }
    val colors = SentinelTheme.colors

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgModal,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textSecondary,
        title = { Text("Сопряжение через QR / Токен", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text(
                    text = "Вставьте JSON-строку из QR-кода веб-интерфейса или скопированный токен сессии:",
                    fontSize = 13.sp,
                    color = colors.textMuted
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = qrInputText,
                    onValueChange = { qrInputText = it },
                    placeholder = { Text("{\"url\":\"https://...\",\"token\":\"...\"}", color = colors.textDim) },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 4,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
                        focusedBorderColor = colors.primary,
                        unfocusedBorderColor = colors.borderColor,
                        focusedContainerColor = colors.bgWell,
                        unfocusedContainerColor = colors.bgWell,
                        cursorColor = colors.primary
                    )
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onApplyPayload(qrInputText)
                },
                colors = ButtonDefaults.textButtonColors(contentColor = colors.primarySoft)
            ) {
                Text("Применить", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(contentColor = colors.textMuted)
            ) {
                Text("Отмена")
            }
        }
    )
}
