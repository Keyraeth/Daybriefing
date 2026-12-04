package it.daybriefing.app.security

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import it.daybriefing.app.AppContainer
import it.daybriefing.app.DaybriefingApp
import kotlinx.coroutines.launch

class AppLockViewModel(private val c: AppContainer) : ViewModel() {
    val prefs = c.settings.appLock
    fun setEnabled(on: Boolean) {
        viewModelScope.launch { c.settings.setAppLock(on) }
        // Chi lo attiva adesso non deve sbloccare subito: l'app è già aperta.
        c.lockSession.unlock()
    }
    fun setAfter(minutes: Int) { viewModelScope.launch { c.settings.setAppLockAfter(minutes) } }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { AppLockViewModel((this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as DaybriefingApp).container) }
        }
    }
}
