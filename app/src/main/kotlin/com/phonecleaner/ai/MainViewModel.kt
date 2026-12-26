package com.phonecleaner.ai

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.phonecleaner.ai.shizuku.ShizukuManager
import com.phonecleaner.ai.shizuku.ShellHub
import com.phonecleaner.ai.adb.AdbManager
import com.phonecleaner.ai.adb.AdbState
import kotlinx.coroutines.flow.first
import com.phonecleaner.ai.ai.ClaudeClient
import com.phonecleaner.ai.ai.ClaudeException
import com.phonecleaner.ai.ai.ClaudeModel
import com.phonecleaner.ai.ai.Usage
import com.phonecleaner.ai.data.AnalysisEntity
import com.phonecleaner.ai.data.AppDb
import com.phonecleaner.ai.data.Prefs
import com.phonecleaner.ai.data.ChangeEntity
import com.phonecleaner.ai.data.Todo
import com.phonecleaner.ai.control.Learned
import com.phonecleaner.ai.speed.Speed
import com.phonecleaner.ai.speed.SpeedInfo
import com.phonecleaner.ai.speed.SpeedMeter
import com.phonecleaner.ai.speed.Timing
import com.phonecleaner.ai.control.AgentRunner
import com.phonecleaner.ai.control.AgentTasks
import com.phonecleaner.ai.control.PhoneControlService
import com.phonecleaner.ai.ops.Ops
import com.phonecleaner.ai.ops.Planned
import com.phonecleaner.ai.scan.AppInfo
import com.phonecleaner.ai.scan.ScanResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import com.phonecleaner.ai.scan.Scanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** The first five are the tabs at the bottom. The others are opened from them. */
enum class Screen {
    HOME, APPS, FILES, CONTROL, MORE,
    TODO, SPEED, CONNECTION, SCAN, RESEARCH, LIST, OPTIMIZE, RESTORE, LOG, SETTINGS;

    val isTab get() = ordinal <= MORE.ordinal
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val screen = MutableStateFlow(Screen.HOME)
    val shizukuState = ShizukuManager.state
    val shizukuUid = ShizukuManager.uid

    /** Output of the harmless "id" command, proving the shell works. */
    val shellTest = MutableStateFlow<String?>(null)

    /** The way here, so that back leads to where the user came from. */
    /** The list that is open on the file page, by name. */
    val filePile = MutableStateFlow<String?>(null)
    val trail = MutableStateFlow<List<Screen>>(emptyList())

    fun go(s: Screen) {
        val now = screen.value
        trail.value = when {
            s == Screen.HOME -> emptyList()
            s.isTab -> listOf(Screen.HOME)
            s == now -> trail.value
            // Already on the way here: continue from there instead of going round in circles.
            s in trail.value -> trail.value.takeWhile { it != s }
            else -> trail.value + now
        }
        screen.value = s
    }

    fun back() {
        val to = trail.value.lastOrNull() ?: Screen.HOME
        trail.value = trail.value.dropLast(1)
        screen.value = to
    }

    fun refreshShizuku() = ShizukuManager.retry()

    // ---- The app's own connection (wireless debugging) ----
    val adbState = AdbManager.state
    val adbDetail = AdbManager.detail

    /** True when commands can be run, through the built-in connection or Shizuku. */
    val shellReady = combine(AdbManager.state, ShizukuManager.state) { _, _ -> ShellHub.isReady() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, ShellHub.isReady())

    private var adbJob: Job? = null

    /** Tries to connect. With [quiet] it does nothing if a connection attempt is already under way or done. */
    fun connectAdb(port: Int? = null, quiet: Boolean = false) {
        if (adbJob?.isActive == true) return
        if (quiet && (ShellHub.isReady() || adbState.value == AdbState.NEEDS_PAIRING || agent.value.running)) return
        // Wireless debugging is only switched on when the user asked to connect, or when the app itself switched it off after the last time.
        adbJob = viewModelScope.launch { AdbManager.connect(port, switchOn = !quiet || AdbManager.resting) }
    }

    fun pairAdb(port: Int, code: String) {
        if (adbJob?.isActive == true) return
        adbJob = viewModelScope.launch { AdbManager.pair(port, code.filter { it.isDigit() }) }
    }

    fun requestShizukuPermission() = ShizukuManager.requestPermission()

    fun testShell() {
        viewModelScope.launch {
            shellTest.value = try {
                ShellHub.exec("id").output
            } catch (t: Throwable) {
                t.message ?: t.javaClass.simpleName
            }
        }
    }

    // ---- Step 1: scan (read-only) ----
    val scan = MutableStateFlow<ScanResult?>(null)
    val scanning = MutableStateFlow(false)
    val scanStep = MutableStateFlow(0)
    val scanError = MutableStateFlow<String?>(null)
    private val scanFile get() = File(getApplication<Application>().filesDir, "scan.json")

    fun startScan() {
        if (scanning.value) return
        scanning.value = true
        scanError.value = null
        viewModelScope.launch {
            try {
                val result = Scanner(getApplication()).scan { scanStep.value = it }
                scan.value = result
                saveScan(result)
                onScanLoaded()
            } catch (t: Throwable) {
                scanError.value = t.message ?: t.javaClass.simpleName
            } finally {
                scanning.value = false
            }
        }
    }

