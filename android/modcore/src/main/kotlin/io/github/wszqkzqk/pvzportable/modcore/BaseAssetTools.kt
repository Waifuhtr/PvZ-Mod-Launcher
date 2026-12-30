package io.github.wszqkzqk.pvzportable.modcore

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

object BaseAssetTools {
    fun hasValidBaseAssets(baseDir: File): Boolean {
        val pak = File(baseDir, "main.pak")
        val props = File(baseDir, "properties")
        return pak.isFile && props.isDirectory
    }

    /**
     * Kotlin port of scripts/make-compat-overrides.py:
     * Reads properties/LawnStrings.txt directly from XOR-0xF7 main.pak and generates
     * properties/pvz-portable.xml when Steam 1.2.0.1096 / localized GOTY keys are detected.
     */
    fun generateCompatOverridesIfNeeded(baseDir: File, force: Boolean = false): Result<Int> {
        val pakFile = File(baseDir, "main.pak")
        val outXml = File(baseDir, "properties/pvz-portable.xml")
        if (!pakFile.isFile) return Result.failure(IllegalStateException("main.pak bulunamadı"))
        if (outXml.exists() && !force) return Result.success(0)

        return runCatching {
            val strings = loadStringsFromPak(pakFile)
            val required = listOf("RESTART_LEVEL_BUTTON", "NOT_ENCOUNTERED_YET_DESCRIPTION", "CRAZY_DAVE_1700")
            if (required.any { it !in strings }) {
                // Already 1.2.0.1073 EN or doesn't require override
                return@runCatching 0
            }
            val overrides = buildOverrides(strings)
            if (overrides.isEmpty()) return@runCatching 0
            outXml.parentFile?.mkdirs()
            val sb = StringBuilder("<Properties>\n")
            for ((k, v) in overrides) {
                sb.append("    <String id=\"").append(k).append("\">")
                    .append(encodeXmlValue(v)).append("</String>\n")
            }
            sb.append("</Properties>\n")
            outXml.writeText(sb.toString(), Charsets.UTF_8)
            overrides.size
        }
    }

    private fun readXor(raf: RandomAccessFile, size: Int): ByteArray {
        val buf = ByteArray(size)
        raf.readFully(buf)
        for (i in buf.indices) buf[i] = (buf[i].toInt() xor 0xF7).toByte()
        return buf
    }

    private fun loadStringsFromPak(pakFile: File): Map<String, String> {
        RandomAccessFile(pakFile, "r").use { raf ->
            val sig = readXor(raf, 4)
            require(sig.contentEquals(byteArrayOf(0xC0.toByte(), 0x4A, 0xC0.toByte(), 0xBA.toByte()))) {
                "Geçersiz main.pak imzası"
            }
            val ver = ByteBuffer.wrap(readXor(raf, 4)).order(ByteOrder.LITTLE_ENDIAN).int
            require(ver == 0) { "Desteklenmeyen main.pak sürümü: $ver" }

            val records = mutableMapOf<String, Pair<Long, Int>>()
            var dataOffset = 0L
            while (true) {
                val flags = readXor(raf, 1)[0].toInt() and 0xFF
                if ((flags and 0x80) != 0) break
                val nameWidth = readXor(raf, 1)[0].toInt() and 0xFF
                val name = String(readXor(raf, nameWidth), Charsets.UTF_8).replace('\\', '/').lowercase()
                val size = ByteBuffer.wrap(readXor(raf, 4)).order(ByteOrder.LITTLE_ENDIAN).int
                readXor(raf, 8) // timestamp
                records[name] = dataOffset to size
                dataOffset += size
            }
            val entry = records["properties/lawnstrings.txt"]
                ?: error("main.pak içinde properties/LawnStrings.txt bulunamadı")
            raf.seek(raf.filePointer + entry.first)
            val rawBytes = readXor(raf, entry.second)
            val text = when {
                rawBytes.size >= 2 && rawBytes[0] == 0xFF.toByte() && rawBytes[1] == 0xFE.toByte() ->
                    String(rawBytes, 2, rawBytes.size - 2, Charsets.UTF_16LE)
                rawBytes.size >= 2 && rawBytes[0] == 0xFE.toByte() && rawBytes[1] == 0xFF.toByte() ->
                    String(rawBytes, 2, rawBytes.size - 2, Charsets.UTF_16BE)
                else -> String(rawBytes, Charsets.UTF_8).removePrefix("\uFEFF")
            }
            val map = linkedMapOf<String, String>()
            val regex = Regex("""\[([^\]]+)]""")
            val matches = regex.findAll(text).toList()
            for (i in matches.indices) {
                val m = matches[i]
                val end = if (i + 1 < matches.size) matches[i + 1].range.first else text.length
                val key = m.groupValues[1].trim().uppercase()
                map[key] = text.substring(m.range.last + 1, end).trim().replace("\r", "")
            }
            return map
        }
    }

