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
import it.daybriefing.app.data.sharing.Invite
import it.daybriefing.app.data.sharing.InviteKind
import it.daybriefing.app.data.sharing.ShareException
import it.daybriefing.app.data.sharing.ShareProblem
import it.daybriefing.app.data.sharing.SplitEntry
import it.daybriefing.app.data.sharing.SplitList
import it.daybriefing.app.data.sharing.SplitMeta
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SplitOps(val busy: Boolean = false, val problem: ShareProblem? = null, val invite: Pair<Invite, String>? = null)

class SplitsViewModel(private val c: AppContainer) : ViewModel() {
    val lists: StateFlow<List<SplitList>?> = c.splits.lists.stateWhileSubscribed(viewModelScope, null)
    val myName: StateFlow<String?> = c.sharing.local.map { it.name }.stateWhileSubscribed(viewModelScope, null)
    private val _ops = MutableStateFlow(SplitOps())
    val ops = _ops.asStateFlow()

    fun clearProblem() = _ops.update { it.copy(problem = null) }
    fun setName(name: String) { viewModelScope.launch { c.sharing.setName(name); c.splits.publishName() } }
    fun closeInvite() = _ops.update { it.copy(invite = null) }

    fun create(meta: SplitMeta, name: String, onDone: (String) -> Unit) = run {
        if (name.isNotBlank()) c.sharing.setName(name)
        onDone(c.splits.create(meta))
    }
    fun rename(id: String, meta: SplitMeta) = run { c.splits.rename(id, meta) }
    fun invite(list: SplitList) = run { _ops.update { s -> s.copy(invite = c.splits.newInvite(list.id) to (list.meta?.name ?: "")) } }
    fun join(code: String, name: String, onDone: () -> Unit) = run {
        if (name.isNotBlank()) c.sharing.setName(name)
        if (Invite.parse(code)?.kind == InviteKind.GROUP) c.sharing.join(code) else c.splits.join(code)
        onDone()
    }
    fun leave(id: String, onDone: () -> Unit) = run { c.splits.leave(id); onDone() }
    fun remove(id: String, uid: String) = run { c.splits.remove(id, uid) }

    /** Le spese non aspettano la rete: partono appena c'è (come le modifiche ai dati del telefono). */
    fun save(listId: String, expenseId: String?, entry: SplitEntry) { viewModelScope.launch { runLogged("Spesa in comune non salvata") { c.splits.save(listId, expenseId, entry) } } }
    fun delete(listId: String, expenseId: String) { viewModelScope.launch { runLogged("Spesa in comune non eliminata") { c.splits.delete(listId, expenseId) } } }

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
            initializer { SplitsViewModel((this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as DaybriefingApp).container) }
        }
    }
}
