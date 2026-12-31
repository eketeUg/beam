package dev.cast.core

/**
 * Packets waiting to be sent. Keeps the stream live: when the network falls behind,
 * old media is dropped instead of queued, so delay never builds up.
 *
 * Video: if more than [maxVideo] frames wait, all queued video frames are dropped and
 * everything up to the next key frame is skipped (frames in between would decode as garbage).
 * [wantKey] then asks the encoder for a key frame. Codec headers (SPS/PPS) are never dropped.
 *
 * Audio: if more than [maxAudio] chunks wait, the oldest is dropped.
 */
class SendQueue(private val maxVideo: Int = 4, private val maxAudio: Int = 8) {
    class Packet(val type: Int, val data: ByteArray, val key: Boolean = false, val config: Boolean = false)

    private val q = ArrayDeque<Packet>()
    private val lock = Object()
    private var skipUntilKey = false
    @Volatile var closed = false
        private set

    /** True after a drop: the encoder should make a key frame now. The sender clears it. */
    @Volatile var wantKey = false
    var droppedVideo = 0L
        private set
    var droppedAudio = 0L
        private set

    fun putVideo(data: ByteArray, key: Boolean, config: Boolean) = synchronized(lock) {
        if (config) { q.addLast(Packet(Proto.T_VIDEO, data, key, true)); lock.notifyAll(); return }
        if (skipUntilKey && !key) { droppedVideo++; return }
        skipUntilKey = false
        val waiting = q.count { it.type == Proto.T_VIDEO && !it.config }
        if (waiting >= maxVideo) {
            // Behind: throw away the waiting frames. Keep only this one if it is a key frame.
            droppedVideo += q.count { it.type == Proto.T_VIDEO && !it.config }
            q.removeAll { it.type == Proto.T_VIDEO && !it.config }
            if (!key) {
                droppedVideo++
                skipUntilKey = true
                wantKey = true
                return
            }
        }
        q.addLast(Packet(Proto.T_VIDEO, data, key, false))
        lock.notifyAll()
    }

    fun putAudio(data: ByteArray) = synchronized(lock) {
        while (q.count { it.type == Proto.T_AUDIO } >= maxAudio) {
            val i = q.indexOfFirst { it.type == Proto.T_AUDIO }
            q.removeAt(i)
            droppedAudio++
        }
        q.addLast(Packet(Proto.T_AUDIO, data))
        lock.notifyAll()
    }

    /** Next packet, audio first (sound is more sensitive to gaps). Null on timeout or close. */
    fun take(timeoutMs: Long): Packet? = synchronized(lock) {
        val end = System.currentTimeMillis() + timeoutMs
        while (q.isEmpty() && !closed) {
            val left = end - System.currentTimeMillis()
            if (left <= 0) return null
            lock.wait(left)
        }
        if (q.isEmpty()) return null
        val i = q.indexOfFirst { it.type == Proto.T_AUDIO }
        // Video headers must go out before the frames after them, so only jump ahead of video frames.
        return if (i > 0 && q.subList(0, i).none { it.config }) q.removeAt(i) else q.removeFirst()
    }

    fun isEmpty() = synchronized(lock) { q.isEmpty() }

    fun close() = synchronized(lock) { closed = true; lock.notifyAll() }
}
