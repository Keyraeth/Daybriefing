package it.daybriefing.app.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.unit.ColorProvider

// Pezzi comuni ai widget.

internal val Red = Color(0xFFD7263D)
internal val Orange = Color(0xFFF07800)
internal val Green = Color(0xFF2E9E5B)
internal val Teal = Color(0xFF00897B)

/** Fondo di ogni widget: tutto lo spazio, colore del tema, angoli arrotondati e margine interno. */
@Composable
internal fun widgetFrameModifier(): GlanceModifier =
    GlanceModifier.fillMaxSize().background(GlanceTheme.colors.widgetBackground).cornerRadius(24.dp).padding(14.dp)

/** Icona colorata. */
@Composable
internal fun TintedIcon(icon: Int, tint: ColorProvider, size: Dp, contentDescription: String? = null) {
    Image(
        ImageProvider(icon),
        contentDescription = contentDescription,
        colorFilter = ColorFilter.tint(tint),
        modifier = GlanceModifier.size(size),
    )
}
