package it.daybriefing.app.data.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Note vocali citate dalle note (revisione del 17/11/2026, parte 3, punto 14): nel backup vanno solo queste, e dopo
 * un ripristino delle Note si cancellano le altre (prima restavano quelle delle note sostituite, in ogni backup).
 */
class NoteAudioNamesTest {

    @Test fun namesOfAllClipsInAllNotes() {
        val columns = listOf(
            """[{"file":"voice-a.m4a","durationMs":1000,"createdAt":1},{"file":"voice-b.m4a","durationMs":2000}]""",
            "",
            """[{"file":"voice-c.m4a","durationMs":500,"createdAt":3,"altro":"campo futuro"}]""",
        )
        assertEquals(setOf("voice-a.m4a", "voice-b.m4a", "voice-c.m4a"), NotesRepository.audioNames(columns))
    }

    @Test fun noNotesOrNoClipsMeansNoFiles() {
        assertEquals(emptySet<String>(), NotesRepository.audioNames(emptyList()))
        assertEquals(emptySet<String>(), NotesRepository.audioNames(listOf("", "  ", "[]")))
    }

    @Test fun onlyTheFileNameCounts() {
        // Come al ripristino (solo il nome, niente percorsi).
        assertEquals(setOf("voice-x.m4a"), NotesRepository.audioNames(listOf("""[{"file":"../voice-x.m4a","durationMs":1}]""")))
    }

    @Test fun unreadableNoteMeansUnknown() {
        // Una nota che non si legge: non si sa quali file usa, quindi niente va scartato.
        assertNull(NotesRepository.audioNames(listOf("""[{"file":"voice-a.m4a","durationMs":1}]""", "{rotto")))
    }
}
