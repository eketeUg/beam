package dev.cast.core

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Developer tool.
 *   gradle :core:run --args="selftest"
 *   gradle :core:run --args="client 127.0.0.1 47555 ABCD2345 /tmp/beam-state"   (talks to a real receiver)
 */
fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "selftest" -> selfTest()
        "client" -> client(args[1], args[2].toInt(), args[3], File(args[4]), args)
        "latest" -> {   // live check against GitHub: latest [download NAME DEST]
            val l = Releases.fetchLatest() ?: run { println("no release found"); exitProcess(1) }
            println("latest ${l.version}  files: ${l.assets.keys.sorted()}")
            if (args.size >= 4 && args[1] == "download") {
                Releases.download(l, args[2], File(args[3]))
                println("downloaded ${args[2]} and the checksum matches")
            }
        }
        else -> { println("usage: selftest | client HOST PORT CODE|- STATEDIR [flood COUNT SIZE]"); exitProcess(2) }
    }
}

private fun check(ok: Boolean, what: String) {
    println((if (ok) "ok    " else "FAIL  ") + what)
    if (!ok) exitProcess(1)
}

private fun selfTest() {
    val receiverId = Crypto.random(16)
    val saved = HashMap<String, ByteArray>()
    var code = Crypto.newCode()
    var bad = 0
    val auth = ServerAuth(receiverId, { saved[it] }, { code }, { bad++; code = Crypto.newCode() })
    val ss = ServerSocket(0)
    var lastServer: ServerResult? = null
    val received = ArrayList<ByteArray>()
    thread(isDaemon = true) {
        while (true) {
            val s = ss.accept()
            thread(isDaemon = true) {
                try {
                    val inp = DataInputStream(BufferedInputStream(s.getInputStream()))
                    val out = DataOutputStream(s.getOutputStream())
                    val r = auth.serve(inp, out)
                    lastServer = r
                    r.newSavedKey?.let { saved[r.phoneIdHex] = it }
                    while (true) {
                        val (t, enc) = Frames.read(inp)
                        synchronized(received) { received.add(r.channel.open(t, enc)) }
                    }
                } catch (_: Exception) {
                } finally { s.close() }
            }
        }
    }
    val phoneId = Crypto.random(16)
    val keys = HashMap<String, ByteArray>()
    fun connect(codeTyped: String?, probe: Boolean = false): Pair<Socket, ClientResult> {
        val s = Socket()
        s.connect(InetSocketAddress("127.0.0.1", ss.localPort), 3000)
        s.soTimeout = 3000
        val r = ClientHandshake.run(DataInputStream(BufferedInputStream(s.getInputStream())),
            DataOutputStream(s.getOutputStream()), phoneId, codeTyped, { keys[it] }, probe)
        return s to r
    }

    // 1. probe
    val (ps, pr) = connect(null, probe = true); ps.close()
    check(Crypto.same(pr.receiverId, receiverId) && !pr.knowsPhone, "probe reveals receiver id, phone unknown")

    // 2. no code
    check(runCatching { connect(null) }.exceptionOrNull() is NeedsCode, "unknown phone without code needs a code")

    // 3. wrong code
    val wrong = if (code.first() == 'A') "B" + code.drop(1) else "A" + code.drop(1)
    check(runCatching { connect(wrong) }.exceptionOrNull() is AuthException, "wrong code is rejected")
    Thread.sleep(100)
    check(bad == 1, "receiver counted the bad try")

    // 4. right code (typed with dash and lowercase)
    val pretty = Crypto.prettyCode(code).lowercase()
    val (s1, r1) = connect(pretty)
    check(r1.channel != null && r1.newSavedKey != null, "right code pairs and gives a saved key")
    keys[Crypto.hex(receiverId)] = r1.newSavedKey!!
    val out1 = DataOutputStream(s1.getOutputStream())
    for (i in 0 until 5) {
        val msg = ByteArray(1000 + i) { (it + i).toByte() }
        Frames.write(out1, Proto.T_VIDEO, r1.channel!!.seal(Proto.T_VIDEO, msg))
    }
    Thread.sleep(300)
    check(synchronized(received) { received.size == 5 && received[3].size == 1003 && received[3][5].toInt() == 8 }, "5 encrypted packets decrypt correctly")
    s1.close()

    // 5. resume with saved key, no code
    val (s2, r2) = connect(null)
    check(r2.channel != null && r2.newSavedKey == null, "saved key resumes without a code")
    s2.close()

    // 6. replaced key on the phone side: asks for code again
    keys[Crypto.hex(receiverId)] = Crypto.random(32)
    check(runCatching { connect(null) }.exceptionOrNull() is NeedsCode, "wrong saved key asks for the code again")

    // 7. tampered packet
    keys[Crypto.hex(receiverId)] = r1.newSavedKey!!
    val (s3, r3) = connect(null)
    val before = synchronized(received) { received.size }
    val sealed = r3.channel!!.seal(Proto.T_AUDIO, ByteArray(100))
    sealed[10] = (sealed[10].toInt() xor 1).toByte()
    Frames.write(DataOutputStream(s3.getOutputStream()), Proto.T_AUDIO, sealed)
    Thread.sleep(300)
    check(synchronized(received) { received.size } == before, "tampered packet is dropped")
    s3.close()

    // 8. send queue drops old media instead of building delay
    run {
        val sq = SendQueue(maxVideo = 4, maxAudio = 3)
        sq.putVideo(byteArrayOf(1), key = false, config = true)           // headers
        sq.putVideo(byteArrayOf(2), key = true, config = false)
        for (i in 3..5) sq.putVideo(byteArrayOf(i.toByte()), key = false, config = false)
        check(sq.droppedVideo == 0L, "send queue keeps frames while under the limit")
        sq.putVideo(byteArrayOf(6), key = false, config = false)          // 5th waiting: over the limit
        check(sq.droppedVideo == 5L && sq.wantKey, "backlog drops all waiting frames and asks for a key frame")
        sq.putVideo(byteArrayOf(7), key = false, config = false)
        check(sq.droppedVideo == 6L, "frames before the next key frame are skipped")
        sq.putVideo(byteArrayOf(8), key = true, config = false)
        for (i in 1..5) sq.putAudio(byteArrayOf((100 + i).toByte()))
        check(sq.droppedAudio == 2L, "audio keeps only the newest chunks")
        val order = generateSequence { sq.take(10) }.map { it.data[0].toInt() }.toList()
        check(order == listOf(1, 103, 104, 105, 8), "headers first, then audio, then the key frame (got $order)")
    }

    // 9. update check
    check(Releases.isNewer("v0.4.0", "0.3.1") && Releases.isNewer("1.0.0", "0.9.9") && Releases.isNewer("0.3.10", "0.3.9"),
        "newer versions are found (0.3.10 beats 0.3.9)")
    check(!Releases.isNewer("v0.3.0", "0.3.0") && !Releases.isNewer("0.2.9", "0.3.0") && !Releases.isNewer("nightly", "0.3.0"),
        "same, older and unknown versions are not updates")
    val json = """{"html_url":"https://github.com/eketeUg/beam/releases/tag/v0.4.0","tag_name":"v0.4.0","assets":[
        {"name":"Beam-phone.apk","browser_download_url":"https://github.com/eketeUg/beam/releases/download/v0.4.0/Beam-phone.apk"},
        {"name":"evil.apk","browser_download_url":"https://evil.example/Beam-TV.apk"},
        {"name":"SHA256SUMS","browser_download_url":"https://github.com/eketeUg/beam/releases/download/v0.4.0/SHA256SUMS"}]}"""
    val latest = Releases.parseLatest(json)
    check(latest != null && latest.version == "0.4.0" && latest.url("Beam-phone.apk") != null && latest.url("SHA256SUMS") != null,
        "release answer is read: version and file links")
    check(latest!!.url("Beam-TV.apk") == null, "links to other sites are ignored")
    val sums = "ab12  Beam-phone.apk\nCD34 *Beam-TV.apk\n"
    check(Releases.checksumFor(sums, "Beam-phone.apk") == "ab12" && Releases.checksumFor(sums, "Beam-TV.apk") == "cd34"
        && Releases.checksumFor(sums, "Beam.dmg") == null, "checksum lines are read")

    println("all checks passed")
    exitProcess(0)
}

