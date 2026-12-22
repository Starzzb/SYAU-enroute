package cn.dkarbon.enroute.library

import java.math.BigDecimal
import java.util.LinkedHashMap

/**
 * Small, dependency-free JSON tree used by the library data layer and its JVM tests.
 *
 * Android's `org.json` classes are stubs in local JVM unit tests in this project, so using them
 * directly here would make the parser impossible to test without adding a dependency. This reader
 * only accepts JSON (never HTML); HTTP error pages therefore cannot turn into a successful result.
 */
internal sealed interface JsonValue

internal data class JsonObject(val fields: Map<String, JsonValue> = emptyMap()) : JsonValue {
    operator fun get(key: String): JsonValue? = fields[key]

    fun stringOrNull(key: String): String? = (fields[key] as? JsonString)?.value

    fun nonBlankString(key: String): String? =
        stringOrNull(key)?.trim()?.takeIf { it.isNotEmpty() }

    fun scalarText(key: String): String? = fields[key]?.scalarTextOrNull()

    fun longOrNull(key: String): Long? = when (val value = fields[key]) {
        is JsonNumber -> value.toLongOrNull()
        is JsonString -> parseIntegral(value.value)
        else -> null
    }

    fun intOrNull(key: String): Int? = longOrNull(key)?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()

    fun doubleOrNull(key: String): Double? = when (val value = fields[key]) {
        is JsonNumber -> value.raw.toDoubleOrNull()
        is JsonString -> value.value.trim().toDoubleOrNull()
        else -> null
    }

    fun boolOrNull(key: String): Boolean? = when (val value = fields[key]) {
        is JsonBool -> value.value
        is JsonNumber -> when (value.raw) {
            "1" -> true
            "0" -> false
            else -> null
        }
        is JsonString -> when (value.value.trim().lowercase()) {
            "true", "1", "yes", "y" -> true
            "false", "0", "no", "n" -> false
            else -> null
        }
        else -> null
    }

    fun arrayOrNull(key: String): JsonArray? = fields[key] as? JsonArray

    fun objectOrNull(key: String): JsonObject? = fields[key] as? JsonObject

    /** Scalar members in source order; nested objects/arrays are deliberately not flattened. */
    fun scalarFields(): LinkedHashMap<String, String> {
        val result = LinkedHashMap<String, String>()
        for ((key, value) in fields) {
            value.scalarTextOrNull()?.let { result[key] = it }
        }
        return result
    }
}

internal data class JsonArray(val items: List<JsonValue> = emptyList()) : JsonValue

internal data class JsonString(val value: String) : JsonValue

internal data class JsonNumber(val raw: String) : JsonValue {
    fun toLongOrNull(): Long? = parseIntegral(raw)
}

internal data class JsonBool(val value: Boolean) : JsonValue

internal data object JsonNull : JsonValue

internal fun JsonValue.scalarTextOrNull(): String? = when (this) {
    is JsonString -> value
    is JsonNumber -> raw
    is JsonBool -> value.toString()
    else -> null
}

private fun parseIntegral(raw: String): Long? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    return try {
        BigDecimal(text).longValueExact()
    } catch (_: Exception) {
        null
    }
}

internal class JsonParseFailure(message: String) : Exception(message)

internal object LibraryJson {
    fun parse(text: String): JsonValue {
        if (text.isBlank()) throw JsonParseFailure("empty json")
        return JsonReader(text).readDocument()
    }

    /** Parses a JSON number/string written by a test or by this library into an exact Long. */
    fun integralOrNull(text: String): Long? = parseIntegral(text)

    fun stringify(value: JsonValue): String = buildString {
        when (value) {
            is JsonNull -> append("null")
            is JsonBool -> append(if (value.value) "true" else "false")
            is JsonNumber -> append(value.raw)
            is JsonString -> append(quote(value.value))
            is JsonArray -> {
                append('[')
                value.items.forEachIndexed { index, item ->
                    if (index > 0) append(',')
                    append(stringify(item))
                }
                append(']')
            }
            is JsonObject -> {
                append('{')
                var first = true
                for ((key, item) in value.fields) {
                    if (!first) append(',')
                    first = false
                    append(quote(key))
                    append(':')
                    append(stringify(item))
                }
                append('}')
            }
        }
    }

    fun quote(text: String): String = buildString(text.length + 2) {
        append('"')
        for (ch in text) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        append("\\u")
                        append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        append(ch)
                    }
                }
            }
        }
        append('"')
    }
}

private class JsonReader(source: String) {
    private val text: String = if (source.startsWith("\uFEFF")) source.substring(1) else source
    private var pos: Int = 0

