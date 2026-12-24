package com.phonecleaner.ai

import com.phonecleaner.ai.files.FileKind
import com.phonecleaner.ai.files.FileKit
import com.phonecleaner.ai.files.FolderNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileKitTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var root: File
    private lateinit var kit: FileKit
    private val now = System.currentTimeMillis()
    private val day = 86_400_000L
    private val names = FolderNames("Kvitton", "Avtal", "PDF", "Text", "Kalkylblad", "Presentationer", "Böcker", "Appar", "Arkiv", "Nedladdat")

    @Before fun setUp() {
        root = tmp.newFolder("sdcard").canonicalFile
        kit = FileKit(root, tmp.newFolder("state")) { now }
    }

    private fun file(path: String, content: String, daysOld: Int = 2) = File(root, path).apply {
        parentFile!!.mkdirs(); writeText(content.padEnd(5000, '.')); setLastModified((now - daysOld * day) / 1000 * 1000)
    }
    private fun snapshot() = root.walk().filter { it.isFile && !it.path.contains(FileKit.TRASH_DIR) }.associate { it.relativeTo(root).path to it.readText() }

    @Test fun findsWhatCanBeCleanedAndChangesNothing() {
        file("DCIM/Camera/a.jpg", "katt", 100); file("Download/a kopia.jpg", "katt", 5); file("Pictures/b.jpg", "hund")
        file("DCIM/Screenshots/s1.png", "gammal", 90); file("DCIM/Screenshots/s2.png", "ny", 3)
        file("Download/spel.apk", "apk"); file("Download/gammal.pdf", "pdf", 300)
        file("Android/data/com.x/hemlig.jpg", "katt"); file("Pictures/.dold/x.jpg", "katt")
        val before = snapshot()
        val r = kit.scan()
        assertEquals(before, snapshot())
        assertTrue("other apps' data and hidden folders are left out", r.files.none { it.path.contains("Android/data") || it.path.contains(".dold") })
        assertEquals(listOf(listOf("a.jpg", "a kopia.jpg")), r.duplicates.map { g -> g.map { it.name } })
        assertEquals(listOf("s1.png"), r.screenshots.map { it.name })
        assertEquals(listOf("gammal.pdf"), r.oldDownloads.map { it.name })
        assertEquals(listOf("spel.apk"), r.apks.map { it.name })
        assertEquals(5000L, r.duplicateBytes)
    }

    @Test fun trashCanBeUndoneAndNothingElseIsTouched() {
        file("Download/a.pdf", "ett"); file("Pictures/b.jpg", "två"); file("Movies/c.mp4", "tre")
        val before = snapshot()
        val r = kit.scan()
        val gone = kit.trash(r.files.filter { it.name != "c.mp4" })
        assertEquals(2, gone.size)
        assertEquals(setOf("Movies/c.mp4"), snapshot().keys)
        assertTrue(File(root, "${FileKit.TRASH_DIR}/.nomedia").exists())
        assertTrue("the trash itself is never scanned", kit.scan().files.none { it.path.contains(FileKit.TRASH_DIR) })
        val entries = kit.trashContents()
        assertEquals(setOf(FileKind.DOCUMENT, FileKind.IMAGE), entries.map { it.kind }.toSet())
        kit.restore(entries.map { it.id }.toSet())
        assertEquals(before, snapshot())
        assertTrue(kit.trashContents().isEmpty())
    }

    @Test fun permanentDeletionOnlyReachesChosenTrash() {
        file("Download/a.pdf", "ett"); file("Download/b.pdf", "två"); val keep = file("Download/c.pdf", "tre")
        kit.trash(kit.scan().files.filter { it.name != "c.pdf" })
        val a = kit.trashContents().single { it.name == "a.pdf" }
        assertEquals(0, kit.emptyTrash(setOf("../../Download/c.pdf", keep.path)))
        assertEquals(1, kit.emptyTrash(setOf(a.id)))
        assertEquals(listOf("b.pdf"), kit.trashContents().map { it.name })
        assertTrue(keep.exists())
    }

    @Test fun theLastCopyAlwaysStays() {
        file("DCIM/Camera/a.jpg", "katt", 9); file("Download/a.jpg", "katt"); file("Pictures/a.jpg", "katt")
        val r = kit.scan()
        val group = r.duplicates.single()
        assertEquals(2, kit.trash(group, r.duplicates).size)
        assertEquals("the camera's copy is kept", setOf("DCIM/Camera/a.jpg"), snapshot().keys)
        // The copy that was supposed to stay has disappeared meanwhile: then this one must not go.
        file("Download/b.jpg", "hund"); val other = file("Pictures/b.jpg", "hund")
        val r2 = kit.scan()
        val g = r2.duplicates.single()
        other.delete()
        assertTrue(kit.trash(g.filter { it.path != other.path }, r2.duplicates).isEmpty())
        assertTrue(File(root, "Download/b.jpg").exists())
    }

    @Test fun changedFilesAreLeftAlone() {
        val f = file("Documents/brev.txt", "utkast")
        val r = kit.scan()
        f.writeText("nytt och viktigt innehåll".padEnd(5000, '.'))
        f.setLastModified(now)
        assertTrue(kit.trash(r.files).isEmpty())
        assertTrue(f.exists())
    }

    @Test fun sortsLooseFilesWithoutOverwritingAndCanUndo() {
        file("Download/kvitto elgiganten.pdf", "k"); file("Download/Hyresavtal.docx", "h"); file("Download/bok.pdf", "b"); file("Download/film.mp4", "f")
        file("Download/katt.jpg", "ny katt"); file("Pictures/Nedladdat/katt.jpg", "gammal katt"); file("budget.xlsx", "x"); file("Download/x.crdownload", "halv")
        file("Download/Min mapp/egen.pdf", "e"); file("DCIM/Camera/IMG.jpg", "foto", 40); file("Download/pagar.pdf", "p", 0)
        val before = snapshot()
        val report = kit.scan()
        assertTrue("camera pictures stay unless asked for", kit.planSort(report, names, camera = false).none { it.from.contains("DCIM") })
        val plan = kit.planSort(report, names, camera = true)
        assertEquals("planning moves nothing", before, snapshot())
        kit.sort(plan)
        val after = snapshot()
        assertEquals("no content is lost", before.values.sorted(), after.values.sorted())
        for (p in listOf("Documents/Kvitton/kvitto elgiganten.pdf", "Documents/Avtal/Hyresavtal.docx", "Documents/PDF/bok.pdf", "Movies/Nedladdat/film.mp4",
            "Documents/Kalkylblad/budget.xlsx", "Pictures/Nedladdat/katt (2).jpg", "Download/Min mapp/egen.pdf", "Download/x.crdownload", "Download/pagar.pdf")) assertTrue("$p in ${after.keys}", p in after)
        assertTrue(after.getValue("Pictures/Nedladdat/katt.jpg").startsWith("gammal"))
        assertTrue(after.keys.any { Regex("DCIM/Camera/\\d{4}-\\d{2}/IMG.jpg").matches(it) })
        assertTrue("sorting again finds nothing to do", kit.planSort(kit.scan(), names, camera = true).isEmpty())
        kit.undoSort()
        assertEquals(before, snapshot())
        assertTrue(kit.lastSort().isEmpty())
    }

    @Test fun restoreNeverOverwrites() {
        file("Download/a.txt", "gammal")
        kit.trash(kit.scan().files)
        file("Download/a.txt", "ny")
        val back = kit.restore(kit.trashContents().map { it.id }.toSet())
        assertTrue(back.single().endsWith("a (2).txt"))
        assertTrue(snapshot().getValue("Download/a.txt").startsWith("ny"))
        assertFalse(kit.trashContents().any())
    }
}
