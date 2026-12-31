package com.jabka.phoneashost.fastboot

import com.jabka.phoneashost.usb.UsbTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class FastbootException(message: String) : Exception(message)

/**
 * Клиент fastboot-протокола: getvar, flash, boot, flashing unlock/lock,
 * reboot. Протокол официально документирован в AOSP и это то же самое,
 * что делает fastboot.exe/fastboot-бинарник с ПК — здесь он просто
 * реализован для USB-хоста на телефоне.
 *
 * Ограничение текущей реализации: образ для flash/boot целиком читается
 * в память, так что годится для boot/recovery/vbmeta/dtbo и т.п.
 * (обычно десятки МБ), но не рассчитан на образы в несколько ГБ (system.img).
 */
class FastbootConnection(target: UsbTarget) {

    private val io = FastbootIo(target)

    /** Отправляет команду, печатает все INFO-сообщения через [onInfo], возвращает данные из OKAY. */
    suspend fun command(cmd: String, timeoutMs: Int = 10_000, onInfo: (String) -> Unit = {}): String =
        withContext(Dispatchers.IO) {
            io.writeCommand(cmd, timeoutMs)
            readUntilFinal(timeoutMs, onInfo)
        }

    private fun readUntilFinal(timeoutMs: Int, onInfo: (String) -> Unit): String {
        while (true) {
            val pkt = io.readPacket(timeoutMs)
            when {
                pkt.startsWith("INFO") -> onInfo(pkt.substring(4))
                pkt.startsWith("TEXT") -> onInfo(pkt.substring(4))
                pkt.startsWith("OKAY") -> return pkt.substring(4)
                pkt.startsWith("FAIL") -> throw FastbootException(pkt.substring(4).ifBlank { "fastboot сообщил об ошибке без пояснения" })
                pkt.startsWith("DATA") -> return pkt // обрабатывается вызывающей стороной (download)
                else -> throw FastbootException("Неизвестный ответ fastboot: $pkt")
            }
        }
    }

    suspend fun getVar(name: String): String = command("getvar:$name")

    suspend fun reboot() { command("reboot") }
    suspend fun rebootBootloader() { command("reboot-bootloader") }
    suspend fun rebootFastbootd() { command("reboot-fastboot") }

    /** Снятие блокировки загрузчика — обычно требует подтверждения на экране устройства и сотрёт данные. */
    suspend fun flashingUnlock(onInfo: (String) -> Unit = {}): String =
        command("flashing unlock", timeoutMs = 60_000, onInfo = onInfo)

    suspend fun flashingLock(onInfo: (String) -> Unit = {}): String =
        command("flashing lock", timeoutMs = 60_000, onInfo = onInfo)

    /** Закачивает образ на устройство (команда "download:") — подготовительный шаг перед flash/boot. */
    suspend fun download(data: ByteArray, onProgress: (sent: Long, total: Long) -> Unit = { _, _ -> }) =
        withContext(Dispatchers.IO) {
            val sizeHex = "%08x".format(data.size)
            io.writeCommand("download:$sizeHex")
            val ack = io.readPacket(10_000)
            if (!ack.startsWith("DATA")) {
                if (ack.startsWith("FAIL")) throw FastbootException(ack.substring(4))
                throw FastbootException("Устройство не подтвердило download: $ack")
            }

            var offset = 0
            val chunkSize = 1 shl 16
            while (offset < data.size) {
                val end = minOf(offset + chunkSize, data.size)
                io.writeRaw(data.copyOfRange(offset, end))
                offset = end
                onProgress(offset.toLong(), data.size.toLong())
            }

            readUntilFinal(30_000) {}
        }

    suspend fun flashFile(partition: String, file: File, onInfo: (String) -> Unit = {}, onProgress: (Long, Long) -> Unit = { _, _ -> }) {
        val bytes = withContext(Dispatchers.IO) { file.readBytes() }
        download(bytes, onProgress)
        command("flash:$partition", timeoutMs = 120_000, onInfo = onInfo)
    }

    /** Временная загрузка образа (без записи в раздел) — типичный способ протестировать патченный boot.img. */
    suspend fun bootFile(file: File, onInfo: (String) -> Unit = {}, onProgress: (Long, Long) -> Unit = { _, _ -> }) {
        val bytes = withContext(Dispatchers.IO) { file.readBytes() }
        download(bytes, onProgress)
        command("boot", timeoutMs = 60_000, onInfo = onInfo)
    }

    suspend fun erase(partition: String, onInfo: (String) -> Unit = {}) {
        command("erase:$partition", timeoutMs = 30_000, onInfo = onInfo)
    }
}
