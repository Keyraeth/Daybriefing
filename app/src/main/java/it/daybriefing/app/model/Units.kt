package it.daybriefing.app.model

import androidx.compose.runtime.staticCompositionLocalOf
import java.util.Locale
import kotlin.math.roundToInt

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Unità della temperatura: automatica (dal paese del telefono), Celsius o Fahrenheit. */
enum class TempUnit { AUTO, CELSIUS, FAHRENHEIT;

    fun isFahrenheit(locale: Locale = Locale.getDefault()): Boolean = when (this) {
        CELSIUS -> false
        FAHRENHEIT -> true
        AUTO -> locale.country.uppercase() in FahrenheitCountries
    }
}

/** Paesi che usano i gradi Fahrenheit. */
private val FahrenheitCountries = setOf("US", "LR", "MM", "BS", "BZ", "KY", "PW", "FM", "MH", "PR", "GU", "VI", "AS")

data class AppearancePrefs(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val tempUnit: TempUnit = TempUnit.AUTO,
    /** Sfondo del saluto in 'Oggi'. */
    val banner: HeaderBanner = HeaderBanner.NONE,
    /** Nome del file della foto scelta per il saluto (resta anche scegliendo una sfumatura, per tornarci). */
    val bannerPhoto: String? = null,
)

/**
 * Sfondo del saluto in 'Oggi' (dietro a "Buongiorno" e al riepilogo): niente, una sfumatura pronta fatta con i colori
 * del tema, o una foto dell'utente. Il nome è salvato (anche nel backup): valori nuovi in fondo, mai rinominare.
 */
enum class HeaderBanner { NONE, PRIMARY, TERTIARY, DEEP, VIVID, PHOTO }

/** I dati arrivano in °C: la conversione si fa solo quando si mostrano. */
fun formatTemp(celsius: Int, fahrenheit: Boolean): String = "${tempValue(celsius, fahrenheit)}°"

/** La temperatura nell'unità scelta, senza simbolo (riepilogo ascoltato: «12 gradi»). */
fun tempValue(celsius: Int, fahrenheit: Boolean): Int =
    if (fahrenheit) (celsius * 9 / 5.0 + 32).roundToInt() else celsius

/** True se l'interfaccia deve mostrare i °F. */
val LocalFahrenheit = staticCompositionLocalOf { false }
