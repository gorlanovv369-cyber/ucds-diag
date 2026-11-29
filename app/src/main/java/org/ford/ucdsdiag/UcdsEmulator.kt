package org.ford.ucdsdiag

import kotlin.math.roundToInt
import kotlin.math.sin

data class LiveDataSnapshot(
    val rpm: Int,
    val coolantTempC: Int,
    val batteryVolts: Double,
    val speedKmh: Int
)

object DtcDictionary {
    private val descriptions = mapOf(
        // === Двигатель 1.6 (PCM) ===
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
        "P0300" to "Множественные/случайные пропуски зажигания",
        "P0301" to "Пропуски зажигания в цилиндре 1",
        "P0302" to "Пропуски зажигания в цилиндре 2",
        "P0303" to "Пропуски зажигания в цилиндре 3",
        "P0304" to "Пропуски зажигания в цилиндре 4",
        "P0325" to "Неисправность цепи датчика детонации",
        "P0335" to "Неисправность цепи датчика положения коленвала (CKP)",
        "P0340" to "Неисправность цепи датчика положения распредвала (CMP)",
        "P0420" to "Низкая эффективность катализатора (Банк 1)",
        "P0443" to "Неисправность цепи клапана продувки адсорбера (EVAP)",
        "P0500" to "Неисправность датчика скорости автомобиля (VSS)",
        "P0505" to "Неисправность системы регулировки холостого хода",
        "P0507" to "Обороты холостого хода выше нормы",
        "P2110" to "Электронный дроссель — принудительное ограничение оборотов",
        "P2119" to "Заклинивание / ошибка возврата дроссельной заслонки",
        "P2135" to "Несовпадение сигналов датчиков положения дросселя (TPS A/B)",

        // === АКПП 4F27E (TCM / PCM) ===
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
        "P0962" to "Низкое напряжение цепи соленоида давления (EPC)",

        // === ABS / ESP (ATE Mk60) ===
        "C1095" to "Неисправность цепи мотора гидронасоса ABS",
        "C1145" to "Неисправность датчика скорости переднего правого колеса",
        "C1155" to "Неисправность датчика скорости переднего левого колеса",
        "C1165" to "Неисправность датчика скорости заднего правого колеса",
        "C1175" to "Неисправность датчика скорости заднего левого колеса",
        "C1288" to "Неисправность датчика давления тормозной системы (блок ABS)",
        "C1306" to "Датчик угла поворота руля не откалиброван",
        "C1956" to "Ошибка цепи датчика угла поворота руля (SAS)",

        // === Приборная панель (IPC), шина CAN и иммобилайзер (PATS) ===
        "U0100" to "Потеря связи с блоком управления двигателем (PCM)",
        "U0121" to "Потеря связи с блоком ABS/ESP",
        "U0140" to "Потеря связи с модулем кузова (GEM/BCM)",
        "U0155" to "Потеря связи с приборной панелью (IPC)",
        "U1900" to "Ошибка шины CAN (частая причина — микротрещины пайки разъёма IPC)",
        "B2575" to "DDM: цепь выключателя/подсветки управления зеркалами или дверью водителя",
        "P20D9" to "DDM: внутренний статус цепи привода стеклоподъёмника/замка двери водителя",
        "U2023" to "Ошибка, полученная от внешнего узла по шине CAN",
        "U2510" to "Неверные данные шины CAN для иммобилайзера (PATS)",
        "B1317" to "Высокое напряжение аккумулятора",
        "B1318" to "Низкое напряжение аккумулятора",
        "B1600" to "Нет сигнала от чипа ключа зажигания (PATS)",
        "B1601" to "Незапрограммированный ключ зажигания (PATS)",
        "B1602" to "Частично прочитан код ключа зажигания (PATS)",
        "B1681" to "Нет сигнала от антенны иммобилайзера (PATS)",
        "B2139" to "Несовпадение синхронизации данных PATS (PCM <-> IPC)"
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
    @Volatile
    private var demoDtcsCleared = false

    fun sendDemoHex(hexClean: String, isCtrl: Boolean): String {
        val upper = hexClean.uppercase()
        Thread.sleep(120)
        return if (isCtrl) {
            when (upper) {
                "050E" -> "20 00 (Pong OK)"
                "0509" -> "02 07 00 (FW v2.7.0)"
                "0515" -> "DE M0 20 26 (Serial Demo)"
                else -> "20 00 (DEMO CTRL ACK)"
            }
        } else {
            when {
                upper.startsWith("050B") -> "14 (HS-CAN Filter OK)"
                upper.startsWith("050C") -> "14 (MS-CAN Filter OK)"
                upper.startsWith("05CA") -> "05 00 00 07 49 02 58 00"
                else -> "05 00 00 07 E8 03 7F 00 11 (DEMO CAN)"
            }
        }
    }

    fun readDemoLiveData(tick: Int): LiveDataSnapshot {
        val wave = (sin(tick * 0.25) + 1.0) / 2.0
        val rpm = (780 + wave * 1850).roundToInt()
        val coolant = (88 + sin(tick * 0.1) * 3.0).roundToInt()
        val voltage = 14.1 + sin(tick * 0.2) * 0.2
        val speed = (wave * 62).roundToInt()
        return LiveDataSnapshot(
            rpm = rpm,
            coolantTempC = coolant,
            batteryVolts = voltage,
            speedKmh = speed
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

    fun clearDemoDtc(onLog: (String) -> Unit) {
        onLog("--- [DEMO] Сброс ошибок DTC (Service 0x14) ---")
        val modules = listOf(
            "0x749 (MS-CAN Module 0x749)",
            "0x720 (IPC Приборная панель)",
            "0x7E0 (PCM Двигатель 1.6 АКПП)",
            "0x760 (ABS)",
            "0x726 (BCM Модуль кузова)"
        )
        for (mod in modules) {
            onLog("Отправка 14 FF FF -> $mod")
            Thread.sleep(250)
            onLog("  RX: 54 (OK — ошибки очищены)")
        }
        demoDtcsCleared = true
        onLog("[DEMO] Все ошибки DTC успешно сброшены!")
    }

    fun runDemoScan(onLog: (String) -> Unit): List<ModuleDtcReport> {
        onLog("[DEMO] Запуск протокола UCDS (Ford Focus 2)...")
        Thread.sleep(250)
        onLog("1. Ping (05 0E) -> 20 00")
        onLog("2. Version (05 09) -> 02 07 00")
        onLog("3. Serial (05 15) -> DE M0 20 26")
        onLog("4. Activation -> 20 (OK)")
        onLog("5. CAN-режим активирован (HS-CAN / MS-CAN)")
        Thread.sleep(250)

        val demoResults = if (demoDtcsCleared) {
            listOf(
                ModuleDtcReport("0x749", "MS-CAN Module 0x749", CanBusType.MS_CAN, emptyList(), listOf("05 00 00 07 49 02 58 00"), "Ошибок нет"),
                ModuleDtcReport("0x720", "IPC (Приборная панель)", CanBusType.MS_CAN, emptyList(), listOf("05 00 00 07 20 02 58 00"), "Ошибок нет"),
                ModuleDtcReport("0x7E0", "PCM (Двигатель 1.6 АКПП)", CanBusType.HS_CAN, emptyList(), listOf("05 00 00 07 E8 02 58 00"), "Ошибок нет"),
                ModuleDtcReport("0x760", "ABS", CanBusType.HS_CAN, emptyList(), listOf("05 00 00 07 68 02 58 00"), "Ошибок нет"),
                ModuleDtcReport("0x726", "BCM (Модуль кузова)", CanBusType.HS_CAN, emptyList(), listOf("05 00 00 07 2E 02 58 00"), "Ошибок нет")
            )
        } else {
            listOf(
                ModuleDtcReport("0x749", "MS-CAN Module 0x749", CanBusType.MS_CAN, emptyList(), listOf("05 00 00 07 49 02 58 00"), "Ошибок нет"),
                ModuleDtcReport("0x720", "IPC (Приборная панель)", CanBusType.MS_CAN, listOf("U1900", "B1318"), listOf("05 00 00 07 20 06 58 02 D9 00 93 18"), "Найдено DTC: 2"),
                ModuleDtcReport("0x7E0", "PCM (Двигатель 1.6 АКПП)", CanBusType.HS_CAN, listOf("P0420", "P2119"), listOf("05 00 00 07 E8 06 58 02 04 20 21 19"), "Найдено DTC: 2"),
                ModuleDtcReport("0x760", "ABS", CanBusType.HS_CAN, listOf("C1288"), listOf("05 00 00 07 68 04 58 01 52 88"), "Найдено DTC: 1"),
                ModuleDtcReport("0x726", "BCM (Модуль кузова)", CanBusType.HS_CAN, listOf("U0155"), listOf("05 00 00 07 2E 04 58 01 C1 55"), "Найдено DTC: 1")
            )
        }

        onLog("--- Сканирование модулей (${demoResults.size}) ---")
        for (rep in demoResults) {
            onLog("Модуль ${rep.moduleIdHex} (${rep.moduleName}, ${rep.bus})...")
            Thread.sleep(300)
            onLog("  RX: ${rep.rawFrames.firstOrNull() ?: "-"}")
        }
        return demoResults
    }
}
