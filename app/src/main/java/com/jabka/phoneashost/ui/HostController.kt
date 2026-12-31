package com.jabka.phoneashost.ui

import android.content.Context
import android.hardware.usb.UsbDevice
import android.net.Uri
import com.jabka.phoneashost.adb.AdbCommands
import com.jabka.phoneashost.adb.AdbConnection
import com.jabka.phoneashost.adb.AdbKeyPair
import com.jabka.phoneashost.fastboot.FastbootConnection
import com.jabka.phoneashost.usb.LinkMode
import com.jabka.phoneashost.usb.UsbHostManager
import com.jabka.phoneashost.usb.UsbTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

enum class ConnState { DISCONNECTED, CONNECTING, WAITING_FOR_APPROVAL, READY, ERROR }

data class LogLine(val text: String, val isError: Boolean = false)

data class DeviceInfo(
    val model: String = "",
    val codename: String = "",
    val androidVersion: String = "",
    val buildId: String = "",
    val securityPatch: String = "",
)

data class ControllerState(
    val conn: ConnState = ConnState.DISCONNECTED,
    val mode: LinkMode = LinkMode.UNKNOWN,
    val deviceLabel: String = "Устройство не подключено",
    val deviceInfo: DeviceInfo = DeviceInfo(),
    val log: List<LogLine> = emptyList(),
    val progress: Float? = null, // null = нет активной операции, 0..1 = доля выполнения
    val progressLabel: String = "",
)

class HostController(private val appContext: Context) {

    private val usbHostManager = UsbHostManager(appContext)
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private val _state = MutableStateFlow(ControllerState())
    val state: StateFlow<ControllerState> = _state.asStateFlow()

    var adb: AdbCommands? = null
        private set
    private var adbConnection: AdbConnection? = null
    var fastboot: FastbootConnection? = null
        private set
    private var usbTarget: UsbTarget? = null

    /** Публичный лог — сценарии и терминал пишут сюда статусы и вывод команд. */
    fun log(text: String, isError: Boolean = false) {
        _state.value = _state.value.copy(log = _state.value.log + LogLine(text, isError))
    }

    fun progress(value: Float?, label: String = "") {
        _state.value = _state.value.copy(progress = value, progressLabel = label)
    }

    /** Вызывать из onCreate/onNewIntent: ищем подходящее устройство и подключаемся. */
    fun scanAndConnect() {
        val candidates = usbHostManager.findCandidateDevices()
        if (candidates.isEmpty()) {
            log("Устройств в режиме adb/fastboot не найдено. Подключите кабель и включите отладку по USB либо режим bootloader.")
            return
        }
        connectTo(candidates.first().first)
    }

    fun connectTo(device: UsbDevice) {
        scope.launch {
            _state.value = _state.value.copy(conn = ConnState.CONNECTING)
            log("Найдено устройство: ${device.deviceName} (VID=${device.vendorId}, PID=${device.productId})")

            if (!usbHostManager.hasPermission(device)) {
                log("Запрашиваю разрешение на доступ к USB-устройству…")
                val granted = usbHostManager.requestPermission(device).first()
                if (!granted) {
                    log("Пользователь отклонил доступ к устройству", isError = true)
                    _state.value = _state.value.copy(conn = ConnState.ERROR)
                    return@launch
                }
            }

            val target = usbHostManager.openTarget(device)
            if (target == null) {
                log("Не удалось открыть USB-интерфейс устройства", isError = true)
                _state.value = _state.value.copy(conn = ConnState.ERROR)
                return@launch
            }
            usbTarget = target

            when (target.mode) {
                LinkMode.ADB -> connectAdb(target)
                LinkMode.FASTBOOT -> connectFastboot(target)
                LinkMode.UNKNOWN -> {
                    log("Устройство не в режиме adb и не в режиме fastboot", isError = true)
                    _state.value = _state.value.copy(conn = ConnState.ERROR)
                }
            }
        }
    }

