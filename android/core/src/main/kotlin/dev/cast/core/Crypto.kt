package dev.cast.core

import java.io.DataInputStream
import java.io.DataOutputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Beam wire protocol, version 2. See README, "The wire protocol". */
object Proto {
    const val VERSION = 2
    const val PORT = 47555  // not 5555: adb uses that on TVs and emulators
    const val T_VIDEO = 0
    const val T_AUDIO = 1
    const val T_HELLO = 0x20
    const val T_SERVER_HELLO = 0x21
    const val T_AUTH = 0x22
    const val T_ACCEPT = 0x23
    const val T_REJECT = 0x24
    // Phone as Mac display (Mac sends the picture, the phone shows it).
    /** phone -> Mac, session key: mode(1: 0 mirror, 1 extend) | width(u32) | height(u32), in pixels */
    const val T_DISPLAY_REQ = 0x30
    /** phone -> Mac, session key: action(1: 0 down, 1 move, 2 up) | x(f32) | y(f32), 0..1 of the picture */
    const val T_TOUCH = 0x31
    /** phone -> Mac, session key: empty. Asks for a full frame. */
    const val T_KEYFRAME = 0x32
    /** Mac -> phone, display key: UTF-8 message to show. */
    const val T_DISPLAY_ERR = 0x34
    const val DISPLAY_MIRROR = 0
    const val DISPLAY_EXTEND = 1
    const val R_BAD_CODE = 1
    const val R_UNKNOWN = 2
    const val R_VERSION = 4
    const val MODE_CODE = 0
    const val MODE_KEY = 1
    const val MAX_FRAME = 8_000_000
    /** No 0, 1, I, L, O, U: easy to read and type. 30 symbols, 8 chars = about 39 bits. */
    const val CODE_ALPHABET = "23456789ABCDEFGHJKMNPQRSTVWXYZ"
    const val CODE_LENGTH = 8
}

/** Handshake failed. [reason] is one of Proto.R_*; the other side was already told. */
class AuthException(val reason: Int, msg: String) : Exception(msg)

/** The receiver wants a pairing code and the phone has none (or the saved key is no longer valid). */
class NeedsCode(val receiverIdHex: String) : Exception("pairing code needed")

object Crypto {
    private val rng = SecureRandom()

    fun random(n: Int) = ByteArray(n).also { rng.nextBytes(it) }
    fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    fun unhex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }

    fun sha256(vararg parts: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        parts.forEach { md.update(it) }
        return md.digest()
    }

    fun hmac(key: ByteArray, vararg parts: ByteArray): ByteArray {
        val m = Mac.getInstance("HmacSHA256")
        m.init(SecretKeySpec(key, "HmacSHA256"))
        parts.forEach { m.update(it) }
        return m.doFinal()
    }

    /** HKDF-SHA256 (RFC 5869), output 32 bytes. */
    fun hkdf(ikm: ByteArray, salt: ByteArray, info: String): ByteArray {
        val prk = hmac(salt, ikm)
        return hmac(prk, info.toByteArray(), byteArrayOf(1))
    }

    fun newCode(): String =
        buildString { repeat(Proto.CODE_LENGTH) { append(Proto.CODE_ALPHABET[rng.nextInt(Proto.CODE_ALPHABET.length)]) } }

    fun normalizeCode(s: String) = s.uppercase().filter { it in Proto.CODE_ALPHABET }
    fun prettyCode(c: String) = c.substring(0, 4) + "-" + c.substring(4)

    // ---- P-256 key agreement. Public keys travel as 65 bytes: 04 || X || Y. ----

    class Ephemeral(val priv: PrivateKey, val pub: ByteArray)

    private val ecParams: ECParameterSpec by lazy {
        AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }
            .getParameterSpec(ECParameterSpec::class.java)
    }

    private fun fixed32(v: BigInteger): ByteArray {
        val b = v.toByteArray()
        val out = ByteArray(32)
        val n = minOf(32, b.size)
        System.arraycopy(b, b.size - n, out, 32 - n, n)
        return out
    }

    fun newEphemeral(): Ephemeral {
        val g = KeyPairGenerator.getInstance("EC")
        g.initialize(ECGenParameterSpec("secp256r1"))
        val kp = g.generateKeyPair()
        val w = (kp.public as ECPublicKey).w
        return Ephemeral(kp.private, byteArrayOf(4) + fixed32(w.affineX) + fixed32(w.affineY))
    }

    fun ecdh(priv: PrivateKey, peerPub: ByteArray): ByteArray {
        require(peerPub.size == 65 && peerPub[0].toInt() == 4) { "bad public key" }
        val x = BigInteger(1, peerPub.copyOfRange(1, 33))
        val y = BigInteger(1, peerPub.copyOfRange(33, 65))
        val pub = KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), ecParams))
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(priv)
        ka.doPhase(pub, true)
        return ka.generateSecret()
    }

    fun transcript(phoneId: ByteArray, receiverId: ByteArray, phonePub: ByteArray, recvPub: ByteArray, nonce: ByteArray) =
        sha256("beam2".toByteArray(), phoneId, receiverId, phonePub, recvPub, nonce)

    /** Key that proves both sides know the secret (pairing code or saved key) and the same ECDH secret. */
    fun authKey(secret: ByteArray, shared: ByteArray, t: ByteArray) = hkdf(secret + shared, t, "beam auth v2")
    fun sessionKey(authKey: ByteArray, t: ByteArray) = hkdf(authKey, t, "beam session v2")
    fun savedKey(authKey: ByteArray, t: ByteArray) = hkdf(authKey, t, "beam ltk v2")
    /** Key for the Mac -> phone direction. Separate from the session key, so the two counters never share a nonce. */
    fun displayKey(sessionKey: ByteArray) = hkdf(sessionKey, "beam-display".toByteArray(), "beam display v2")
    fun macClient(authKey: ByteArray, t: ByteArray) = hmac(authKey, "C".toByteArray(), t)
    fun macServer(authKey: ByteArray, t: ByteArray) = hmac(authKey, "S".toByteArray(), t)
    fun same(a: ByteArray, b: ByteArray) = MessageDigest.isEqual(a, b)
}

/** AES-256-GCM for the media stream. One direction, counter nonce, packet type as authenticated data. */
class SecureChannel(key: ByteArray) {
    private val sk = SecretKeySpec(key, "AES")
    private var sendCtr = 0L
    private var recvCtr = 0L

    private fun nonce(c: Long) = ByteBuffer.allocate(12).putInt(0).putLong(c).array()

    fun seal(type: Int, plain: ByteArray, len: Int = plain.size): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, sk, GCMParameterSpec(128, nonce(sendCtr++)))
        c.updateAAD(byteArrayOf(type.toByte()))
        return c.doFinal(plain, 0, len)
    }

    fun open(type: Int, data: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, sk, GCMParameterSpec(128, nonce(recvCtr++)))
        c.updateAAD(byteArrayOf(type.toByte()))
        return c.doFinal(data)
    }
}

object Frames {
    fun write(out: DataOutputStream, type: Int, payload: ByteArray, len: Int = payload.size) {
        out.writeInt(len + 1)
        out.writeByte(type)
        out.write(payload, 0, len)
        out.flush()
    }

    fun read(inp: DataInputStream): Pair<Int, ByteArray> {
        val len = inp.readInt()
        if (len < 1 || len > Proto.MAX_FRAME) throw java.io.IOException("bad frame length $len")
        val type = inp.readUnsignedByte()
        val p = ByteArray(len - 1)
        inp.readFully(p)
        return type to p
    }
}
