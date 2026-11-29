package org.ford.ucdsdiag

import java.util.Collections
import kotlin.math.roundToInt
import kotlin.math.sin

data class LiveDataSnapshot(
    val rpm: Int = 0,
    val coolantTempC: Int? = null,
    val batteryVolts: Double? = null,
    val speedKmh: Int = 0,
    val engineLoadPct: Double? = null,
    val throttlePct: Double? = null,
    val stftPct: Double? = null,
    val ltftPct: Double? = null,
    val timingDeg: Double? = null,
    val mapKpa: Int? = null,
    val intakeTempC: Int? = null,
    val mafGs: Double? = null
)

data class FreezeFrameSnapshot(
    val dtcCode: String?,
    val rpm: Int?,
    val coolantTempC: Int?,
    val speedKmh: Int?,
    val engineLoadPct: Double?,
    val stftPct: Double?,
    val ltftPct: Double?,
    val mapKpa: Int?,
    val intakeTempC: Int?,
    val statusNote: String
)

object DtcDictionary {
    private val descriptions = mapOf(
        // === Двигатель (PCM / OBD-II) ===
        "P0010" to "Неисправность цепи клапана фазорегулятора (VCT) впуска",
        "P0011" to "Слишком раннее положение распредвала (Банк 1)",
        "P0016" to "Рассогласование датчиков коленвала и распредвала",
        "P0101" to "Некорректный сигнал датчика расхода воздуха / MAP",
        "P0107" to "Низкий уровень сигнала датчика абсолютного давления (MAP)",
        "P0108" to "Высокий уровень сигнала датчика абсолютного давления (MAP)",
        "P0113" to "Высокий уровень сигнала датчика температуры воздуха (IAT)",
        "P0117" to "Низкий уровень сигнала датчика температуры ОЖ (ECT)",
        "P0118" to "Высокий уровень сигнала датчика температуры ОЖ (ECT)",
        "P0128" to "Температура ОЖ ниже рабочей (заклинил термостат)",
        "P0130" to "Неисправность цепи 1-го датчика кислорода (Банк 1)",
        "P0135" to "Неисправность цепи подогрева 1-го датчика кислорода",
        "P0141" to "Неисправность цепи подогрева 2-го датчика кислорода",
        "P0171" to "Слишком бедная топливная смесь (подсос воздуха / давление топлива)",
        "P0172" to "Слишком богатая топливная смесь (Банк 1)",
        "P0174" to "Слишком бедная топливная смесь (Банк 2)",
        "P0300" to "Множественные/случайные пропуски зажигания",
        "P0301" to "Пропуски зажигания в цилиндре 1",
        "P0302" to "Пропуски зажигания в цилиндре 2",
        "P0303" to "Пропуски зажигания в цилиндре 3",
        "P0304" to "Пропуски зажигания в цилиндре 4",
        "P0325" to "Неисправность цепи датчика детонации",
        "P0335" to "Неисправность цепи датчика положения коленвала (CKP)",
        "P0340" to "Неисправность цепи датчика положения распредвала (CMP)",
        "P0420" to "Низкая эффективность катализатора (Банк 1)",
        "P0442" to "Небольшая утечка в системе улавливания паров топлива (EVAP)",
        "P0443" to "Неисправность цепи клапана продувки адсорбера (EVAP)",
        "P0500" to "Неисправность датчика скорости автомобиля (VSS)",
        "P0505" to "Неисправность системы регулировки холостого хода",
        "P0507" to "Обороты холостого хода выше нормы",
        "P2110" to "Электронный дроссель — принудительное ограничение оборотов",
        "P2119" to "Заклинивание / ошибка возврата дроссельной заслонки",
        "P2135" to "Несовпадение сигналов датчиков положения дросселя (TPS A/B)",

        // === АКПП / PowerShift (TCM) ===
        "P0700" to "Общая неисправность системы управления АКПП",
        "P0705" to "Неисправность датчика положения селектора АКПП (TR)",
        "P0715" to "Неисправность датчика скорости входного вала АКПП",
        "P0720" to "Неисправность датчика скорости выходного вала АКПП",
        "P0730" to "Неверное передаточное отношение АКПП (пробуксовка)",
        "P0731" to "Неверное передаточное отношение 1-й передачи",
        "P0732" to "Неверное передаточное отношение 2-й передачи",
        "P0733" to "Неверное передаточное отношение 3-й передачи",
        "P0734" to "Неверное передаточное отношение 4-й передачи",
        "P0741" to "Муфта блокировки гидротрансформатора залипла в выкл. состоянии",
        "P0750" to "Неисправность соленоида переключения A (SSA)",
        "P0755" to "Неисправность соленоида переключения B (SSB)",
        "P0760" to "Неисправность соленоида переключения C (SSC)",
        "P0765" to "Неисправность соленоида переключения D (SSD)",
        "P0770" to "Неисправность соленоида переключения E (SSE)",
        "P0902" to "PowerShift (TCM): низкое напряжение цепи актуатора сцепления A",
        "P0962" to "Низкое напряжение цепи соленоида давления (EPC)",
        "P2832" to "PowerShift (TCM): ошибка цепи вилки переключения A",

        // === ABS / ESP / AWD / PSCM ===
        "C1095" to "Неисправность цепи мотора гидронасоса ABS",
        "C1145" to "Неисправность датчика скорости переднего правого колеса",
        "C1155" to "Неисправность датчика скорости переднего левого колеса",
        "C1165" to "Неисправность датчика скорости заднего правого колеса",
        "C1175" to "Неисправность датчика скорости заднего левого колеса",
        "C1288" to "Неисправность датчика давления тормозной системы (блок ABS)",
        "C1306" to "Датчик угла поворота руля не откалиброван",
        "C1956" to "Ошибка цепи датчика угла поворота руля (SAS)",
        "P1889" to "AWD (Kuga): падение давления / неисправность насоса муфты Haldex",

        // === IPC, CAN, BCM, Двери, SRS, SYNC и Климат ===
        "U0100" to "Потеря связи с блоком управления двигателем (PCM)",
        "U0114" to "Потеря связи с модулем полного привода (AWD)",
        "U0121" to "Потеря связи с блоком ABS/ESP",
        "U0140" to "Потеря связи с модулем кузова (GEM/BCM)",
        "U0155" to "Потеря связи с приборной панелью (IPC)",
        "U0199" to "Потеря связи с дверным модулем водителя (DDM)",
        "U0200" to "Потеря связи с дверным модулем пассажира (PDM)",
        "U1900" to "Ошибка шины CAN (частая причина — микротрещины пайки разъёма IPC)",
        "U2023" to "Ошибка, полученная от внешнего узла по шине CAN",
        "U2510" to "Неверные данные шины CAN для иммобилайзера (PATS)",
        "U3000" to "PSCM / ECU: внутренняя неисправность электронного блока управления",
        "B10AC" to "BCMii: неисправность цепи переключателя круиз-контроля",
        "B1262" to "HVAC: неисправность цепи сервопривода заслонки обдува лобового стекла",
        "B1263" to "HVAC: неисправность цепи сервопривода направления потока воздуха",
        "B1317" to "Высокое напряжение аккумулятора",
        "B1318" to "Низкое напряжение аккумулятора",
        "B1342" to "Внутренняя неисправность электронного блока (ECU)",
        "B1600" to "Нет сигнала от чипа ключа зажигания (PATS)",
        "B1601" to "Незапрограммированный ключ зажигания (PATS)",
        "B1602" to "Частично прочитан код ключа зажигания (PATS)",
        "B1676" to "Напряжение питания модуля вне допустимого диапазона",
        "B1681" to "Нет сигнала от антенны иммобилайзера (PATS)",
        "B1869" to "RCM/SRS: неисправность цепи контрольной лампы подушек безопасности",
        "B1932" to "RCM/SRS: высокое сопротивление цепи подушки безопасности водителя",
        "B2139" to "Несовпадение синхронизации данных PATS (PCM <-> IPC)",
        "B2290" to "RCM/SRS: неисправность системы определения присутствия пассажира",
        "B2477" to "Ошибка конфигурации модуля (требуется инициализация/As-Built)",
        "B2575" to "DDM: цепь выключателя/подсветки управления зеркалами или дверью водителя",
        "P20D9" to "DDM: внутренний статус цепи привода стеклоподъёмника/замка двери водителя"
    )

