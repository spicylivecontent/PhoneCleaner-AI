package com.phonecleaner.ai

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.phonecleaner.ai.MainViewModel.Group
import com.phonecleaner.ai.data.AnalysisEntity
import com.phonecleaner.ai.data.AppDb
import com.phonecleaner.ai.ops.Ops
import com.phonecleaner.ai.scan.LockReason
import com.phonecleaner.ai.shizuku.ShizukuManager
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Fills a simulated phone with a realistic mix of packages. Shared with the UI test. */
fun samplePhone(app: Application): FakePhone {
    val phone = FakePhone()
    val pm = shadowOf(app.packageManager)
    fun pkg(name: String, system: Boolean, installer: String? = null, flags: Int = ApplicationInfo.FLAG_HAS_CODE, known: Boolean = true) {
        phone.add(name, system, installer)
        if (!known) return
        pm.installPackage(PackageInfo().apply {
            packageName = name
            versionName = "1.0"
            applicationInfo = ApplicationInfo().apply {
                packageName = name
                this.name = name
                this.flags = flags or if (system) ApplicationInfo.FLAG_SYSTEM else 0
                uid = 10000 + phone.pkgs.size
            }
        })
    }
    pkg("com.android.systemui", true)
    pkg("com.google.android.gms", true)
    pkg("com.miui.home", true)
    pkg("com.vendor.launcher", true)
    pkg("com.vendor.keyboard", true)
    pkg("com.vendor.persistent", true, flags = ApplicationInfo.FLAG_HAS_CODE or ApplicationInfo.FLAG_PERSISTENT)
    pkg("com.vendor.rro", true, flags = 0)
    pkg("com.vendor.mystery", true, known = false)
    pkg("com.miui.msa.global", true)
    pkg("com.miui.analytics", true)
    pkg("com.miui.videoplayer", true)
    pkg("com.vendor.needed", true)
    pkg("com.vendor.browser", true)
    pkg("com.some.game", false, "com.android.vending")
    pkg("com.evil.cleaner", false, "com.miui.packageinstaller")
    pkg(BuildConfig.APPLICATION_ID, false)
    phone.roles["HOME"] = "com.vendor.launcher"
    phone.settings["secure default_input_method"] = "com.vendor.keyboard/.Ime"
    phone.settings["global window_animation_scale"] = "1.0"
    phone.settings["global transition_animation_scale"] = "1.0"
    phone.settings["global animator_duration_scale"] = "1.0"
    phone.settings["global private_dns_mode"] = "opportunistic"
    phone.overlayAllowed += listOf("com.evil.cleaner", "com.miui.msa.global")
    phone.appops["com.evil.cleaner SYSTEM_ALERT_WINDOW"] = "allow"
    phone.appops["com.miui.msa.global SYSTEM_ALERT_WINDOW"] = "allow"
    phone.dumps["device_policy"] = "  Enabled Device Admins (User 0):\n    admin=ComponentInfo{com.evil.cleaner/com.evil.cleaner.Admin}\n"
    phone.props["ro.mi.os.version.name"] = "OS2.0"
    phone.props["ro.product.marketname"] = "Redmi 15C"
    return phone
}

fun analysis(pkg: String, verdict: String, ad: Boolean = false, malware: Boolean = false) = AnalysisEntity(
    pkg = pkg, appName = pkg, whatItDoes = "Does $pkg things.", verdict = verdict, risk = "Risk for $pkg.",
    isAdOrTracker = ad, suspectedMalware = malware, sources = "https://example.com/$pkg", model = "m", analyzedAt = 1L,
)

val sampleAnalyses = listOf(
    analysis("com.miui.msa.global", "safe", ad = true),
    analysis("com.miui.analytics", "safe", ad = true),
    analysis("com.miui.videoplayer", "caution"),
    analysis("com.vendor.needed", "keep"),
    analysis("com.vendor.browser", "safe"),
    analysis("com.some.game", "safe"),
    analysis("com.evil.cleaner", "safe", malware = true),
)

