package com.phonecleaner.ai.speed

import com.phonecleaner.ai.control.Guard
import com.phonecleaner.ai.ops.Ops
import com.phonecleaner.ai.ops.Planned
import com.phonecleaner.ai.scan.AppInfo
import com.phonecleaner.ai.scan.Parsers
import java.text.SimpleDateFormat
import java.util.Locale

/** What is known about why this phone may be slow. Everything is read locally and costs nothing. */
data class SpeedInfo(
    val freeStorage: Long,
    val totalStorage: Long,
    val freeRam: Long,
    val totalRam: Long,
    val uptimeDays: Int,
    val powerSaving: Boolean,
    /** Apps holding the most memory right now, with bytes. */
    val memory: List<Pair<String, Long>>,
) {
    enum class Problem { STORAGE_FULL, STORAGE_LOW, RAM_LOW, LONG_UPTIME, POWER_SAVING }

    /** Only things that really make a phone slow. */
    val problems: List<Problem> = buildList {
        if (totalStorage > 0) {
            val share = freeStorage.toDouble() / totalStorage
            if (share < 0.05) add(Problem.STORAGE_FULL) else if (share < 0.12) add(Problem.STORAGE_LOW)
        }
        if (totalRam > 0 && freeRam.toDouble() / totalRam < 0.12) add(Problem.RAM_LOW)
        if (uptimeDays >= 14) add(Problem.LONG_UPTIME)
        if (powerSaving) add(Problem.POWER_SAVING)
    }
}

/** Start time of one app in milliseconds, before and after. */
data class Timing(val label: String, val before: Int, val after: Int? = null)

object Speed {
    private const val DAY = 86_400_000L

    /** Apps that must be able to work and notify although they are seldom opened. */
    private val mustRun = Regex(
        "messag|sms|chat|whatsapp|signal|telegram|messenger|viber|discord|teams|slack|mail|outlook|gmail|calendar|kalender|alarm|clock|klocka|health|hälsa|" +
            "medic|1177|sjukvård|sos|krisinfo|insulin|diabet|glucose|watch|wear|band|fit|hörapparat|hearing|vpn|find|hitta|family|familj|security|säkerhet|" +
            "home|hem|lock|lås|camera|kamera|larm|keyboard|tangentbord|authenticator|launcher|shizuku|backup",
        RegexOption.IGNORE_CASE,
    )

    /** "  123456 com.foo.bar:push" lines from ps, summed per app. */
    fun memoryByApp(ps: String): Map<String, Long> {
        val out = HashMap<String, Long>()
        for (line in ps.lineSequence()) {
            val m = Regex("^\\s*(\\d+)\\s+(\\S+)").find(line) ?: continue
            val pkg = m.groupValues[2].substringBefore(':')
            if (!pkg.contains('.') || pkg.startsWith("/") || !Parsers.isValidPackage(pkg)) continue
            out[pkg] = (out[pkg] ?: 0L) + m.groupValues[1].toLong() * 1024
        }
        return out
    }

    fun lastUsedMillis(app: AppInfo): Long? = app.lastUsed?.let {
        runCatching { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse(it)?.time }.getOrNull()
    }

    /**
     * Apps the user installed but has not opened for [days] days, and that nobody
     * would miss in the background. [installedAt] protects newly installed apps.
     */
    fun unused(apps: List<AppInfo>, now: Long, installedAt: (String) -> Long?, days: Int = 30): List<AppInfo> {
        // Without usage history every app looks unused: then say nothing.
        if (apps.count { lastUsedMillis(it) != null } < 3) return emptyList()
        return apps.filter { a ->
            a.installed && a.enabled && !a.isSystem && !a.locked && !a.deviceAdmin && !a.accessibility &&
                !Guard.looksPrivate(a.pkg, a.label) && !mustRun.containsMatchIn(a.pkg) && !mustRun.containsMatchIn(a.label) &&
                (lastUsedMillis(a) ?: installedAt(a.pkg) ?: now) < now - days * DAY
        }
    }

    /** The apps the user opens the most lately: the ones worth making faster. */
    fun favourites(apps: List<AppInfo>, now: Long, max: Int = 12): List<AppInfo> = apps
        .filter { it.installed && it.enabled && it.hasLauncherIcon && it.lockReason?.name != "SELF" && (lastUsedMillis(it) ?: 0L) > now - 7 * DAY }
        .sortedByDescending { lastUsedMillis(it) }.take(max)

    fun plan(apps: List<AppInfo>, now: Long, installedAt: (String) -> Long?, skip: Set<String> = emptySet()): List<Planned> = buildList {
        add(Planned(Ops.CACHE, "cache", ""))
        favourites(apps, now).filter { it.pkg !in skip }.forEach { add(Planned(Ops.COMPILE, it.pkg, it.label)) }
        unused(apps, now, installedAt).filter { it.pkg !in skip }.forEach { add(Planned(Ops.BUCKET, it.pkg, it.label, newValue = "restricted")) }
    }

    /** Apps whose start is timed. Never private ones, or ones where closing could lose something being written. */
    fun probes(apps: List<AppInfo>, now: Long): List<AppInfo> = favourites(apps, now)
        .filter { !Guard.looksPrivate(it.pkg, it.label) && !mustRun.containsMatchIn(it.pkg) && !mustRun.containsMatchIn(it.label) }.take(3)

    /** Milliseconds from "am start -W". */
    fun startTime(output: String): Int? = Regex("TotalTime:\\s*(\\d+)").find(output)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }
}
