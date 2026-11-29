package org.ford.ucdsdiag

import java.util.Locale

enum class ConfigBlockGroup(val label: String, val moduleId: Int, val blockTitle: String) {
    BCM("726-01-01", 0x726, "BCM / GEM (0x726) — Кузовная электроника"),
    IPC("720-01-01", 0x720, "IPC (0x720) — Приборная панель")
}

data class VehicleConfigOption(
    val id: String,
    val title: String,
    val subtitle: String,
    val group: ConfigBlockGroup,
    val byteIndex: Int,
    val bitMask: Int,
    val defaultEnabled: Boolean
)

data class AsBuiltLine(
    val label: String,
    val word1: String,
    val word2: String,
    val word3: String
) {
    fun formatted(): String = "$label: $word1-$word2-$word3"
}

object VehicleConfigManager {
    private val optionsByProfile: Map<String, List<VehicleConfigOption>> = mapOf(
        "ford_focus2" to listOf(
            VehicleConfigOption("f2_autolock", "Автозапирание дверей при движении", "Блокировка замков при скорости выше 7 км/ч", ConfigBlockGroup.BCM, 0, 0x08, false),
            VehicleConfigOption("f2_drl", "Скандинавский свет (ДХО)", "Автоматический ближний свет при запуске двигателя", ConfigBlockGroup.BCM, 0, 0x02, false),
            VehicleConfigOption("f2_defrost", "Автообогрев стёкол при холоде", "Включение обогрева лобового и заднего при t ниже +4 °C", ConfigBlockGroup.BCM, 1, 0x20, true),
            VehicleConfigOption("f2_cruise", "Круиз-контроль в GEM / BCM", "Опрос кнопок круиз-контроля на рулевом колесе", ConfigBlockGroup.BCM, 1, 0x01, false),
            VehicleConfigOption("f2_horn", "Сигнал при двойном запирании", "Короткий гудок клаксона при постановке на охрану", ConfigBlockGroup.BCM, 2, 0x10, false),
            VehicleConfigOption("f2_rear_wiper", "Задний дворник при включении R", "Автоматический взмах при работающих передних щётках", ConfigBlockGroup.BCM, 2, 0x04, true),
            VehicleConfigOption("f2_inst_fuel", "Мгновенный расход топлива", "Дополнительный экран расхода (л/100 км и л/ч) в БК", ConfigBlockGroup.IPC, 0, 0x10, true),
            VehicleConfigOption("f2_rds", "Радио / треки (RDS) на приборке", "Дублирование станции и трека с магнитолы на экран IPC", ConfigBlockGroup.IPC, 0, 0x40, true),
            VehicleConfigOption("f2_snow", "Предупреждение о гололёде", "Индикация «снежинки» при температуре +4 °C и ниже", ConfigBlockGroup.IPC, 0, 0x80, true),
            VehicleConfigOption("f2_washer", "Датчик уровня омывайки", "Сообщение о низком уровне жидкости в бачке", ConfigBlockGroup.IPC, 1, 0x04, false),
            VehicleConfigOption("f2_seatbelt", "Отключить зуммер ремня", "Убирает звуковое напоминание о непристёгнутом ремне", ConfigBlockGroup.IPC, 1, 0x08, false),
            VehicleConfigOption("f2_real_temp", "Реальная температура ОЖ", "Отображение стрелки без программного сглаживания на 90 °C", ConfigBlockGroup.IPC, 2, 0x01, false),
            VehicleConfigOption("f2_dds", "Контроль давления шин (DDS)", "Косвенное отслеживание спуска колеса через датчики ABS", ConfigBlockGroup.IPC, 2, 0x02, false),
            VehicleConfigOption("f2_cruise_ipc", "Индикация круиз-контроля в IPC", "Включает зелёный значок круиза на приборной панели", ConfigBlockGroup.IPC, 3, 0x01, false)
        ),
        "ford_focus3" to listOf(
            VehicleConfigOption("f3_autolock", "Автозапирание дверей в движении", "Запирание замков при наборе скорости выше 15 км/ч", ConfigBlockGroup.BCM, 0, 0x08, false),
            VehicleConfigOption("f3_drl", "Дневные ходовые огни (ДХО)", "Активация скандинавского света / LED ДХО", ConfigBlockGroup.BCM, 0, 0x02, true),
            VehicleConfigOption("f3_mirrors", "Автоскладывание зеркал", "Складывание зеркал при постановке на охрану", ConfigBlockGroup.BCM, 1, 0x10, false),
            VehicleConfigOption("f3_fog_strobe", "Стробоскопы (ПТФ + дальний)", "Отключение ПТФ при моргании дальним светом", ConfigBlockGroup.BCM, 1, 0x04, false),
            VehicleConfigOption("f3_cruise", "Круиз-контроль и ограничитель (ASL)", "Активация кнопок круиза и лимитера скорости", ConfigBlockGroup.BCM, 2, 0x01, false),
            VehicleConfigOption("f3_dds", "Контроль давления шин (DDS)", "Отслеживание спуска колеса по датчикам ABS", ConfigBlockGroup.IPC, 0, 0x02, false),
            VehicleConfigOption("f3_hla", "Помощь при трогании в гору (HLA)", "Удержание тормоза на подъёме в течение 2 секунд", ConfigBlockGroup.IPC, 0, 0x04, true),
            VehicleConfigOption("f3_dig_speed", "Цифровой спидометр в БК", "Вывод крупной цифровой скорости на экран приборки", ConfigBlockGroup.IPC, 1, 0x01, true),
            VehicleConfigOption("f3_eco", "Меню Ford EcoMode", "Подсказки по переключению и экономичному вождению", ConfigBlockGroup.IPC, 1, 0x08, true),
            VehicleConfigOption("f3_seatbelt", "Отключить зуммер ремня", "Убирает звуковой сигнал непристёгнутого ремня", ConfigBlockGroup.IPC, 2, 0x08, false)
        ),
        "ford_mondeo4" to listOf(
            VehicleConfigOption("m4_autolock", "Автозапирание дверей при движении", "Блокировка замков при старте движения", ConfigBlockGroup.BCM, 0, 0x08, false),
            VehicleConfigOption("m4_drl", "Скандинавский свет (ДХО)", "Автоматический ближний свет при запуске", ConfigBlockGroup.BCM, 0, 0x02, false),
            VehicleConfigOption("m4_defrost", "Автообогрев стёкол в холод", "Включение обогревов при температуре ниже +4 °C", ConfigBlockGroup.BCM, 1, 0x20, true),
            VehicleConfigOption("m4_cruise", "Круиз-контроль в BCMii", "Активация круиза и кнопок на руле", ConfigBlockGroup.BCM, 1, 0x01, true),
            VehicleConfigOption("m4_park", "Визуализация парктроников (Convers+)", "Отображение машинки с зонами парковки на Convers+", ConfigBlockGroup.IPC, 0, 0x10, true),
            VehicleConfigOption("m4_inst_fuel", "Мгновенный расход на Convers+", "Отображение текущего расхода топлива", ConfigBlockGroup.IPC, 0, 0x20, true),
            VehicleConfigOption("m4_dds", "Контроль давления шин (DDS)", "Активация контроля давления через ABS", ConfigBlockGroup.IPC, 1, 0x02, false),
            VehicleConfigOption("m4_seatbelt", "Отключить зуммер ремня", "Отключение звукового сигнала ремня безопасности", ConfigBlockGroup.IPC, 1, 0x08, false)
        ),
        "ford_kuga" to listOf(
            VehicleConfigOption("kg_autolock", "Автозапирание дверей", "Автоматическая блокировка при наборе скорости", ConfigBlockGroup.BCM, 0, 0x08, false),
            VehicleConfigOption("kg_drl", "Дневные ходовые огни (ДХО)", "Включение ДХО при запуске двигателя", ConfigBlockGroup.BCM, 0, 0x02, true),
            VehicleConfigOption("kg_mirrors", "Автоскладывание зеркал", "Складывание при закрытии автомобиля", ConfigBlockGroup.BCM, 1, 0x10, false),
            VehicleConfigOption("kg_cruise", "Круиз-контроль", "Активация штатного круиз-контроля", ConfigBlockGroup.BCM, 1, 0x01, true),
            VehicleConfigOption("kg_awd_screen", "Экран распределения момента AWD", "Показывает тягу по осям на приборной панели", ConfigBlockGroup.IPC, 0, 0x10, true),
            VehicleConfigOption("kg_dig_speed", "Цифровой спидометр", "Крупное отображение скорости в БК", ConfigBlockGroup.IPC, 0, 0x20, true),
            VehicleConfigOption("kg_dds", "Контроль давления шин (DDS)", "Мониторинг давления шин через датчики ABS", ConfigBlockGroup.IPC, 1, 0x02, false),
            VehicleConfigOption("kg_seatbelt", "Отключить зуммер ремня", "Убирает звуковое напоминание о ремне", ConfigBlockGroup.IPC, 1, 0x08, false)
        ),
        "ford_fiesta" to listOf(
            VehicleConfigOption("fi_autolock", "Автозапирание дверей", "Блокировка дверей при начале движения", ConfigBlockGroup.BCM, 0, 0x08, false),
            VehicleConfigOption("fi_drl", "Скандинавский свет (ДХО)", "Автоматическое включение ДХО / ближнего света", ConfigBlockGroup.BCM, 0, 0x02, false),
            VehicleConfigOption("fi_cruise", "Круиз-контроль", "Поддержка кнопок круиз-контроля", ConfigBlockGroup.BCM, 1, 0x01, false),
            VehicleConfigOption("fi_inst_fuel", "Мгновенный расход в БК", "Дополнительный экран расхода топлива", ConfigBlockGroup.IPC, 0, 0x10, true),
            VehicleConfigOption("fi_dds", "Контроль давления шин (DDS)", "Отслеживание спуска колеса через ABS", ConfigBlockGroup.IPC, 1, 0x02, false),
            VehicleConfigOption("fi_seatbelt", "Отключить зуммер ремня", "Отключение звукового предупреждения о ремне", ConfigBlockGroup.IPC, 1, 0x08, false)
        ),
        "generic_obd2" to emptyList()
    )

