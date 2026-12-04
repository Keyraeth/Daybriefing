package it.daybriefing.app.health

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import it.daybriefing.app.AppContainer
import it.daybriefing.app.dashboard.DashboardEvent
import it.daybriefing.app.data.Failures
import it.daybriefing.app.data.health.CycleDay
import it.daybriefing.app.data.health.CycleFileReader
import it.daybriefing.app.data.health.CycleImportPlan
import it.daybriefing.app.data.health.CycleReport
import it.daybriefing.app.data.health.Mood
import it.daybriefing.app.data.health.Period
import it.daybriefing.app.data.health.SimpleDesignPc
import it.daybriefing.app.data.medicines.MedicineActions
import it.daybriefing.app.data.medicines.MedicineReport
import it.daybriefing.app.data.medicines.MedicineStats
import it.daybriefing.app.data.medicines.ReportLabels
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.model.Medicine
import it.daybriefing.app.notifications.MedicineAlarms
import it.daybriefing.app.notifications.MoodReminder
import it.daybriefing.app.R
import it.daybriefing.app.ui.Outcome
import it.daybriefing.app.widget.WidgetUpdates
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** File del ciclo letto ([parsed]) e cosa aggiungerebbe ([plan]), in attesa che l'utente confermi. */
data class PendingCycleImport(val parsed: SimpleDesignPc.Parsed, val plan: CycleImportPlan)

/** Resoconto del ciclo: ultimi [months] mesi (0 = tutto), PDF o CSV, con o senza rapporti e masturbazione. */
data class CycleExportChoice(val months: Int, val pdf: Boolean, val withIntimacy: Boolean)

/**
 * Comandi di medicine, umore e ciclo che non leggono lo stato di 'Oggi': salvataggi, scelte di umore e ciclo,
 * importazione e resoconti, «Presa ora», correzioni dallo Storico dosi (consolidamento, capitolo 8: prima erano in
 * `DashboardViewModel`, con lo stesso codice). Le azioni sul giorno che si vede in 'Oggi' (`toggleDose`, `pickMood`,
 * `startPeriod`, `endPeriod`) restano in `DashboardViewModel`, che ha quel giorno. Gli esiti sono [DashboardEvent] su
 * [events]: `DashboardScreen` li raccoglie insieme agli altri in **un solo** raccoglitore (`merge`).
 */
class HealthViewModel(private val c: AppContainer) : ViewModel() {

    private val _events = Channel<DashboardEvent>(Channel.BUFFERED)
    val events: Flow<DashboardEvent> = _events.receiveAsFlow()
    // Importazione del ciclo in attesa di conferma: qui per lo stesso motivo del ripristino (selettore e blocco).
    private val _pendingCycleImport = MutableStateFlow<PendingCycleImport?>(null)
    val pendingCycleImport: StateFlow<PendingCycleImport?> = _pendingCycleImport.asStateFlow()

    // ---------------- Umore e ciclo ----------------

    fun saveMood(m: Mood) {
        viewModelScope.launch {
            c.health.saveMood(m)
            MoodReminder.dismiss(c.appContext)
        }
    }

    fun setMoodEnabled(on: Boolean) {
        viewModelScope.launch {
            c.health.setMoodEnabled(on)
            MoodReminder.schedule(c.appContext)
        }
    }

    fun setMoodReminder(on: Boolean, minute: Int) {
        viewModelScope.launch {
            c.health.setMoodReminder(on, minute)
            MoodReminder.schedule(c.appContext)
        }
    }

    fun setCycleEnabled(on: Boolean) { viewModelScope.launch { c.health.setCycleEnabled(on) } }
    fun savePeriod(p: Period) { viewModelScope.launch { c.health.savePeriod(p) } }
    fun deletePeriod(id: Long) { viewModelScope.launch { c.health.deletePeriod(id) } }
    /** Diario di un giorno del ciclo; vuoto = si toglie. Finisce anche se si esce subito dopo «Salva». */
    fun saveCycleDay(d: CycleDay) { viewModelScope.launch(NonCancellable) { c.health.saveCycleDay(d) } }

