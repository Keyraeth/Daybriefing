package it.daybriefing.app.sharing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.AppContainer
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.ui.stateWhileSubscribed
import it.daybriefing.app.data.sharing.WatchPrefs
import it.daybriefing.app.data.sharing.PeerView
import it.daybriefing.app.data.sharing.ShareGroup
import it.daybriefing.app.data.sharing.ShareException
import it.daybriefing.app.data.sharing.ShareProblem
import it.daybriefing.app.notifications.NudgeNotifications
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map

class PeersViewModel(private val c: AppContainer) : ViewModel() {
    private fun <T> Flow<T>.asState(initial: T): StateFlow<T> = stateWhileSubscribed(viewModelScope, initial)

    /** null finché non arrivano dal server. */
    val groups: StateFlow<List<ShareGroup>?> = c.sharing.groups.asState(null)
    val peers: StateFlow<List<PeerView>> = c.sharing.peers.asState(emptyList())
    val myName: StateFlow<String> = c.sharing.local.map { it.name }.asState("")

    /** "Ricordaglielo": chiavi delle cose appena ricordate (per 10 minuti non si rimandano) ed esito dell'invio. */
    private val _sent = MutableStateFlow<Map<String, Long>>(emptyMap())
    val sent: StateFlow<Map<String, Long>> = _sent.asStateFlow()
    private val _sending = MutableStateFlow(false)
    val sending: StateFlow<Boolean> = _sending.asStateFlow()
    private val _events = Channel<RemindResult>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    fun remind(gid: String, toUid: String, key: String, title: String, isTodo: Boolean, itemId: Long) {
        if (_sending.value) return
        viewModelScope.launch {
            _sending.value = true
            val result = try {
                c.sharing.sendNudge(gid, toUid, title, isTodo, itemId)
                _sent.update { it + (key to System.currentTimeMillis()) }
                RemindResult.SENT
            } catch (e: ShareException) {
                if (e.problem == ShareProblem.OFFLINE) RemindResult.OFFLINE else RemindResult.FAILED
            }
            _sending.value = false
            _events.send(result)
        }
    }

    /** Veglia sulle medicine: chi seguo e dopo quanti minuti avvisare. */
    val watch: StateFlow<WatchPrefs> = c.sharing.watch.asState(WatchPrefs())
    fun setWatch(uid: String, on: Boolean) { viewModelScope.launch { c.sharing.setWatch(uid, on) } }
    fun setWatchMinutes(m: Int) { viewModelScope.launch { c.sharing.setWatchMinutes(m) } }

    /** Mentre l'app è aperta i promemoria arrivano subito (ad app chiusa ci pensa il controllo ogni 15 minuti). */
    suspend fun listenForNudges() {
        c.sharing.nudgeSignals.collect { runLogged("Promemoria del gruppo non mostrati") { NudgeNotifications.deliver(c.appContext) } }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { PeersViewModel((this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as DaybriefingApp).container) }
        }
    }
}

enum class RemindResult { SENT, OFFLINE, FAILED }
