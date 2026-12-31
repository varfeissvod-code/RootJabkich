package com.jabka.phoneashost.adb

import com.jabka.phoneashost.usb.UsbTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.ConcurrentHashMap

sealed class StreamEvent {
    data class Data(val bytes: ByteArray) : StreamEvent()
    object Closed : StreamEvent()
}

/** Один логический канал ADB (аналог одного "adb shell"/"adb sync" соединения). */
class AdbStream internal constructor(
    private val conn: AdbConnection,
    val localId: Int,
    var remoteId: Int,
) {
    internal val inbox = Channel<StreamEvent>(capacity = Channel.UNLIMITED)
    @Volatile internal var closed = false

    suspend fun read(): ByteArray? {
        return when (val ev = inbox.receive()) {
            is StreamEvent.Data -> ev.bytes
            StreamEvent.Closed -> null
        }
    }

    /** Читает и склеивает все данные до закрытия потока (например, вывод shell-команды). */
    suspend fun readAll(): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        while (true) {
            val chunk = read() ?: break
            out.write(chunk)
        }
        return out.toByteArray()
    }

    fun write(data: ByteArray) {
        conn.sendWrite(this, data)
    }

    fun close() {
        if (closed) return
        closed = true
        conn.sendClose(this)
    }
}

class AdbConnection(private val target: UsbTarget, private val keyPair: AdbKeyPair) {

    private val io = AdbIo(target)
    private val nextLocalId = AtomicInteger(1)
    private val streams = ConcurrentHashMap<Int, AdbStream>()
    private var readerJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO + Job())

    var deviceBanner: String = ""
        private set

    /**
     * Выполняет CNXN/AUTH рукопожатие. [onWaitingForDeviceApproval] вызывается,
     * когда устройству нужно, чтобы пользователь нажал "Разрешить" на экране
     * (при первом подключении этого хоста) — полезно показать это в UI.
     */
    suspend fun connect(onWaitingForDeviceApproval: () -> Unit = {}) {
        io.writeMessage(
            AdbProtocol.Message(
                AdbProtocol.A_CNXN,
                AdbProtocol.A_VERSION,
                AdbProtocol.MAX_PAYLOAD,
                "host::phoneashost\u0000".toByteArray(Charsets.US_ASCII),
            )
        )

        var triedSignature = false
        var sentPublicKey = false

        while (true) {
            val timeout = if (sentPublicKey) 60_000 else 5_000 // ждём дольше, если ждём тап пользователя
            val msg = io.readMessage(headerTimeoutMs = timeout)

            when (msg.command) {
                AdbProtocol.A_CNXN -> {
                    deviceBanner = String(msg.data, Charsets.US_ASCII)
                    startReaderLoop()
                    return
                }

                AdbProtocol.A_AUTH -> {
                    if (msg.arg0 != AdbProtocol.AUTH_TOKEN) {
                        throw AdbIoException("Неожиданный тип AUTH-сообщения: ${msg.arg0}")
                    }
                    if (!triedSignature) {
                        triedSignature = true
                        val sig = keyPair.signToken(msg.data)
                        io.writeMessage(AdbProtocol.Message(AdbProtocol.A_AUTH, AdbProtocol.AUTH_SIGNATURE, 0, sig))
                    } else {
                        sentPublicKey = true
                        onWaitingForDeviceApproval()
                        io.writeMessage(
                            AdbProtocol.Message(
                                AdbProtocol.A_AUTH,
                                AdbProtocol.AUTH_RSAPUBLICKEY,
                                0,
                                keyPair.publicKeyAdbPayload(),
                            )
                        )
                    }
                }

                else -> throw AdbIoException("Неожиданная команда во время рукопожатия: ${AdbProtocol.cmdString(msg.command)}")
            }
        }
    }

    /** Открывает новый логический поток (shell:, sync:, exec: и т.д.). */
    suspend fun open(service: String, openTimeoutMs: Long = 10_000): AdbStream {
        val localId = nextLocalId.getAndIncrement()
        val stream = AdbStream(this, localId, remoteId = 0)
        streams[localId] = stream

        io.writeMessage(
            AdbProtocol.Message(
                AdbProtocol.A_OPEN,
                localId,
                0,
                (service + "\u0000").toByteArray(Charsets.US_ASCII),
            )
        )

        // Ждём подтверждения открытия (remoteId приходит в первом OKAY для этого localId).
        withTimeout(openTimeoutMs) {
            while (stream.remoteId == 0 && !stream.closed) {
                kotlinx.coroutines.delay(10)
            }
        }
        if (stream.closed) throw AdbIoException("Устройство отклонило open(\"$service\")")
        return stream
    }

    internal fun sendWrite(stream: AdbStream, data: ByteArray) {
        io.writeMessage(AdbProtocol.Message(AdbProtocol.A_WRTE, stream.localId, stream.remoteId, data))
    }

    internal fun sendClose(stream: AdbStream) {
        runCatching {
            io.writeMessage(AdbProtocol.Message(AdbProtocol.A_CLSE, stream.localId, stream.remoteId, ByteArray(0)))
        }
        streams.remove(stream.localId)
    }

    private fun startReaderLoop() {
        readerJob = scope.launch {
            while (true) {
                val msg = try {
                    // timeout=0 для UsbDeviceConnection.bulkTransfer означает "ждать без ограничения времени"
                    io.readMessage(headerTimeoutMs = 0)
                } catch (e: Exception) {
                    // Соединение разорвано (кабель вынут и т.п.) — закрываем все потоки.
                    streams.values.forEach { it.inbox.trySend(StreamEvent.Closed) }
                    streams.clear()
                    break
                }

                when (msg.command) {
                    AdbProtocol.A_OKAY -> {
                        // arg0 = remote id устройства, arg1 = наш local id, которому это OKAY адресовано
                        streams[msg.arg1]?.let { s ->
                            if (s.remoteId == 0) s.remoteId = msg.arg0
                        }
                    }
                    AdbProtocol.A_WRTE -> {
                        val local = msg.arg1
                        streams[local]?.let { s ->
                            s.inbox.trySend(StreamEvent.Data(msg.data))
                            // Подтверждаем получение, чтобы устройство могло прислать следующий кусок.
                            io.writeMessage(AdbProtocol.Message(AdbProtocol.A_OKAY, s.localId, s.remoteId, ByteArray(0)))
                        }
                    }
                    AdbProtocol.A_CLSE -> {
                        val local = msg.arg1
                        streams.remove(local)?.let { s ->
                            s.closed = true
                            s.inbox.trySend(StreamEvent.Closed)
                        }
                    }
                    else -> { /* игнорируем прочее (повторные CNXN и т.п.) */ }
                }
            }
        }
    }

    fun disconnect() {
        readerJob?.cancel()
        streams.values.forEach { it.inbox.trySend(StreamEvent.Closed) }
        streams.clear()
    }
}
