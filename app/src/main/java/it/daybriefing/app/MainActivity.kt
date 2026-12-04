package it.daybriefing.app

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.graphics.toArgb
import androidx.fragment.app.FragmentActivity
import it.daybriefing.app.dashboard.DashboardScreen
import it.daybriefing.app.dashboard.components.AppMessages
import it.daybriefing.app.dashboard.components.LocalAppMessages
import it.daybriefing.app.dashboard.components.LocalToday
import it.daybriefing.app.dashboard.components.SharedText
import it.daybriefing.app.data.settings.NewsPreview
import it.daybriefing.app.model.Clock
import it.daybriefing.app.model.LocalFahrenheit
import it.daybriefing.app.news.LocalNewsPreview
import it.daybriefing.app.security.LockScreen
import it.daybriefing.app.ui.theme.DaybriefingTheme
import it.daybriefing.app.ui.theme.isDark

// FragmentActivity (e non solo ComponentActivity): serve alla richiesta di impronta/PIN del blocco all'apertura.
class MainActivity : FragmentActivity() {

    /** Azione richiesta da una scorciatoia dell'icona (es. "Aggiungi medicina"), consumata dalla dashboard. */
    private val shortcutAction = mutableStateOf<String?>(null)
    /** Testo condiviso da un'altra app, in attesa che l'utente scelga cosa farne. */
    private val sharedText = mutableStateOf<SharedText?>(null)

    private val lockSession get() = (application as DaybriefingApp).container.lockSession

    /** "Condividi → Daybriefing" (testo) oppure "Daybriefing" nel menu del testo selezionato. */
    private fun readShared(intent: Intent?): SharedText? {
        intent ?: return null
        val text = when (intent.action) {
            Intent.ACTION_SEND -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            else -> null
        }?.trim()?.take(20_000)
        if (text.isNullOrEmpty()) return null
        return SharedText(intent.getStringExtra(Intent.EXTRA_SUBJECT), text)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Finché tema e aspetto non sono letti si vede il fondo della finestra, che segue il tema del telefono: con
        // «Scuro» su un telefono chiaro (o il contrario) c'era un lampo del colore sbagliato (collaudo 17.1). Si usa
        // il colore di fondo dell'ultima apertura con il telefono nello stesso modo (chiaro o scuro), letto subito: uno
        // solo avrebbe dato il lampo con «Come il telefono» quando il telefono passa da chiaro a scuro.
        val windowPrefs = getSharedPreferences(WINDOW_PREFS, MODE_PRIVATE)
        val backgroundKey = if (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES) KEY_BACKGROUND_NIGHT else KEY_BACKGROUND_DAY
        windowPrefs.getInt(backgroundKey, 0).takeIf { it != 0 }?.let { window.setBackgroundDrawable(ColorDrawable(it)) }
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            shortcutAction.value = intent?.action?.takeIf { it.startsWith(SHORTCUT_PREFIX) }
            sharedText.value = readShared(intent)
        }
        val container = (application as DaybriefingApp).container
        val settings = container.settings
        val themes = container.themes
        setContent {
            // Finché tema, aspetto e blocco non sono letti (pochi millisecondi) non si disegna nulla: niente lampo di colori.
            val appearance = settings.appearance.collectAsState(initial = null).value
            val themeState = themes.state.collectAsState(initial = null).value
            val lock = settings.appLock.collectAsState(initial = null).value
            val newsPreview = settings.reading.collectAsState(initial = null).value?.preview ?: NewsPreview.TOP
            if (appearance == null || themeState == null || lock == null) return@setContent
            val dark = appearance.theme.isDark()
            // Le icone di barra di stato e navigazione seguono il tema scelto nell'app, non solo quello del telefono.
            DisposableEffect(dark) {
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose { }
            }
            val session = lockSession
            SideEffect {
                session.prefs = lock
                // Blocco spento: l'app è sempre aperta. Acceso: con Android 13+ anche l'anteprima nelle app recenti è nascosta.
                if (!lock.enabled) session.unlock()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(!lock.enabled)
            }
            val locked = lock.enabled && session.locked.value
            // Lo stato delle schermate (scheda aperta, scorrimento...) resta com'era quando l'app si riblocca e si sblocca.
            val saveable = rememberSaveableStateHolder()
            val chosen = if (dark) themeState.dark else themeState.light
            DaybriefingTheme(darkTheme = dark, dynamicColor = appearance.dynamicColor, theme = chosen) {
                val background = MaterialTheme.colorScheme.background.toArgb()
                LaunchedEffect(background) {
                    window.setBackgroundDrawable(ColorDrawable(background))
                    windowPrefs.edit().putInt(backgroundKey, background).apply()
                }
                if (locked) {
                    LockScreen(onUnlocked = session::unlock)
                } else {
                    saveable.SaveableStateProvider("main") {
                        // La striscia in basso dell'app: nasce e sparisce con la schermata principale (come prima, quando
                        // stava in `DashboardScreen`), e i pannelli la ricevono da qui (capitolo 3 del consolidamento).
                        val snackbar = remember { SnackbarHostState() }
                        val messageScope = rememberCoroutineScope()
                        val messages = remember { AppMessages(snackbar, messageScope) }
                        // La data unica dell'app (capitolo 5): cambia con l'orologio di 'Oggi' e al ritorno nell'app.
                        val today by container.today.date.collectAsState()
                        CompositionLocalProvider(
                            LocalToday provides today,
                            LocalFahrenheit provides appearance.tempUnit.isFahrenheit(),
                            LocalNewsPreview provides newsPreview,
                            LocalAppMessages provides messages,
                        ) {
                            DashboardScreen(
                                shortcutAction = shortcutAction.value,
                                onShortcutHandled = { shortcutAction.value = null },
                                sharedText = sharedText.value,
                                onSharedHandled = { sharedText.value = null },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        lockSession.onStart(SystemClock.elapsedRealtime())
        // «Ora: Automatica»: se nel frattempo il telefono è passato tra 12 e 24 ore, le ore dell'app seguono.
        Clock.refreshPhone()
    }

    override fun onStop() {
        super.onStop()
        // La rotazione dello schermo non conta come "uscita dall'app".
        if (!isChangingConfigurations) lockSession.onStop(SystemClock.elapsedRealtime())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.action?.takeIf { it.startsWith(SHORTCUT_PREFIX) }?.let { shortcutAction.value = it }
        readShared(intent)?.let { sharedText.value = it }
    }

    companion object {
        const val SHORTCUT_PREFIX = "it.daybriefing.app.shortcut."
        /** Solo il colore di fondo dell'ultima apertura: non è un dato dell'utente, si riscrive a ogni avvio. */
        private const val WINDOW_PREFS = "window"
        private const val KEY_BACKGROUND_DAY = "background_day"
        private const val KEY_BACKGROUND_NIGHT = "background_night"
    }
}
