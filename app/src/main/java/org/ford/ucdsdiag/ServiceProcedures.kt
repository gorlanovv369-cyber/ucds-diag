package org.ford.ucdsdiag

enum class ServiceCategory(val badge: String, val colorHex: String) {
    READ("ЧТЕНИЕ", "#0277BD"),
    ADAPT("АДАПТАЦИЯ", "#00796B"),
    TEST("ТЕСТ", "#E65100"),
    RESET("СБРОС", "#C62828")
}

data class UdsServiceStep(
    val title: String,
    val commandHex: String,
    val demoResponseHex: String,
    val decodeAscii: Boolean = false
)

data class ServiceProcedure(
    val id: String,
    val title: String,
    val subtitle: String,
    val category: ServiceCategory,
    val targetTxId: Int,
    val targetRxId: Int,
    val bus: CanBusType,
    val isReadOnly: Boolean,
    val safetyNote: String,
    val steps: List<UdsServiceStep>
)

object ServiceProcedures {

    fun forProfile(profile: VehicleProfile): List<ServiceProcedure> {
        val isGeneric = profile.id == "generic_obd2"
        val ipcBus = profile.modules.firstOrNull { it.txId == 0x720 }?.bus ?: CanBusType.HS_CAN
        val pscmTarget = profile.modules.firstOrNull { it.txId == 0x730 }
        val sasTx = pscmTarget?.txId ?: 0x760
        val sasRx = pscmTarget?.rxId ?: 0x768

        val demoPart = when (profile.id) {
            "ford_focus2" -> "7M51-12A650-UC"
            "ford_focus3" -> "BV61-14C204-CP"
            "ford_mondeo4" -> "7G91-12A650-EH"
            "ford_kuga" -> "DV4A-14C204-AB"
            "ford_fiesta" -> "8V21-12A650-EC"
            else -> "OBD2-ECU-2026"
        }
        val demoHw = when (profile.id) {
            "ford_focus2" -> "7M51-12A650-AA"
            "ford_focus3" -> "BV61-12B684-BA"
            "ford_mondeo4" -> "7G91-12A650-AA"
            "ford_kuga" -> "CV6A-12B684-CA"
            "ford_fiesta" -> "8V21-12A650-AA"
            else -> "STD-CAN-HW01"
        }
        val demoVin = when (profile.id) {
            "ford_focus2" -> "X9FPXXEEDP8A12345"
            "ford_focus3" -> "X9FMXXEEBMCA54321"
            "ford_mondeo4" -> "WF0DXXGBBD8K77889"
            "ford_kuga" -> "Z6FAXXESMAEM99001"
            "ford_fiesta" -> "WF0JXXGAJJ9B44556"
            else -> "WAUZZZ8K0BA012345"
        }

        fun toAsciiHex(prefix: String, text: String): String {
            val bytesHex = text.toByteArray(Charsets.US_ASCII).joinToString("") { "%02X".format(it) }
            return prefix + bytesHex
        }

        val list = mutableListOf<ServiceProcedure>()

        // 1. Паспорт ЭБУ (безопасное чтение DID 0x22)
        list.add(
            ServiceProcedure(
                id = "ecu_passport",
                title = "Паспорт ЭБУ двигателя (DID 0x22)",
                subtitle = "Читает VIN, партномер прошивки ПО (для подбора .vbf) и номер железа PCM",
                category = ServiceCategory.READ,
                targetTxId = 0x7E0,
                targetRxId = 0x7E8,
                bus = CanBusType.HS_CAN,
                isReadOnly = true,
                safetyNote = "Безопасное чтение данных (без записи в память).",
                steps = listOf(
                    UdsServiceStep("VIN автомобиля (F190)", "22F190", toAsciiHex("62F190", demoVin), decodeAscii = true),
                    UdsServiceStep("Партномер ПО / калибровки (F188)", "22F188", toAsciiHex("62F188", demoPart), decodeAscii = true),
                    UdsServiceStep("Партномер железа ЭБУ (F113)", "22F113", toAsciiHex("62F113", demoHw), decodeAscii = true),
                    UdsServiceStep("Серийный номер блока (F18C)", "22F18C", toAsciiHex("62F18C", "SN00482917"), decodeAscii = true)
                )
            )
        )

        // 2. Сброс адаптаций KAM (PCM)
        list.add(
            ServiceProcedure(
                id = "pcm_kam_reset",
                title = "Сброс адаптаций двигателя (KAM)",
                subtitle = "Очистка топливных коррекций и таблиц ХХ после чистки дросселя или ремонта",
                category = ServiceCategory.RESET,
                targetTxId = 0x7E0,
                targetRxId = 0x7E8,
                bus = CanBusType.HS_CAN,
                isReadOnly = false,
                safetyNote = "Включи зажигание (положение II), двигатель должен быть ЗАГЛУШЕН.",
                steps = listOf(
                    UdsServiceStep("Расширенная сессия (0x10 03)", "1003", "5003003201F4"),
                    UdsServiceStep("Сброс таблиц KAM (0x31 01 02 02)", "31010202", "7101020200"),
                    UdsServiceStep("Перезагрузка PCM (0x11 01)", "1101", "5101")
                )
            )
        )

        // 3. Инициализация дросселя
        list.add(
            ServiceProcedure(
                id = "pcm_throttle_adapt",
                title = "Адаптация дроссельной заслонки (ETB)",
                subtitle = "Обучение крайних положений электронного дросселя после промывки",
                category = ServiceCategory.ADAPT,
                targetTxId = 0x7E0,
                targetRxId = 0x7E8,
                bus = CanBusType.HS_CAN,
                isReadOnly = false,
                safetyNote = "Зажигание ВКЛ, двигатель ЗАГЛУШЕН, педаль газа не нажимать.",
                steps = listOf(
                    UdsServiceStep("Расширенная сессия (0x10 03)", "1003", "5003003201F4"),
                    UdsServiceStep("Запуск калибровки ETB (0x31 01 02 04)", "31010204", "7101020400"),
                    UdsServiceStep("Проверка статуса (0x31 03 02 04)", "31030204", "7103020400")
                )
            )
        )

        // 4. Сброс адаптаций АКПП / PowerShift
        list.add(
            ServiceProcedure(
                id = "tcm_adapt_reset",
                title = "Сброс адаптаций АКПП / PowerShift",
                subtitle = "Обнуление таблиц переключений и точек схватывания в блоке TCM",
                category = ServiceCategory.ADAPT,
                targetTxId = 0x7E1,
                targetRxId = 0x7E9,
                bus = CanBusType.HS_CAN,
                isReadOnly = false,
                safetyNote = "Селектор в положении P, стояночный тормоз затянут, двигатель ЗАГЛУШЕН.",
                steps = listOf(
                    UdsServiceStep("Расширенная сессия TCM (0x10 03)", "1003", "5003003201F4"),
                    UdsServiceStep("Сброс адаптации TCM (0x31 01 02 02)", "31010202", "7101020200"),
                    UdsServiceStep("Перезагрузка TCM (0x11 01)", "1101", "5101")
                )
            )
        )

        if (!isGeneric) {
            // 5. Тест стрелок и ламп IPC
            list.add(
                ServiceProcedure(
                    id = "ipc_self_test",
                    title = "Тест приборной панели (IPC)",
                    subtitle = "Прогон стрелок тахометра/спидометра и проверка контрольных ламп",
                    category = ServiceCategory.TEST,
                    targetTxId = 0x720,
                    targetRxId = 0x728,
                    bus = ipcBus,
                    isReadOnly = false,
                    safetyNote = "Зажигание ВКЛ. Во время теста все стрелки пройдут от 0 до максимума.",
                    steps = listOf(
                        UdsServiceStep("Расширенная сессия IPC (0x10 03)", "1003", "5003003201F4"),
                        UdsServiceStep("Запуск теста стрелок (0x31 01 01 01)", "31010101", "7101010100"),
                        UdsServiceStep("Завершение теста (0x31 02 01 01)", "31020101", "7102010100")
                    )
                )
            )

            // 6. Прокачка ABS
            list.add(
                ServiceProcedure(
                    id = "abs_bleed",
                    title = "Сервисная прокачка гидроблока ABS",
                    subtitle = "Активация насоса и клапанов ABS для удаления воздуха из контура",
                    category = ServiceCategory.TEST,
                    targetTxId = 0x760,
                    targetRxId = 0x768,
                    bus = CanBusType.HS_CAN,
                    isReadOnly = false,
                    safetyNote = "ВНИМАНИЕ: автомобиль неподвижен, уровень тормозной жидкости MAX, зажигание ВКЛ, двигатель ЗАГЛУШЕН.",
                    steps = listOf(
                        UdsServiceStep("Расширенная сессия ABS (0x10 03)", "1003", "5003003201F4"),
                        UdsServiceStep("Старт прокачки клапанов (0x31 01 03 01)", "31010301", "7101030100"),
                        UdsServiceStep("Проверка завершения (0x31 03 03 01)", "31030301", "7103030100")
                    )
                )
            )

            // 7. Калибровка датчика руля SAS
            list.add(
                ServiceProcedure(
                    id = "sas_calibration",
                    title = "Калибровка датчика угла руля (SAS)",
                    subtitle = "Установка нулевого положения руля после развал-схождения (ошибка C1306)",
                    category = ServiceCategory.ADAPT,
                    targetTxId = sasTx,
                    targetRxId = sasRx,
                    bus = CanBusType.HS_CAN,
                    isReadOnly = false,
                    safetyNote = "Выстави колёса и руль строго прямо. Автомобиль стоит на ровной площадке.",
                    steps = listOf(
                        UdsServiceStep("Расширенная сессия (0x10 03)", "1003", "5003003201F4"),
                        UdsServiceStep("Обнуление угла руля (0x31 01 03 05)", "31010305", "7101030500"),
                        UdsServiceStep("Сохранение калибровки (0x31 03 03 05)", "31030305", "7103030500")
                    )
                )
            )

            // 8. Сброс сервисного интервала масла
            list.add(
                ServiceProcedure(
                    id = "oil_service_reset",
                    title = "Сброс интервала замены масла",
                    subtitle = "Обнуляет счётчик Oil Service / Oil Life в приборной панели",
                    category = ServiceCategory.RESET,
                    targetTxId = 0x7E0,
                    targetRxId = 0x7E8,
                    bus = CanBusType.HS_CAN,
                    isReadOnly = false,
                    safetyNote = "Зажигание ВКЛ, двигатель ЗАГЛУШЕН.",
                    steps = listOf(
                        UdsServiceStep("Расширенная сессия (0x10 03)", "1003", "5003003201F4"),
                        UdsServiceStep("Сброс счётчика масла (0x31 01 02 0A)", "3101020A", "7101020A00")
                    )
                )
            )
        }

        // 9. Перезагрузка блока (ECU Hard Reset)
        list.add(
            ServiceProcedure(
                id = "ecu_hard_reset",
                title = "Перезагрузка ЭБУ двигателя (0x11 01)",
                subtitle = "Программный перезапуск блока PCM без снятия клеммы аккумулятора",
                category = ServiceCategory.RESET,
                targetTxId = 0x7E0,
                targetRxId = 0x7E8,
                bus = CanBusType.HS_CAN,
                isReadOnly = false,
                safetyNote = "Выполняй только на заглушенном двигателе (зажигание ВКЛ).",
                steps = listOf(
                    UdsServiceStep("Hard Reset (0x11 01)", "1101", "5101")
                )
            )
        )

        return list
    }

