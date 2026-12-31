package com.jabka.phoneashost.adb

import java.io.File

/** Удобные высокоуровневые операции поверх [AdbConnection], которыми пользуется UI. */
class AdbCommands(private val connection: AdbConnection) {

    /** Выполняет shell-команду и возвращает весь её вывод (stdout+stderr вместе, как в "adb shell"). */
    suspend fun shell(command: String): String {
        val stream = connection.open("shell:$command")
        val out = stream.readAll()
        return String(out, Charsets.UTF_8)
    }

    suspend fun push(local: File, remotePath: String, onProgress: (Long, Long) -> Unit = { _, _ -> }) {
        val sync = connection.open("sync:")
        try {
            AdbSync.push(sync, local, remotePath, onProgress = onProgress)
        } finally {
            sync.close()
        }
    }

    suspend fun pull(remotePath: String, local: File, onProgress: (Long) -> Unit = {}) {
        val sync = connection.open("sync:")
        try {
            AdbSync.pull(sync, remotePath, local, onProgress = onProgress)
        } finally {
            sync.close()
        }
    }

    /** Классический способ установки: закинуть APK в /data/local/tmp и попросить pm install. */
    suspend fun installApk(apk: File, onProgress: (String) -> Unit = {}) {
        val remote = "/data/local/tmp/${apk.name}"
        onProgress("Копирую ${apk.name} на устройство…")
        push(apk, remote) { sent, total ->
            if (total > 0) onProgress("Копирую: ${sent * 100 / total}%")
        }
        onProgress("Устанавливаю через pm install…")
        val result = shell("pm install -r -t \"$remote\"")
        onProgress(result.trim())
        shell("rm -f \"$remote\"")
    }
}
