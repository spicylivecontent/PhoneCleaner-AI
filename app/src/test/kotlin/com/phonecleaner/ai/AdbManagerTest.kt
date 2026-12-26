package com.phonecleaner.ai

import com.phonecleaner.ai.adb.AdbManager
import com.phonecleaner.ai.adb.AdbState
import kotlinx.coroutines.runBlocking
import android.app.Application
import android.app.job.JobScheduler
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.phonecleaner.ai.adb.RestJob
import org.junit.After
import org.junit.Assert.assertNull
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

/**
 * A tiny ADB daemon speaking the real wire protocol (without TLS). It runs each
 * "exec:" request in a real shell, so the command wrapper is tested for real.
 */
class FakeAdbd : AutoCloseable {
    private val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = server.localPort
    val requests = ArrayList<String>()
    @Volatile private var client: Socket? = null

    init {
        thread(isDaemon = true) {
            runCatching {
                while (true) {
                    val s = server.accept()
                    client = s
                    thread(isDaemon = true) { runCatching { serve(s) } }
                }
            }
        }
    }

    private fun send(out: OutputStream, cmd: Int, arg0: Int, arg1: Int, data: ByteArray = ByteArray(0)) {
        val b = ByteBuffer.allocate(24 + data.size).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(cmd).putInt(arg0).putInt(arg1).putInt(data.size)
        b.putInt(data.sumOf { it.toInt() and 0xff }).putInt(cmd.inv()).put(data)
        synchronized(out) { out.write(b.array()); out.flush() }
    }

    private fun serve(s: Socket) {
        val input = DataInputStream(s.getInputStream())
        val out = s.getOutputStream()
        var nextId = 100
        while (true) {
            val head = ByteArray(24)
            input.readFully(head)
            val h = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
            val cmd = h.int; val arg0 = h.int; h.int; val len = h.int
            val data = ByteArray(len).also { input.readFully(it) }
            when (cmd) {
                CNXN -> send(out, CNXN, 0x01000001, 256 * 1024, "device::ro.product.name=fake;features=shell_v2,cmd".toByteArray())
                OPEN -> {
                    val service = String(data).trimEnd('\u0000')
                    synchronized(requests) { requests += service }
                    val remote = nextId++
                    send(out, OKAY, remote, arg0)
                    thread(isDaemon = true) {
                        val output = if (service.startsWith("exec:")) {
                            val p = ProcessBuilder("sh", "-c", service.removePrefix("exec:")).redirectErrorStream(true).start()
                            p.inputStream.readBytes().also { p.waitFor() }
                        } else ByteArray(0)
                        // Split into several packets like a real device does.
                        output.asList().chunked(4096).forEach { send(out, WRTE, remote, arg0, it.toByteArray()) }
                        send(out, CLSE, remote, arg0)
                    }
                }
                else -> {}
            }
        }
    }

    fun dropConnection() = runCatching { client?.close() }

    override fun close() {
        runCatching { client?.close() }
        runCatching { server.close() }
    }

