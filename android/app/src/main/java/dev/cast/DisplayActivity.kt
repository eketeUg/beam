package dev.cast

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import dev.cast.core.AuthException
import dev.cast.core.ClientHandshake
import dev.cast.core.Crypto
import dev.cast.core.Frames
import dev.cast.core.NeedsCode
import dev.cast.core.Proto
import dev.cast.core.SecureChannel
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import kotlin.concurrent.thread

/**
 * The phone as a Mac screen. Fullscreen, landscape. The Mac sends H.264 frames (sealed with
 * the display key); touches go back to the Mac as clicks and drags (sealed with the session key).
 * Back closes it, and the Mac removes the extra screen.
 */
class DisplayActivity : Activity() {
    private lateinit var video: SurfaceView
    private lateinit var status: TextView
    private lateinit var root: FrameLayout
    @Volatile private var socket: Socket? = null
    @Volatile private var out: DataOutputStream? = null
    @Volatile private var up: SecureChannel? = null
    @Volatile private var alive = true
    private var player: H264Player? = null
    private var picW = 16
    private var picH = 9
    private var lastMove = 0L
    @Volatile private var macError: String? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        video = SurfaceView(this)
        status = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 18f; gravity = Gravity.CENTER
            setShadowLayer(6f, 0f, 0f, Color.BLACK)
            text = "Connecting to ${intent.getStringExtra("name") ?: "your Mac"}..."
        }
        root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(video, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
            addView(status, FrameLayout.LayoutParams(-1, -1))
        }
        setContentView(root)
        hideBars()
        root.setOnTouchListener { _, e -> onTouch(e); true }
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fitVideo() }
        video.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) {
                if (player == null) {
                    player = H264Player(h.surface) { w, hh -> runOnUiThread { picW = w; picH = hh; fitVideo() } }
                    thread(name = "beam-display") { run() }
                }
            }
            override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) {}
            override fun surfaceDestroyed(h: SurfaceHolder) { finish() }
        })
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

    /** Keep the picture's shape: fit it inside the screen, black bars on the sides. */
    private fun fitVideo() {
        val W = root.width.toFloat(); val H = root.height.toFloat()
        if (W <= 0 || H <= 0) return
        val s = minOf(W / picW, H / picH)
        val lp = video.layoutParams as FrameLayout.LayoutParams
        val w = (picW * s).toInt(); val h = (picH * s).toInt()
        if (lp.width != w || lp.height != h) { lp.width = w; lp.height = h; video.layoutParams = lp }
    }

    private fun setStatus(t: String?) = runOnUiThread {
        status.text = t ?: ""
        status.visibility = if (t == null) View.GONE else View.VISIBLE
    }

    private fun send(type: Int, payload: ByteArray) {
        val o = out ?: return
        val ch = up ?: return
        thread(name = "beam-display-send") {
            try { synchronized(o) { Frames.write(o, type, ch.seal(type, payload)) } } catch (_: Exception) {}
        }
    }

    /** Touch -> 0..1 of the picture -> Mac click or drag. Moves are capped at about 120 a second. */
    private fun onTouch(e: MotionEvent) {
        val action = when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> 0
            MotionEvent.ACTION_MOVE -> 1
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> 2
            else -> return
        }
        val now = System.currentTimeMillis()
        if (action == 1 && now - lastMove < 8) return
        lastMove = now
        val x = ((e.x - video.left) / video.width.coerceAtLeast(1)).coerceIn(0f, 1f)
        val y = ((e.y - video.top) / video.height.coerceAtLeast(1)).coerceIn(0f, 1f)
        send(Proto.T_TOUCH, ByteBuffer.allocate(9).put(action.toByte()).putFloat(x).putFloat(y).array())
    }

    /** Phone pixels, landscape, capped at 2560 wide, even numbers. */
    private fun phoneSize(): Pair<Int, Int> {
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION") windowManager.defaultDisplay.getRealMetrics(dm)
        var w = maxOf(dm.widthPixels, dm.heightPixels)
        var h = minOf(dm.widthPixels, dm.heightPixels)
        if (w > 2560) { h = h * 2560 / w; w = 2560 }
        return (w and 1.inv()) to (h and 1.inv())
    }

    private fun run() {
        val ip = intent.getStringExtra("ip") ?: return finish()
        val code = intent.getStringExtra("pair")
        val mode = intent.getIntExtra("mode", Proto.DISPLAY_EXTEND)
        try {
            val s = Socket()
            s.connect(InetSocketAddress(ip, Proto.PORT), 5000)
            s.tcpNoDelay = true
            s.soTimeout = 8000
            socket = s
            val inp = DataInputStream(s.getInputStream().buffered(1 shl 16))
            val o = DataOutputStream(s.getOutputStream().buffered(1 shl 12))
            val r = ClientHandshake.run(inp, o, Keys.phoneId(this), code, { Keys.saved(this, it) }, false)
            r.newSavedKey?.let { Keys.save(this, Crypto.hex(r.receiverId), it) }
            up = r.channel
            out = o
            val down = SecureChannel(Crypto.displayKey(r.sessionKey!!))
            val (w, h) = phoneSize()
            send(Proto.T_DISPLAY_REQ, ByteBuffer.allocate(9).put(mode.toByte()).putInt(w).putInt(h).array())
            setStatus(if (mode == Proto.DISPLAY_EXTEND) "Adding this phone as a screen..." else "Waiting for your Mac's picture...")
            s.soTimeout = 0
            var shown = false
            var askedKey = 0L
            while (alive) {
                val (type, enc) = Frames.read(inp)
                val plain = down.open(type, enc)     // throws if changed: the connection ends
                when (type) {
                    Proto.T_VIDEO -> {
                        val ok = player?.feed(plain) ?: false
                        if (ok && !shown) { shown = true; setStatus(null) }
                        val now = System.currentTimeMillis()
                        if (!ok && now - askedKey > 1000) { askedKey = now; send(Proto.T_KEYFRAME, ByteArray(0)) }
                    }
                    Proto.T_DISPLAY_ERR -> { macError = String(plain); setStatus(macError) }
                }
            }
        } catch (e: NeedsCode) {
            Keys.forget(this, e.receiverIdHex)
            setStatus("Pairing needed. Go back and tap the Mac again.")
        } catch (e: AuthException) {
            setStatus("Wrong pairing code. Go back and try again.")
        } catch (e: Exception) {
            // Keep the Mac's own reason (for example a missing permission) on screen.
            if (alive) setStatus(macError ?: "Disconnected. Is Beam Receiver open on your Mac?")
        }
    }

    override fun onDestroy() {
        alive = false
        try { socket?.close() } catch (_: Exception) {}
        player?.release()
        super.onDestroy()
    }
}
