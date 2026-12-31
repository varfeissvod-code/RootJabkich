package com.jabka.phoneashost.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.jabka.phoneashost.root.RootInstaller
import com.jabka.phoneashost.root.RootMethod
import com.jabka.phoneashost.root.RootMethods
import java.io.File

private sealed class RootFlowStep {
    object Idle : RootFlowStep()
    data class BootPulled(val method: RootMethod, val bootImg: File) : RootFlowStep()
}

@Composable
fun RootMethodScreen(controller: HostController, modifier: Modifier = Modifier) {
    val info = controller.state.collectAsState().value.deviceInfo
    var step by remember { mutableStateOf<RootFlowStep>(RootFlowStep.Idle) }
    var pendingWarning by remember { mutableStateOf<Pair<RiskWarning, () -> Unit>?>(null) }

    val patchedFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val current = step
        if (uri != null && current is RootFlowStep.BootPulled) {
            val patched = controller.copyUriToCache(uri, "patched_boot.img")
            pendingWarning = flashWarning(current.method) to {
                controller.runTask("Прошивка пропатченного boot (${current.method.displayName})") {
                    val installer = controller.rootInstaller() ?: error("нет ADB-соединения")
                    val fb = controller.fastboot ?: error(
                        "Переведите устройство в fastboot и дождитесь переподключения, затем выберите файл заново",
                    )
                    installer.flashPatchedBoot(fb, patched) { sent, total ->
                        controller.progress(sent.toFloat() / total, "Прошивка boot")
                    }
                }
                step = RootFlowStep.Idle
            }
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Card(Modifier.fillMaxWidth().padding(12.dp)) {
            Column(Modifier.padding(12.dp)) {
                Text("Устройство", style = MaterialTheme.typography.titleSmall)
                Text(
                    if (info.model.isBlank()) "Подключитесь по ADB, чтобы увидеть данные устройства"
                    else "${info.model} (${info.codename}) • Android ${info.androidVersion} • ${info.buildId}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(RootMethods.all) { method ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    border = if (method.recommended) BorderStroke(2.dp, Color(0xFFFF7FB0)) else null,
                    colors = CardDefaults.cardColors(),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text(method.displayName, style = MaterialTheme.typography.titleMedium)
                            if (method.recommended) {
                                AssistChip(
                                    onClick = {},
                                    label = { Text("Рекомендуется") },
                                    modifier = Modifier.padding(start = 8.dp),
                                )
                            }
                        }
                        Text(method.description, style = MaterialTheme.typography.bodySmall)
                        Text(
                            method.updateNote,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (method.recommended) Color(0xFF3FA66B) else Color.Gray,
                        )

                        Button(
                            modifier = Modifier.padding(top = 8.dp),
                            onClick = {
                                pendingWarning = pullWarning(method) to {
                                    controller.runTask("Снимаю дамп boot.img (${method.displayName})") {
                                        val installer = controller.rootInstaller() ?: error("нет ADB-соединения")
                                        val out = File(controller.cacheDir(), "boot_${method.id}.img")
                                        installer.pullBootImage(out)
                                        step = RootFlowStep.BootPulled(method, out)
                                        controller.log(RootInstaller.manualPatchInstructions(method))
                                    }
                                }
                            },
                        ) { Text("Начать: снять boot.img с устройства") }

                        val current = step
                        if (current is RootFlowStep.BootPulled && current.method.id == method.id) {
                            OutlinedButton(
                                modifier = Modifier.padding(top = 8.dp),
                                onClick = { patchedFilePicker.launch(arrayOf("*/*")) },
                            ) { Text("boot.img готов, пропатчен — выбрать и прошить") }
                        }
                    }
                }
            }
        }
    }

    pendingWarning?.let { (warning, action) ->
        WarningDialog(
            warning = warning,
            onConfirm = { pendingWarning = null; action() },
            onDismiss = { pendingWarning = null },
        )
    }
}

private fun pullWarning(method: RootMethod) = RiskWarning(
    title = "Снять дамп boot.img",
    whatWillHappen = "Приложение скопирует текущий раздел boot с устройства. Само по себе устройство не меняется — " +
        "это безопасный шаг. Patch делается во внешнем приложении ${method.displayName}.",
    risks = listOf("Нужно достаточно места на устройстве и хосте", "Требуется root-доступ для чтения /dev/block напрямую — без него шаг завершится ошибкой"),
)

private fun flashWarning(method: RootMethod) = RiskWarning(
    title = "Прошить пропатченный boot (${method.displayName})",
    whatWillHappen = "Устройство перезагрузится в fastboot и раздел boot будет перезаписан выбранным файлом. " +
        "Это меняет возможность загрузки системы.",
    risks = listOf(
        "Если файл пропатчен неправильно или не тем Manager — устройство может не загрузиться",
        "Для отката нужен оригинальный (непропатченный) boot.img, снятый на предыдущем шаге",
        "Производитель может считать это основанием для отказа в гарантии",
    ),
)
