package com.example.givixi.security

import java.security.MessageDigest

object QrCodec {
    const val PREFIX = "VX1"
    const val KEY_PREFIX = "VXK1."
    const val CRL_PREFIX = "VXC1."

    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    private val DECODE = IntArray(128) { -1 }.also { t -> ALPHABET.forEachIndexed { i, c -> t[c.code] = i } }

    fun b64e(data: ByteArray): String {
        val sb = StringBuilder((data.size * 4 + 2) / 3)
        var i = 0
        while (i + 3 <= data.size) {
            val n = (data[i].toInt() and 0xff shl 16) or (data[i + 1].toInt() and 0xff shl 8) or (data[i + 2].toInt() and 0xff)
            sb.append(ALPHABET[n shr 18 and 63]).append(ALPHABET[n shr 12 and 63])
                .append(ALPHABET[n shr 6 and 63]).append(ALPHABET[n and 63])
            i += 3
        }
        val rem = data.size - i
        if (rem == 1) {
            val n = data[i].toInt() and 0xff shl 16
            sb.append(ALPHABET[n shr 18 and 63]).append(ALPHABET[n shr 12 and 63])
        } else if (rem == 2) {
            val n = (data[i].toInt() and 0xff shl 16) or (data[i + 1].toInt() and 0xff shl 8)
            sb.append(ALPHABET[n shr 18 and 63]).append(ALPHABET[n shr 12 and 63]).append(ALPHABET[n shr 6 and 63])
        }
        return sb.toString()
    }

    fun b64d(text: String): ByteArray {
        val s = text.trimEnd('=')
        require(s.length % 4 != 1) { "độ dài base64 sai" }
        val out = ByteArray(s.length * 3 / 4)
        var buf = 0
        var bits = 0
        var o = 0
        for (c in s) {
            val v = if (c.code < 128) DECODE[c.code] else -1
            require(v >= 0) { "ký tự base64 không hợp lệ" }
            buf = (buf shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out[o++] = (buf shr bits and 0xff).toByte()
            }
        }
        return out
    }

    fun canonicalJson(obj: Map<String, Any?>): String {
        val sb = StringBuilder()
        writeValue(sb, obj)
        return sb.toString()
    }

    private fun writeValue(sb: StringBuilder, v: Any?) {
        when (v) {
            null -> sb.append("null")
            is String -> writeString(sb, v)
            is Int, is Long -> sb.append(v.toString())
            is Boolean -> sb.append(v.toString())
            is Map<*, *> -> {
                sb.append('{')
                v.keys.map { it as String }.sorted().forEachIndexed { i, k ->
                    if (i > 0) sb.append(',')
                    writeString(sb, k); sb.append(':'); writeValue(sb, v[k])
                }
                sb.append('}')
            }
            is List<*> -> {
                sb.append('[')
                v.forEachIndexed { i, x -> if (i > 0) sb.append(','); writeValue(sb, x) }
                sb.append(']')
            }
            else -> throw IllegalArgumentException("kiểu không hỗ trợ: ${v::class}")
        }
    }

    private fun writeString(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (c.code < 0x20) sb.append(String.format("\\u%04x", c.code)) else sb.append(c)
            }
        }
        sb.append('"')
    }

    fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    fun keyId(publicDer: ByteArray): String =
        sha256(publicDer).take(8).joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
