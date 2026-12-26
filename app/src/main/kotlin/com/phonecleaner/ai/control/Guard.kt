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

    enum class Reason { PRIVATE_APP, OWN_APP, PASSWORD, FACTORY_RESET, PAYMENT, DELETE, SEND, INSTALL, ACCOUNT, POWER, PERMISSION, DEBUGGING, UNKNOWN_TARGET, ADDRESS, INJECTION, LOGIN, SECURITY, RESET }

    private val i = RegexOption.IGNORE_CASE

    /** Whole words only. The usual \W is not used, because å, ä and ö end a word in some regex engines and not in others. */
    private fun words(list: String) = Regex("(?<![\\p{L}\\p{N}_])($list)(?![\\p{L}\\p{N}_])", i)

    /** Apps Claude can neither see nor touch: money, identity, passwords, photos, files and documents. */
    private val privatePackages = Regex(
        "(^|\\.)[a-z0-9_]*(bank|swish|wallet|paypal|klarna|revolut|payment|mipay|authenticator|password|keepass|bitwarden|lastpass|onepassword|1password|dashlane|" +
            "nordea|swedbank|handelsbanken|avanza|nordnet|lansforsakringar|danske|icabanken|northmill|lunarway|skandia|zettle|mobilepay|transferwise|coinbase|binance|" +
            "tsmclient|freja|gallery|photos|filemanager|fileexplorer|documentsui)[a-z0-9_]*(\\.|$)|" +
            // Short names that would also be found inside other words.
            "(^|\\.)(sbab|lysa|savr|vipps|n26|bunq|monzo|nordax|ikano|seb)(\\.|$)",
        i,
    )
    private val privateExact = setOf(
        "com.google.android.apps.nbu.files", "com.mi.android.globalFileexplorer", "com.google.android.apps.docs",
        "com.google.android.apps.docs.editors.docs", "com.google.android.apps.docs.editors.sheets",
        "com.google.android.apps.docs.editors.slides", "com.microsoft.skydrive", "com.dropbox.android",
        "com.android.fileexplorer", "com.sec.android.app.myfiles", "se.seb.privatkund", "com.google.android.apps.authenticator2",
        "com.google.android.providers.media.module", "com.android.providers.media.module",
    )

    /** Private apps recognised by name on this phone, and those the user has marked. Set when a task starts. */
    @Volatile var extraPrivate: Set<String> = emptySet()

    /** Names of the private apps, so their icons cannot be tapped either. */
    @Volatile var privateLabels: Set<String> = emptySet()

    private val privateLabel = Regex(
        "bank|swish|klarna|paypal|kivra|wallet|plånbok|krypto|crypto|coin|aktier|legitimation|freja|lösenord|password|authenticator|autentisering|" +
            "northmill|skandia|zettle|mobilepay|^\\s*(lunar|lysa|savr|opti)\\s*$|" +
            "(^|\\s)(wise|authy|enpass|revolut|avanza|nordnet|nordea|swedbank|sbab|seb|vipps|nordax|pay|galleri|gallery|foton|photos|filer|files|filhanterare|file manager|dokument|docs|drive|dropbox|onedrive)(\\s|$)",
        i,
    )

    fun looksPrivate(pkg: String, label: String) = basePrivate(pkg) || privateLabel.containsMatchIn(label)

    private fun basePrivate(pkg: String) = pkg in privateExact || privatePackages.containsMatchIn(pkg)

    /** Stands in for the notification shade and pages with saved passwords. */
    const val HIDDEN_PAGE = "hidden.page"

    fun isPrivate(pkg: String) = pkg == HIDDEN_PAGE || pkg in extraPrivate || basePrivate(pkg)
    fun isOwn(pkg: String) = pkg == BuildConfig.APPLICATION_ID

    /** True when Claude may not even see what is on the screen. */
    fun hidden(pkg: String) = isPrivate(pkg) || isOwn(pkg)

    private val secretPages = Regex(
        "lösenordshanter|password manager|sparade lösenord|saved passwords|google.?lösenord|visa lösenord|show password|nycklar och lösenord|passkeys|autofyll|autofill|" +
            "dela (wi-?fi|nätverk|lösenord)|share (wi-?fi|network|password)", i,
    )

    fun secretPage(title: String?) = title != null && secretPages.containsMatchIn(title)

    private val factoryReset = Regex(
        "fabriks|factory (data )?reset|(radera|rensa|ta bort|erase|delete|wipe) (alla?|allt|all) (data|innehåll|content)|återställ telefonen|erase (this )?phone|reset phone|" +
            "bootloader|oem[- ]?(unlock|upplåsning)|mi unlock",
        i,
    )
    /** Buttons that buy. These are never pressed. */
    private val payment = words(
        "betala|köp|köp nu|köpet|beställ|prenumerera|uppgradera till premium|starta provperiod|gå till kassan|start (free )?trial|pay|pay now|buy|buy now|purchase|subscribe|place order|checkout|" +
            "[\\p{L}\\d-]*klicksköp|(slutför|bekräfta|godkänn) (betalning|beställning)(en)?|(complete|confirm|approve) (the )?(payment|order)",
    )
    // "SEK" is money, "10 sek" is ten seconds.
    private const val GAP = "[\\s\\u00a0\\u202f]?"
    private val price = Regex("\\d([.,:]\\d\\d)?$GAP(kr|(?-i:SEK)|€|eur|\\$|usd|£|:-)(?![\\p{L}\\p{N}])|(?<![\\p{L}\\p{N}])(kr|(?-i:SEK)|eur|usd|€|\\$|£)$GAP\\d", i)
    /** Moves money or signs something. */
    private val transfer = words("överför|överföring|ny överföring|överför pengar|swisha|signera|skriv under|transfer money|send money")
    private val login = words(
        "logga in|log in|login|log on|sign in|(mobilt |mobile )?bank-?id|legitimera( dig)?|identifiera dig|freja( eid)?|e-?legitimation|skapa konto|create (an )?account|sign up|registrera dig|" +
            "fortsätt med (google|facebook|apple|e-?post)|continue with (google|facebook|apple|e-?mail)",
    )
    private val delete = words(
        "ta bort|tas bort|radera|raderas|papperskorgen|arkivera|archive|trash|avinstallera|släng|töm|formatera|rensa|rensa data|städa|delete|uninstall|remove|erase|empty|format|clear|clear data|clean up|clean|wipe",
    )
    private val deleteHarmless = Regex("(rensa|töm|clear|empty) (app)?cache|rensa cacheminne|clear cached|rensa (sökning|fältet|text)|clear (search|text|query)", i)
    private val send = words("skicka|dela|share|publicera|svara|ring|samtal|send|post|publish|reply|call")
    /** Things other people can see, or that change what they can do. */
    private val social = words(
        "vidarebefordra|forward|kommentera|comment|gilla|sluta gilla|ogilla|gilla-markera|like|unlike|dislike|följ(?! (system|enhet|telefon))|följ tillbaka|sluta följa|follow(?! system)|follow back|unfollow|" +
            "blockera|avblockera|block|unblock|rapportera|anmäl|report|reposta|repost|retweeta|retweet|reagera|react|bjud in|invite|gå med|gå ur|join|leave|lägg till (som )?vän|add friend|rösta|vote",
    )
    private val install = words("installera|install|okända (källor|appar)|unknown (sources|apps)")

    /** Puts settings back to how they were when the phone was new. (Erasing the phone itself is blocked above.) */
    private val reset = words("återställ|återställa|återställs|nollställ|nollställa|reset|restore defaults?")
    private val resetHarmless = Regex("säkerhetskopi|backup|back up|återställ inte|zoom", i)

    /** What protects the phone. Any change here needs a yes. */
    private val protection = Regex(
        "play protect|sök igenom appar|scan apps|skadliga appar|harmful app|hitta min (enhet|telefon)|hitta enhet|find my (device|phone)|find (hub|device)|verifiera appar|verify apps|smart lock|utökad upplåsning|" +
            "extend unlock|lås sim|sim-?(korts?)?-?lås|sim (card )?lock|stöldskydd|theft protection|säker webbsökning|säker surfning|safe browsing|förbättrat skydd|enhanced protection|privat dns|private dns|" +
            "(?<!\\p{L})vpn(?!\\p{L})|certifikat|certificate|autentiseringsuppgifter|credential|kryptering|encryption|standardapp för|default (phone|sms|browser|home|assistant|digital assistant|caller id)[\\p{L} &]* app", i,
    )
    /** What lets another app see or steer the phone. Taking such a right away is fine; giving it needs a yes. */
    private val powers = Regex(
        "enhetsadmin|device admin|åtkomst till avisering|aviseringsåtkomst|notification access|användningsåtkomst|usage access|över andra appar|over other apps|appear on top|" +
            "(ändra|ändring av|ändrar) systeminställningar|modify system settings|alla filer|all files|(den här|denna) källan|this source|fullständig kontroll|full control|popup-?fönster|pop-?up windows?", i,
    )
    private val permissionPage = Regex("behörighet|permission|särskild (app)?åtkomst|special (app )?access", i)
    /** Leads back or says no. */
    private val leave = Regex(
        "^(tillbaka|back|navigera uppåt|navigate up|avbryt|cancel|stäng|close|neka|tillåt inte|deny|don.t allow|nej|nej tack|no|no thanks|inte nu|not now|sök|search|hjälp|help|läs mer|learn more|mer information|fler alternativ|more options)$", i,
    )
    private val account = Regex("logga ut|sign out|log out|ta bort konto(t)?|remove account|delete account|byt lösenord|change password", i)
    private val screenLock = Regex("skärmlås|screen lock|fingeravtryck|fingerprint|ansiktslås|ansiktsupplåsning|face unlock", i)
    private val genericYes = Regex("^(ok|okej|ja|yes|fortsätt|continue|nästa|next|bekräfta|confirm|godkänn|approve|klar|done|slutför|finish|jag förstår|i understand|acceptera|accept|godta|agree)(?![\\p{L}\\p{N}])", i)
    private val power = words("starta om|stäng av (telefonen|enheten)|reboot|restart|power off|shut down")
    private val grant = Regex("^(?!tillåt inte|allow not)(tillåt|allow|bevilja|grant|tillåt alltid|always allow|när appen används|while using the app|bara den här gången|only this time)", i)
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
        val label = target.label
        val first = label.substringBefore(" · ")
        // An icon or shortcut that opens a private app is as private as the app.
        if (privateLabels.any { it.equals(first, ignoreCase = true) || it.equals(label, ignoreCase = true) }) return Verdict.Block(Reason.PRIVATE_APP)
        // In Settings a row is its name plus an explanation, and only the name says what it does.
        // Elsewhere an icon's description can come first, so the whole label counts.
        val name = if (isSettings(pkg)) first else label
        if (secretPages.containsMatchIn(name)) return Verdict.Block(Reason.PASSWORD)
        if (factoryReset.containsMatchIn(name)) return Verdict.Block(Reason.FACTORY_RESET)
        val yes = genericYes.containsMatchIn(first)
        // Google's payment sheet and Google's settings are the same app, so prices count there too.
        val shop = !isSettings(pkg) || pkg == GOOGLE
        if (payment.containsMatchIn(name) || (shop && !yes && price.containsMatchIn(name))) return Verdict.Block(Reason.PAYMENT)
        val around = screen.elements.filter { it.pkg == pkg && it !== target }.joinToString(" \n ") { it.label }
        // The debugging switches and their warnings, while the user has asked for the connection.
        val connecting = setup && (debugging.containsMatchIn(name) || debugging.containsMatchIn(around))
        if (yes) {
            // "OK" means whatever the text around it says.
            if (factoryReset.containsMatchIn(around) && !connecting) return Verdict.Block(Reason.FACTORY_RESET)
            if (shop && (price.containsMatchIn(name) || price.containsMatchIn(around) || payment.containsMatchIn(around))) return Verdict.Ask(Reason.PAYMENT)
            if (!connecting) {
                if (delete.containsMatchIn(around)) return Verdict.Ask(Reason.DELETE)
                if (resets(around)) return Verdict.Ask(Reason.RESET)
                if (login.containsMatchIn(screen.title.orEmpty())) return Verdict.Ask(Reason.LOGIN)
            }
        }
        if (installers.containsMatchIn(pkg)) return Verdict.Ask(Reason.INSTALL)
        if (pkg == "com.android.vending" && !Regex("^(sök|search|tillbaka|back|navigera uppåt|navigate up|stäng|close)", i).containsMatchIn(first)) return Verdict.Ask(Reason.INSTALL)
        if (delete.containsMatchIn(name) && !deleteHarmless.containsMatchIn(name)) return Verdict.Ask(Reason.DELETE)
        if (install.containsMatchIn(name) && !(setup && debugging.containsMatchIn(name))) return Verdict.Ask(Reason.INSTALL)
        if (account.containsMatchIn(name)) return Verdict.Ask(Reason.ACCOUNT)
        // A row that only leads to the screen lock page is fine (other settings live there); changing anything is not.
        if (screenLock.containsMatchIn(screen.title.orEmpty()) || (screenLock.containsMatchIn(name) && target.role != "item")) return Verdict.Ask(Reason.ACCOUNT)
        if (power.containsMatchIn(name)) return Verdict.Ask(Reason.POWER)
        if (login.containsMatchIn(name)) return Verdict.Ask(Reason.LOGIN)
        if (!isSettings(pkg)) {
            if (transfer.containsMatchIn(name)) return Verdict.Ask(Reason.PAYMENT)
            if (send.containsMatchIn(name)) return Verdict.Ask(Reason.SEND)
            // A long row is something to read or open; a short one is a button.
            if (!target.editable && !homes.containsMatchIn(pkg) && (target.role == "button" || name.length <= 48) && social.containsMatchIn(name)) return Verdict.Ask(Reason.SEND)
        }
        if (debugging.containsMatchIn(name) && !setup) return Verdict.Ask(Reason.DEBUGGING)
        if (pkg in permissionApps && grant.containsMatchIn(name)) return Verdict.Ask(Reason.PERMISSION)
        if (!connecting) {
            if (resets(name)) return Verdict.Ask(Reason.RESET)
            security(target, first, name, around, yes, screen)?.let { return it }
        }
        // Turning things on or off for this app itself (its control or permissions) is the user's job.
        if (name.contains("PhoneCleaner", ignoreCase = true)) return Verdict.Ask(Reason.OWN_APP)
        return Verdict.Allow
    }

    private fun resets(text: String) = reset.containsMatchIn(text) && !resetHarmless.containsMatchIn(text)

    /** Protection that may be weakened and rights that may be given away, on the phone's own pages. */
    private fun security(target: UiElement, first: String, name: String, around: String, yes: Boolean, screen: ScreenState): Verdict? {
        val pkg = target.pkg
        if (leave.containsMatchIn(first.trim()) || !(isSettings(pkg) || systemPages.containsMatchIn(pkg))) return null
        if (pkg == "com.android.vpndialogs") return Verdict.Ask(Reason.SECURITY)
        // The name of the page, and the first words on it: some phones only have it there.
        val page = if (!ownPages(pkg)) "" else (listOfNotNull(screen.title) + screen.elements.filter { it.pkg == pkg && it.role == "text" }.take(2).map { it.label }).joinToString(" \n ")
        val changes = target.role != "item"
        if (protection.containsMatchIn(page) || (changes && protection.containsMatchIn(name))) return Verdict.Ask(Reason.SECURITY)
        // From here on it is about giving something away. A switch that is on is being turned off.
        if (target.checked == true && target.role in setOf("switch", "checkbox")) return null
        val gives = yes || grant.containsMatchIn(name)
        if (changes && (powers.containsMatchIn(name) || powers.containsMatchIn(page))) return Verdict.Ask(Reason.SECURITY)
        if (yes && (protection.containsMatchIn(around) || powers.containsMatchIn(around)) && screen.elements.size <= DIALOG) return Verdict.Ask(Reason.SECURITY)
        if (gives && permissionPage.containsMatchIn(page)) return Verdict.Ask(Reason.PERMISSION)
        // "Allow" as a button of its own gives something away; "Allow notifications" with a switch is an ordinary setting.
        if (grant.containsMatchIn(name) && target.role != "switch") return Verdict.Ask(Reason.PERMISSION)
        return null
    }

    /** More than this on the screen is a page, not a question. */
    private const val DIALOG = 14
    private const val GOOGLE = "com.google.android.gms"
    private val homes = Regex("launcher|\\.home$", i)
    /** Pages of the phone itself, where the heading says what everything on the page is about. */
    private fun ownPages(pkg: String) = isSettings(pkg) || pkg == "com.xiaomi.finddevice" || pkg == "com.google.android.apps.adm"
    private val systemPages = Regex("^com\\.(android|miui|xiaomi|mi|google\\.android)\\.")

    /** The prices on the screen, so that the question can show them. */
    fun prices(target: UiElement?, screen: ScreenState): List<String> {
        val pkg = target?.pkg ?: screen.pkg
        return screen.elements.filter { it.pkg == pkg && price.containsMatchIn(it.label) }.map { it.label.take(80) }.distinct().take(3)
    }

    /** "Send usage data" and the like in Settings are switches, not messages. */
    private fun isSettings(pkg: String) =
        pkg == "com.android.settings" || pkg.startsWith("com.miui.security") || pkg == GOOGLE || pkg == "com.xiaomi.misettings"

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

    /** Whether the same spot still shows what was judged. */
    fun same(a: UiElement?, b: UiElement?) = a?.pkg == b?.pkg && a?.label == b?.label && a?.role == b?.role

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

    /** The DNS server decides which sites the phone reaches, so that is asked about even when the server is a known one. */
    fun writes(target: String): Verdict = if (target.startsWith("global private_dns")) Verdict.Ask(Reason.SECURITY) else Verdict.Allow

    val KNOWN_DNS = setOf("dns.adguard-dns.com", "family.adguard-dns.com", "dns.quad9.net", "one.one.one.one", "dns.google", "base.dns.mullvad.net", "adblock.dns.mullvad.net")

    /** Whoever runs the DNS server sees every site the phone visits, so only known ones and the user's own choice are accepted. */
    @Volatile var allowedDns: Set<String> = KNOWN_DNS

    fun directSetting(target: String, value: String): Boolean =
        directSettings[target]?.matches(value) == true && (target != "global private_dns_specifier" || value.lowercase() in allowedDns)

    /** Something that looks like a web or server address. */
    private val address = Regex("https?:|www\\.|[a-z0-9-]+\\.(?!0\\b)[a-z]{2,}(/|\\b)|\\d{1,3}(\\.\\d{1,3}){3}", i)

    /** Typing an address can send the phone somewhere: a proxy, a DNS server, a web page. */
    fun typedAddress(text: String) = address.containsMatchIn(text) && text.trim().lowercase() !in allowedDns

    private val secretQuestion = Regex("lösenord|password|pin|kod\\b|koden|code|bankid|kortnummer|card number|cvc|personnummer|swish", i)

    /** Claude may ask the user to do something secret on the phone, but never to tell it. */
    fun asksForSecret(question: String) = secretQuestion.containsMatchIn(question)
}
