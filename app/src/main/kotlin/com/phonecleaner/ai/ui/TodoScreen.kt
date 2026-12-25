package com.phonecleaner.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
        Lead(stringResource(R.string.todo_intro))
        if (!hasKey) WarningText(stringResource(R.string.research_need_key))
        if (!controlOn) WarningText(stringResource(R.string.err_control))
        AgentError(vm)
        AgentProgress(vm)

        Field(input, { input = it.take(5000) }, stringResource(R.string.todo_hint), Modifier.padding(top = 16.dp), singleLine = false, minLines = 2)
        Buttons { SideButton(stringResource(R.string.todo_add), { vm.addTodo(input); input = "" }, enabled = input.isNotBlank() && items.size < Todo.MAX_ITEMS, symbol = Symbol.PLUS) }

        Column {
            if (items.isEmpty()) Empty(Symbol.TODO, stringResource(R.string.todo_empty))
            else Group(modifier = Modifier.padding(top = 16.dp)) { items.forEachIndexed { i, item -> TodoRow(vm, item, first = i == 0, locked = list.running) } }
            if (list.budgetHit) WarningText(stringResource(R.string.todo_budget_hit))
            if (list.total > 0) BodyText(stringResource(R.string.control_cost, String.format(Locale.US, "$%.2f", list.spentUsd)))
            val wide = Modifier.fillMaxWidth().padding(top = 12.dp)
            // While Claude works, the stop button is the filled one.
            if (agent.running) SideButton(stringResource(R.string.todo_start, selected), {}, wide, false, Symbol.SPARKLES)
            else MainButton(stringResource(R.string.todo_start, selected), { confirm = true }, wide, selected > 0 && hasKey && controlOn && !auto.running && !list.running, Symbol.SPARKLES)
        }
    }

    if (confirm) AskDialog(stringResource(R.string.todo_title), stringResource(R.string.auto_confirm_yes), { confirm = false; vm.startList() }, { confirm = false }, symbol = Symbol.SPARKLES) {
        items.filter { it.selected }.forEachIndexed { i, it -> Text("${i + 1}. ${it.text}", Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.titleSmall) }
        Text(stringResource(R.string.todo_confirm, limit), Modifier.padding(top = 8.dp))
        if (!ready) Text(stringResource(R.string.control_not_undoable), Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun TodoRow(vm: MainViewModel, item: Todo, first: Boolean, locked: Boolean) {
    val up = stringResource(R.string.todo_up, item.text)
    val remove = stringResource(R.string.todo_remove, item.text)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Measure.inner)).background(look.field).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).toggleable(item.selected, !locked, Role.Checkbox) { vm.selectTodo(item.id, it) }.heightIn(min = Measure.row).padding(start = 14.dp, top = 10.dp, bottom = 10.dp),
            Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
        ) {
            Tick(item.selected, enabled = !locked)
            Column(Modifier.weight(1f)) {
                Text(item.text, style = MaterialTheme.typography.titleMedium)
                val status = when (item.status) {
                    Todo.Status.NEW -> null
                    Todo.Status.RUNNING -> R.string.todo_running
                    Todo.Status.DONE -> R.string.todo_done
                    Todo.Status.PARTLY -> R.string.todo_partly
                    Todo.Status.FAILED -> R.string.todo_failed
                }
                if (status != null) RowText(stringResource(status), when (item.status) { Todo.Status.FAILED -> look.warning; Todo.Status.DONE -> look.good; else -> look.line })
                if (item.note.isNotBlank()) RowText(item.note)
            }
        }
        if (!first) IconButton(Symbol.UP, up, { vm.moveTodoUp(item.id) }, enabled = !locked, color = look.muted)
        IconButton(Symbol.CLOSE, remove, { vm.removeTodo(item.id) }, enabled = !locked, color = look.muted)
    }
}
