package com.phonecleaner.ai

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import com.phonecleaner.ai.data.AppDb
import com.phonecleaner.ai.shizuku.ShizukuManager
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders every screen with real data in both languages and drives the main buttons. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h2000dp")
class UiSmokeTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = rule.activity.application
    private fun str(id: Int, vararg args: Any) = rule.activity.getString(id, *args)
    private lateinit var phone: FakePhone
    private lateinit var vm: MainViewModel

    @After fun tearDown() {
        // Let late background writes finish before Robolectric resets the app's files for the next test.
        repeat(20) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(25) }
        ShizukuManager.setTestShell(null)
        AppDb.closeForTest()
        // Robolectric can hand the next test this test's files: remove them explicitly.
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        ctx.deleteDatabase("phonecleaner.db")
        java.io.File(ctx.filesDir, "scan.json").delete()
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        try {
            // Work finishing on background threads posts back to the main looper, which Robolectric only runs when asked.
            rule.waitUntil(30_000) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                condition()
            }
        } catch (t: Throwable) {
            throw AssertionError(
                "timed out waiting for $what; screen=${vm.screen.value} scanning=${vm.scanning.value} scanError=${vm.scanError.value} " +
                    "shizuku=${vm.shizukuState.value} last=${phone.commands.takeLast(1)} threads=" +
                    "scanNull=${vm.scan.value == null} step=${vm.scanStep.value} " + Thread.getAllStackTraces().filter { it.value.any { f -> f.className.contains("phonecleaner.ai.scan") || f.className.contains("MainViewModel") } }
                        .map { it.key.name + ":" + it.value.take(22).joinToString(" < ") { f -> f.className.substringAfterLast('.') + "." + f.methodName + ":" + f.lineNumber } }, t
            )
        }
        rule.waitForIdle()
    }

    private fun waitForFiles() {
        rule.waitUntil(20_000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.files.report.value != null && !vm.files.busy.value
        }
        rule.waitForIdle()
    }

    /** Presses one of the tabs at the bottom. Its word can also be the heading of the page. */
    private fun tab(name: Int) {
        rule.onNode(hasText(str(name)) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        rule.waitForIdle()
    }

    private fun walkThrough() {
        vm = ViewModelProvider(app as App)[MainViewModel::class.java]
        // Robolectric can hand a later test the previous test's files; always start from "not scanned".
        java.io.File(app.filesDir, "scan.json").delete()
        rule.runOnUiThread { vm.scan.value = null; vm.removeOldList() }
        // The database lives as long as the process, so an earlier test class may have left its analyses.
        runBlocking { AppDb.get(app).dao().clearAnalyses() }
        rule.waitForIdle()

        // Start page without Shizuku: explains how to start it.
        rule.onNodeWithText(str(R.string.setup_title)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.setup_control_on)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.auto_later)).performScrollTo().assertIsDisplayed()
        tab(R.string.tab_claude)
        rule.onNodeWithText(str(R.string.err_control)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.task_ads)).performScrollTo().assertIsDisplayed()
        rule.runOnUiThread { vm.go(Screen.HOME) }
        // Own tasks are done in another app now. Only a list that was written here before is shown, until it is removed.
        tab(R.string.tab_claude)
        rule.onNodeWithText(str(R.string.old_list_title)).assertDoesNotExist()
        rule.runOnUiThread { vm.oldList.value = listOf("Mörkt läge", "Tystare") }
        rule.onNodeWithText(str(R.string.old_list_title)).performScrollTo().performClick()
        rule.onNodeWithText("• Tystare").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(str(R.string.old_list_copy)).performScrollTo().performClick()
        val clip = app.getSystemService(android.content.ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString()
        assertEquals("Mörkt läge\nTystare", clip)
        rule.onNodeWithText(str(R.string.old_list_remove)).performScrollTo().performClick()
        rule.onNodeWithText(str(R.string.old_list_remove_text)).assertIsDisplayed()
        rule.onAllNodesWithText(str(R.string.old_list_remove)).onLast().performClick()
        rule.onNodeWithText(str(R.string.old_list_title)).assertDoesNotExist()
        tab(R.string.tab_more)
        rule.onNodeWithText(str(R.string.weekly_title)).performScrollTo().assertIsDisplayed()
        // Files: permission page first, then the piles, and the question before anything is moved.
        tab(R.string.tab_files)
        rule.onNodeWithText(str(R.string.files_access_button)).assertIsDisplayed()
        val shared = android.os.Environment.getExternalStorageDirectory()
        val doc = java.io.File(shared, "Download/faktura.pdf").apply { parentFile!!.mkdirs(); writeText("x".repeat(5000)); setLastModified(System.currentTimeMillis() - 90_000_000L) }
        rule.runOnUiThread { vm.files.testAccess = true; vm.files.refresh() }
        rule.onNodeWithText(str(R.string.files_scan)).performClick()
        waitForFiles()
        rule.onNodeWithText(str(R.string.pile_documents), substring = true).performScrollTo().performClick()
        rule.onNodeWithText("faktura.pdf").assertIsDisplayed()
        rule.runOnUiThread { vm.files.toggle(vm.files.report.value!!.files.single { it.name == "faktura.pdf" }.path) }
        rule.onNodeWithText(str(R.string.files_trash_selected, 1, "5 kB")).performClick()
        rule.onNodeWithText(str(R.string.files_ask_trash, 1)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.cancel)).performClick()
        assertTrue(doc.exists())
        rule.runOnUiThread { vm.go(Screen.HOME) }
        rule.onNodeWithText(str(R.string.speed_title)).performScrollTo().performClick()
        rule.onNodeWithText(str(R.string.speed_need_scan)).performScrollTo().assertIsDisplayed()
        rule.runOnUiThread { vm.go(Screen.HOME) }
        rule.onNodeWithText(str(R.string.setup_connection_self)).performScrollTo().performClick()
        rule.onNodeWithText(str(R.string.conn_pair_start)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.conn_manual)).performScrollTo().performClick()
        rule.onNodeWithText(str(R.string.conn_pair_button)).performScrollTo().assertIsDisplayed()

        phone = samplePhone(ApplicationProvider.getApplicationContext())
        ShizukuManager.setTestShell(phone)
        waitFor("shizuku ready") { rule.onAllNodesWithText(str(R.string.shizuku_test)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(str(R.string.conn_ready_shizuku)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(str(R.string.shizuku_test)).performScrollTo().performClick()
        waitFor("id output") { rule.onAllNodesWithText("uid=2000(shell) gid=2000(shell)").fetchSemanticsNodes().isNotEmpty() }

        // With a connection, screen control can be switched on through the normal confirmation.
        rule.runOnUiThread { vm.go(Screen.HOME) }
        rule.onNodeWithText(str(R.string.setup_control_direct)).performScrollTo().performClick()
        waitFor("control plan") { vm.pendingPlan.value != null }
        rule.onNodeWithText("settings put secure accessibility_enabled '1'").assertIsDisplayed()
        rule.onNodeWithText(str(R.string.cancel)).performClick()
        assertTrue(phone.mutating.isEmpty())

        // Scan screen: run the scan from its button.
        tab(R.string.tab_apps)
        rule.onNodeWithText(str(R.string.step_scan)).performScrollTo().performClick()
        rule.onNodeWithText(str(R.string.scan_start)).performClick()
        waitFor("scan") { vm.scan.value != null && !vm.scanning.value }
        rule.onNodeWithText(str(R.string.scan_suspicious, 1)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(str(R.string.scan_admins, 1)).performScrollTo().assertIsDisplayed()
        assertTrue(phone.mutating.isEmpty())

        rule.runOnUiThread { vm.go(Screen.SPEED) }
        rule.onNodeWithText(str(R.string.speed_start)).performScrollTo().performClick()
        rule.onNodeWithText("pm trim-caches 999G").assertIsDisplayed()
        rule.onNodeWithText(str(R.string.cancel)).performClick()
        assertTrue(phone.mutating.isEmpty())

        // Settings: saving a key must never crash, even where the Keystore is unavailable (as in this test).
        rule.runOnUiThread { vm.go(Screen.SETTINGS) }
        rule.onNodeWithText(str(R.string.settings_api_key)).assertIsDisplayed()
        rule.onNodeWithText("sk-ant-…").performTextInput("sk-ant-test-key")
        rule.onAllNodesWithText(str(R.string.save))[0].performClick()
        rule.waitForIdle()
        rule.onNodeWithText(str(R.string.settings_cache_clear)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("$5").performScrollTo().performClick()
        assertEquals(5f, vm.budget.value)

        // Research screen: plan and cost estimate.
        rule.runOnUiThread { vm.go(Screen.RESEARCH) }
        rule.onNodeWithText(str(R.string.research_plan)).assertIsDisplayed()
        val plan = rule.onAllNodesWithText(str(R.string.research_plan_fmt, 9, 0, 7, 1))
        waitFor("plan") { plan.fetchSemanticsNodes().isNotEmpty() || error(rule.onAllNodes(hasText("", substring = true)).fetchSemanticsNodes().map { it.config.getOrNull(SemanticsProperties.Text) }.toString()) }
        plan[0].performScrollTo().assertIsDisplayed()
        rule.runOnUiThread {
            vm.research.value = MainViewModel.ResearchState(
                running = false, batchesTotal = 3, batchesDone = 2, packagesDone = 20, batchesFailed = 1,
                error = "boom", errorKind = com.phonecleaner.ai.ai.ClaudeException.Kind.NETWORK,
            )
        }
        rule.onNodeWithText(str(R.string.research_err_network, "boom")).performScrollTo().assertIsDisplayed()

        runBlocking { AppDb.get(app).dao().upsertAnalyses(sampleAnalyses) }
        waitFor("analyses") { vm.selected.value.size == 4 }

        // Review list: groups, search, details, untick all.
        rule.runOnUiThread { vm.go(Screen.LIST) }
        rule.onNodeWithText(str(R.string.list_selected_fmt, 4)).assertIsDisplayed()
        rule.onNode(hasText(str(R.string.group_malware)) and hasText("1") and hasStateDescription(str(R.string.shown))).assertIsDisplayed()
        rule.onNode(hasText(str(R.string.group_locked)) and hasText("10") and hasStateDescription(str(R.string.hidden))).performScrollTo()
        rule.onNodeWithText(str(R.string.list_search)).performTextInput("msa")
        rule.waitForIdle()
        assertEquals(0, rule.onAllNodesWithText("com.miui.analytics").fetchSemanticsNodes().size)
        rule.onNodeWithText(str(R.string.list_uncheck_all)).performClick()
        waitFor("unticked") { vm.selected.value.isEmpty() }
        rule.onNodeWithText(str(R.string.list_reset)).performClick()
        waitFor("suggested") { vm.selected.value.size == 4 }

        // Clean: confirmation lists the exact commands; cancelling runs nothing.
        phone.commands.clear()
        rule.onNodeWithText(str(R.string.clean_button_fmt, 4)).performClick()
        rule.onNodeWithText(str(R.string.confirm_title)).assertIsDisplayed()
        rule.onNodeWithText("pm uninstall -k --user 0 com.miui.msa.global").assertIsDisplayed()
        rule.onNodeWithText(str(R.string.cancel)).performClick()
        rule.waitForIdle()
        assertTrue(phone.commands.isEmpty())
        rule.onNodeWithText(str(R.string.clean_button_fmt, 4)).performClick()
        rule.onNodeWithText(str(R.string.confirm_yes)).performClick()
        waitFor("clean") { vm.work.value.visible && !vm.work.value.running }
        rule.onNodeWithText(str(R.string.work_progress_fmt, 4, 4, 4)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.ok)).performClick()
        assertFalse(phone.pkgs.getValue("com.miui.msa.global").installed)

        // Optimise screen.
        rule.runOnUiThread { vm.go(Screen.OPTIMIZE) }
        rule.onNodeWithText(str(R.string.opt_animations)).performClick()
        rule.onNodeWithText(str(R.string.optimize_review)).performClick()
        rule.onNodeWithText("settings put global window_animation_scale '0.5'").assertIsDisplayed()
        rule.onNodeWithText(str(R.string.confirm_yes)).performClick()
        waitFor("optimise") { vm.work.value.visible && !vm.work.value.running }
        rule.onNodeWithText(str(R.string.ok)).performClick()
        assertEquals("0.5", phone.settings["global window_animation_scale"])
        waitFor("active shown") { rule.onAllNodesWithText(str(R.string.optimize_active, 3)).fetchSemanticsNodes().isNotEmpty() }

        // Restore screen: confirmation first, then everything is undone.
        rule.runOnUiThread { vm.go(Screen.RESTORE) }
        rule.onNodeWithText(str(R.string.restore_all_fmt, 7)).performClick()
        rule.onNodeWithText("pm install-existing --user 0 com.miui.msa.global").assertIsDisplayed()
        rule.onNodeWithText(str(R.string.confirm_yes)).performClick()
        waitFor("restore") { vm.work.value.visible && !vm.work.value.running }
        rule.onNodeWithText(str(R.string.ok)).performClick()
        assertTrue(phone.pkgs.values.all { it.installed })
        assertEquals("1.0", phone.settings["global window_animation_scale"])
        waitFor("empty") { rule.onAllNodesWithText(str(R.string.restore_empty)).fetchSemanticsNodes().isNotEmpty() }

        // Log screen shows what was run.
        rule.runOnUiThread { vm.go(Screen.LOG) }
        waitFor("log") { vm.logs.value.isNotEmpty() && rule.onAllNodesWithText(str(R.string.log_empty)).fetchSemanticsNodes().isEmpty() }
        val ran = "$ pm uninstall -k --user 0 com.miui.msa.global"
        // Only the rows on the screen exist, and the newest are at the top.
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(ran))
        rule.onNodeWithText(ran).assertIsDisplayed()

        // Back goes the same way as one came, and ends on the start page.
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(Screen.RESTORE, vm.screen.value)
        repeat(20) { if (vm.screen.value != Screen.HOME) { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() } }
        rule.onNodeWithText(str(R.string.home_intro)).assertIsDisplayed()

        // Detail sheet: explanation, risk and sources.
        rule.runOnUiThread { vm.go(Screen.LIST) }
        rule.onNodeWithText("Does com.miui.msa.global things.").performClick()
        rule.onNodeWithText(str(R.string.detail_risk)).assertIsDisplayed()
        rule.onNodeWithText("Risk for com.miui.msa.global.").assertIsDisplayed()
        rule.onNodeWithText("https://example.com/com.miui.msa.global").assertIsDisplayed()
    }

    @Test fun english() {
        assertEquals("Start scan", str(R.string.scan_start))
        walkThrough()
    }

    @Test @Config(qualifiers = "sv-w411dp-h2000dp") fun swedish() {
        assertEquals("Starta skanning", str(R.string.scan_start))
        walkThrough()
    }
}
