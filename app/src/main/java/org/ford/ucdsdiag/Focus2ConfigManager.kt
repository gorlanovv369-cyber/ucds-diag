package org.ford.ucdsdiag

import java.util.Locale

enum class ConfigBlockGroup(val label: String, val moduleId: Int, val blockTitle: String) {
    GEM_BCM("726-01-01", 0x726, "GEM / BCM (0x726) — Кузовная электроника"),
    IPC_HEC("720-01-01", 0x720, "IPC / HEC (0x720) — Приборная панель")
}

data class Focus2ConfigOption(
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
    fun formatted(): String = "$label:$word1-$word2-$word3"
}

object Focus2ConfigManager {
    val options: List<Focus2ConfigOption> = listOf(
        // === GEM / BCM (0x726) ===
        Focus2ConfigOption(
            id = "gem_autolock",
            title = "Автозапирание дверей при движении",
            subtitle = "Блокировка замков при скорости выше 7 км/ч",
            group = ConfigBlockGroup.GEM_BCM,
            byteIndex = 0,
            bitMask = 0x08,
            defaultEnabled = false
        ),
        Focus2ConfigOption(
            id = "gem_drl",
            title = "Скандинавский свет (ДХО)",
            subtitle = "Автоматический ближний свет при запуске двигателя",
            group = ConfigBlockGroup.GEM_BCM,
            byteIndex = 0,
            bitMask = 0x02,
            defaultEnabled = false
        ),
        Focus2ConfigOption(
            id = "gem_auto_defrost",
            title = "Автообогрев стёкол при холоде",
            subtitle = "Включение обогрева лобового и заднего при t ниже +4 °C",
            group = ConfigBlockGroup.GEM_BCM,
            byteIndex = 1,
            bitMask = 0x20,
            defaultEnabled = true
        ),
        Focus2ConfigOption(
            id = "gem_cruise",
            title = "Круиз-контроль в GEM / BCM",
            subtitle = "Опрос кнопок круиз-контроля на рулевом колесе",
            group = ConfigBlockGroup.GEM_BCM,
            byteIndex = 1,
            bitMask = 0x01,
            defaultEnabled = false
        ),
        Focus2ConfigOption(
            id = "gem_double_lock_horn",
            title = "Сигнал при двойном запирании",
            subtitle = "Короткий гудок клаксона при постановке на охрану",
            group = ConfigBlockGroup.GEM_BCM,
            byteIndex = 2,
            bitMask = 0x10,
            defaultEnabled = false
        ),
        Focus2ConfigOption(
            id = "gem_rear_wiper_rev",
            title = "Задний дворник при включении R",
            subtitle = "Автоматический взмах при работающих передних щётках",
            group = ConfigBlockGroup.GEM_BCM,
            byteIndex = 2,
            bitMask = 0x04,
            defaultEnabled = true
        ),

        // === IPC / HEC (0x720) ===
        Focus2ConfigOption(
            id = "ipc_inst_fuel",
            title = "Мгновенный расход топлива",
            subtitle = "Дополнительный экран расхода (л/100 км и л/ч) в БК",
            group = ConfigBlockGroup.IPC_HEC,
            byteIndex = 0,
            bitMask = 0x10,
            defaultEnabled = true
        ),
        Focus2ConfigOption(
            id = "ipc_radio_rds",
            title = "Радио / треки (RDS) на приборке",
            subtitle = "Дублирование станции и трека с магнитолы на экран IPC",
            group = ConfigBlockGroup.IPC_HEC,
            byteIndex = 0,
            bitMask = 0x40,
            defaultEnabled = true
        ),
        Focus2ConfigOption(
            id = "ipc_snowflake",
            title = "Предупреждение о гололёде",
            subtitle = "Индикация «снежинки» при температуре +4 °C и ниже",
            group = ConfigBlockGroup.IPC_HEC,
            byteIndex = 0,
            bitMask = 0x80,
            defaultEnabled = true
        ),
        Focus2ConfigOption(
            id = "ipc_washer_sensor",
            title = "Датчик уровня омывайки",
            subtitle = "Сообщение о низком уровне жидкости в бачке",
            group = ConfigBlockGroup.IPC_HEC,
            byteIndex = 1,
            bitMask = 0x04,
            defaultEnabled = false
        ),
        Focus2ConfigOption(
            id = "ipc_seatbelt_mute",
            title = "Отключить зуммер ремня",
            subtitle = "Убирает звуковое напоминание о непристёгнутом ремне",
            group = ConfigBlockGroup.IPC_HEC,
            byteIndex = 1,
            bitMask = 0x08,
            defaultEnabled = false
        ),
        Focus2ConfigOption(
            id = "ipc_real_temp",
            title = "Реальная температура ОЖ",
            subtitle = "Отображение стрелки без программного сглаживания на 90 °C",
            group = ConfigBlockGroup.IPC_HEC,
            byteIndex = 2,
            bitMask = 0x01,
            defaultEnabled = false
        ),
        Focus2ConfigOption(
            id = "ipc_dds",
            title = "Контроль давления шин (DDS)",
            subtitle = "Косвенное отслеживание спуска колеса через датчики ABS",
            group = ConfigBlockGroup.IPC_HEC,
            byteIndex = 2,
            bitMask = 0x02,
            defaultEnabled = false
        ),
        Focus2ConfigOption(
            id = "ipc_cruise_icon",
            title = "Индикация круиз-контроля в IPC",
            subtitle = "Включает зелёный значок круиза на приборной панели",
            group = ConfigBlockGroup.IPC_HEC,
            byteIndex = 3,
            bitMask = 0x01,
            defaultEnabled = false
        )
    )

