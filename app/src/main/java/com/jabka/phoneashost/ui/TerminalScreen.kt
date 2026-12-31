package com.jabka.phoneashost.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jabka.phoneashost.usb.LinkMode

@Composable
fun TerminalScreen(controller: HostController, mode: LinkMode, modifier: Modifier = Modifier) {
    var input by remember { mutableStateOf("") }

    Column(modifier = modifier.fillMaxSize().padding(12.dp)) {
        Text(
            text = when (mode) {
                LinkMode.ADB -> "Режим: adb shell — вводите команду без префикса \"adb shell\""
                LinkMode.FASTBOOT -> "Режим: fastboot — вводите команду без слова \"fastboot\" (например getvar:product)"
                else -> "Устройство не подключено"
            },
            style = MaterialTheme.typography.bodySmall,
        )

        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                label = { Text("Команда") },
                singleLine = true,
            )
            Button(
                modifier = Modifier.padding(start = 8.dp),
                enabled = input.isNotBlank() && mode != LinkMode.UNKNOWN,
                onClick = {
                    val cmd = input
                    input = ""
                    controller.runTask("» $cmd") {
                        val output = when (mode) {
                            LinkMode.ADB -> controller.adb?.shell(cmd) ?: "нет ADB-соединения"
                            LinkMode.FASTBOOT -> controller.fastboot?.command(cmd) { info -> controller.log("  $info") } ?: "нет fastboot-соединения"
                            else -> "нет соединения"
                        }
                        if (output.isNotBlank()) controller.log(output.trimEnd())
                    }
                },
            ) { Text("▶") }
        }
    }
}
