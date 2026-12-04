package it.daybriefing.app.data

import android.content.res.Resources

/**
 * «ad» al posto di «a» davanti al nome di una persona o di una città che inizia per «a», solo nei testi italiani
 * («Devi 15,00 € ad Anna», «Ad Ancona adesso…»): scelta dell'utente del 26/11/2026, giro 14, prova 6.4. Il testo si
 * scrive con «a %1$s» in `strings.xml` e si corregge qui dopo, perché il nome si conosce solo quando l'app gira.
 */
object ItalianAd {

    /** Corregge [text] solo se i testi dell'app sono in italiano (gli altri non hanno questa regola). */
    fun text(res: Resources, text: String, vararg names: String): String =
        if (res.configuration.locales[0].language == "it") text(text, *names) else text

    /** Ogni «a» (o «A») staccata subito prima di uno dei [names] che iniziano per «a» diventa «ad» («Ad»). */
    fun text(text: String, vararg names: String): String = names.fold(text) { t, name ->
        val n = name.trim()
        if (n.isEmpty() || n.first().lowercaseChar() !in "aàáâ") t
        else Regex("(?<!\\p{L})([aA]) (?=${Regex.escape(n)})").replace(t) { it.groupValues[1] + "d " }
    }
}
