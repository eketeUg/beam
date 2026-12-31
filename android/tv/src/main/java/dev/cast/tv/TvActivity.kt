package dev.cast.tv

import android.app.Activity
import android.graphics.Color
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.cast.core.AuthException
import dev.cast.core.Crypto
import dev.cast.core.Frames
import dev.cast.core.ServerAuth
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

/**
 * Cast receiver for a TV box, stick or any Android device on an HDMI screen.
 * Listens on TCP 47555, advertises itself by Bonjour, plays video (H.264) and audio (PCM).
 * Packet: [u32 length][u8 type][payload]. type 0 = H.264 Annex-B, 1 = PCM 48k s16 stereo.
 */
class TvActivity : Activity() {
    private lateinit var surfaceView: SurfaceView
    private lateinit var status: TextView
    private lateinit var overlay: FrameLayout
    private lateinit var content: LinearLayout
    private val updater by lazy { dev.cast.update.Updater(this, "Beam-TV.apk") }
    private lateinit var codeView: TextView
    private lateinit var auth: ServerAuth
    @Volatile private var code = Crypto.newCode()
    private var badTries = 0
    @Volatile private var surface: Surface? = null
    @Volatile private var server: ServerSocket? = null
    @Volatile private var current: Socket? = null
    @Volatile private var alive = true
    private var nsd: NsdManager? = null
    private var reg: NsdManager.RegistrationListener? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val prefs = getSharedPreferences("beam_tv", MODE_PRIVATE)
        val receiverId = prefs.getString("receiver_id", null)?.let { Crypto.unhex(it) }
            ?: Crypto.random(16).also { prefs.edit().putString("receiver_id", Crypto.hex(it)).apply() }
        auth = ServerAuth(receiverId,
            { prefs.getString("p_$it", null)?.let { k -> Crypto.unhex(k) } },
            { code },
            { if (++badTries >= 3) { newCode() } })
        surfaceView = SurfaceView(this)
        val sp = resources.displayMetrics.density
        fun tv(t: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
            text = t; textSize = size; setTextColor(color); gravity = Gravity.CENTER
            if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        status = tv("Ready to receive", 26f, 0xFF4F8CFF.toInt()).apply { maxLines = 2 }
        // Show only the first address: one line is enough to find it.
        val ip = localIps().substringBefore(" /")
        val logoImg = android.widget.ImageView(this).apply { setImageResource(R.drawable.ic_beam) }
        // Logo breathes gently; rings spread out behind it.
        android.animation.ObjectAnimator.ofPropertyValuesHolder(
            logoImg,
            android.animation.PropertyValuesHolder.ofFloat("scaleX", 1f, 1.07f),
            android.animation.PropertyValuesHolder.ofFloat("scaleY", 1f, 1.07f)
        ).apply {
            duration = 1400; repeatMode = android.animation.ValueAnimator.REVERSE
            repeatCount = android.animation.ValueAnimator.INFINITE; start()
        }
        val logo = FrameLayout(this).apply {
            addView(RingsView(context), FrameLayout.LayoutParams(-1, -1))
            addView(logoImg, FrameLayout.LayoutParams((130 * sp).toInt(), (130 * sp).toInt(), Gravity.CENTER))
        }
        val chip = tv("${Build.MODEL}   \u2022   $ip", 20f, 0xFF9AA6C4.toInt()).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFF161D33.toInt()); cornerRadius = 40 * sp
            }
            setPadding((28 * sp).toInt(), (10 * sp).toInt(), (28 * sp).toInt(), (10 * sp).toInt())
        }
        // TV layout: brand on the left, pairing on the right.
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(logo, LinearLayout.LayoutParams((240 * sp).toInt(), (240 * sp).toInt()))
            addView(tv("Beam", 56f, Color.WHITE, true))
            addView(status, LinearLayout.LayoutParams(-2, -2).apply { topMargin = (4 * sp).toInt() })
            addView(chip, LinearLayout.LayoutParams(-2, -2).apply { topMargin = (22 * sp).toInt() })
        }
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(codeCard(sp))
            addView(tv("Open Beam on your phone\nand choose this screen", 18f, 0xFF9AA6C4.toInt()),
                LinearLayout.LayoutParams(-2, -2).apply { topMargin = (22 * sp).toInt() })
        }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(left, LinearLayout.LayoutParams((480 * sp).toInt(), -2))
            addView(right, LinearLayout.LayoutParams((440 * sp).toInt(), -2).apply { marginStart = (60 * sp).toInt() })
        }
        // Designed at a fixed 1000 x 560 dp, then scaled down to fit any screen. Never grows.
        val designW = (1000 * sp).toInt()
        val designH = (560 * sp).toInt()
        overlay = FrameLayout(this).apply {
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF0B1020.toInt(), 0xFF1B2A4A.toInt()))
            addView(content, FrameLayout.LayoutParams(designW, designH, Gravity.CENTER))
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                val s = minOf(1f, v.width * 0.94f / designW, v.height * 0.94f / designH)
                if (content.scaleX != s) { content.scaleX = s; content.scaleY = s }
            }
        }
        // Update banner, top right of the welcome screen. Reach it with the remote's arrows.
        overlay.addView(updater.banner, FrameLayout.LayoutParams((420 * sp).toInt(), -2, Gravity.TOP or Gravity.END).apply {
            topMargin = (24 * sp).toInt(); marginEnd = (24 * sp).toInt()
        })
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(surfaceView, FrameLayout.LayoutParams(-1, -1))
            addView(this@TvActivity.overlay, FrameLayout.LayoutParams(-1, -1))
        })
        updater.check()
        surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) { surface = h.surface }
            override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) {}
            override fun surfaceDestroyed(h: SurfaceHolder) { surface = null }
        })
        hideBars()
        introAnimation()
        thread(name = "tv-server") { serve() }
        advertise()
    }

    @Suppress("DEPRECATION")
    private fun hideBars() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideBars()
    }

    private fun localIps(): String =
        NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
            .filter { !it.isLoopbackAddress && it.address.size == 4 }
            .joinToString(" / ") { it.hostAddress ?: "" }

    private fun advertise() {
        val m = getSystemService(NSD_SERVICE) as NsdManager
        nsd = m
        val info = NsdServiceInfo().apply {
            serviceName = "Beam TV - " + Build.MODEL
            serviceType = "_beam._tcp."
            port = dev.cast.core.Proto.PORT
        }
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) {}
            override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) {}
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
        }
        reg = l
        m.registerService(info, NsdManager.PROTOCOL_DNS_SD, l)
    }

    private fun codeCard(sp: Float): LinearLayout {
        fun t(text: String, size: Float, color: Int, bold: Boolean = false, mono: Boolean = false) = TextView(this).apply {
            this.text = text; textSize = size; setTextColor(color); gravity = Gravity.CENTER
            if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
            if (mono) typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
        }
        codeView = t(Crypto.prettyCode(code), 44f, Color.WHITE, mono = true)
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFF161D33.toInt()); cornerRadius = 20 * sp
            }
            setPadding((40 * sp).toInt(), (16 * sp).toInt(), (40 * sp).toInt(), (16 * sp).toInt())
            addView(t("PAIRING CODE", 13f, 0xFF9AA6C4.toInt(), bold = true))
            addView(codeView)
            addView(t("Type it on your phone the first time. After that it connects by itself.", 14f, 0xFF9AA6C4.toInt()))
        }
    }

    /** A code works once, and changes after 3 wrong tries. */
    private fun newCode() {
        code = Crypto.newCode(); badTries = 0
        runOnUiThread { codeView.text = Crypto.prettyCode(code) }
    }

    private fun setStatus(t: String) = runOnUiThread {
        // Empty text = video is playing: hide the welcome screen.
        if (t.isEmpty()) {
            overlay.animate().alpha(0f).setDuration(400).withEndAction { overlay.visibility = View.GONE }.start()
        } else {
            status.text = t
            overlay.visibility = View.VISIBLE
            overlay.animate().alpha(1f).setDuration(350).start()
        }
    }

    /** Text slides up and fades in, one after another, when the welcome screen starts. */
    private fun introAnimation() {
        val sp = resources.displayMetrics.density
        val parts = (0 until content.childCount).flatMap { c ->
            val col = content.getChildAt(c) as LinearLayout
            (0 until col.childCount).map { col.getChildAt(it) }
        }
        for ((i, v) in parts.withIndex()) {
            v.alpha = 0f
            v.translationY = 28 * sp
            v.animate().alpha(1f).translationY(0f).setStartDelay(150L * i).setDuration(600)
                .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        }
    }

    private fun serve() {
        try {
            // reuseAddress: a restarted app can take the port back at once.
            val ss = ServerSocket()
            ss.reuseAddress = true
            var tries = 0
            while (true) {
                try { ss.bind(java.net.InetSocketAddress(dev.cast.core.Proto.PORT)); break }
                catch (e: java.net.BindException) { if (++tries > 10) throw e; Thread.sleep(500) }
            }
            server = ss
            while (alive) {
                val s = ss.accept()
                thread(name = "tv-conn") { handle(s) }
            }
        } catch (e: Exception) {
            if (alive) setStatus("Server error: ${e.message}")
        }
    }

    private fun handle(s: Socket) {
        s.tcpNoDelay = true
        s.soTimeout = 6000                 // a phone must finish the handshake quickly
        var dec: Decoder? = null
        var audio: AudioOut? = null
        var mine = false
        try {
            val input = DataInputStream(s.getInputStream().buffered(1 shl 16))
            val out = DataOutputStream(s.getOutputStream().buffered(1 shl 12))
            val r = auth.serve(input, out)  // throws if the phone only probed or failed the check
            s.soTimeout = 0
            r.newSavedKey?.let {
                getSharedPreferences("beam_tv", MODE_PRIVATE).edit().putString("p_${r.phoneIdHex}", Crypto.hex(it)).apply()
                newCode()                   // a code works once
            }
            current?.close()                // newest phone wins
            current = s
            mine = true
            setStatus("")
            dec = Decoder()
            audio = AudioOut()
            while (alive && !s.isClosed) {
                val (type, enc) = Frames.read(input)
                val plain = r.channel.open(type, enc)   // throws if the packet was changed: connection ends
                if (type == 0) dec.feed(plain) else if (type == 1) audio.feed(plain)
            }
        } catch (_: AuthException) {
        } catch (_: Exception) {
        } finally {
            dec?.release(); audio?.release()
            try { s.close() } catch (_: Exception) {}
            if (mine && current === s) { current = null; setStatus("Disconnected. Ready for the next cast.") }
        }
    }

    /** H.264 decoder. Re-created when the phone sends a new SPS/PPS (rotation). */
    private inner class Decoder {
        private var codec: MediaCodec? = null
        private var sps: ByteArray? = null
        private var pps: ByteArray? = null
        @Volatile private var open = true
        private var drain: Thread? = null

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

        private fun withStart(n: ByteArray) = byteArrayOf(0, 0, 0, 1) + n

        fun feed(packet: ByteArray) {
            var hasPicture = false
            for (n in nals(packet)) {
                when (n[0].toInt() and 0x1F) {
                    7 -> if (sps == null || !sps!!.contentEquals(n)) { sps = n; restart() }
                    8 -> if (pps == null || !pps!!.contentEquals(n)) { pps = n; restart() }
                    1, 5 -> hasPicture = true
                }
            }
            val c = codec ?: return
            if (!hasPicture) return
            try {
                val idx = c.dequeueInputBuffer(10_000)
                if (idx < 0) return          // decoder busy: drop frame, stay live
                val buf = c.getInputBuffer(idx)!!
                buf.clear(); buf.put(packet)
                c.queueInputBuffer(idx, 0, packet.size, System.nanoTime() / 1000, 0)
            } catch (_: Exception) {}
        }

        private fun restart() {
            val s = sps ?: return
            val p = pps ?: return
            val sf = surface ?: return
            stop()
            try {
                val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 1920, 1080).apply {
                    setByteBuffer("csd-0", java.nio.ByteBuffer.wrap(withStart(s)))
                    setByteBuffer("csd-1", java.nio.ByteBuffer.wrap(withStart(p)))
                    setInteger(MediaFormat.KEY_MAX_WIDTH, 1920)
                    setInteger(MediaFormat.KEY_MAX_HEIGHT, 1920)
                    if (Build.VERSION.SDK_INT >= 30) setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                }
                val c = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                c.configure(fmt, sf, null, 0)
                c.start()
                codec = c
                open = true
                drain = thread(name = "tv-drain") {
                    val info = MediaCodec.BufferInfo()
                    while (open && codec === c) {
                        try {
                            val o = c.dequeueOutputBuffer(info, 20_000)
                            if (o >= 0) c.releaseOutputBuffer(o, true)  // show at once
                        } catch (_: Exception) { break }
                    }
                }
            } catch (e: Exception) {
                setStatus("Decoder error: ${e.message}")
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

    /** Plays PCM on its own thread so slow audio never blocks video. */
    private inner class AudioOut {
        private val queue = LinkedBlockingQueue<ByteArray>(8)   // at most 160 ms waiting
        @Volatile private var open = true
        private val track: AudioTrack
        init {
            val min = AudioTrack.getMinBufferSize(48000, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(maxOf(min, 3840 * 4))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track.play()
            thread(name = "tv-audio") {
                while (open) {
                    val d = queue.poll(100, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
                    try { track.write(d, 0, d.size) } catch (_: Exception) { break }
                }
            }
        }
        // Full queue: drop the OLDEST chunk, so sound stays live instead of running late.
        fun feed(d: ByteArray) { while (!queue.offer(d)) queue.poll() }
        fun release() {
            open = false
            try { track.stop() } catch (_: Exception) {}
            track.release()
        }
    }

    override fun onDestroy() {
        alive = false
        try { reg?.let { nsd?.unregisterService(it) } } catch (_: Exception) {}
        try { current?.close() } catch (_: Exception) {}
        try { server?.close() } catch (_: Exception) {}
        super.onDestroy()
    }
}
