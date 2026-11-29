package org.ford.ucdsdiag

import java.util.Locale

abstract class Elm327Base {
    protected val unsupportedPids = mutableSetOf<String>()

    abstract val adapterLabel: String
    abstract fun open(): Boolean
    protected abstract fun initPhysicalLink(onLog: (String) -> Unit): Boolean
    abstract fun sendCommand(command: String, timeoutMs: Int = 1800): String
    abstract fun close()

    fun initAdapter(onLog: (String) -> Unit): Boolean {
        if (!initPhysicalLink(onLog)) return false

        sendCommand("ATZ", timeoutMs = 1500)
        Thread.sleep(150)
        sendCommand("ATE0", timeoutMs = 600)
        sendCommand("ATL0", timeoutMs = 600)
        sendCommand("ATS0", timeoutMs = 600)
        sendCommand("ATH0", timeoutMs = 600)
        sendCommand("ATAT1", timeoutMs = 600)
        sendCommand("ATST64", timeoutMs = 600)

        val sp = sendCommand("ATSP6", timeoutMs = 800)
        val volt = sendCommand("ATRV", timeoutMs = 800).lines().firstOrNull { it.isNotBlank() } ?: "?"
        onLog("2. Протокол HS-CAN 500k (ATSP6 -> ${sp.ifEmpty { "OK" }}) | АКБ: $volt")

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
        onLog("--- Сканирование через $adapterLabel (${profile.name}, блоков: ${targets.size}) ---")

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
                    onLog("  RX [$cmd]: ${compactLine(resp)}")
                    if (cmd.startsWith("18")) {
                        foundCodes.addAll(parseService18Hex(payload))
                    } else {
                        foundCodes.addAll(parseService19Hex(payload))
                    }
                    break
                }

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

