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
        "P0420" to "Низкая эффективность катализатора (Банк 1)",
        "P0171" to "Слишком бедная топливная смесь (Банк 1)",
        "P0300" to "Множественные пропуски зажигания",
        "P0700" to "Неисправность системы управления АКПП",
        "U0100" to "Потеря связи с блоком управления двигателем (PCM)",
        "U0155" to "Потеря связи с приборной панелью (IPC)",
        "U1900" to "Ошибка шины CAN (сбой связи)",
        "C1288" to "Неисправность цепи датчика давления тормозной системы (ABS)",
        "B1318" to "Низкое напряжение аккумулятора"
    )

    fun describe(code: String): String {
        val desc = descriptions[code.uppercase()]
        return if (desc != null) "$code — $desc" else "$code — неизвестный код"
    }
}

object UcdsEmulator {
    fun readDemoLiveData(tick: Int): LiveDataSnapshot {
        val wave = (sin(tick * 0.25) + 1.0) / 2.0 // 0.0 .. 1.0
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

    fun runDemoScan(onLog: (String) -> Unit): List<ModuleDtcReport> {
        onLog("[DEMO] Запуск протокола UCDS (Ford Focus 2)...")
        Thread.sleep(250)
        onLog("1. Ping (05 0E) -> 20 00")
        onLog("2. Version (05 09) -> 02 07 00")
        onLog("3. Serial (05 15) -> DE M0 20 26")
        onLog("4. Activation -> 20 (OK)")
        onLog("5. CAN-режим активирован (HS-CAN / MS-CAN)")
        Thread.sleep(250)

        val demoResults = listOf(
            ModuleDtcReport(
                moduleIdHex = "0x749",
                moduleName = "MS-CAN Module 0x749",
                bus = CanBusType.MS_CAN,
                dtcCodes = emptyList(),
                rawFrames = listOf("05 00 00 07 49 02 58 00"),
                statusNote = "Ошибок нет"
            ),
            ModuleDtcReport(
                moduleIdHex = "0x720",
                moduleName = "IPC (Приборная панель)",
                bus = CanBusType.MS_CAN,
                dtcCodes = listOf("U1900", "B1318"),
                rawFrames = listOf("05 00 00 07 20 06 58 02 D9 00 93 18"),
                statusNote = "Найдено DTC: 2"
            ),
            ModuleDtcReport(
                moduleIdHex = "0x7E0",
                moduleName = "PCM (Двигатель 1.6 АКПП)",
                bus = CanBusType.HS_CAN,
                dtcCodes = listOf("P0420"),
                rawFrames = listOf("05 00 00 07 E8 04 58 01 04 20"),
                statusNote = "Найдено DTC: 1"
            ),
            ModuleDtcReport(
                moduleIdHex = "0x760",
                moduleName = "ABS",
                bus = CanBusType.HS_CAN,
                dtcCodes = emptyList(),
                rawFrames = listOf("05 00 00 07 68 02 58 00"),
                statusNote = "Ошибок нет"
            ),
            ModuleDtcReport(
                moduleIdHex = "0x726",
                moduleName = "BCM (Модуль кузова)",
                bus = CanBusType.HS_CAN,
                dtcCodes = listOf("U0155"),
                rawFrames = listOf("05 00 00 07 2E 04 58 01 C1 55"),
                statusNote = "Найдено DTC: 1"
            )
        )

        onLog("--- Сканирование модулей (${demoResults.size}) ---")
        for (rep in demoResults) {
            onLog("Модуль ${rep.moduleIdHex} (${rep.moduleName},${rep.bus})...")
            Thread.sleep(300)
            onLog("  RX: ${rep.rawFrames.firstOrNull() ?: "-"}")
        }
        return demoResults
    }
}
