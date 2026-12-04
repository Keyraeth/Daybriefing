package it.daybriefing.app.money

import it.daybriefing.app.data.money.MoneyParser
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

/** L'importo messo in un campo riaprendo una spesa deve rileggersi uguale, in ogni lingua del telefono. */
class CentsTextTest {

    @Test
    fun separatorOfTheLanguage() {
        assertEquals("12,34", centsText(1234, Locale.ITALY))
        assertEquals("12.34", centsText(1234, Locale.US))
        assertEquals("1234,50", centsText(123450, Locale.GERMANY))
    }

    @Test
    fun nonLatinDigitsAreReadBackTheSame() {
        // Revisione, parte 3 punto 38: con le cifre arabe o persiane "١٢٫٣٤" si rileggeva 1234 € (×100).
        val locales = listOf(
            Locale.forLanguageTag("ar-EG-u-nu-arab"),
            Locale.forLanguageTag("fa-IR-u-nu-arabext"),
            Locale.forLanguageTag("hi-IN-u-nu-deva"),
            Locale.ITALY, Locale.US, Locale.FRANCE, Locale.GERMANY,
        )
        for (locale in locales) {
            for (cents in listOf(1L, 99L, 1234L, 100000L, 123456789L)) {
                val text = centsText(cents, locale)
                assertEquals("$locale: $text", cents, MoneyParser.parseCents(text))
                assertEquals("$locale: $text", text, text.amountChars(20))
            }
        }
    }

    @Test
    fun arabicDecimalSeparatorTypedByHand() {
        // Revisione, parte 3 punto 55: una tastiera araba o persiana può scrivere «٫»; il filtro lo toglieva e
        // «12٫34» diventava 1234 € (×100). Anche con le cifre della tastiera (arabe e persiane).
        for (typed in listOf("12٫34", "١٢٫٣٤", "۱۲٫۳۴")) {
            val kept = typed.amountChars(20)
            assertEquals(typed, typed, kept)
            assertEquals(typed, 1234L, MoneyParser.parseCents(kept))
        }
        assertEquals(1250L, MoneyParser.parseCents("12٫5"))
        assertEquals(1200L, MoneyParser.parseCents("12٫"))
        assertEquals(null, MoneyParser.parseCents("12٫5-"))
    }
}
