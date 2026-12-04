package it.daybriefing.app.sharing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import it.daybriefing.app.AppContainer
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.ui.stateWhileSubscribed
import it.daybriefing.app.data.sharing.CycleDiaryShare
import it.daybriefing.app.data.sharing.Invite
import it.daybriefing.app.data.sharing.InviteKind
import it.daybriefing.app.data.sharing.ShareException
import it.daybriefing.app.data.sharing.ShareGroup
import it.daybriefing.app.data.sharing.ShareLocal
import it.daybriefing.app.data.sharing.ShareProblem
import it.daybriefing.app.data.sharing.SharedArea
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Operazioni in corso e loro esito. */
data class SharingOps(val busy: Boolean = false, val problem: ShareProblem? = null, val invite: Invite? = null)

class SharingViewModel(private val c: AppContainer) : ViewModel() {
    val local: StateFlow<ShareLocal?> = c.sharing.local.stateWhileSubscribed(viewModelScope, null)
    /** null finché non arrivano dal server. */
    val groups: StateFlow<List<ShareGroup>?> = c.sharing.groups.stateWhileSubscribed(viewModelScope, null)
    private val _ops = MutableStateFlow(SharingOps())
    val ops = _ops.asStateFlow()

    fun setName(name: String) {
        viewModelScope.launch {
            c.sharing.setName(name)
            c.splits.publishName()
        }
    }

    fun setArea(gid: String, area: SharedArea, on: Boolean) { viewModelScope.launch { c.sharing.setArea(gid, area, on) } }
    fun setCycleShare(gid: String, diary: CycleDiaryShare, intimacy: Boolean) {
        viewModelScope.launch { c.sharing.setCycleShare(gid, diary, intimacy) }
    }

    /** Nuovo gruppo con il suo nome; subito dopo si apre l'invito. */
    fun createGroup(name: String, onDone: () -> Unit) = run {
        val gid = c.sharing.createGroup(name)
        onDone()
        _ops.update { it.copy(invite = c.sharing.newInvite(gid)) }
    }
    fun invite(gid: String) = run { _ops.update { it.copy(invite = c.sharing.newInvite(gid)) } }
    fun rename(gid: String, name: String) = run { c.sharing.rename(gid, name) }
    fun closeInvite() = _ops.update { it.copy(invite = null) }
    fun clearProblem() = _ops.update { it.copy(problem = null) }
    /** Lo stesso "Ho un codice" vale per i gruppi e per le liste di spese in comune. */
    fun join(code: String, onDone: () -> Unit) = run {
        if (Invite.parse(code)?.kind == InviteKind.SPLIT) c.splits.join(code) else c.sharing.join(code)
        onDone()
    }
    fun leave(gid: String) = run { c.sharing.leave(gid) }
    fun remove(gid: String, uid: String) = run { c.sharing.remove(gid, uid) }

    private fun run(block: suspend () -> Unit) {
        if (_ops.value.busy) return
        viewModelScope.launch {
            _ops.update { it.copy(busy = true, problem = null) }
            val problem = try {
                block()
                null
            } catch (e: ShareException) {
                e.problem
            }
            _ops.update { it.copy(busy = false, problem = problem) }
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { SharingViewModel((this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as DaybriefingApp).container) }
        }
    }
}