    private fun onScanLoaded() {
        // Ticks made against an older scan must not carry over to a new one.
        overrides.value = emptyMap()
    }

    private val scanWriteLock = kotlinx.coroutines.sync.Mutex()

    /** Single writer, written to a temp file and renamed, so the file is never half-written or out of order. */
    private suspend fun saveScan(result: ScanResult) = withContext(Dispatchers.IO) {
        scanWriteLock.lock()
        try {
            val latest = scan.value ?: result
            val tmp = File(scanFile.parentFile, "scan.json.tmp")
            tmp.writeText(latest.toJson().toString())
            if (!tmp.renameTo(scanFile)) {
                scanFile.writeText(latest.toJson().toString())
                tmp.delete()
            }
        } catch (t: Throwable) {
            // Losing the cached scan only means scanning again.
        } finally {
            scanWriteLock.unlock()
        }
    }

    // ---- Settings ----
    val prefs = Prefs(app)
    private val dao = AppDb.get(app).dao()
    val hasApiKey = MutableStateFlow(prefs.hasApiKey())
    val model = MutableStateFlow(ClaudeModel.of(prefs.model))
    val dnsHost = MutableStateFlow(prefs.dnsHost)
    val keyTest = MutableStateFlow<String?>(null)

    fun saveApiKey(key: String) {
        viewModelScope.launch {
            // Keystore work can be slow or fail on some phones: never on the main thread, never a crash.
            val error = withContext(Dispatchers.IO) {
                runCatching { prefs.setApiKey(key) }.exceptionOrNull()
            }
            hasApiKey.value = prefs.hasApiKey()
            keyTest.value = error?.let { "Keystore: ${it.message ?: it.javaClass.simpleName}" }
        }
    }

    fun setModel(m: ClaudeModel) {
        prefs.model = m.id
        model.value = m
    }

    /** The model that operates the screen; the main model judges apps. */
    val controlModel = MutableStateFlow(ClaudeModel.of(prefs.controlModel))

    fun setControlModel(m: ClaudeModel) {
        prefs.controlModel = m.id
        controlModel.value = m
    }

    /** What Claude has found out about where things are on this phone. */
    val learned = MutableStateFlow(prefs.learned)

    private fun setLearned(next: List<String>) {
        prefs.learned = next
        learned.value = next
    }

    fun forgetLearned() = setLearned(emptyList())

    fun setDnsHost(host: String) {
        val h = host.trim()
        if (Regex("^[A-Za-z0-9.-]{3,253}$").matches(h)) {
            prefs.dnsHost = h
            dnsHost.value = h
        }
    }

    /** Checks the key against the Models endpoint, which costs nothing. */
    fun testApiKey() {
        keyTest.value = "…"
        viewModelScope.launch {
            val key = withContext(Dispatchers.IO) { prefs.apiKey() }
            keyTest.value = if (key == null) KEY_UNREADABLE else ClaudeClient(key, model.value).testKey() ?: "OK"
        }
    }

    fun clearAnalysisCache() {
        viewModelScope.launch { dao.clearAnalyses() }
    }

    // ---- Step 2: AI research ----
    val analyses = dao.analyses().map { list -> list.associateBy { it.pkg } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap<String, AnalysisEntity>())

    data class ResearchState(
        val running: Boolean = false,
        val batchesTotal: Int = 0,
        val batchesDone: Int = 0,
        val packagesDone: Int = 0,
        val usage: Usage = Usage(),
        val batchesFailed: Int = 0,
        val error: String? = null,
        val errorKind: ClaudeException.Kind? = null,
        val finished: Boolean = false,
    )

    val research = MutableStateFlow(ResearchState())
    private var researchJob: Job? = null

    /** Packages that may be sent to Claude: installed, enabled and not locked. */
    fun researchCandidates(s: ScanResult): List<AppInfo> = s.apps.filter { it.installed && it.enabled && !it.locked }