/** Fake phone for testing a real receiver (Mac app in headless mode). */
private fun client(host: String, port: Int, codeArg: String, state: File, args: Array<String>) {
    state.mkdirs()
    val idFile = File(state, "phone-id")
    val phoneId = if (idFile.exists()) Crypto.unhex(idFile.readText().trim()) else Crypto.random(16).also { idFile.writeText(Crypto.hex(it)) }
    val s = Socket()
    s.connect(InetSocketAddress(host, port), 5000)
    s.soTimeout = 5000
    val inp = DataInputStream(BufferedInputStream(s.getInputStream()))
    val out = DataOutputStream(s.getOutputStream())
    val r = try {
        ClientHandshake.run(inp, out, phoneId, if (codeArg == "-") null else codeArg,
            { rid -> File(state, "key-$rid").takeIf { it.exists() }?.readText()?.trim()?.let(Crypto::unhex) }, false)
    } catch (e: NeedsCode) { println("RESULT needs-code"); exitProcess(3) }
    catch (e: AuthException) { println("RESULT rejected reason=${e.reason}"); exitProcess(4) }
    r.newSavedKey?.let { File(state, "key-${Crypto.hex(r.receiverId)}").writeText(Crypto.hex(it)) }
    println("RESULT accepted paired=${r.newSavedKey != null}")
    // Phone-as-display test: client HOST PORT CODE STATE display COUNT [mirror|extend]
    if (args.size >= 7 && args[5] == "display") {
        displayTest(s, inp, out, r, args[6].toInt(), if (args.getOrNull(7) == "mirror") Proto.DISPLAY_MIRROR else Proto.DISPLAY_EXTEND)
        return
    }
    // Optional load test: client HOST PORT CODE STATE flood COUNT SIZE
    if (args.size >= 8 && args[5] == "flood") {
        val count = args[6].toInt()
        val size = args[7].toInt()
        val payload = ByteArray(size) { (it * 31).toByte() }
        val bo = DataOutputStream(java.io.BufferedOutputStream(s.getOutputStream(), 1 shl 16))
        val t0 = System.nanoTime()
        for (i in 0 until count) Frames.write(bo, Proto.T_VIDEO, r.channel!!.seal(Proto.T_VIDEO, payload))
        bo.flush()
        // Wait until the receiver has read everything: it closes nothing, so ask it with one tiny frame and a pause.
        val secs = (System.nanoTime() - t0) / 1e9
        val mb = count.toDouble() * size * 8 / 1e6
        println("RESULT flood sent %d x %d bytes in %.2f s = %.1f Mbit/s".format(count, size, secs, mb / secs))
        s.close()
        return
    }
    for (i in 0 until 5) Frames.write(out, Proto.T_AUDIO, r.channel!!.seal(Proto.T_AUDIO, ByteArray(3840) { (it + i).toByte() }))
    for (i in 0 until 3) Frames.write(out, Proto.T_VIDEO, r.channel!!.seal(Proto.T_VIDEO, ByteArray(500)))
    // A tampered packet must be refused by the receiver.
    val bad = r.channel!!.seal(Proto.T_AUDIO, ByteArray(100)); bad[3] = (bad[3].toInt() xor 1).toByte()
    Frames.write(out, Proto.T_AUDIO, bad)
    Thread.sleep(500)
    s.close()
    println("RESULT sent 5 audio + 3 video + 1 tampered")
    try { EOFException() } catch (_: Exception) {}
}

