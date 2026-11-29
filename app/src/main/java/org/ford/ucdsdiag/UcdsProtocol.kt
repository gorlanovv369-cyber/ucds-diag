package org.ford.ucdsdiag

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import java.io.ByteArrayOutputStream

enum class CanBusType {
    HS_CAN,
    MS_CAN
}

data class CanModuleTarget(
    val txId: Int,
    val rxId: Int,
    val name: String,
    val bus: CanBusType,
    val sessionRequestHex: String,
    val preRequestHex: String? = null
)

data class ModuleDtcReport(
    val moduleIdHex: String,
    val moduleName: String,
    val bus: CanBusType,
    val dtcCodes: List<String>,
    val rawFrames: List<String>,
    val statusNote: String
)

class UcdsProtocol(
    private val connection: UsbDeviceConnection,
    private val device: UsbDevice
) {
    private var usbInterface: UsbInterface? = null
    private var epOutCan: UsbEndpoint? = null   // 0x01
    private var epInCan: UsbEndpoint? = null    // 0x81
    private var epOutCtrl: UsbEndpoint? = null  // 0x02
    private var epInCtrl: UsbEndpoint? = null   // 0x82

    companion object {
        val DEFAULT_FORD_MODULES = listOf(
            CanModuleTarget(
                txId = 0x7E0,
                rxId = 0x7E8,
                name = "PCM (Двигатель)",
                bus = CanBusType.HS_CAN,
                sessionRequestHex = "05a9915cf8f76039e6d11cc392",
                preRequestHex = "0529d6cf2ee83a435dde3c90c1"
            ),
            CanModuleTarget(
                txId = 0x7E1,
                rxId = 0x7E9,
                name = "TCM (АКПП)",
                bus = CanBusType.HS_CAN,
                sessionRequestHex = "05e9db18b5d38ffb041d20b2f9"
            ),
            CanModuleTarget(
                txId = 0x760,
                rxId = 0x768,
                name = "ABS (Тормозная система)",
                bus = CanBusType.HS_CAN,
                sessionRequestHex = "0589486ae803e758ff629352b4"
            ),
            CanModuleTarget(
                txId = 0x720,
                rxId = 0x728,
                name = "IPC (Приборная панель)",
                bus = CanBusType.HS_CAN,
                sessionRequestHex = "050936a42425174e17a8756584"
            ),
            CanModuleTarget(
                txId = 0x726,
                rxId = 0x72E,
                name = "BCM / GEM (Кузовной модуль)",
                bus = CanBusType.MS_CAN,
                sessionRequestHex = "058a354dc48f46a4175cc15a0e"
            ),
            CanModuleTarget(
                txId = 0x727,
                rxId = 0x72F,
                name = "ACM (Аудиомодуль)",
                bus = CanBusType.MS_CAN,
                sessionRequestHex = "058a28cbcbf11d045d3a51986a"
            ),
            CanModuleTarget(
                txId = 0x737,
                rxId = 0x73F,
                name = "RCM / SRS (Подушки безопасности)",
                bus = CanBusType.MS_CAN,
                sessionRequestHex = "05eab3aae3070954c76254b7ce"
            ),
            CanModuleTarget(
                txId = 0x740,
                rxId = 0x748,
                name = "PDM (Дверь пассажира)",
                bus = CanBusType.MS_CAN,
                sessionRequestHex = "052a734d968498c0ebaaf88813"
            ),
            CanModuleTarget(
                txId = 0x741,
                rxId = 0x749,
                name = "DDM (Дверь водителя)",
                bus = CanBusType.MS_CAN,
                sessionRequestHex = "05ca2662732fc456f970fbb020"
            ),
            CanModuleTarget(
                txId = 0x742,
                rxId = 0x74A,
                name = "HVAC (Климат-контроль)",
                bus = CanBusType.MS_CAN,
                sessionRequestHex = "05aaab0d45974e7c9db35bb187"
            )
        )
    }

    fun open(): Boolean {
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            for (j in 0 until intf.endpointCount) {
                val ep = intf.getEndpoint(j)
                when (ep.address) {
                    0x01 -> epOutCan = ep
                    0x81 -> epInCan = ep
                    0x02 -> epOutCtrl = ep
                    0x82 -> epInCtrl = ep
                }
            }
            if (epOutCtrl != null && epInCtrl != null) {
                usbInterface = intf
                return connection.claimInterface(intf, true)
            }
        }
        return false
    }

    fun flushBuffers() {
        val buf = ByteArray(64)
        epInCtrl?.let { ep -> while (connection.bulkTransfer(ep, buf, buf.size, 30) > 0) {} }
        epInCan?.let { ep ->
            var n = 0
            while (n < 15 && connection.bulkTransfer(ep, buf, buf.size, 20) > 0) {
                n++
            }
        }
    }

    fun sendControlCommand(
        payload: ByteArray,
        autoChecksum: Boolean = true,
        timeoutMs: Int = 1000
    ): ByteArray? {
        val outEp = epOutCtrl ?: return null
        val inEp = epInCtrl ?: return null

        val full = ByteArray(264)
        payload.copyInto(full, 0, 0, minOf(payload.size, 264))

        if (autoChecksum) {
            var sum = 0
            for (i in 0 until 263) {
                sum = (sum + (full[i].toInt() and 0xFF)) and 0xFF
            }
            full[263] = sum.toByte()
        }

        val chunkSizes = intArrayOf(59, 59, 59, 59, 28)
        var offset = 0
        for (i in chunkSizes.indices) {
            val size = chunkSizes[i]
            val packet = ByteArray(size + 2)
            packet[0] = (i + 1).toByte()
            packet[1] = size.toByte()
            full.copyInto(packet, 2, offset, offset + size)
            offset += size

            if (connection.bulkTransfer(outEp, packet, packet.size, timeoutMs) < 0) {
                return null
            }
        }

        val rxBuf = ByteArray(64)
        val received = connection.bulkTransfer(inEp, rxBuf, rxBuf.size, timeoutMs)
        return if (received > 0) rxBuf.copyOf(received) else null
    }

    fun initAndEnterCanMode(onLog: (String) -> Unit): Boolean {
        flushBuffers()

        val r1 = sendControlCommand(byteArrayOf(0x05, 0x0E))
        onLog("1. Ping (05 0E) -> ${r1?.toHex() ?: "ERR"}")

        val r2 = sendControlCommand(byteArrayOf(0x05, 0x09))
        onLog("2. Version (05 09) -> ${r2?.toHex() ?: "ERR"}")

        val r3 = sendControlCommand(byteArrayOf(0x05, 0x15))
        onLog("3. Serial (05 15) -> ${r3?.toHex() ?: "ERR"}")

        val activationHex =
            "050800050000176585f9c5a876850cb149a9a70468543db3569983baa2656e2f1d6869dafdde01060d309d7fef82222b33b78fa9b2820cdf6f71df" +
            "66042e533e384f783f6f6b4a1bec63b40429fd6a30b95198df7c9fdb990d8f17bbc1f0fba4987a6cf9ee2a06ece4338273b2a8b9cb76526ad51d4c" +
            "2211806ce242dc965f15285eef4609b08c155870831f812aa8dc254b3454d39899cbbfb40294bb003a1cf62434f32c0c7c8150233a6beb189518a7" +
            "7ea7b2c00b40a26349386129fe0a1536aaeb67acbcb47478862ad1b002a10303e4f9e0e99e5abfa93e4c6b545c14313e835097bfb659841f07dcdd" +
            "ed68b2f95e29e65f37c06ca575db0a8accd05e7688f21d128261785e"

        val r4 = sendControlCommand(activationHex.hexToBytes(), autoChecksum = false)
        onLog("4. Activation -> ${r4?.toHex() ?: "ERR"} (ожидаем 20)")
        if (r4 == null || r4.firstOrNull() != 0x20.toByte()) return false

        val canInitSeq = listOf(
            "05195555010100000000000000",
            "050b00000807ff000000000000",
            "050c00008807ff000000000000",
            "05130000000001000400000000",
            "05130000000500030300000000"
        )
        for (cmd in canInitSeq) {
            sendCanRaw(cmd.hexToBytes())
            Thread.sleep(50)
        }
        onLog("5. CAN-режим активирован")
        return true
    }

    fun setFilter(bus: CanBusType, rxId: Int) {
        val hi = ((rxId ushr 8) and 0xFF).toByte()
        val lo = (rxId and 0xFF).toByte()
        when (bus) {
            CanBusType.HS_CAN -> {
                sendCanRaw(byteArrayOf(0x05, 0x0B, hi, lo, 0x08, 0x07, 0xFF.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00, 0x00))
                sendCanRaw("050c00008807ff000000000000".hexToBytes())
            }
            CanBusType.MS_CAN -> {
                sendCanRaw("050b00000807ff000000000000".hexToBytes())
                sendCanRaw(byteArrayOf(0x05, 0x0C, hi, lo, 0x88.toByte(), 0x07, 0xFF.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00, 0x00))
            }
        }
    }

    fun scanModules(
        targets: List<CanModuleTarget> = DEFAULT_FORD_MODULES,
        onLog: (String) -> Unit
    ): List<ModuleDtcReport> {
        val reports = mutableListOf<ModuleDtcReport>()
        onLog("--- Сканирование модулей (${targets.size}) ---")

        for (target in targets) {
            val txHex = "0x${target.txId.toString(16).uppercase()}"
            val rxHex = "0x${target.rxId.toString(16).uppercase()}"
            onLog("Модуль $txHex -> RX $rxHex (${target.name}, ${target.bus})...")

            setFilter(target.bus, target.rxId)
            Thread.sleep(60)

            target.preRequestHex?.let { preHex ->
                sendCanRaw(preHex.hexToBytes())
                Thread.sleep(120)
                waitForCanData(timeoutMs = 200)
            }

            sendCanRaw(target.sessionRequestHex.hexToBytes())
            val report = collectModuleResponse(target, timeoutMs = 1000, onLog = onLog)
            reports.add(report)
        }

        return reports
    }

    private fun collectModuleResponse(
        target: CanModuleTarget,
        timeoutMs: Int,
        onLog: (String) -> Unit
    ): ModuleDtcReport {
        val idHex = "0x${target.txId.toString(16).uppercase()}"
        val rawFrames = mutableListOf<String>()
        val first = waitForCanData(timeoutMs = timeoutMs)
        if (first == null) {
            onLog("  -> нет ответа от $idHex")
            return ModuleDtcReport(idHex, target.name, target.bus, emptyList(), rawFrames, "Нет ответа")
        }

        rawFrames.add(first.toHex())
        onLog("  RX #1: ${first.toHex()}")

        if (first.size < 13) {
            return ModuleDtcReport(idHex, target.name, target.bus, emptyList(), rawFrames, "Короткий кадр")
        }

        val canPayload = ByteArrayOutputStream()
        val pci = first[5].toInt() and 0xFF

        if ((pci and 0xF0) == 0x10) {
            val totalLen = ((pci and 0x0F) shl 8) or (first[6].toInt() and 0xFF)
            for (i in 7 until 13) {
                canPayload.write(first[i].toInt() and 0xFF)
            }

            if (target.txId == 0x741) {
                sendCanRaw("056a00a7e017e299537ac15bb0".hexToBytes())
                val deadline = System.currentTimeMillis() + 1000
                while (canPayload.size() < totalLen && System.currentTimeMillis() < deadline) {
                    val cf = waitForCanData(timeoutMs = 300) ?: break
                    rawFrames.add(cf.toHex())
                    onLog("  RX CF: ${cf.toHex()}")
                    if (cf.size >= 13) {
                        for (i in 6 until 13) {
                            if (canPayload.size() < totalLen) {
                                canPayload.write(cf[i].toInt() and 0xFF)
                            }
                        }
                    }
                }
            }
        } else {
            val sfLen = pci and 0x0F
            for (i in 6 until minOf(13, 6 + sfLen)) {
                canPayload.write(first[i].toInt() and 0xFF)
            }
        }

        val payloadBytes = canPayload.toByteArray()
        val dtcs = parseService18Dtc(payloadBytes)
        val note = when {
            dtcs.isNotEmpty() -> "Найдено DTC: ${dtcs.size}"
            payloadBytes.size >= 2 && payloadBytes[0] == 0x58.toByte() && payloadBytes[1] == 0x00.toByte() -> "Ошибок DTC нет"
            else -> "Ответ получен (${payloadBytes.toHex()})"
        }
        return ModuleDtcReport(idHex, target.name, target.bus, dtcs, rawFrames, note)
    }

    fun parseService18Dtc(payload: ByteArray): List<String> {
        if (payload.size < 2 || payload[0] != 0x58.toByte()) return emptyList()
        val count = payload[1].toInt() and 0xFF
        val codes = mutableListOf<String>()
        var idx = 2
        var parsed = 0
        while (idx + 1 < payload.size && parsed < count) {
            val b1 = payload[idx].toInt() and 0xFF
            val b2 = payload[idx + 1].toInt() and 0xFF
            codes.add(decodeTwoByteDtc(b1, b2))
            idx += 2
            parsed++
        }
        return codes
    }

    fun decodeTwoByteDtc(b1: Int, b2: Int): String {
        val letters = charArrayOf('P', 'C', 'B', 'U')
        val letter = letters[(b1 ushr 6) and 0x03]
        val d2 = (b1 ushr 4) and 0x03
        val d3 = b1 and 0x0F
        val d4 = (b2 ushr 4) and 0x0F
        val d5 = b2 and 0x0F
        return "$letter$d2${d3.toString(16).uppercase()}${d4.toString(16).uppercase()}${d5.toString(16).uppercase()}"
    }

    fun sendCanRaw(data13: ByteArray, timeoutMs: Int = 500): Boolean {
        val outEp = epOutCan ?: return false
        return connection.bulkTransfer(outEp, data13, data13.size, timeoutMs) == data13.size
    }

    fun readCanRaw(timeoutMs: Int = 100): ByteArray? {
        val inEp = epInCan ?: return null
        val buf = ByteArray(64)
        val len = connection.bulkTransfer(inEp, buf, buf.size, timeoutMs)
        return if (len > 0) buf.copyOf(len) else null
    }

    private fun waitForCanData(timeoutMs: Int): ByteArray? {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            val rx = readCanRaw(100)
            if (rx != null && !(rx.size == 1 && rx[0] == 0x14.toByte())) {
                return rx
            }
            Thread.sleep(10)
        }
        return null
    }

    fun close() {
        usbInterface?.let { connection.releaseInterface(it) }
    }

    private fun ByteArray.toHex(): String = joinToString(" ") { "%02X".format(it) }

    private fun String.hexToBytes(): ByteArray =
        chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
