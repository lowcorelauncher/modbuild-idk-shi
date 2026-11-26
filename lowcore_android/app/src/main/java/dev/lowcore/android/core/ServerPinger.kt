package dev.lowcore.android.core

import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket

object ServerPinger {
    private val gson = Gson()

    private fun writeVarInt(out: ByteArrayOutputStream, value: Int) {
        var v = value
        while (true) {
            val b = v and 0x7F
            v = v ushr 7
            out.write(if (v != 0) b or 0x80 else b)
            if (v == 0) break
        }
    }

    private fun readVarInt(input: DataInputStream): Int {
        var num = 0
        for (i in 0 until 5) {
            val b = input.readUnsignedByte()
            num = num or ((b and 0x7F) shl (7 * i))
            if ((b and 0x80) == 0) return num
        }
        throw IllegalArgumentException("VarInt too large")
    }

    suspend fun ping(rawAddress: String, timeoutMs: Int = 3500): ServerPingResult = withContext(Dispatchers.IO) {
        val cleaned = rawAddress.trim()
        if (cleaned.isEmpty()) return@withContext ServerPingResult(online = false, error = "Empty address")

        var host = cleaned
        var port = 25565
        if (cleaned.contains(":") && !cleaned.startsWith("[")) {
            val idx = cleaned.lastIndexOf(':')
            val maybePort = cleaned.substring(idx + 1).toIntOrNull()
            if (maybePort != null && maybePort in 1..65535) {
                host = cleaned.substring(0, idx).trim()
                port = maybePort
            }
        }

        try {
            val t0 = System.nanoTime()
            Socket().use { sock ->
                sock.connect(InetSocketAddress(host, port), timeoutMs)
                sock.soTimeout = timeoutMs

                val out = DataOutputStream(sock.getOutputStream())
                val inp = DataInputStream(sock.getInputStream())

                val hs = ByteArrayOutputStream()
                writeVarInt(hs, 0)
                writeVarInt(hs, 767)
                val hostBytes = host.toByteArray(Charsets.UTF_8)
                writeVarInt(hs, hostBytes.size)
                hs.write(hostBytes)
                hs.write((port ushr 8) and 0xFF)
                hs.write(port and 0xFF)
                writeVarInt(hs, 1)

                val hsBytes = hs.toByteArray()
                val packet = ByteArrayOutputStream()
                writeVarInt(packet, hsBytes.size)
                packet.write(hsBytes)
                // Status request packet
                packet.write(1)
                packet.write(0)
                out.write(packet.toByteArray())
                out.flush()

                readVarInt(inp) // packet length
                val pktId = readVarInt(inp)
                if (pktId != 0) {
                    return@withContext ServerPingResult(online = false, error = "Unexpected packet $pktId")
                }
                val strLen = readVarInt(inp)
                if (strLen <= 0 || strLen > 1_048_576) {
                    return@withContext ServerPingResult(online = false, error = "Invalid status payload")
                }
                val buf = ByteArray(strLen)
                inp.readFully(buf)
                val latency = maxOf(1, ((System.nanoTime() - t0) / 1_000_000L).toInt())
                val json = gson.fromJson(String(buf, Charsets.UTF_8), JsonObject::class.java)
                val players = json.getAsJsonObject("players")
                ServerPingResult(
                    online = true,
                    host = if (port == 25565) host else "$host:$port",
                    playersOnline = players?.get("online")?.asInt ?: 0,
                    playersMax = players?.get("max")?.asInt ?: 0,
                    latencyMs = latency
                )
            }
        } catch (e: Exception) {
            ServerPingResult(online = false, host = host, error = e.message ?: "Unreachable")
        }
    }
}
