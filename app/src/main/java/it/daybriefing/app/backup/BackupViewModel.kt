package it.daybriefing.app.backup

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.google.android.gms.common.api.ApiException
import it.daybriefing.app.AppContainer
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.DashboardEvent
import it.daybriefing.app.data.Failures
import it.daybriefing.app.data.backup.AutoBackup
import it.daybriefing.app.data.backup.BackupFile
import it.daybriefing.app.data.backup.BackupPart
import it.daybriefing.app.data.backup.DriveBackup
import it.daybriefing.app.data.backup.DriveFile
import it.daybriefing.app.data.backup.RestoreReport
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.data.settings.BackupDestination
import it.daybriefing.app.data.settings.BackupFrequency
import it.daybriefing.app.data.settings.BackupMode
import it.daybriefing.app.notifications.Reschedule
import it.daybriefing.app.notifications.RescheduleCause
import androidx.work.WorkInfo
import androidx.work.WorkManager
import it.daybriefing.app.data.backup.AutoBackupWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Backup letto (da file o da Drive) in attesa che l'utente scelga cosa ripristinare; [fromDrive] per il messaggio finale. */
data class PendingRestore(val file: BackupFile, val fromDrive: Boolean)

/** Backup su Drive tra cui scegliere, con il [token] per scaricarli e quello che si sta scaricando ([loadingId]). */
data class DriveChoices(val token: String, val files: List<DriveFile>, val loadingId: String? = null)

/** Schermata di consenso di Google da aprire per Drive; [restore] = dopo il consenso si mostra l'elenco dei backup. */
data class DriveConsent(val intent: PendingIntent, val restore: Boolean)

/**
 * Messaggio per un backup di Drive scaricato ma non letto ([BackupViewModel.pickDriveBackup]). Un file rovinato (errori
 * di lettura: JSON, versione, nessun elenco delle parti, tutti `IllegalArgumentException`) è «File non valido», come dal
 * selettore dei file; «Google Drive non è disponibile» resta per la rete e Drive (`IOException`). Prima era «File non
 * valido» solo un file senza l'elenco delle parti, e gli altri errori di lettura mostravano il testo tecnico
 * dell'errore, che può contenere un pezzo del file (revisione, punto 95; scelta dell'utente del 25/11/2026).
 */
internal fun driveReadFailure(e: Throwable): DashboardEvent.BackupMessage =
    if (e is IllegalArgumentException) DashboardEvent.BackupMessage(R.string.backup_import_failed, toast = true)
    else DashboardEvent.BackupMessage(R.string.drive_error, listOf(e.message ?: ""), toast = true)

/**
 * Backup e ripristino, Google Drive e scelte del backup automatico (consolidamento, capitolo 8: prima erano in
 * `DashboardViewModel`). Il lavoro gira qui e non nella schermata: con il blocco dell'app, al ritorno dal selettore dei
 * file o dal consenso di Google `DashboardScreen` può uscire di scena (metodo, «Lavoro lanciato dalla schermata al
 * ritorno da un'altra app»). Gli esiti sono [DashboardEvent.BackupMessage] su [events]: `DashboardScreen` li raccoglie
 * insieme agli altri eventi di 'Oggi' in **un solo** raccoglitore (due raccoglitori di un canale se lo dividerebbero).
 */
class BackupViewModel(private val c: AppContainer) : ViewModel() {

    private val _events = Channel<DashboardEvent.BackupMessage>(Channel.BUFFERED)
    val events: Flow<DashboardEvent.BackupMessage> = _events.receiveAsFlow()
    // Ripristino in corso di scelta: qui e non nella schermata, che con il blocco dell'app può sparire e tornare.
    private val _pendingRestore = MutableStateFlow<PendingRestore?>(null)
    val pendingRestore: StateFlow<PendingRestore?> = _pendingRestore.asStateFlow()
    private val _driveChoices = MutableStateFlow<DriveChoices?>(null)
    val driveChoices: StateFlow<DriveChoices?> = _driveChoices.asStateFlow()
    private val _driveConsent = MutableStateFlow<DriveConsent?>(null)
    val driveConsent: StateFlow<DriveConsent?> = _driveConsent.asStateFlow()

