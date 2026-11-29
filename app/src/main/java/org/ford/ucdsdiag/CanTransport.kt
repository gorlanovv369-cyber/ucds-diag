package org.ford.ucdsdiag

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice

enum class DetectedAdapterKind(val title: String) {
    UCDS("UCDS"),
    ELM327_USB("ELM327 USB")
}

data class DetectedUsbAdapter(
    val device: UsbDevice,
    val kind: DetectedAdapterKind,
    val chipName: String
)

data class SelectedBluetoothAdapter(
    val name: String,
    val address: String
)

interface Elm327Link {
    val adapterName: String
    fun open(): Boolean
    fun setupPhysical(onLog: (String) -> Unit): Boolean
    fun sendCommand(command: String, timeoutMs: Int = 1800): String
    fun close()
}

object UsbAdapterDetector {
    const val UCDS_VID = 0x0483
    const val UCDS_PID = 0x1234

    fun classify(device: UsbDevice): DetectedUsbAdapter? {
        if (device.vendorId == UCDS_VID && device.productId == UCDS_PID) {
            return DetectedUsbAdapter(device, DetectedAdapterKind.UCDS, "STM32 / UCDS")
        }
        val chip = when (device.vendorId) {
            0x0403 -> "FTDI (FT232)"
            0x1A86 -> "CH340 / CH341"
            0x10C4 -> "Silicon Labs CP210x"
            0x067B -> "Prolific PL2303"
            else -> {
                var isCdc = device.deviceClass == UsbConstants.USB_CLASS_COMM
                for (i in 0 until device.interfaceCount) {
                    val cls = device.getInterface(i).interfaceClass
                    if (cls == UsbConstants.USB_CLASS_COMM || cls == UsbConstants.USB_CLASS_CDC_DATA) {
                        isCdc = true
                        break
                    }
                }
                if (isCdc) "USB CDC-ACM" else null
            }
        } ?: return null

        return DetectedUsbAdapter(device, DetectedAdapterKind.ELM327_USB, chip)
    }

    fun findBestAdapter(devices: Collection<UsbDevice>): DetectedUsbAdapter? {
        val detected = devices.mapNotNull { classify(it) }
        return detected.firstOrNull { it.kind == DetectedAdapterKind.UCDS }
            ?: detected.firstOrNull { it.kind == DetectedAdapterKind.ELM327_USB }
    }
}
