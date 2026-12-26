package com.phonecleaner.ai.adb

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import com.phonecleaner.ai.control.PairingDialog
import com.phonecleaner.ai.shizuku.Shell
import com.phonecleaner.ai.shizuku.ShellResult
import com.phonecleaner.ai.shizuku.ShellService
import com.phonecleaner.ai.shizuku.ShellUnavailableException
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbPairingRequiredException
import io.github.muntashirakon.adb.android.AdbMdns
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.PrivateKey
import java.security.cert.Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

enum class AdbState { IDLE, SEARCHING, NOT_FOUND, NEEDS_PAIRING, CONNECTING, PAIRING, READY, ERROR }

/**
 * The app's own connection to the phone: it talks to the phone's ADB service
 * over Wireless debugging (the same way a computer would), so commands run as
 * the "shell" user without root and without any helper app.
 */
object AdbManager : Shell {
    private val _state = MutableStateFlow(AdbState.IDLE)
    val state: StateFlow<AdbState> = _state

    /** Technical detail of the last problem, shown in the app to make support possible. */
    private val _detail = MutableStateFlow<String?>(null)
    val detail: StateFlow<String?> = _detail

    @Volatile var uid: Int = -1
        private set

    private lateinit var app: Context
    @Volatile private var connection: Connection? = null
    private val connectLock = Mutex()
    private val execLock = Mutex()

    private class Connection(private val keys: AdbKeys) : AbsAdbConnectionManager() {
        init {
            setApi(Build.VERSION.SDK_INT)
            setHostAddress(LOCALHOST)
            setTimeout(15, TimeUnit.SECONDS)
        }

        override fun getPrivateKey(): PrivateKey = keys.privateKey
        override fun getCertificate(): Certificate = keys.certificate
        override fun getDeviceName(): String = "PhoneCleaner AI"
    }

    fun init(context: Context) {
        app = context.applicationContext
    }

    /** True while the user is connecting: the code box in Settings may then be read and used. */
    private val _autoPair = MutableStateFlow(false)
    val autoPairing: StateFlow<Boolean> = _autoPair
    private var autoPairJob: kotlinx.coroutines.Job? = null
    var autoPair: Boolean
        get() = _autoPair.value
        set(on) {
            autoPairJob?.cancel()
            _autoPair.value = on
            // Never keeps looking longer than a connection attempt can reasonably take.
            if (on) autoPairJob = scope.launch {
                kotlinx.coroutines.delay(15 * 60_000L)
                _autoPair.value = false
            }
        }

    val inProgress get() = _state.value in setOf(AdbState.PAIRING, AdbState.CONNECTING, AdbState.SEARCHING)
    private var lastCode: String? = null
    private var seenPort: Pair<Int, Long>? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Called with what the phone's own Settings app shows while [autoPair] is on. */
    fun onPairingInfo(found: PairingDialog.Found) {
        val port = found.port ?: return
        if (isReady) {
            autoPair = false
            return
        }
        if (found.code == null) {
            // The Wireless debugging page itself: this is the port to connect to.
            seenPort = port to System.currentTimeMillis()
            return
        }
        if (_state.value == AdbState.PAIRING || _state.value == AdbState.CONNECTING || found.code + port == lastCode) return
        lastCode = found.code + port
        scope.launch { if (pair(port, found.code)) autoPair = false }
    }

    fun canSwitchOnWireless() =
        app.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /**
     * Turns wireless debugging on again (it is off after every restart). Possible
     * once the app has been connected before and was given the right to do it.
     */
    private fun switchOnWireless(): Boolean = canSwitchOnWireless() && runCatching {
        if (Settings.Global.getInt(app.contentResolver, Settings.Global.ADB_ENABLED, 0) == 0) notes.edit().putBoolean(USB, true).apply()
        // Noted before it is on, so that it is switched off again even if connecting fails.
        notes.edit().putBoolean(USED, true).apply()
        Settings.Global.putInt(app.contentResolver, Settings.Global.ADB_ENABLED, 1)
        Settings.Global.putInt(app.contentResolver, WIFI, 1)
    }.getOrDefault(false)

    // What the app has done with the phone's debugging, kept even if the app is killed.
    private val notes get() = app.getSharedPreferences("adb", Context.MODE_PRIVATE)

    /** True when the app itself has switched wireless debugging off after use, and may switch it on again when it is opened. */
    val resting get() = notes.getBoolean(RESTING, false)

