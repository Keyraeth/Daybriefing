package it.daybriefing.app.ui

import android.content.res.Resources

/**
 * Esito di un'operazione (salvato, esportato, importato, non riuscito) da mostrare una volta come striscia in basso
 * (consolidamento del codice, capitolo 3; scelta dell'utente del 24/11/2026). Il ViewModel lo manda come evento,
 * senza `Context`; la schermata ne fa il testo con [text] e lo mostra con `LocalAppMessages`.
 * [res]: testo di `strings.xml` con i suoi [args]; con [quantity] è un testo al plurale (`R.plurals`) per quel numero.
 */
data class Outcome(val res: Int, val args: List<Any> = emptyList(), val quantity: Int? = null) {
    fun text(r: Resources): String =
        if (quantity == null) r.getString(res, *args.toTypedArray()) else r.getQuantityString(res, quantity, *args.toTypedArray())
}
