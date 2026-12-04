package it.daybriefing.app.data.backup

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Rete del consolidamento (capitolo 1, 24/11/2026): una tabella nuova del database che nessuno lega al backup è una
 * dimenticanza silenziosa (il ripristino non la svuota e non la riempie). Il test legge l'ultimo schema esportato da
 * Room in `app/schemas/` (i test girano nella cartella `app`, come `ContentFilterTest` con gli asset).
 */
class BackupTablesTest {

    /**
     * Tabelle dello schema che non stanno in nessuna [BackupPart.tables], ognuna con il suo perché
     * (docs/aree/backup.md). Una tabella nuova va in una parte del backup oppure qui, con il motivo.
     */
    private val outsideTables = mapOf(
        // Diario del ciclo: entra nel backup con la parte Ciclo (`BackupFile.cycleDays`), ma si svuota e si riempie in
        // `restore` solo se il file ha il campo: un backup di prima (campo null) altrimenti cancellerebbe il diario.
        "cycle_days" to "parte Ciclo, svuotata solo se il file ha il diario",
    )

    private fun latestSchema(): Pair<Int, Set<String>> {
        val dir = File("schemas/it.daybriefing.app.data.db.AppDatabase")
        assertTrue("cartella degli schemi non trovata: ${dir.absolutePath}", dir.isDirectory)
        val latest = dir.listFiles().orEmpty().filter { it.extension == "json" }.maxBy { it.nameWithoutExtension.toInt() }
        val database = Json.parseToJsonElement(latest.readText()).jsonObject.getValue("database").jsonObject
        val version = database.getValue("version").jsonPrimitive.content.toInt()
        val tables = database.getValue("entities").jsonArray.map { it.jsonObject.getValue("tableName").jsonPrimitive.content }.toSet()
        assertEquals("il nome del file e la versione dentro lo schema devono coincidere", latest.nameWithoutExtension.toInt(), version)
        return version to tables
    }

    @Test fun everyTableOfTheLatestSchemaIsInTheBackupOrDeclaredOutside() {
        val (version, tables) = latestSchema()
        val inParts = BackupPart.entries.flatMap { BackupPart.tables(it) }.toSet()
        val forgotten = tables - inParts - outsideTables.keys
        assertTrue("schema $version: tabelle né in BackupPart.tables() né in outsideTables: $forgotten", forgotten.isEmpty())
    }

    @Test fun backupPartsAndTheOutsideListNameOnlyRealTables() {
        val (version, tables) = latestSchema()
        val inParts = BackupPart.entries.flatMap { BackupPart.tables(it) }.toSet()
        // Un nome sbagliato in tables() farebbe fallire il ripristino (DELETE su una tabella che non c'è).
        assertTrue("schema $version: tabelle in BackupPart.tables() che non esistono: ${inParts - tables}", (inParts - tables).isEmpty())
        assertTrue("tabelle in outsideTables che non esistono: ${outsideTables.keys - tables}", (outsideTables.keys - tables).isEmpty())
        assertTrue("una tabella non può stare sia in una parte sia fuori", (inParts intersect outsideTables.keys).isEmpty())
    }
}
