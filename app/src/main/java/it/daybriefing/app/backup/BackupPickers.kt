package it.daybriefing.app.backup

import android.app.Activity
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.daybriefing.app.R
import it.daybriefing.app.data.backup.BackupPart
import it.daybriefing.app.data.backup.DriveBackup

/**
 * Selettori del backup (dove salvarlo, quale leggere, cartella del backup automatico) e consenso di Google Drive
 * (consolidamento, capitolo 8: prima in `DashboardScreen`, con lo stesso codice). Il lavoro gira in [BackupViewModel];
 * qui restano solo i selettori e le scelte fatte prima di aprirli, in `rememberSaveable`: con il blocco dell'app la
 * schermata esce di scena mentre si è nel selettore e torna dopo lo sblocco, e Android può chiudere l'app nel frattempo.
 */
internal class BackupPickers(
    private val exportLauncher: ManagedActivityResultLauncher<String, Uri?>,
    private val importLauncher: ManagedActivityResultLauncher<Array<String>, Uri?>,
    private val folderLauncher: ManagedActivityResultLauncher<Uri?, Uri?>,
    private val setExportParts: (Set<BackupPart>?) -> Unit,
    private val startLinkDrive: (Boolean) -> Unit,
) {
    /** Sceglie dove salvare il backup delle [parts] (null = backup completo, es. dal promemoria) con il nome [fileName]. */
    fun export(parts: Set<BackupPart>?, fileName: String) {
        setExportParts(parts)
        exportLauncher.launch(fileName)
    }

    fun chooseToImport() = importLauncher.launch(arrayOf("application/json", "application/octet-stream", "text/plain", "*/*"))

    /** Cartella del backup automatico (l'utente la sceglie; potrebbe essere anche una cartella di Drive). */
    fun chooseFolder() = folderLauncher.launch(null)

    /** Collega Google Drive e, con [restore], mostra poi l'elenco dei backup. */
    fun linkDrive(restore: Boolean = false) = startLinkDrive(restore)
}

/**
 * Da chiamare **sempre** e nello stesso punto di `DashboardScreen`, prima dei suoi rami (prima configurazione o
 * 'Oggi'): un selettore registrato dentro un `if` non riceverebbe il risultato dopo che Android ha chiuso l'app
 * mentre si sceglieva il file.
 */
@Composable
internal fun rememberBackupPickers(backupVm: BackupViewModel): BackupPickers {
    val context = LocalContext.current
    // Gli esiti del consenso di Drive si mostrano con un Toast: si vede anche durante la prima configurazione.
    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    // Parti scelte nella finestra "Cosa vuoi esportare?" (null = backup completo, es. dal promemoria).
    var exportParts by rememberSaveable(stateSaver = BackupPartsSaver) { mutableStateOf<Set<BackupPart>?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) backupVm.exportBackup(uri, exportParts)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) backupVm.readBackup(uri)
    }
    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) backupVm.setBackupFolder(uri)
    }
    // Google Drive: l'autorizzazione gira nel ViewModel (`backupVm.linkDrive`); qui si apre solo la schermata di consenso
    // di Google, se serve. Saveable: deve valere ancora quando si torna dal consenso, anche dopo lo sblocco.
    var pendingDriveRestore by rememberSaveable { mutableStateOf(false) }
    var driveConsentRetried by rememberSaveable { mutableStateOf(false) }
    val driveConsent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result: ActivityResult ->
        // Annullato senza nessuna risposta di Google: la sua schermata non si è mai aperta, perché è partita mentre
        // l'app andava in sottofondo (tasto Home subito dopo «Ripristina da Google Drive») e Android l'ha bloccata;
        // l'esito arriva solo al ritorno (collaudo giro 12, visto nel registro: «Background activity launch blocked»).
        // Si richiede, una volta sola: ora l'app è davanti. Annullando davvero, Google risponde con il suo esito.
        if (result.resultCode == Activity.RESULT_CANCELED && result.data == null && !driveConsentRetried) {
            driveConsentRetried = true
            backupVm.linkDrive(pendingDriveRestore)
            return@rememberLauncherForActivityResult
        }
        val auth = backupVm.driveConsentResult(result.data).getOrNull()
        if (auth is DriveBackup.Auth.Granted) backupVm.onDriveGranted(auth, pendingDriveRestore)
        else toast(context.getString(R.string.drive_error, context.getString(R.string.drive_consent_missing)))
        pendingDriveRestore = false
    }
    // Il consenso si apre solo con l'app davanti (RESUMED) e sbloccata (la schermata c'è solo da sbloccata):
    // chiesto con l'app in sottofondo, Android non lo mostrerebbe (collaudo giro 12).
    val driveConsentRequest by backupVm.driveConsent.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.RESUMED)
    LaunchedEffect(driveConsentRequest) {
        val request = driveConsentRequest ?: return@LaunchedEffect
        pendingDriveRestore = request.restore
        backupVm.driveConsentLaunched()
        driveConsent.launch(IntentSenderRequest.Builder(request.intent.intentSender).build())
    }
    return BackupPickers(
        exportLauncher = exportLauncher,
        importLauncher = importLauncher,
        folderLauncher = folderLauncher,
        setExportParts = { exportParts = it },
        startLinkDrive = { restore ->
            driveConsentRetried = false
            backupVm.linkDrive(restore)
        },
    )
}

/** Parti scelte da esportare, tenute come testo ([BackupPart.encode]) mentre il selettore dei file è aperto; null = backup completo. */
private val BackupPartsSaver = Saver<Set<BackupPart>?, String>(
    save = { parts -> parts?.let { BackupPart.encode(it) } },
    restore = { BackupPart.decode(it) },
)
