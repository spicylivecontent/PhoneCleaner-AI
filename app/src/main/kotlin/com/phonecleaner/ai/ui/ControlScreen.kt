package com.phonecleaner.ai.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(stringResource(R.string.control_intro))
        if (!hasKey) Text(stringResource(R.string.research_need_key), Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error)
        if (!controlOn) Text(stringResource(R.string.err_control), Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error)
        AgentError(vm)

        AgentProgress(vm)
        if (agent.finished) SectionCard(
            agent.title + ": " + stringResource(
                when {
                    agent.stopped -> R.string.control_was_stopped
                    agent.error != null || !agent.success -> R.string.control_not_finished
                    else -> R.string.control_finished
                }
            ),
            container = MaterialTheme.colorScheme.secondaryContainer,
        ) {
            agent.warning?.let { Text(stringResource(R.string.control_warning, it), color = MaterialTheme.colorScheme.error) }
            agent.error?.let { Text(stringResource(R.string.error_fmt, it), color = MaterialTheme.colorScheme.error) }
            if (agent.summary.isNotBlank()) BodyText(agent.summary)
            if (agent.remaining.isNotBlank()) BodyText(stringResource(R.string.control_remaining, agent.remaining))
            BodyText(stringResource(R.string.control_cost, String.format(Locale.US, "$%.2f", agent.costUsd)))
            val undoable = agent.undoable
            BodyText(
                when {
                    undoable == null -> stringResource(R.string.control_undo_pending)
                    undoable > 0 || ready -> stringResource(R.string.control_undoable, undoable)
                    else -> stringResource(R.string.control_not_undoable)
                }
            )
            if ((undoable ?: 0) > 0) OutlinedButton(onClick = { vm.go(Screen.RESTORE) }) { Text(stringResource(R.string.step_restore)) }
            TextButton(onClick = { vm.dismissAgent() }) { Text(stringResource(R.string.ok)) }
        }

        SectionCard(stringResource(R.string.control_own)) {
            OutlinedTextField(
                own, { own = it.take(2000) }, label = { Text(stringResource(R.string.control_own_hint)) },
                minLines = 2, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            val title = stringResource(R.string.control_own_title)
            Button(
                onClick = { pendingTask = own; pendingTitle = title }, enabled = can && own.isNotBlank(),
                modifier = Modifier.padding(top = 8.dp),
            ) { Text(stringResource(R.string.control_run)) }
        }
        SectionCard(stringResource(R.string.control_presets)) {
            listOf(
                R.string.task_everything to AgentTasks.EVERYTHING,
                R.string.task_ads to AgentTasks.ADS,
                R.string.task_battery to AgentTasks.BATTERY,
                R.string.task_privacy to AgentTasks.PRIVACY,
            ).forEach { (name, task) ->
                val title = stringResource(name)
                OutlinedButton(
                    onClick = { pendingTask = task; pendingTitle = title }, enabled = can,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                ) { Text(title) }
            }
        }
        SectionCard(stringResource(R.string.control_rules_title)) { BodyText(stringResource(R.string.control_rules)) }
        SectionCard(stringResource(R.string.private_title)) {
            val marked by vm.privateApps.collectAsStateWithLifecycle()
            var open by rememberSaveable { mutableStateOf(false) }
            BodyText(stringResource(R.string.private_info))
            OutlinedButton(onClick = { open = !open }, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.private_choose)) }
            if (open) {
                val apps by produceState(emptyList<Triple<String, String, Boolean>>()) { value = vm.appsForPrivacy() }
                apps.forEach { (pkg, label, always) ->
                    Row(
                        Modifier.fillMaxWidth().toggleable(value = always || pkg in marked, enabled = !always && !agent.running) { vm.setPrivate(pkg, it) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = always || pkg in marked, onCheckedChange = null, enabled = !always, modifier = Modifier.padding(end = 12.dp))
                        Text(label)
                    }
                }
            }
        }
        if (agent.steps.isNotEmpty()) SectionCard(stringResource(R.string.control_steps, agent.steps.size)) {
            agent.steps.takeLast(60).forEach {
                Text("• $it", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    pendingTitle?.let { title ->
        AlertDialog(
            onDismissRequest = { pendingTitle = null },
            title = { Text(title) },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.control_start_text, String.format(Locale.US, "$%.2f", budget)))
                    if (!ready) Text(stringResource(R.string.control_not_undoable), Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = {
                Button(onClick = { pendingTitle = null; vm.startTask(title, pendingTask) }) { Text(stringResource(R.string.auto_confirm_yes)) }
            },
            dismissButton = { TextButton(onClick = { pendingTitle = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** What Claude is doing right now, with a stop button. */
@Composable
fun AgentProgress(vm: MainViewModel) {
    val agent by vm.agent.collectAsStateWithLifecycle()
    if (agent.running) SectionCard(agent.title) {
        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
        BodyText(agent.status)
        BodyText(stringResource(R.string.control_cost, String.format(Locale.US, "$%.2f", agent.costUsd)))
        Button(onClick = { vm.stopAgent() }, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.control_stop)) }
    }
}
