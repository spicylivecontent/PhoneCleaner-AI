package com.phonecleaner.ai.control

import com.phonecleaner.ai.App
import com.phonecleaner.ai.R
import com.phonecleaner.ai.WorkService
import com.phonecleaner.ai.adb.AdbManager
import com.phonecleaner.ai.ai.ClaudeClient
import com.phonecleaner.ai.ai.ClaudeException
import com.phonecleaner.ai.ai.ClaudeModel
import com.phonecleaner.ai.data.AppDao
import com.phonecleaner.ai.data.LogEntity
import com.phonecleaner.ai.ops.Ops
import com.phonecleaner.ai.ops.Planned
import com.phonecleaner.ai.shizuku.ShellHub
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File

data class AgentState(
    val running: Boolean = false,
    val title: String = "",
    val status: String = "",
    val steps: List<String> = emptyList(),
    val costUsd: Double = 0.0,
    val finished: Boolean = false,
    val success: Boolean = false,
    val summary: String = "",
    val remaining: String = "",
    /** Changed system settings that can be put back from the Restore screen. Null while (or if) that is unknown. */
    val undoable: Int? = null,
    val error: String? = null,
    val stopped: Boolean = false,
    /** Words on a screen that tried to give Claude orders. */
    val warning: String? = null,
)

/** Owns the one phone-control task that can run at a time, independent of any screen of this app. */
object AgentRunner {
    val state = MutableStateFlow(AgentState())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var recording: Job? = null

    /** What the stop button does. The view model widens it to stop the whole autopilot. */
    var onStop: () -> Unit = { stop() }

    private val snapshotFile get() = File(App.instance.filesDir, "settings-before.json")

    /** Replaces the accessibility service and its questions in tests. */
    @androidx.annotation.VisibleForTesting
    var testControl: PhoneControl? = null

    @androidx.annotation.VisibleForTesting
    var testAnswer: (suspend (String) -> Boolean)? = null

    /** Tests share this object, but each has its own main thread queue. */
    @androidx.annotation.VisibleForTesting
    fun resetForTest() {
        job?.cancel()
        recording?.cancel()
        job = null
        recording = null
        testControl = null
        snapshotFile.delete()
        state.value = AgentState()
    }

    val available get() = testControl != null || PhoneControlService.instance != null

    class Request(
        val title: String, val task: String, val setup: Boolean,
        val client: ClaudeClient, val model: ClaudeModel, val budgetUsd: Double,
        val swedish: Boolean, val device: String, val dao: AppDao, val ops: Ops,
        val privateApps: Set<String> = emptySet(),
        val hints: List<String> = emptyList(), val onLearned: (String) -> Unit = {},
    )

    /** Shows the bar with the stop button (and keeps the screen on) in all apps. */
    fun showBar(text: String) {
        PhoneControlService.instance?.overlay?.showBar(text) { onStop() }
    }

    fun hideBar() {
        PhoneControlService.instance?.overlay?.hideAll()
    }

    /** Works out which apps on this phone are private: the built-in list, names that give it away, and the user's own marks. */
    suspend fun refreshPrivateApps(control: PhoneControl, marked: Set<String>) {
        val apps = control.findApps("")
        val private = apps.filter { it.pkg in marked || Guard.looksPrivate(it.pkg, it.label) }
        Guard.extraPrivate = private.map { it.pkg }.toSet()
        Guard.privateLabels = private.map { it.label }.filter { it.isNotBlank() }.toSet()
    }

