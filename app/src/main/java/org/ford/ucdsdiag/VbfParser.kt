package org.ford.ucdsdiag

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.CRC32

enum class FirmwareFormat {
    FORD_VBF,
    FORD_ASBUILT,
    RAW_BIN
}

data class VbfBlock(
    val index: Int,
    val startAddress: Long,
    val length: Int,
    val expectedCrc16: Int,
    val actualCrc16: Int,
    val crcOk: Boolean
)

data class ParsedFirmwareFile(
    val fileName: String,
    val format: FirmwareFormat,
    val totalBytes: Int,
    val sha256: String,
    val vbfVersion: String? = null,
    val swPartNumber: String? = null,
    val swPartType: String? = null,
    val network: String? = null,
    val ecuAddressHex: String? = null,
    val eraseRegions: List<Pair<Long, Long>> = emptyList(),
    val blocks: List<VbfBlock> = emptyList(),
    val expectedFileCrc32: Long? = null,
    val actualFileCrc32: Long? = null,
    val fileCrcOk: Boolean? = null,
    val asBuiltEntries: List<String> = emptyList(),
    val warnings: List<String> = emptyList()
)

object VbfParser {

    fun parse(fileName: String, data: ByteArray): ParsedFirmwareFile {
        val sha = sha256Hex(data)
        val lowerName = fileName.lowercase(Locale.US)
        val previewLen = minOf(data.size, 4096)
        val previewText = String(data, 0, previewLen, Charsets.ISO_8859_1)

        return when {
            lowerName.endsWith(".vbf") || previewText.contains("vbf_version") -> {
                parseVbf(fileName, data, sha)
            }
            lowerName.endsWith(".ab") || lowerName.endsWith(".abt") || lowerName.endsWith(".xml") ||
                previewText.contains("<ASBUILT", ignoreCase = true) ||
                previewText.contains("<BCE_MODULE", ignoreCase = true) -> {
                parseAsBuilt(fileName, data, sha)
            }
            else -> {
                parseRawBin(fileName, data, sha)
            }
        }
    }

