package com.jabka.phoneashost.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jabka.phoneashost.usb.LinkMode
import java.io.File

/** Один сценарий из списка на экране "Сценарии". [action] выполняется с [HostController]
 *  в качестве receiver'а, поэтому внутри можно обращаться к adb/fastboot/log напрямую. */
private data class Scenario(
    val title: String,
    val subtitle: String,
    val needsFile: Boolean = false,
    /** Если не null — перед выполнением обязательно показываем предупреждение и ждём подтверждения. */
    val warning: RiskWarning? = null,
    val action: suspend HostController.(file: File?) -> Unit,
)

@Composable
fun ScenariosScreen(controller: HostController, mode: LinkMode, modifier: Modifier = Modifier) {
    var pendingFilePicker by remember { mutableStateOf<Scenario?>(null) }
    var pendingWarning by remember { mutableStateOf<Pair<RiskWarning, () -> Unit>?>(null) }

    fun execute(scenario: Scenario, file: File?) {
        val run = { controller.runTask(scenario.title) { scenario.action(controller, file) } }
        if (scenario.warning != null) {
            pendingWarning = scenario.warning to run
        } else {
            run()
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val scenario = pendingFilePicker
        pendingFilePicker = null
        if (uri != null && scenario != null) {
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "file.bin"
            val file = controller.copyUriToCache(uri, name)
            execute(scenario, file)
        }
    }

    val scenarios = remember(mode) { scenariosFor(mode) }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(scenarios) { scenario ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(scenario.title, style = MaterialTheme.typography.titleMedium)
                    Text(scenario.subtitle, style = MaterialTheme.typography.bodySmall)
                    Button(
                        modifier = Modifier.padding(top = 8.dp),
                        onClick = {
                            if (scenario.needsFile) {
                                pendingFilePicker = scenario
                                filePicker.launch(arrayOf("*/*"))
                            } else {
                                execute(scenario, null)
                            }
                        },
                    ) { Text(if (scenario.needsFile) "Выбрать файл и выполнить" else "Выполнить") }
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

private fun scenariosFor(mode: LinkMode): List<Scenario> = when (mode) {
    LinkMode.FASTBOOT -> listOf(
        Scenario(
            title = "Разблокировать загрузчик",
            subtitle = "fastboot flashing unlock — сотрёт данные, нужно подтвердить на экране устройства",
            warning = RiskWarning(
                title = "Разблокировка загрузчика",
                whatWillHappen = "Устройство попросит подтверждение на своём экране и после этого полностью сотрёт " +
                    "пользовательские данные (сброс к заводским настройкам).",
                risks = listOf(
                    "Безвозвратная потеря всех данных на устройстве, если нет бэкапа",
                    "Производитель может лишить устройство гарантии",
                    "Сработает только если прошивка/регион вообще разрешают разблокировку",
                ),
            ),
        ) {
            val result = fastboot?.flashingUnlock { info -> log("  $info") }
            log("Ответ устройства: ${result ?: "нет соединения"}")
        },
        Scenario(
            title = "Залочить загрузчик обратно",
            subtitle = "fastboot flashing lock",
        ) {
            fastboot?.flashingLock { info -> log("  $info") }
        },
        Scenario(
            title = "Временно загрузить patched boot.img",
            subtitle = "fastboot boot <файл> — не меняет раздел, только для разовой проверки (например, патч Magisk)",
            needsFile = true,
        ) { file ->
            file ?: return@Scenario
            fastboot?.bootFile(
                file,
                onInfo = { info -> log("  $info") },
                onProgress = { sent, total -> progress(sent.toFloat() / total, "Загрузка образа") },
            )
        },
        Scenario(
            title = "Прошить boot-раздел",
            subtitle = "fastboot flash boot <файл> — запишет образ в раздел boot насовсем",
            needsFile = true,
            warning = RiskWarning(
                title = "Прошивка раздела boot",
                whatWillHappen = "Выбранный файл полностью заменит содержимое раздела boot на устройстве.",
                risks = listOf(
                    "Неподходящий образ может сделать устройство незагружаемым («кирпич»)",
                    "Сохраните оригинальный boot.img заранее, если хотите откатиться",
                ),
            ),
        ) { file ->
            file ?: return@Scenario
            fastboot?.flashFile(
                "boot",
                file,
                onInfo = { info -> log("  $info") },
                onProgress = { sent, total -> progress(sent.toFloat() / total, "Прошивка boot") },
            )
        },
        Scenario(
            title = "Перезагрузить в систему",
            subtitle = "fastboot reboot",
        ) { fastboot?.reboot() },
    )

    LinkMode.ADB -> listOf(
        Scenario(
            title = "Установить APK (например Magisk.apk)",
            subtitle = "adb push + pm install -r",
            needsFile = true,
        ) { file ->
            file ?: return@Scenario
            adb?.installApk(file) { status -> log("  $status") }
        },
        Scenario(
            title = "Перезагрузить в fastboot",
            subtitle = "adb reboot bootloader",
        ) { adb?.shell("reboot bootloader") },
        Scenario(
            title = "Информация об устройстве",
            subtitle = "модель, версия Android, номер сборки",
        ) {
            val model = adb?.shell("getprop ro.product.model")?.trim().orEmpty()
            val ver = adb?.shell("getprop ro.build.version.release")?.trim().orEmpty()
            val build = adb?.shell("getprop ro.build.display.id")?.trim().orEmpty()
            log("Модель: $model")
            log("Android: $ver")
            log("Сборка: $build")
        },
    )

    else -> emptyList()
}
