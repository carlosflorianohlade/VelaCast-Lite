package dev.lumacast.tv

import java.net.Socket
import java.net.InetSocketAddress

fun main() {
    val avc = byteArrayOf(0,0,0,1,103,7,0,0,0,1,104,4,0,0,0,1,101,5)
    val hevc = byteArrayOf(0,0,0,1,64,7,0,0,0,1,66,4,0,0,0,1,68,5,0,0,0,1,38)
    check(headers(264,avc)?.second?.size == 6)
    check(headers(265,hevc)?.first?.size == 18)
    check(headers(264,avc.copyOf(12)) == null)
    check(headers(264,ByteArray(0)) == null)
    rotationTest(avc,hevc)
    val clock = PresentationClock()
    check(clock.due(50000, 20000) == 110000L)
    check(clock.due(60000, 22000) == 120000L)
    check(clock.due(8000000, 25000) == 115000L)
    val ids = mutableSetOf<String>()
    repeat(10) { cycle ->
        val shown = java.util.concurrent.CountDownLatch(1)
        val engine = Engine { event,arg,_ ->
            if (event == -2 && arg in 0L..9999L) shown.countDown()
        }
        check(engine.open(0,24,0,false,30) == 0)
        val port = engine.open(0x7f000001,8,0,cycle % 2 == 0,60)
        check(port in 1..65535)
        try {
            val air = engine.attributes(true)
            val raop = engine.attributes(false)
            check(air["pk"] == raop["pk"] && ids.add(air.getValue("deviceid")))
            val flags = air.getValue("features").split(",").map { it.removePrefix("0x").toLong(16) }
            check(flags[0] and 17L == 0L && flags[0] and 128L != 0L)
            check((flags[1] and 1024L != 0L) == (cycle % 2 == 0))
            if (cycle == 2) {
                // Rejecting a disallowed peer in accept() must not stop the server.
                runCatching {
                    Socket().use { intruder ->
                        intruder.bind(InetSocketAddress("127.0.0.2", 0))
                        intruder.connect(InetSocketAddress("127.0.0.1", port), 1000)
                        intruder.soTimeout = 500
                        intruder.getInputStream().read()
                    }
                }
            }
            Socket().use {
                it.connect(InetSocketAddress("127.0.0.1",port), 1000)
                it.soTimeout = 2000
                val query = when (cycle) {
                    0 -> "OPTIONS * RTSP/1.0"
                    1 -> "GET /info RTSP/1.0"
                    2 -> "POST /pair-pin-start RTSP/1.0"
                    3, 5 -> "SETUP * RTSP/1.0"
                    4 -> "GET / HTTP/1.1"
                    6 -> "POST /pair-setup RTSP/1.0"
                    7 -> "POST /fp-setup RTSP/1.0"
                    8 -> "RECORD * RTSP/1.0"
                    else -> "POST /pair-verify RTSP/1.0"
                }
                if (cycle == 5) {
                    it.getOutputStream().write(
                        "POST /pair-pin-start RTSP/1.0\r\nCSeq: 1\r\nContent-Length: 0\r\n\r\n".toByteArray()
                    )
                    val input = it.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                    check(input.readLine()?.contains("200") == true)
                    while (true) {
                        val header = input.readLine() ?: error("Incomplete PIN response")
                        if (header.isEmpty()) break
                    }
                    check(shown.await(1, java.util.concurrent.TimeUnit.SECONDS))
                }
                val payload = if (cycle == 9) ByteArray(68).also { b -> b[0] = 1; b[4] = 9; b[36] = 7 } else ByteArray(0)
                it.getOutputStream().write((query + "\r\nCSeq: 2\r\nContent-Length: ${payload.size}\r\n\r\n").toByteArray())
                if (payload.isNotEmpty()) it.getOutputStream().write(payload)
                val response = it.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                val status = response.readLine()
                val expect403 = cycle in 3..8
                check(status != null && status.contains(if (expect403) "403" else "200")) { status ?: "no response" }
                if (cycle == 1 || cycle == 9) {
                    var length = 0
                    while (true) {
                        val line = response.readLine() ?: error("Incomplete headers")
                        if (line.isEmpty()) break
                        if (line.startsWith("Content-Length:", true))
                            length = line.substringAfter(':').trim().toInt()
                    }
                    if (cycle == 9) {
                        // Unpaired key in pair-verify step 1 must be rejected (no 96-byte handshake body).
                        check(length == 0) { "Unexpected pair-verify body length: $length" }
                    } else {
                        check(length in 1..524288)
                        val body = CharArray(length)
                        var pos = 0
                        while (pos < length) {
                            val read = response.read(body, pos, length - pos)
                            check(read > 0)
                            pos += read
                        }
                        check(String(body).contains(RECEIVER_NAME)) { "Receiver name mismatch" }
                    }
                }
                if (cycle == 2) check(shown.await(1,java.util.concurrent.TimeUnit.SECONDS))
            }
        } finally { engine.stop(); engine.stop() }
    }
    println("PASS  JNI lifecycle, peer rejection survival, pre-auth RTSP allowlist, pair-verify key check, ephemeral identities, TXT, AVC/HEVC headers, timing")
}

// Simulate a busy TV hardware decoder. Keep the new key picture and
// its successors, even with multiple rotations between two polls.
private fun rotationTest(avc: ByteArray, hevc: ByteArray) {
    val portrait = Size(500,1080)
    val landscape = Size(1920,888)
    val delta = byteArrayOf(0,0,0,1,65,4)
    val idr = byteArrayOf(0,0,0,1,101,5)
    val queue = PictureQueue()
    fun push(data: ByteArray, size: Size, kind: Int = 264) =
        queue.push(Packet(kind,1L,data,size))
    push(avc,portrait)
    repeat(10) { push(delta,portrait) }
    push(avc,landscape)
    repeat(32) { push(delta,landscape) }
    val start = checkNotNull(queue.poll(0))
    check(start.size == landscape && start.csd != null)
    check(start.bytes.contentEquals(avc))
    repeat(32) { check(queue.poll(0)?.size == landscape) }
    check(queue.poll(0) == null && queue.overruns == 0)
    repeat(10) {
        push(avc,portrait)
        push(avc,landscape)
        push(avc,portrait)
        check(queue.poll(0)?.size == portrait && queue.poll(0) == null)
    }
    repeat(70) { push(delta,portrait) }
    check(queue.overruns == 1 && queue.poll(0) == null)
    push(idr,portrait)
    val recovered = checkNotNull(queue.poll(0))
    check(recovered.csd != null && recovered.bytes.contentEquals(idr))
    push(hevc,landscape,265)
    check(queue.poll(0)?.bytes?.contentEquals(hevc) == true)
    val big = ByteArray(2097152)
    repeat(5) { push(big,landscape,265) }
    check(queue.overruns == 2 && queue.poll(0) == null)
    push(byteArrayOf(0,0,0,1,38,1),landscape,265)
    check(queue.poll(0)?.csd?.first?.size == 18)
    queue.clear()
    push(idr,landscape,265)
    check(queue.poll(0) == null)
    println("PASS  Rotation, backlog, AVC/HEVC keyframes, byte limit and session cleanup")
}