    /**
     * Prima configurazione finita (null = non ancora letta): decide se un esito è un Toast (la prima configurazione non
     * ha la striscia in basso) e se un ripristino la chiude. Raccolta dalla nascita del ViewModel, come faceva lo stato di
     * 'Oggi' quando il backup stava in `DashboardViewModel`.
     */
    private var onboardingDone: Boolean? = null

    init {
        viewModelScope.launch { c.settings.onboardingDone.collect { onboardingDone = it } }
    }

    // ---------------- Backup ----------------

    /**
     * Esporta le [parts] scelte (null = backup completo, con la salute solo se l'utente la include) e manda l'esito.
     * Nel ViewModel: lanciato dalla schermata, il lavoro si fermava a metà se l'app si bloccava al ritorno dal selettore.
     */
    fun exportBackup(uri: Uri, parts: Set<BackupPart>? = null) {
        viewModelScope.launch {
            val auto = c.settings.backupNow().parts
            val chosen = parts ?: auto
            // Cominciata, la scrittura va fino in fondo anche se si esce dall'app (come resoconti ed esportazioni):
            // annullata a metà lascerebbe un file tagliato.
            val r = withContext(NonCancellable) {
                runLogged("Backup non scritto") { c.backup.exportParts(uri, chosen) }
                    .onSuccess {
                        // Un backup fatto a mano con almeno le parti del backup automatico: il promemoria riparte dal prossimo periodo.
                        if (chosen.containsAll(auto)) {
                            c.settings.setBackupResult(System.currentTimeMillis(), failed = false)
                            AutoBackup.dismissReminder(c.appContext)
                        }
                    }
            }
            _events.send(DashboardEvent.BackupMessage(if (r.isSuccess) R.string.backup_exported else R.string.backup_export_failed))
        }
    }

    // ---------------- Backup automatico (scelte dell'utente) ----------------

    fun setBackupFrequency(f: BackupFrequency) {
        viewModelScope.launch { c.settings.setBackupFrequency(f) }
    }

    /** Cartella scelta con il selettore di sistema: il permesso va reso persistente. */
    fun setBackupFolder(uri: Uri) {
        viewModelScope.launch {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            val resolver = c.appContext.contentResolver
            runLogged("Permesso della cartella del backup non tenuto") { resolver.takePersistableUriPermission(uri, flags) }
            // La cartella precedente non serve più.
            c.settings.backupNow().folderUri?.takeIf { it != uri.toString() }?.let { old ->
                runLogged("Permesso della cartella di prima non lasciato") { resolver.releasePersistableUriPermission(old.toUri(), flags) }
            }
            c.settings.setBackupFolder(uri.toString())
            c.settings.setBackupDestination(BackupDestination.FOLDER)
            AutoBackup.runNow(c.appContext)
        }
    }

    fun setBackupIncludeMedicines(on: Boolean) {
        viewModelScope.launch { c.settings.setBackupIncludeMedicines(on) }
    }

    fun setBackupParts(parts: Set<BackupPart>) {
        viewModelScope.launch { c.settings.setBackupParts(parts) }
    }

    private var nowWatch: Job? = null

    /**
     * «Esegui ora»: il backup gira in sottofondo e, quando finisce, l'esito arriva come striscia («Backup salvato» o
     * «Backup non riuscito»), se l'app è aperta. Prima si vedeva solo «Backup avviato» e l'esito solo nella riga
     * «Ultimo backup» (richiesta dell'utente, giro 14, test 18.2, 27/11/2026). L'esito è quello che il lavoro ha appena
     * scritto ([AutoBackupWorker] lo salva prima di finire). Un lavoro fermato da Android o sostituito da un altro
     * «Esegui ora» non dice niente: lo dice quello nuovo.
     */
    fun runBackupNow() {
        val id = AutoBackup.runNow(c.appContext)
        nowWatch?.cancel()
        nowWatch = viewModelScope.launch {
            val info = WorkManager.getInstance(c.appContext).getWorkInfoByIdFlow(id).first { it?.state?.isFinished == true }
            if (info?.state != WorkInfo.State.SUCCEEDED) return@launch
            val failed = c.settings.backupNow().lastFailed
            _events.send(DashboardEvent.BackupMessage(if (failed) R.string.backup_export_failed else R.string.backup_exported))
        }
    }

