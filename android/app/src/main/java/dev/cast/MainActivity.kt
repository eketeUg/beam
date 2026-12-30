package dev.cast

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Bundle
import android.os.Handler
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    private var pendingIp = ""
    private var pendingName = ""
    private var nsd: NsdManager? = null
    private var discovery: NsdManager.DiscoveryListener? = null
    private val seen = HashSet<String>()
    private val ui by lazy { Handler(mainLooper) }
    private var pulse: android.animation.ObjectAnimator? = null

    private lateinit var devices: LinearLayout
    private lateinit var emptyHint: TextView
    private lateinit var errorText: TextView
    private lateinit var findCard: LinearLayout
    private lateinit var castCard: LinearLayout
    private lateinit var castTitle: TextView
    private lateinit var castSound: TextView
    private lateinit var pauseBtn: TextView
    private lateinit var muteBtn: TextView
    private lateinit var manualBox: LinearLayout
    private lateinit var ipBox: EditText

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val c = this
        val prefs = getSharedPreferences("beam", Context.MODE_PRIVATE)
        fun dp(v: Int) = Ui.dp(c, v)

        // Header
        val header = LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(c).apply { setImageResource(R.drawable.ic_beam) }, LinearLayout.LayoutParams(dp(56), dp(56)))
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), 0, 0, 0)
                addView(Ui.text(c, "Beam", 30f, Ui.TEXT, true))
                addView(Ui.text(c, "Cast your phone to any screen", 14f, Ui.MUTED))
            })
        }

        // Finding screens
        errorText = Ui.text(c, "", 14f, Ui.DANGER).apply { visibility = View.GONE }
        devices = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        emptyHint = Ui.text(c, "Looking for screens on your Wi-Fi...\nOpen Beam on your TV or Mac.", 15f, Ui.MUTED)
        ipBox = EditText(c).apply {
            hint = "Screen address, e.g. 192.168.1.20"
            setHintTextColor(Ui.MUTED); setTextColor(Ui.TEXT)
            inputType = InputType.TYPE_CLASS_PHONE
            setText(prefs.getString("ip", ""))
            background = Ui.round(c, Ui.CARD_HI, 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        manualBox = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(ipBox, Ui.lp(c, 8))
            addView(Ui.button(c, "Cast to this address", Ui.ACCENT) {
                ask(ipBox.text.toString().trim(), ipBox.text.toString().trim())
            }, Ui.lp(c, 8))
        }
        findCard = Ui.card(c).apply {
            addView(Ui.text(c, "Screens nearby", 18f, Ui.TEXT, true))
            addView(emptyHint, Ui.lp(c, 10))
            addView(devices, Ui.lp(c, 6))
            addView(Ui.button(c, "Enter address by hand", Ui.CARD_HI, Ui.MUTED) {
                manualBox.visibility = if (manualBox.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }, Ui.lp(c, 10))
            addView(manualBox)
        }

        // Casting controls
        castTitle = Ui.text(c, "", 20f, Ui.TEXT, true)
        castSound = Ui.text(c, "", 14f, Ui.MUTED)
        pauseBtn = Ui.button(c, "Pause") {
            CastService.paused = !CastService.paused
            if (!CastService.paused) CastService.needKey = true
        }
        muteBtn = Ui.button(c, "Mute") { CastService.muted = !CastService.muted }
        val stopBtn = Ui.button(c, "Stop", Ui.DANGER) { stopService(Intent(c, CastService::class.java)) }
        castCard = Ui.card(c, Ui.CARD).apply {
            visibility = View.GONE
            addView(castTitle)
            addView(castSound, Ui.lp(c, 4))
            addView(LinearLayout(c).apply {
                addView(pauseBtn, Ui.lp(c, 0, 0, 1f).apply { marginEnd = dp(6) })
                addView(muteBtn, Ui.lp(c, 0, 0, 1f).apply { marginEnd = dp(6) })
                addView(stopBtn, Ui.lp(c, 0, 0, 1f))
            }, Ui.lp(c, 16))
        }

        // Extras
        val extras = Ui.card(c).apply {
            addView(Ui.text(c, "More ways to beam", 18f, Ui.TEXT, true))
            addView(Ui.button(c, "USB cable to Mac") { ask("127.0.0.1", "Mac (USB)") }, Ui.lp(c, 10))
            addView(Ui.text(c, "On the Mac, run usb.sh first.", 12f, Ui.MUTED), Ui.lp(c, 4))
            addView(Ui.button(c, "Play a video on a TV with HDMI cable") {
                startActivity(Intent(c, SecondScreenActivity::class.java))
            }, Ui.lp(c, 12))
        }

        val column = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(44), dp(20), dp(28))
            addView(header)
            addView(errorText, Ui.lp(c, 16))
            addView(castCard, Ui.lp(c, 20))
            addView(findCard, Ui.lp(c, 20))
            addView(extras, Ui.lp(c, 16))
        }
        setContentView(android.widget.FrameLayout(c).apply {
            setBackgroundColor(Ui.BG)
            addView(ScrollView(c).apply {
                isFillViewport = true
                addView(column)
            })
            if (b == null && !CastService.active) addView(splash())
        })
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG

        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.RECORD_AUDIO), 1)
        findScreens()
        ui.post(object : Runnable {
            override fun run() { refresh(); ui.postDelayed(this, 500) }
        })
    }

    /** Logo screen: logo pops in with rings, then fades away revealing the app. */
    private fun splash(): View {
        val c = this
        val logo = ImageView(c).apply {
            setImageResource(R.drawable.ic_beam)
            scaleX = 0.5f; scaleY = 0.5f; alpha = 0f
        }
        val name = Ui.text(c, "Beam", 40f, Ui.TEXT, true).apply { alpha = 0f; translationY = Ui.dp(c, 20).toFloat() }
        val tag = Ui.text(c, "Cast to any screen", 15f, Ui.MUTED).apply { alpha = 0f }
        val box = android.widget.FrameLayout(c).apply {
            addView(RingsView(c), android.widget.FrameLayout.LayoutParams(-1, -1))
            addView(logo, android.widget.FrameLayout.LayoutParams(Ui.dp(c, 120), Ui.dp(c, 120), Gravity.CENTER))
        }
        val root = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Ui.BG)
            isClickable = true
            addView(box, LinearLayout.LayoutParams(Ui.dp(c, 300), Ui.dp(c, 300)))
            addView(name); addView(tag, Ui.lp(c, 4, -2))
            layoutParams = android.widget.FrameLayout.LayoutParams(-1, -1)
        }
        logo.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(650)
            .setInterpolator(android.view.animation.OvershootInterpolator(1.6f)).start()
        name.animate().alpha(1f).translationY(0f).setStartDelay(300).setDuration(500).start()
        tag.animate().alpha(1f).setStartDelay(550).setDuration(500).start()
        root.animate().alpha(0f).setStartDelay(1900).setDuration(450).withEndAction {
            (root.parent as? android.view.ViewGroup)?.removeView(root)
        }.start()
        return root
    }

    private fun refresh() {
        val active = CastService.active
        Ui.fadeTo(castCard, active)
        Ui.fadeTo(findCard, !active)
        val err = CastService.lastError
        errorText.text = err ?: ""
        Ui.fadeTo(errorText, !active && err != null)
        // Soft pulse on the "Casting to" line while live.
        val live = active && !CastService.paused
        if (live && pulse == null) {
            pulse = android.animation.ObjectAnimator.ofFloat(castTitle, "alpha", 1f, 0.55f).apply {
                duration = 900; repeatMode = android.animation.ValueAnimator.REVERSE
                repeatCount = android.animation.ValueAnimator.INFINITE; start()
            }
        } else if (!live && pulse != null) {
            pulse?.cancel(); pulse = null; castTitle.alpha = 1f
        }
        if (active) {
            castTitle.text = (if (CastService.paused) "\u23F8  Paused: " else "\u25CF  Casting to ") + CastService.target
            castSound.text = when {
                CastService.muted -> "Sound is muted"
                CastService.audioState == "capturing" -> "Sound is on"
                CastService.audioState.startsWith("NO PERMISSION") -> "No sound: allow Microphone for Beam in phone Settings"
                CastService.audioState.startsWith("FAILED") -> "No sound: ${CastService.audioState}"
                else -> "Starting sound..."
            }
            pauseBtn.text = if (CastService.paused) "Resume" else "Pause"
            muteBtn.text = if (CastService.muted) "Unmute" else "Mute"
        }
        emptyHint.visibility = if (seen.isEmpty()) View.VISIBLE else View.GONE
    }

    /** Bonjour: Beam on a Mac or TV advertises _beam._tcp. */
    private fun findScreens() {
        val m = getSystemService(Context.NSD_SERVICE) as NsdManager
        nsd = m
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) {}
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onServiceLost(s: NsdServiceInfo) {}
            override fun onServiceFound(s: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                m.resolveService(s, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(s: NsdServiceInfo, e: Int) {
                        // Only one resolve at a time: try again shortly.
                        ui.postDelayed({ onServiceFound(s) }, 700)
                    }
                    override fun onServiceResolved(s: NsdServiceInfo) {
                        val host = s.host?.hostAddress ?: return
                        runOnUiThread { addDevice(s.serviceName, host) }
                    }
                })
            }
        }
        discovery = l
        m.discoverServices("_beam._tcp.", NsdManager.PROTOCOL_DNS_SD, l)
    }

    private fun addDevice(rawName: String, host: String) {
        if (!seen.add(host)) return
        val isTv = rawName.contains("TV", ignoreCase = true)
        val name = rawName.removePrefix("Beam - ").removePrefix("Beam TV - ")
        val c = this
        devices.addView(Ui.card(c, Ui.CARD_HI).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(Ui.text(c, if (isTv) "\uD83D\uDCFA" else "\uD83D\uDCBB", 28f))
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(Ui.dp(c, 14), 0, 0, 0)
                addView(Ui.text(c, name, 17f, Ui.TEXT, true))
                addView(Ui.text(c, "Tap to cast  \u2022  $host", 13f, Ui.MUTED))
            })
            isClickable = true
            setOnClickListener { ask(host, name) }
        }, Ui.lp(c, 8))
        val added = devices.getChildAt(devices.childCount - 1)
        added.alpha = 0f
        added.translationX = Ui.dp(c, 40).toFloat()
        added.animate().alpha(1f).translationX(0f).setDuration(380)
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        refresh()
    }

    private fun ask(ip: String, name: String) {
        if (ip.isEmpty()) return
        pendingIp = ip; pendingName = name
        getSharedPreferences("beam", Context.MODE_PRIVATE).edit().putString("ip", ipBox.text.toString()).apply()
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(mpm.createScreenCaptureIntent(), 42)
    }

    @Deprecated("simple demo")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == 42 && res == RESULT_OK && data != null) {
            val i = Intent(this, CastService::class.java)
                .putExtra("code", res).putExtra("data", data)
                .putExtra("ip", pendingIp).putExtra("name", pendingName)
            startForegroundService(i)
        }
    }

    override fun onDestroy() {
        try { discovery?.let { nsd?.stopServiceDiscovery(it) } } catch (_: Exception) {}
        super.onDestroy()
    }
}