fun await(what: String, timeoutMs: Long = 30_000, condition: () -> Boolean) {
    val end = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < end) {
        shadowOf(Looper.getMainLooper()).idle()
        if (condition()) return
        Thread.sleep(10)
    }
    throw AssertionError("timed out waiting for: $what")
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppFlowTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var phone: FakePhone
    private lateinit var vm: MainViewModel

    @Before fun setUp() {
        phone = samplePhone(app)
        ShizukuManager.setTestShell(phone)
        vm = MainViewModel(app)
    }

    @After fun tearDown() {
        com.phonecleaner.ai.control.AgentRunner.resetForTest()
        ShizukuManager.setTestShell(null)
        AppDb.closeForTest()
        app.deleteDatabase("phonecleaner.db")
        app.getSharedPreferences("settings", 0).edit().clear().commit()
        java.io.File(app.filesDir, "scan.json").delete()
    }

    private fun scan() {
        vm.startScan()
        await("scan") { vm.scan.value != null && !vm.scanning.value }
        assertNull(vm.scanError.value)
    }

    private fun research() {
        runBlocking { AppDb.get(app).dao().upsertAnalyses(sampleAnalyses) }
        await("analyses") { vm.analyses.value.size == sampleAnalyses.size && vm.rows.value.any { it.analysis != null } }
    }

    private fun finishWork() {
        await("work") { vm.work.value.visible && !vm.work.value.running }
    }

    @Test fun scanChangesNothingAndLocksWhatMustStay() {
        scan()
        assertTrue("scan ran only read-only commands: ${phone.mutating}", phone.mutating.isEmpty())
        val apps = vm.scan.value!!.apps.associateBy { it.pkg }
        assertEquals(phone.pkgs.size, apps.size)
        assertEquals(LockReason.CORE, apps.getValue("com.android.systemui").lockReason)
        assertEquals(LockReason.CORE, apps.getValue("com.miui.home").lockReason)
        assertEquals(LockReason.LAUNCHER, apps.getValue("com.vendor.launcher").lockReason)
        assertEquals(LockReason.KEYBOARD, apps.getValue("com.vendor.keyboard").lockReason)
        assertEquals(LockReason.PERSISTENT, apps.getValue("com.vendor.persistent").lockReason)
        assertEquals(LockReason.RESOURCE_OVERLAY, apps.getValue("com.vendor.rro").lockReason)
        assertEquals("unidentified packages fail closed", LockReason.UNKNOWN, apps.getValue("com.vendor.mystery").lockReason)
        assertEquals(LockReason.SELF, apps.getValue(BuildConfig.APPLICATION_ID).lockReason)
        assertNull(apps.getValue("com.miui.msa.global").lockReason)

        val evil = apps.getValue("com.evil.cleaner")
        assertTrue(evil.sideloaded && evil.overlay && evil.deviceAdmin && evil.suspicious)
        val game = apps.getValue("com.some.game")
        assertFalse(game.sideloaded || game.suspicious)
        assertTrue(vm.scan.value!!.osVersion.contains("HyperOS OS2.0"))
        assertEquals("1.0", vm.scan.value!!.settings["global window_animation_scale"])
        assertEquals(
            setOf("com.miui.msa.global", "com.miui.analytics", "com.miui.videoplayer", "com.vendor.needed", "com.vendor.browser", "com.some.game", "com.evil.cleaner"),
            vm.researchCandidates(vm.scan.value!!).map { it.pkg }.toSet(),
        )
    }

    @Test fun listGroupsAndPreTicksFollowTheRules() {
        scan()
        // Before research: nothing is pre-ticked, the heuristic hit is already in the malware group.
        assertTrue(vm.selected.value.isEmpty())
        research()
        val rows = vm.rows.value.associateBy { it.app.pkg }
        assertEquals(Group.MALWARE, rows.getValue("com.evil.cleaner").group)
        assertEquals(Group.ADS, rows.getValue("com.miui.msa.global").group)
        assertEquals(Group.SAFE, rows.getValue("com.vendor.browser").group)
        assertEquals(Group.UNSURE, rows.getValue("com.miui.videoplayer").group)
        assertEquals(Group.LOCKED, rows.getValue("com.vendor.needed").group)
        assertEquals(Group.LOCKED, rows.getValue("com.android.systemui").group)
        // safe is ticked, caution is not, the user's own store app is not, keep/locked cannot be.
        assertEquals(setOf("com.miui.msa.global", "com.miui.analytics", "com.vendor.browser", "com.evil.cleaner"), vm.selected.value)
        vm.toggle("com.vendor.needed", true)
        vm.toggle("com.android.systemui", true)
        vm.toggle("com.miui.videoplayer", true)
        await("toggle") { "com.miui.videoplayer" in vm.selected.value }
        assertFalse("com.vendor.needed" in vm.selected.value || "com.android.systemui" in vm.selected.value)
        vm.uncheckAll()
        await("uncheck") { vm.selected.value.isEmpty() }
        vm.resetSelection()
        await("reset") { vm.selected.value.size == 4 }
    }

    @Test fun nothingRunsBeforeConfirmationThenCleanAndRestoreEverything() {
        scan(); research()
        vm.toggle("com.some.game", true)
        await("tick") { "com.some.game" in vm.selected.value }
        phone.commands.clear()
        vm.planClean()
        val plan = vm.pendingPlan.value!!
        assertEquals(5, plan.size)
        assertTrue(plan.all { it.command == "pm uninstall -k --user 0 ${it.target}" })
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("nothing runs before the user confirms", phone.commands.isEmpty())
        vm.cancelPlan()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(phone.commands.isEmpty())

        // The user changes their default browser after the scan: it must now be refused.
        phone.roles["BROWSER"] = "com.vendor.browser"
        vm.planClean()
        vm.confirmPlan()
        finishWork()
        val work = vm.work.value
        assertNull(work.error)
        assertEquals(4, work.succeeded)
        assertEquals(listOf("com.vendor.browser"), work.failed)
        assertTrue(java.io.File(work.backupPath!!).readText().contains("com.miui.msa.global"))
        for (gone in listOf("com.miui.msa.global", "com.miui.analytics", "com.evil.cleaner", "com.some.game")) {
            assertFalse(gone, phone.pkgs.getValue(gone).installed)
        }
        assertTrue(phone.pkgs.getValue("com.vendor.browser").installed)
        // Only the selected packages were touched.
        val touched = phone.mutating.flatMap { c -> phone.pkgs.keys.filter { c.contains(it) } }.toSet()
        assertEquals(setOf("com.miui.msa.global", "com.miui.analytics", "com.evil.cleaner", "com.some.game"), touched)
        vm.dismissWork()
        await("list updated") { vm.rows.value.none { it.app.pkg == "com.miui.msa.global" } }
        await("changes") { vm.changes.value.count { !it.reverted } == 4 }
        await("log") { vm.logs.value.any { it.command.startsWith("pm uninstall") } }

        // Restore: nothing until confirmed, then everything is back.
        phone.commands.clear()
        vm.planRevert(vm.changes.value)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(phone.mutating.isEmpty())
        vm.confirmRevert()
        finishWork()
        assertEquals(4, vm.work.value.succeeded)
        assertTrue(phone.pkgs.values.all { it.installed && it.enabled })
        await("reverted") { vm.changes.value.all { it.reverted } }
        await("back in list") { vm.rows.value.any { it.app.pkg == "com.miui.msa.global" } }
    }

    @Test fun refusesToChangeAnythingAsRootOrWithoutShizuku() {
        scan(); research()
        phone.commands.clear()
        ShizukuManager.setTestShell(phone, uid = 0)
        vm.planClean(); vm.confirmPlan()
        await("refused") { vm.work.value.visible }
        assertEquals(MainViewModel.ERR_ROOT, vm.work.value.error)
        vm.dismissWork()
        ShizukuManager.setTestShell(null)
        vm.planOptimize(animations = true, dns = true, overlay = true, background = true)
        vm.confirmPlan()
        await("refused") { vm.work.value.visible }
        assertEquals(MainViewModel.ERR_SHIZUKU, vm.work.value.error)
        assertTrue(phone.commands.isEmpty())
    }

    @Test fun optimisationsApplyAndUndo() {
        scan(); research()
        phone.commands.clear()
        vm.setDnsHost("dns.adguard-dns.com")
        vm.planOptimize(animations = true, dns = true, overlay = true, background = true)
        val plan = vm.pendingPlan.value!!
        assertTrue(plan.any { it.command == "settings put global private_dns_mode 'hostname'" })
        assertTrue(plan.any { it.command == "appops set --user 0 com.evil.cleaner SYSTEM_ALERT_WINDOW deny" })
        assertTrue(plan.none { it.target == "com.android.systemui" || it.target == "com.vendor.needed" })
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(phone.commands.isEmpty())
        vm.confirmPlan()
        finishWork()
        assertTrue(vm.work.value.failed.toString(), vm.work.value.failed.isEmpty())
        assertEquals("0.5", phone.settings["global animator_duration_scale"])
        assertEquals("hostname", phone.settings["global private_dns_mode"])
        assertEquals("dns.adguard-dns.com", phone.settings["global private_dns_specifier"])
        assertEquals("deny", phone.appops["com.evil.cleaner SYSTEM_ALERT_WINDOW"])
        assertEquals("ignore", phone.appops["com.miui.analytics RUN_ANY_IN_BACKGROUND"])
        assertEquals("0.5", vm.scan.value!!.settings["global window_animation_scale"])
        vm.dismissWork()
        await("changes") { vm.changes.value.isNotEmpty() && vm.changes.value.none { it.reverted } }

        vm.planRevert(vm.changes.value)
        vm.confirmRevert()
        finishWork()
        assertTrue(vm.work.value.failed.toString(), vm.work.value.failed.isEmpty())
        assertEquals("1.0", phone.settings["global animator_duration_scale"])
        assertEquals("opportunistic", phone.settings["global private_dns_mode"])
        assertFalse(phone.settings.containsKey("global private_dns_specifier"))
        assertEquals("allow", phone.appops["com.evil.cleaner SYSTEM_ALERT_WINDOW"])
        assertFalse(phone.appops.containsKey("com.miui.analytics RUN_ANY_IN_BACKGROUND"))
    }

    @Test fun scanSurvivesRestartAndRejectsBadDnsHost() {
        scan()
        await("saved") { java.io.File(app.filesDir, "scan.json").length() > 0 }
        val second = MainViewModel(app)
        await("reloaded") { second.scan.value != null }
        assertEquals(vm.scan.value!!.apps.map { it.pkg to it.lockReason }, second.scan.value!!.apps.map { it.pkg to it.lockReason })
        vm.setDnsHost("evil.com; reboot")
        assertEquals("dns.adguard-dns.com", vm.dnsHost.value)
    }

    @Test fun autopilotDoesEverythingInsideTheRules() {
        val server = okhttp3.mockwebserver.MockWebServer()
        server.start()
        try {
            val verdicts = org.json.JSONArray()
            sampleAnalyses.forEach {
                verdicts.put(
                    org.json.JSONObject().put("package", it.pkg).put("appName", it.appName).put("whatItDoes", it.whatItDoes)
                        .put("verdict", it.verdict).put("risk", it.risk).put("isAdOrTracker", it.isAdOrTracker)
                        .put("suspectedMalware", it.suspectedMalware).put("sources", org.json.JSONArray())
                )
            }
            // The model also tries to get critical packages removed: the rules must ignore that.
            for (bad in listOf("com.android.systemui", "com.vendor.keyboard", "com.vendor.mystery")) {
                verdicts.put(
                    org.json.JSONObject().put("package", bad).put("appName", bad).put("whatItDoes", "x").put("verdict", "safe")
                        .put("risk", "").put("isAdOrTracker", true).put("suspectedMalware", true).put("sources", org.json.JSONArray())
                )
            }
            val body = org.json.JSONObject().put("stop_reason", "end_turn")
                .put("content", org.json.JSONArray().put(org.json.JSONObject().put("type", "text").put("text", verdicts.toString())))
                .put("usage", org.json.JSONObject().put("input_tokens", 10).put("output_tokens", 10))
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody(body.toString()))
            vm.apiBaseUrl = server.url("").toString().trimEnd('/')
            vm.apiKeyOverride = "sk-ant-test"

            vm.startAutopilot(optimize = true)
            await("the list", 60_000) { vm.auto.value.stage == MainViewModel.AutoStage.APPROVE && vm.pendingPlan.value != null || vm.auto.value.stage == MainViewModel.AutoStage.FAILED }
            assertEquals(vm.auto.value.error, MainViewModel.AutoStage.APPROVE, vm.auto.value.stage)
            assertTrue("nothing happens before the yes", phone.pkgs.values.all { it.installed && it.enabled } && phone.settings["global window_animation_scale"] == "1.0")
            assertEquals(setOf("com.miui.msa.global", "com.miui.analytics", "com.vendor.browser", "com.evil.cleaner"), vm.pendingPlan.value!!.filter { it.kind == Ops.UNINSTALL }.map { it.target }.toSet())
            val nm = app.getSystemService(android.app.NotificationManager::class.java)
            assertTrue("the user is called back", nm.activeNotifications.any { it.id == 46 })
            vm.confirmPlan()
            await("autopilot", 60_000) { vm.auto.value.stage == MainViewModel.AutoStage.DONE || vm.auto.value.stage == MainViewModel.AutoStage.FAILED }
            assertTrue(nm.activeNotifications.none { it.id == 46 })
            assertEquals(vm.auto.value.error, MainViewModel.AutoStage.DONE, vm.auto.value.stage)
            assertEquals(1, server.requestCount)

            // Removed: exactly what the list would have pre-ticked.
            val gone = phone.pkgs.values.filter { !it.installed }.map { it.name }.toSet()
            assertEquals(setOf("com.miui.msa.global", "com.miui.analytics", "com.vendor.browser", "com.evil.cleaner"), gone)
            assertTrue("caution, keep, own apps and locked packages stay", phone.pkgs.getValue("com.some.game").installed)
            assertTrue(phone.pkgs.values.filter { it.name.startsWith("com.android") || it.name.startsWith("com.vendor.k") }.all { it.installed && it.enabled })
            assertEquals("0.5", phone.settings["global window_animation_scale"])
            assertEquals("hostname", phone.settings["global private_dns_mode"])
            assertTrue(vm.work.value.failed.toString(), vm.work.value.failed.isEmpty())
            assertTrue(java.io.File(vm.work.value.backupPath!!).exists())

            // And all of it can be undone.
            vm.dismissWork()
            await("changes") { vm.changes.value.count { !it.reverted } == 9 }
            vm.planRevert(vm.changes.value)
            vm.confirmRevert()
            finishWork()
            assertTrue(phone.pkgs.values.all { it.installed && it.enabled })
            assertEquals("1.0", phone.settings["global window_animation_scale"])
            assertEquals("opportunistic", phone.settings["global private_dns_mode"])
        } finally {
            server.shutdown()
        }
    }

    /** Gets the autopilot as far as its list. The research is already done, so Claude is not asked. */
    private fun autopilotList() {
        scan(); research()
        vm.apiKeyOverride = "sk-ant-test"
        vm.startAutopilot(optimize = true)
        await("the list", 60_000) { vm.auto.value.stage == MainViewModel.AutoStage.APPROVE && vm.pendingPlan.value != null }
    }

    @Test fun whatIsUntickedInTheAutopilotStays() {
        autopilotList()
        val plan = vm.pendingPlan.value!!
        plan.filter { it.target == "com.vendor.browser" || it.target == "global private_dns_mode" || it.target == "global private_dns_specifier" }.forEach { vm.keepInPlan(it, false) }
        vm.confirmPlan()
        await("autopilot", 60_000) { !vm.auto.value.running }
        assertEquals(MainViewModel.AutoStage.DONE, vm.auto.value.stage)
        assertEquals(plan.size - 3, vm.auto.value.planned)
        assertTrue(phone.pkgs.getValue("com.vendor.browser").installed)
        assertFalse(phone.pkgs.getValue("com.evil.cleaner").installed)
        assertEquals("opportunistic", phone.settings["global private_dns_mode"])
    }

    @Test fun aNoToTheAutopilotsListStopsEverything() {
        autopilotList()
        vm.cancelPlan()
        await("stopped") { !vm.auto.value.running }
        assertEquals(MainViewModel.AutoStage.IDLE, vm.auto.value.stage)
        autopilotList2()
        vm.cancelAutopilot()
        await("cancelled") { !vm.auto.value.running }
        assertNull("the list is gone too", vm.pendingPlan.value)
        assertTrue(phone.pkgs.values.all { it.installed && it.enabled })
        assertEquals("1.0", phone.settings["global window_animation_scale"])
        // Everything unticked is a yes to nothing.
        autopilotList2()
        vm.pendingPlan.value!!.forEach { vm.keepInPlan(it, false) }
        vm.confirmPlan()
        await("done") { vm.auto.value.stage == MainViewModel.AutoStage.DONE }
        assertEquals(0, vm.auto.value.planned)
        assertTrue(phone.pkgs.values.all { it.installed && it.enabled })
    }

    private fun autopilotList2() {
        vm.startAutopilot(optimize = true)
        await("the list again", 60_000) { vm.auto.value.stage == MainViewModel.AutoStage.APPROVE && vm.pendingPlan.value != null }
    }

    @Test fun autopilotRefusesWithoutConnectionOrKey() {
        vm.startAutopilot(optimize = true)
        assertEquals(MainViewModel.KEY_UNREADABLE, vm.auto.value.error)
        ShizukuManager.setTestShell(null)
        vm.apiKeyOverride = "k"
        vm.startAutopilot(optimize = true)
        assertEquals(MainViewModel.ERR_SHIZUKU, vm.auto.value.error)
        assertTrue(phone.commands.isEmpty())
    }

    @Test fun claudeOperatesThePhoneAfterCleaningAndItsSettingsCanBeUndone() {
        val server = okhttp3.mockwebserver.MockWebServer().apply { start() }
        val screens = FakeScreens().apply { pkg = "com.android.settings" }
        com.phonecleaner.ai.control.AgentRunner.testControl = screens
        try {
            scan(); research()
            phone.settings["secure personalized_ad_enabled"] = "1"
            phone.settings["system last_seen_time"] = "1"
            // Tapping the row changes a real setting behind the scenes.
            screens.onTap = { phone.settings["secure personalized_ad_enabled"] = "0"; phone.settings["system last_seen_time"] = "2" }
            for (b in listOf(
                Turns.call("open_settings", "page" to "privacy"), Turns.call("tap", "element" to 1),
                Turns.call("change_setting", "namespace" to "global", "key" to "wifi_scan_always_enabled", "value" to "0"), Turns.done("Klart"),
            )) server.enqueue(okhttp3.mockwebserver.MockResponse().setBody(b))
            vm.apiBaseUrl = server.url("").toString().trimEnd('/')
            vm.apiKeyOverride = "sk-ant-test"
            vm.startAutopilot(optimize = false, control = true)
            await("the list", 60_000) { vm.auto.value.stage == MainViewModel.AutoStage.APPROVE && vm.pendingPlan.value != null }
            vm.confirmPlan()
            await("autopilot", 60_000) { !vm.auto.value.running }
            assertEquals(vm.auto.value.error, MainViewModel.AutoStage.DONE, vm.auto.value.stage)
            assertTrue(vm.agent.value.toString(), vm.agent.value.finished && vm.agent.value.success)
            assertEquals("0", phone.settings["global wifi_scan_always_enabled"])
            await("changes") { vm.changes.value.any { it.target == "secure personalized_ad_enabled" } }
            assertTrue(vm.changes.value.none { it.target.contains("last_seen") })
            assertEquals(1, vm.changes.value.count { it.target == "global wifi_scan_always_enabled" })
            await("log") { vm.logs.value.any { it.result.contains("Få rekommendationer") } }

            vm.dismissWork()
            vm.planRevert(vm.changes.value.filter { !it.reverted })
            vm.confirmRevert()
            finishWork()
            assertTrue(vm.work.value.failed.toString(), vm.work.value.failed.isEmpty())
            assertEquals("1", phone.settings["secure personalized_ad_enabled"])
            assertFalse(phone.settings.containsKey("global wifi_scan_always_enabled"))
            assertTrue(phone.pkgs.values.all { it.installed && it.enabled })
        } finally {
            com.phonecleaner.ai.control.AgentRunner.testControl = null
            com.phonecleaner.ai.control.AgentRunner.stop()
            com.phonecleaner.ai.control.AgentRunner.dismiss()
            server.shutdown()
        }
    }

    @Test fun controlRefusesWhenSwitchedOff() {
        vm.apiKeyOverride = "k"
        vm.startTask("t", "gör något")
        await("refused") { vm.controlError.value != null }
        assertEquals(MainViewModel.ERR_CONTROL, vm.controlError.value)
    }

    /** Runs the user's list against a fake screen and a fake API that gives [turns]. */
    private fun withList(turns: List<String>, block: (FakeScreens, okhttp3.mockwebserver.MockWebServer) -> Unit) {
        val server = okhttp3.mockwebserver.MockWebServer().apply { start() }
        val screens = FakeScreens()
        com.phonecleaner.ai.control.AgentRunner.testControl = screens
        turns.forEach { server.enqueue(okhttp3.mockwebserver.MockResponse().setBody(it)) }
        vm.apiBaseUrl = server.url("").toString().trimEnd('/')
        vm.apiKeyOverride = "sk-ant-test"
        try {
            block(screens, server)
        } finally {
            vm.stopAgent()
            await("idle") { !vm.agent.value.running && !vm.list.value.running }
            com.phonecleaner.ai.control.AgentRunner.testControl = null
            com.phonecleaner.ai.control.AgentRunner.dismiss()
            server.shutdown()
        }
    }

    @Test fun ownListIsSavedAndEditable() {
        vm.addTodo("- Stäng av ljud i spel\n\n2. Mörkt läge\n• Kortare skärmtid")
        assertEquals(listOf("Stäng av ljud i spel", "Mörkt läge", "Kortare skärmtid"), vm.todo.value.map { it.text })
        vm.moveTodoUp(vm.todo.value[2].id)
        vm.selectTodo(vm.todo.value[0].id, false)
        vm.removeTodo(vm.todo.value[2].id)
        val saved = MainViewModel(app).todo.value
        assertEquals(listOf("Stäng av ljud i spel" to false, "Kortare skärmtid" to true), saved.map { it.text to it.selected })
    }

    @Test fun ownListIsDoneOneAtATimeAndTheRestStays() = withList(
        listOf(
            Turns.call("open_settings", "page" to "sound"), Turns.done("Ljudet av"),
            Turns.call("done", "success" to false, "summary" to "", "remaining" to "Finns inte"),
            Turns.done("Klart"),
        )
    ) { screens, server ->
        vm.addTodo("Ljud\nHoppa över mig\nOmöjligt\nSista")
        vm.selectTodo(vm.todo.value[1].id, false)
        vm.startList()
        await("list", 60_000) { !vm.list.value.running }
        assertEquals(listOf("DONE", "NEW", "PARTLY", "DONE"), vm.todo.value.map { it.status.name })
        assertEquals("finished items are unticked, unfinished ones stay", listOf(false, false, true, false), vm.todo.value.map { it.selected })
        assertEquals("Ljudet av", vm.todo.value[0].note)
        assertEquals("Finns inte", vm.todo.value[2].note)
        assertTrue("settings sound" in screens.done)
        // Each item is its own conversation and only contains that item.
        val prompts = List(server.requestCount) { org.json.JSONObject(server.takeRequest().body.readUtf8()).getJSONArray("messages").getJSONObject(0).getString("content") }
        assertTrue(prompts[0].contains("Ljud") && !prompts[0].contains("Sista"))
        assertTrue(prompts.none { it.contains("Hoppa över mig") })
        assertTrue(vm.list.value.spentUsd > 0)
    }

    @Test fun ownListStopsAtTheSharedCostLimitAndOnErrors() {
        val expensive = org.json.JSONObject(Turns.done("dyrt")).put("usage", org.json.JSONObject().put("input_tokens", 499_000)).toString()
        withList(listOf(expensive, Turns.done("får inte köras"))) { _, server ->
            vm.setBudget(2f)
            vm.addTodo("Ett\nTvå")
            vm.startList()
            await("list", 60_000) { !vm.list.value.running }
            assertEquals("the limit covers the whole list", 1, server.requestCount)
            assertTrue(vm.list.value.budgetHit)
            assertEquals(listOf("DONE", "NEW"), vm.todo.value.map { it.status.name })
            assertTrue(vm.todo.value[1].selected)
        }
        withList(emptyList()) { _, server ->
            server.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(400).setBody("""{"error":{"message":"Your credit balance is too low"}}"""))
            vm.addTodo("Tre")
            vm.startList()
            await("list", 60_000) { !vm.list.value.running }
            assertEquals(1, server.requestCount)
            assertTrue(vm.todo.value[1].note.contains("credit balance is too low"))
            assertEquals(listOf("DONE", "FAILED", "NEW"), vm.todo.value.map { it.status.name })
        }
    }

    @Test fun stopEndsTheWholeList() = withList(listOf(Turns.call("wait", "seconds" to 20), Turns.done("får inte köras"))) { _, server ->
        vm.addTodo("Ett\nTvå")
        vm.startList()
        await("first request") { server.requestCount == 1 }
        vm.stopAgent()
        await("stopped") { !vm.list.value.running && !vm.agent.value.running }
        assertEquals(1, server.requestCount)
        assertEquals(listOf("PARTLY", "NEW"), vm.todo.value.map { it.status.name })
        assertTrue(vm.todo.value.all { it.selected })
    }

    @Test fun fasterPhoneMeasuresChangesAndUndoes() {
        val f = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
        fun used(days: Int) = f.format(java.util.Date(System.currentTimeMillis() - days * 86_400_000L))
        phone.dumps["usagestats"] = listOf("com.some.game" to 60, "com.miui.msa.global" to 1, "com.miui.videoplayer" to 2, "com.vendor.browser" to 90)
            .joinToString("\n") { "  package=${it.first} totalTimeUsed=\"1\" lastTimeUsed=\"${used(it.second)}\"" }
        scan()
        vm.loadSpeed()
        await("info") { vm.speed.value != null }
        assertEquals("processes of one app are added up", 1500L * 1024, vm.speed.value!!.memory.single().second)
        phone.commands.clear()
        vm.planSpeed(measure = false)
        val plan = vm.pendingPlan.value!!
        assertEquals(listOf("pm trim-caches 999G", "am set-standby-bucket --user 0 com.some.game restricted"), plan.map { it.command })
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(phone.mutating.isEmpty())
        vm.confirmPlan()
        finishWork()
        assertTrue(vm.work.value.toString(), vm.work.value.failed.isEmpty() && vm.work.value.freedBytes != null)
        assertEquals(45, phone.buckets["com.some.game"])
        assertTrue("only what was planned was touched", phone.mutating.all { it in plan.map { p -> p.command } })
        await("change") { vm.changes.value.size == 1 }
        vm.dismissWork()
        vm.planRevert(vm.changes.value)
        vm.confirmRevert()
        finishWork()
        assertEquals("back to the level it had", 10, phone.buckets["com.some.game"])
    }

    @Test fun aHarmfulAppCannotTalkItselfIntoBeingProtected() {
        scan()
        runBlocking { AppDb.get(app).dao().upsertAnalyses(listOf(analysis("com.evil.cleaner", "keep"))) }
        await("analysis") { vm.rows.value.any { it.analysis != null } }
        val row = vm.rows.value.single { it.app.pkg == "com.evil.cleaner" }
        assertEquals(Group.MALWARE, row.group)
        assertTrue("the user can still remove it", row.selectable)
        assertFalse(row.defaultChecked)
    }
}
