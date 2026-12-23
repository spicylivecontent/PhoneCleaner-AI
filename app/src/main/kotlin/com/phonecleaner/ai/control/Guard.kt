package com.phonecleaner.ai.control

import com.phonecleaner.ai.BuildConfig

/**
 * The fixed rules for what Claude may touch. They are enforced here in code,
 * before anything is tapped, and do not depend on Claude following instructions.
 */
object Guard {
    sealed interface Verdict {
        data object Allow : Verdict
        /** The user must approve this exact step. */
        data class Ask(val reason: Reason) : Verdict
        data class Block(val reason: Reason) : Verdict
    }

    enum class Reason { PRIVATE_APP, OWN_APP, PASSWORD, FACTORY_RESET, PAYMENT, DELETE, SEND, INSTALL, ACCOUNT, POWER, PERMISSION, DEBUGGING, UNKNOWN_TARGET }

    private val i = RegexOption.IGNORE_CASE

    /** Apps Claude can neither see nor touch: money, identity, passwords, photos, files and documents. */
    private val privatePackages = Regex(
        "(^|\\.)[a-z0-9_]*(bank|swish|wallet|paypal|klarna|revolut|payment|mipay|authenticator|password|keepass|bitwarden|lastpass|onepassword|1password|dashlane|" +
            "nordea|swedbank|handelsbanken|avanza|nordnet|lansforsakringar|danske|icabanken|tsmclient|freja|gallery|photos|filemanager|fileexplorer|documentsui)[a-z0-9_]*(\\.|$)",
        i,
    )
    private val privateExact = setOf(
        "com.google.android.apps.nbu.files", "com.mi.android.globalFileexplorer", "com.google.android.apps.docs",
        "com.google.android.apps.docs.editors.docs", "com.google.android.apps.docs.editors.sheets",
        "com.google.android.apps.docs.editors.slides", "com.microsoft.skydrive", "com.dropbox.android",
        "com.android.fileexplorer", "com.sec.android.app.myfiles", "se.seb.privatkund", "com.google.android.apps.authenticator2",
        "com.google.android.providers.media.module", "com.android.providers.media.module",
    )

    fun isPrivate(pkg: String) = pkg in privateExact || privatePackages.containsMatchIn(pkg)
    fun isOwn(pkg: String) = pkg == BuildConfig.APPLICATION_ID

    /** True when Claude may not even see what is on the screen. */
    fun hidden(pkg: String) = isPrivate(pkg) || isOwn(pkg)

    private val factoryReset = Regex(
        "fabriks|factory (data )?reset|(radera|rensa|ta bort|erase|delete|wipe) (alla?|allt|all) (data|innehåll|content)|återställ telefonen|erase (this )?phone|reset phone|" +
            "bootloader|oem[- ]?(unlock|upplåsning)|mi unlock",
        i,
    )
    private val payment = Regex("(^|\\W)(betala|köp|köp nu|beställ|prenumerera|uppgradera till premium|pay|pay now|buy|buy now|purchase|subscribe|place order|checkout)(\\W|$)", i)
    private val delete = Regex(
        "(^|\\W)(ta bort|radera|avinstallera|släng|töm|formatera|rensa|rensa data|städa|delete|uninstall|remove|erase|empty|format|clear|clean up|clean|wipe)(\\W|$)", i,
    )
    private val deleteHarmless = Regex("(rensa|töm|clear|empty) (app)?cache|rensa cacheminne|clear cached|rensa (sökning|fältet|text)|clear (search|text|query)", i)
    private val send = Regex("(^|\\W)(skicka|publicera|svara|ring|samtal|send|post|publish|reply|call)(\\W|$)", i)
    private val install = Regex("(^|\\W)(installera|install|okända (källor|appar)|unknown (sources|apps))(\\W|$)", i)
    private val account = Regex("logga ut|sign out|log out|ta bort konto(t)?|remove account|delete account|byt lösenord|change password|skärmlås|screen lock|fingeravtryck|fingerprint|ansiktslås|face unlock", i)
    private val power = Regex("(^|\\W)(starta om|stäng av (telefonen|enheten)|reboot|restart|power off|shut down)(\\W|$)", i)
    private val grant = Regex("^(tillåt|allow|bevilja|grant|tillåt alltid|always allow|när appen används|while using the app|bara den här gången|only this time)", i)
    private val permissionApps = setOf(
        "com.android.permissioncontroller", "com.google.android.permissioncontroller", "com.lbe.security.miui",
    )
    private val installers = Regex("packageinstaller$|^com\\.miui\\.(global\\.)?packageinstaller", i)
    private val debugging = Regex("usb[- ]?(debugging|felsökning)|(wireless|wi-?fi) debugging|trådlös felsökning|install(era)? via usb|parkoppla enhet med|pair device with", i)

