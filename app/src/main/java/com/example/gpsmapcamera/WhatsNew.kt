package com.example.gpsmapcamera

import android.app.Activity
import android.content.Context
import androidx.appcompat.app.AlertDialog
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * After an update, shows once what is new in this version (and any versions skipped),
 * using the release notes published with each version.
 */
object WhatsNew {

    private const val RELEASES = "https://api.github.com/repos/avipbizsolutions/GPSMapCamera/releases?per_page=30"
    private const val PREFS = "whats_new"
    private const val KEY_SHOWN = "shown_code"
    @Volatile private var busy = false

    /** Release notes as bullet lines, without build details. */
    fun clean(body: String): String = body.lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("Automatic build", ignoreCase = true) }
        .joinToString("\n") { if (it.startsWith("•") || it.startsWith("-") || it.startsWith("*")) "• " + it.trimStart('•', '-', '*', ' ') else "• $it" }

    fun maybeShow(activity: Activity) {
        if (!BuildConfig.SIDELOAD || busy) return
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val current = AppVersion.code(activity)
        val shown = prefs.getLong(KEY_SHOWN, 0L)
        if (shown >= current) return
        val info = activity.packageManager.getPackageInfo(activity.packageName, 0)
        if (shown == 0L && info.firstInstallTime == info.lastUpdateTime) {
            // Fresh install: nothing "new" to show.
            prefs.edit().putLong(KEY_SHOWN, current).apply()
            return
        }
        busy = true
        thread(name = "whats-new") {
            val text = try { fetch(if (shown == 0L) current - 1 else shown, current) } catch (_: Exception) { null }
            activity.runOnUiThread {
                busy = false
                if (text == null || activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                prefs.edit().putLong(KEY_SHOWN, current).apply()
                if (text.isBlank()) return@runOnUiThread
                AlertDialog.Builder(activity)
                    .setTitle(activity.getString(R.string.whats_new_title, AppVersion.name(activity)))
                    .setMessage(text)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }
        }
    }

    /** Notes of versions after [after] up to [upTo], newest first. */
    private fun fetch(after: Long, upTo: Long): String {
        val conn = URL(RELEASES).openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "SolarSite-Pro")
        conn.connectTimeout = 6000
        conn.readTimeout = 8000
        try {
            if (conn.responseCode != 200) throw IllegalStateException()
            val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
            val parts = ArrayList<Pair<Long, String>>()
            for (i in 0 until arr.length()) {
                val r = arr.getJSONObject(i)
                val tag = r.optString("tag_name")
                val code = tag.substringAfterLast('.').toLongOrNull() ?: continue
                if (code <= after || code > upTo) continue
                val notes = clean(r.optString("body"))
                if (notes.isNotBlank()) parts += code to notes
            }
            val lines = LinkedHashSet<String>()
            parts.sortedByDescending { it.first }.forEach { (_, n) -> n.lines().forEach { lines += it } }
            return lines.take(12).joinToString("\n")
        } finally {
            conn.disconnect()
        }
    }
}
