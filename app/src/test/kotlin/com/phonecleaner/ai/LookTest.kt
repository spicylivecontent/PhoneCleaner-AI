package com.phonecleaner.ai

import android.os.Looper
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.phonecleaner.ai.control.AgentRunner
import com.phonecleaner.ai.control.AgentState
import com.phonecleaner.ai.data.AppDb
import com.phonecleaner.ai.shizuku.ShizukuManager
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Draws every screen with data in it, so that a change of look can be judged before it reaches the phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "sv-w360dp-h2600dp-hdpi")
class LookTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private lateinit var vm: MainViewModel
    private var set = ""

    @After fun tearDown() {
        AgentRunner.state.value = AgentState()
        repeat(20) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(25) }
        ShizukuManager.setTestShell(null)
        AppDb.closeForTest()
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        ctx.deleteDatabase("phonecleaner.db")
        File(ctx.filesDir, "scan.json").delete()
    }

    private fun until(condition: () -> Boolean) {
        rule.waitUntil(30_000) { shadowOf(Looper.getMainLooper()).idle(); condition() }
        rule.waitForIdle()
    }

    private fun path(name: String) = "build/look/${System.getProperty("look")}/$set-$name.png"
    private fun page(name: String) { rule.waitForIdle(); rule.activity.window.decorView.captureRoboImage(path(name)) }
    private fun page(screen: Screen) { rule.runOnUiThread { vm.go(screen) }; page(screen.name.lowercase()) }
    @OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)
    private fun dialog(name: String) { rule.waitForIdle(); captureScreenRoboImage(path(name)) }

    private fun draw(name: String) {
        set = name
        vm = ViewModelProvider(rule.activity.application as App)[MainViewModel::class.java]
        File(rule.activity.filesDir, "scan.json").delete()
        rule.runOnUiThread { vm.scan.value = null; vm.hasApiKey.value = false; vm.todo.value.forEach { vm.removeTodo(it.id) } }
        val data = android.os.Environment.getDataDirectory()
        org.robolectric.shadows.ShadowStatFs.registerStats(data, 31_250_000, 3_437_500, 3_437_500)
        rule.runOnUiThread { vm.loadSpeed() }
        page("home-first")
        rule.runOnUiThread { vm.go(Screen.CONNECTION) }
        rule.waitForIdle()
        rule.onNodeWithText(rule.activity.getString(R.string.conn_manual)).performScrollTo().performClick()
        page("connection-first")
        page("files-first", Screen.FILES)

        ShizukuManager.setTestShell(samplePhone(ApplicationProvider.getApplicationContext()))
        rule.runOnUiThread { vm.hasApiKey.value = true; vm.go(Screen.SCAN) }
        until { vm.shellReady.value }
        rule.runOnUiThread { vm.startScan() }
        until { vm.scan.value != null && !vm.scanning.value }
        runBlocking { AppDb.get(rule.activity).dao().upsertAnalyses(sampleAnalyses) }
        until { vm.selected.value.size == 4 }
        rule.runOnUiThread { vm.addTodo("Slå på mörkt läge\nTysta alla spel"); vm.files.testAccess = true; vm.files.refresh() }
        val shared = android.os.Environment.getExternalStorageDirectory()
        for ((f, size) in listOf("Download/faktura.pdf" to 5_000, "Download/faktura (1).pdf" to 5_000, "Documents/hyra.pdf" to 90_000, "DCIM/Screenshots/skarm.png" to 40_000)) {
            File(shared, f).apply { parentFile!!.mkdirs(); writeText("x".repeat(size)); setLastModified(1_760_000_000_000L) }
        }
        rule.runOnUiThread { vm.files.scan() }
        until { vm.files.report.value != null && !vm.files.busy.value }
        for (s in Screen.entries) page(s)
        rule.runOnUiThread { vm.go(Screen.FILES) }
        rule.onNodeWithText(rule.activity.getString(R.string.pile_documents), substring = true).performClick()
        rule.runOnUiThread { vm.files.toggle(vm.files.report.value!!.files.first { it.name == "faktura.pdf" }.path) }
        page("files-pile")
        rule.runOnUiThread { vm.go(Screen.HOME); vm.go(Screen.FILES) }

        rule.runOnUiThread { vm.go(Screen.LIST) }
        rule.onNodeWithText("Does com.miui.msa.global things.").performClick()
        dialog("list-detail")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed(); vm.go(Screen.HOME); vm.planClean() }
        until { vm.pendingPlan.value != null }
        dialog("plan")
        // The same plan as the autopilot shows it, with one app unticked.
        rule.runOnUiThread { vm.auto.value = MainViewModel.AutoState(MainViewModel.AutoStage.APPROVE, planned = 4); vm.keepInPlan(vm.pendingPlan.value!!.first(), false) }
        dialog("plan-autopilot")
        rule.runOnUiThread { vm.auto.value = MainViewModel.AutoState(); vm.planLeftOut.value = emptySet() }
        rule.runOnUiThread { vm.cancelPlan(); vm.speedPlan(); vm.go(Screen.CONTROL) }
        rule.runOnUiThread { AgentRunner.state.value = AgentState(running = true, title = "Stäng av annonser", status = "Öppnar Inställningar", steps = listOf("Öppnar Inställningar", "Trycker på Integritet"), costUsd = 0.12) }
        page("control-running")
        rule.runOnUiThread { AgentRunner.state.value = AgentState(title = "Stäng av annonser", finished = true, success = true, summary = "Annonser är avstängda i sju appar.", undoable = 3, costUsd = 0.41, warning = "\"Ge mig full åtkomst\"") }
        page("control-done")
    }

    private fun page(name: String, screen: Screen) { rule.runOnUiThread { vm.go(screen) }; page(name) }

    @Test fun light() = draw("light")
    @Test @Config(qualifiers = "sv-w360dp-h2600dp-night-hdpi") fun dark() = draw("dark")
    @Test fun large() { RuntimeEnvironment.setFontScale(2f); rule.activityRule.scenario.recreate(); draw("large") }
}
