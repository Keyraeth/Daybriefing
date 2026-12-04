package it.daybriefing.app.data

import it.daybriefing.app.data.settings.BackupFrequency
import it.daybriefing.app.data.settings.BackupPrefs
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupPrefsTest {
    private val day = 86_400_000L
    private val now = 100 * day

    @Test
    fun offOrWithoutFolderNeverRuns() {
        assertFalse(BackupPrefs(BackupFrequency.OFF, "content://x").isDue(now))
        assertFalse(BackupPrefs(BackupFrequency.DAILY, null).isDue(now))
    }

    @Test
    fun firstBackupRunsImmediately() {
        assertTrue(BackupPrefs(BackupFrequency.WEEKLY, "content://x").isDue(now))
    }

    @Test
    fun respectsFrequencyWithSmallTolerance() {
        val weekly = BackupPrefs(BackupFrequency.WEEKLY, "content://x", lastAt = now - 6 * day)
        assertFalse(weekly.isDue(now))
        assertTrue(weekly.copy(lastAt = now - 7 * day + 3_600_000L).isDue(now)) // il lavoro giornaliero può slittare di qualche ora
        assertTrue(BackupPrefs(BackupFrequency.DAILY, "content://x", lastAt = now - day).isDue(now))
    }
}
