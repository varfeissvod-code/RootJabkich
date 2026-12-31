package com.jabka.phoneashost.adb

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

/**
 * Реализация заголовка сообщения стандартного ADB wire-протокола
 * (см. официальную документацию AOSP: system/core/adb/protocol.txt).
 * Это тот же протокол, что использует обычный adb с ПК — здесь он
 * просто реализован на стороне Android-хоста вместо десктопного бинарника.
 */
object AdbProtocol {

    const val A_SYNC = 0x434e5953
    const val A_CNXN = 0x4e584e43
    const val A_OPEN = 0x4e45504f
    const val A_OKAY = 0x59414b4f
    const val A_CLSE = 0x45534c43
    const val A_WRTE = 0x45545257
    const val A_AUTH = 0x48545541

    const val A_VERSION = 0x01000000

    const val AUTH_TOKEN = 1
    const val AUTH_SIGNATURE = 2
    const val AUTH_RSAPUBLICKEY = 3

    const val MAX_PAYLOAD = 1024 * 1024 // 1 MiB — запас, реальные устройства часто берут 256 KiB

    data class Message(
        val command: Int,
        val arg0: Int,
        val arg1: Int,
        val data: ByteArray = ByteArray(0),
    ) {
        fun encode(): ByteArray {
            val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            header.putInt(command)
            header.putInt(arg0)
            header.putInt(arg1)
            header.putInt(data.size)
            header.putInt(checksum(data))
            header.putInt(command.inv())
            return header.array() + data
        }

        companion object {
            fun checksum(data: ByteArray): Int {
                // Классическая ADB-сумма: сумма всех байт данных по модулю 2^32
                // (НЕ CRC32, несмотря на имя поля в протоколе — так в оригинале).
                var sum = 0L
                for (b in data) sum += (b.toInt() and 0xFF)
                return sum.toInt()
            }

            fun parseHeader(bytes: ByteArray): Message {
                require(bytes.size == 24) { "ADB header must be 24 bytes" }
                val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                val command = buf.int
                val arg0 = buf.int
                val arg1 = buf.int
                val dataLen = buf.int
                buf.int // data checksum, проверяется отдельно после чтения payload
                buf.int // magic (command xor-инверсия), тоже проверяется вызывающим кодом
                return Message(command, arg0, arg1, ByteArray(dataLen))
            }
        }
    }

    fun cmdString(cmd: Int): String = when (cmd) {
        A_SYNC -> "SYNC"; A_CNXN -> "CNXN"; A_OPEN -> "OPEN"
        A_OKAY -> "OKAY"; A_CLSE -> "CLSE"; A_WRTE -> "WRTE"; A_AUTH -> "AUTH"
        else -> "0x%08x".format(cmd)
    }

    /** Небольшой CRC32, используется только для внутренних самопроверок (не для протокола). */
    fun crc32(data: ByteArray): Long {
        val c = CRC32()
        c.update(data)
        return c.value
    }
}
