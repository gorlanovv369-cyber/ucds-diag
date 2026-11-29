package org.ford.ucdsdiag

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import java.io.ByteArrayOutputStream
import java.util.Locale

class Elm327UsbTransport(
    private val connection: UsbDeviceConnection,
    private val device: UsbDevice
) {
    private val claimedInterfaces = mutableListOf<UsbInterface>()
    private var dataInterfaceIndex = 0
    private var epIn: UsbEndpoint? = null
    private var epOut: UsbEndpoint? = null
    private var activeBaud = 38400

    fun open(): Boolean {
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
                    dataInterfaceIndex = i
                    epIn = foundIn
                    epOut = foundOut
                    return true
                }
            }
        }
        return false
    }

    private fun configureSerial(baudRate: Int) {
        when (device.vendorId) {
            0x0403 -> configureFtdi(baudRate)
            0x1A86 -> configureCh340(baudRate)
            0x10C4 -> configureCp210x(baudRate)
            else -> configureCdcOrPl2303(baudRate)
        }
        activeBaud = baudRate
    }

    private fun configureFtdi(baudRate: Int) {
        connection.controlTransfer(0x40, 0x00, 0x0000, 0, null, 0, 500) // Reset
        connection.controlTransfer(0x40, 0x02, 0x0000, 0, null, 0, 500) // Flow control NONE
        connection.controlTransfer(0x40, 0x01, 0x0303, 0, null, 0, 500) // DTR + RTS
        connection.controlTransfer(0x40, 0x04, 0x0008, 0, null, 0, 500) // 8N1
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
        connection.controlTransfer(0x40, 0x9A, 0x2518, 0x00C3, null, 0, 500) // 8N1 RX+TX
        val baudIdx = when (baudRate) {
            9600 -> 0xB282
            38400 -> 0x6483
            115200 -> 0xCC83
            500000 -> 0xF483
            else -> 0x6483
        }
        connection.controlTransfer(0x40, 0x9A, 0x1312, baudIdx, null, 0, 500)
        connection.controlTransfer(0x40, 0x9A, 0x0F2C, 0x0000, null, 0, 500)
        connection.controlTransfer(0x40, 0xA4, 0x009F, 0x0000, null, 0, 500) // DTR + RTS
    }

    private fun configureCp210x(baudRate: Int) {
        connection.controlTransfer(0x41, 0x00, 0x0001, 0, null, 0, 500) // UART Enable
        val leBaud = byteArrayOf(
            (baudRate and 0xFF).toByte(),
            ((baudRate ushr 8) and 0xFF).toByte(),
            ((baudRate ushr 16) and 0xFF).toByte(),
            ((baudRate ushr 24) and 0xFF).toByte()
        )
        connection.controlTransfer(0x41, 0x1E, 0, 0, leBaud, leBaud.size, 500)
        connection.controlTransfer(0x41, 0x03, 0x0800, 0, null, 0, 500) // 8N1
        connection.controlTransfer(0x41, 0x07, 0x0303, 0, null, 0, 500) // DTR + RTS
    }

    private fun configureCdcOrPl2303(baudRate: Int) {
        val lineCoding = byteArrayOf(
            (baudRate and 0xFF).toByte(),
            ((baudRate ushr 8) and 0xFF).toByte(),
            ((baudRate ushr 16) and 0xFF).toByte(),
            ((baudRate ushr 24) and 0xFF).toByte(),
            0x00, // 1 stop bit
            0x00, // No parity
            0x08  // 8 data bits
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
            // FTDI добавляет 2 байта статуса модема в начало каждого 64-байтного USB-пакета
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
            val chunk = readRawChunk(25)
            if (chunk.isEmpty()) break
            guard++
        }
    }

    fun sendCommand(command: String, timeoutMs: Int = 1800): String {
        val outEp = epOut ?: return ""
        flushInput()
        val tx = (command.trim() + "\r").toByteArray(Charsets.US_ASCII)
        val written = connection.bulkTransfer(outEp, tx, tx.size, 500)
        if (written < 0) return ""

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

    fun initAdapter(onLog: (String) -> Unit): Boolean {
        val baudCandidates = listOf(38400, 115200, 9600, 500000)
        var detectedId: String? = null

        for (baud in baudCandidates) {
            configureSerial(baud)
            Thread.sleep(90)
            val resp = sendCommand("ATI", timeoutMs = 700)
            if (resp.contains("ELM", ignoreCase = true) ||
                resp.contains("OBD", ignoreCase = true) ||
                resp.contains("STN", ignoreCase = true) ||
                resp.contains("OK", ignoreCase = true)
            ) {
                detectedId = resp.lines().firstOrNull { it.isNotBlank() }?.trim() ?: "ELM327"
                onLog("1. ELM327 найден ($detectedId @ $baud бод)")
                break
            }
        }

        if (detectedId == null) {
            onLog("ELM327 не ответил ни на одной скорости (38400/115200/9600/500000).")
            return false
        }

        sendCommand("ATZ", timeoutMs = 1500)
        Thread.sleep(150)
        sendCommand("ATE0", timeoutMs = 600)
        sendCommand("ATL0", timeoutMs = 600)
        sendCommand("ATS0", timeoutMs = 600)
        sendCommand("ATH0", timeoutMs = 600)
        sendCommand("ATAT1", timeoutMs = 600)
        sendCommand("ATST64", timeoutMs = 600)

        // ISO 15765-4 CAN (11-bit ID, 500 кбит/с — стандарт HS-CAN Ford и большинства авто)
        val sp = sendCommand("ATSP6", timeoutMs = 800)
        val volt = sendCommand("ATRV", timeoutMs = 800).lines().firstOrNull { it.isNotBlank() } ?: "?"
        onLog("2. Протокол HS-CAN 500k (ATSP6 -> ${sp.ifEmpty { "OK" }}) | АКБ: $volt")

        // Пробный запрос 0100: если на ATSP6 тишина — переключаемся на автоопределение ATSP0
        val probe = sendCommand("0100", timeoutMs = 1800)
        if (probe.contains("NO DATA", ignoreCase = true) ||
            probe.contains("UNABLE", ignoreCase = true) ||
            probe.isBlank()
        ) {
            sendCommand("ATSP0", timeoutMs = 800)
            val proto = sendCommand("ATDP", timeoutMs = 800).lines().firstOrNull { it.isNotBlank() } ?: "AUTO"
            onLog("3. Автовыбор шины (ATSP0 -> $proto)")
        } else {
            val proto = sendCommand("ATDP", timeoutMs = 800).lines().firstOrNull { it.isNotBlank() } ?: "CAN 500k"
            onLog("3. Шина активна: $proto")
        }
        return true
    }

    fun readVin(): String? {
        sendCommand("ATSH7DF", 400)
        sendCommand("ATAR", 400)
        val raw = sendCommand("0902", 2000)
        val hex = extractHexPayload(raw)
        val idx = hex.indexOf("490201")
        if (idx < 0 || idx + 6 + 34 > hex.length) return null
        val vinHex = hex.substring(idx + 6, idx + 6 + 34)
        val chars = vinHex.chunked(2).map { it.toInt(16).toChar() }.joinToString("")
        return if (chars.all { it in '0'..'9' || it in 'A'..'Z' }) chars else null
    }

    fun scanModules(
        profile: VehicleProfile,
        targets: List<CanModuleTarget>,
        onLog: (String) -> Unit
    ): List<ModuleDtcReport> {
        val reports = mutableListOf<ModuleDtcReport>()
        onLog("--- Сканирование через ELM327 (${profile.name}, блоков: ${targets.size}) ---")

        for (target in targets) {
            val txHex = "0x${target.txId.toString(16).uppercase()}"
            val rxHex = "0x${target.rxId.toString(16).uppercase()}"

            if (target.bus == CanBusType.MS_CAN) {
                onLog("Модуль $txHex (${target.name}, MS_CAN) -> пропуск (ELM327 без тумблера работает по HS-CAN)")
                reports.add(
                    ModuleDtcReport(
                        moduleIdHex = txHex,
                        moduleName = target.name,
                        bus = target.bus,
                        dtcCodes = emptyList(),
                        rawFrames = emptyList(),
                        statusNote = "Шина MS-CAN (нужен UCDS или ELM327 с тумблером)"
                    )
                )
                continue
            }

            onLog("Модуль $txHex -> RX $rxHex (${target.name}, HS_CAN)...")
            val txHeader = String.format(Locale.US, "%03X", target.txId)
            val rxFilter = String.format(Locale.US, "%03X", target.rxId)
            sendCommand("ATSH$txHeader", 400)
            if (target.txId == 0x7DF) {
                sendCommand("ATAR", 400)
            } else {
                sendCommand("ATCRA$rxFilter", 400)
            }

            val rawFrames = mutableListOf<String>()
            val foundCodes = linkedSetOf<String>()
            var gotValidReply = false

            if (profile.id == "generic_obd2") {
                val r03 = sendCommand("03", 2000)
                if (isGoodObdReply(r03)) {
                    gotValidReply = true
                    rawFrames.add(r03)
                    onLog("  RX [03]: ${compactLine(r03)}")
                    foundCodes.addAll(parseStandardObdDtcs(r03, "43"))
                }
                val r07 = sendCommand("07", 1500)
                if (isGoodObdReply(r07)) {
                    gotValidReply = true
                    rawFrames.add(r07)
                    val pending = parseStandardObdDtcs(r07, "47")
                    if (pending.isNotEmpty()) {
                        onLog("  RX [07]: ${compactLine(r07)}")
                        foundCodes.addAll(pending)
                    }
                }
            } else {
                val tryCommands = if (profile.id == "ford_focus2") {
                    listOf("1800FF00", "19028F")
                } else {
                    listOf("19028F", "1800FF00")
                }

                for (cmd in tryCommands) {
                    val resp = sendCommand(cmd, 1800)
                    if (!isGoodObdReply(resp)) continue
                    val payload = extractHexPayload(resp)
                    if (payload.contains("7F18") || payload.contains("7F19")) continue

                    gotValidReply = true
                    rawFrames.add(resp)
                    onLog("  RX [$cmd]:${compactLine(resp)}")
                    if (cmd.startsWith("18")) {
                        foundCodes.addAll(parseService18Hex(payload))
                    } else {
                        foundCodes.addAll(parseService19Hex(payload))
                    }
                    break
                }

                // Резервный стандартный OBD-II запрос для двигателя и АКПП
                if (!gotValidReply && (target.txId == 0x7E0 || target.txId == 0x7E1)) {
                    val r03 = sendCommand("03", 1800)
                    if (isGoodObdReply(r03)) {
                        gotValidReply = true
                        rawFrames.add(r03)
                        onLog("  RX [03]: ${compactLine(r03)}")
                        foundCodes.addAll(parseStandardObdDtcs(r03, "43"))
                    }
                }
            }

            val note = when {
                foundCodes.isNotEmpty() -> "Найдено DTC: ${foundCodes.size}"
                gotValidReply -> "Ошибок DTC нет"
                else -> "Нет ответа"
            }
            if (!gotValidReply) {
                onLog("  -> нет ответа от $txHex")
            }
            reports.add(
                ModuleDtcReport(
                    moduleIdHex = txHex,
                    moduleName = target.name,
                    bus = target.bus,
                    dtcCodes = foundCodes.toList(),
                    rawFrames = rawFrames,
                    statusNote = note
                )
            )
        }

        // Возвращаем фильтры по умолчанию
        sendCommand("ATSH7DF", 300)
        sendCommand("ATAR", 300)
        return reports
    }

    fun clearDtcs(
        profile: VehicleProfile,
        targets: List<CanModuleTarget>,
        onLog: (String) -> Unit
    ) {
        onLog("--- Сброс DTC через ELM327 (${profile.name}) ---")
        if (profile.id == "generic_obd2") {
            sendCommand("ATSH7DF", 400)
            sendCommand("ATAR", 400)
            val resp = sendCommand("04", 2000)
            onLog("OBD-II Clear (04) -> ${compactLine(resp).ifEmpty { "Нет ответа" }}")
            return
        }

        for (target in targets) {
            val txHex = "0x${target.txId.toString(16).uppercase()}"
            if (target.bus == CanBusType.MS_CAN) {
                onLog("Пропуск $txHex (${target.name}): шина MS-CAN")
                continue
            }
            val txHeader = String.format(Locale.US, "%03X", target.txId)
            val rxFilter = String.format(Locale.US, "%03X", target.rxId)
            sendCommand("ATSH$txHeader", 400)
            sendCommand("ATCRA$rxFilter", 400)

            val cmd = if (profile.id == "ford_focus2") "14FFFF" else "14FFFFFF"
            var resp = sendCommand(cmd, 1800)
            if (resp.contains("7F14") || resp.contains("NO DATA", ignoreCase = true)) {
                val alt = if (cmd == "14FFFF") "14FFFFFF" else "14FFFF"
                resp = sendCommand(alt, 1800)
            }
            if (target.txId == 0x7E0 && (!isGoodObdReply(resp) || resp.contains("7F14"))) {
                resp = sendCommand("04", 1800)
            }
            onLog("$txHex (${target.name}) ->${compactLine(resp).ifEmpty { "Нет ответа" }}")
        }

        sendCommand("ATSH7DF", 300)
        sendCommand("ATAR", 300)
    }

    fun prepareLiveData() {
        sendCommand("ATSH7DF", 400)
        sendCommand("ATAR", 400)
    }

    fun readLiveData(): LiveDataSnapshot {
        val rpmRaw = extractHexPayload(sendCommand("010C", 700))
        val rpm = Regex("410C([0-9A-F]{2})([0-9A-F]{2})").find(rpmRaw)?.let { m ->
            val a = m.groupValues[1].toInt(16)
            val b = m.groupValues[2].toInt(16)
            ((a * 256) + b) / 4
        } ?: 0

        val tempRaw = extractHexPayload(sendCommand("0105", 700))
        val coolant = Regex("4105([0-9A-F]{2})").find(tempRaw)?.let { m ->
            m.groupValues[1].toInt(16) - 40
        } ?: 0

        val voltRaw = sendCommand("ATRV", 600)
        val volts = Regex("""(\d+(?:\.\d+)?)""").find(voltRaw)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0

        val speedRaw = extractHexPayload(sendCommand("010D", 700))
        val speed = Regex("410D([0-9A-F]{2})").find(speedRaw)?.let { m ->
            m.groupValues[1].toInt(16)
        } ?: 0

        return LiveDataSnapshot(
            rpm = rpm,
            coolantTempC = coolant,
            batteryVolts = volts,
            speedKmh = speed
        )
    }

    private fun isGoodObdReply(resp: String): Boolean {
        if (resp.isBlank()) return false
        val upper = resp.uppercase(Locale.US)
        if (upper.contains("NO DATA") ||
            upper.contains("UNABLE TO CONNECT") ||
            upper.contains("CAN ERROR") ||
            upper.contains("BUS INIT") ||
            upper.contains("STOPPED") ||
            upper.contains("?")
        ) {
            return false
        }
        return extractHexPayload(resp).length >= 4
    }

    private fun compactLine(resp: String): String {
        return resp.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" | ")
    }

    private fun extractHexPayload(resp: String): String {
        val sb = StringBuilder()
        for (rawLine in resp.lines()) {
            var line = rawLine.trim().uppercase(Locale.US)
            if (line.isEmpty() || line.startsWith("SEARCHING") || line.startsWith("BUS")) continue
            // Убираем ISO-TP префикс номера строки вида "0:" / "1:"
            if (line.length >= 2 && line[1] == ':' && line[0] in "0123456789ABCDEF") {
                line = line.substring(2).trim()
            }
            val hexOnly = line.replace(Regex("[^0-9A-F]"), "")
            // Пропускаем отдельную строку с общей длиной ISO-TP (например, "00A" или "014")
            if (hexOnly.length == 3) continue
            sb.append(hexOnly)
        }
        return sb.toString()
    }

    private fun parseStandardObdDtcs(resp: String, positiveSid: String): List<String> {
        val hex = extractHexPayload(resp)
        val idx = hex.indexOf(positiveSid)
        if (idx < 0) return emptyList()
        val data = hex.substring(idx + 2)
        if (data.length < 4) return emptyList()

        // CAN OBD-II формат: [count_byte][dtc1_hi][dtc1_lo][dtc2_hi][dtc2_lo]...
        val count = data.substring(0, 2).toIntOrNull(16) ?: return emptyList()
        val dtcHex = data.substring(2)
        val codes = mutableListOf<String>()
        var pos = 0
        var parsed = 0
        while (pos + 4 <= dtcHex.length && parsed < count) {
            val b1 = dtcHex.substring(pos, pos + 2).toInt(16)
            val b2 = dtcHex.substring(pos + 2, pos + 4).toInt(16)
            if (b1 != 0 || b2 != 0) {
                codes.add(decodeTwoByteDtc(b1, b2))
            }
            pos += 4
            parsed++
        }
        return codes
    }

    private fun parseService18Hex(hex: String): List<String> {
        val idx = hex.indexOf("58")
        if (idx < 0 || idx + 4 > hex.length) return emptyList()
        val count = hex.substring(idx + 2, idx + 4).toIntOrNull(16) ?: return emptyList()
        if (count == 0) return emptyList()
        val body = hex.substring(idx + 4)
        // В Ford Service 18 каждая запись обычно 3 байта (DTC_HI, DTC_LO, STATUS)
        val stride = if (body.length >= count * 6) 6 else 4
        val codes = mutableListOf<String>()
        var pos = 0
        var parsed = 0
        while (pos + 4 <= body.length && parsed < count) {
            val b1 = body.substring(pos, pos + 2).toInt(16)
            val b2 = body.substring(pos + 2, pos + 4).toInt(16)
            if (b1 != 0 || b2 != 0) {
                codes.add(decodeTwoByteDtc(b1, b2))
            }
            pos += stride
            parsed++
        }
        return codes
    }

    private fun parseService19Hex(hex: String): List<String> {
        val idx = hex.indexOf("5902")
        if (idx < 0 || idx + 6 > hex.length) return emptyList()
        // 59 02 [availabilityMask] [dtcHi dtcMid dtcLo status]...
        val body = hex.substring(idx + 6)
        val codes = mutableListOf<String>()
        var pos = 0
        while (pos + 8 <= body.length) {
            val b1 = body.substring(pos, pos + 2).toInt(16)
            val b2 = body.substring(pos + 2, pos + 4).toInt(16)
            if (b1 != 0 || b2 != 0) {
                codes.add(decodeTwoByteDtc(b1, b2))
            }
            pos += 8
        }
        return codes
    }

    private fun decodeTwoByteDtc(b1: Int, b2: Int): String {
        val letters = charArrayOf('P', 'C', 'B', 'U')
        val letter = letters[(b1 ushr 6) and 0x03]
        val d2 = (b1 ushr 4) and 0x03
        val d3 = b1 and 0x0F
        val d4 = (b2 ushr 4) and 0x0F
        val d5 = b2 and 0x0F
        return "$letter$d2${d3.toString(16).uppercase()}${d4.toString(16).uppercase()}${d5.toString(16).uppercase()}"
    }

    fun close() {
        for (intf in claimedInterfaces) {
            try {
                connection.releaseInterface(intf)
            } catch (_: Exception) {
            }
        }
        claimedInterfaces.clear()
    }
}
