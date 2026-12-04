package it.daybriefing.app.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import it.daybriefing.app.data.db.AppDatabase
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Chi aggiorna l'app non deve perdere dati: si crea un database delle versioni vecchie,
 * lo si migra fino all'ultima e si controlla che i dati ci siano ancora (e i nuovi campi abbiano i valori giusti).
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    private val dbName = "migration-test"

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun fromV1ToLatestKeepsDeadlines() {
        helper.createDatabase(dbName, 1).use { db ->
            db.execSQL(
                "INSERT INTO deadlines (id, title, dueEpochDay, notifyDaysBefore, repeatMonths, category, createdAt, completedAt) " +
                    "VALUES (1, 'Bollo', 20500, 7, 12, 'CAR_TAX', 0, NULL)",
            )
        }
        helper.runMigrationsAndValidate(dbName, LATEST, true).use { db ->
            db.query("SELECT title, repeatMonths, repeatDays, calendarEventId FROM deadlines").use { c ->
                c.moveToFirst()
                assertEquals("Bollo", c.getString(0))
                assertEquals(12, c.getInt(1))
                assertEquals(0, c.getInt(2)) // nuovo campo: nessuna ripetizione in giorni
                assertEquals(true, c.isNull(3))
            }
        }
    }

    @Test
    fun fromV5ToLatestKeepsMedicinesAndHistory() {
        helper.createDatabase(dbName, 5).use { db ->
            db.execSQL(
                "INSERT INTO medicines (id, name, dose, times, weekdaysMask, pillsLeft, pillsPerDose, remind, createdAt) " +
                    "VALUES (1, 'Vitamina D', '1 cp', '480,1200', 127, 30, 1, 1, 0)",
            )
            db.execSQL("INSERT INTO medicine_intakes (medicineId, epochDay, minuteOfDay, takenAt) VALUES (1, 20500, 480, 0)")
            db.execSQL("INSERT INTO tasks (id, title, weekdaysMask, position, createdEpochDay) VALUES (1, 'Acqua', 127, 0, 20500)")
        }
        helper.runMigrationsAndValidate(dbName, LATEST, true).use { db ->
            db.query("SELECT name, times, everyDays, asNeeded, endEpochDay, stockAlerted FROM medicines").use { c ->
                c.moveToFirst()
                assertEquals("Vitamina D", c.getString(0))
                assertEquals("480,1200", c.getString(1))
                assertEquals(1, c.getInt(2)) // ogni giorno
                assertEquals(0, c.getInt(3)) // non al bisogno
                assertEquals(true, c.isNull(4)) // senza fine
                assertEquals(0, c.getInt(5))
            }
            db.query("SELECT COUNT(*) FROM medicine_intakes").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
            db.query("SELECT COUNT(*) FROM tasks").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
            db.query("SELECT COUNT(*) FROM deadline_done").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
            db.query("SELECT COUNT(*) FROM birthdays").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        }
    }

    private companion object {
        const val LATEST = 7
    }
}
