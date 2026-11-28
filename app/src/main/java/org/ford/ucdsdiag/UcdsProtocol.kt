package org.ford.ucdsdiag

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface

class UcdsProtocol(
    private val connection: UsbDeviceConnection,
    private val device: UsbDevice
) {
    private var usbInterface: UsbInterface? = null
    private var epOutCan: UsbEndpoint? = null   // 0x01
    private var epInCan: UsbEndpoint? = null    // 0x81
    private var epOutCtrl: UsbEndpoint? = null  // 0x02
    private var epInCtrl: UsbEndpoint? = null   // 0x82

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

    /**
     * Отправка команды в канал управления 0x02/0x82 (5 пакетов: 4x59 + 1x28 байт)
     */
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

    /**
     * Полная инициализация адаптера + активация сессии + вход в CAN-режим
     */
    fun initAndEnterCanMode(onLog: (String) -> Unit): Boolean {
        val r1 = sendControlCommand(byteArrayOf(0x05, 0x0E))
        onLog("1. Ping (05 0E) -> ${r1?.toHex() ?: "ERR"}")

        val r2 = sendControlCommand(byteArrayOf(0x05, 0x09))
        onLog("2. Version (05 09) -> ${r2?.toHex() ?: "ERR"}")

        val r3 = sendControlCommand(byteArrayOf(0x05, 0x15))
        onLog("3. Serial (05 15) -> ${r3?.toHex() ?: "ERR"}")

        // Блок активации из кадров 93–101 (264 байта с готовой контрольной суммой 0x5E)
        val activationHex =
            "050800050000176585f9c5a876850cb149a9a70468543db3569983baa2656e2f1d6869dafdde01060d309d7fef82222b33b78fa9b2820cdf6f71df" +
            "66042e533e384f783f6f6b4a1bec63b40429fd6a30b95198df7c9fdb990d8f17bbc1f0fba4987a6cf9ee2a06ece4338273b2a8b9cb76526ad51d4c" +
            "2211806ce242dc965f15285eef4609b08c155870831f812aa8dc254b3454d39899cbbfb40294bb003a1cf62434f32c0c7c8150233a6beb189518a7" +
            "7ea7b2c00b40a26349386129fe0a1536aaeb67acbcb47478862ad1b002a10303e4f9e0e99e5abfa93e4c6b545c14313e835097bfb659841f07dcdd" +
            "ed68b2f95e29e65f37c06ca575db0a8accd05e7688f21d128261785e"

        val r4 = sendControlCommand(activationHex.hexToBytes(), autoChecksum = false)
        onLog("4. Activation -> ${r4?.toHex() ?: "ERR"} (ожидаем 20)")
        if (r4 == null || r4.firstOrNull() != 0x20.toByte()) return false

        // Вход в CAN-режим и настройка шин (кадры 105–129)
        val canInitSeq = listOf(
            "05195555010100000000000000", // Enter CAN mode
            "050b00000807ff000000000000", // Reset HS-CAN filter
            "050c00008807ff000000000000", // Reset MS-CAN filter
            "05130000000001000400000000", // Bus config 1
            "05130000000500030300000000"  // Bus config 2
        )
        for (cmd in canInitSeq) {
            sendCanRaw(cmd.hexToBytes())
            Thread.sleep(50)
        }
        onLog("5. CAN-режим активирован")
        return true
    }

    /**
     * Тестовый опрос модуля 0x749 по MS-CAN (из кадров 1369–1390)
     */
    fun testPollModule749(onLog: (String) -> Unit) {
        onLog("--- Тест опроса 0x749 (MS-CAN) ---")
        sendCanRaw("050b00000807ff000000000000".hexToBytes())
        Thread.sleep(50)
        sendCanRaw("050c07498807ff000000000000".hexToBytes()) // Фильтр на 0x749
        Thread.sleep(50)
        sendCanRaw("05ca2662732fc456f970fbb020".hexToBytes()) // Запрос DTC

        val firstFrame = waitForCanData(timeoutMs = 1500)
        if (firstFrame == null) {
            onLog("Ответ 0x749: нет данных (только 14 / таймаут)")
            return
        }
        onLog("RX #1: ${firstFrame.toHex()}")

        // Если пришёл многокадровый ответ ISO-TP (байт 5 = 0x10), шлём Flow Control
        if (firstFrame.size >= 6 && firstFrame[5] == 0x10.toByte()) {
            sendCanRaw("056a00a7e017e299537ac15bb0".hexToBytes())
            val nextFrame = waitForCanData(timeoutMs = 1000)
            onLog("RX #2: ${nextFrame?.toHex() ?: "нет данных"}")
        }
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

    /** Ждём реальный CAN-пакет (пропуская пустые ответы 0x14) */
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