    companion object {
        const val CNXN = 0x4e584e43
        const val OPEN = 0x4e45504f
        const val OKAY = 0x59414b4f
        const val WRTE = 0x45545257
        const val CLSE = 0x45534c43
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AdbManagerTest {
    private lateinit var adbd: FakeAdbd

    @Before fun start() { adbd = FakeAdbd() }
    @After fun stop() {
        AdbManager.EXEC_TIMEOUT_MS = 180_000
        AdbManager.resetForTest()
        adbd.close()
    }

    @Test(timeout = 120_000) fun connectsRunsCommandsAndReportsExitCodes() = runBlocking {
        assertTrue(AdbManager.detail.value.orEmpty(), AdbManager.connect(adbd.port))
        assertEquals(AdbState.READY, AdbManager.state.value)
        assertTrue("uid was read from the id command", AdbManager.uid >= 0)

        val hello = AdbManager.exec("echo hello; echo err 1>&2")
        assertEquals(0, hello.exitCode)
        assertEquals("hello\nerr", hello.output)

        // An "exit" inside the command must not hide the exit code.
        val failing = AdbManager.exec("echo before; exit 3; echo never")
        assertEquals(3, failing.exitCode)
        assertEquals("before", failing.output)

        // Quotes, dollar signs and the scripts the app really sends survive the trip.
        val quoted = AdbManager.exec("V='it'\\''s \$HOME'; printf '%s' \"\$V\"")
        assertEquals("it's \$HOME", quoted.output)
        val script = AdbManager.exec("ls /nonexistent-dir/*.apk >/dev/null 2>&1 || exit 3; echo unreachable")
        assertEquals(3, script.exitCode)

        // Large output arrives complete and in order.
        val big = AdbManager.exec("i=0; while [ \$i -lt 20000 ]; do echo line-\$i; i=\$((i+1)); done")
        val lines = big.output.lines()
        assertEquals(20000, lines.size)
        assertEquals("line-0", lines.first())
        assertEquals("line-19999", lines.last())
        assertTrue(adbd.requests.all { it.startsWith("exec:(") })
    }

    @Test(timeout = 120_000) fun reportsLostConnectionInsteadOfHanging() = runBlocking {
        AdbManager.EXEC_TIMEOUT_MS = 5_000
        assertTrue(AdbManager.connect(adbd.port))
        adbd.dropConnection()
        val failed = runCatching { AdbManager.exec("echo hi") }
        assertTrue(failed.isFailure)
        assertFalse(AdbManager.isReady)
        // Nothing is listening on this port: a clear error state, no crash. Port 1 is never handed
        // out, while the port just closed can be taken by a test running in another process.
        assertFalse(AdbManager.connect(1))
        assertEquals(AdbState.ERROR, AdbManager.state.value)
    }

    private val app: Application = ApplicationProvider.getApplicationContext()
    private fun wifi() = Settings.Global.getInt(app.contentResolver, "adb_wifi_enabled", 0)
    private fun allowed(on: Boolean) = shadowOf(app).run { if (on) grantPermissions(android.Manifest.permission.WRITE_SECURE_SETTINGS) else denyPermissions(android.Manifest.permission.WRITE_SECURE_SETTINGS) }

    @Test(timeout = 120_000) fun wirelessDebuggingIsSwitchedOffAfterUse() = runBlocking {
        Settings.Global.putInt(app.contentResolver, Settings.Global.ADB_ENABLED, 1)
        Settings.Global.putInt(app.contentResolver, "adb_wifi_enabled", 1)
        allowed(true)
        assertFalse("not ours to switch off", AdbManager.rest())
        assertEquals(1, wifi())
        assertTrue(AdbManager.connect(adbd.port))
        assertFalse(AdbManager.resting)
        allowed(false)
        assertFalse("it could not be switched on again, so it is left", AdbManager.rest())
        assertTrue(wifi() == 1 && AdbManager.isReady)
        allowed(true)
        com.phonecleaner.ai.adb.RestJob.rest(app)
        assertEquals(0, wifi())
        assertEquals("USB debugging was the user's own", 1, Settings.Global.getInt(app.contentResolver, Settings.Global.ADB_ENABLED, 0))
        assertTrue(AdbManager.resting && !AdbManager.isReady)
        assertEquals(AdbState.IDLE, AdbManager.state.value)
        assertTrue(runCatching { AdbManager.exec("echo hi") }.isFailure)
        assertEquals("once", false, AdbManager.rest())
        assertTrue("back again", AdbManager.connect(adbd.port) && !AdbManager.resting)
    }

    @Test fun itHappensAFewMinutesAfterTheAppIsLeft() {
        val jobs = app.getSystemService(JobScheduler::class.java)
        val screen = Robolectric.buildActivity(android.app.Activity::class.java).create().start()
        assertTrue(App.instance.visible)
        assertNull(jobs.getPendingJob(RestJob.JOB_ID))
        screen.stop()
        val job = jobs.getPendingJob(RestJob.JOB_ID)!!
        assertEquals(120_000, job.minLatencyMillis)
        screen.restart().start()
        assertNull("not while the app is showing", jobs.getPendingJob(RestJob.JOB_ID))
        screen.stop().destroy()
    }
}
