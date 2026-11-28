package com.nodata.app

import android.util.Base64
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom

/** Minimal RFC 6455 WebSocket connection (text frames only), written for NoData's LAN rooms. */
class WsConn(private val sock: Socket, private val isClient: Boolean) {
    private val inp = BufferedInputStream(sock.getInputStream())
    private val out = sock.getOutputStream()
    @Volatile var open = true
        private set

    companion object {
        private const val GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        private val rnd = SecureRandom()
        private fun accept(key: String): String =
            Base64.encodeToString(MessageDigest.getInstance("SHA-1").digest((key + GUID).toByteArray()), Base64.NO_WRAP)
    }

    private fun readHeaders(): String {
        val sb = StringBuilder()
        while (sb.length < 8192) {
            val c = inp.read()
            if (c < 0) break
            sb.append(c.toChar())
            if (sb.endsWith("\r\n\r\n")) return sb.toString()
        }
        return ""
    }

    /** Server side: read the upgrade request, answer with 101. */
    fun acceptHandshake(): Boolean {
        val h = readHeaders()
        val key = h.lines().firstOrNull { it.startsWith("Sec-WebSocket-Key:", ignoreCase = true) }
            ?.substringAfter(':')?.trim() ?: return false
        val resp = "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
            "Sec-WebSocket-Accept: ${accept(key)}\r\n\r\n"
        out.write(resp.toByteArray()); out.flush()
        return true
    }

    /** Client side: send the upgrade request and check the answer. */
    fun clientHandshake(host: String): Boolean {
        val kb = ByteArray(16); rnd.nextBytes(kb)
        val key = Base64.encodeToString(kb, Base64.NO_WRAP)
        val req = "GET / HTTP/1.1\r\nHost: $host\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
            "Sec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\n\r\n"
        out.write(req.toByteArray()); out.flush()
        val h = readHeaders()
        return h.startsWith("HTTP/1.1 101") && h.contains(accept(key))
    }

    fun send(text: String) = writeFrame(1, text.toByteArray(Charsets.UTF_8))

    @Synchronized
    private fun writeFrame(op: Int, payload: ByteArray) {
        if (!open) return
        try {
            val b = ByteArrayOutputStream()
            b.write(0x80 or op)
            val mask = if (isClient) 0x80 else 0
            val n = payload.size
            when {
                n < 126 -> b.write(mask or n)
                n < 65536 -> { b.write(mask or 126); b.write(n shr 8); b.write(n and 255) }
                else -> { b.write(mask or 127); for (i in 7 downTo 0) b.write(((n.toLong() shr (8 * i)) and 255).toInt()) }
            }
            if (isClient) {
                val key = ByteArray(4); rnd.nextBytes(key); b.write(key)
                for (i in payload.indices) b.write(payload[i].toInt() xor key[i % 4].toInt())
            } else b.write(payload)
            out.write(b.toByteArray()); out.flush()
        } catch (e: IOException) { close() }
    }

    private fun readFully(buf: ByteArray) {
        var o = 0
        while (o < buf.size) {
            val r = inp.read(buf, o, buf.size - o)
            if (r < 0) throw IOException("eof")
            o += r
        }
    }

    /** Blocks, delivering each text message, until the peer closes. */
    fun readLoop(onText: (String) -> Unit) {
        val msg = ByteArrayOutputStream()
        try {
            loop@ while (open) {
                val b0 = inp.read(); if (b0 < 0) break
                val b1 = inp.read(); if (b1 < 0) break
                val fin = (b0 and 0x80) != 0
                val op = b0 and 0x0f
                val masked = (b1 and 0x80) != 0
                var len = (b1 and 0x7f).toLong()
                if (len == 126L) len = ((inp.read() shl 8) or inp.read()).toLong()
                else if (len == 127L) { len = 0; repeat(8) { len = (len shl 8) or inp.read().toLong() } }
                if (len < 0 || len > 4_000_000) break
                val key = ByteArray(4)
                if (masked) readFully(key)
                val p = ByteArray(len.toInt())
                readFully(p)
                if (masked) for (i in p.indices) p[i] = (p[i].toInt() xor key[i % 4].toInt()).toByte()
                when (op) {
                    8 -> break@loop
                    9 -> writeFrame(10, p)
                    1, 0 -> {
                        msg.write(p)
                        if (fin) { val s = msg.toString("UTF-8"); msg.reset(); onText(s) }
                    }
                }
            }
        } catch (e: Exception) {
        } finally { close() }
    }

    fun close() {
        if (!open) return
        open = false
        try { sock.close() } catch (e: Exception) {}
    }
}
