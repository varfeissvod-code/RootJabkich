package com.jabka.phoneashost.fastboot

import com.jabka.phoneashost.usb.UsbTarget

class FastbootIoException(message: String) : Exception(message)

/**
 * Низкоуровневый обмен пакетами по протоколу fastboot (см. AOSP
 * system/core/fastboot/usb_linux.cpp / fastboot_protocol.txt). Команды и
 * короткие ответы — ASCII-пакеты до 64 байт; передача образа идёт отдельными
 * «сырыми» bulk-транзакциями без обрамления.
 */
class FastbootIo(private val target: UsbTarget) {

    fun writeRaw(bytes: ByteArray, timeoutMs: Int = 10_000) {
        var offset = 0
        while (offset < bytes.size) {
            val remaining = bytes.size - offset
            val chunk = if (remaining > CHUNK) remaining.let { bytes.copyOfRange(offset, offset + CHUNK) }
            else bytes.copyOfRange(offset, bytes.size)
            val sent = target.connection.bulkTransfer(target.epOut, chunk, chunk.size, timeoutMs)
            if (sent < 0) throw FastbootIoException("Ошибка записи в USB (fastboot OUT вернул $sent)")
            offset += sent
        }
    }

    fun writeCommand(cmd: String, timeoutMs: Int = 10_000) {
        val bytes = cmd.toByteArray(Charsets.US_ASCII)
        require(bytes.size <= 64) { "Команда fastboot длиннее 64 байт: $cmd" }
        val sent = target.connection.bulkTransfer(target.epOut, bytes, bytes.size, timeoutMs)
        if (sent != bytes.size) throw FastbootIoException("Не удалось отправить команду fastboot целиком")
    }

    /** Один входящий пакет-ответ (до 256 байт достаточно для стандартных ответов). */
    fun readPacket(timeoutMs: Int): String {
        val buf = ByteArray(256)
        val read = target.connection.bulkTransfer(target.epIn, buf, buf.size, timeoutMs)
        if (read < 0) throw FastbootIoException("Устройство не ответило вовремя (fastboot IN вернул $read)")
        return String(buf, 0, read, Charsets.US_ASCII)
    }

    companion object {
        private const val CHUNK = 1 shl 16 // 64 KiB на одну bulk-транзакцию при передаче образа
    }
}
