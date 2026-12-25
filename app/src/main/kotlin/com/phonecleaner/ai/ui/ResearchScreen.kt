package com.phonecleaner.ai.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.phonecleaner.ai.MainViewModel
import com.phonecleaner.ai.R
import com.phonecleaner.ai.Screen
import com.phonecleaner.ai.ai.ClaudeException
import com.phonecleaner.ai.ai.Usage
import java.util.Locale

private fun usd(v: Double) = String.format(Locale.US, "$%.2f", v)

@Composable
fun ResearchScreen(vm: MainViewModel) {
    val scan by vm.scan.collectAsStateWithLifecycle()
    val analyses by vm.analyses.collectAsStateWithLifecycle()
    val state by vm.research.collectAsStateWithLifecycle()
    val hasKey by vm.hasApiKey.collectAsStateWithLifecycle()
    val model by vm.model.collectAsStateWithLifecycle()
    val s = scan

    // Keep the screen on while requests are running so the phone does not suspend the app.
    val view = LocalView.current
    DisposableEffect(state.running) {
        view.keepScreenOn = state.running
        onDispose { view.keepScreenOn = false }
    }

    Page {
        if (s == null) {
            Empty(Symbol.SCAN, stringResource(R.string.research_need_scan))
            MainButton(stringResource(R.string.apps_next_scan), { vm.go(Screen.SCAN) }, Modifier.fillMaxWidth(), symbol = Symbol.SCAN)
            return@Page
        }
        val candidates = vm.researchCandidates(s)
        val locked = s.apps.count { it.installed && it.locked }
        val cached = candidates.count { it.pkg in analyses }
        val todo = candidates.size - cached
        val batches = (todo + MainViewModel.BATCH_SIZE - 1) / MainViewModel.BATCH_SIZE
        val estimate = Usage.TYPICAL_BATCH.costUsd(model) * batches

        Lead(stringResource(R.string.research_intro))
        Section(stringResource(R.string.research_plan)) {
            BodyText(stringResource(R.string.research_plan_fmt, locked, cached, todo, batches))
            BodyText(stringResource(R.string.research_model_fmt, model.title))
            BodyText(stringResource(R.string.research_estimate_fmt, usd(estimate * 0.5), usd(estimate * 2)))
        }
        if (!hasKey) {
            WarningText(stringResource(R.string.research_need_key))
            Buttons { SideButton(stringResource(R.string.settings), { vm.go(Screen.SETTINGS) }) }
        }
        val wide = Modifier.fillMaxWidth().padding(top = 16.dp)
        if (state.running) SideButton(stringResource(R.string.cancel), { vm.cancelResearch() }, wide, symbol = Symbol.STOP)
        else MainButton(stringResource(if (cached > 0 && todo > 0) R.string.research_continue else R.string.research_start), { vm.startResearch() }, wide, hasKey && todo > 0, Symbol.RESEARCH)
        if (state.running || state.batchesDone > 0 || state.error != null) {
            Sign(stringResource(R.string.research_progress), Modifier.padding(top = 8.dp), if (state.finished) Symbol.CHECK else Symbol.RESEARCH) {
                if (state.batchesTotal > 0) SignProgress(state.batchesDone / state.batchesTotal.toFloat())
                BodyText(stringResource(R.string.research_progress_fmt, state.batchesDone, state.batchesTotal, state.packagesDone))
                BodyText(
                    stringResource(
                        R.string.research_cost_fmt,
                        usd(state.usage.costUsd(model)), state.usage.totalInput, state.usage.outputTokens, state.usage.searches,
                    )
                )
                if (state.running) BodyText(stringResource(R.string.research_keep_open))
                if (state.finished) BodyText(stringResource(R.string.research_done))
            }
            if (state.batchesFailed > 0) WarningText(stringResource(R.string.research_failed_fmt, state.batchesFailed))
            state.error?.let {
                val msg = if (it == MainViewModel.KEY_UNREADABLE) stringResource(R.string.key_unreadable) else when (state.errorKind) {
                    ClaudeException.Kind.BAD_KEY -> stringResource(R.string.research_err_key, it)
                    ClaudeException.Kind.NETWORK -> stringResource(R.string.research_err_network, it)
                    else -> stringResource(R.string.error_fmt, it)
                }
                WarningText(msg)
                BodyText(stringResource(R.string.research_resume_hint))
            }
        }
        if (todo == 0 && candidates.isNotEmpty()) {
            BodyText(stringResource(R.string.research_all_cached))
        }
    }
}
