package it.daybriefing.app.dashboard.components

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import it.daybriefing.app.AppContainer
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.data.settings.BannerPhoto
import it.daybriefing.app.data.settings.NavStyle
import it.daybriefing.app.data.settings.NewsPreview
import it.daybriefing.app.data.settings.ReadMode
import it.daybriefing.app.model.HeaderBanner
import it.daybriefing.app.model.Clock
import it.daybriefing.app.model.ClockFormat
import it.daybriefing.app.model.TempUnit
import it.daybriefing.app.model.ThemeMode
import it.daybriefing.app.notifications.DeadlineReminders
import it.daybriefing.app.notifications.MedicineAlarms
import it.daybriefing.app.notifications.MorningBrief
import it.daybriefing.app.widget.WidgetUpdates
import kotlinx.coroutines.launch

/**
 * Scelte delle Impostazioni (e della prima configurazione, del lettore e della finestra della navigazione) che si
 * salvano e basta, senza toccare lo stato di 'Oggi': promemoria delle scadenze, buongiorno, aggiornamenti in tempo
 * reale delle dosi, aspetto, lettore, navigazione (consolidamento, capitolo 8: prima erano in `DashboardViewModel`, con
 * lo stesso codice). 'Oggi' le rilegge dalle impostazioni come prima. Restano in `DashboardViewModel` quelle che
 * cambiano subito il suo stato (ordine e priorità delle sezioni, sezioni compresse, calendario del telefono, meteo,
 * compleanni). Niente eventi: i messaggi li mostra la schermata.
 */
class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    // ---------------- Avvisi scadenze ----------------

    /** Avvisi delle scadenze all'ora scelta, oppure nessun avviso. */
    fun setRemindersEnabled(enabled: Boolean) {
        viewModelScope.launch {
            c.settings.setRemindersEnabled(enabled)
            val s = c.settings.current()
            DeadlineReminders.apply(c.appContext, enabled, s.hour, s.minute)
        }
    }

    fun setReminderTime(hour: Int, minute: Int) {
        viewModelScope.launch {
            c.settings.setReminderTime(hour * 60 + minute)
            if (c.settings.current().enabled) {
                DeadlineReminders.schedule(c.appContext, hour, minute, reschedule = true)
            }
        }
    }

    fun markNotificationPermissionAsked() {
        viewModelScope.launch { c.settings.setPermissionAsked() }
    }

    fun checkRemindersNow() = DeadlineReminders.runNow(c.appContext)

    // ---------------- Notifica del buongiorno ----------------

    /** Notifica del buongiorno all'ora scelta, oppure nessuna. */
    fun setMorningEnabled(enabled: Boolean) {
        viewModelScope.launch {
            c.settings.setMorningEnabled(enabled)
            val m = c.settings.morningNow()
            MorningBrief.apply(c.appContext, enabled, m.hour, m.minute)
        }
    }

    fun setMorningTime(hour: Int, minute: Int) {
        viewModelScope.launch {
            c.settings.setMorningTime(hour * 60 + minute)
            if (c.settings.morningNow().enabled) {
                MorningBrief.schedule(c.appContext, hour, minute, reschedule = true)
            }
        }
    }

    fun previewMorning() = MorningBrief.runNow(c.appContext)

    // ---------------- Live Updates ----------------

    fun setLiveUpdates(on: Boolean) {
        viewModelScope.launch {
            c.settings.setLiveUpdates(on)
            MedicineAlarms.rescheduleAll(c.appContext)
        }
    }

    // ---------------- Aspetto e lettore ----------------

    fun setTheme(t: ThemeMode) { viewModelScope.launch { c.settings.setTheme(t) } }

    fun setReadMode(m: ReadMode) { viewModelScope.launch { c.settings.setReadMode(m) } }
    fun setReaderImages(on: Boolean) { viewModelScope.launch { c.settings.setReaderImages(on) } }
    fun setSpeakMedicineNames(on: Boolean) { viewModelScope.launch { c.settings.setSpeakMedicineNames(on) } }
    fun setSpeechVoice(key: String?) { viewModelScope.launch { c.settings.setSpeechVoice(key) } }
    fun setSpeechRate(percent: Int) { viewModelScope.launch { c.settings.setSpeechRate(percent) } }
    fun setNewsPreview(p: NewsPreview) { viewModelScope.launch { c.settings.setNewsPreview(p) } }
    fun setReaderTextScale(p: Int) { viewModelScope.launch { c.settings.setReaderTextScale(p) } }

    fun setDynamicColor(on: Boolean) { viewModelScope.launch { c.settings.setDynamicColor(on) } }
    fun setHeaderBanner(b: HeaderBanner) { viewModelScope.launch { c.settings.setHeaderBanner(b) } }

    /** Foto scelta per lo sfondo del saluto: copiata nell'app e subito attiva. [onFail] se non si riesce a leggerla. */
    fun setHeaderBannerPhoto(uri: Uri, onFail: () -> Unit) {
        viewModelScope.launch {
            val name = BannerPhoto.import(c.appContext, uri)
            if (name == null) onFail() else c.settings.setHeaderBanner(HeaderBanner.PHOTO, name)
        }
    }

    fun setTempUnit(u: TempUnit) {
        viewModelScope.launch {
            c.settings.setTempUnit(u)
            WidgetUpdates.request(c.appContext)
        }
    }

    /** Ore a 12 o 24: salvate in `Clock` (letto subito anche da promemoria e widget), poi i widget si ridisegnano. */
    fun setClock(f: ClockFormat) {
        Clock.choose(f)
        WidgetUpdates.request(c.appContext)
    }

    // ---------------- Schede ----------------

    fun setNavStyle(s: NavStyle) { viewModelScope.launch { c.settings.setNavStyle(s) } }
    fun setNavBarTabs(names: List<String>) { viewModelScope.launch { c.settings.setNavBarTabs(names) } }
    fun setNavHiddenTabs(names: Set<String>) { viewModelScope.launch { c.settings.setNavHiddenTabs(names) } }
    fun setHiddenAddActions(names: Set<String>) { viewModelScope.launch { c.settings.setHiddenAddActions(names) } }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as DaybriefingApp
                SettingsViewModel(app.container)
            }
        }
    }
}
