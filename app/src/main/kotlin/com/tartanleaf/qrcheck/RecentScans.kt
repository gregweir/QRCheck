package com.tartanleaf.qrcheck

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

data class RecentScan(val time: Long, val payload: String, val kind: String, val verdict: String)

/** Called by the single activity on the main thread. Storage is private and excluded from backup. */
class RecentScans(private val preferences: SharedPreferences) {
    val enabled: Boolean get() = preferences.getBoolean(ENABLED, false)

    fun setEnabled(enabled: Boolean) {
        preferences.edit().apply {
            putBoolean(ENABLED, enabled)
            if (!enabled) remove(ENTRIES)
        }.apply()
    }

    fun clear() {
        preferences.edit().remove(ENTRIES).apply()
    }

    fun entries(): List<RecentScan> {
        if (!enabled) return emptyList()
        val saved = preferences.getString(ENTRIES, null) ?: return emptyList()
        return try {
            val array = JSONArray(saved)
            List(minOf(array.length(), LIMIT)) { index ->
                val item = array.getJSONObject(index)
                RecentScan(item.getLong("time"), item.getString("payload"),
                    item.getString("kind"), item.getString("verdict"))
            }
        } catch (_: JSONException) {
            emptyList()
        }
    }

    fun record(report: Report, time: Long = System.currentTimeMillis()) {
        if (!enabled) return
        val scans = listOf(RecentScan(time, report.raw, report.kind.label, report.summary)) + entries().take(LIMIT - 1)
        val array = JSONArray()
        for (scan in scans) {
            array.put(JSONObject().apply {
                put("time", scan.time)
                put("payload", scan.payload)
                put("kind", scan.kind)
                put("verdict", scan.verdict)
            })
        }
        preferences.edit().putString(ENTRIES, array.toString()).apply()
    }

    private companion object {
        const val ENABLED = "history_enabled"
        const val ENTRIES = "history_entries"
        const val LIMIT = 50
    }
}
