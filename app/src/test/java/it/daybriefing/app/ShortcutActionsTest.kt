package it.daybriefing.app

import it.daybriefing.app.dashboard.ShortcutRoute
import it.daybriefing.app.dashboard.ShortcutTarget
import it.daybriefing.app.dashboard.readAloudShortcut
import it.daybriefing.app.dashboard.shortcutRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Rete del consolidamento (capitolo 1, 24/11/2026): le azioni `it.daybriefing.app.shortcut.<x>` stanno fuori
 * dall'app (scorciatoie dell'icona, widget sulla Home, pulsanti rapidi, notifiche già mostrate) e le smista 'Oggi'.
 * Una rinomina da una parte sola non dà errori: il tocco apre l'app e non succede niente.
 *
 * Dal capitolo 8 lo smistamento è la funzione pura [shortcutRoute] (prima era scritto dentro `DashboardScreen` e
 * questo test ne leggeva il sorgente): qui si prova la funzione; chi manda le azioni (notifiche, widget, pulsanti
 * rapidi) si legge ancora nel sorgente, perché è codice di Android che non si può chiamare in un test.
 */
class ShortcutActionsTest {

    /** Azioni gestite oggi; quelle che finiscono con «:» sono seguite da un numero («note:12», «parcel:3»). */
    private val handled = setOf(
        "medicine", "deadline", "task", "mood", "history", "money", "deadlines", "notes", "expense", "newnote", "backup",
        "today", "note:", "parcel:", "article:",
    )

    private val sources: List<File> = File("src/main/java").walkTopDown().filter { it.extension == "kt" }.toList()

    /** Un'azione con un numero di prova dopo «:», come la mandano notifiche e widget. */
    private fun sample(action: String) = if (action.endsWith(":")) action + "12" else action

    @Test fun prefixOfToday() {
        assertEquals("it.daybriefing.app.shortcut.", MainActivity.SHORTCUT_PREFIX)
    }

    /**
     * Scorciatoie tenendo premuta l'icona (`res/xml/shortcuts.xml`): il launcher le tiene anche sulla Home, legate al
     * loro `shortcutId` (con un id nuovo quella già sulla Home si spegne).
     */
    @Test fun launcherShortcutsOfToday() {
        val android = "http://schemas.android.com/apk/res/android"
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
            .parse(File("src/main/res/xml/shortcuts.xml"))
        fun attrs(tag: String, name: String): List<String> {
            val nodes = doc.getElementsByTagName(tag)
            return (0 until nodes.length).map { (nodes.item(it) as Element).getAttributeNS(android, name) }
        }
        assertEquals(listOf("add_medicine", "add_deadline", "add_task", "dose_history"), attrs("shortcut", "shortcutId"))
        assertEquals(listOf("medicine", "deadline", "task", "history").map { MainActivity.SHORTCUT_PREFIX + it }, attrs("intent", "action"))
        assertEquals(List(4) { "it.daybriefing.app.MainActivity" }, attrs("intent", "targetClass"))
        assertEquals(List(4) { "it.daybriefing.app" }, attrs("intent", "targetPackage"))
        attrs("intent", "action").forEach { assertNotNull("scorciatoia non smistata: $it", shortcutRoute(it).target) }
    }

    /** Ciò che oggi mandano notifiche (`openAppIntent`), widget (`open`) e pulsanti rapidi (`OpenAppTile`). */
    @Test fun actionsSentFromInsideTheAppOfToday() {
        val patterns = listOf(
            Regex("""shortcut\s*=\s*"([a-z]+:?)"""),
            Regex("""\bopen\(\w+,\s*"([a-z]+:?)"""),
            Regex("""OpenAppTile\("([a-z]+:?)"\)"""),
        )
        val sent = sources.flatMap { f -> val text = f.readText(); patterns.flatMap { p -> p.findAll(text).map { it.groupValues[1] } } }.toSet()
        assertEquals(setOf("backup", "money", "mood", "note:", "parcel:", "deadlines", "notes", "expense", "newnote"), sent)
        assertTrue("azioni mandate ma non gestite: ${sent - handled}", handled.containsAll(sent))
        sent.forEach { assertNotNull("azione mandata ma non smistata: $it", shortcutRoute(MainActivity.SHORTCUT_PREFIX + sample(it)).target) }
    }

