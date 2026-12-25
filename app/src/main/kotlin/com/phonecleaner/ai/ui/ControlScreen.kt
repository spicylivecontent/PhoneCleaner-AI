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
        BodyText(stringResource(R.string.control_intro))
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
                )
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
            if (agent.running) SideButton(stringResource(R.string.control_run), go, wide, false)
            else MainButton(stringResource(R.string.control_run), go, wide, can && own.isNotBlank())
        }
        Section(stringResource(R.string.control_presets)) {
            listOf(
                R.string.task_everything to AgentTasks.EVERYTHING,
                R.string.task_ads to AgentTasks.ADS,
                R.string.task_battery to AgentTasks.BATTERY,
                R.string.task_privacy to AgentTasks.PRIVACY,
            ).forEach { (name, task) ->
                val title = stringResource(name)
                LineRow(title, null, enabled = can) { pendingTask = task; pendingTitle = title }
            }
        }
        Section(stringResource(R.string.control_rules_title)) { BodyText(stringResource(R.string.control_rules)) }
        Section(stringResource(R.string.private_title)) {
            val marked by vm.privateApps.collectAsStateWithLifecycle()
            var open by rememberSaveable { mutableStateOf(false) }
            BodyText(stringResource(R.string.private_info))
            Buttons { SideButton(stringResource(R.string.private_choose), { open = !open }) }
            if (open) {
                val apps by produceState(emptyList<Triple<String, String, Boolean>>()) { value = vm.appsForPrivacy() }
                apps.forEach { (pkg, label, always) ->
                    CheckRow(label, always || pkg in marked, enabled = !always && !agent.running) { vm.setPrivate(pkg, it) }
                }
            }
        }
        if (agent.steps.isNotEmpty()) Section(stringResource(R.string.control_steps, agent.steps.size)) {
            agent.steps.takeLast(60).forEach { SmallText("• $it", Modifier.padding(top = 4.dp)) }
        }
    }

    pendingTitle?.let { title ->
        AskDialog(title, stringResource(R.string.auto_confirm_yes), { pendingTitle = null; vm.startTask(title, pendingTask) }, { pendingTitle = null }) {
            Text(stringResource(R.string.control_start_text, String.format(Locale.US, "$%.2f", budget)))
            if (!ready) Text(stringResource(R.string.control_not_undoable), Modifier.padding(top = 8.dp))
        }
    }
}

/** What Claude is doing right now, with a stop button. */
@Composable
fun AgentProgress(vm: MainViewModel) {
    val agent by vm.agent.collectAsStateWithLifecycle()
    if (!agent.running) return
    Sign(agent.title) {
        SignProgress()
        BodyText(agent.status)
        BodyText(stringResource(R.string.control_cost, String.format(Locale.US, "$%.2f", agent.costUsd)))
    }
    MainButton(stringResource(R.string.control_stop), { vm.stopAgent() }, Modifier.fillMaxWidth().padding(top = 12.dp))
}