    internal fun buildOverrides(strings: Map<String, String>): Map<String, String> {
        var sellPrice = strings["CRAZY_DAVE_1700"] ?: return emptyMap()
        if ("{SELL_PRICE}" in sellPrice && "{SELL_PRICE}0" !in sellPrice) {
            sellPrice = sellPrice.replaceFirst("{SELL_PRICE}", "{SELL_PRICE}0")
        }
        val out = linkedMapOf(
            "RESTART_LEVEL" to (strings["RESTART_LEVEL_BUTTON"] ?: ""),
            "NOT_ENCOUNTERED_YET" to (strings["NOT_ENCOUNTERED_YET_DESCRIPTION"] ?: ""),
            "CRAZY_DAVE_1700" to sellPrice
        )
        val headers = strings.keys.filter { it.endsWith("_DESCRIPTION_HEADER") }.sorted()
        for (hk in headers) {
            val dk = hk.removeSuffix("_HEADER")
            val desc = strings[dk] ?: continue
            out[dk] = if (dk == "ZOMBONI_DESCRIPTION") {
                desc.replace("{SHORTLINE}\n", "")
            } else {
                strings[hk] + "\n" + desc
            }
        }
        return out
    }

    internal fun encodeXmlValue(value: String): String {
        val sb = StringBuilder(value.length + 16)
        var prevSpace = false
        for (ch in value) {
            if (ch == ' ') {
                if (prevSpace) {
                    sb.append("&nbsp;")
                    continue
                }
                prevSpace = true
                sb.append(' ')
            } else {
                prevSpace = false
                when (ch) {
                    '<' -> sb.append("&lt;")
                    '&' -> sb.append("&amp;")
                    '>' -> sb.append("&gt;")
                    '"' -> sb.append("&quot;")
                    '\'' -> sb.append("&apos;")
                    '\n' -> sb.append("&cr;")
                    else -> sb.append(ch)
                }
            }
        }
        return sb.toString()
    }

    fun inspectV4Save(file: File): V4SaveSummary? {
        if (!file.isFile || file.length() < 24) return null
        val bytes = file.readBytes()
        val magic = String(bytes, 0, 10, Charsets.US_ASCII)
        if (magic != "PVZP_SAVE4") return null
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val payloadSize = bb.getInt(16)
        val payloadCrc = bb.getInt(20).toLong() and 0xFFFFFFFFL
        if (payloadSize < 0 || 24 + payloadSize > bytes.size) return null

        val crc = CRC32().apply { update(bytes, 24, payloadSize) }.value
        val chunks = mutableListOf<Int>()
        val modIds = mutableListOf<String>()
        var pos = 24
        val end = 24 + payloadSize
        while (pos + 8 <= end) {
            val type = bb.getInt(pos)
            val len = bb.getInt(pos + 4)
            pos += 8
            if (len < 0 || pos + len > end) break
            chunks += type
            if (type == 100 && len > 0) {
                runCatching {
                    val txt = String(bytes, pos, len, Charsets.UTF_8)
                    val obj = Json.parseToJsonElement(txt).jsonObject
                    obj["mods"]?.jsonArray?.forEach { m ->
                        m.jsonObject["id"]?.jsonPrimitive?.content?.let { modIds += it }
                    }
                }
            }
            pos += len
        }
        return V4SaveSummary(file.name, file.length(), crc == payloadCrc, chunks, modIds)
    }
}
