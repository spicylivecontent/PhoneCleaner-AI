package com.phonecleaner.ai.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.phonecleaner.ai.App
import com.phonecleaner.ai.MainViewModel
import com.phonecleaner.ai.R
import com.phonecleaner.ai.Screen

private fun title(s: Screen) = when (s) {
    Screen.HOME -> R.string.app_name
    Screen.APPS -> R.string.tab_apps
    Screen.FILES -> R.string.tab_files
    Screen.CONTROL -> R.string.tab_claude
    Screen.MORE -> R.string.tab_more
    Screen.TODO -> R.string.todo_title
    Screen.SPEED -> R.string.speed_title
    Screen.CONNECTION -> R.string.conn_title
    Screen.SCAN -> R.string.step_scan
    Screen.RESEARCH -> R.string.step_research
    Screen.LIST -> R.string.step_list
    Screen.OPTIMIZE -> R.string.step_optimize
    Screen.RESTORE -> R.string.step_restore
    Screen.LOG -> R.string.step_log
    Screen.SETTINGS -> R.string.settings
}

private enum class Tab(val screen: Screen, val word: Int, val symbol: Symbol) {
    HOME(Screen.HOME, R.string.tab_home, Symbol.HOME), APPS(Screen.APPS, R.string.tab_apps, Symbol.APPS), FILES(Screen.FILES, R.string.tab_files, Symbol.FOLDER),
    CLAUDE(Screen.CONTROL, R.string.tab_claude, Symbol.SPARKLES), MORE(Screen.MORE, R.string.tab_more, Symbol.MORE),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppRoot(vm: MainViewModel = viewModel(viewModelStoreOwner = App.instance)) {
    val screen by vm.screen.collectAsStateWithLifecycle()
    val trail by vm.trail.collectAsStateWithLifecycle()
    val pile by vm.filePile.collectAsStateWithLifecycle()
    val trash by vm.files.trash.collectAsStateWithLifecycle()
    BackHandler(enabled = screen != Screen.HOME) { vm.back() }
    val back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    // Remembers how far down each screen was and what was written there. A screen that has been left with back starts afresh.
    val kept = rememberSaveableStateHolder()
    var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(screen, trail) { Screen.entries.forEach { if (!it.isTab && it != screen && it !in trail) kept.removeState(it.name) } }

    // The edge protects against camera holes and lifts everything above the keyboard. On wide screens the lines stay short enough to read.
    Box(Modifier.fillMaxSize().background(look.ground).windowInsetsPadding(WindowInsets.safeDrawing), Alignment.TopCenter) {
        PlanDialogs(vm)
        Column(Modifier.widthIn(max = Measure.widest).fillMaxSize()) {
            AnimatedContent(screen to round, Modifier.weight(1f).fillMaxWidth(), { fadeIn(tween(160)) togetherWith fadeOut(tween(80)) }, label = "screen") { (s, turn) ->
                kept.SaveableStateProvider(if (s.isTab) s.name + turn else s.name) {
                    Column(Modifier.fillMaxSize()) {
                        // The same as the phone's own back, so that it leaves a list inside a screen first.
                        val list = if (s == Screen.FILES) fileListTitle(pile, trash.size) else null
                        TopLine(list ?: stringResource(title(s)), if (s.isTab && list == null) null else ({ back?.onBackPressed() }))
                        Box(Modifier.weight(1f).fillMaxWidth()) { Content(s, vm) }
                    }
                }
            }
            if (screen.isTab && !WindowInsets.isImeVisible) Tabs(screen) { if (it == screen) { round++; vm.filePile.value = null } else vm.go(it) }
        }
    }
}

@Composable
private fun Content(screen: Screen, vm: MainViewModel) = when (screen) {
    Screen.HOME -> HomeScreen(vm)
    Screen.APPS -> AppsScreen(vm)
    Screen.FILES -> FilesScreen(vm)
    Screen.CONTROL -> ControlScreen(vm)
    Screen.MORE -> MoreScreen(vm)
    Screen.TODO -> TodoScreen(vm)
    Screen.SPEED -> SpeedScreen(vm)
    Screen.CONNECTION -> ConnectionScreen(vm)
    Screen.SCAN -> ScanScreen(vm)
    Screen.RESEARCH -> ResearchScreen(vm)
    Screen.LIST -> ListScreen(vm)
    Screen.OPTIMIZE -> OptimizeScreen(vm)
    Screen.RESTORE -> RestoreScreen(vm)
    Screen.LOG -> LogScreen(vm)
    Screen.SETTINGS -> SettingsScreen(vm)
}

/** The app's icon, or the way back, and where one is. */
@Composable
private fun TopLine(title: String, back: (() -> Unit)?) = Row(
    Modifier.fillMaxWidth().padding(start = if (back == null) 20.dp else 8.dp, end = 20.dp, top = 8.dp, bottom = 6.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically,
) {
    if (back == null) Brick(Modifier.padding(end = 14.dp)) else IconButton(Symbol.BACK, stringResource(R.string.back), back, Modifier.padding(end = 4.dp))
    Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineMedium, color = look.text)
}

@Composable
private fun Tabs(now: Screen, onChoose: (Screen) -> Unit) {
    val c = look
    val form = RoundedCornerShape(26.dp)
    val density = LocalDensity.current
    // The words may grow, but not so much that five of them no longer fit.
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.25f))) {
        Row(
            Modifier.fillMaxWidth().padding(Measure.edge, 6.dp, Measure.edge, 8.dp).then(if (c.dark) Modifier else Modifier.shadow(6.dp, form, ambientColor = Color(0x30102030), spotColor = Color(0x30102030)))
                .clip(form).background(c.field).selectableGroup().padding(4.dp),
        ) {
            for (t in Tab.entries) {
                val on = t.screen == now
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).selectable(on, role = Role.Tab) { onChoose(t.screen) }.heightIn(min = 54.dp).padding(vertical = 5.dp),
                    Arrangement.Center, Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.clip(RoundedCornerShape(50)).background(if (on) c.line.copy(alpha = .2f) else Color.Transparent).padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Icon(t.symbol, size = 22.dp, color = if (on) c.line else c.muted)
                    }
                    Text(
                        stringResource(t.word), Modifier.padding(top = 2.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (on) c.text else c.muted,
                    )
                }
            }
        }
    }
}