    /** Le azioni gestite oggi (anche quelle che nessuno manda più ma che possono essere rimaste fuori dall'app). */
    @Test fun actionsHandledByTodayOfToday() {
        val expected = mapOf(
            "medicine" to ShortcutTarget.NewMedicine,
            "deadline" to ShortcutTarget.NewDeadline,
            "task" to ShortcutTarget.NewTask,
            "mood" to ShortcutTarget.Mood,
            "history" to ShortcutTarget.MedicineHistory,
            "money" to ShortcutTarget.Money,
            "deadlines" to ShortcutTarget.Deadlines,
            "notes" to ShortcutTarget.Notes,
            "expense" to ShortcutTarget.NewExpense,
            "newnote" to ShortcutTarget.NewNote,
            "backup" to ShortcutTarget.Backup,
            "note:12" to ShortcutTarget.Note(12),
            "parcel:12" to ShortcutTarget.Parcel(12),
            "today" to ShortcutTarget.Today,
            "article:12" to ShortcutTarget.Article("12"),
        )
        assertEquals(handled.map(::sample).toSet(), expected.keys)
        expected.forEach { (action, target) ->
            assertEquals(action, target, shortcutRoute(MainActivity.SHORTCUT_PREFIX + action).target)
            // Senza il prefisso è la stessa cosa (lo toglie la funzione).
            assertEquals(action, target, shortcutRoute(action).target)
        }
    }

    /**
     * Le azioni che cambiano scheda chiudono prima i pannelli aperti (`changesTab`): senza «expense» la nuova spesa
     * si apriva sotto le Impostazioni (collaudo giro 12).
     */
    @Test fun actionsThatChangeTabOfToday() {
        val changing = handled.map(::sample).filter { shortcutRoute(it).changesTab }.toSet()
        // «article:» no: i pannelli li chiude 'Oggi' solo se ritrova la notizia (revisore, 27/11/2026).
        assertEquals(setOf("money", "deadlines", "notes", "newnote", "expense", "today", "note:12", "parcel:12"), changing)
    }

    /** Come prima: un'azione sconosciuta non fa niente; «note:» con un numero illeggibile chiude i pannelli e basta. */
    @Test fun unknownOrBrokenActionsOfToday() {
        assertEquals(ShortcutRoute(changesTab = false, target = null), shortcutRoute(MainActivity.SHORTCUT_PREFIX + "todo"))
        assertEquals(ShortcutRoute(changesTab = false, target = null), shortcutRoute(""))
        assertEquals(ShortcutRoute(changesTab = true, target = null), shortcutRoute(MainActivity.SHORTCUT_PREFIX + "note:abc"))
        assertEquals(ShortcutRoute(changesTab = true, target = null), shortcutRoute(MainActivity.SHORTCUT_PREFIX + "parcel:"))
        assertEquals(ShortcutRoute(changesTab = false, target = null), shortcutRoute(MainActivity.SHORTCUT_PREFIX + "article:"))
    }

    /**
     * Tocco sul lettore nella tendina (giro 14, test 8.6, 27/11/2026): riepilogo → 'Oggi', notizia → quella notizia,
     * con il link intero (anche con «:» e «?» dentro); senza lettura l'app si apre e basta.
     */
    @Test fun readAloudTapOfToday() {
        assertEquals("today", readAloudShortcut("summary"))
        val link = "https://www.example.it/a/b?id=3&x=y:z#frag"
        assertEquals("article:$link", readAloudShortcut("news:$link"))
        assertEquals(ShortcutTarget.Article(link), shortcutRoute(MainActivity.SHORTCUT_PREFIX + readAloudShortcut("news:$link")).target)
        assertEquals(ShortcutTarget.Today, shortcutRoute(MainActivity.SHORTCUT_PREFIX + readAloudShortcut("summary")).target)
        assertEquals(null, readAloudShortcut(null))
        assertEquals(null, readAloudShortcut("news:"))
        assertEquals(null, readAloudShortcut("altro"))
    }
}
