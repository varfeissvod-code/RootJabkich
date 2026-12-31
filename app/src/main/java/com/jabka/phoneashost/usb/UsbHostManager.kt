package com.jabka.phoneashost.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow

/** Режим, в котором находится подключённое устройство. */
enum class LinkMode { ADB, FASTBOOT, UNKNOWN }

/** Открытое и готовое к использованию USB-соединение с целевым устройством. */
data class UsbTarget(
    val device: UsbDevice,
    val connection: UsbDeviceConnection,
    val iface: UsbInterface,
    val epIn: UsbEndpoint,
    val epOut: UsbEndpoint,
    val mode: LinkMode,
)

private const val ACTION_USB_PERMISSION = "com.jabka.phoneashost.USB_PERMISSION"

// Класс/подкласс/протокол USB-интерфейса для adb и fastboot (см. AOSP usb-interface spec).
private const val IF_CLASS_VENDOR = UsbConstants.USB_CLASS_VENDOR_SPEC // 0xFF
private const val IF_SUBCLASS_ADB_FASTBOOT = 0x42
private const val IF_PROTOCOL_ADB = 0x01
private const val IF_PROTOCOL_FASTBOOT = 0x03

class UsbHostManager(private val context: Context) {

    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager

    /** Список подключённых устройств, у которых есть интерфейс adb или fastboot. */
    fun findCandidateDevices(): List<Pair<UsbDevice, LinkMode>> {
        val result = mutableListOf<Pair<UsbDevice, LinkMode>>()
        for (device in usbManager.deviceList.values) {
            val mode = modeOf(device)
            if (mode != LinkMode.UNKNOWN) {
                result.add(device to mode)
            }
        }
        return result
    }

    private fun modeOf(device: UsbDevice): LinkMode {
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            if (iface.interfaceClass == IF_CLASS_VENDOR && iface.interfaceSubclass == IF_SUBCLASS_ADB_FASTBOOT) {
                when (iface.interfaceProtocol) {
                    IF_PROTOCOL_ADB -> return LinkMode.ADB
                    IF_PROTOCOL_FASTBOOT -> return LinkMode.FASTBOOT
                }
            }
        }
        return LinkMode.UNKNOWN
    }

    fun hasPermission(device: UsbDevice): Boolean = usbManager.hasPermission(device)

    /**
     * Запрашивает у пользователя разрешение на доступ к устройству.
     * Результат приходит через [callbackFlow] — true/false, один раз.
     */
    fun requestPermission(device: UsbDevice) = callbackFlow<Boolean> {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (intent.action == ACTION_USB_PERMISSION) {
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    trySend(granted)
                    close()
                }
            }
        }
        val filter = IntentFilter(ACTION_USB_PERMISSION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter)
        }

        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            PendingIntent.FLAG_MUTABLE else 0
        val pi = PendingIntent.getBroadcast(context, 0, Intent(ACTION_USB_PERMISSION), flags)
        usbManager.requestPermission(device, pi)

        awaitClose { runCatching { context.unregisterReceiver(receiver) } }
    }

    /**
     * Открывает соединение с устройством: claim-ит нужный интерфейс и находит
     * bulk IN/OUT endpoint'ы. Возвращает null, если что-то не найдено.
     */
    fun openTarget(device: UsbDevice): UsbTarget? {
        val mode = modeOf(device)
        if (mode == LinkMode.UNKNOWN) return null

        var targetIface: UsbInterface? = null
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            val wantedProtocol = if (mode == LinkMode.ADB) IF_PROTOCOL_ADB else IF_PROTOCOL_FASTBOOT
            if (iface.interfaceClass == IF_CLASS_VENDOR &&
                iface.interfaceSubclass == IF_SUBCLASS_ADB_FASTBOOT &&
                iface.interfaceProtocol == wantedProtocol
            ) {
                targetIface = iface
                break
            }
        }
        val iface = targetIface ?: return null

        var epIn: UsbEndpoint? = null
        var epOut: UsbEndpoint? = null
        for (i in 0 until iface.endpointCount) {
            val ep = iface.getEndpoint(i)
            if (ep.type != UsbConstants.USB_ENDPOINT_XFER_BULK) continue
            if (ep.direction == UsbConstants.USB_DIR_IN) epIn = ep
            if (ep.direction == UsbConstants.USB_DIR_OUT) epOut = ep
        }
        if (epIn == null || epOut == null) return null

        val connection = usbManager.openDevice(device) ?: return null
        if (!connection.claimInterface(iface, true)) {
            connection.close()
            return null
        }

        return UsbTarget(device, connection, iface, epIn, epOut, mode)
    }

    fun close(target: UsbTarget) {
        runCatching {
            target.connection.releaseInterface(target.iface)
            target.connection.close()
        }
    }
}
