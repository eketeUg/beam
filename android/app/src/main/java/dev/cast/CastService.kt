package dev.cast

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.Display
import dev.cast.core.AuthException
import dev.cast.core.ClientHandshake
import dev.cast.core.Crypto
import dev.cast.core.Frames
import dev.cast.core.NeedsCode
import dev.cast.core.SecureChannel
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Captures screen + audio, sends packets to the Mac over TCP:
 * [u32 length][u8 type][payload]. type 0 = H.264 Annex-B, 1 = PCM 48k s16 stereo.
 */
class CastService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var socket: Socket? = null
    private var out: DataOutputStream? = null
    private var channel: SecureChannel? = null
    private val lock = Any()
    @Volatile private var running = false

    companion object {
        @Volatile var paused = false   // stop sending video and audio
        @Volatile var muted = false    // stop sending audio only
        @Volatile var needKey = false  // ask encoder for a full frame (after resume)
        @Volatile var audioState = "not started"
        @Volatile var audioPackets = 0L
        @Volatile var active = false
        @Volatile var target = ""
        @Volatile var lastError: String? = null
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("cast", "Casting", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "cast").setContentTitle("Beam: casting your screen")
            .setSmallIcon(android.R.drawable.ic_media_play).build()
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)

        val data = intent?.getParcelableExtra<Intent>("data") ?: return stopNow()
        val ip = intent.getStringExtra("ip") ?: return stopNow()
        val code = intent.getStringExtra("pair")
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = mpm.getMediaProjection(intent.getIntExtra("code", 0), data)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, null)
        paused = false; muted = false; needKey = false; audioPackets = 0
        active = true; lastError = null
        target = intent.getStringExtra("name") ?: ip
        running = true
        thread(name = "cast-main") { runCast(ip, code) }
        return START_NOT_STICKY
    }

    private fun stopNow(): Int { stopSelf(); return START_NOT_STICKY }

    private fun send(type: Int, bytes: ByteArray, len: Int) {
        synchronized(lock) {
            val o = out ?: return
            val ch = channel ?: return
            // Sealing and writing in one lock keeps packet numbers in order.
            Frames.write(o, type, ch.seal(type, bytes, len))
        }
    }

    private fun screenSize(): IntArray {
        val dm = DisplayMetrics()
        val d = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        @Suppress("DEPRECATION") d.getRealMetrics(dm)
        val scale = minOf(1f, 1920f / maxOf(dm.widthPixels, dm.heightPixels))
        // Encoder sizes must be even.
        return intArrayOf((dm.widthPixels * scale).toInt() and 1.inv(), (dm.heightPixels * scale).toInt() and 1.inv(), dm.densityDpi)
    }

    private fun runCast(ip: String, code: String?) {
        try {
            val s = Socket()
            s.connect(InetSocketAddress(ip, dev.cast.core.Proto.PORT), 5000)
            s.tcpNoDelay = true
            s.soTimeout = 8000           // handshake must be quick
            socket = s
            val inp = DataInputStream(s.getInputStream().buffered())
            val o = DataOutputStream(s.getOutputStream().buffered(1 shl 16))
            val res = ClientHandshake.run(inp, o, Keys.phoneId(this), code, { Keys.saved(this, it) }, false)
            res.newSavedKey?.let { Keys.save(this, Crypto.hex(res.receiverId), it) }
            s.soTimeout = 0
            channel = res.channel
            out = o
            startAudio()
            // One session per screen size. Rotation ends a session and starts the next.
            while (running) videoSession()
        } catch (e: NeedsCode) {
            Keys.forget(this, e.receiverIdHex)
            lastError = "Pairing needed. Tap the screen again and enter the code shown on it."
        } catch (e: AuthException) {
            lastError = "Wrong pairing code. Check the code on the screen and try again."
        } catch (e: EncoderError) {
            lastError = "This phone's video encoder refused the settings. Please report your phone model."
            e.printStackTrace()
        } catch (e: Exception) {
            if (running) lastError = "Could not connect. Is the other screen open, on the same Wi-Fi?"
            e.printStackTrace()
        } finally {
            stopSelf()
        }
    }

    private class EncoderError(cause: Throwable) : Exception(cause)

    private fun videoSession() {
        val (w, h, dpi) = screenSize().let { Triple(it[0], it[1], it[2]) }
        val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 12_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, 60)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_LATENCY, 0)
            setInteger(MediaFormat.KEY_PREPEND_HEADER_TO_SYNC_FRAMES, 1)
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        try {
            enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        } catch (e: IllegalArgumentException) {
            // Some encoders reject optional keys. Retry with only the required ones.
            enc.reset()
            fmt.removeKey(MediaFormat.KEY_PREPEND_HEADER_TO_SYNC_FRAMES)
            fmt.removeKey(MediaFormat.KEY_LATENCY)
            try {
                enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            } catch (e2: Exception) {
                enc.release()
                throw EncoderError(e2)
            }
        }
        val surface = enc.createInputSurface()
        enc.start()
        val d = display
        if (d == null) {
            display = projection!!.createVirtualDisplay("cast", w, h, dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surface, null, null)
        } else {
            d.resize(w, h, dpi)
            d.surface = surface
        }
        val info = MediaCodec.BufferInfo()
        try {
            while (running) {
                val idx = enc.dequeueOutputBuffer(info, 100_000)
                if (idx >= 0) {
                    val buf = enc.getOutputBuffer(idx)!!
                    val bytes = ByteArray(info.size)
                    buf.position(info.offset); buf.get(bytes)
                    if (!paused) send(0, bytes, bytes.size)
                    enc.releaseOutputBuffer(idx, false)
                }
                if (needKey) {
                    needKey = false
                    enc.setParameters(android.os.Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
                }
                val now = screenSize()
                if (now[0] != w || now[1] != h) break   // rotated: restart encoder
            }
        } finally {
            display?.surface = null
            try { enc.stop() } catch (_: Exception) {}
            enc.release()
            surface.release()
        }
    }

    private fun startAudio() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            audioState = "NO PERMISSION: allow Microphone for this app in phone Settings"
            return
        }
        try {
            val cfg = AudioPlaybackCaptureConfiguration.Builder(projection!!)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            val af = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build()
            val rec = AudioRecord.Builder().setAudioFormat(af).setAudioPlaybackCaptureConfig(cfg)
                .setBufferSizeInBytes(3840 * 8).build()
            rec.startRecording()
            audioState = "capturing"
            thread(name = "cast-audio") {
                val buf = ByteArray(3840)  // 20 ms
                try {
                    while (running) {
                        val n = rec.read(buf, 0, buf.size)
                        if (n > 0 && !muted && !paused) { send(1, buf, n); audioPackets++ }
                    }
                } catch (_: Exception) {
                } finally {
                    try { rec.stop() } catch (_: Exception) {}
                    rec.release()
                }
            }
        } catch (e: Exception) {
            audioState = "FAILED: ${e.message}"
            e.printStackTrace()  // video still works without audio
        }
    }

    override fun onDestroy() {
        running = false
        active = false
        try { socket?.close() } catch (_: Exception) {}
        try { display?.release() } catch (_: Exception) {}
        projection?.stop()
        super.onDestroy()
    }
}
