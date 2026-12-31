package com.jabka.phoneashost.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jabka.phoneashost.R

data class RiskWarning(
    val title: String,
    val whatWillHappen: String,
    val risks: List<String>,
)

/**
 * Диалог подтверждения перед необратимым действием. Кнопка "Выполнить"
 * активна только после того, как пользователь явно отметил, что понимает
 * риски — так его сложнее нажать не глядя.
 */
@Composable
fun WarningDialog(
    warning: RiskWarning,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    var understood by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(warning.title) },
        text = {
            Column {
                Text(warning.whatWillHappen, style = MaterialTheme.typography.bodyMedium)
                Text(
                    stringResource(R.string.warning_risks_label),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 8.dp),
                )
                warning.risks.forEach { risk ->
                    Text("• $risk", style = MaterialTheme.typography.bodySmall)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 12.dp),
                ) {
                    Checkbox(checked = understood, onCheckedChange = { understood = it })
                    Text(stringResource(R.string.warning_understood_checkbox))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = understood) { Text(stringResource(R.string.warning_confirm_button)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.warning_cancel_button)) }
        },
    )
}
