package com.jabka.phoneashost.root

import com.jabka.phoneashost.adb.AdbCommands
import com.jabka.phoneashost.fastboot.FastbootConnection
import java.io.File

/**
 * Оркестрация root-установки. Мы НЕ реализуем свой патчер boot.img —
 * это отдельный сложный бинарный формат (как magiskboot), и каждый проект
 * (KernelSU/BAKUSU/KernelSU-Next) уже поддерживает свой проверенный патчер
 * в собственном Manager APK. Правильный и безопасный путь — вытащить
 * boot.img с целевого устройства, передать его в официальный Manager
 * выбранного проекта (пользователь патчит его там несколькими тапами),
 * забрать результат и прошить обратно.
 */
class RootInstaller(private val adb: AdbCommands, private val onInfo: (String) -> Unit) {

    /** Определяет активный boot-слот (для A/B устройств) и путь к разделу boot. */
    suspend fun resolveBootPartitionPath(): String {
        val slot = adb.shell("getprop ro.boot.slot_suffix").trim() // "" | "_a" | "_b"
        val candidate = "/dev/block/by-name/boot$slot"
        onInfo("Раздел boot: $candidate")
        return candidate
    }

    /** Снимает дамп текущего boot.img с устройства в локальный файл [outFile]. */
    suspend fun pullBootImage(outFile: File): File {
        val partition = resolveBootPartitionPath()
        onInfo("Копирую $partition во временный файл на устройстве…")
        adb.shell("dd if=$partition of=/sdcard/phoneashost_boot.img bs=4M")
        onInfo("Скачиваю boot.img на хост-телефон…")
        adb.pull("/sdcard/phoneashost_boot.img", outFile) { received ->
            onInfo("Скачано: ${received / 1024} КБ")
        }
        adb.shell("rm -f /sdcard/phoneashost_boot.img")
        return outFile
    }

    /** Прошивает уже пропатченный (пользователем, через официальный Manager) boot.img обратно. */
    suspend fun flashPatchedBoot(fastboot: FastbootConnection, patchedFile: File, onProgress: (Long, Long) -> Unit) {
        onInfo("Перезагрузка в fastboot для прошивки…")
        adb.shell("reboot bootloader")
        // Примечание: после reboot bootloader старое ADB-соединение разрывается;
        // в UI после этого шага нужно заново подключиться в режиме fastboot
        // (MainActivity делает это автоматически через USB_DEVICE_ATTACHED).
        fastboot.flashFile(
            "boot",
            patchedFile,
            onInfo = { info -> onInfo("  $info") },
            onProgress = onProgress,
        )
        onInfo("Патченный boot.img прошит. Можно перезагружаться в систему.")
    }

    companion object {
        /** Пошаговая инструкция для пользователя — показывается перед переходом в Manager APK. */
        fun manualPatchInstructions(method: RootMethod): String = buildString {
            appendLine("1. Установите Manager-приложение ${method.displayName}, если его ещё нет (${method.projectUrl}).")
            appendLine("2. В Manager выберите «Patch boot image» / «Пропатчить образ» и укажите файл boot.img,")
            appendLine("   который мы только что сохранили.")
            appendLine("3. Дождитесь завершения патчинга и сохраните результат.")
            appendLine("4. Вернитесь сюда и выберите получившийся файл для прошивки.")
        }
    }
}
