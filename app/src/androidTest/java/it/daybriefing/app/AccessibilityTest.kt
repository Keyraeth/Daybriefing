package it.daybriefing.app

import android.util.Log
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import it.daybriefing.app.dashboard.components.AppMessages
import it.daybriefing.app.dashboard.components.LocalAppMessages
import it.daybriefing.app.health.MedicineHistorySheet
import it.daybriefing.app.health.MedicinesCard
import it.daybriefing.app.model.DailyTask
import it.daybriefing.app.model.Dose
import it.daybriefing.app.model.Medicine
import it.daybriefing.app.tasks.TasksCard
import it.daybriefing.app.ui.theme.DaybriefingTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalTime

/**
 * Cosa legge TalkBack: si controlla l'albero di accessibilità "unito" (quello che TalkBack percorre)
 * e lo si stampa nel log (tag "A11y") per poterlo rileggere.
 */
@RunWith(AndroidJUnit4::class)
class AccessibilityTest {

    @get:Rule
    val rule = createComposeRule()

    private val ctx = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
    private fun s(id: Int) = ctx.getString(id)

    private val vitD = Medicine(1, "Vitamina D", "1 compressa", listOf(LocalTime.of(8, 0)), addedAt = LocalDate.now().minusDays(3).atStartOfDay())

    @Test
    fun taskRowIsOneCheckbox() {
        rule.setContent {
            DaybriefingTheme {
                TasksCard(
                    tasks = listOf(DailyTask(1, "Bere acqua", true), DailyTask(2, "Camminare", false)),
                    currentRun = 0,
                    onToggle = {},
                    onEdit = {},
                    onHistory = {},
                )
            }
        }
        Log.i("A11y", rule.onRoot().printToString(maxDepth = 20))
        // Ogni attività è un solo elemento: testo + casella, con ruolo e stato (TalkBack: "Bere acqua, casella di controllo, selezionata").
        rule.onNodeWithText("Bere acqua").assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
        rule.onNodeWithText("Bere acqua").assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
        rule.onNodeWithText("Camminare").assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
        // Il titolo della sezione è un'intestazione (si salta da una sezione all'altra).
        rule.onNodeWithText(s(R.string.tasks_title), substring = true, useUnmergedTree = true).assert(isHeading())
        rule.onNodeWithContentDescription(s(R.string.tasks_history), substring = true).assertHasClickAction()
    }

    @Test
    fun medicinesCardHasLabelledActions() {
        rule.setContent {
            DaybriefingTheme {
                MedicinesCard(
                    doses = listOf(Dose(vitD, LocalTime.of(8, 0), false)),
                    medicines = listOf(vitD),
                    now = LocalTime.of(7, 0),
                    onToggle = {},
                    onOpen = {},
                    onHistory = {},
                )
            }
        }
        Log.i("A11y", rule.onRoot().printToString(maxDepth = 20))
        rule.onNodeWithText(s(R.string.medicine_take)).assertHasClickAction()
        rule.onNodeWithContentDescription(s(R.string.medicines_history)).assertHasClickAction()
        // Nessun pulsante solo-icona senza nome.
        val unlabeled = rule.onAllNodes(SemanticsMatcher("clickable senza testo") { n ->
            n.config.getOrNull(SemanticsProperties.Text).isNullOrEmpty() &&
                n.config.getOrNull(SemanticsProperties.ContentDescription).isNullOrEmpty() &&
                n.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        }).fetchSemanticsNodes()
        assertTrue("Pulsanti senza nome: ${unlabeled.size}", unlabeled.isEmpty())
    }

    @Test
    fun historyCalendarDaysAreReadable() {
        rule.setContent {
            DaybriefingTheme {
                // La striscia in basso dell'app la fornisce MainActivity (capitolo 3 del consolidamento).
                val messages = AppMessages(remember { SnackbarHostState() }, rememberCoroutineScope())
                CompositionLocalProvider(LocalAppMessages provides messages) {
                    MedicineHistorySheet(
                        medicines = listOf(vitD),
                        intakes = emptyList(),
                        today = LocalDate.now(),
                        onToggle = { _, _, _, _ -> },
                        onExport = { _, _, _, _ -> },
                        onDismiss = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        // Il pannello in basso è una finestra a parte: si stampa la sua radice.
        Log.i("A11y", rule.onAllNodes(androidx.compose.ui.test.isRoot()).onLast().printToString(maxDepth = 30))
        // I giorni passati con dosi saltate si leggono come "data, Saltate", non come un colore.
        val missed = rule.onAllNodesWithContentDescription(s(R.string.legend_missed), substring = true).fetchSemanticsNodes()
        assertTrue("Giorni saltati leggibili", missed.isNotEmpty())
        rule.onNodeWithContentDescription(s(R.string.month_previous)).assertHasClickAction()
    }
}