    fun readDocument(): JsonValue {
        skipWhitespace()
        val value = readValue(0)
        skipWhitespace()
        if (pos != text.length) fail()
        return value
    }

    private fun readValue(depth: Int): JsonValue {
        if (depth > MAX_DEPTH) fail()
        skipWhitespace()
        if (pos >= text.length) fail()
        return when (val ch = text[pos]) {
            '{' -> readObject(depth + 1)
            '[' -> readArray(depth + 1)
            '"' -> JsonString(readString())
            't' -> {
                expectWord("true")
                JsonBool(true)
            }
            'f' -> {
                expectWord("false")
                JsonBool(false)
            }
            'n' -> {
                expectWord("null")
                JsonNull
            }
            '-', in '0'..'9' -> readNumber()
            else -> {
                // Mention only a character class, never response content (could contain secrets).
                if (ch.isWhitespace()) fail() else fail()
            }
        }
    }

    private fun readObject(depth: Int): JsonObject {
        pos++ // {
        skipWhitespace()
        val fields = LinkedHashMap<String, JsonValue>()
        if (peek() == '}') {
            pos++
            return JsonObject(fields)
        }
        while (true) {
            skipWhitespace()
            if (peek() != '"') fail()
            val key = readString()
            skipWhitespace()
            if (peek() != ':') fail()
            pos++
            fields[key] = readValue(depth)
            skipWhitespace()
            when (peek()) {
                ',' -> pos++
                '}' -> {
                    pos++
                    return JsonObject(fields)
                }
                else -> fail()
            }
        }
    }

    private fun readArray(depth: Int): JsonArray {
        pos++ // [
        skipWhitespace()
        val items = ArrayList<JsonValue>()
        if (peek() == ']') {
            pos++
            return JsonArray(items)
        }
        while (true) {
            items.add(readValue(depth))
            skipWhitespace()
            when (peek()) {
                ',' -> pos++
                ']' -> {
                    pos++
                    return JsonArray(items)
                }
                else -> fail()
            }
        }
    }

    private fun readString(): String {
        if (peek() != '"') fail()
        pos++
        val out = StringBuilder()
        while (pos < text.length) {
            val ch = text[pos++]
            when (ch) {
                '"' -> return out.toString()
                '\\' -> {
                    if (pos >= text.length) fail()
                    when (val escaped = text[pos++]) {
                        '"' -> out.append('"')
                        '\\' -> out.append('\\')
                        '/' -> out.append('/')
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            if (pos + 4 > text.length) fail()
                            val hex = text.substring(pos, pos + 4)
                            val code = hex.toIntOrNull(16) ?: fail()
                            out.append(code.toChar())
                            pos += 4
                        }
                        else -> {
                            // Keep compiler happy about exhaustive use of escaped without leaking it.
                            if (escaped.code < 0) fail()
                            fail()
                        }
                    }
                }
                else -> {
                    if (ch.code < 0x20) fail()
                    out.append(ch)
                }
            }
        }
        fail()
    }

    private fun readNumber(): JsonNumber {
        val start = pos
        if (peek() == '-') pos++
        if (pos >= text.length) fail()
        when (val first = text[pos]) {
            '0' -> pos++
            in '1'..'9' -> {
                pos++
                while (pos < text.length && text[pos].isDigit()) pos++
            }
            else -> {
                if (first.code < 0) fail()
                fail()
            }
        }
        if (pos < text.length && text[pos] == '.') {
            pos++
            if (pos >= text.length || !text[pos].isDigit()) fail()
            while (pos < text.length && text[pos].isDigit()) pos++
        }
        if (pos < text.length && (text[pos] == 'e' || text[pos] == 'E')) {
            pos++
            if (pos < text.length && (text[pos] == '+' || text[pos] == '-')) pos++
            if (pos >= text.length || !text[pos].isDigit()) fail()
            while (pos < text.length && text[pos].isDigit()) pos++
        }
        return JsonNumber(text.substring(start, pos))
    }

    private fun expectWord(word: String) {
        if (!text.startsWith(word, pos)) fail()
        pos += word.length
    }

    private fun skipWhitespace() {
        while (pos < text.length) {
            when (text[pos]) {
                ' ', '\t', '\r', '\n' -> pos++
                else -> return
            }
        }
    }

    private fun peek(): Char = if (pos < text.length) text[pos] else '\u0000'

    private fun fail(): Nothing = throw JsonParseFailure("invalid json")

    private companion object {
        const val MAX_DEPTH = 80
    }
}
