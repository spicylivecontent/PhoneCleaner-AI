package com.phonecleaner.ai.control

import com.phonecleaner.ai.shizuku.Shell

/**
 * Compares all system settings before and after Claude has worked, so that
 * changes made by tapping in Settings can be undone too. Needs a shell connection.
 */
object SettingsDiff {
    data class Change(val target: String, val before: String, val after: String)

    private val line = Regex("^([^\\s=]+)=(.*)$")
    private val key = Regex("^[A-Za-z0-9_.]+$")

    /** Values that change by themselves, and those that would cut off this app if put back. */
    private val skip = Regex(
        "time(stamp)?$|_time_|_at$|millis|count|last_|_last|_ts$|seq|token|uuid|android_id|_id$|hash|version|history|cache|battery_level|" +
            "volume|screen_brightness$|adb|accessibility|development_settings|input_method|next_alarm|boot|session|bluetooth_on|wifi_on|airplane|" +
            "network_stats|usage|temperature|location_changer|wifi_p2p|mi_dock|foreground",
        RegexOption.IGNORE_CASE,
    )

    fun parse(text: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        var last: String? = null
        for (l in text.lineSequence()) {
            val m = line.find(l)
            if (m == null) {
                // The previous value spans several lines: we do not have it exactly, so leave it alone.
                if (l.isNotBlank()) last?.let { out.remove(it) }
                continue
            }
            last = m.groupValues[1]
            out[m.groupValues[1]] = m.groupValues[2]
        }
        return out
    }

    /** Null when the settings could not be read. */
    suspend fun snapshot(shell: Shell): Map<String, String>? {
        val all = HashMap<String, String>()
        for (ns in listOf("global", "secure", "system")) {
            val r = runCatching { shell.exec("settings list $ns") }.getOrNull() ?: return null
            if (!r.ok) return null
            parse(r.output).forEach { (k, v) -> all["$ns $k"] = v }
        }
        return all
    }

    fun diff(before: Map<String, String>, after: Map<String, String>): List<Change> =
        (before.keys + after.keys).distinct().sorted().mapNotNull { t ->
            val k = t.substringAfter(' ')
            val b = before[t] ?: "null"
            val a = after[t] ?: "null"
            if (a == b || !key.matches(k) || skip.containsMatchIn(k) || a.length > 200 || b.length > 200) null
            else Change(t, b, a)
        }
}