    fun decodeAsciiFromUds(hexPayload: String, expectedPrefix: String): String? {
        val upper = hexPayload.uppercase()
        val idx = upper.indexOf(expectedPrefix.uppercase())
        if (idx < 0) return null
        val dataHex = upper.substring(idx + expectedPrefix.length)
        if (dataHex.length < 2) return null
        val sb = StringBuilder()
        var pos = 0
        while (pos + 2 <= dataHex.length) {
            val code = dataHex.substring(pos, pos + 2).toIntOrNull(16) ?: break
            if (code in 0x20..0x7E) {
                sb.append(code.toChar())
            }
            pos += 2
        }
        val res = sb.toString().trim()
        return res.ifEmpty { null }
    }

    fun describeNrc(nrcHex: String): String {
        return when (nrcHex.uppercase()) {
            "11" -> "Сервис не поддерживается блоком (0x11)"
            "12" -> "Подфункция не поддерживается (0x12)"
            "13" -> "Неверная длина сообщения (0x13)"
            "22" -> "Условия не соблюдены — проверь зажигание/двигатель (0x22)"
            "31" -> "Запрос вне диапазона / DID отсутствует (0x31)"
            "33" -> "Требуется доступ Security Access 0x27 (0x33)"
            "78" -> "Блок выполняет команду, ожидание (0x78)"
            else -> "Отказ ЭБУ (NRC 0x$nrcHex)"
        }
    }
}
