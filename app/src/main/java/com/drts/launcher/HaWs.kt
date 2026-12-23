package com.drts.launcher

import android.util.Base64
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.security.SecureRandom
import javax.net.ssl.SSLSocketFactory

/**
 * Мини-клиент WebSocket API Home Assistant (без сторонних библиотек).
 *
 * Нужен для persistent_notification/get: с HA 2023.6 постоянные уведомления больше не
 * попадают в state machine, поэтому единственный способ их прочитать — WebSocket.
 */
object HaWs {
    private const val TIMEOUT = 9000

    /** Список постоянных уведомлений HA как JSON-массив (toString) или null при ошибке. */
    fun notifications(baseUrl: String, token: String): String? {
        val u = runCatching { URL(baseUrl) }.getOrNull() ?: return null
        val https = u.protocol.equals("https", true)
        val host = u.host ?: return null
        val port = if (u.port > 0) u.port else if (https) 443 else 80
        val path = ((u.path ?: "").trimEnd('/')) + "/api/websocket"
        var sock: Socket? = null
        try {
            val s: Socket = if (https) {
                (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket()
            } else Socket()
            sock = s
            s.connect(InetSocketAddress(host, port), TIMEOUT)
            s.soTimeout = TIMEOUT

            val key = Base64.encodeToString(
                ByteArray(16).also { SecureRandom().nextBytes(it) },
                Base64.NO_WRAP,
            )
            val req = "GET $path HTTP/1.1\r\n" +
                "Host: $host:$port\r\n" +
                "Upgrade: websocket\r\n" +
                "Connection: Upgrade\r\n" +
                "Sec-WebSocket-Key: $key\r\n" +
                "Sec-WebSocket-Version: 13\r\n" +
                "Authorization: Bearer $token\r\n\r\n"
            s.getOutputStream().apply {
                write(req.toByteArray(Charsets.UTF_8))
                flush()
            }
            val inp = DataInputStream(BufferedInputStream(s.getInputStream()))
            if (!readHeaders(inp).startsWith("HTTP/1.1 101")) return null

            while (true) {
                val text = readText(inp, s) ?: return null
                val o = runCatching { org.json.JSONObject(text) }.getOrNull() ?: continue
                when (o.optString("type")) {
                    "auth_required" -> sendText(s, "{\"type\":\"auth\",\"access_token\":\"$token\"}")
                    "auth_invalid" -> return null
                    "auth_ok" -> sendText(s, "{\"id\":1,\"type\":\"persistent_notification/get\"}")
                    "result" -> if (o.optInt("id") == 1) {
                        return if (o.optBoolean("success")) o.optJSONArray("result")?.toString() else null
                    }
                }
            }
        } catch (_: Exception) {
            return null
        } finally {
            runCatching { sock?.close() }
        }
    }

    /** Читает HTTP-ответ до пустой строки (критерий — \r\n\r\n). */
    private fun readHeaders(inp: DataInputStream): String {
        val sb = StringBuilder()
        var tail = 0
        while (true) {
            val b = inp.read()
            if (b < 0) break
            sb.append(b.toChar())
            tail = (tail shl 8) or b
            if (tail == 0x0D0A0D0A) break
        }
        return sb.toString()
    }

    /** Читает одно текстовое сообщение (склеивая фрагменты); ping — отвечает pong; null — закрытие/ошибка. */
    private fun readText(inp: DataInputStream, sock: Socket): String? {
        val sb = StringBuilder()
        while (true) {
            val b1 = inp.readUnsignedByte()
            val b2 = inp.readUnsignedByte()
            val fin = (b1 and 0x80) != 0
            val op = b1 and 0x0F
            val masked = (b2 and 0x80) != 0
            var len = (b2 and 0x7F).toLong()
            if (len == 126L) len = inp.readUnsignedShort().toLong()
            else if (len == 127L) len = inp.readLong()
            val mask = if (masked) ByteArray(4).also { inp.readFully(it) } else null
            val payload = ByteArray(len.toInt())
            inp.readFully(payload)
            if (mask != null) for (i in payload.indices) {
                payload[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
            }
            when (op) {
                0x8 -> return null
                0x9 -> { sendFrame(sock, 0x8A, payload); continue }
                0xA -> continue
                else -> sb.append(String(payload, Charsets.UTF_8))
            }
            if (fin) return sb.toString()
        }
    }

    private fun sendText(sock: Socket, text: String) = sendFrame(sock, 0x81, text.toByteArray(Charsets.UTF_8))

    /** Клиентский фрейм: всегда с маской (требование протокола). */
    private fun sendFrame(sock: Socket, first: Int, data: ByteArray) {
        val mask = ByteArray(4).also { SecureRandom().nextBytes(it) }
        val head = ByteArrayOutputStream()
        head.write(first)
        when {
            data.size < 126 -> head.write(0x80 or data.size)
            data.size < 65536 -> {
                head.write(0x80 or 126)
                head.write(data.size shr 8)
                head.write(data.size and 0xFF)
            }
            else -> {
                head.write(0x80 or 127)
                for (i in 7 downTo 0) head.write(((data.size.toLong() shr (8 * i)) and 0xFF).toInt())
            }
        }
        head.write(mask)
        val masked = ByteArray(data.size) { (data[it].toInt() xor mask[it and 3].toInt()).toByte() }
        sock.getOutputStream().apply {
            write(head.toByteArray())
            write(masked)
            flush()
        }
    }
}
