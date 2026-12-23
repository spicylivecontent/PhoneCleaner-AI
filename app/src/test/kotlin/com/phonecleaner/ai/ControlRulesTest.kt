package com.phonecleaner.ai

import com.phonecleaner.ai.control.Box
import com.phonecleaner.ai.control.Guard
import com.phonecleaner.ai.control.Guard.Reason
import com.phonecleaner.ai.control.Guard.Verdict
import com.phonecleaner.ai.control.PairingDialog
import com.phonecleaner.ai.control.RawNode
import com.phonecleaner.ai.control.RawWindow
import com.phonecleaner.ai.control.ScreenReader
import com.phonecleaner.ai.control.ScreenState
import com.phonecleaner.ai.control.SettingsDiff
import com.phonecleaner.ai.control.UiElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlRulesTest {
    private val settings = "com.android.settings"
    private fun el(label: String, pkg: String = settings, password: Boolean = false, interactive: Boolean = true) =
        UiElement(1, pkg, "item", label, Box(0, 0, 100, 100), interactive, password = password)
    private fun tap(label: String, pkg: String = settings, setup: Boolean = false) =
        el(label, pkg).let { Guard.tap(it, ScreenState(pkg, null, listOf(it)), setup) }

    @Test fun ordinarySettingsAreFree() {
        for (l in listOf(
            "Batteri", "Personanpassade annonser · Tillåt att appar visar annonser", "Få rekommendationer", "Receive recommendations",
            "Skärm", "Skicka användnings- och diagnostikdata", "Send usage data", "Rensa cache", "Clear cache", "OK", "Tillbaka",
            "Ljusstyrka", "Användarupplevelseprogram", "Mörkt läge", "Kontrollcenter", "Information om telefonen", "Trådlöst och nätverk",
            "Lagring · Rensa utrymme", "Autostart", "Köpcentrum-widget", "Automatisk radering av gamla loggar",
        )) assertEquals(l, Verdict.Allow, tap(l))
    }

    @Test fun dangerousStepsAreBlocked() {
        for (l in listOf("Fabriksåterställning", "Återställ till fabriksinställningar", "Factory reset", "Factory data reset", "Radera alla data", "Erase all data",
            "Radera allt innehåll", "OEM-upplåsning", "OEM unlocking", "Mi Unlock status"))
            assertEquals(l, Verdict.Block(Reason.FACTORY_RESET), tap(l))
        for (l in listOf("Köp", "Köp nu", "Betala 99 kr", "Buy now", "Subscribe", "Prenumerera"))
            assertEquals(l, Verdict.Block(Reason.PAYMENT), tap(l, "com.android.vending"))
        // Setting up the connection does not loosen these.
        assertEquals(Verdict.Block(Reason.FACTORY_RESET), tap("OEM-upplåsning", setup = true))
    }

    @Test fun riskyStepsNeedAYes() {
        assertEquals(Verdict.Ask(Reason.DELETE), tap("Ta bort"))
        assertEquals(Verdict.Ask(Reason.DELETE), tap("Avinstallera"))
        assertEquals(Verdict.Ask(Reason.DELETE), tap("Rensa data"))
        assertEquals(Verdict.Ask(Reason.DELETE), tap("Clean up", "com.miui.cleaner"))
        assertEquals(Verdict.Ask(Reason.DELETE), tap("Delete", "com.whatsapp"))
        assertEquals(Verdict.Ask(Reason.SEND), tap("Skicka", "com.whatsapp"))
        assertEquals(Verdict.Ask(Reason.INSTALL), tap("Installera", "com.android.vending"))
        assertEquals(Verdict.Ask(Reason.INSTALL), tap("Fortsätt", "com.miui.packageinstaller"))
        assertEquals(Verdict.Ask(Reason.ACCOUNT), tap("Logga ut"))
        assertEquals(Verdict.Ask(Reason.ACCOUNT), tap("Skärmlås"))
        assertEquals(Verdict.Ask(Reason.POWER), tap("Starta om"))
        assertEquals(Verdict.Ask(Reason.PERMISSION), tap("Tillåt", "com.google.android.permissioncontroller"))
        assertEquals(Verdict.Ask(Reason.DEBUGGING), tap("USB-felsökning"))
        assertEquals(Verdict.Allow, tap("USB-felsökning", setup = true))
        assertEquals(Verdict.Allow, tap("Install via USB", setup = true))
        assertEquals(Verdict.Ask(Reason.OWN_APP), tap("PhoneCleaner AI: Claude styr telefonen"))
        // A spot where nothing is known is never tapped without asking.
        assertEquals(Verdict.Ask(Reason.UNKNOWN_TARGET), Guard.tap(null, ScreenState(settings, null, emptyList())))
    }

    @Test fun privateAppsAreInvisible() {
        for (p in listOf(
            "com.bankid.bus", "se.bankgirot.swish", "com.paypal.android.p2pmobile", "se.swedbank.mobil", "com.google.android.apps.walletnfcrel",
            "com.x8bit.bitwarden", "com.miui.gallery", "com.google.android.apps.photos", "com.mi.android.globalFileexplorer", "com.google.android.documentsui",
            "com.google.android.apps.docs", "com.nordea.mobiletoken", "com.azure.authenticator", BuildConfig.APPLICATION_ID,
        )) {
            assertTrue(p, Guard.hidden(p))
            assertTrue(p, Guard.openApp(p) is Verdict.Block)
            assertTrue(p, tap("OK", p) is Verdict.Block)
        }
        for (p in listOf(settings, "com.miui.securitycenter", "com.miui.home", "com.android.vending", "com.whatsapp", "com.google.android.gms", "com.miui.powerkeeper"))
            assertFalse(p, Guard.hidden(p))
    }

    @Test fun passwordsAreNeverTypedOrRead() {
        val s = ScreenState(settings, null, emptyList())
        assertEquals(Verdict.Block(Reason.PASSWORD), Guard.type(el("PIN", password = true), s, false))
        assertEquals(Verdict.Allow, Guard.type(el("Sök i inställningar"), s, true))
        assertEquals(Verdict.Ask(Reason.SEND), Guard.type(el("Meddelande", "com.whatsapp"), s, true))
        val screen = ScreenReader.read(
            listOf(RawWindow(settings, "Lås", RawNode(box = Box(0, 0, 720, 1600), children = listOf(
                RawNode(text = "1234", desc = "PIN", cls = "android.widget.EditText", box = Box(0, 0, 700, 100), editable = true, password = true),
            )))), 720, 1600)
        assertFalse(screen.describe().contains("1234"))
        assertEquals("password-field", screen.elements.single().role)
    }

    @Test fun directSettingsAreAnAllowlist() {
        assertTrue(Guard.directSetting("global private_dns_specifier", "dns.adguard-dns.com"))
        assertFalse(Guard.directSetting("global private_dns_specifier", "x; reboot"))
        assertFalse(Guard.directSetting("secure enabled_accessibility_services", ""))
        assertFalse(Guard.directSetting("global adb_enabled", "0"))
        assertFalse(Guard.directSetting("system font_scale", "9"))
    }

    @Test fun rowsReadLikeAPersonReadsThem() {
        val row = RawNode(
            cls = "android.widget.LinearLayout", box = Box(0, 200, 720, 320), clickable = true, children = listOf(
                RawNode(text = "Personanpassade annonser", cls = "android.widget.TextView", box = Box(20, 210, 500, 250)),
                RawNode(text = "Baserat på din användning", cls = "android.widget.TextView", box = Box(20, 250, 500, 300)),
                RawNode(cls = "android.widget.Switch", box = Box(600, 220, 700, 300), checkable = true, checked = true),
            ),
        )
        val info = RawNode(desc = "Mer information", cls = "android.widget.ImageButton", box = Box(500, 330, 560, 390), clickable = true)
        val outer = RawNode(text = null, cls = "android.view.ViewGroup", box = Box(0, 330, 720, 400), clickable = true,
            children = listOf(RawNode(text = "Annons-id", box = Box(10, 330, 400, 390)), info))
        val hidden = RawNode(text = "Utanför", box = Box(0, 5000, 100, 5100))
        val s = ScreenReader.read(listOf(RawWindow(settings, "Annonser", RawNode(box = Box(0, 0, 720, 1600), children = listOf(
            RawNode(text = "Annonser", cls = "android.widget.TextView", box = Box(0, 50, 300, 120)), row, outer, hidden)))), 720, 1600)
        assertEquals(
            """
            App: com.android.settings  Window: Annonser  Size: 720x1600
            [1] text "Annonser" @150,85
            [2] switch "Personanpassade annonser · Baserat på din användning" ON @360,260
            [3] item "Annons-id" @360,365
            [4] button "Mer information" @530,360
            """.trimIndent(), s.describe(),
        )
        assertEquals(4, s.at(530, 360)!!.id)
        assertEquals(2, s.at(650, 260)!!.id)
        assertNull(s.at(700, 1500))
    }

    @Test fun recognisesThePairingBox() {
        val sv = PairingDialog.parse(listOf("Parkoppla med enhet", "Wifi-kopplingskod", "123456", "IP-adress och port", "192.168.1.23:37123", "Avbryt"))
        assertEquals("123456", sv.code); assertEquals(37123, sv.port)
        val spaced = PairingDialog.parse(listOf("Wi-Fi pairing code: 123 456", "IP address & Port: [fe80::1%wlan0]:41001"))
        assertEquals("123456", spaced.code); assertEquals(41001, spaced.port)
        val page = PairingDialog.parse(listOf("Trådlös felsökning", "IP-adress och port", "192.168.1.23:44556", "Enhetsnamn", "Redmi 15C"))
        assertNull(page.code); assertEquals(44556, page.port)
        assertNull(PairingDialog.parse(listOf("Version 250780", "2026-12-23")).port)
    }

    @Test fun findsWhatWasChangedInSettings() {
        val before = SettingsDiff.parse("personalized_ad_enabled=1\nlast_update_time=5\nmultiline=a\nb\nfont_scale=1.0\nadb_wifi_enabled=1").mapKeys { "global ${it.key}" }
        val after = SettingsDiff.parse("personalized_ad_enabled=0\nlast_update_time=9\nmultiline=a\nc\nfont_scale=1.0\nadb_wifi_enabled=0\nnew_key=1").mapKeys { "global ${it.key}" }
        assertEquals(
            listOf(SettingsDiff.Change("global new_key", "null", "1"), SettingsDiff.Change("global personalized_ad_enabled", "1", "0")),
            SettingsDiff.diff(before, after),
        )
    }

    @Test fun aSwitchWithoutTextIsJudgedByItsRow() {
        fun row(label: String, y: Int, clickableRow: Boolean) = RawNode(box = Box(0, y, 720, y + 120), clickable = clickableRow, children = listOf(
            RawNode(text = label, box = Box(20, y, 400, y + 50)),
            RawNode(cls = "android.widget.Switch", box = Box(600, y + 20, 700, y + 100), clickable = true, checkable = true),
        ))
        for (clickableRow in listOf(true, false)) {
            val s = ScreenReader.read(listOf(RawWindow(settings, null, RawNode(box = Box(0, 0, 720, 1600), children = listOf(
                row("OEM-upplåsning", 100, clickableRow), row("Mörkt läge", 300, clickableRow),
                RawNode(cls = "android.widget.ImageButton", box = Box(300, 1000, 400, 1100), clickable = true),
            )))), 720, 1600)
            val oem = s.at(650, 160)!!
            assertEquals("switch", oem.role)
            assertEquals(Verdict.Block(Reason.FACTORY_RESET), Guard.tap(oem, s))
            assertEquals(Verdict.Allow, Guard.tap(s.at(650, 360), s))
            assertEquals("an icon nobody can name needs a yes", Verdict.Ask(Reason.UNKNOWN_TARGET), Guard.tap(s.at(350, 1050), s))
        }
        val next = el("Nästa")
        assertEquals(Verdict.Block(Reason.FACTORY_RESET), Guard.tap(next, ScreenState(settings, "Radera alla data", listOf(next))))
    }
}
