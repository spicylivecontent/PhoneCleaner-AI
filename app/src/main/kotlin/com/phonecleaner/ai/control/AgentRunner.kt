package com.phonecleaner.ai.control

import com.phonecleaner.ai.App
import com.phonecleaner.ai.R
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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    /** Changed system settings that can be put back from the Restore screen. */
    val undoable: Int = 0,
    val error: String? = null,
    val stopped: Boolean = false,
)

/** Owns the one phone-control task that can run at a time, independent of any screen of this app. */
object AgentRunner {
    val state = MutableStateFlow(AgentState())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    /** Replaces the accessibility service and its questions in tests. */
    @androidx.annotation.VisibleForTesting
    var testControl: PhoneControl? = null

    @androidx.annotation.VisibleForTesting
    var testAnswer: (suspend (String) -> Boolean)? = null

    val available get() = testControl != null || PhoneControlService.instance != null

    class Request(
        val title: String, val task: String, val setup: Boolean,
        val client: ClaudeClient, val model: ClaudeModel, val budgetUsd: Double,
        val swedish: Boolean, val device: String, val dao: AppDao, val ops: Ops,
    )

    fun start(r: Request): Job? {
        if (job?.isActive == true) return null
        val service = PhoneControlService.instance
        val control = testControl ?: service ?: return null
        val app = App.instance
        state.value = AgentState(running = true, title = r.title, status = app.getString(R.string.control_starting))
        val ui = object : AgentUi {
            override fun status(text: String) {
                state.value = state.value.copy(status = text)
                service?.overlay?.showBar(text) { stop() }
            }

            override fun cost(usd: Double) {
                state.value = state.value.copy(costUsd = usd)
            }

            override suspend fun log(text: String, ok: Boolean) {
                state.value = state.value.copy(steps = (state.value.steps + text).takeLast(300))
                r.dao.insertLog(LogEntity(time = System.currentTimeMillis(), command = "#", result = "Claude: $text", ok = ok))
            }

            override suspend fun confirm(action: String, reason: Guard.Reason): Boolean {
                testAnswer?.let { return it(action) }
                val o = service?.overlay ?: return false
                return o.confirm(app.getString(R.string.control_confirm_title), action + "\n\n" + app.getString(reasonText(reason)))
            }

            override suspend fun ask(question: String): String? =
                if (testControl != null) "ok" else service?.overlay?.ask(question)
        }
        return scope.launch {
            var before: Map<String, String>? = null
            try {
                ui.status(state.value.status)
                ui.log(app.getString(R.string.control_log_start, r.title))
                val shell = ShellHub.isReady() && ShellHub.uid() == 2000
                if (shell && !r.setup) before = SettingsDiff.snapshot(ShellHub)
                val direct: (suspend (String, String) -> Boolean)? = if (shell && !r.setup) {
                    { target, value -> r.ops.apply(Planned(Ops.SETTING, target, target.substringAfter(' '), newValue = value)) }
                } else null
                val agent = PhoneAgent(
                    r.client, r.model, control, ui, r.swedish, r.device, r.budgetUsd, direct,
                    finishedEarly = { r.setup && ShellHub.isReady() },
                )
                val result = agent.run(r.task, r.setup)
                state.value = state.value.copy(
                    success = result.success, summary = result.summary,
                    remaining = if (result.remaining == PhoneAgent.BUDGET) app.getString(R.string.control_budget_hit) else result.remaining,
                )
                if (result.summary.isNotBlank()) ui.log(result.summary, result.success)
            } catch (e: CancellationException) {
                state.value = state.value.copy(stopped = true)
                throw e
            } catch (e: ClaudeException) {
                state.value = state.value.copy(error = e.message ?: e.kind.name)
            } catch (t: Throwable) {
                state.value = state.value.copy(error = t.message ?: t.javaClass.simpleName)
            } finally {
                // Also after Stop: whatever was changed so far must be possible to undo.
                withContext(NonCancellable) {
                    val changed = before?.let { b ->
                        SettingsDiff.snapshot(ShellHub)?.let { a -> SettingsDiff.diff(b, a) }
                    }.orEmpty()
                    changed.forEach { r.ops.recordExternal(it.target, it.before, it.after) }
                    state.value = state.value.copy(running = false, finished = true, undoable = changed.size)
                    service?.overlay?.hideAll()
                    service?.returnToApp()
                }
            }
        }.also { job = it }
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
    }
}