    /**
     * Switches wireless debugging off again, so that the door is not left open when the app is not in use.
     * Only what this app has used, and only when it can switch it on again by itself. False when nothing was done.
     */
    suspend fun rest(): Boolean = connectLock.withLock {
        withContext(Dispatchers.IO) {
            if (!notes.getBoolean(USED, false) || !canSwitchOnWireless()) return@withContext false
            val off = runCatching {
                Settings.Global.putInt(app.contentResolver, WIFI, 0)
                // USB debugging is only put back if it was off before.
                if (notes.getBoolean(USB, false)) Settings.Global.putInt(app.contentResolver, Settings.Global.ADB_ENABLED, 0)
            }.isSuccess
            if (off) {
                connection?.let { abandon(it) }
                uid = -1
                seenPort = null
                _detail.value = null
                _state.value = AdbState.IDLE
                notes.edit().putBoolean(USED, false).putBoolean(USB, false).putBoolean(RESTING, true).apply()
            }
            off
        }
    }

    val isReady get() = _state.value == AdbState.READY

    @androidx.annotation.VisibleForTesting
    fun resetForTest() {
        connection?.let { abandon(it) }
        uid = -1
        _detail.value = null
        _state.value = AdbState.IDLE
    }

    private fun connection(): Connection = connection ?: synchronized(this) {
        connection ?: Connection(AdbKeys.loadOrCreate(File(app.filesDir, "adb"))).also { connection = it }
    }

    private fun describe(t: Throwable) = "${t.javaClass.simpleName}: ${t.message ?: ""}".take(300)

    /**
     * Finds the port of one of this phone's own ADB services through local
     * network discovery. Wireless debugging announces "adb-tls-connect" while
     * it is on and "adb-tls-pairing" while the pairing code is on screen.
     */
    suspend fun discover(serviceType: String, timeoutMs: Long): Int? = withContext(Dispatchers.IO) {
        val found = CompletableDeferred<Int>()
        val mdns = try {
            AdbMdns(app, serviceType) { host, port -> if (host != null && port > 0) found.complete(port) }
                .also { it.start() }
        } catch (t: Throwable) {
            _detail.value = describe(t)
            return@withContext null
        }
        try {
            withTimeoutOrNull(timeoutMs) { found.await() }
        } finally {
            runCatching { mdns.stop() }
        }
    }

    private suspend fun findPort(switchOn: Boolean): Int? {
        // The app switched it off itself, so there is nothing to look for yet.
        if (switchOn && resting && switchOnWireless()) return discover(AdbMdns.SERVICE_TYPE_TLS_CONNECT, 15_000)
        discover(AdbMdns.SERVICE_TYPE_TLS_CONNECT, if (switchOn && canSwitchOnWireless()) 3_000 else 8_000)?.let { return it }
        // Discovery is unreliable on some phones: fall back to the port just seen in Settings.
        seenPort?.let { (port, at) -> if (System.currentTimeMillis() - at < 300_000) return port }
        if (switchOn && switchOnWireless()) return discover(AdbMdns.SERVICE_TYPE_TLS_CONNECT, 15_000)
        return null
    }

    /** Connects to the phone's ADB service. [manualPort] skips discovery; [switchOn] may turn wireless debugging on. */
    suspend fun connect(manualPort: Int? = null, switchOn: Boolean = false): Boolean = connectLock.withLock {
        withContext(Dispatchers.IO) {
            try {
                _detail.value = null
                _state.value = AdbState.SEARCHING
                val port = manualPort ?: findPort(switchOn)
                if (port == null) {
                    _state.value = AdbState.NOT_FOUND
                    return@withContext false
                }
                _state.value = AdbState.CONNECTING
                // Always a fresh object: an old one may still be busy closing.
                connection?.let { abandon(it) }
                val c = connection()
                if (!guarded(c, 30_000) { c.connect(LOCALHOST, port) }) {
                    _state.value = AdbState.NEEDS_PAIRING
                    return@withContext false
                }
                val id = guarded(c, 20_000) { run(c, "id") }
                uid = Regex("uid=(\\d+)").find(id.output)?.groupValues?.get(1)?.toIntOrNull() ?: -1
                if (uid < 0) {
                    _detail.value = "id: ${id.output.take(200)}"
                    _state.value = AdbState.ERROR
                    return@withContext false
                }
                notes.edit().putBoolean(USED, true).putBoolean(RESTING, false).apply()
                _state.value = AdbState.READY
                true
            } catch (e: AdbPairingRequiredException) {
                _state.value = AdbState.NEEDS_PAIRING
                false
            } catch (e: SSLException) {
                // The phone rejects a key it has not been paired with during the TLS handshake.
                _detail.value = describe(e)
                _state.value = AdbState.NEEDS_PAIRING
                false
            } catch (t: Throwable) {
                _detail.value = describe(t)
                _state.value = AdbState.ERROR
                false
            }
        }
    }

