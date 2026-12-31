package dev.cast

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.view.Surface
import java.nio.ByteBuffer
import kotlin.concurrent.thread

/**
 * Plays an Annex-B H.264 stream on a Surface, as live as possible (no buffering).
 * Re-creates the decoder when SPS/PPS change. Reports the picture size through [onSize].
 */
class H264Player(private val surface: Surface, private val onSize: (Int, Int) -> Unit) {
    private var codec: MediaCodec? = null
    private var sps: ByteArray? = null
    private var pps: ByteArray? = null
    @Volatile private var open = true

    private fun nals(d: ByteArray): List<ByteArray> {
        val starts = ArrayList<IntArray>()
        var i = 0
        while (i + 3 <= d.size) {
            if (d[i].toInt() == 0 && d[i + 1].toInt() == 0 && d[i + 2].toInt() == 1) { starts.add(intArrayOf(i, 3)); i += 3 }
            else if (i + 4 <= d.size && d[i].toInt() == 0 && d[i + 1].toInt() == 0 && d[i + 2].toInt() == 0 && d[i + 3].toInt() == 1) { starts.add(intArrayOf(i, 4)); i += 4 }
            else i++
        }
        return starts.mapIndexed { k, s ->
            val end = if (k + 1 < starts.size) starts[k + 1][0] else d.size
            d.copyOfRange(s[0] + s[1], end)
        }.filter { it.isNotEmpty() }
    }

    /** Returns false when the frame could not be shown (no decoder yet): ask for a key frame. */
    fun feed(packet: ByteArray): Boolean {
        var hasPicture = false
        for (n in nals(packet)) {
            when (n[0].toInt() and 0x1F) {
                7 -> if (sps?.contentEquals(n) != true) { sps = n; restart() }
                8 -> if (pps?.contentEquals(n) != true) { pps = n; restart() }
                1, 5 -> hasPicture = true
            }
        }
        val c = codec ?: return false
        if (!hasPicture) return true
        return try {
            val idx = c.dequeueInputBuffer(10_000)
            if (idx < 0) return true            // decoder busy: drop this frame, stay live
            val buf = c.getInputBuffer(idx)!!
            buf.clear(); buf.put(packet)
            c.queueInputBuffer(idx, 0, packet.size, System.nanoTime() / 1000, 0)
            true
        } catch (_: Exception) { false }
    }

    private fun restart() {
        val s = sps ?: return
        val p = pps ?: return
        stop()
        try {
            val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 1920, 1080).apply {
                setByteBuffer("csd-0", ByteBuffer.wrap(byteArrayOf(0, 0, 0, 1) + s))
                setByteBuffer("csd-1", ByteBuffer.wrap(byteArrayOf(0, 0, 0, 1) + p))
                setInteger(MediaFormat.KEY_MAX_WIDTH, 4096)
                setInteger(MediaFormat.KEY_MAX_HEIGHT, 4096)
                if (Build.VERSION.SDK_INT >= 30) setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            }
            val c = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            c.configure(fmt, surface, null, 0)
            c.start()
            codec = c
            open = true
            thread(name = "beam-display-drain") {
                val info = MediaCodec.BufferInfo()
                while (open && codec === c) {
                    try {
                        val o = c.dequeueOutputBuffer(info, 20_000)
                        if (o >= 0) c.releaseOutputBuffer(o, true)          // show at once
                        else if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            val f = c.outputFormat
                            val w = if (f.containsKey("crop-right")) f.getInteger("crop-right") - f.getInteger("crop-left") + 1 else f.getInteger(MediaFormat.KEY_WIDTH)
                            val h = if (f.containsKey("crop-bottom")) f.getInteger("crop-bottom") - f.getInteger("crop-top") + 1 else f.getInteger(MediaFormat.KEY_HEIGHT)
                            onSize(w, h)
                        }
                    } catch (_: Exception) { break }
                }
            }
        } catch (_: Exception) {
            codec = null
        }
    }

    private fun stop() {
        open = false
        val c = codec
        codec = null
        try { c?.stop() } catch (_: Exception) {}
        try { c?.release() } catch (_: Exception) {}
    }

    fun release() = stop()
}
