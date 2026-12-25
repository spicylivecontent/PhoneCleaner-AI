package com.phonecleaner.ai.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.phonecleaner.ai.MainViewModel
import com.phonecleaner.ai.R
import com.phonecleaner.ai.Screen
import com.phonecleaner.ai.control.AgentTasks
import java.util.Locale

/** Give Claude a task to carry out on the phone. */
@Composable
fun ControlScreen(vm: MainViewModel) {
    val agent by vm.agent.collectAsStateWithLifecycle()
    val controlOn by vm.controlOn.collectAsStateWithLifecycle()
    val hasKey by vm.hasApiKey.collectAsStateWithLifecycle()
    val ready by vm.shellReady.collectAsStateWithLifecycle()
    val auto by vm.auto.collectAsStateWithLifecycle()
    val budget by vm.budget.collectAsStateWithLifecycle()
    var own by rememberSaveable { mutableStateOf("") }
    // Title and task of what is waiting for a yes.
    var pendingTitle by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingTask by rememberSaveable { mutableStateOf("") }
    val list by vm.list.collectAsStateWithLifecycle()
    val can = controlOn && hasKey && !agent.running && !auto.running && !list.running

    Page {
        Lead(stringResource(R.string.control_intro))
        if (!hasKey) WarningText(stringResource(R.string.research_need_key))
        if (!controlOn) WarningText(stringResource(R.string.err_control))
        AgentError(vm)

        AgentProgress(vm)
        if (agent.finished) {
            Sign(
                agent.title + ": " + stringResource(
                    when {
                        agent.stopped -> R.string.control_was_stopped
                        agent.error != null || !agent.success -> R.string.control_not_finished
                        else -> R.string.control_finished
                    }
                ),
                symbol = if (agent.error == null && agent.success && !agent.stopped) Symbol.CHECK else Symbol.INFO,
                mood = if (agent.error == null && agent.success && !agent.stopped) Mood.GOOD else Mood.NORMAL,
            ) {
                if (agent.summary.isNotBlank()) BodyText(agent.summary)
                if (agent.remaining.isNotBlank()) BodyText(stringResource(R.string.control_remaining, agent.remaining))
                BodyText(stringResource(R.string.control_cost, String.format(Locale.US, "$%.2f", agent.costUsd)))
            }
            agent.warning?.let { WarningText(stringResource(R.string.control_warning, it)) }
            agent.error?.let { WarningText(stringResource(R.string.error_fmt, it)) }
            val undoable = agent.undoable
            BodyText(
                when {
                    undoable == null -> stringResource(R.string.control_undo_pending)
                    undoable > 0 || ready -> stringResource(R.string.control_undoable, undoable)
                    else -> stringResource(R.string.control_not_undoable)
                }
            )
            Buttons {
                SideButton(stringResource(R.string.ok), { vm.dismissAgent() })
                if ((undoable ?: 0) > 0) SideButton(stringResource(R.string.step_restore), { vm.go(Screen.RESTORE) })
            }
        }

        Section(stringResource(R.string.control_own)) {
            Field(own, { own = it.take(2000) }, stringResource(R.string.control_own_hint), Modifier.padding(top = 10.dp), singleLine = false, minLines = 2)
            val title = stringResource(R.string.control_own_title)
            val go = { pendingTask = own; pendingTitle = title }
            val wide = Modifier.fillMaxWidth().padding(top = 12.dp)
            // While Claude works, the stop button is the filled one.
            if (agent.running) SideButton(stringResource(R.string.control_run), go, wide, false, Symbol.SPARKLES)
            else MainButton(stringResource(R.string.control_run), go, wide, can && own.isNotBlank(), Symbol.SPARKLES)
        }
        Group(stringResource(R.string.control_presets)) {
            Preset(R.string.task_everything, Symbol.TUNE, can) { pendingTask = AgentTasks.EVERYTHING; pendingTitle = it }
            Preset(R.string.task_ads, Symbol.ADS, can) { pendingTask = AgentTasks.ADS; pendingTitle = it }
            Preset(R.string.task_battery, Symbol.BATTERY, can) { pendingTask = AgentTasks.BATTERY; pendingTitle = it }
            Preset(R.string.task_privacy, Symbol.PRIVATE, can) { pendingTask = AgentTasks.PRIVACY; pendingTitle = it }
        }
        val todo by vm.todo.collectAsStateWithLifecycle()
        val marked by vm.privateApps.collectAsStateWithLifecycle()
        Group(modifier = Modifier.padding(top = 14.dp)) {
            LineRow(stringResource(R.string.todo_title), stringResource(R.string.todo_subtitle, todo.count { it.selected }), symbol = Symbol.TODO) { vm.go(Screen.TODO) }
            MoreRow(stringResource(R.string.private_title), stringResource(R.string.private_info), Symbol.LOCK) {
                val apps by produceState(emptyList<Triple<String, String, Boolean>>()) { value = vm.appsForPrivacy() }
                apps.forEach { (pkg, label, always) ->
                    CheckRow(label, always || pkg in marked, enabled = !always && !agent.running) { vm.setPrivate(pkg, it) }
                }
            }
            MoreRow(stringResource(R.string.control_rules_title), symbol = Symbol.SHIELD) { BodyText(stringResource(R.string.control_rules)) }
        }
        if (agent.steps.isNotEmpty()) Section(stringResource(R.string.control_steps, agent.steps.size)) {
            // The newest first: that is the one to follow while it works.
            agent.steps.takeLast(60).asReversed().forEach { SmallText(it, Modifier.padding(top = 6.dp), look.text) }
        }
    }

    pendingTitle?.let { title ->
        AskDialog(title, stringResource(R.string.auto_confirm_yes), { pendingTitle = null; vm.startTask(title, pendingTask) }, { pendingTitle = null }, symbol = Symbol.SPARKLES) {
            Text(stringResource(R.string.control_start_text, String.format(Locale.US, "$%.2f", budget)))
            if (!ready) Text(stringResource(R.string.control_not_undoable), Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun Preset(name: Int, symbol: Symbol, enabled: Boolean, onChoose: (String) -> Unit) {
    val title = stringResource(name)
    LineRow(title, null, symbol = symbol, enabled = enabled) { onChoose(title) }
}

/** What Claude is doing right now, with a stop button. */
@Composable
fun AgentProgress(vm: MainViewModel) {
    val agent by vm.agent.collectAsStateWithLifecycle()
    if (!agent.running) return
    Sign(agent.title, symbol = Symbol.SPARKLES) {
        SignProgress()
        BodyText(agent.status)
        BodyText(stringResource(R.string.control_cost, String.format(Locale.US, "$%.2f", agent.costUsd)), color = look.muted)
        MainButton(stringResource(R.string.control_stop), { vm.stopAgent() }, Modifier.fillMaxWidth().padding(top = 16.dp), symbol = Symbol.STOP)
    }
}