    fun setBackupMode(m: BackupMode) { viewModelScope.launch { c.settings.setBackupMode(m) } }
    fun setBackupDestination(d: BackupDestination) {
        viewModelScope.launch { c.settings.setBackupDestination(d) }
    }

    // ---------------- Google Drive ----------------

    /**
     * Collega Drive e, con [restore], mostra poi l'elenco dei backup. Gira qui e non nello `scope` di
     * `DashboardScreen` (collaudo giro 12): con il blocco dell'app, uscendo subito dopo «Ripristina da Google Drive»
     * e tornando dopo il tempo di blocco, la schermata spariva e la richiesta si perdeva (Impostazioni senza elenco);
     * e la schermata di consenso di Google, aperta con l'app in sottofondo, Android non la mostra. Se serve il
     * consenso, resta in [driveConsent] finché la schermata, visibile e sbloccata, non lo apre.
     */
    fun linkDrive(restore: Boolean) {
        viewModelScope.launch {
            val auth = try {
                DriveBackup.authorize(c.appContext)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Failures.log("Google Drive non autorizzato", e)
                // Codice 10 = l'app non è ancora registrata nella Google Cloud Console (configurazione dello sviluppatore).
                val message = if ((e as? ApiException)?.statusCode == 10) DashboardEvent.BackupMessage(R.string.drive_not_configured, toast = true)
                else DashboardEvent.BackupMessage(R.string.drive_error, listOf(e.message ?: e.javaClass.simpleName), toast = true)
                _events.send(message)
                return@launch
            }
            when (auth) {
                is DriveBackup.Auth.Granted -> onDriveGranted(auth, restore)
                is DriveBackup.Auth.NeedsConsent -> _driveConsent.value = DriveConsent(auth.intent, restore)
            }
        }
    }

    /** La schermata ha aperto il consenso di Google chiesto da [linkDrive]: non va riaperto. */
    fun driveConsentLaunched() { _driveConsent.value = null }

    /** Autorizzazione data (subito o dopo il consenso): Drive collegato e, se era un ripristino, l'elenco dei backup. */
    fun onDriveGranted(auth: DriveBackup.Auth.Granted, restore: Boolean) {
        // L'account resta collegato in ogni caso: i prossimi backup potranno andare su Drive.
        onDriveLinked(auth)
        if (restore) loadDriveBackups(auth.token)
    }

    fun driveConsentResult(data: Intent?): Result<DriveBackup.Auth> =
        runCatching { DriveBackup.fromConsent(c.appContext, data) }

    /** Drive collegato: d'ora in poi i backup vanno lì. */
    fun onDriveLinked(auth: DriveBackup.Auth.Granted) {
        viewModelScope.launch {
            c.settings.setDriveAccount(auth.email ?: "Google Drive")
            c.settings.setBackupDestination(BackupDestination.DRIVE)
        }
    }

    fun unlinkDrive() {
        viewModelScope.launch {
            c.settings.setDriveAccount(null)
            c.settings.setBackupDestination(BackupDestination.FOLDER)
        }
    }

    /** I backup su Drive, dal più recente: l'elenco tra cui scegliere ([driveChoices]) o un messaggio. */
    fun loadDriveBackups(token: String) {
        viewModelScope.launch {
            runLogged("Elenco dei backup di Google Drive non letto") { DriveBackup.list(token) }
                .onSuccess { files ->
                    if (files.isEmpty()) _events.send(DashboardEvent.BackupMessage(R.string.drive_no_backup, toast = true))
                    else _driveChoices.value = DriveChoices(token, files)
                }
                .onFailure { e -> _events.send(DashboardEvent.BackupMessage(R.string.drive_error, listOf(e.message ?: ""), toast = true)) }
        }
    }

    /** Scarica e legge il backup [id] di Drive, senza ripristinarlo: prima l'utente sceglie cosa ([pendingRestore]). */
    fun pickDriveBackup(id: String) {
        val choices = _driveChoices.value ?: return
        if (choices.loadingId != null) return
        _driveChoices.value = choices.copy(loadingId = id)
        viewModelScope.launch {
            // Solo il tipo di errore: la lettura di un file rovinato riporta un pezzo del suo testo, con i dati.
            runLogged("Backup di Google Drive non letto", onlyType = true) { c.backup.readFromDrive(choices.token, id) }
                .onSuccess { b ->
                    _driveChoices.value = null
                    _pendingRestore.value = PendingRestore(b, fromDrive = true)
                }
                .onFailure { e ->
                    _driveChoices.update { it?.copy(loadingId = null) }
                    _events.send(driveReadFailure(e))
                }
        }
    }