    fun start(r: Request): Job? {
        if (job?.isActive == true) return null
        val service = PhoneControlService.instance
        val control = testControl ?: service ?: return null
        val app = App.instance
        state.value = AgentState(running = true, title = r.title, status = app.getString(R.string.control_starting))
        val ui = object : AgentUi {
            override fun status(text: String) {
                state.value = state.value.copy(status = text)
                showBar(text)
            }

            override fun cost(usd: Double) {
                state.value = state.value.copy(costUsd = usd)
            }

            override suspend fun log(text: String, ok: Boolean) {
                state.value = state.value.copy(steps = (state.value.steps + text).takeLast(300))
                r.dao.insertLog(LogEntity(time = System.currentTimeMillis(), command = "#", result = "Claude: $text", ok = ok))
            }

            override suspend fun confirm(action: String, reason: Guard.Reason): Boolean? {
                testAnswer?.let { return it(action) }
                val o = service?.overlay ?: return null
                return o.confirm(app.getString(R.string.control_confirm_title), action + "\n\n" + app.getString(reasonText(reason)))
            }

            override suspend fun ask(question: String, reply: Boolean): String? =
                if (testControl != null) "ok" else service?.overlay?.ask(question, reply)

            override fun warned(text: String) {
                state.value = state.value.copy(warning = text)
            }

            override fun locked(on: Boolean) = WorkService.alertLocked(app, on)
        }
        return scope.launch {
            var watching = false
            try {
                ui.status(state.value.status)
                ui.log(app.getString(R.string.control_log_start, r.title))
                refreshPrivateApps(control, r.privateApps)
                // The previous task's changes must be recorded before a new comparison starts.
                withTimeoutOrNull(30_000) { recording?.join() }
                val shell = ShellHub.isReady() && ShellHub.uid() == 2000
                if (shell && !r.setup) {
                    recordChanges(r.ops)
                    watching = SettingsDiff.snapshot(ShellHub)?.let { save(it) } != null
                }
                val direct: (suspend (String, String) -> Boolean)? = if (shell && !r.setup) {
                    { target, value -> r.ops.apply(Planned(Ops.SETTING, target, target.substringAfter(' '), newValue = value)) }
                } else null
                val agent = PhoneAgent(
                    r.client, r.model, control, ui, r.swedish, r.device, r.budgetUsd, direct,
                    finishedEarly = { r.setup && ShellHub.isReady() }, hints = r.hints,
                )
                val result = agent.run(r.task, r.setup)
                state.value = state.value.copy(
                    success = result.success, summary = result.summary,
                    remaining = if (result.remaining == PhoneAgent.BUDGET) app.getString(R.string.control_budget_hit) else result.remaining,
                )
                if (result.learned.isNotBlank()) r.onLearned(result.learned)
                if (result.summary.isNotBlank()) ui.log(result.summary, result.success)
            } catch (e: CancellationException) {
                state.value = state.value.copy(stopped = true)
                throw e
            } catch (e: ClaudeException) {
                state.value = state.value.copy(error = e.message ?: e.kind.name)
            } catch (t: Throwable) {
                state.value = state.value.copy(error = t.message ?: t.javaClass.simpleName)
            } finally {
                // Stop must feel immediate: first give the phone back, then sort out what can be undone.
                hideBar()
                WorkService.alertLocked(app, false)
                state.value = state.value.copy(running = false, finished = true, undoable = if (watching) null else 0)
                if (watching) recording = scope.launch {
                    val n = recordChanges(r.ops)
                    if (!state.value.running) state.value = state.value.copy(undoable = n)
                }
                if (service != null) scope.launch {
                    if (!service.returnToApp()) {
                        val st = state.value
                        service.overlay.notice(
                            app.getString(R.string.control_over, r.title),
                            listOf(st.error.orEmpty(), st.summary, st.remaining).filter { it.isNotBlank() }.joinToString("\n\n"),
                        )
                    }
                }
            }
        }.also { job = it }
    }

    private suspend fun save(snapshot: Map<String, String>) = withContext(Dispatchers.IO) {
        runCatching { snapshotFile.writeText(JSONObject(snapshot as Map<*, *>).toString()) }.getOrNull()
    }

    /**
     * Compares the settings with the saved "before" file and records the
     * differences so they can be undone. The file survives if the app is killed
     * or the connection drops; it is then handled at the next connection.
     * Returns the number of changes, or null if they could not be read.
     */
    suspend fun recordChanges(ops: Ops): Int? {
        val before = withContext(Dispatchers.IO) {
            runCatching {
                val o = JSONObject(snapshotFile.readText())
                o.keys().asSequence().associateWith { o.getString(it) }
            }.getOrNull()
        } ?: return 0
        if (!ShellHub.isReady() && !AdbManager.connect(switchOn = true)) return null
        val after = SettingsDiff.snapshot(ShellHub) ?: return null
        val changed = SettingsDiff.diff(before, after)
        changed.forEach { ops.recordExternal(it.target, it.before, it.after) }
        withContext(Dispatchers.IO) { snapshotFile.delete() }
        return changed.size
    }

    fun stop() {
        job?.cancel()
    }

    fun dismiss() {
        if (!state.value.running) state.value = AgentState()
    }

    fun reasonText(r: Guard.Reason): Int = when (r) {
        Guard.Reason.PRIVATE_APP -> R.string.reason_private
        Guard.Reason.OWN_APP -> R.string.reason_own
        Guard.Reason.PASSWORD -> R.string.reason_password
        Guard.Reason.FACTORY_RESET -> R.string.reason_reset
        Guard.Reason.PAYMENT -> R.string.reason_payment
        Guard.Reason.DELETE -> R.string.reason_delete
        Guard.Reason.SEND -> R.string.reason_send
        Guard.Reason.INSTALL -> R.string.reason_install
        Guard.Reason.ACCOUNT -> R.string.reason_account
        Guard.Reason.POWER -> R.string.reason_power
        Guard.Reason.PERMISSION -> R.string.reason_permission
        Guard.Reason.DEBUGGING -> R.string.reason_debugging
        Guard.Reason.UNKNOWN_TARGET -> R.string.reason_unknown
        Guard.Reason.ADDRESS -> R.string.reason_address
        Guard.Reason.INJECTION -> R.string.reason_injection
        Guard.Reason.LOGIN -> R.string.reason_login
        Guard.Reason.SECURITY -> R.string.reason_security
        Guard.Reason.RESET -> R.string.reason_reset_settings
    }
}
