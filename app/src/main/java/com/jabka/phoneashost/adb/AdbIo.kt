package com.jabka.phoneashost.adb

import com.jabka.phoneashost.usb.UsbTarget
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Таймаут одной bulk-транзакции в миллисекундах. */
private const val BULK_TIMEOUT_MS = 5000

class AdbIoException(message: String) : Exception(message)

/** Чтение/запись сырых ADB-сообщений поверх уже открытого USB bulk-соединения. */
class AdbIo(private val target: UsbTarget) {

    fun writeMessage(msg: AdbProtocol.Message) {
        val header = msg.encode().copyOfRange(0, 24)
        writeBulk(header)
        if (msg.data.isNotEmpty()) {
            writeBulk(msg.data)
        }
    }

    /** Таймаут для заголовка можно переопределить — полезно при долгом ожидании
     *  подтверждения на экране устройства (запрос разрешения на отладку). */
    fun readMessage(headerTimeoutMs: Int = BULK_TIMEOUT_MS): AdbProtocol.Message {
        val headerBytes = readBulkExact(24, headerTimeoutMs)
        val buf = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN)
        val command = buf.int
        val arg0 = buf.int
        val arg1 = buf.int
        val dataLen = buf.int
        val dataChecksum = buf.int
        val magic = buf.int

        if (magic != command.inv()) {
            throw AdbIoException("Повреждён заголовок ADB-сообщения (magic mismatch)")
        }
        if (dataLen < 0 || dataLen > AdbProtocol.MAX_PAYLOAD) {
            throw AdbIoException("Некорректная длина данных в ADB-сообщении: $dataLen")
        }

        val data = if (dataLen > 0) readBulkExact(dataLen, BULK_TIMEOUT_MS) else ByteArray(0)
        val actualChecksum = AdbProtocol.Message.checksum(data)
        if (actualChecksum != dataChecksum) {
            throw AdbIoException("Не совпадает контрольная сумма данных ADB-сообщения")
        }

        return AdbProtocol.Message(command, arg0, arg1, data)
    }

    private fun writeBulk(bytes: ByteArray) {
        var offset = 0
        while (offset < bytes.size) {
            val chunk = bytes.copyOfRange(offset, bytes.size)
            val sent = target.connection.bulkTransfer(target.epOut, chunk, chunk.size, BULK_TIMEOUT_MS)
            if (sent < 0) throw AdbIoException("Ошибка записи в USB (bulkTransfer OUT вернул $sent)")
            offset += sent
        }
    }

    private fun readBulkExact(length: Int, timeoutMs: Int): ByteArray {
        val out = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val buf = ByteArray(length - offset)
            val read = target.connection.bulkTransfer(target.epIn, buf, buf.size, timeoutMs)
            if (read < 0) throw AdbIoException("Устройство не ответило вовремя (bulkTransfer IN вернул $read)")
            System.arraycopy(buf, 0, out, offset, read)
            offset += read
        }
        return out
    }
}
