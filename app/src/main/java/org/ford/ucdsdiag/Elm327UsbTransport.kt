package org.ford.ucdsdiag

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import java.io.ByteArrayOutputStream

class Elm327UsbTransport(
    private val connection: UsbDeviceConnection,
    private val device: UsbDevice,
    private val ownsConnection: Boolean = false
) : Elm327Base() {
    private val claimedInterfaces = mutableListOf<UsbInterface>()
    private var epIn: UsbEndpoint? = null
    private var epOut: UsbEndpoint? = null

    override val adapterLabel: String
        get() = "ELM327 USB (${UsbAdapterDetector.classify(device)?.chipName ?: "USB"})"

    override fun open(): Boolean {
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            var foundIn: UsbEndpoint? = null
            var foundOut: UsbEndpoint? = null
            for (j in 0 until intf.endpointCount) {
                val ep = intf.getEndpoint(j)
                if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                    if (ep.direction == UsbConstants.USB_DIR_IN) foundIn = ep
                    if (ep.direction == UsbConstants.USB_DIR_OUT) foundOut = ep
                }
            }
            if (intf.interfaceClass == UsbConstants.USB_CLASS_COMM) {
                if (connection.claimInterface(intf, true)) {
                    claimedInterfaces.add(intf)
                }
            }
            if (foundIn != null && foundOut != null) {
                if (connection.claimInterface(intf, true)) {
                    claimedInterfaces.add(intf)
                    epIn = foundIn
                    epOut = foundOut
                    return true
                }
            }
        }
        return false
    }

    override fun initPhysicalLink(onLog: (String) -> Unit): Boolean {
        val baudCandidates = listOf(38400, 115200, 9600, 500000)
        for (baud in baudCandidates) {
            configureSerial(baud)
            Thread.sleep(90)
            val resp = sendCommand("ATI", timeoutMs = 700)
            if (resp.contains("ELM", ignoreCase = true) ||
                resp.contains("OBD", ignoreCase = true) ||
                resp.contains("STN", ignoreCase = true) ||
                resp.contains("OK", ignoreCase = true)
            ) {
                val id = resp.lines().firstOrNull { it.isNotBlank() }?.trim() ?: "ELM327"
                onLog("1. ELM327 USB найден ($id @ $baud бод)")
                return true
            }
        }
        onLog("ELM327 USB не ответил ни на одной скорости (38400/115200/9600/500000).")
        return false
    }

    private fun configureSerial(baudRate: Int) {
        when (device.vendorId) {
            0x0403 -> configureFtdi(baudRate)
            0x1A86 -> configureCh340(baudRate)
            0x10C4 -> configureCp210x(baudRate)
            else -> configureCdcOrPl2303(baudRate)
        }
    }

    private fun configureFtdi(baudRate: Int) {
        connection.controlTransfer(0x40, 0x00, 0x0000, 0, null, 0, 500)
        connection.controlTransfer(0x40, 0x02, 0x0000, 0, null, 0, 500)
        connection.controlTransfer(0x40, 0x01, 0x0303, 0, null, 0, 500)
        connection.controlTransfer(0x40, 0x04, 0x0008, 0, null, 0, 500)
        val divisor = when (baudRate) {
            9600 -> 0x4138
            38400 -> 0x004E
            115200 -> 0x001A
            500000 -> 0x0006
            else -> (3000000 / baudRate).coerceAtLeast(1)
        }
        connection.controlTransfer(0x40, 0x03, divisor, 0, null, 0, 500)
    }

    private fun configureCh340(baudRate: Int) {
        connection.controlTransfer(0x40, 0xA1, 0x0000, 0x0000, null, 0, 500)
        connection.controlTransfer(0x40, 0x9A, 0x2518, 0x00C3, null, 0, 500)
        val baudIdx = when (baudRate) {
            9600 -> 0xB282
            38400 -> 0x6483
            115200 -> 0xCC83
            500000 -> 0xF483
            else -> 0x6483
        }
        connection.controlTransfer(0x40, 0x9A, 0x1312, baudIdx, null, 0, 500)
        connection.controlTransfer(0x40, 0x9A, 0x0F2C, 0x0000, null, 0, 500)
        connection.controlTransfer(0x40, 0xA4, 0x009F, 0x0000, null, 0, 500)
    }

    private fun configureCp210x(baudRate: Int) {
        connection.controlTransfer(0x41, 0x00, 0x0001, 0, null, 0, 500)
        val leBaud = byteArrayOf(
            (baudRate and 0xFF).toByte(),
            ((baudRate ushr 8) and 0xFF).toByte(),
            ((baudRate ushr 16) and 0xFF).toByte(),
            ((baudRate ushr 24) and 0xFF).toByte()
        )
        connection.controlTransfer(0x41, 0x1E, 0, 0, leBaud, leBaud.size, 500)
        connection.controlTransfer(0x41, 0x03, 0x0800, 0, null, 0, 500)
        connection.controlTransfer(0x41, 0x07, 0x0303, 0, null, 0, 500)
    }

    private fun configureCdcOrPl2303(baudRate: Int) {
        val lineCoding = byteArrayOf(
            (baudRate and 0xFF).toByte(),
            ((baudRate ushr 8) and 0xFF).toByte(),
            ((baudRate ushr 16) and 0xFF).toByte(),
            ((baudRate ushr 24) and 0xFF).toByte(),
            0x00,
            0x00,
            0x08
        )
        connection.controlTransfer(0x21, 0x20, 0, 0, lineCoding, lineCoding.size, 500)
        connection.controlTransfer(0x21, 0x22, 0x0003, 0, null, 0, 500)
    }

    private fun readRawChunk(timeoutMs: Int): ByteArray {
        val inEp = epIn ?: return ByteArray(0)
        val pktSize = inEp.maxPacketSize.coerceIn(64, 512)
        val buf = ByteArray(pktSize)
        val len = connection.bulkTransfer(inEp, buf, buf.size, timeoutMs)
        if (len <= 0) return ByteArray(0)

        if (device.vendorId == 0x0403) {
            val out = ByteArrayOutputStream()
            var pos = 0
            while (pos < len) {
                val end = minOf(pos + 64, len)
                if (end - pos > 2) {
                    out.write(buf, pos + 2, end - pos - 2)
                }
                pos += 64
            }
            return out.toByteArray()
        }
        return buf.copyOf(len)
    }

    private fun flushInput() {
        var guard = 0
        while (guard < 12) {
            if (readRawChunk(25).isEmpty()) break
            guard++
        }
    }

    override fun sendCommand(command: String, timeoutMs: Int): String {
        val outEp = epOut ?: return ""
        flushInput()
        val tx = (command.trim() + "\r").toByteArray(Charsets.US_ASCII)
        if (connection.bulkTransfer(outEp, tx, tx.size, 500) < 0) return ""

        val sb = StringBuilder()
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val chunk = readRawChunk(120)
            if (chunk.isNotEmpty()) {
                sb.append(String(chunk, Charsets.ISO_8859_1))
                if (sb.indexOf(">") >= 0) break
            }
        }
        return sb.toString()
            .replace("\r", "\n")
            .replace(">", "")
            .trim()
    }

    override fun close() {
        for (intf in claimedInterfaces) {
            try {
                connection.releaseInterface(intf)
            } catch (_: Exception) {
            }
        }
        claimedInterfaces.clear()
        if (ownsConnection) {
            try {
                connection.close()
            } catch (_: Exception) {
            }
        }
    }
}
