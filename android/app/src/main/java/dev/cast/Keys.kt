package dev.cast

import android.content.Context
import dev.cast.core.Crypto

/** This phone's id, and the keys it saved when it paired with a receiver. Private to the app. */
object Keys {
    private fun p(c: Context) = c.getSharedPreferences("beam_keys", Context.MODE_PRIVATE)

    fun phoneId(c: Context): ByteArray {
        p(c).getString("phone_id", null)?.let { return Crypto.unhex(it) }
        val id = Crypto.random(16)
        p(c).edit().putString("phone_id", Crypto.hex(id)).apply()
        return id
    }

    fun saved(c: Context, receiverHex: String): ByteArray? =
        p(c).getString("k_$receiverHex", null)?.let { Crypto.unhex(it) }

    fun save(c: Context, receiverHex: String, key: ByteArray) {
        p(c).edit().putString("k_$receiverHex", Crypto.hex(key)).apply()
    }

    fun forget(c: Context, receiverHex: String) {
        p(c).edit().remove("k_$receiverHex").apply()
    }
}
