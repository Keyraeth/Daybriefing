package it.daybriefing.app.data.notes

import it.daybriefing.app.data.db.NoteEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Aprire una nota e chiuderla senza cambiare niente non la segna come modificata (scelta dell'utente del 21/11/2026):
 * prima l'uscita dall'editor la salvava sempre con l'ora attuale e la nota saliva in cima a «Modificate di recente».
 */
class NoteUpdatedAtTest {

    private val saved = NoteEntity(
        id = 7, title = "Vocale C", html = "<p>Comprare il pane</p>", plain = "Comprare il pane",
        tags = "casa", pinned = true, createdAt = 100, updatedAt = 1_000,
    )

    @Test fun sameContentKeepsTheOldTime() {
        val again = saved.copy(updatedAt = 5_000)
        assertEquals(1_000L, NotesRepository.withUpdatedAt(saved, again).updatedAt)
    }

    @Test fun anyChangeTakesTheNewTime() {
        listOf(
            saved.copy(title = "Vocale D"),
            saved.copy(html = "<p>Comprare il latte</p>", plain = "Comprare il latte"),
            saved.copy(folderId = 3),
            saved.copy(pinned = false),
            saved.copy(remindAt = 9_000),
            saved.copy(color = 0xFF00FF00.toInt()),
        ).forEach { changed ->
            val now = changed.copy(updatedAt = 5_000)
            assertEquals(5_000L, NotesRepository.withUpdatedAt(saved, now).updatedAt)
        }
    }

    @Test fun noteNotInTheDatabaseTakesTheNewTime() {
        assertEquals(5_000L, NotesRepository.withUpdatedAt(null, saved.copy(updatedAt = 5_000)).updatedAt)
    }
}