    private suspend fun connectAdb(target: UsbTarget) {
        try {
            val keyFile = File(appContext.filesDir, "adbkey.pk8")
            val keyPair = AdbKeyPair.loadOrGenerate(keyFile)
            val connection = AdbConnection(target, keyPair)
            adbConnection = connection

            connection.connect(onWaitingForDeviceApproval = {
                _state.value = _state.value.copy(conn = ConnState.WAITING_FOR_APPROVAL)
                log("На экране второго устройства появится запрос «Разрешить отладку по USB» — подтвердите его.")
            })

            adb = AdbCommands(connection)
            val model = runCatching { adb?.shell("getprop ro.product.model")?.trim() }.getOrNull().orEmpty()
            val codename = runCatching { adb?.shell("getprop ro.product.device")?.trim() }.getOrNull().orEmpty()
            val androidVer = runCatching { adb?.shell("getprop ro.build.version.release")?.trim() }.getOrNull().orEmpty()
            val buildId = runCatching { adb?.shell("getprop ro.build.display.id")?.trim() }.getOrNull().orEmpty()
            val secPatch = runCatching { adb?.shell("getprop ro.build.version.security_patch")?.trim() }.getOrNull().orEmpty()

            log("ADB подключён. ${connection.deviceBanner}")
            _state.value = _state.value.copy(
                conn = ConnState.READY,
                mode = LinkMode.ADB,
                deviceLabel = if (model.isNotBlank()) "ADB: $model" else "ADB: устройство подключено",
                deviceInfo = DeviceInfo(model, codename, androidVer, buildId, secPatch),
            )
        } catch (e: Exception) {
            log("Ошибка подключения ADB: ${e.message}", isError = true)
            _state.value = _state.value.copy(conn = ConnState.ERROR)
        }
    }

    private suspend fun connectFastboot(target: UsbTarget) {
        try {
            val connection = FastbootConnection(target)
            fastboot = connection
            val product = runCatching { connection.getVar("product") }.getOrDefault("?")
            log("Fastboot подключён. product=$product")
            _state.value = _state.value.copy(
                conn = ConnState.READY,
                mode = LinkMode.FASTBOOT,
                deviceLabel = "Fastboot: $product",
            )
        } catch (e: Exception) {
            log("Ошибка подключения fastboot: ${e.message}", isError = true)
            _state.value = _state.value.copy(conn = ConnState.ERROR)
        }
    }

    /** Создаёт новый RootInstaller, привязанный к текущему ADB-соединению (null, если adb не подключён). */
    fun rootInstaller(): com.jabka.phoneashost.root.RootInstaller? {
        val a = adb ?: return null
        return com.jabka.phoneashost.root.RootInstaller(a) { info -> log("  $info") }
    }

    fun runTask(label: String, block: suspend () -> Unit) {
        scope.launch {
            progress(0f, label)
            log("➤ $label")
            try {
                block()
                log("✔ Готово: $label")
            } catch (e: Exception) {
                log("✘ Ошибка ($label): ${e.message}", isError = true)
            } finally {
                progress(null)
            }
        }
    }

    fun disconnect() {
        adbConnection?.disconnect()
        usbTarget?.let { usbHostManager.close(it) }
        adbConnection = null
        adb = null
        fastboot = null
        usbTarget = null
        _state.value = ControllerState(log = _state.value.log + LogLine("Соединение закрыто"))
    }

    fun cacheDir(): File = appContext.cacheDir

    /** Копирует файл, выбранный через SAF (Uri), во внутреннее хранилище приложения,
     *  чтобы с ним можно было работать как с обычным java.io.File. */
    fun copyUriToCache(uri: Uri, suggestedName: String): File {
        val out = File(appContext.cacheDir, suggestedName)
        appContext.contentResolver.openInputStream(uri)?.use { input ->
            out.outputStream().use { output -> input.copyTo(output) }
        }
        return out
    }
}