    fun describe(code: String): String {
        val desc = descriptions[code.uppercase()]
        return if (desc != null) "$code — $desc" else "$code — неизвестный код"
    }

    fun search(query: String): List<Pair<String, String>> {
        val q = query.trim().uppercase()
        if (q.isEmpty()) return descriptions.toList()
        return descriptions.entries
            .filter { (code, desc) ->
                code.contains(q) || desc.uppercase().contains(q)
            }
            .map { it.key to it.value }
    }
}

object UcdsEmulator {
    private val clearedKeys = Collections.synchronizedSet(mutableSetOf<String>())

    private val demoDtcsByProfile: Map<String, Map<Int, List<String>>> = mapOf(
        "ford_focus2" to mapOf(
            0x7E0 to listOf("P0420", "P2119"),
            0x7E1 to listOf("P0741"),
            0x760 to listOf("C1288"),
            0x720 to listOf("U1900", "B1318"),
            0x726 to listOf("U0155"),
            0x741 to listOf("B2575", "P20D9"),
            0x742 to listOf("B1262")
        ),
        "ford_focus3" to mapOf(
            0x7E0 to listOf("P0171"),
            0x7E1 to listOf("P0902", "P2832"),
            0x730 to listOf("U3000"),
            0x726 to listOf("B10AC"),
            0x733 to listOf("B1263")
        ),
        "ford_mondeo4" to mapOf(
            0x7E0 to listOf("P0128"),
            0x7E1 to listOf("P0741"),
            0x726 to listOf("B1318"),
            0x720 to listOf("U0140")
        ),
        "ford_kuga" to mapOf(
            0x7E0 to listOf("P0420"),
            0x703 to listOf("P1889"),
            0x760 to listOf("C1145"),
            0x730 to listOf("C1306")
        ),
        "ford_fiesta" to mapOf(
            0x7E0 to listOf("P0302"),
            0x7E1 to listOf("P0902"),
            0x726 to listOf("B1318")
        ),
        "generic_obd2" to mapOf(
            0x7E0 to listOf("P0171", "P0420"),
            0x7E1 to listOf("P0700")
        )
    )

