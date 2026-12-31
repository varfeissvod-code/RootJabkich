package com.jabka.phoneashost.adb

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Реализация протокола "sync:" (см. SYNC.TXT в исходниках AOSP adb) —
 * то же самое, что использует `adb push` / `adb pull`.
 */
object AdbSync {

    private const val SYNC_CHUNK = 64 * 1024 // 64 KiB — стандартный размер блока у adb sync

    private fun id(s: String) = s.toByteArray(Charsets.US_ASCII)
    private fun le32(v: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()

    /** Загружает локальный файл [local] на устройство по пути [remotePath] (режим файла 0644 по умолчанию). */
    suspend fun push(
        sync: AdbStream,
        local: File,
        remotePath: String,
        mode: Int = 0b110_100_100 or 0x8000, // обычный файл, rw-r--r--
        onProgress: (sent: Long, total: Long) -> Unit = { _, _ -> },
    ) {
        val header = "$remotePath,$mode"
        send(sync, id("SEND") + le32(header.length) + header.toByteArray(Charsets.UTF_8))

        val total = local.length()
        var sent = 0L
        local.inputStream().use { input ->
            val buf = ByteArray(SYNC_CHUNK)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                send(sync, id("DATA") + le32(n) + buf.copyOf(n))
                sent += n
                onProgress(sent, total)
            }
        }

        val mtimeSec = (local.lastModified() / 1000).toInt()
        send(sync, id("DONE") + le32(mtimeSec))

        val resp = readSyncResponse(sync)
        if (resp.id != "OKAY") {
            throw AdbIoException("push отклонён устройством: ${resp.id} ${String(resp.data, Charsets.UTF_8)}")
        }
    }

    /** Скачивает файл [remotePath] с устройства в локальный файл [local]. */
    suspend fun pull(
        sync: AdbStream,
        remotePath: String,
        local: File,
        onProgress: (received: Long) -> Unit = {},
    ) {
        send(sync, id("RECV") + le32(remotePath.length) + remotePath.toByteArray(Charsets.UTF_8))

        local.outputStream().use { out ->
            var received = 0L
            while (true) {
                val resp = readSyncResponse(sync)
                when (resp.id) {
                    "DATA" -> {
                        out.write(resp.data)
                        received += resp.data.size
                        onProgress(received)
                    }
                    "DONE" -> return
                    "FAIL" -> throw AdbIoException("pull отклонён устройством: ${String(resp.data, Charsets.UTF_8)}")
                    else -> throw AdbIoException("Неожиданный ответ sync-протокола: ${resp.id}")
                }
            }
        }
    }

    private data class SyncResp(val id: String, val data: ByteArray)

    /** Один "кадр" sync-протокола состоит из 4-байтового id + 4-байтовой длины (+ данные для DATA/FAIL). */
    private suspend fun readSyncResponse(sync: AdbStream): SyncResp {
        // Данные приходят через обычный ADB WRTE-канал — склеиваем, пока не накопим минимум 8 байт заголовка.
        var buffer = ByteArray(0)
        suspend fun ensure(n: Int) {
            while (buffer.size < n) {
                val chunk = sync.read() ?: throw AdbIoException("Поток sync закрылся раньше ответа")
                buffer += chunk
            }
        }
        ensure(8)
        val idStr = String(buffer.copyOfRange(0, 4), Charsets.US_ASCII)
        val len = ByteBuffer.wrap(buffer, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
        ensure(8 + len)
        val data = buffer.copyOfRange(8, 8 + len)
        return SyncResp(idStr, data)
    }

    private fun send(sync: AdbStream, bytes: ByteArray) = sync.write(bytes)
}
