package it.daybriefing.app.security

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.ConfirmDialog
import it.daybriefing.app.dashboard.components.SwitchRow
import it.daybriefing.app.data.settings.AppLockPrefs

/**
 * Sblocco con quello che il telefono offre: impronta, volto o PIN/sequenza/password del blocco schermo.
 * Daybriefing non vede né salva nulla di tutto questo: chiede solo al telefono "è il proprietario?".
 */
object AppLockAuth {
    const val AUTHENTICATORS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

    /**
     * Fino ad Android 9 si usa la schermata di sblocco del sistema (PIN/sequenza, con l'impronta dove il telefono la
     * offre): la finestra dell'impronta della libreria lì richiederebbe un tema AppCompat che l'app non usa.
     */
    val useSystemScreen: Boolean get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

    /** Il telefono ha un blocco schermo (o un'impronta) con cui sbloccare? */
    fun available(context: Context): Boolean =
        if (useSystemScreen) context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
        else BiometricManager.from(context).canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS

    @Suppress("DEPRECATION") // unico modo fino ad Android 9; dal 10 in poi si usa BiometricPrompt
    fun systemScreenIntent(context: Context, title: String, subtitle: String): Intent? =
        context.getSystemService(KeyguardManager::class.java)?.createConfirmDeviceCredentialIntent(title, subtitle)

    fun prompt(activity: FragmentActivity, title: String, subtitle: String, onResult: (ok: Boolean, error: CharSequence?) -> Unit) {
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onResult(true, null)
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    // Annullato dall'utente: nessun messaggio d'errore, resta il pulsante "Sblocca".
                    val silent = errorCode == BiometricPrompt.ERROR_USER_CANCELED || errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                        errorCode == BiometricPrompt.ERROR_CANCELED
                    onResult(false, if (silent) null else errString)
                }
                // Un'impronta non riconosciuta non chiude la richiesta: si può riprovare.
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(AUTHENTICATORS)
            .build()
        runCatching { prompt.authenticate(info) }.onFailure { onResult(false, it.message) }
    }
}

/**
 * Stato del blocco per tutta la vita del processo: sopravvive alla rotazione dello schermo, mentre un'app chiusa del
 * tutto riparte bloccata. Si blocca di nuovo se l'app resta in background più a lungo del tempo scelto.
 */
class AppLockSession {
    val locked = mutableStateOf(true)
    /** Impostazioni correnti (aggiornate dalla schermata). */
    var prefs: AppLockPrefs? = null
    private var stoppedAt: Long? = null

    fun onStop(now: Long) { stoppedAt = now }

    fun onStart(now: Long) {
        val since = stoppedAt ?: return
        stoppedAt = null
        val p = prefs ?: return
        if (p.enabled && now - since >= p.afterMinutes * 60_000L) locked.value = true
    }

    fun unlock() { locked.value = false }
}

/**
 * Restituisce la funzione che chiede lo sblocco: BiometricPrompt da Android 10, schermata di sistema prima.
 * `onResult(ok, errore)`; l'errore è null se l'utente ha solo annullato.
 */
@Composable
fun rememberUnlocker(title: String, subtitle: String, onResult: (Boolean, String?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val result by rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        result(r.resultCode == Activity.RESULT_OK, null)
    }
    return remember(context, title, subtitle) {
        {
            if (AppLockAuth.useSystemScreen) {
                val intent = AppLockAuth.systemScreenIntent(context, title, subtitle)
                // Nessun blocco schermo: non c'è niente da chiedere.
                if (intent == null) result(true, null) else runCatching { launcher.launch(intent) }.onFailure { result(false, it.message) }
            } else {
                val act = context.findFragmentActivity()
                if (act == null) result(false, null) else AppLockAuth.prompt(act, title, subtitle) { ok, err -> result(ok, err?.toString()) }
            }
        }
    }
}

fun Context.findFragmentActivity(): FragmentActivity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is FragmentActivity) return c
        c = c.baseContext
    }
    return null
}

/** Schermata mostrata finché l'app è bloccata: chiede subito lo sblocco, poi resta il pulsante "Sblocca". */
@Composable
fun LockScreen(onUnlocked: () -> Unit) {
    val context = LocalContext.current
    var error by remember { mutableStateOf<String?>(null) }
    val unlock = rememberUnlocker(stringResource(R.string.lock_prompt_title), stringResource(R.string.lock_prompt_subtitle)) { ok, err ->
        if (ok) onUnlocked() else error = err
    }
    fun ask() {
        // Il blocco schermo è stato tolto dal telefono nel frattempo: non si può più chiedere, l'app si apre.
        if (!AppLockAuth.available(context)) { onUnlocked(); return }
        error = null
        unlock()
    }
    LaunchedEffect(Unit) { ask() }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                Modifier.size(88.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(40.dp))
            }
            Spacer(Modifier.height(24.dp))
            Text(stringResource(R.string.lock_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.lock_text),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            error?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(32.dp))
            Button(onClick = ::ask) {
                Icon(Icons.Rounded.LockOpen, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.lock_unlock))
            }
        }
    }
}

/**
 * Interruttore "Blocca l'app all'apertura" (configurazione iniziale e impostazioni). Per attivarlo o spegnerlo si
 * conferma con impronta/PIN: così si è sicuri che funzioni, e nessun altro può toglierlo.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppLockSettings(vm: AppLockViewModel = viewModel(factory = AppLockViewModel.Factory)) {
    val p by vm.prefs.collectAsStateWithLifecycle(AppLockPrefs())
    val context = LocalContext.current
    var unavailable by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var wanted by remember { mutableStateOf(false) }
    val confirm = rememberUnlocker(stringResource(R.string.lock_prompt_title), stringResource(R.string.lock_prompt_subtitle_change)) { ok, err ->
        if (ok) vm.setEnabled(wanted) else error = err
    }

    fun change(on: Boolean) {
        if (!AppLockAuth.available(context)) {
            if (on) unavailable = true else vm.setEnabled(false)
            return
        }
        error = null
        wanted = on
        confirm()
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SwitchRow(Icons.Rounded.Lock, R.string.settings_lock, R.string.settings_lock_desc, p.enabled, ::change)
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        AnimatedVisibility(p.enabled) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.lock_after), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 5, 30).forEach { m ->
                        FilterChip(
                            selected = p.afterMinutes == m,
                            onClick = { vm.setAfter(m) },
                            label = { Text(pluralStringResource(R.plurals.lock_after_minutes, m, m)) },
                        )
                    }
                }
            }
        }
    }

    if (unavailable) {
        ConfirmDialog(
            title = stringResource(R.string.lock_unavailable_title),
            text = stringResource(R.string.lock_unavailable_text),
            confirmLabel = stringResource(R.string.lock_open_settings),
            icon = Icons.Rounded.Lock,
            onConfirm = {
                unavailable = false
                runCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
            },
            onDismiss = { unavailable = false },
        )
    }
}
