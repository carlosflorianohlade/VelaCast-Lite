package dev.lumacast.tv

import java.security.SecureRandom

internal const val RECEIVER_NAME = "VelaCast Lite"

internal class Engine(private val event: (Int, Long, ByteArray?) -> Unit) {
    companion object {
        init { System.loadLibrary("luma") }
    }

    private val random = SecureRandom()
    val identity = ByteArray(6).also {
        random.nextBytes(it)
        it[0] = ((it[0].toInt() and 252) or 2).toByte()
    }

    fun open(ip: Int, prefix: Int, gateway: Int, hevc: Boolean, fps: Int) =
        start(ip, prefix, gateway, identity, random.nextInt(10000), hevc, fps)

    private external fun start(ip: Int, prefix: Int, gateway: Int, id: ByteArray,
                               pin: Int, hevc: Boolean, fps: Int): Int
    external fun stop()
    private external fun record(airplay: Boolean): ByteArray

    fun attributes(airplay: Boolean): Map<String, String> {
        val raw = record(airplay)
        val fields = linkedMapOf<String, String>()
        var i = 0
        while (i < raw.size) {
            val n = raw[i++].toInt() and 255
            require(n > 0 && i + n <= raw.size)
            val item = String(raw, i, n, Charsets.US_ASCII)
            val split = item.indexOf('=')
            require(split > 0)
            fields[item.take(split)] = item.substring(split + 1)
            i += n
        }
        check(fields["pw"] == "true" && fields["pk"]?.length == 64)
        // The upstream RAOP record writes its default sf after its PIN-specific value.
        if (!airplay) fields["sf"] = "0x8c"
        return fields
    }

    @Suppress("unused")
    private fun deliver(kind: Int, argument: Long, bytes: ByteArray?) = event(kind, argument, bytes)
}

internal data class Size(val w: Int, val h: Int)
internal data class Packet(val kind: Int, val pts: Long, val bytes: ByteArray, val size: Size,
                           val csd: Headers? = null, val prefixLength: Int = 0)

internal data class Headers(val first: ByteArray, val second: ByteArray?)

// UxPlay prepends four-byte Annex B start codes. Inspect only the leading
// parameter sets, never scan the compressed picture on the normal frame path.
internal fun headers(kind: Int, bytes: ByteArray): Headers? {
    fun start(i: Int) = i + 4 < bytes.size && bytes[i].toInt() == 0 &&
        bytes[i+1].toInt() == 0 && bytes[i+2].toInt() == 0 && bytes[i+3].toInt() == 1
    fun type(i: Int): Int {
        val b = bytes[i+4].toInt()
        return if (kind == 264) b and 31 else (b ushr 1) and 63
    }
    val avc = kind == 264
    if (!start(0) || type(0) != (if (avc) 7 else 32)) return null
    var i = 5
    var pps = 0
    var expected = if (avc) 8 else 33
    while (i < minOf(65536, bytes.size - 4)) {
        if (!start(i)) { i++; continue }
        if (expected == 0) {
            return if (avc) Headers(bytes.copyOf(pps), bytes.copyOfRange(pps, i))
                   else Headers(bytes.copyOf(i), null)
        }
        if (type(i) != expected) return null
        pps = i
        expected = if (expected == 33) 34 else 0
        i += 5
    }
    return null
}

// A format change starts a new prediction chain. Never block the sender
// while the TV is releasing the old decoder or feed partial chains.
internal class PictureQueue {
    private val lock = Object()
    private val pending = java.util.ArrayDeque<Packet>()
    private var bytes = 0
    private var awaitingSync = true
    private var latest: Headers? = null
    private var format = 0
    private var size: Size? = null
    @Volatile var overruns = 0
        private set

    fun push(packet: Packet) {
        val csd = headers(packet.kind,packet.bytes)
        synchronized(lock) {
            if (csd != null) {
                val changed = size != packet.size || format != packet.kind ||
                    !csd.first.contentEquals(latest?.first) || !csd.second.contentEquals(latest?.second)
                if (changed) clearLocked()
                latest = csd
                format = packet.kind
                size = packet.size
            } else if (format != packet.kind || size != packet.size) {
                return
            }
            if (pending.size >= 45 || bytes + packet.bytes.size > 8388608) {
                overruns++
                clearLocked()
            }
            if (awaitingSync && csd == null && !keyPicture(packet.kind,packet.bytes)) return
            val start = if (awaitingSync && csd == null) latest else csd
            awaitingSync = false
            val offset = if (csd == null) 0 else csd.first.size + (csd.second?.size ?: 0)
            pending.addLast(packet.copy(csd = start, prefixLength = offset))
            bytes += packet.bytes.size
            lock.notifyAll()
        }
    }

    private fun clearLocked() {
        pending.clear()
        bytes = 0
        awaitingSync = true
    }

    fun clear() = synchronized(lock) {
        clearLocked()
        latest = null
        size = null
        format = 0
    }

    fun poll(waitMs: Long): Packet? = synchronized(lock) {
        if (pending.isEmpty() && waitMs > 0) lock.wait(waitMs)
        val packet = pending.pollFirst()
        if (packet != null) bytes -= packet.bytes.size
        packet
    }
}

// Scan Annex B only after an overflow, with a bounded prefix.
internal fun keyPicture(kind: Int, bytes: ByteArray): Boolean {
    for (i in 0 until minOf(bytes.size - 4,65536)) {
        if (bytes[i].toInt() != 0 || bytes[i+1].toInt() != 0 ||
            bytes[i+2].toInt() != 0 || bytes[i+3].toInt() != 1) continue
        val b = bytes[i+4].toInt()
        if (kind == 264 && (b and 31) == 5) return true
        if (kind == 265 && ((b ushr 1) and 63) in 16..21) return true
    }
    return false
}

internal class PresentationClock {
    private var offset: Long? = null
    @Synchronized fun due(ptsUs: Long, nowUs: Long): Long {
        if (ptsUs <= 0L) return nowUs
        val candidate = ptsUs + (offset ?: (nowUs - ptsUs + 90000))
        if (offset == null || candidate - nowUs !in -250000L..400000L) {
            offset = nowUs - ptsUs + 90000
        }
        return (ptsUs + offset!!).coerceIn(nowUs, nowUs + 180000)
    }
}
