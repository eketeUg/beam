package dev.cast.update

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import dev.cast.core.Releases
import java.io.File
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * "A new version is out" banner + one-tap update, for the phone and TV apps.
 *
 *   val updater = Updater(activity, "Beam-phone.apk")
 *   layout.addView(updater.banner)     // hidden until an update is found
 *   updater.check()                    // on start, quietly
 *
 * Tapping Update: downloads the APK from the latest GitHub release, checks it against
 * SHA256SUMS and against this app's own signing key, then opens Android's installer.
 */
class Updater(private val activity: Activity, private val assetName: String) {
    private val ui = Handler(Looper.getMainLooper())
    private var latest: Releases.Latest? = null
    @Volatile private var busy = false

    private val dp = activity.resources.displayMetrics.density
    private val title = TextView(activity).apply {
        setTextColor(Color.WHITE); textSize = 16f; typeface = Typeface.DEFAULT_BOLD
    }
    private val detail = TextView(activity).apply { setTextColor(0xFF9AA6C4.toInt()); textSize = 13f }
    private val button = Button(activity).apply {
        text = "Update"; isAllCaps = false; textSize = 15f; setTextColor(Color.WHITE)
        background = GradientDrawable().apply { setColor(0xFF4F8CFF.toInt()); cornerRadius = 14 * dp }
        stateListAnimator = null
        setPadding((18 * dp).toInt(), 0, (18 * dp).toInt(), 0)
        setOnClickListener { onUpdate() }
    }

    val banner: LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        background = GradientDrawable().apply {
            setColor(0xFF1B2A4A.toInt()); cornerRadius = 18 * dp; setStroke((1 * dp).toInt(), 0xFF4F8CFF.toInt())
        }
        setPadding((16 * dp).toInt(), (12 * dp).toInt(), (12 * dp).toInt(), (12 * dp).toInt())
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(title); addView(detail)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(button, LinearLayout.LayoutParams(-2, (46 * dp).toInt()))
    }

    private val current: String =
        activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: "0.0.0"

    /** Asks GitHub for the newest release. Shows the banner only if it is newer. Never shows errors. */
    fun check() {
        thread(name = "beam-update-check", isDaemon = true) {
            val l = try { Releases.fetchLatest() } catch (_: Exception) { null } ?: return@thread
            if (!Releases.isNewer(l.version, current) || l.url(assetName) == null) return@thread
            latest = l
            ui.post {
                title.text = "Beam ${l.version} is out"
                detail.text = "You have $current. Tap Update to get it."
                banner.visibility = View.VISIBLE
                banner.alpha = 0f
                banner.animate().alpha(1f).setDuration(300).start()
            }
        }
    }

    private fun onUpdate() {
        val l = latest ?: return
        if (busy) return
        val pm = activity.packageManager
        if (Build.VERSION.SDK_INT >= 26 && !pm.canRequestPackageInstalls()) {
            detail.text = "Allow Beam to install updates, then come back and tap Update."
            activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${activity.packageName}")))
            return
        }
        busy = true
        button.isEnabled = false
        button.text = "0%"
        val dest = UpdateFileProvider.file(activity)
        thread(name = "beam-update-download") {
            try {
                Releases.download(l, assetName, dest) { done, total ->
                    if (total > 0) ui.post { button.text = "${done * 100 / total}%" }
                }
                checkSameKey(dest)
                ui.post { install() }
            } catch (e: Exception) {
                ui.post {
                    detail.text = "Update failed: ${e.message ?: "network error"}"
                    button.text = "Try again"
                    button.isEnabled = true
                }
            } finally {
                busy = false
            }
        }
    }

    /** Refuses an APK not signed with the same key as this app (Android would refuse it anyway, less clearly). */
    private fun checkSameKey(apk: File) {
        val pm = activity.packageManager
        val flag = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
                   else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        val mine = certs(pm.getPackageInfo(activity.packageName, flag))
        val theirs = pm.getPackageArchiveInfo(apk.path, flag)?.let { certs(it) }
            ?: throw java.io.IOException("the download is not a valid app")
        if (mine.isEmpty() || mine != theirs) {
            apk.delete()
            throw java.io.IOException("this copy of Beam was signed with an older key. " +
                "Uninstall Beam once, then install the new version from GitHub. Updates work after that.")
        }
    }

    private fun certs(p: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.apkContentsSigners?.toList() ?: emptyList()
                   else @Suppress("DEPRECATION") p.signatures?.toList() ?: emptyList()
        return sigs.map { s -> MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
    }

    private fun install() {
        button.text = "Install"
        button.isEnabled = true
        button.setOnClickListener { install() }
        detail.text = "Downloaded and checked. Confirm the install."
        val i = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(UpdateFileProvider.uri(activity), "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        activity.startActivity(i)
    }
}
