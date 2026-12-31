package dev.cast.core

import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * Pairing and key exchange.
 *
 *  phone -> receiver  HELLO         version | phoneId(16) | phonePub(65)
 *  receiver -> phone  SERVER_HELLO  receiverId(16) | recvPub(65) | nonce(16) | knowsPhone(1)
 *  phone -> receiver  AUTH          mode(1) | HMAC(authKey, "C" | T)
 *  receiver -> phone  ACCEPT        HMAC(authKey, "S" | T)      (or REJECT reason)
 *
 * mode 0: phone proves it knows the pairing code. mode 1: phone proves it holds the key saved at pairing.
 * Both sides mix in the ECDH secret, so a recorded handshake cannot be used to read the stream.
 * After ACCEPT, every video/audio packet is AES-256-GCM sealed with the session key.
 */
class ClientResult(
    val receiverId: ByteArray,
    /** Receiver already knows this phone (so a saved key can be used). */
    val knowsPhone: Boolean,
    /** Set when the handshake finished. Null for a probe. */
    val channel: SecureChannel?,
    /** Key to save for next time. Set only after a successful code pairing. */
    val newSavedKey: ByteArray?,
    /** Session key (null for a probe). The display key is derived from it. */
    val sessionKey: ByteArray? = null,
)

object ClientHandshake {
    /**
     * @param code pairing code typed by the user, or null
     * @param savedKeyFor returns the saved key for a receiver id (hex), or null
     * @param probeOnly stop after SERVER_HELLO: only learn who the receiver is
     */
    fun run(
        inp: DataInputStream, out: DataOutputStream, phoneId: ByteArray,
        code: String?, savedKeyFor: (String) -> ByteArray?, probeOnly: Boolean,
    ): ClientResult {
        val eph = Crypto.newEphemeral()
        Frames.write(out, Proto.T_HELLO, byteArrayOf(Proto.VERSION.toByte()) + phoneId + eph.pub)

        val (type, p) = Frames.read(inp)
        if (type == Proto.T_REJECT) throw AuthException(p.firstOrNull()?.toInt() ?: 0, "rejected")
        if (type != Proto.T_SERVER_HELLO || p.size != 16 + 65 + 16 + 1) throw java.io.IOException("bad server hello")
        val receiverId = p.copyOfRange(0, 16)
        val recvPub = p.copyOfRange(16, 81)
        val nonce = p.copyOfRange(81, 97)
        val knows = p[97].toInt() == 1
        if (probeOnly) return ClientResult(receiverId, knows, null, null)

        val rid = Crypto.hex(receiverId)
        val saved = if (knows) savedKeyFor(rid) else null
        val mode: Int
        val secret: ByteArray
        if (saved != null) { mode = Proto.MODE_KEY; secret = saved }
        else {
            val c = code?.let { Crypto.normalizeCode(it) }
            if (c == null || c.length != Proto.CODE_LENGTH) throw NeedsCode(rid)
            mode = Proto.MODE_CODE; secret = c.toByteArray()
        }

        val t = Crypto.transcript(phoneId, receiverId, eph.pub, recvPub, nonce)
        val authKey = Crypto.authKey(secret, Crypto.ecdh(eph.priv, recvPub), t)
        Frames.write(out, Proto.T_AUTH, byteArrayOf(mode.toByte()) + Crypto.macClient(authKey, t))

        val (rt, rp) = Frames.read(inp)
        if (rt == Proto.T_REJECT) {
            val reason = rp.firstOrNull()?.toInt() ?: 0
            // The receiver forgot us, or the code was wrong: ask the user for the code.
            if (mode == Proto.MODE_KEY || reason == Proto.R_UNKNOWN) throw NeedsCode(rid)
            throw AuthException(reason, "wrong pairing code")
        }
        if (rt != Proto.T_ACCEPT || !Crypto.same(rp, Crypto.macServer(authKey, t))) {
            throw AuthException(Proto.R_BAD_CODE, "receiver could not prove who it is")
        }
        val session = Crypto.sessionKey(authKey, t)
        return ClientResult(
            receiverId, knows, SecureChannel(session),
            if (mode == Proto.MODE_CODE) Crypto.savedKey(authKey, t) else null,
            session,
        )
    }
}

class ServerResult(val phoneIdHex: String, val channel: SecureChannel, val newSavedKey: ByteArray?)

/** Receiver side. Create one per receiver app; call [serve] for each connection. */
class ServerAuth(
    private val receiverId: ByteArray,
    private val savedKeyFor: (String) -> ByteArray?,
    private val currentCode: () -> String,
    /** Called after a wrong code. Receiver should count failures and change the code. */
    private val onBadCode: () -> Unit,
) {
    /**
     * Runs the handshake on one connection.
     * Throws java.io.EOFException when the phone only probed (hung up after SERVER_HELLO).
     */
    fun serve(inp: DataInputStream, out: DataOutputStream): ServerResult {
        val (type, p) = Frames.read(inp)
        if (type != Proto.T_HELLO || p.size != 1 + 16 + 65) throw java.io.IOException("bad hello")
        if (p[0].toInt() != Proto.VERSION) {
            Frames.write(out, Proto.T_REJECT, byteArrayOf(Proto.R_VERSION.toByte()))
            throw AuthException(Proto.R_VERSION, "version mismatch")
        }
        val phoneId = p.copyOfRange(1, 17)
        val phonePub = p.copyOfRange(17, 82)
        val phoneHex = Crypto.hex(phoneId)
        val saved = savedKeyFor(phoneHex)

        val eph = Crypto.newEphemeral()
        val nonce = Crypto.random(16)
        Frames.write(out, Proto.T_SERVER_HELLO, receiverId + eph.pub + nonce + byteArrayOf(if (saved != null) 1 else 0))

        val (at, ap) = Frames.read(inp)   // EOF here means: probe only
        if (at != Proto.T_AUTH || ap.size != 1 + 32) throw java.io.IOException("bad auth")
        val mode = ap[0].toInt()
        val mac = ap.copyOfRange(1, 33)

        val secret: ByteArray = when (mode) {
            Proto.MODE_KEY -> saved ?: run {
                Frames.write(out, Proto.T_REJECT, byteArrayOf(Proto.R_UNKNOWN.toByte()))
                throw AuthException(Proto.R_UNKNOWN, "unknown phone")
            }
            Proto.MODE_CODE -> currentCode().toByteArray()
            else -> throw java.io.IOException("bad mode")
        }
        val t = Crypto.transcript(phoneId, receiverId, phonePub, eph.pub, nonce)
        val authKey = Crypto.authKey(secret, Crypto.ecdh(eph.priv, phonePub), t)
        if (!Crypto.same(mac, Crypto.macClient(authKey, t))) {
            Frames.write(out, Proto.T_REJECT, byteArrayOf((if (mode == Proto.MODE_KEY) Proto.R_UNKNOWN else Proto.R_BAD_CODE).toByte()))
            if (mode == Proto.MODE_CODE) onBadCode()
            throw AuthException(Proto.R_BAD_CODE, "bad proof")
        }
        Frames.write(out, Proto.T_ACCEPT, Crypto.macServer(authKey, t))
        return ServerResult(phoneHex, SecureChannel(Crypto.sessionKey(authKey, t)),
            if (mode == Proto.MODE_CODE) Crypto.savedKey(authKey, t) else null)
    }
}
