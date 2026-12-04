package it.daybriefing.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import it.daybriefing.app.data.theme.AppTheme
import it.daybriefing.app.data.theme.ThemeCatalog
import it.daybriefing.app.data.theme.ThemeFont
import it.daybriefing.app.model.ThemeMode

/** Colori "semantici" fissi, indipendenti dal tema. */
object StatusColors {
    val Success = Color(0xFF2E9E5B)
    val Warning = Color(0xFFE08A00)
    val AlertYellow = Color(0xFFF2C200)
    val AlertOrange = Color(0xFFF07800)
    val AlertRed = Color(0xFFD7263D)
    val Rain = Color(0xFF3B82F6)
    /** Importi in uscita (spese): rosso leggibile sia su sfondo chiaro sia su scuro. */
    val Expense = Color(0xFFE5484D)
}

/** Testo leggibile sopra un colore (chiaro o scuro). */
fun onColor(c: Color): Color = if (c.luminance() > 0.45f) Color(0xFF1B1B1F) else Color.White

/** Dai colori del tema all'intera tavolozza Material (contenitori e varianti calcolati). */
fun schemeOf(t: AppTheme): ColorScheme {
    val primary = Color(t.primary)
    val secondary = Color(t.secondary)
    val tertiary = Color(t.tertiary)
    val bg = Color(t.background)
    val card = Color(t.surface)
    val text = Color(t.text)
    val variant = lerp(text, bg, 0.35f)
    return if (!t.dark) {
        lightColorScheme(
            primary = primary, onPrimary = onColor(primary),
            primaryContainer = lerp(card, primary, 0.18f), onPrimaryContainer = lerp(primary, Color.Black, 0.55f),
            secondary = secondary, onSecondary = onColor(secondary),
            secondaryContainer = lerp(card, primary, 0.12f), onSecondaryContainer = lerp(primary, Color.Black, 0.6f),
            tertiary = tertiary, onTertiary = onColor(tertiary),
            tertiaryContainer = lerp(card, tertiary, 0.18f), onTertiaryContainer = lerp(tertiary, Color.Black, 0.55f),
            background = bg, onBackground = text, surface = bg, onSurface = text, onSurfaceVariant = variant,
            surfaceVariant = lerp(bg, primary, 0.08f),
            surfaceContainerLowest = card,
            surfaceContainerLow = lerp(card, primary, 0.025f),
            surfaceContainer = lerp(card, primary, 0.045f),
            surfaceContainerHigh = lerp(card, primary, 0.07f),
            surfaceContainerHighest = lerp(card, primary, 0.10f),
            outline = lerp(text, bg, 0.55f), outlineVariant = lerp(text, bg, 0.8f),
        )
    } else {
        darkColorScheme(
            primary = primary, onPrimary = onColor(primary),
            primaryContainer = lerp(card, primary, 0.35f), onPrimaryContainer = lerp(primary, Color.White, 0.6f),
            secondary = secondary, onSecondary = onColor(secondary),
            secondaryContainer = lerp(card, primary, 0.22f), onSecondaryContainer = lerp(primary, Color.White, 0.7f),
            tertiary = tertiary, onTertiary = onColor(tertiary),
            tertiaryContainer = lerp(card, tertiary, 0.3f), onTertiaryContainer = lerp(tertiary, Color.White, 0.6f),
            background = bg, onBackground = text, surface = bg, onSurface = text, onSurfaceVariant = variant,
            surfaceVariant = lerp(card, primary, 0.1f),
            surfaceContainerLowest = lerp(bg, Color.Black, 0.3f),
            surfaceContainerLow = lerp(card, bg, 0.4f),
            surfaceContainer = card,
            surfaceContainerHigh = lerp(card, primary, 0.06f),
            surfaceContainerHighest = lerp(card, primary, 0.11f),
            outline = lerp(text, bg, 0.5f), outlineVariant = lerp(text, bg, 0.78f),
        )
    }
}

fun shapesOf(t: AppTheme): Shapes = Shapes(
    extraSmall = RoundedCornerShape((t.corners * 0.25f).dp),
    small = RoundedCornerShape((t.corners * 0.6f).dp),
    medium = RoundedCornerShape(t.corners.dp),
    large = RoundedCornerShape((t.corners * 1.4f).dp),
    extraLarge = RoundedCornerShape((t.corners * 1.6f).dp),
)

/**
 * Caratteri inclusi nell'app (res/font, gli stessi di Android: Noto Serif, Droid Sans Mono, Dancing Script):
 * con i nomi generici "serif", "monospace", "cursive" i telefoni con un carattere personalizzato li sostituivano.
 */
private val NotoSerif = FontFamily(
    Font(R.font.noto_serif_regular),
    Font(R.font.noto_serif_bold, FontWeight.Bold),
    Font(R.font.noto_serif_italic, style = FontStyle.Italic),
    Font(R.font.noto_serif_bold_italic, FontWeight.Bold, FontStyle.Italic),
)
private val SansMono = FontFamily(Font(R.font.droid_sans_mono))
private val DancingScript = FontFamily(Font(R.font.dancing_script_regular), Font(R.font.dancing_script_bold, FontWeight.Bold))

fun fontOf(f: ThemeFont): FontFamily = when (f) {
    ThemeFont.SYSTEM -> FontFamily.Default
    ThemeFont.SERIF -> NotoSerif
    ThemeFont.MONO -> SansMono
    ThemeFont.HAND -> DancingScript
}

/** Tutti gli stili del testo con il carattere del tema. */
fun typographyOf(f: ThemeFont): Typography {
    val base = Typography()
    if (f == ThemeFont.SYSTEM) return base
    val ff = fontOf(f)
    fun TextStyle.w() = copy(fontFamily = ff)
    return base.copy(
        displayLarge = base.displayLarge.w(), displayMedium = base.displayMedium.w(), displaySmall = base.displaySmall.w(),
        headlineLarge = base.headlineLarge.w(), headlineMedium = base.headlineMedium.w(), headlineSmall = base.headlineSmall.w(),
        titleLarge = base.titleLarge.w(), titleMedium = base.titleMedium.w(), titleSmall = base.titleSmall.w(),
        bodyLarge = base.bodyLarge.w(), bodyMedium = base.bodyMedium.w(), bodySmall = base.bodySmall.w(),
        labelLarge = base.labelLarge.w(), labelMedium = base.labelMedium.w(), labelSmall = base.labelSmall.w(),
    )
}

/** True se va usato il tema scuro: quello del telefono ([ThemeMode.SYSTEM]) o la scelta fatta nell'app. */
@Composable
fun ThemeMode.isDark(): Boolean = when (this) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/**
 * Tema dell'app: i colori del tema scelto (chiaro o scuro), oppure quelli del telefono (Material You, Android 12+)
 * se l'utente li preferisce; angoli e carattere vengono sempre dal tema.
 */
@Composable
fun DaybriefingTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    theme: AppTheme = ThemeCatalog.builtIn(if (darkTheme) ThemeCatalog.DEFAULT_DARK else ThemeCatalog.DEFAULT_LIGHT)!!,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colors = remember(theme, dynamicColor, darkTheme) {
        if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val c = if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            // Un tema scuro con lo sfondo nero resta nero anche con i colori del telefono.
            if (darkTheme && Color(theme.background) == Color.Black) c.copy(background = Color.Black, surface = Color.Black) else c
        } else {
            schemeOf(theme)
        }
    }
    MaterialTheme(colorScheme = colors, shapes = remember(theme.corners) { shapesOf(theme) }, typography = remember(theme.font) { typographyOf(theme.font) }, content = content)
}
