package dev.cast.core

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Finds the newest Beam release on GitHub and downloads a file from it, checked against SHA256SUMS.
 * Plain JVM (no Android), so the self-test can run it.
 */
object Releases {
    const val REPO = "eketeUg/beam"
    const val API = "https://api.github.com/repos/$REPO/releases/latest"

    class Latest(val version: String, val pageUrl: String, val assets: Map<String, String>) {
        fun url(name: String) = assets[name]
    }

    /** "v1.2.3" or "1.2.3" -> [1, 2, 3]. Anything else -> null. */
    fun parse(v: String): List<Int>? {
        val m = Regex("""^v?(\d+)\.(\d+)\.(\d+)""").find(v.trim()) ?: return null
        return m.groupValues.drop(1).map { it.toInt() }
    }

    /** True when [candidate] is a higher version than [current]. Unknown versions are never newer. */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = parse(candidate) ?: return false
        val b = parse(current) ?: return false
        for (i in 0 until 3) if (a[i] != b[i]) return a[i] > b[i]
        return false
    }

    /** Reads the GitHub API answer. Small on purpose: no JSON library. */
    fun parseLatest(json: String): Latest? {
        val tag = Regex(""""tag_name"\s*:\s*"([^"]+)"""").find(json)?.groupValues?.get(1) ?: return null
        val page = Regex(""""html_url"\s*:\s*"(https://github\.com/[^"]+/releases/tag/[^"]+)"""").find(json)
            ?.groupValues?.get(1) ?: "https://github.com/$REPO/releases/latest"
        val assets = Regex(""""browser_download_url"\s*:\s*"([^"]+)"""").findAll(json)
            .map { it.groupValues[1] }
            .filter { it.startsWith("https://github.com/$REPO/releases/download/") }   // only files from this repo
            .associateBy { it.substringAfterLast('/') }
        return Latest(tag.removePrefix("v"), page, assets)
    }

    fun fetchLatest(timeoutMs: Int = 8000): Latest? {
        val c = open(API, timeoutMs)
        c.setRequestProperty("Accept", "application/vnd.github+json")
        return try {
            if (c.responseCode != 200) null else parseLatest(c.inputStream.bufferedReader().readText())
        } finally { c.disconnect() }
    }

    /** Expected SHA-256 (hex) for [name] in a SHA256SUMS file, or null. */
    fun checksumFor(sums: String, name: String): String? = sums.lineSequence()
        .map { it.trim().split(Regex("""\s+"""), limit = 2) }
        .firstOrNull { it.size == 2 && it[1].removePrefix("*") == name }
        ?.get(0)?.lowercase()

    fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { inp ->
            val buf = ByteArray(1 shl 16)
            while (true) { val n = inp.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Downloads [name] from [latest] into [dest] and checks it against the release's SHA256SUMS.
     * Throws IOException on any problem; [dest] is deleted then.
     */
    fun download(latest: Latest, name: String, dest: File, onProgress: (Long, Long) -> Unit = { _, _ -> }) {
        val url = latest.url(name) ?: throw IOException("the release has no $name")
        val sumsUrl = latest.url("SHA256SUMS") ?: throw IOException("the release has no SHA256SUMS")
        val sums = open(sumsUrl, 15000).let { c -> try { c.inputStream.bufferedReader().readText() } finally { c.disconnect() } }
        val expected = checksumFor(sums, name) ?: throw IOException("SHA256SUMS does not list $name")
        // Slow networks can pause for a while mid-download, so wait up to a minute for each read.
        val c = open(url, 60000)
        try {
            if (c.responseCode != 200) throw IOException("download failed: HTTP ${c.responseCode}")
            val total = c.contentLengthLong
            dest.parentFile?.mkdirs()
            dest.outputStream().use { out ->
                c.inputStream.use { inp ->
                    val buf = ByteArray(1 shl 16)
                    var done = 0L
                    while (true) {
                        val n = inp.read(buf); if (n < 0) break
                        out.write(buf, 0, n); done += n
                        onProgress(done, total)
                    }
                }
            }
        } catch (e: Exception) {
            dest.delete(); throw if (e is IOException) e else IOException(e)
        } finally { c.disconnect() }
        val actual = sha256(dest)
        if (actual != expected) { dest.delete(); throw IOException("checksum mismatch: the download is broken or was changed") }
    }

    private fun open(url: String, timeoutMs: Int): HttpURLConnection {
        require(url.startsWith("https://")) { "only https" }
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = true      // GitHub sends release files from another https host
            setRequestProperty("User-Agent", "Beam-updater")
        }
    }
}
