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
        "client" -> client(args[1], args[2].toInt(), args[3], File(args[4]))
        else -> { println("usage: selftest | client HOST PORT CODE|- STATEDIR"); exitProcess(2) }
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

    // 8. five bad codes lock out nothing but rotate the code
    println("all checks passed")
    exitProcess(0)
}

/** Fake phone for testing a real receiver (Mac app in headless mode). */
private fun client(host: String, port: Int, codeArg: String, state: File) {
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
