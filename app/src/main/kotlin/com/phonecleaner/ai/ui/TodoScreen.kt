package com.phonecleaner.ai.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.phonecleaner.ai.MainViewModel
import com.phonecleaner.ai.R
import com.phonecleaner.ai.data.Todo
import java.util.Locale

/** The user's own list of things for Claude to do, done one after the other. */
@Composable
fun TodoScreen(vm: MainViewModel) {
    val items by vm.todo.collectAsStateWithLifecycle()
    val list by vm.list.collectAsStateWithLifecycle()
    val agent by vm.agent.collectAsStateWithLifecycle()
    val auto by vm.auto.collectAsStateWithLifecycle()
    val controlOn by vm.controlOn.collectAsStateWithLifecycle()
    val hasKey by vm.hasApiKey.collectAsStateWithLifecycle()
    val ready by vm.shellReady.collectAsStateWithLifecycle()
    val budget by vm.budget.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf(false) }
    val selected = items.count { it.selected }
    val limit = String.format(Locale.US, "$%.2f", budget)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(stringResource(R.string.todo_intro))
        if (!hasKey) Text(stringResource(R.string.research_need_key), Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error)
        if (!controlOn) Text(stringResource(R.string.err_control), Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error)
        AgentError(vm)
        AgentProgress(vm)

        OutlinedTextField(
            input, { input = it.take(5000) }, label = { Text(stringResource(R.string.todo_hint)) },
            minLines = 2, modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        )
        Button(
            onClick = { vm.addTodo(input); input = "" },
            enabled = input.isNotBlank() && items.size < Todo.MAX_ITEMS, modifier = Modifier.padding(top = 8.dp),
        ) { Text(stringResource(R.string.todo_add)) }

        SectionCard(stringResource(R.string.todo_title)) {
            if (items.isEmpty()) BodyText(stringResource(R.string.todo_empty))
            items.forEachIndexed { i, item -> TodoRow(vm, item, first = i == 0, locked = list.running) }
            if (list.budgetHit) Text(
                stringResource(R.string.todo_budget_hit), Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error,
            )
            if (list.total > 0) BodyText(stringResource(R.string.control_cost, String.format(Locale.US, "$%.2f", list.spentUsd)))
            Button(
                onClick = { confirm = true },
                enabled = selected > 0 && hasKey && controlOn && !agent.running && !auto.running && !list.running,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            ) { Text(stringResource(R.string.todo_start, selected)) }
        }
    }

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.todo_title)) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                items.filter { it.selected }.forEachIndexed { i, it -> Text("${i + 1}. ${it.text}", Modifier.padding(bottom = 4.dp)) }
                Text(stringResource(R.string.todo_confirm, limit), Modifier.padding(top = 8.dp))
                if (!ready) Text(stringResource(R.string.control_not_undoable), Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { Button(onClick = { confirm = false; vm.startList() }) { Text(stringResource(R.string.auto_confirm_yes)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun TodoRow(vm: MainViewModel, item: Todo, first: Boolean, locked: Boolean) {
    val up = stringResource(R.string.todo_up, item.text)
    val remove = stringResource(R.string.todo_remove, item.text)
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.Top) {
        Checkbox(checked = item.selected, onCheckedChange = { vm.selectTodo(item.id, it) }, enabled = !locked)
        Column(Modifier.weight(1f).padding(top = 12.dp)) {
            Text(item.text)
            val status = when (item.status) {
                Todo.Status.NEW -> null
                Todo.Status.RUNNING -> R.string.todo_running
                Todo.Status.DONE -> R.string.todo_done
                Todo.Status.PARTLY -> R.string.todo_partly
                Todo.Status.FAILED -> R.string.todo_failed
            }
            if (status != null) Text(
                stringResource(status), style = MaterialTheme.typography.labelLarge,
                color = if (item.status == Todo.Status.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
            if (item.note.isNotBlank()) Text(item.note, style = MaterialTheme.typography.bodySmall)
        }
        if (!first) TextButton(onClick = { vm.moveTodoUp(item.id) }, enabled = !locked, modifier = Modifier.semantics { contentDescription = up }) { Text("↑") }
        TextButton(onClick = { vm.removeTodo(item.id) }, enabled = !locked, modifier = Modifier.semantics { contentDescription = remove }) { Text("✕") }
    }
}