    fun sendDemoHex(hexClean: String, isCtrl: Boolean): String {
        val upper = hexClean.uppercase()
        Thread.sleep(120)
        return if (isCtrl) {
            when (upper) {
                "050E" -> "06 (Pong OK)"
                "0509" -> "07 05 03 01 (FW v7.5.3.1)"
                "0515" -> "4A 1B EF 5A ... (Serial Demo)"
                else -> "20 (DEMO CTRL ACK)"
            }
        } else {
            when {
                upper.startsWith("050B") -> "14 (HS-CAN Filter OK)"
                upper.startsWith("050C") -> "14 (MS-CAN Filter OK)"
                upper.startsWith("05CA") -> "22 0A 07 49 08 10 08 58 02 A5 75 20 D9"
                else -> "14 (DEMO CAN ACK)"
            }
        }
    }

    fun readDemoLiveData(tick: Int, extended: Boolean = true): LiveDataSnapshot {
        val wave = (sin(tick * 0.25) + 1.0) / 2.0
        val rpm = (780 + wave * 1850).roundToInt()
        val coolant = (88 + sin(tick * 0.1) * 3.0).roundToInt()
        val voltage = 14.1 + sin(tick * 0.2) * 0.2
        val speed = (wave * 62).roundToInt()
        if (!extended) {
            return LiveDataSnapshot(
                rpm = rpm,
                coolantTempC = coolant,
                batteryVolts = voltage,
                speedKmh = speed
            )
        }
        return LiveDataSnapshot(
            rpm = rpm,
            coolantTempC = coolant,
            batteryVolts = voltage,
            speedKmh = speed,
            engineLoadPct = 21.0 + wave * 38.0,
            throttlePct = 13.5 + wave * 29.0,
            stftPct = sin(tick * 0.35) * 3.9,
            ltftPct = 2.3 + sin(tick * 0.08) * 0.8,
            timingDeg = 9.5 + wave * 18.0,
            mapKpa = (31 + wave * 42).roundToInt(),
            intakeTempC = (26 + sin(tick * 0.05) * 4.0).roundToInt(),
            mafGs = 2.6 + wave * 11.4
        )
    }