    fun defaultState(): MutableMap<String, Boolean> {
        val map = LinkedHashMap<String, Boolean>()
        for (opt in options) {
            map[opt.id] = opt.defaultEnabled
        }
        return map
    }

    fun buildAsBuiltLine(group: ConfigBlockGroup, state: Map<String, Boolean>): AsBuiltLine {
        val data = IntArray(5) { 0 }
        for (opt in options) {
            if (opt.group == group && state[opt.id] == true) {
                data[opt.byteIndex] = data[opt.byteIndex] or opt.bitMask
            }
        }
        val idHi = (group.moduleId ushr 8) and 0xFF
        val idLo = group.moduleId and 0xFF
        val blockNum = 0x01
        val lineNum = 0x01
        var sum = idHi + idLo + blockNum + lineNum
        for (b in data) {
            sum += (b and 0xFF)
        }
        val checksum = sum and 0xFF

        val w1 = String.format(Locale.US, "%02X%02X", data[0], data[1])
        val w2 = String.format(Locale.US, "%02X%02X", data[2], data[3])
        val w3 = String.format(Locale.US, "%02X%02X", data[4], checksum)
        return AsBuiltLine(group.label, w1, w2, w3)
    }

    fun exportAsBuiltXml(state: Map<String, Boolean>, profileName: String = "Focus2_Restyling_CCC"): String {
        val gem = buildAsBuiltLine(ConfigBlockGroup.GEM_BCM, state)
        val ipc = buildAsBuiltLine(ConfigBlockGroup.IPC_HEC, state)
        return buildString {
            appendLine("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
            appendLine("<ASBUILT>")
            appendLine("  <VEHICLE MODEL=\"Ford Focus 2\" PROFILE=\"$profileName\"/>")
            appendLine("  <BCE_MODULE>")
            appendLine("    <DATA LABEL=\"${gem.label}\">")
            appendLine("      <CODE>${gem.word1}</CODE>")
            appendLine("      <CODE>${gem.word2}</CODE>")
            appendLine("      <CODE>${gem.word3}</CODE>")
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

    fun parseAsBuiltText(text: String): Pair<MutableMap<String, Boolean>, Int> {
        val state = defaultState()
        val parsedLines = mutableMapOf<String, ByteArray>()

        // 1. Разбор XML-формата (<DATA LABEL="726-01-01"><CODE>...</CODE></DATA>)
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

        // 2. Разбор текстового формата (.abt / строчный As-Built: 726-01-01 0102-0304-0506)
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
        for (group in ConfigBlockGroup.values()) {
            val bytes = parsedLines[group.label] ?: continue
            matchedBlocks++
            for (opt in options) {
                if (opt.group == group && opt.byteIndex < bytes.size) {
                    val b = bytes[opt.byteIndex].toInt() and 0xFF
                    state[opt.id] = (b and opt.bitMask) != 0
                }
            }
        }
        return state to matchedBlocks
    }

    fun diffOptions(
        baseline: Map<String, Boolean>,
        current: Map<String, Boolean>
    ): List<Triple<Focus2ConfigOption, Boolean, Boolean>> {
        val result = mutableListOf<Triple<Focus2ConfigOption, Boolean, Boolean>>()
        for (opt in options) {
            val oldVal = baseline[opt.id] ?: opt.defaultEnabled
            val newVal = current[opt.id] ?: opt.defaultEnabled
            if (oldVal != newVal) {
                result.add(Triple(opt, oldVal, newVal))
            }
        }
        return result
    }
}
