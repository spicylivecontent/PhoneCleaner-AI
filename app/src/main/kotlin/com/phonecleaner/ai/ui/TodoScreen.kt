package com.phonecleaner.ai.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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

    Page {
        BodyText(stringResource(R.string.todo_intro))
        if (!hasKey) WarningText(stringResource(R.string.research_need_key))
        if (!controlOn) WarningText(stringResource(R.string.err_control))
        AgentError(vm)
        AgentProgress(vm)

        Field(input, { input = it.take(5000) }, stringResource(R.string.todo_hint), Modifier.padding(top = 16.dp), singleLine = false, minLines = 2)
        Buttons { SideButton(stringResource(R.string.todo_add), { vm.addTodo(input); input = "" }, enabled = input.isNotBlank() && items.size < Todo.MAX_ITEMS) }

        // The page already has this name at the top.
        Column(Modifier.padding(top = 12.dp)) {
            if (items.isEmpty()) BodyText(stringResource(R.string.todo_empty))
            items.forEachIndexed { i, item -> TodoRow(vm, item, first = i == 0, locked = list.running) }
            if (list.budgetHit) WarningText(stringResource(R.string.todo_budget_hit))
            if (list.total > 0) BodyText(stringResource(R.string.control_cost, String.format(Locale.US, "$%.2f", list.spentUsd)))
            val wide = Modifier.fillMaxWidth().padding(top = 12.dp)
            // While Claude works, the stop button is the filled one.
            if (agent.running) SideButton(stringResource(R.string.todo_start, selected), {}, wide, false)
            else MainButton(stringResource(R.string.todo_start, selected), { confirm = true }, wide, selected > 0 && hasKey && controlOn && !auto.running && !list.running)
        }
    }

    if (confirm) AskDialog(stringResource(R.string.todo_title), stringResource(R.string.auto_confirm_yes), { confirm = false; vm.startList() }, { confirm = false }) {
        items.filter { it.selected }.forEachIndexed { i, it -> Text("${i + 1}. ${it.text}", Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.titleSmall) }
        Text(stringResource(R.string.todo_confirm, limit), Modifier.padding(top = 8.dp))
        if (!ready) Text(stringResource(R.string.control_not_undoable), Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun TodoRow(vm: MainViewModel, item: Todo, first: Boolean, locked: Boolean) {
    val up = stringResource(R.string.todo_up, item.text)
    val remove = stringResource(R.string.todo_remove, item.text)
    // The tick box brings its own room around it, so the row starts further out to line up with the text above.
    Row(Modifier.fillMaxWidth().offset(x = (-12).dp).padding(top = 4.dp), verticalAlignment = Alignment.Top) {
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
            if (status != null) SmallText(stringResource(status), color = if (item.status == Todo.Status.FAILED) look.warning else look.line)
            if (item.note.isNotBlank()) SmallText(item.note)
        }
        if (!first) LinkButton("↑", { vm.moveTodoUp(item.id) }, Modifier.semantics { contentDescription = up }, !locked)
        LinkButton("✕", { vm.removeTodo(item.id) }, Modifier.semantics { contentDescription = remove }, !locked)
    }
}