    private fun parseVbf(fileName: String, data: ByteArray, sha: String): ParsedFirmwareFile {
        val warnings = mutableListOf<String>()
        val headerEndIdx = findVbfHeaderEnd(data)
        if (headerEndIdx < 0) {
            warnings.add("Не найден закрывающий символ '}' заголовка VBF — открыт как сырой BIN.")
            return parseRawBin(fileName, data, sha, warnings)
        }

        val headerText = String(data, 0, headerEndIdx + 1, Charsets.ISO_8859_1)
        val cleanedHeader = stripComments(headerText)

        val vbfVersion = Regex("""vbf_version\s*=\s*([0-9.]+)""")
            .find(cleanedHeader)?.groupValues?.get(1)
        val swPartNumber = Regex("""sw_part_number\s*=\s*(?:"([^"]+)"|\{\s*"([^"]+)"|([^;}\r\n]+))""")
            .find(cleanedHeader)?.let { m ->
                (m.groupValues[1].ifEmpty { m.groupValues[2] }.ifEmpty { m.groupValues[3] }).trim()
            }
        val swPartType = Regex("""sw_part_type\s*=\s*([A-Za-z0-9_]+)""")
            .find(cleanedHeader)?.groupValues?.get(1)
        val network = Regex("""network\s*=\s*([A-Za-z0-9_]+)""")
            .find(cleanedHeader)?.groupValues?.get(1)
        val ecuAddressRaw = Regex("""ecu_address\s*=\s*(0x[0-9a-fA-F]+|\d+)""")
            .find(cleanedHeader)?.groupValues?.get(1)
        val ecuAddressHex = ecuAddressRaw?.let { parseHexOrDec(it)?.let { v -> "0x${v.toString(16).uppercase()}" } }

        val expectedFileCrc32 = Regex("""file_checksum\s*=\s*(0x[0-9a-fA-F]+|\d+)""")
            .find(cleanedHeader)?.groupValues?.get(1)?.let { parseHexOrDec(it) }

        val eraseRegions = mutableListOf<Pair<Long, Long>>()
        Regex("""erase\s*=\s*\{(.*?)\}\s*;""", setOf(RegexOption.DOT_MATCHES_ALL))
            .find(cleanedHeader)?.groupValues?.get(1)?.let { eraseBody ->
                Regex("""\{\s*(0x[0-9a-fA-F]+|\d+)\s*,\s*(0x[0-9a-fA-F]+|\d+)\s*\}""")
                    .findAll(eraseBody).forEach { pairMatch ->
                        val start = parseHexOrDec(pairMatch.groupValues[1])
                        val len = parseHexOrDec(pairMatch.groupValues[2])
                        if (start != null && len != null) {
                            eraseRegions.add(start to len)
                        }
                    }
            }

        var offset = headerEndIdx + 1
        // Если редактор добавил перевод строки после '}' и сырое смещение невалидно — аккуратно пропускаем пробельные байты
        if (offset + 10 <= data.size) {
            val probeLen = readUInt32BE(data, offset + 4)
            if (probeLen == 0L || offset + 8L + probeLen + 2L > data.size) {
                var skipped = offset
                while (skipped < data.size && (data[skipped] == 0x0A.toByte() || data[skipped] == 0x0D.toByte() || data[skipped] == 0x20.toByte())) {
                    skipped++
                }
                if (skipped + 10 <= data.size) {
                    val retryLen = readUInt32BE(data, skipped + 4)
                    if (retryLen > 0L && skipped + 8L + retryLen + 2L <= data.size) {
                        offset = skipped
                        warnings.add("Пропущены пробельные символы после заголовка VBF.")
                    }
                }
            }
        }

        val binaryStart = offset
        val blocks = mutableListOf<VbfBlock>()
        val crcDataOnly = CRC32()
        val crcAddrLenData = CRC32()

        var blockIdx = 1
        while (offset + 10 <= data.size) {
            val startAddr = readUInt32BE(data, offset)
            val blockLenLong = readUInt32BE(data, offset + 4)
            if (blockLenLong < 0 || blockLenLong > Int.MAX_VALUE || offset + 8L + blockLenLong + 2L > data.size) {
                warnings.add(
                    "Блок #$blockIdx: некорректная длина ($blockLenLong Б) по смещению 0x${offset.toString(16).uppercase()}."
                )
                break
            }
            val blockLen = blockLenLong.toInt()
            val payloadStart = offset + 8
            val payloadEnd = payloadStart + blockLen
            val payload = data.copyOfRange(payloadStart, payloadEnd)
            val expectedCrc16 = readUInt16BE(data, payloadEnd)
            val actualCrc16 = crc16CcittFalse(payload)

            crcDataOnly.update(payload)
            crcAddrLenData.update(data, offset, 8 + blockLen)

            blocks.add(
                VbfBlock(
                    index = blockIdx++,
                    startAddress = startAddr,
                    length = blockLen,
                    expectedCrc16 = expectedCrc16,
                    actualCrc16 = actualCrc16,
                    crcOk = expectedCrc16 == actualCrc16
                )
            )
            offset = payloadEnd + 2
        }

        if (offset < data.size) {
            warnings.add("После последнего блока осталось ${data.size - offset} неразобранных байт.")
        }
        if (blocks.isEmpty()) {
            warnings.add("В бинарной секции VBF не найдено ни одного валидного блока данных.")
        }

        val crcWholeBin = CRC32().apply {
            if (binaryStart < data.size) update(data, binaryStart, data.size - binaryStart)
        }

        val (actualCrc32, fileCrcOk) = if (expectedFileCrc32 != null) {
            when (expectedFileCrc32) {
                crcDataOnly.value -> crcDataOnly.value to true
                crcWholeBin.value -> crcWholeBin.value to true
                crcAddrLenData.value -> crcAddrLenData.value to true
                else -> crcDataOnly.value to false
            }
        } else {
            crcDataOnly.value to null
        }

        if (fileCrcOk == false) {
            warnings.add(
                "file_checksum не совпал: ожидается 0x%08X, вычислено 0x%08X.".format(
                    expectedFileCrc32,
                    actualCrc32
                )
            )
        }

        return ParsedFirmwareFile(
            fileName = fileName,
            format = FirmwareFormat.FORD_VBF,
            totalBytes = data.size,
            sha256 = sha,
            vbfVersion = vbfVersion,
            swPartNumber = swPartNumber,
            swPartType = swPartType,
            network = network,
            ecuAddressHex = ecuAddressHex,
            eraseRegions = eraseRegions,
            blocks = blocks,
            expectedFileCrc32 = expectedFileCrc32,
            actualFileCrc32 = actualCrc32,
            fileCrcOk = fileCrcOk,
            warnings = warnings
        )
    }

