package dev.cast

import android.app.Activity
import android.app.Presentation
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Bundle
import android.view.Display
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.VideoView

/**
 * Second-screen mode: with a USB-C to HDMI cable (phone must support video out),
 * the video plays on the TV only. This screen is the remote.
 */
class SecondScreenActivity : Activity() {
    private lateinit var status: TextView
    private var presentation: TvPresentation? = null
    private var pendingUri: Uri? = null
    private lateinit var dm: DisplayManager

    private val listener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) { refresh() }
        override fun onDisplayRemoved(id: Int) { refresh() }
        override fun onDisplayChanged(id: Int) {}
    }

    class TvPresentation(ctx: Context, d: Display) : Presentation(ctx, d) {
        val video = VideoView(ctx)
        override fun onCreate(b: Bundle?) {
            super.onCreate(b)
            window?.decorView?.setBackgroundColor(Color.BLACK)
            setContentView(video)
        }
        fun play(u: Uri) {
            video.setVideoURI(u)
            video.setOnPreparedListener { it.start() }
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        dm = getSystemService(DisplayManager::class.java)
        status = Ui.text(this, "", 15f, Ui.MUTED)
        fun btn(t: String, f: () -> Unit) = Ui.button(this, t, Ui.CARD_HI, Ui.TEXT, f)
        val card = Ui.card(this).apply {
            addView(Ui.text(context, "Play on TV", 22f, Ui.TEXT, true))
            addView(status, Ui.lp(context, 6))
            addView(btn("Choose a video") {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type = "video/*"
                }, 7)
            }, Ui.lp(context, 16))
            addView(btn("Play / Pause") {
                presentation?.video?.let { if (it.isPlaying) it.pause() else it.start() }
            }, Ui.lp(context, 8))
            addView(LinearLayout(context).apply {
                addView(btn("Back 10 s") { presentation?.video?.let { it.seekTo(maxOf(0, it.currentPosition - 10_000)) } },
                    Ui.lp(context, 0, 0, 1f).apply { marginEnd = Ui.dp(context, 6) })
                addView(btn("Forward 10 s") { presentation?.video?.let { it.seekTo(it.currentPosition + 10_000) } },
                    Ui.lp(context, 0, 0, 1f))
            }, Ui.lp(context, 8))
            addView(Ui.button(context, "Stop", Ui.DANGER) { presentation?.dismiss(); presentation = null; refresh() }, Ui.lp(context, 8))
        }
        setContentView(android.widget.ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(Ui.dp(context, 20), Ui.dp(context, 44), Ui.dp(context, 20), Ui.dp(context, 20))
                addView(card)
            })
        })
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG
        dm.registerDisplayListener(listener, null)
        refresh()
    }

    private fun tvDisplay(): Display? =
        dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull()

    private fun refresh() {
        status.text = if (tvDisplay() != null) "TV connected. Choose a video."
        else "No TV found. Plug a USB-C to HDMI cable into the phone and the TV.\nWorks only on phones with video out (not most budget phones)."
    }

    @Deprecated("simple demo")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == 7 && res == RESULT_OK) {
            val u = data?.data ?: return
            try { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            val d = tvDisplay() ?: run { refresh(); return }
            presentation?.dismiss()
            presentation = TvPresentation(this, d).also { it.show(); it.play(u) }
            status.text = "Playing on the TV."
        }
    }

    override fun onDestroy() {
        dm.unregisterDisplayListener(listener)
        presentation?.dismiss()
        super.onDestroy()
    }
}