    /**
     * Legge il file del ciclo scelto dall'utente e prepara l'anteprima ([pendingCycleImport]); niente si salva prima
     * della conferma. Gira qui e non nella schermata: al ritorno dal selettore, con il blocco dell'app, la schermata
     * può sparire (metodo, «Lavoro lanciato dalla schermata al ritorno da un'altra app»).
     */
    fun readCycleImport(uri: Uri) {
        viewModelScope.launch {
            try {
                val parsed = CycleFileReader.readPc(c.appContext, uri)
                _pendingCycleImport.value = PendingCycleImport(parsed, c.health.importPlan(parsed))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Mai il contenuto nel registro: sono dati di salute. Solo il tipo di errore.
                Failures.log("Ciclo da un'altra app non importato", e, onlyType = true)
                _events.send(DashboardEvent.Message(Outcome(R.string.cycle_import_failed)))
            } catch (e: OutOfMemoryError) {
                // Un `.pc` rovinato e molto grande: meglio un messaggio che l'app chiusa.
                Failures.log("Ciclo da un'altra app non importato", e, onlyType = true)
                _events.send(DashboardEvent.Message(Outcome(R.string.cycle_import_failed)))
            }
        }
    }

    fun dismissCycleImport() { _pendingCycleImport.value = null }

    /**
     * Scrive il resoconto del ciclo nel file [uri] scelto dall'utente. Gira qui e non nella schermata, come il backup
     * (selettore e blocco dell'app); cominciato, va fino in fondo. La scelta arriva dalla schermata (`rememberSaveable`)
     * e i dati si leggono dal database, non dallo stato: se Android ha chiuso l'app mentre l'utente era nel selettore,
     * lo stato al ritorno è ancora vuoto (revisione della tappa 4: restava un file vuoto senza messaggio).
     */
    fun exportCycleReport(uri: Uri, choice: CycleExportChoice) {
        viewModelScope.launch {
            val ok = withContext(NonCancellable) {
                runLogged("Resoconto del ciclo non scritto", onlyType = true) {
                    val today = LocalDate.now()
                    val periods = c.health.periods.first().filter { !it.start.isAfter(today) }
                    val days = c.health.cycleDays.first()
                    val from = if (choice.months != 0) today.minusMonths(choice.months.toLong()).plusDays(1) else {
                        // «Tutto»: dal primo giorno che compare davvero nel resoconto (senza i rapporti, un giorno
                        // che aveva solo quelli non c'è e non deve spostare la data d'inizio).
                        val all = CycleReport.dayRows(periods, days, LocalDate.of(1900, 1, 1), today, choice.withIntimacy)
                        (all.map { it.date } + periods.map { it.start }).minOrNull() ?: today
                    }
                    val cycles = CycleReport.cycles(periods, from, today)
                    val rows = CycleReport.dayRows(periods, days, from, today, choice.withIntimacy)
                    val labels = cycleReportLabels(c.appContext.resources, from, today, CycleReport.summary(cycles))
                    if (choice.pdf) CycleReport.writePdf(c.appContext, uri, cycles, rows, labels)
                    else CycleReport.writeCsv(c.appContext, uri, rows, labels, choice.withIntimacy)
                }.isSuccess
            }
            _events.send(DashboardEvent.Message(Outcome(if (ok) R.string.report_saved else R.string.report_failed)))
        }
    }