/** Asks the receiver to use this "phone" as a display, then checks the H.264 frames it sends back. */
private fun displayTest(s: Socket, inp: DataInputStream, out: DataOutputStream, r: ClientResult, want: Int, mode: Int) {
    val up = r.channel!!
    val down = SecureChannel(Crypto.displayKey(r.sessionKey!!))
    fun send(type: Int, payload: ByteArray) = synchronized(out) { Frames.write(out, type, up.seal(type, payload)) }
    send(Proto.T_DISPLAY_REQ, java.nio.ByteBuffer.allocate(9).put(mode.toByte()).putInt(1280).putInt(720).array())
    s.soTimeout = 15000
    var frames = 0
    var sps = false
    var idr = false
    var bytes = 0L
    var error: String? = null
    val t0 = System.currentTimeMillis()
    try {
        while (frames < want && System.currentTimeMillis() - t0 < 20000) {
            val (type, enc) = Frames.read(inp)
            val plain = down.open(type, enc)       // throws if the key or counter is wrong
            when (type) {
                Proto.T_VIDEO -> {
                    frames++; bytes += plain.size
                    // NAL types after each 00 00 01 start code
                    for (i in 0 until plain.size - 3) {
                        if (plain[i].toInt() == 0 && plain[i + 1].toInt() == 0 && plain[i + 2].toInt() == 1) {
                            when (plain[i + 3].toInt() and 0x1F) { 7 -> sps = true; 5 -> idr = true }
                        }
                    }
                    if (frames == 3) {
                        send(Proto.T_TOUCH, java.nio.ByteBuffer.allocate(9).put(0).putFloat(0.25f).putFloat(0.5f).array())
                        send(Proto.T_TOUCH, java.nio.ByteBuffer.allocate(9).put(2).putFloat(0.25f).putFloat(0.5f).array())
                        send(Proto.T_KEYFRAME, ByteArray(0))
                    }
                }
                Proto.T_DISPLAY_ERR -> { error = String(plain); break }
            }
        }
    } catch (e: Exception) {
        error = error ?: e.toString()
    }
    s.close()
    println("RESULT display frames=$frames sps=$sps idr=$idr bytes=$bytes" + (error?.let { " error=$it" } ?: ""))
}