    fun startResearch() {
        val s = scan.value ?: return
        if (research.value.running) return
        // Set before anything suspends, so a double tap cannot start (and bill) two runs.
        research.value = ResearchState(running = true)
        val m = model.value
        val swedish = java.util.Locale.getDefault().language == "sv"
        researchJob = viewModelScope.launch {
            try {
                val key = apiKeyOverride ?: withContext(Dispatchers.IO) { prefs.apiKey() }
                if (key == null) {
                    research.value = ResearchState(error = KEY_UNREADABLE, errorKind = ClaudeException.Kind.BAD_KEY)
                    return@launch
                }
                val cached = dao.analysesNow().map { it.pkg }.toSet()
                val batches = researchCandidates(s).filter { it.pkg !in cached }.chunked(BATCH_SIZE)
                research.value = ResearchState(running = true, batchesTotal = batches.size)
                val client = ClaudeClient(key, m, apiBaseUrl)
                for (batch in batches) {
                    try {
                        val result = client.analyze(batch, s, swedish)
                        dao.upsertAnalyses(result.items)
                        research.value = research.value.let {
                            it.copy(
                                batchesDone = it.batchesDone + 1,
                                packagesDone = it.packagesDone + result.items.size,
                                usage = it.usage + result.usage,
                            )
                        }
                    } catch (e: ClaudeException) {
                        // What the failed request cost still counts.
                        research.value = research.value.let { it.copy(usage = it.usage + e.usage) }
                        val skippable = e.kind == ClaudeException.Kind.REFUSED || e.kind == ClaudeException.Kind.BAD_RESPONSE
                        if (!skippable) throw e
                        // One bad answer should not stop the rest; the batch stays un-analysed and can be retried.
                        research.value = research.value.let {
                            it.copy(batchesDone = it.batchesDone + 1, batchesFailed = it.batchesFailed + 1)
                        }
                    }
                }
                research.value = research.value.copy(running = false, finished = true)
            } catch (e: CancellationException) {
                research.value = research.value.copy(running = false)
                throw e
            } catch (e: ClaudeException) {
                research.value = research.value.copy(running = false, error = e.message, errorKind = e.kind)
            } catch (t: Throwable) {
                research.value = research.value.copy(running = false, error = t.message ?: t.javaClass.simpleName)
            }
        }
    }

    fun cancelResearch() {
        researchJob?.cancel()
    }

    // ---- Step 3: review list ----
    enum class Group { MALWARE, ADS, SAFE, UNSURE, LOCKED }

    data class Row(val app: AppInfo, val analysis: AnalysisEntity?) {
        val group: Group = when {
            app.locked -> Group.LOCKED
            // What the phone itself shows outweighs the AI's opinion: a harmful app could
            // have tricked it, through its name or a web page, into answering "keep".
            app.suspicious -> Group.MALWARE
            analysis?.verdict == "keep" -> Group.LOCKED
            analysis?.suspectedMalware == true -> Group.MALWARE
            analysis?.isAdOrTracker == true -> Group.ADS
            analysis?.verdict == "safe" -> Group.SAFE
            else -> Group.UNSURE
        }
        val selectable get() = group != Group.LOCKED

        /**
         * Pre-ticked only when Claude says "safe" and it is not simply an app
         * the user installed on purpose.
         */
        val defaultChecked get() = selectable && analysis?.verdict == "safe" &&
            (app.isSystem || analysis.isAdOrTracker || analysis.suspectedMalware)
    }

    /** The user's own ticks; packages not in the map use the default. */
    private val overrides = MutableStateFlow<Map<String, Boolean>>(emptyMap())