    /**
     * Scrive il resoconto delle Medicine per il medico nel file [uri]: ultimi [days] giorni (0 = tutto), della sola
     * medicina [medicineId] (null = tutte), PDF o CSV. Come il resoconto del ciclo gira qui e legge dal database.
     * Prima girava nella schermata (revisione, punto 80): con il blocco dell'app, al ritorno dal selettore la schermata
     * usciva di scena a scrittura cominciata, il file veniva scritto lo stesso ma l'annullamento contava come errore
     * e compariva «Resoconto non riuscito». L'esito è la striscia in basso, anche nel pannello dello Storico (`AppMessagesHost`;
     * fino al 24/11/2026 era un Toast).
     */
    fun exportMedicineReport(uri: Uri, days: Int, medicineId: Long?, pdf: Boolean) {
        viewModelScope.launch {
            val ok = withContext(NonCancellable) {
                runLogged("Resoconto delle medicine non scritto", onlyType = true) {
                    val today = LocalDate.now()
                    val all = c.medicines.withDeleted.first()
                    val intakes = c.medicines.intakes.first()
                    val meds = all.filter { it.id == medicineId }.ifEmpty { all }
                    val firstDay = MedicineStats.compute(meds, intakes, today).firstDay
                    val from = if (days == 0) (firstDay ?: today) else today.minusDays(days - 1L).let { d -> firstDay?.let { f -> maxOf(d, f) } ?: d }
                    val rows = MedicineReport.rows(meds, intakes, from, today, LocalDateTime.now())
                    val (taken, missed, prn) = MedicineReport.summary(rows)
                    val fmt = java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM)
                    val r = c.appContext.resources
                    val labels = ReportLabels(
                        title = r.getString(R.string.report_title),
                        period = r.getString(R.string.report_period, from.format(fmt), today.format(fmt), meds.map { m -> m.name }.distinct().joinToString(", ")),
                        columns = r.getStringArray(R.array.report_columns).toList(),
                        taken = r.getString(R.string.report_taken),
                        missed = r.getString(R.string.dose_missed),
                        asNeeded = r.getString(R.string.medicine_prn),
                        pending = r.getString(R.string.dose_pending),
                        summary = r.getString(R.string.report_summary, taken, missed, prn),
                        footer = r.getString(R.string.report_footer),
                    )
                    if (pdf) MedicineReport.writePdf(c.appContext, uri, rows, labels)
                    else MedicineReport.writeCsv(c.appContext, uri, rows, labels)
                }.isSuccess
            }
            _events.send(DashboardEvent.Message(Outcome(if (ok) R.string.report_saved else R.string.report_failed)))
        }
    }

    /** Importa il file in attesa; cominciata, l'importazione va fino in fondo anche se si esce dall'app. */
    fun confirmCycleImport() {
        val pending = _pendingCycleImport.value ?: return
        _pendingCycleImport.value = null
        viewModelScope.launch {
            val r = withContext(NonCancellable) { runLogged("Ciclo da un'altra app non salvato", onlyType = true) { c.health.importCycle(pending.parsed) } }
            _events.send(
                r.fold(
                    { plan -> DashboardEvent.Message(Outcome(R.string.cycle_import_done, listOf(plan.periods.size, plan.days.size))) },
                    { DashboardEvent.Message(Outcome(R.string.cycle_import_failed)) },
                ),
            )
        }
    }

    // ---------------- Medicine ----------------

    /** Correzione dallo storico: segna o annulla una dose di un giorno qualsiasi (non futuro). */
    fun setIntake(medicineId: Long, date: LocalDate, time: LocalTime, taken: Boolean) {
        // La data dell'app (`container.today`), come lo Storico: con l'orologio, nel mezzo minuto dopo mezzanotte la dose
        // di ieri segnata dallo Storico non toglieva la sua notifica (revisione, punto 102).
        // Il limite «niente dosi future» vale solo per segnare: «Annulla» di «Presa ora» arriva con la data dell'orologio,
        // che in quel mezzo minuto è già domani per l'app, e deve togliere la dose lo stesso.
        val today = c.today.date.value
        if (taken && date.isAfter(today)) return
        viewModelScope.launch {
            if (taken) {
                MedicineActions.markTaken(c.appContext, medicineId, date, time, dismissNotification = date == today)
            } else {
                c.medicines.unmarkTaken(medicineId, date, time)
            }
        }
    }

    /** Medicina al bisogno: "Presa ora". */
    fun takeAsNeeded(m: Medicine) {
        viewModelScope.launch {
            val at = c.medicines.markTakenNow(m.id) ?: return@launch
            MedicineAlarms.checkStock(c.appContext, m.id)
            _events.send(DashboardEvent.AsNeededTaken(m, at))
        }
    }

    fun saveMedicine(m: Medicine) {
        viewModelScope.launch {
            val before = if (m.id != 0L) c.medicines.get(m.id) else null
            val id = c.medicines.save(m)
            val after = c.medicines.get(id)
            // Gli allarmi sono numerati con id e orario: si spengono quelli della terapia vecchia (cambio di piano, id
            // nuovo) o degli orari tolti (stesso id), poi si programmano gli orari attuali.
            if (before != null) MedicineAlarms.cancel(c.appContext, before.id, MedicineAlarms.timesToTurnOff(before, after))
            after?.let { MedicineAlarms.schedule(c.appContext, it) }
            WidgetUpdates.request(c.appContext)
        }
    }

    fun deleteMedicine(m: Medicine) {
        viewModelScope.launch {
            MedicineAlarms.cancel(c.appContext, m)
            c.medicines.delete(m.id)
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as DaybriefingApp
                HealthViewModel(app.container)
            }
        }
    }
}
