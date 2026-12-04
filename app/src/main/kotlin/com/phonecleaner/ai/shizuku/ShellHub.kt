package com.phonecleaner.ai.shizuku

import com.phonecleaner.ai.adb.AdbManager

/**
 * The one shell the rest of the app uses. It prefers the app's own ADB
 * connection and falls back to Shizuku when that happens to be running.
 */
object ShellHub : Shell {
    private val shizukuReady get() = ShizukuManager.state.value == ShizukuState.READY

    fun isReady(): Boolean = AdbManager.isReady || shizukuReady

    /** uid commands run as: 2000 = shell, 0 = root, -1 = not connected. */
    fun uid(): Int = when {
        AdbManager.isReady -> AdbManager.uid
        shizukuReady -> ShizukuManager.uid.value
        else -> -1
    }

    override suspend fun exec(command: String): ShellResult = when {
        AdbManager.isReady -> AdbManager.exec(command)
        shizukuReady -> ShizukuManager.exec(command)
        else -> throw ShellUnavailableException()
    }
}