    /** Elenco di Drive chiuso (non mentre un backup si sta scaricando). */
    fun dismissDriveChoices() {
        _driveChoices.update { if (it?.loadingId == null) null else it }
    }

    /** Legge un file di backup, senza ripristinarlo: prima l'utente sceglie cosa ([pendingRestore]). */
    fun readBackup(uri: Uri) {
        // Toast solo dalla prima configurazione, che non ha la striscia in basso; dalle Impostazioni la striscia (scelta
        // dell'utente del 24/11/2026, capitolo 3 del consolidamento: prima sempre Toast).
        val onboarding = onboardingDone == false
        viewModelScope.launch {
            // Solo il tipo di errore: la lettura di un file rovinato riporta un pezzo del suo testo, con i dati.
            runLogged("Backup non letto", onlyType = true) { c.backup.read(uri) }
                .onSuccess { f -> _pendingRestore.value = PendingRestore(f, fromDrive = false) }
                .onFailure { _events.send(DashboardEvent.BackupMessage(R.string.backup_import_failed, toast = onboarding)) }
        }
    }

    fun dismissRestore() { _pendingRestore.value = null }

    /**
     * Ripristina dal backup in attesa solo le [parts] scelte e manda l'esito. Dalla prima pagina, riuscito il
     * ripristino, si salta la configurazione. Un ripristino cominciato si porta a termine (file, impostazioni,
     * promemoria e fine della configurazione compresi) anche se nel frattempo si esce dall'app con «indietro»: a metà
     * lascerebbe i dati spaiati. Non basta se è Android a chiudere il processo.
     *
     * [refreshToday] riallinea 'Oggi' ai dati nuovi (meteo, notizie, compleanni: `DashboardViewModel.refreshAfterRestore`).
     * Arriva qui da chi ripristina e gira dentro il ripristino, come quando il backup stava in `DashboardViewModel`: non
     * con un evento alla schermata, che con il blocco dell'app può non esserci.
     */
    fun restoreBackup(parts: Set<BackupPart>, refreshToday: () -> Unit) {
        val pending = _pendingRestore.value ?: return
        _pendingRestore.value = null
        val onboarding = onboardingDone == false
        viewModelScope.launch {
            val r: Result<RestoreReport> = withContext(NonCancellable) {
                runLogged("Ripristino non riuscito", onlyType = true) { c.backup.restore(pending.file, parts).also { afterRestore(parts, refreshToday) } }
                    .also { if (onboarding && it.isSuccess) finishAfterRestore() }
            }
            val message = r.fold(
                { report ->
                    if (pending.fromDrive) DashboardEvent.BackupMessage(R.string.drive_restored, toast = true, missing = report)
                    else restoredMessage(parts) { c.appContext.getString(it) }
                        .let { o -> DashboardEvent.BackupMessage(o.res, o.args, toast = onboarding, missing = report, quantity = o.quantity) }
                },
                { DashboardEvent.BackupMessage(R.string.backup_import_failed, toast = onboarding || pending.fromDrive) },
            )
            _events.send(message)
        }
    }

    /** Dopo un ripristino: allarmi, lavori giornalieri, meteo e notizie riallineati ai nuovi dati. */
    private suspend fun afterRestore(parts: Set<BackupPart>, refreshToday: () -> Unit) {
        // Sveglie e lavori come all'avvio e al riavvio (`Reschedule`); i promemoria delle note già passati del backup
        // si tolgono senza avvisare solo se le Note sono tra le parti ripristinate (scelta dell'utente del 18/11/2026).
        Reschedule.after(c.appContext, RescheduleCause.RESTORE, notesRestored = BackupPart.NOTES in parts)
        refreshToday()
    }

    /** Ripristino dalla prima pagina: la configurazione non serve più, si va alla scheda Oggi. */
    private suspend fun finishAfterRestore() {
        c.settings.setPermissionAsked()
        c.settings.setOnboardingDone()
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as DaybriefingApp
                BackupViewModel(app.container)
            }
        }
    }
}
