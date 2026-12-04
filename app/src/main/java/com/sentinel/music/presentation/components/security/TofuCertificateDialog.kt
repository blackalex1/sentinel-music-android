package com.sentinel.music.presentation.components.security

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.sentinel.music.data.api.CertPinInfo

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
    AlertDialog(
        onDismissRequest = onDismiss,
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
            Button(onClick = onConfirm) {
                Text(confirmText)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(dismissText)
            }
        }
    )
}