    val rows = combine(scan, analyses) { s, a ->
        s?.apps.orEmpty().filter { it.installed && (it.enabled || it.locked) }.map { Row(it, a[it.pkg]) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val selected = combine(rows, overrides) { r, o ->
        r.filter { it.selectable && (o[it.app.pkg] ?: it.defaultChecked) }.map { it.app.pkg }.toSet()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    fun toggle(pkg: String, checked: Boolean) {
        val row = rows.value.firstOrNull { it.app.pkg == pkg } ?: return
        if (!row.selectable) return
        overrides.value = overrides.value + (pkg to checked)
    }

    fun uncheckAll() {
        overrides.value = rows.value.filter { it.selectable }.associate { it.app.pkg to false }
    }

    fun resetSelection() {
        overrides.value = emptyMap()
    }

    // ---- Step 4: cleaning, optimisation and undo ----
    private val ops = Ops(File(app.filesDir, "backups"), dao)
    val changes = dao.changes().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val logs = dao.logs().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** A plan waiting for the user's confirmation. Nothing runs until confirmPlan(). */
    val pendingPlan = MutableStateFlow<List<Planned>?>(null)

    data class WorkState(
        val visible: Boolean = false,
        val running: Boolean = false,
        val restoring: Boolean = false,
        val total: Int = 0,
        val done: Int = 0,
        val succeeded: Int = 0,
        val disabledInstead: List<String> = emptyList(),
        val failed: List<String> = emptyList(),
        val backupPath: String? = null,
        /** Start times of a few apps, when the user asked for them. */
        val timings: List<Timing> = emptyList(),
        val measuring: Boolean = false,
        val freedBytes: Long? = null,
        val error: String? = null,
    )

    val work = MutableStateFlow(WorkState())

    private fun cleanPlan(packages: Set<String>): List<Planned> =
        rows.value.filter { it.selectable && it.app.pkg in packages }
            .map { Planned(Ops.UNINSTALL, it.app.pkg, it.app.label, detail = if (it.app.isSystem) "" else "user") }

    fun planClean() {
        val plan = cleanPlan(selected.value)
        if (plan.isNotEmpty()) pendingPlan.value = plan
    }

    /** Apps the scan or Claude flagged as ad/tracker/malware and that are still installed. */
    fun flaggedApps(): List<AppInfo> = rows.value.filter {
        it.selectable && (it.app.suspicious || it.analysis?.isAdOrTracker == true || it.analysis?.suspectedMalware == true)
    }.map { it.app }

    private fun optimizePlan(animations: Boolean, dns: Boolean, overlay: Boolean, background: Boolean, skip: Set<String> = emptySet()): List<Planned> {
        val plan = ArrayList<Planned>()
        if (animations) for (key in listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")) {
            plan += Planned(Ops.SETTING, "global $key", key, newValue = "0.5")
        }
        if (dns) {
            plan += Planned(Ops.SETTING, "global private_dns_specifier", "private_dns_specifier", newValue = dnsHost.value)
            plan += Planned(Ops.SETTING, "global private_dns_mode", "private_dns_mode", newValue = "hostname")
        }
        for (app in flaggedApps()) {
            if (app.pkg in skip) continue
            if (overlay && app.overlay) plan += Planned(Ops.APPOP, app.pkg, app.label, "SYSTEM_ALERT_WINDOW", "deny")
            if (background) plan += Planned(Ops.APPOP, app.pkg, app.label, "RUN_ANY_IN_BACKGROUND", "ignore")
        }
        return plan
    }

    fun planOptimize(animations: Boolean, dns: Boolean, overlay: Boolean, background: Boolean) {
        val plan = optimizePlan(animations, dns, overlay, background)
        if (plan.isNotEmpty()) pendingPlan.value = plan
    }

    // ---- Files ----
    val files = com.phonecleaner.ai.files.FileCenter(app, viewModelScope, dao) {
        val m = controlModel.value
        (apiKeyOverride ?: prefs.apiKey())?.let { com.phonecleaner.ai.files.FileAdvisor(ClaudeClient(it, m, apiBaseUrl), m, swedish) to m }
    }

    // ---- Weekly check ----
    val weekly = MutableStateFlow(WeeklyCheck.isOn(app))

    fun setWeekly(on: Boolean) {
        WeeklyCheck.schedule(getApplication(), on)
        weekly.value = WeeklyCheck.isOn(getApplication())
    }

    // ---- A faster phone ----
    val speed = MutableStateFlow<SpeedInfo?>(null)
    private val meter = SpeedMeter(app)

    /** Reads what may be making the phone slow. Local, free, changes nothing. */
    fun loadSpeed() {
        viewModelScope.launch { speed.value = meter.info(scan.value?.apps.orEmpty()) }
    }

    private fun installedAt(pkg: String): Long? =
        runCatching { getApplication<Application>().packageManager.getPackageInfo(pkg, 0).firstInstallTime.takeIf { it > 0 } }.getOrNull()

    /** The steps that would be taken now. */
    fun speedPlan(skip: Set<String> = emptySet()): List<Planned> =
        Speed.plan(scan.value?.apps.orEmpty(), System.currentTimeMillis(), ::installedAt, skip)

    private var timeStarts = false

    fun planSpeed(measure: Boolean) {
        timeStarts = measure
        pendingPlan.value = speedPlan()
    }

    // ---- Claude operates the phone ----
    val agent = AgentRunner.state
    val controlOn = PhoneControlService.connected
    val budget = MutableStateFlow(prefs.budgetUsd)

    fun setBudget(usd: Float) {
        prefs.budgetUsd = usd
        budget.value = usd
    }

    private val swedish get() = java.util.Locale.getDefault().language == "sv"

    private fun deviceInfo(): String = scan.value?.let { "${it.deviceModel}, ${it.osVersion}, Android ${it.androidVersion}" }
        ?: "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, ${android.os.Build.DISPLAY}, Android ${android.os.Build.VERSION.RELEASE}"

    /** Starts one task on the phone. Returns null (with the reason in [controlError]) when it cannot start. */
    private suspend fun launchTask(title: String, task: String, setup: Boolean, maxUsd: Double = budget.value.toDouble()): Job? {
        controlError.value = null
        val key = apiKeyOverride ?: withContext(Dispatchers.IO) { prefs.apiKey() }
        if (key == null) {
            controlError.value = KEY_UNREADABLE
            return null
        }
        if (!AgentRunner.available) {
            controlError.value = ERR_CONTROL
            return null
        }
        if (setup) AdbManager.autoPair = true
        com.phonecleaner.ai.control.Guard.allowedDns = com.phonecleaner.ai.control.Guard.KNOWN_DNS + dnsHost.value
        val m = controlModel.value
        val job = AgentRunner.start(
            AgentRunner.Request(
                title, task, setup, ClaudeClient(key, m, apiBaseUrl), m, maxUsd, swedish, deviceInfo(), dao, ops,
                prefs.privateApps, learned.value,
                onLearned = { text -> setLearned(Learned.merge(learned.value, text)) },
            )
        )
        // Pairing may still be finishing when Claude is done, so keep reading the box a little longer.
        if (setup) job?.invokeOnCompletion {
            viewModelScope.launch {
                kotlinx.coroutines.delay(30_000)
                if (!agent.value.running) AdbManager.autoPair = false
            }
        }
        return job
    }

    val controlError = MutableStateFlow<String?>(null)

    fun startTask(title: String, task: String) {
        if (agent.value.running || auto.value.running || list.value.running || work.value.running || task.isBlank()) return
        viewModelScope.launch { launchTask(title, task, setup = false) }
    }

    /** Claude turns on wireless debugging and opens the code box; the app pairs by itself. */
    fun connectWithClaude() {
        if (agent.value.running || auto.value.running || list.value.running) return
        viewModelScope.launch {
            if (AdbManager.canSwitchOnWireless() && AdbManager.connect(switchOn = true)) return@launch
            launchTask(getApplication<Application>().getString(R.string.task_connect), AgentTasks.SETUP, setup = true)
        }
    }

    // ---- The user's own list ----
    val todo = MutableStateFlow(prefs.todo)

    /** Progress through the list: which item, how many, and what it has cost so far. */
    data class ListState(val running: Boolean = false, val index: Int = 0, val total: Int = 0, val spentUsd: Double = 0.0, val budgetHit: Boolean = false)

    val list = MutableStateFlow(ListState())
    private var listJob: Job? = null

    private fun saveTodo(next: List<Todo>) {
        todo.value = next
        prefs.todo = next
    }

    private fun changeTodo(id: Long, change: (Todo) -> Todo) = saveTodo(todo.value.map { if (it.id == id) change(it) else it })

    fun addTodo(input: String) = saveTodo(Todo.add(todo.value, input))

    fun selectTodo(id: Long, on: Boolean) {
        if (!list.value.running) changeTodo(id) { it.copy(selected = on) }
    }

    fun removeTodo(id: Long) {
        if (!list.value.running) saveTodo(todo.value.filterNot { it.id == id })
    }

    /** Swaps an item with the one above it. */
    fun moveTodoUp(id: Long) {
        if (list.value.running) return
        val now = todo.value.toMutableList()
        val i = now.indexOfFirst { it.id == id }
        if (i > 0) {
            now.add(i - 1, now.removeAt(i))
            saveTodo(now)
        }
    }

    /**
     * Does the ticked items one at a time, each as its own task, so each gets its
     * own result. The cost limit covers the whole list; what is left stays ticked.
     */
    fun startList() {
        if (agent.value.running || auto.value.running || list.value.running || work.value.running) return
        val items = todo.value.filter { it.selected }
        if (items.isEmpty()) return
        list.value = ListState(running = true, total = items.size)
        listJob = viewModelScope.launch {
            var current: Todo? = null
            try {
                val limit = budget.value.toDouble()
                for ((i, item) in items.withIndex()) {
                    val left = limit - list.value.spentUsd
                    if (left < limit * 0.03) {
                        list.value = list.value.copy(budgetHit = true)
                        break
                    }
                    current = item
                    list.value = list.value.copy(index = i + 1)
                    changeTodo(item.id) { it.copy(status = Todo.Status.RUNNING, note = "") }
                    val title = "${i + 1}/${items.size}: ${item.text.take(60)}"
                    val job = launchTask(title, "${AgentTasks.LIST_ITEM}\n\n${item.text}", setup = false, maxUsd = left)
                    if (job == null) {
                        changeTodo(item.id) { it.copy(status = Todo.Status.NEW) }
                        current = null
                        break
                    }
                    job.join()
                    val r = agent.value
                    val overBudget = !r.success && r.costUsd >= left
                    list.value = list.value.copy(spentUsd = list.value.spentUsd + r.costUsd, budgetHit = overBudget)
                    val status = when {
                        r.error != null -> Todo.Status.FAILED
                        r.stopped || !r.success -> Todo.Status.PARTLY
                        else -> Todo.Status.DONE
                    }
                    val note = listOf(r.error.orEmpty(), r.summary, r.remaining).filter { it.isNotBlank() }.joinToString("\n")
                    changeTodo(item.id) { it.copy(status = status, note = note, selected = status != Todo.Status.DONE) }
                    current = null
                    // An error (network, key, empty balance) would only repeat itself for the rest.
                    if (r.stopped || r.error != null || overBudget) break
                }
            } finally {
                current?.let { c -> changeTodo(c.id) { it.copy(status = Todo.Status.PARTLY) } }
                list.value = list.value.copy(running = false)
            }
        }
    }

    fun stopAgent() {
        listJob?.cancel()
        AgentRunner.stop()
        if (auto.value.running) cancelAutopilot()
    }

    fun dismissAgent() = AgentRunner.dismiss()

    val privateApps = MutableStateFlow(prefs.privateApps)

    /** Installed apps with whether Claude already treats them as private. */
    suspend fun appsForPrivacy(): List<Triple<String, String, Boolean>> = withContext(Dispatchers.Default) {
        val pm = getApplication<Application>().packageManager
        pm.queryIntentActivities(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }.distinctBy { it.first }
            .filter { it.first != BuildConfig.APPLICATION_ID }
            .map { (pkg, label) -> Triple(pkg, label, com.phonecleaner.ai.control.Guard.looksPrivate(pkg, label)) }
            .sortedBy { it.second.lowercase() }
    }

    fun setPrivate(pkg: String, on: Boolean) {
        val next = if (on) privateApps.value + pkg else privateApps.value - pkg
        prefs.privateApps = next
        privateApps.value = next
    }

    /** With a connection, the app can switch on its own screen control. Goes through the normal confirmation. */
    fun planEnableControl() {
        viewModelScope.launch {
            val current = ops.readSetting("secure enabled_accessibility_services") ?: return@launch
            val list = current.split(':').filter { it.isNotBlank() && it != "null" }
            val value = (list + PhoneControlService.COMPONENT).distinct().joinToString(":")
            pendingPlan.value = listOf(
                Planned(Ops.SETTING, "secure enabled_accessibility_services", "enabled_accessibility_services", newValue = value),
                Planned(Ops.SETTING, "secure accessibility_enabled", "accessibility_enabled", newValue = "1"),
            )
        }
    }

    // ---- Autopilot: the AI does everything, inside the fixed rules ----
    enum class AutoStage { IDLE, CONNECT, SCAN, RESEARCH, APPROVE, CLEAN, CONTROL, DONE, FAILED }

    data class AutoState(val stage: AutoStage = AutoStage.IDLE, val error: String? = null, val planned: Int = 0) {
        val running get() = stage != AutoStage.IDLE && stage != AutoStage.DONE && stage != AutoStage.FAILED
    }

    val auto = MutableStateFlow(AutoState())
    private var autoJob: Job? = null

    /**
     * Connects if needed, scans and researches. Then it shows everything it wants to
     * remove and change (exactly what the review list would pre-tick) and waits: the
     * user can untick, say yes or stop. After the yes it does that, and with [control]
     * Claude goes through the settings on the screen.
     * It goes through the same guarded, logged and undoable operations as the manual steps.
     */
    fun startAutopilot(optimize: Boolean, control: Boolean = false) {
        if (auto.value.running || scanning.value || research.value.running || work.value.running || agent.value.running || list.value.running) return
        if (apiKeyOverride == null && !prefs.hasApiKey()) {
            auto.value = AutoState(AutoStage.FAILED, KEY_UNREADABLE)
            return
        }
        val problem = shellProblem()
        // Without a connection Claude can make one, if it may operate the screen.
        if (problem != null && !(problem == ERR_SHIZUKU && control && AgentRunner.available)) {
            auto.value = AutoState(AutoStage.FAILED, problem)
            return
        }
        auto.value = AutoState(if (problem == null) AutoStage.SCAN else AutoStage.CONNECT)
        autoJob = viewModelScope.launch {
            fun fail(why: String) {
                auto.value = AutoState(AutoStage.FAILED, why)
            }
            try {
                if (problem != null) {
                    val connected = AdbManager.canSwitchOnWireless() && AdbManager.connect(switchOn = true)
                    if (!connected) {
                        val job = launchTask(getApplication<Application>().getString(R.string.task_connect), AgentTasks.SETUP, setup = true)
                            ?: return@launch fail(controlError.value ?: ERR_CONTROL)
                        job.join()
                        // Stop means stop, even if the connection came up at the same moment.
                        if (agent.value.stopped) {
                            auto.value = AutoState()
                            return@launch
                        }
                        kotlinx.coroutines.withTimeoutOrNull(60_000) {
                            while (!ShellHub.isReady() && AdbManager.inProgress) kotlinx.coroutines.delay(500)
                        }
                    }
                    shellProblem()?.let { return@launch fail(agent.value.error ?: it) }
                    AgentRunner.dismiss()
                }
                auto.value = AutoState(AutoStage.SCAN)
                // From here on the bar with the stop button also keeps the screen on.
                if (control) AgentRunner.showBar(getApplication<Application>().getString(R.string.auto_stage_scan))
                startScan()
                scanning.first { !it }
                scanError.value?.let { return@launch fail(it) }
                auto.value = AutoState(AutoStage.RESEARCH)
                if (control) AgentRunner.showBar(getApplication<Application>().getString(R.string.auto_bar_research))
                startResearch()
                research.first { !it.running }
                research.value.error?.let { return@launch fail(it) }
                // Wait until the list reflects everything the research stored.
                val stored = dao.analysesNow().size
                analyses.first { it.size >= stored }
                rows.first { list -> list.count { it.analysis != null } >= minOf(stored, list.size) || stored == 0 }
                overrides.value = emptyMap()
                val remove = rows.value.filter { it.defaultChecked }.map { it.app.pkg }.toSet()
                val plan = cleanPlan(remove) +
                    if (optimize) optimizePlan(animations = true, dns = true, overlay = true, background = true, skip = remove) + speedPlan(skip = remove) else emptyList()
                var error: String? = null
                var planned = 0
                if (plan.isNotEmpty()) {
                    dismissWork()
                    planAgreed = false
                    planLeftOut.value = emptySet()
                    auto.value = AutoState(AutoStage.APPROVE, planned = plan.size)
                    if (control) AgentRunner.showBar(getApplication<Application>().getString(R.string.auto_bar_approve))
                    WorkService.alertList(getApplication(), true)
                    pendingPlan.value = plan
                    try {
                        pendingPlan.first { it == null }
                    } finally {
                        pendingPlan.value = null
                        WorkService.alertList(getApplication(), false)
                    }
                    if (!planAgreed) {
                        auto.value = AutoState()
                        return@launch
                    }
                    planned = plan.size - planLeftOut.value.size
                    if (planned > 0) {
                        auto.value = AutoState(AutoStage.CLEAN, planned = planned)
                        work.first { it.visible && !it.running }
                        error = work.value.error
                    }
                }
                if (control && AgentRunner.available) {
                    auto.value = AutoState(AutoStage.CONTROL, planned = planned)
                    dismissWork()
                    // The user may be doing something else by now: warn before taking over the screen.
                    if (com.phonecleaner.ai.control.PhoneControlService.instance != null) for (left in 5 downTo 1) {
                        AgentRunner.showBar(getApplication<Application>().getString(R.string.auto_takeover, left))
                        kotlinx.coroutines.delay(1000)
                    }
                    launchTask(getApplication<Application>().getString(R.string.task_everything), AgentTasks.EVERYTHING, setup = false)?.join()
                    error = error ?: agent.value.error ?: controlError.value
                }
                auto.value = AutoState(AutoStage.DONE, error = error, planned = planned)
            } catch (e: CancellationException) {
                auto.value = AutoState()
                throw e
            } finally {
                if (!agent.value.running) AgentRunner.hideBar()
            }
        }
    }

    fun cancelAutopilot() {
        autoJob?.cancel()
        AgentRunner.stop()
        cancelResearch()
    }

    /** What the user has unticked in the autopilot's list. */
    val planLeftOut = MutableStateFlow<Set<Planned>>(emptySet())
    private var planAgreed = false

    fun keepInPlan(p: Planned, on: Boolean) {
        planLeftOut.value = if (on) planLeftOut.value - p else planLeftOut.value + p
    }

    fun cancelPlan() {
        timeStarts = false
        planAgreed = false
        pendingPlan.value = null
    }

    private fun updateScan(transform: (ScanResult) -> ScanResult) {
        val s = scan.value ?: return
        val next = transform(s)
        scan.value = next
        viewModelScope.launch { saveScan(next) }
    }

    private fun setInstalled(pkg: String, installed: Boolean) = updateScan { s ->
        s.copy(apps = s.apps.map { if (it.pkg == pkg) it.copy(installed = installed) else it })
    }

    /**
     * Changes are only made through a connected Shizuku running as the shell
     * user (uid 2000). If Shizuku was started with root, the app refuses.
     */
    private fun shellProblem(): String? = when {
        !ShellHub.isReady() -> ERR_SHIZUKU
        ShellHub.uid() != 2000 -> ERR_ROOT
        else -> null
    }

    /** Runs the confirmed plan: backup file first, then each change, all logged. */
    fun confirmPlan() {
        val listed = pendingPlan.value ?: return
        val plan = if (auto.value.stage == AutoStage.APPROVE) listed.filterNot { it in planLeftOut.value } else listed
        planAgreed = true
        pendingPlan.value = null
        if (work.value.running || plan.isEmpty()) return
        shellProblem()?.let {
            work.value = WorkState(visible = true, error = it)
            return
        }
        val measure = timeStarts
        timeStarts = false
        work.value = WorkState(visible = true, running = true, total = plan.size)
        viewModelScope.launch {
            try {
                val backup = ops.writeBackup(plan)
                work.value = work.value.copy(backupPath = backup.absolutePath)
                val apps = scan.value?.apps.orEmpty().associateBy { it.pkg }
                // The scan may be days old: re-check what is a launcher, keyboard or default app right now.
                val protectedNow = if (plan.any { it.kind == Ops.UNINSTALL }) Scanner(getApplication()).protectedNow().keys else emptySet()
                val cleansCache = plan.any { it.kind == Ops.CACHE }
                val spaceBefore = if (cleansCache) meter.info(emptyList()).freeStorage else 0L
                val probes = if (measure) Speed.probes(scan.value?.apps.orEmpty(), System.currentTimeMillis()) else emptyList()
                if (probes.isNotEmpty()) {
                    work.value = work.value.copy(measuring = true)
                    val t = meter.time(probes)
                    work.value = work.value.copy(measuring = false, timings = t.map { Timing(it.key, it.value) })
                }
                for (p in plan) {
                    var disabled = false
                    val ok = if (p.kind == Ops.UNINSTALL) {
                        val app = apps[p.target]
                        // Also honour a "keep" verdict that arrived after the list was confirmed.
                        val stillAllowed = rows.value.firstOrNull { it.app.pkg == p.target }?.selectable == true
                        val kind = if (app == null || !stillAllowed || p.target in protectedNow) {
                            ops.refuse(p.target)
                            null
                        } else ops.removePackage(app)
                        if (kind != null) setInstalled(p.target, false)
                        disabled = kind == Ops.DISABLE
                        kind != null
                    } else {
                        val applied = ops.apply(p)
                        if (applied && p.kind == Ops.SETTING) updateScan { it.copy(settings = it.settings + (p.target to p.newValue)) }
                        applied
                    }
                    val name = when (p.kind) {
                        Ops.APPOP -> "${p.label} (${p.detail})"
                        Ops.CACHE -> getApplication<Application>().getString(R.string.speed_cache)
                        else -> p.label
                    }
                    work.value = work.value.let {
                        it.copy(
                            done = it.done + 1,
                            succeeded = it.succeeded + if (ok) 1 else 0,
                            disabledInstead = if (disabled) it.disabledInstead + name else it.disabledInstead,
                            failed = if (ok) it.failed else it.failed + name,
                        )
                    }
                }
                if (probes.isNotEmpty()) {
                    work.value = work.value.copy(measuring = true)
                    val t = meter.time(probes)
                    work.value = work.value.copy(measuring = false, timings = work.value.timings.map { it.copy(after = t[it.label]) })
                }
                if (cleansCache) {
                    speed.value = meter.info(scan.value?.apps.orEmpty()).also {
                        work.value = work.value.copy(freedBytes = (it.freeStorage - spaceBefore).coerceAtLeast(0))
                    }
                }
            } catch (t: Throwable) {
                work.value = work.value.copy(error = t.message ?: t.javaClass.simpleName, measuring = false)
            } finally {
                work.value = work.value.copy(running = false)
            }
        }
    }

    fun dismissWork() {
        if (!work.value.running) work.value = WorkState()
    }

    /** Changes waiting to be undone, shown for confirmation first. */
    val pendingRevert = MutableStateFlow<List<ChangeEntity>?>(null)

    fun planRevert(list: List<ChangeEntity>) {
        if (list.isNotEmpty()) pendingRevert.value = list.sortedByDescending { it.id }
    }

    fun cancelRevert() {
        pendingRevert.value = null
    }

    /** Undoes the confirmed changes, newest first. */
    fun confirmRevert() {
        val list = pendingRevert.value ?: return
        pendingRevert.value = null
        if (work.value.running || list.isEmpty()) return
        shellProblem()?.let {
            work.value = WorkState(visible = true, restoring = true, error = it)
            return
        }
        work.value = WorkState(visible = true, running = true, restoring = true, total = list.size)
        viewModelScope.launch {
            try {
                for (c in list) {
                    val ok = ops.revert(c)
                    if (ok) when (c.kind) {
                        Ops.UNINSTALL, Ops.DISABLE -> setInstalled(c.target, true)
                        Ops.SETTING -> updateScan { it.copy(settings = it.settings + (c.target to c.originalValue)) }
                    }
                    work.value = work.value.let {
                        it.copy(
                            done = it.done + 1,
                            succeeded = it.succeeded + if (ok) 1 else 0,
                            failed = if (ok) it.failed else it.failed + c.label,
                        )
                    }
                }
            } catch (t: Throwable) {
                work.value = work.value.copy(error = t.message ?: t.javaClass.simpleName)
            } finally {
                work.value = work.value.copy(running = false)
            }
        }
    }

    // Kept last on purpose: it touches state declared above, which must exist first.
    init {
        viewModelScope.launch {
            scan.value = withContext(Dispatchers.IO) {
                runCatching { ScanResult.fromJson(JSONObject(scanFile.readText())) }.getOrNull()
            }
            onScanLoaded()
        }
        AgentRunner.onStop = { stopAgent() }
        // Changes from a task that was cut off (app killed, connection lost) are recorded at the next connection.
        viewModelScope.launch {
            shellReady.collect { ready -> if (ready && !agent.value.running && !auto.value.running) AgentRunner.recordChanges(ops) }
        }
        // Keep the app alive while anything is going on.
        viewModelScope.launch {
            combine(combine(scanning, research, work, files.busy) { s, r, w, f -> s || r.running || w.running || f }, auto, agent, list) { busy, a, g, l ->
                busy || a.running || g.running || l.running
            }.collect { WorkService.update(app, it) }
        }
        // First connection: get the right to switch wireless debugging on again after a restart.
        viewModelScope.launch {
            adbState.first { it == AdbState.READY }
            if (!AdbManager.canSwitchOnWireless()) {
                val cmd = "pm grant ${BuildConfig.APPLICATION_ID} android.permission.WRITE_SECURE_SETTINGS"
                val r = runCatching { ShellHub.exec(cmd) }.getOrNull()
                dao.insertLog(
                    com.phonecleaner.ai.data.LogEntity(time = System.currentTimeMillis(), command = cmd, result = r?.output.orEmpty().take(500), ok = r?.ok == true)
                )
            }
        }
    }

    /** Overridden in tests to point at a local server. */
    @androidx.annotation.VisibleForTesting
    var apiBaseUrl: String = "https://api.anthropic.com"

    /** Used in tests, where the Android Keystore does not exist. */
    @androidx.annotation.VisibleForTesting
    var apiKeyOverride: String? = null

    companion object {
        const val BATCH_SIZE = 15
        const val ERR_SHIZUKU = "Shizuku"
        const val ERR_ROOT = "Root"
        const val ERR_CONTROL = "Control"
        const val KEY_UNREADABLE = "KEY_UNREADABLE"
    }
}
