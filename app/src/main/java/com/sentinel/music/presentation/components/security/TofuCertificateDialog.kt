package com.sentinel.music.presentation.components.security

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.sentinel.music.data.api.CertPinInfo
import com.sentinel.music.ui.theme.SentinelTheme

/**
 * Общий диалог подтверждения самоподписанного или изменившегося TLS-сертификата (TOFU).
 */
@Composable
fun TofuCertificateDialog(
    certInfo: CertPinInfo,
    confirmText: String = "Доверять",
    dismissText: String = "Отмена",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = SentinelTheme.colors

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgModal,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textSecondary,
        title = {
            Text("Подтверждение сертификата (TOFU)")
        },
        text = {
            Text(
                "Сервер ${certInfo.host}:${certInfo.port} использует самоподписанный сертификат или сертификат для другого домена.\n\n" +
                    "Владелец: ${certInfo.subject.ifBlank { "Не указан" }}\n" +
                    "SHA-256 отпечаток:\n${certInfo.formattedFingerprint}\n\n" +
                    "Доверять этому отпечатку сертификата для подключений к этому адресу?"
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = colors.textOnAccent
                )
            ) {
                Text(confirmText)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(contentColor = colors.textMuted)
            ) {
                Text(dismissText)
            }
        }
    )
}