    fun readDemoFreezeFrame(profile: VehicleProfile): FreezeFrameSnapshot {
        val sampleDtc = when (profile.id) {
            "ford_focus2" -> "P0420"
            "ford_focus3" -> "P0171"
            "ford_mondeo4" -> "P0128"
            "ford_kuga" -> "P0420"
            "ford_fiesta" -> "P0302"
            else -> "P0171"
        }
        return FreezeFrameSnapshot(
            dtcCode = sampleDtc,
            rpm = 2340,
            coolantTempC = 91,
            speedKmh = 64,
            engineLoadPct = 46.7,
            stftPct = 6.3,
            ltftPct = 8.6,
            mapKpa = 58,
            intakeTempC = 32,
            statusNote = "[DEMO] Стоп-кадр прочитан (${profile.shortName})"
        )
    }

    fun inspectDemo(onLog: (String) -> Unit) {
        onLog("--- [DEMO] Сканирование USB ---")
        onLog("Найдено: /dev/bus/usb/001/002 | VID=0x0483 PID=0x1234 (UCDS Demo)")
        onLog("Соединение открыто! Интерфейсов: 1")
        onLog("  Интерфейс #0: class=255, endpoints=4")
        onLog("    EP #0: addr=0x01 (OUT CAN), maxPkt=64")
        onLog("    EP #1: addr=0x81 (IN CAN), maxPkt=64")
        onLog("    EP #2: addr=0x02 (OUT CTRL), maxPkt=64")
        onLog("    EP #3: addr=0x82 (IN CTRL), maxPkt=64")
        onLog("[DEMO] Тест адаптера завершён успешно.")
    }

    fun clearDemoDtc(
        profile: VehicleProfile,
        targets: List<CanModuleTarget>,
        onLog: (String) -> Unit
    ) {
        onLog("--- [DEMO] Сброс ошибок DTC: ${profile.name} (блоков: ${targets.size}) ---")
        for (target in targets) {
            val txHex = "0x${target.txId.toString(16).uppercase()}"
            onLog("Отправка 14 FF FF -> $txHex (${target.name}, ${target.bus})")
            Thread.sleep(140)
            clearedKeys.add("${profile.id}:${target.txId}")
            onLog("  RX: 54 (OK — ошибки очищены)")
        }
        onLog("[DEMO] Сброс DTC завершён.")
    }

    fun runDemoScan(
        profile: VehicleProfile,
        targets: List<CanModuleTarget>,
        onLog: (String) -> Unit
    ): List<ModuleDtcReport> {
        onLog("[DEMO] Профиль: ${profile.name} (${profile.years})")
        Thread.sleep(160)
        onLog("1. Ping (05 0E) -> 06")
        onLog("2. Version (05 09) -> 07 05 03 01")
        onLog("3. Serial (05 15) -> 4A 1B EF 5A ...")
        onLog("4. Activation -> 20 (OK)")
        onLog("5. CAN-режим активирован (HS-CAN / MS-CAN)")
        Thread.sleep(160)

        onLog("--- Сканирование модулей (${targets.size}) ---")
        val reports = mutableListOf<ModuleDtcReport>()
        val profileMap = demoDtcsByProfile[profile.id].orEmpty()

        for (target in targets) {
            val txHex = "0x${target.txId.toString(16).uppercase()}"
            val rxHex = "0x${target.rxId.toString(16).uppercase()}"
            onLog("Модуль $txHex -> RX $rxHex (${target.name}, ${target.bus})...")
            Thread.sleep(150)

            val key = "${profile.id}:${target.txId}"
            val dtcs = if (key in clearedKeys) emptyList() else profileMap[target.txId].orEmpty()
            val rxHi = "%02X".format((target.rxId ushr 8) and 0xFF)
            val rxLo = "%02X".format(target.rxId and 0xFF)
            val frame = if (dtcs.isEmpty()) {
                "22 0A $rxHi $rxLo 08 02 58 00 00 00 00 00 00"
            } else {
                "22 0A $rxHi $rxLo 08 ${"%02X".format(2 + dtcs.size * 2)} 58 ${"%02X".format(dtcs.size)} ..."
            }
            val note = if (dtcs.isNotEmpty()) "Найдено DTC: ${dtcs.size}" else "Ошибок DTC нет"

            onLog("  RX #1: $frame")
            reports.add(
                ModuleDtcReport(
                    moduleIdHex = txHex,
                    moduleName = target.name,
                    bus = target.bus,
                    dtcCodes = dtcs,
                    rawFrames = listOf(frame),
                    statusNote = note
                )
            )
        }
        return reports
    }
}
