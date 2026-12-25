package com.phonecleaner.ai.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.phonecleaner.ai.App
import com.phonecleaner.ai.MainViewModel
import com.phonecleaner.ai.R
import com.phonecleaner.ai.Screen

@Composable
fun AppRoot(vm: MainViewModel = viewModel(viewModelStoreOwner = App.instance)) {
    val screen by vm.screen.collectAsStateWithLifecycle()
    BackHandler(enabled = screen != Screen.HOME) { vm.go(Screen.HOME) }
    val title = when (screen) {
        Screen.HOME -> R.string.app_name
        Screen.CONTROL -> R.string.step_control
        Screen.TODO -> R.string.todo_title
        Screen.SPEED -> R.string.speed_title
        Screen.FILES -> R.string.files_title
        Screen.CONNECTION -> R.string.conn_title
        Screen.SCAN -> R.string.step_scan
        Screen.RESEARCH -> R.string.step_research
        Screen.LIST -> R.string.step_list
        Screen.OPTIMIZE -> R.string.step_optimize
        Screen.RESTORE -> R.string.step_restore
        Screen.LOG -> R.string.step_log
        Screen.SETTINGS -> R.string.settings
    }
    val back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    // The edge protects against camera holes and lifts everything above the keyboard. On wide screens the lines stay short enough to read.
    Box(Modifier.fillMaxSize().background(look.ground).windowInsetsPadding(WindowInsets.safeDrawing), Alignment.TopCenter) {
        PlanDialogs(vm)
        Column(Modifier.widthIn(max = Measure.widest).fillMaxSize()) {
            TopLine(stringResource(title))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (screen) {
                    Screen.HOME -> HomeScreen(vm)
                    Screen.CONTROL -> ControlScreen(vm)
                    Screen.TODO -> TodoScreen(vm)
                    Screen.SPEED -> SpeedScreen(vm)
                    Screen.FILES -> FilesScreen(vm)
                    Screen.CONNECTION -> ConnectionScreen(vm)
                    Screen.SCAN -> ScanScreen(vm)
                    Screen.RESEARCH -> ResearchScreen(vm)
                    Screen.LIST -> ListScreen(vm)
                    Screen.OPTIMIZE -> OptimizeScreen(vm)
                    Screen.RESTORE -> RestoreScreen(vm)
                    Screen.LOG -> LogScreen(vm)
                    Screen.SETTINGS -> SettingsScreen(vm)
                }
            }
            // The same as the phone's own back, so that it leaves a list inside a screen first.
            if (screen != Screen.HOME) LinkButton(stringResource(R.string.back), { back?.onBackPressed() }, Modifier.padding(horizontal = 10.dp, vertical = 2.dp))
        }
    }
}

/** The app's letter in its own colour, and where one is. */
@Composable
private fun TopLine(title: String) = Row(Modifier.fillMaxWidth().padding(Measure.edge, 14.dp, Measure.edge, 10.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.defaultMinSize(30.dp, 26.dp).clip(RoundedCornerShape(6.dp)).background(look.line), Alignment.Center) {
        Text("P", Modifier.clearAndSetSemantics { }, style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, lineHeight = 24.sp), color = look.onLine)
    }
    Text(title, Modifier.weight(1f).padding(start = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge, color = look.text)
}
