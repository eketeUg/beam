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
import dev.cast.core.ClientHandshake
import dev.cast.core.Crypto
import dev.cast.core.Proto
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private var pendingIp = ""
    private var pendingName = ""
    private var pendingCode: String? = null
    @Volatile private var localMsg: String? = null
    private var nsd: NsdManager? = null
    private var discovery: NsdManager.DiscoveryListener? = null
    private val seen = HashSet<String>()
    private val macs = LinkedHashMap<String, String>()   // host -> name, Macs only (for "use as Mac screen")
    private val ui by lazy { Handler(mainLooper) }
    private val updater by lazy { dev.cast.update.Updater(this, "Beam-phone.apk") }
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

        // Phone as Mac screen
        val macScreen = Ui.card(c).apply {
            addView(Ui.text(c, "Use this phone as a Mac screen", 18f, Ui.TEXT, true))
            addView(Ui.text(c, "Your Mac sends its picture here. Touch to click and drag.", 13f, Ui.MUTED), Ui.lp(c, 4))
            addView(LinearLayout(c).apply {
                addView(Ui.button(c, "Second screen", Ui.ACCENT) { useAsMacScreen(Proto.DISPLAY_EXTEND) },
                    Ui.lp(c, 0, 0, 1f).apply { marginEnd = dp(8) })
                addView(Ui.button(c, "Mirror") { useAsMacScreen(Proto.DISPLAY_MIRROR) }, Ui.lp(c, 0, 0, 1f))
            }, Ui.lp(c, 12))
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
            addView(updater.banner, Ui.lp(c, 16))
            addView(errorText, Ui.lp(c, 16))
            addView(castCard, Ui.lp(c, 20))
            addView(findCard, Ui.lp(c, 20))
            addView(macScreen, Ui.lp(c, 16))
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
        updater.check()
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
        val err = localMsg ?: CastService.lastError
        if (err != null) errorText.text = err
        errorText.setTextColor(if (localMsg != null) Ui.MUTED else Ui.DANGER)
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
        if (!isTv) macs[host] = name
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

    /** Phone as Mac screen: pick a Mac, pair if needed, then open the full-screen display. */
    private fun useAsMacScreen(mode: Int) {
        val choices = macs.entries.map { it.key to it.value } + listOf("127.0.0.1" to "Mac over USB cable")
        val open = { ip: String, name: String ->
            ask(ip, name, "Pair") { code ->
                startActivity(Intent(this, DisplayActivity::class.java)
                    .putExtra("ip", ip).putExtra("name", name).putExtra("pair", code).putExtra("mode", mode))
            }
        }
        if (choices.size == 1 && macs.isEmpty()) {
            CastService.lastError = "No Mac found. Open Beam Receiver on your Mac, on the same Wi-Fi. Or use the USB cable."
        }
        android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(if (mode == Proto.DISPLAY_EXTEND) "Be a second screen for..." else "Mirror which Mac?")
            .setItems(choices.map { it.second }.toTypedArray()) { _, i -> open(choices[i].first, choices[i].second) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Step 1: ask the receiver who it is. Step 2: if this phone is not paired, ask for the code. */
    private fun ask(ip: String, name: String, pairLabel: String = "Pair and cast",
                    then: (String?) -> Unit = { code -> startCapture(ip, name, code) }) {
        if (ip.isEmpty()) return
        getSharedPreferences("beam", Context.MODE_PRIVATE).edit().putString("ip", ipBox.text.toString()).apply()
        CastService.lastError = null
        localMsg = "Connecting to $name..."
        thread(name = "beam-probe") {
            try {
                val s = Socket()
                s.connect(InetSocketAddress(ip, dev.cast.core.Proto.PORT), 4000)
                s.soTimeout = 4000
                val r = ClientHandshake.run(DataInputStream(s.getInputStream().buffered()),
                    DataOutputStream(s.getOutputStream()), Keys.phoneId(this), null, { null }, true)
                s.close()
                val paired = r.knowsPhone && Keys.saved(this, Crypto.hex(r.receiverId)) != null
                runOnUiThread {
                    localMsg = null
                    if (paired) then(null) else askCode(name, pairLabel, then)
                }
            } catch (e: Exception) {
                localMsg = null
                CastService.lastError = "Could not reach $name. Is Beam open there, on the same Wi-Fi?"
            }
        }
    }

    private fun askCode(name: String, pairLabel: String, then: (String) -> Unit) {
        val c = this
        val box = EditText(c).apply {
            hint = "XXXX-XXXX"
            textSize = 26f
            typeface = android.graphics.Typeface.MONOSPACE
            gravity = Gravity.CENTER
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setTextColor(Ui.TEXT); setHintTextColor(Ui.MUTED)
            background = Ui.round(c, Ui.CARD_HI, 14)
            setPadding(Ui.dp(c, 12), Ui.dp(c, 14), Ui.dp(c, 12), Ui.dp(c, 14))
        }
        val body = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(c, 24), Ui.dp(c, 8), Ui.dp(c, 24), 0)
            addView(Ui.text(c, "Look at the screen of $name. Type the pairing code you see. You only do this once.", 14f, Ui.MUTED))
            addView(box, Ui.lp(c, 14))
        }
        android.app.AlertDialog.Builder(c, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Pairing code")
            .setView(body)
            .setPositiveButton(pairLabel) { _, _ ->
                val code = Crypto.normalizeCode(box.text.toString())
                if (code.length == 8) then(code)
                else CastService.lastError = "The code has 8 letters and numbers, like K7QM-2WXD."
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun startCapture(ip: String, name: String, code: String?) {
        pendingIp = ip; pendingName = name; pendingCode = code
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        // Android 14+: ask for the whole screen, not "share one app".
        val intent = if (android.os.Build.VERSION.SDK_INT >= 34)
            mpm.createScreenCaptureIntent(android.media.projection.MediaProjectionConfig.createConfigForDefaultDisplay())
        else mpm.createScreenCaptureIntent()
        startActivityForResult(intent, 42)
    }

    @Deprecated("simple demo")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == 42 && res == RESULT_OK && data != null) {
            val i = Intent(this, CastService::class.java)
                .putExtra("code", res).putExtra("data", data)
                .putExtra("ip", pendingIp).putExtra("name", pendingName).putExtra("pair", pendingCode)
            startForegroundService(i)
        }
    }

    override fun onDestroy() {
        try { discovery?.let { nsd?.stopServiceDiscovery(it) } } catch (_: Exception) {}
        super.onDestroy()
    }
}
