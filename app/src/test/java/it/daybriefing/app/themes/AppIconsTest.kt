package it.daybriefing.app.themes

import org.junit.Assert.assertEquals
import org.junit.Test

/** Scelta dell'icona: disegni nella fila e ordine del menu dei colori (scelta dell'utente del 30/11/2026). */
class AppIconsTest {
    /** Nel menu della 140 il colore principale sta al centro, con tre combinazioni per lato. */
    @Test fun mainColourInTheMiddleOfTheMenu() {
        assertEquals(
            listOf(AppIcon.PAPER, AppIcon.FOREST, AppIcon.NIGHT, AppIcon.DEFAULT, AppIcon.SUNSET, AppIcon.CHARCOAL, AppIcon.LAVENDER),
            AppIcons.menuOrder(AppIcons.DESIGNS.first()),
        )
    }

    /** Icona tutta a sinistra: il principale è il primo del menu e le combinazioni seguono nel loro ordine. */
    @Test fun mainColourFirstWhenTheIconIsOnTheLeft() {
        assertEquals(
            listOf(AppIcon.DEFAULT, AppIcon.PAPER, AppIcon.FOREST, AppIcon.NIGHT, AppIcon.SUNSET, AppIcon.CHARCOAL, AppIcon.LAVENDER),
            AppIcons.menuOrder(AppIcons.DESIGNS.first(), AppIcon.DEFAULT, 0),
        )
    }

    /** Con un altro colore in uso, sopra l'icona va quel colore (lo stesso della fila) e la 140 principale lo segue. */
    @Test fun colourInUseAboveTheIcon() {
        assertEquals(
            listOf(AppIcon.PAPER, AppIcon.DEFAULT, AppIcon.FOREST, AppIcon.NIGHT, AppIcon.SUNSET, AppIcon.CHARCOAL, AppIcon.LAVENDER),
            AppIcons.menuOrder(AppIcons.DESIGNS.first(), AppIcon.PAPER, 0),
        )
        assertEquals(
            listOf(AppIcon.DEFAULT, AppIcon.PAPER, AppIcon.NIGHT, AppIcon.FOREST, AppIcon.SUNSET, AppIcon.CHARCOAL, AppIcon.LAVENDER),
            AppIcons.menuOrder(AppIcons.DESIGNS.first(), AppIcon.FOREST, 3),
        )
    }

    // Misure del menu di sette colori su uno schermo largo 411 (come in dp sul Nothing Phone 2): posti da 46 staccati
    // di 2, bordo interno 6, margine 6.
    private fun mainIndex(anchorCenter: Int) = AppIcons.menuMainIndex(
        count = 7, anchorCenter = anchorCenter, windowWidth = 411, firstCenter = 29, pitch = 48, menuWidth = 346, margin = 6,
    )

    /** Il principale sta sopra l'icona toccata: primo a sinistra, al centro nel mezzo, ultimo a destra. */
    @Test fun mainColourAboveTheTappedIcon() {
        assertEquals(0, mainIndex(48))
        assertEquals(1, mainIndex(120))
        assertEquals(3, mainIndex(205))
        assertEquals(6, mainIndex(380))
    }

    /** Menu più largo dello schermo: un posto valido comunque (il menu scorre). Un colore solo: sempre il primo posto. */
    @Test fun menuWiderThanTheScreenOrSingleColour() {
        assertEquals(true, AppIcons.menuMainIndex(7, 150, 300, 29, 48, 346, 6) in 0..6)
        assertEquals(0, AppIcons.menuMainIndex(1, 380, 411, 29, 48, 58, 6))
    }

    /** Un disegno con un colore solo ha un menu fatto solo di lui. */
    @Test fun singleColourDesign() {
        assertEquals(listOf(AppIcon.CARDS), AppIcons.menuOrder(listOf(AppIcon.CARDS)))
    }

    /** Ogni icona sta in un disegno solo, e la principale apre la fila. */
    @Test fun everyIconInExactlyOneDesign() {
        assertEquals(AppIcon.entries.toSet(), AppIcons.DESIGNS.flatten().toSet())
        assertEquals(AppIcon.entries.size, AppIcons.DESIGNS.flatten().size)
        assertEquals(AppIcon.DEFAULT, AppIcons.DESIGNS.first().first())
    }

    /** Otto disegni, ognuno con il colore principale e sei combinazioni (richiesta dell'utente del 01/12/2026). */
    @Test fun sixColoursForEveryDesign() {
        assertEquals(List(8) { 7 }, AppIcons.DESIGNS.map { it.size })
    }
}