    /**
     * Judges a tap on [target]. [setup] is true only while the user has asked
     * Claude to set up the connection, which needs the debugging switches.
     */
    fun tap(target: UiElement?, screen: ScreenState, setup: Boolean = false): Verdict {
        val pkg = target?.pkg ?: screen.pkg
        if (isOwn(pkg)) return Verdict.Block(Reason.OWN_APP)
        if (isPrivate(pkg)) return Verdict.Block(Reason.PRIVATE_APP)
        // Whatever the button says, nothing is tapped on a factory reset page.
        if (factoryReset.containsMatchIn(screen.title.orEmpty())) return Verdict.Block(Reason.FACTORY_RESET)
        if (target == null || target.label.isEmpty()) return Verdict.Ask(Reason.UNKNOWN_TARGET)
        // A settings row often carries a longer explanation; the name comes first.
        val label = target.label
        val name = label.substringBefore(" · ")
        if (factoryReset.containsMatchIn(name)) return Verdict.Block(Reason.FACTORY_RESET)
        if (payment.containsMatchIn(name)) return Verdict.Block(Reason.PAYMENT)
        if (installers.containsMatchIn(pkg)) return Verdict.Ask(Reason.INSTALL)
        if (delete.containsMatchIn(name) && !deleteHarmless.containsMatchIn(name)) return Verdict.Ask(Reason.DELETE)
        if (install.containsMatchIn(name) && !(setup && debugging.containsMatchIn(name))) return Verdict.Ask(Reason.INSTALL)
        if (account.containsMatchIn(name)) return Verdict.Ask(Reason.ACCOUNT)
        if (power.containsMatchIn(name)) return Verdict.Ask(Reason.POWER)
        if (send.containsMatchIn(name) && !isSettings(pkg)) return Verdict.Ask(Reason.SEND)
        if (debugging.containsMatchIn(name) && !setup) return Verdict.Ask(Reason.DEBUGGING)
        if (pkg in permissionApps && grant.containsMatchIn(name)) return Verdict.Ask(Reason.PERMISSION)
        // Turning things on or off for this app itself (its control or permissions) is the user's job.
        if (name.contains("PhoneCleaner", ignoreCase = true)) return Verdict.Ask(Reason.OWN_APP)
        return Verdict.Allow
    }

    /** "Send usage data" and the like in Settings are switches, not messages. */
    private fun isSettings(pkg: String) =
        pkg == "com.android.settings" || pkg.startsWith("com.miui.security") || pkg == "com.google.android.gms" || pkg == "com.xiaomi.misettings"

    fun type(target: UiElement?, screen: ScreenState, submit: Boolean): Verdict {
        val pkg = target?.pkg ?: screen.pkg
        return when {
            isOwn(pkg) -> Verdict.Block(Reason.OWN_APP)
            isPrivate(pkg) -> Verdict.Block(Reason.PRIVATE_APP)
            target == null -> Verdict.Ask(Reason.UNKNOWN_TARGET)
            target.password -> Verdict.Block(Reason.PASSWORD)
            submit && !isSettings(pkg) && !Regex("sök|search", i).containsMatchIn(target.label) -> Verdict.Ask(Reason.SEND)
            else -> Verdict.Allow
        }
    }

    fun openApp(pkg: String): Verdict = when {
        isOwn(pkg) -> Verdict.Block(Reason.OWN_APP)
        isPrivate(pkg) -> Verdict.Block(Reason.PRIVATE_APP)
        else -> Verdict.Allow
    }

    /** Settings Claude may write directly; each is recorded and can be undone. Value must match the pattern. */
    private val number = Regex("^\\d{1,7}(\\.\\d{1,3})?$")
    private val flag = Regex("^[01]$")
    val directSettings: Map<String, Regex> = mapOf(
        "global window_animation_scale" to number, "global transition_animation_scale" to number, "global animator_duration_scale" to number,
        "global private_dns_mode" to Regex("^(off|opportunistic|hostname)$"),
        "global private_dns_specifier" to Regex("^[A-Za-z0-9.-]{3,253}$"),
        "global wifi_scan_always_enabled" to flag, "global ble_scan_always_enabled" to flag,
        "global network_recommendations_enabled" to flag, "global mobile_data_always_on" to flag,
        "global low_power" to flag, "global low_power_sticky" to flag, "global adaptive_battery_management_enabled" to flag,
        "system screen_off_timeout" to Regex("^\\d{5,7}$"), "system screen_brightness_mode" to flag,
        "system font_scale" to Regex("^(0\\.[89]\\d?|1(\\.\\d{1,2})?)$"), "system accelerometer_rotation" to flag,
        "system haptic_feedback_enabled" to flag, "system sound_effects_enabled" to flag, "system dtmf_tone" to flag,
        "system lockscreen_sounds_enabled" to flag, "secure ui_night_mode" to Regex("^[012]$"),
        "secure doze_always_on" to flag, "secure charging_sounds_enabled" to flag,
    )

    fun directSetting(target: String, value: String): Boolean = directSettings[target]?.matches(value) == true
}