    fun optionsForProfile(profileId: String): List<VehicleConfigOption> {
        return optionsByProfile[profileId].orEmpty()
    }

    fun defaultState(profileId: String): MutableMap<String, Boolean> {
        val map = LinkedHashMap<String, Boolean>()
        for (opt in optionsForProfile(profileId)) {
            map[opt.id] = opt.defaultEnabled
        }
        return map
    }

    fun buildAsBuiltLine(profileId: String, group: ConfigBlockGroup, state: Map<String, Boolean>): AsBuiltLine {
        val data = IntArray(5) { 0 }
        for (opt in optionsForProfile(profileId)) {
            if (opt.group == group && state[opt.id] == true) {
                data[opt.byteIndex] = data[opt.byteIndex] or opt.bitMask
            }
        }
        val idHi = (group.moduleId ushr 8) and 0xFF
        val idLo = group.moduleId and 0xFF
        var sum = idHi + idLo + 0x01 + 0x01
        for (b in data) {
            sum += (b and 0xFF)
        }
        val checksum = sum and 0xFF

        val w1 = String.format(Locale.US, "%02X%02X", data[0], data[1])
        val w2 = String.format(Locale.US, "%02X%02X", data[2], data[3])
        val w3 = String.format(Locale.US, "%02X%02X", data[4], checksum)
        return AsBuiltLine(group.label, w1, w2, w3)
    }