    private fun parseAsBuilt(fileName: String, data: ByteArray, sha: String): ParsedFirmwareFile {
        val text = String(data, Charsets.UTF_8)
        val entries = mutableListOf<String>()

        Regex("""<DATA\s+LABEL="([^"]+)"[^>]*>(.*?)</DATA>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .findAll(text).forEach { m ->
                val label = m.groupValues[1]
                val codes = Regex("""<CODE>([^<]*)</CODE>""", RegexOption.IGNORE_CASE)
                    .findAll(m.groupValues[2])
                    .map { it.groupValues[1].trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString("-")
                entries.add("$label:${codes.ifEmpty { "-" }}")
            }

        if (entries.isEmpty()) {
            text.lines().forEach { line ->
                val trimmed = line.trim()
                if (Regex("""^[0-9A-Fa-f]{3,4}-[0-9A-Fa-f]{2}-[0-9A-Fa-f]{2}""").containsMatchIn(trimmed)) {
                    entries.add(trimmed)
                }
            }
        }

        val warnings = if (entries.isEmpty()) {
            listOf("Строки As-Built (XML/ABT) не распознаны автоматически.")
        } else {
            emptyList()
        }

        return ParsedFirmwareFile(
            fileName = fileName,
            format = FirmwareFormat.FORD_ASBUILT,
            totalBytes = data.size,
            sha256 = sha,
            asBuiltEntries = entries,
            warnings = warnings
        )
    }

    private fun parseRawBin(
        fileName: String,
        data: ByteArray,
        sha: String,
        extraWarnings: List<String> = emptyList()
    ): ParsedFirmwareFile {
        val chunkSize = 4096
        val blocks = mutableListOf<VbfBlock>()
        var offset = 0
        var idx = 1
        while (offset < data.size) {
            val len = minOf(chunkSize, data.size - offset)
            val slice = data.copyOfRange(offset, offset + len)
            val crc = crc16CcittFalse(slice)
            blocks.add(
                VbfBlock(
                    index = idx++,
                    startAddress = offset.toLong(),
                    length = len,
                    expectedCrc16 = crc,
                    actualCrc16 = crc,
                    crcOk = true
                )
            )
            offset += len
        }

        return ParsedFirmwareFile(
            fileName = fileName,
            format = FirmwareFormat.RAW_BIN,
            totalBytes = data.size,
            sha256 = sha,
            blocks = blocks,
            warnings = extraWarnings
        )
    }

    fun createDemoFocus2Vbf(): Pair<String, ByteArray> {
        val block1Payload = ByteArray(1024) { ((it * 37 + 0x5A) and 0xFF).toByte() }
        val block2Payload = ByteArray(512) { ((it * 19 + 0xA3) and 0xFF).toByte() }

        val crc32 = CRC32().apply {
            update(block1Payload)
            update(block2Payload)
        }.value

        val header = buildString {
            append("vbf_version = 2.2;\n")
            append("header {\n")
            append("    // Тестовая калибровка Ford Focus 2 1.6 AT (SIM28/29 Demo)\n")
            append("    sw_part_number = \"7M51-12A650-UC\";\n")
            append("    sw_part_type = EXE;\n")
            append("    network = CAN_HS;\n")
            append("    ecu_address = 0x7E0;\n")
            append("    frame_format = CAN_STANDARD;\n")
            append("    erase = { { 0x00010000, 0x00000400 }, { 0x00020000, 0x00000200 } };\n")
            append(String.format(Locale.US, "    file_checksum = 0x%08X;\n", crc32))
            append("}")
        }

        val out = ByteArrayOutputStream()
        out.write(header.toByteArray(Charsets.ISO_8859_1))
        writeVbfBlock(out, 0x00010000L, block1Payload)
        writeVbfBlock(out, 0x00020000L, block2Payload)
        return "7M51-12A650-UC_Focus2_Demo.vbf" to out.toByteArray()
    }

    private fun writeVbfBlock(out: ByteArrayOutputStream, addr: Long, payload: ByteArray) {
        writeUInt32BE(out, addr)
        writeUInt32BE(out, payload.size.toLong())
        out.write(payload)
        val crc16 = crc16CcittFalse(payload)
        out.write((crc16 ushr 8) and 0xFF)
        out.write(crc16 and 0xFF)
    }

    private fun writeUInt32BE(out: ByteArrayOutputStream, value: Long) {
        out.write(((value ushr 24) and 0xFFL).toInt())
        out.write(((value ushr 16) and 0xFFL).toInt())
        out.write(((value ushr 8) and 0xFFL).toInt())
        out.write((value and 0xFFL).toInt())
    }

    private fun findVbfHeaderEnd(data: ByteArray): Int {
        val limit = minOf(data.size, 65536)
        var i = 0
        var depth = 0
        var started = false
        var inString = false
        var inLineComment = false
        var inBlockComment = false

        while (i < limit) {
            val c = data[i].toInt() and 0xFF
            val next = if (i + 1 < limit) data[i + 1].toInt() and 0xFF else -1

            if (inLineComment) {
                if (c == '\n'.code) inLineComment = false
                i++
                continue
            }
            if (inBlockComment) {
                if (c == '*'.code && next == '/'.code) {
                    inBlockComment = false
                    i += 2
                    continue
                }
                i++
                continue
            }
            if (inString) {
                if (c == '\\'.code && next != -1) {
                    i += 2
                    continue
                }
                if (c == '"'.code) inString = false
                i++
                continue
            }

            if (c == '/'.code && next == '/'.code) {
                inLineComment = true
                i += 2
                continue
            }
            if (c == '/'.code && next == '*'.code) {
                inBlockComment = true
                i += 2
                continue
            }
            if (c == '"'.code) {
                inString = true
                i++
                continue
            }
            if (c == '{'.code) {
                depth++
                started = true
            } else if (c == '}'.code && started) {
                depth--
                if (depth == 0) return i
            }
            i++
        }
        return -1
    }

    private fun stripComments(src: String): String {
        val noBlock = src.replace(Regex("""/\*.*?\*/""", setOf(RegexOption.DOT_MATCHES_ALL)), "")
        return noBlock.replace(Regex("""//[^\r\n]*"""), "")
    }

    private fun parseHexOrDec(raw: String): Long? {
        val s = raw.trim()
        return try {
            if (s.startsWith("0x", ignoreCase = true)) {
                s.substring(2).toLong(16)
            } else {
                s.toLong(10)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun readUInt32BE(data: ByteArray, pos: Int): Long {
        return ((data[pos].toLong() and 0xFFL) shl 24) or
            ((data[pos + 1].toLong() and 0xFFL) shl 16) or
            ((data[pos + 2].toLong() and 0xFFL) shl 8) or
            (data[pos + 3].toLong() and 0xFFL)
    }

    private fun readUInt16BE(data: ByteArray, pos: Int): Int {
        return ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)
    }

    fun crc16CcittFalse(data: ByteArray): Int {
        var crc = 0xFFFF
        for (b in data) {
            crc = crc xor ((b.toInt() and 0xFF) shl 8)
            for (bit in 0 until 8) {
                crc = if ((crc and 0x8000) != 0) {
                    ((crc shl 1) xor 0x1021) and 0xFFFF
                } else {
                    (crc shl 1) and 0xFFFF
                }
            }
        }
        return crc and 0xFFFF
    }

    private fun sha256Hex(data: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(data)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
