package it.daybriefing.app.health

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import it.daybriefing.app.R
import java.time.LocalDate

/**
 * Selettori del ciclo: file da importare da un'altra app e dove salvare il resoconto (consolidamento, capitolo 8:
 * prima in `DashboardScreen`, con lo stesso codice). Lettura, anteprima e scrittura girano in [HealthViewModel]; qui
 * restano i selettori e le scelte fatte prima di aprirli, in `rememberSaveable` (restano anche se Android chiude l'app
 * mentre si sceglie dove salvare).
 */
internal class CyclePickers(
    /** Ciclo da un'altra app: il file `.pc` non ha un tipo noto ad Android, quindi «qualsiasi file». */
    val chooseFile: () -> Unit,
    /** Resoconto degli ultimi `months` mesi (0 = tutto), PDF o CSV, con o senza rapporti e masturbazione. */
    val export: (months: Int, pdf: Boolean, withIntimacy: Boolean) -> Unit,
)

/** Da chiamare **sempre** e nello stesso punto di `DashboardScreen`, come `rememberBackupPickers`. */
@Composable
internal fun rememberCyclePickers(health: HealthViewModel): CyclePickers {
    val cycleImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) health.readCycleImport(uri)
    }
    // Resoconto del ciclo: le scelte fatte prima del selettore sono `rememberSaveable` (come le parti del backup:
    // restano anche se Android chiude l'app mentre si sceglie dove salvare), la scrittura gira nel ViewModel.
    var cycleExportMonths by rememberSaveable { mutableIntStateOf(12) }
    var cycleExportIntimacy by rememberSaveable { mutableStateOf(false) }
    val cyclePdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) health.exportCycleReport(uri, CycleExportChoice(cycleExportMonths, true, cycleExportIntimacy))
    }
    val cycleCsvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) health.exportCycleReport(uri, CycleExportChoice(cycleExportMonths, false, cycleExportIntimacy))
    }
    // Il nome del file dice cosa contiene, non il nome dell'app (come il resoconto delle Medicine).
    val cycleFileName = stringResource(R.string.report_file_cycle)
    return CyclePickers(
        chooseFile = { cycleImportLauncher.launch(arrayOf("*/*")) },
        export = { months, pdf, withIntimacy ->
            cycleExportMonths = months
            cycleExportIntimacy = withIntimacy
            val name = cycleFileName.format(LocalDate.now().toString())
            if (pdf) cyclePdfLauncher.launch("$name.pdf") else cycleCsvLauncher.launch("$name.csv")
        },
    )
}
