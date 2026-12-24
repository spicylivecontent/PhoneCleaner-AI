package com.phonecleaner.ai.control

/** [scale], [left] and [top] turn a point in the picture into a point on the screen. */
data class Shot(val jpeg: ByteArray, val width: Int, val height: Int, val scale: Double, val left: Int = 0, val top: Int = 0)

data class InstalledApp(val pkg: String, val label: String)

/** Everything Claude can do to the screen. Implemented by the accessibility service; faked in tests. */
interface PhoneControl {
    suspend fun observe(): ScreenState
    /** Null when the screen cannot be captured (protected content). */
    suspend fun screenshot(): Shot?
    suspend fun click(e: UiElement, long: Boolean): Boolean
    suspend fun tap(x: Int, y: Int): Boolean
    /** Scrolls [area], or the main scrolling part of the screen. */
    suspend fun scroll(area: UiElement?, direction: String): Boolean
    suspend fun type(e: UiElement, text: String, submit: Boolean): Boolean
    suspend fun press(key: String): Boolean
    suspend fun openApp(pkg: String): Boolean
    suspend fun openSettings(page: String, pkg: String?): Boolean
    suspend fun findApps(query: String): List<InstalledApp>
    /** Waits until the screen has stopped changing (or a few seconds have passed). */
    suspend fun settle()
}

/** How the agent talks to the person holding the phone. */
interface AgentUi {
    fun status(text: String)
    fun cost(usd: Double)
    /** Records a finished step in the log. */
    suspend fun log(text: String, ok: Boolean = true)
    /** Null when nobody answered. */
    suspend fun confirm(action: String, reason: Guard.Reason): Boolean?
    /** Called when the phone turns out to be locked, and again when it is not. */
    fun locked(on: Boolean) {}
    /** With [reply] false the user can only press Done, not write anything back. */
    suspend fun ask(question: String, reply: Boolean): String?
    /** Text on the screen tried to give Claude orders. */
    fun warned(text: String) {}
}

object SettingsPages {
    /** Page name to Android intent action. */
    val actions: Map<String, String> = linkedMapOf(
        "main" to "android.settings.SETTINGS",
        "wifi" to "android.settings.WIFI_SETTINGS",
        "bluetooth" to "android.settings.BLUETOOTH_SETTINGS",
        "display" to "android.settings.DISPLAY_SETTINGS",
        "sound" to "android.settings.SOUND_SETTINGS",
        "battery" to "android.intent.action.POWER_USAGE_SUMMARY",
        "battery_optimization" to "android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS",
        "apps" to "android.settings.MANAGE_APPLICATIONS_SETTINGS",
        "app_details" to "android.settings.APPLICATION_DETAILS_SETTINGS",
        "app_notifications" to "android.settings.APP_NOTIFICATION_SETTINGS",
        "default_apps" to "android.settings.MANAGE_DEFAULT_APPS_SETTINGS",
        "overlay_permission" to "android.settings.action.MANAGE_OVERLAY_PERMISSION",
        "usage_access" to "android.settings.USAGE_ACCESS_SETTINGS",
        "accessibility" to "android.settings.ACCESSIBILITY_SETTINGS",
        "location" to "android.settings.LOCATION_SOURCE_SETTINGS",
        "privacy" to "android.settings.PRIVACY_SETTINGS",
        "security" to "android.settings.SECURITY_SETTINGS",
        "google_ads" to "com.google.android.gms.settings.ADS_PRIVACY",
        "storage" to "android.settings.INTERNAL_STORAGE_SETTINGS",
        "data_usage" to "android.settings.DATA_USAGE_SETTINGS",
        "date" to "android.settings.DATE_SETTINGS",
        "language" to "android.settings.LOCALE_SETTINGS",
        "device_info" to "android.settings.DEVICE_INFO_SETTINGS",
        "developer_options" to "android.settings.APPLICATION_DEVELOPMENT_SETTINGS",
    )
    val needsPackage = setOf("app_details", "app_notifications")
}