    fun exportAsBuiltXml(profile: VehicleProfile, state: Map<String, Boolean>, tag: String = "CCC_Config"): String {
        val bcm = buildAsBuiltLine(profile.id, ConfigBlockGroup.BCM, state)
        val ipc = buildAsBuiltLine(profile.id, ConfigBlockGroup.IPC, state)
        return buildString {
            appendLine("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
            appendLine("<ASBUILT>")
            appendLine("  <VEHICLE MODEL=\"${profile.name}\" PROFILE_ID=\"${profile.id}\" TAG=\"$tag\"/>")
            appendLine("  <BCE_MODULE>")
            appendLine("    <DATA LABEL=\"${bcm.label}\">")
            appendLine("      <CODE>${bcm.word1}</CODE>")
            appendLine("      <CODE>${bcm.word2}</CODE>")
            appendLine("      <CODE>${bcm.word3}</CODE>")
            appendLine("    </DATA>")
            appendLine("    <DATA LABEL=\"${ipc.label}\">")
            appendLine("      <CODE>${ipc.word1}</CODE>")
            appendLine("      <CODE>${ipc.word2}</CODE>")
            appendLine("      <CODE>${ipc.word3}</CODE>")
            appendLine("    </DATA>")
            appendLine("  </BCE_MODULE>")
            appendLine("</ASBUILT>")
        }
    }

    fun parseAsBuiltText(profileId: String, text: String): Pair<MutableMap<String, Boolean>, Int> {
        val state = defaultState(profileId)
        val parsedLines = mutableMapOf<String, ByteArray>()

        Regex(
            """<DATA\s+LABEL="([^"]+)"[^>]*>(.*?)</DATA>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        ).findAll(text).forEach { m ->
            val label = m.groupValues[1].trim().uppercase(Locale.US)
            val hex = Regex("""<CODE>([^<]*)</CODE>""", RegexOption.IGNORE_CASE)
                .findAll(m.groupValues[2])
                .joinToString("") { it.groupValues[1].replace(Regex("[^0-9A-Fa-f]"), "") }
            if (hex.length >= 8) {
                parsedLines[label] = hex.take(10).chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            }
        }

        if (parsedLines.isEmpty()) {
            text.lines().forEach { line ->
                val m = Regex("""(726-01-01|720-01-01)\s*[:=\s]\s*([0-9A-Fa-f\-\s]+)""")
                    .find(line.trim())
                if (m != null) {
                    val label = m.groupValues[1].uppercase(Locale.US)
                    val hex = m.groupValues[2].replace(Regex("[^0-9A-Fa-f]"), "")
                    if (hex.length >= 8) {
                        parsedLines[label] = hex.take(10).chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                    }
                }
            }
        }

        var matchedBlocks = 0
        val opts = optionsForProfile(profileId)
        for (group in ConfigBlockGroup.values()) {
            val bytes = parsedLines[group.label] ?: continue
            matchedBlocks++
            for (opt in opts) {
                if (opt.group == group && opt.byteIndex < bytes.size) {
                    val b = bytes[opt.byteIndex].toInt() and 0xFF
                    state[opt.id] = (b and opt.bitMask) != 0
                }
            }
        }
        return state to matchedBlocks
    }

    fun diffOptions(
        profileId: String,
        baseline: Map<String, Boolean>,
        current: Map<String, Boolean>
    ): List<Triple<VehicleConfigOption, Boolean, Boolean>> {
        val result = mutableListOf<Triple<VehicleConfigOption, Boolean, Boolean>>()
        for (opt in optionsForProfile(profileId)) {
            val oldVal = baseline[opt.id] ?: opt.defaultEnabled
            val newVal = current[opt.id] ?: opt.defaultEnabled
            if (oldVal != newVal) {
                result.add(Triple(opt, oldVal, newVal))
            }
        }
        return result
    }
}