// The same drawing as in the launcher icon: a phone of glass and a star that wipes it clean.
private val phoneForm by lazy(LazyThreadSafetyMode.NONE) { PathParser().parsePathString("M46.5,28.5H61.5A7.5,7.5,0,0,1,69,36V72A7.5,7.5,0,0,1,61.5,79.5H46.5A7.5,7.5,0,0,1,39,72V36A7.5,7.5,0,0,1,46.5,28.5Z").toPath() }
private val starForm by lazy(LazyThreadSafetyMode.NONE) {
    PathParser().parsePathString("M54,36.5C55.8,49.2,58.3,51.9,70.8,54C58.3,56.1,55.8,58.8,54,71.5C52.2,58.8,49.7,56.1,37.2,54C49.7,51.9,52.2,49.2,54,36.5Z").toPath()
}

/** The app's icon in small. */
@Composable
fun Brick(modifier: Modifier = Modifier, size: Dp = 38.dp) = Canvas(modifier.size(size).clearAndSetSemantics { }) {
    drawRoundRect(Brush.linearGradient(listOf(Color(0xFF7C93FF), Color(0xFF252F98)), Offset.Zero, Offset(this.size.width, this.size.height)), cornerRadius = CornerRadius(this.size.width * .29f))
    scale(this.size.minDimension / 72f, Offset.Zero) {
        translate(-18f, -18f) {
            drawPath(phoneForm, Brush.linearGradient(listOf(Color.White.copy(alpha = .74f), Color.White.copy(alpha = .3f)), Offset(40f, 30f), Offset(64f, 78f)))
            drawPath(starForm, Color.White)
        }
    }
}
