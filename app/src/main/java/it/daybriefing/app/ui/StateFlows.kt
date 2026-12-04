package it.daybriefing.app.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/**
 * Stato per le schermate (di solito con `viewModelScope`): il flusso resta attivo finché qualcuno lo osserva, più
 * 5 secondi, così una rotazione dello schermo non lo fa ripartire.
 */
fun <T> Flow<T>.stateWhileSubscribed(scope: CoroutineScope, initial: T): StateFlow<T> =
    stateIn(scope, SharingStarted.WhileSubscribed(5_000), initial)