        sendCommand("ATSH7DF", 300)
        sendCommand("ATAR", 300)
        return reports
    }

    fun clearDtcs(
        profile: VehicleProfile,
        targets: List<CanModuleTarget>,
        onLog: (String) -> Unit
    ) {
        onLog("--- Сброс DTC через $adapterLabel (${profile.name}) ---")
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
            onLog("$txHex (${target.name}) -> ${compactLine(resp).ifEmpty { "Нет ответа" }}")
        }

        sendCommand("ATSH7DF", 300)
        sendCommand("ATAR", 300)
    }

    fun prepareLiveData() {
        unsupportedPids.clear()
        sendCommand("ATSH7DF", 400)
        sendCommand("ATAR", 400)
    }

    private fun queryPidHex(pid: String, timeoutMs: Int = 600): String? {
        if (pid in unsupportedPids) return null
        val resp = sendCommand(pid, timeoutMs)
        val upper = resp.uppercase(Locale.US)
        if (upper.contains("NO DATA") || upper.contains("7F01") || upper.contains("7F02")) {
            unsupportedPids.add(pid)
            return null
        }
        val hex = extractHexPayload(resp)
        return if (hex.length >= 4) hex else null
    }

    fun readLiveData(extended: Boolean = true): LiveDataSnapshot {
        val rpm = queryPidHex("010C")?.let { raw ->
            Regex("410C([0-9A-F]{2})([0-9A-F]{2})").find(raw)?.let { m ->
                ((m.groupValues[1].toInt(16) * 256) + m.groupValues[2].toInt(16)) / 4
            }
        } ?: 0

        val coolant = queryPidHex("0105")?.let { raw ->
            Regex("4105([0-9A-F]{2})").find(raw)?.groupValues?.get(1)?.toInt(16)?.minus(40)
        }

        val voltRaw = sendCommand("ATRV", 500)
        val volts = Regex("""(\d+(?:\.\d+)?)""").find(voltRaw)?.groupValues?.get(1)?.toDoubleOrNull()

        val speed = queryPidHex("010D")?.let { raw ->
            Regex("410D([0-9A-F]{2})").find(raw)?.groupValues?.get(1)?.toInt(16)
        } ?: 0

        if (!extended) {
            return LiveDataSnapshot(
                rpm = rpm,
                coolantTempC = coolant,
                batteryVolts = volts,
                speedKmh = speed
            )
        }

        val load = queryPidHex("0104")?.let { raw ->
            Regex("4104([0-9A-F]{2})").find(raw)?.groupValues?.get(1)?.toInt(16)?.let { it * 100.0 / 255.0 }
        }
        val throttle = queryPidHex("0111")?.let { raw ->
            Regex("4111([0-9A-F]{2})").find(raw)?.groupValues?.get(1)?.toInt(16)?.let { it * 100.0 / 255.0 }
        }
        val stft = queryPidHex("0106")?.let { raw ->
            Regex("4106([0-9A-F]{2})").find(raw)?.groupValues?.get(1)?.toInt(16)?.let { (it - 128) * 100.0 / 128.0 }
        }
        val ltft = queryPidHex("0107")?.let { raw ->
            Regex("4107([0-9A-F]{2})").find(raw)?.groupValues?.get(1)?.toInt(16)?.let { (it - 128) * 100.0 / 128.0 }
        }
        val timing = queryPidHex("010E")?.let { raw ->
            Regex("410E([0-9A-F]{2})").find(raw)?.groupValues?.get(1)?.toInt(16)?.let { (it / 2.0) - 64.0 }
        }
        val mapKpa = queryPidHex("010B")?.let { raw ->
            Regex("410B([0-9A-F]{2})").find(raw)?.groupValues?.get(1)?.toInt(16)
        }
        val iat = queryPidHex("010F")?.let { raw ->
            Regex("410F([0-9A-F]{2})").find(raw)?.groupValues?.get(1)?.toInt(16)?.minus(40)
        }
        val maf = queryPidHex("0110")?.let { raw ->
            Regex("4110([0-9A-F]{2})([0-9A-F]{2})").find(raw)?.let { m ->
                ((m.groupValues[1].toInt(16) * 256) + m.groupValues[2].toInt(16)) / 100.0
            }
        }

        return LiveDataSnapshot(
            rpm = rpm,
            coolantTempC = coolant,
            batteryVolts = volts,
            speedKmh = speed,
            engineLoadPct = load,
            throttlePct = throttle,
            stftPct = stft,
            ltftPct = ltft,
            timingDeg = timing,
            mapKpa = mapKpa,
            intakeTempC = iat,
            mafGs = maf
        )
    }

    fun readFreezeFrame(): FreezeFrameSnapshot {
        sendCommand("ATSH7DF", 400)
        sendCommand("ATAR", 400)

        fun queryMode02(pid: String): String {
            val resp = sendCommand("02${pid}00", 1200)
            return if (isGoodObdReply(resp)) extractHexPayload(resp) else ""
        }

        val dtcRaw = queryMode02("02")
        val dtcCode = Regex("420200([0-9A-F]{2})([0-9A-F]{2})").find(dtcRaw)?.let { m ->
            val b1 = m.groupValues[1].toInt(16)
            val b2 = m.groupValues[2].toInt(16)
            if (b1 == 0 && b2 == 0) null else decodeTwoByteDtc(b1, b2)
        }

        if (dtcCode == null && dtcRaw.isEmpty()) {
            return FreezeFrameSnapshot(
                dtcCode = null,
                rpm = null,
                coolantTempC = null,
                speedKmh = null,
                engineLoadPct = null,
                stftPct = null,
                ltftPct = null,
                mapKpa = null,
                intakeTempC = null,
                statusNote = "Стоп-кадр пуст или не поддерживается блоком"
            )
        }

        val rpm = Regex("420C00([0-9A-F]{2})([0-9A-F]{2})").find(queryMode02("0C"))?.let { m ->
            ((m.groupValues[1].toInt(16) * 256) + m.groupValues[2].toInt(16)) / 4
        }
        val coolant = Regex("420500([0-9A-F]{2})").find(queryMode02("05"))?.groupValues?.get(1)?.toInt(16)?.minus(40)
        val speed = Regex("420D00([0-9A-F]{2})").find(queryMode02("0D"))?.groupValues?.get(1)?.toInt(16)
        val load = Regex("420400([0-9A-F]{2})").find(queryMode02("04"))?.groupValues?.get(1)?.toInt(16)?.let { it * 100.0 / 255.0 }
        val stft = Regex("420600([0-9A-F]{2})").find(queryMode02("06"))?.groupValues?.get(1)?.toInt(16)?.let { (it - 128) * 100.0 / 128.0 }
        val ltft = Regex("420700([0-9A-F]{2})").find(queryMode02("07"))?.groupValues?.get(1)?.toInt(16)?.let { (it - 128) * 100.0 / 128.0 }
        val mapKpa = Regex("420B00([0-9A-F]{2})").find(queryMode02("0B"))?.groupValues?.get(1)?.toInt(16)
        val iat = Regex("420F00([0-9A-F]{2})").find(queryMode02("0F"))?.groupValues?.get(1)?.toInt(16)?.minus(40)

        return FreezeFrameSnapshot(
            dtcCode = dtcCode,
            rpm = rpm,
            coolantTempC = coolant,
            speedKmh = speed,
            engineLoadPct = load,
            stftPct = stft,
            ltftPct = ltft,
            mapKpa = mapKpa,
            intakeTempC = iat,
            statusNote = if (dtcCode != null) "Стоп-кадр найден для $dtcCode" else "Активных ошибок в стоп-кадре нет"
        )
    }

    fun runServiceProcedure(
        proc: ServiceProcedure,
        onLog: (String) -> Unit
    ): Boolean {
        if (proc.bus == CanBusType.MS_CAN) {
            onLog("Ошибка: блок 0x${proc.targetTxId.toString(16).uppercase()} работает на шине MS-CAN (ELM327 без тумблера поддерживает HS-CAN).")
            return false
        }
        val txHeader = String.format(Locale.US, "%03X", proc.targetTxId)
        val rxFilter = String.format(Locale.US, "%03X", proc.targetRxId)
        sendCommand("ATSH$txHeader", 400)
        sendCommand("ATCRA$rxFilter", 400)

        var anySuccess = false
        try {
            for ((idx, step) in proc.steps.withIndex()) {
                onLog("${idx + 1}. ${step.title} -> TX: ${step.commandHex}")
                val raw = sendCommand(step.commandHex, 2500)
                if (!isGoodObdReply(raw)) {
                    onLog("   RX: Нет ответа (${compactLine(raw).ifEmpty { "timeout" }})")
                    continue
                }
                val hex = extractHexPayload(raw)
                val nrcMatch = Regex("7F[0-9A-F]{2}([0-9A-F]{2})").find(hex)
                if (nrcMatch != null) {
                    val nrc = nrcMatch.groupValues[1]
                    onLog("   RX: ${compactLine(raw)} -> ${ServiceProcedures.describeNrc(nrc)}")
                    continue
                }
                anySuccess = true
                if (step.decodeAscii && step.commandHex.length >= 6 && step.commandHex.startsWith("22")) {
                    val posPrefix = "62" + step.commandHex.substring(2, 6)
                    val decoded = ServiceProcedures.decodeAsciiFromUds(hex, posPrefix)
                    if (decoded != null) {
                        onLog("   RX: OK -> $decoded")
                    } else {
                        onLog("   RX: ${compactLine(raw)}")
                    }
                } else {
                    onLog("   RX: OK (${compactLine(raw)})")
                }
                Thread.sleep(120)
            }
        } finally {
            sendCommand("ATSH7DF", 300)
            sendCommand("ATAR", 300)
        }
        return anySuccess
    }

    protected fun isGoodObdReply(resp: String): Boolean {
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

    protected fun compactLine(resp: String): String {
        return resp.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" | ")
    }

    protected fun extractHexPayload(resp: String): String {
        val sb = StringBuilder()
        for (rawLine in resp.lines()) {
            var line = rawLine.trim().uppercase(Locale.US)
            if (line.isEmpty() || line.startsWith("SEARCHING") || line.startsWith("BUS")) continue
            if (line.length >= 2 && line[1] == ':' && line[0] in "0123456789ABCDEF") {
                line = line.substring(2).trim()
            }
            val hexOnly = line.replace(Regex("[^0-9A-F]"), "")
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

    protected fun decodeTwoByteDtc(b1: Int, b2: Int): String {
        val letters = charArrayOf('P', 'C', 'B', 'U')
        val letter = letters[(b1 ushr 6) and 0x03]
        val d2 = (b1 ushr 4) and 0x03
        val d3 = b1 and 0x0F
        val d4 = (b2 ushr 4) and 0x0F
        val d5 = b2 and 0x0F
        return "$letter$d2${d3.toString(16).uppercase()}${d4.toString(16).uppercase()}${d5.toString(16).uppercase()}"
    }
}