    /** Pairs with the code shown under "Pair device with pairing code", then connects. */
    suspend fun pair(port: Int, code: String): Boolean {
        val paired = connectLock.withLock {
            withContext(Dispatchers.IO) {
                try {
                    _detail.value = null
                    _state.value = AdbState.PAIRING
                    val c = connection()
                    val ok = guarded(c, 30_000) { c.pair(LOCALHOST, port, code) }
                    if (!ok) {
                        _detail.value = "pairing was refused"
                        _state.value = AdbState.NEEDS_PAIRING
                    }
                    ok
                } catch (t: Throwable) {
                    _detail.value = describe(t)
                    _state.value = AdbState.NEEDS_PAIRING
                    false
                }
            }
        }
        return paired && connect()
    }

    private fun run(c: Connection, command: String): ShellResult {
        // "exec:" runs the command without a terminal, so the output is byte-exact.
        // The subshell keeps an "exit" inside the command from swallowing the status line.
        val service = "exec:($command) 2>&1; printf '\\n${ShellService.EXIT_MARKER}%s\\n' \$?"
        val out = Output()
        val stream = c.openStream(service)
        try {
            // The library's blocking read can wait forever when the phone's "closed"
            // signal arrives while data is still queued. So only read what is already
            // there, and stop when our own end marker has arrived.
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val waiting = try {
                    stream.available()
                } catch (e: IOException) {
                    break // closed and fully read
                }
                if (waiting > 0) {
                    val n = stream.read(buffer, 0, buffer.size)
                    if (n > 0) out.write(buffer, 0, n)
                    continue
                }
                if (endsWithMarker(out)) break
                if (Thread.interrupted()) throw IOException("interrupted")
                Thread.sleep(4)
            }
        } finally {
            runCatching { stream.close() }
        }
        val text = out.toString(Charsets.UTF_8.name())
        val idx = text.lastIndexOf(ShellService.EXIT_MARKER)
        if (idx < 0) return ShellResult(-1, text.trim())
        val code = text.substring(idx + ShellService.EXIT_MARKER.length).trim().toIntOrNull() ?: -1
        return ShellResult(code, text.substring(0, idx).trim())
    }

    private val markerAtEnd = Regex(Regex.escape(ShellService.EXIT_MARKER) + "-?\\d+\\s*$")

    /** Output buffer that can show its last bytes without copying everything. */
    private class Output : ByteArrayOutputStream() {
        fun tail(max: Int): String {
            val n = minOf(max, count)
            return String(buf, count - n, n, Charsets.ISO_8859_1)
        }
    }

    private fun endsWithMarker(out: Output): Boolean {
        val tail = out.tail(48)
        return tail.endsWith("\n") && markerAtEnd.containsMatchIn(tail)
    }

    private fun abandon(c: Connection) {
        if (connection === c) connection = null
        Thread({ runCatching { c.disconnect() } }, "pca-adb-close").apply { isDaemon = true }.start()
    }

    /**
     * Runs [block] on its own thread and gives up after [timeoutMs]. The ADB
     * library blocks forever when the connection silently dies (Wi-Fi drops,
     * wireless debugging is switched off), so on a timeout the socket is closed
     * to release the stuck thread.
     */
    private fun <T> guarded(c: Connection, timeoutMs: Long, block: () -> T): T {
        val task = java.util.concurrent.FutureTask(block)
        Thread(task, "pca-adb").apply { isDaemon = true }.start()
        try {
            return task.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: java.util.concurrent.TimeoutException) {
            // The stuck call may hold the library's lock, and disconnecting needs that same
            // lock. So interrupt it, close from a thread nobody waits for, and start over
            // with a new connection object next time.
            task.cancel(true)
            abandon(c)
            throw IOException("no answer from the phone within ${timeoutMs / 1000} s")
        } catch (e: java.util.concurrent.ExecutionException) {
            throw e.cause ?: e
        }
    }

    override suspend fun exec(command: String): ShellResult = execLock.withLock {
        withContext(Dispatchers.IO) {
            val c = connection ?: throw ShellUnavailableException()
            if (!isReady) throw ShellUnavailableException()
            try {
                if (!c.isConnected) throw IOException("connection closed")
                guarded(c, EXEC_TIMEOUT_MS) { run(c, command) }
            } catch (t: Throwable) {
                // Connection dropped (Wi-Fi changed, wireless debugging turned off).
                _detail.value = describe(t)
                _state.value = AdbState.ERROR
                throw ShellUnavailableException()
            }
        }
    }

    /** Generous: copying a large APK or a slow dumpsys can take a while. */
    @Volatile var EXEC_TIMEOUT_MS = 180_000L

    const val LOCALHOST = "127.0.0.1"
    private const val WIFI = "adb_wifi_enabled"
    private const val USED = "used"
    private const val USB = "usb"
    private const val RESTING = "resting"
}
