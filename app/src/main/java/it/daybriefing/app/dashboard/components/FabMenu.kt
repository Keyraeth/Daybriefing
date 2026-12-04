package it.daybriefing.app.dashboard.components

import androidx.annotation.StringRes
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R

/**
 * Voci del menu «+», nell'ordine in cui si vedono: dall'alto verso il basso, l'ultima è la più vicina al «+»
 * (scelta dell'utente del 24/11/2026, dal basso: Cosa da fare, Abitudine giornaliera, Scadenza, Spesa, Medicina, Umore,
 * Ciclo). I nomi sono salvati (voci tolte, `NavPrefs.hiddenAdd`): mai rinominare.
 */
enum class AddAction(@param:StringRes val label: Int, val icon: ImageVector) {
    CYCLE(R.string.add_cycle, Icons.Rounded.WaterDrop),
    MOOD(R.string.add_mood, Icons.Rounded.Mood),
    MEDICINE(R.string.add_medicine, Icons.Rounded.Medication),
    EXPENSE(R.string.add_expense, Icons.Rounded.Payments),
    DEADLINE(R.string.add_deadline, Icons.Rounded.Event),
    TASK(R.string.add_task, Icons.Rounded.Checklist),
    TODO(R.string.add_todo, Icons.Rounded.AddTask),
}

/** Grande "+" che si apre in un menu a cascata; il "+" ruota e diventa una "×". */
@Composable
fun FabMenu(
    /** Voci da mostrare, scelte in Impostazioni › Navigazione ([AddActionsChooser]). */
    actions: List<AddAction>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onAction: (AddAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier,
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        actions.forEachIndexed { i, action ->
            // Le voci più vicine al FAB compaiono per prime.
            val delay = (actions.size - 1 - i) * 30
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(160, delayMillis = delay)) +
                    slideInVertically(tween(220, delayMillis = delay, easing = FastOutSlowInEasing)) { it / 2 } +
                    scaleIn(tween(220, delayMillis = delay), initialScale = 0.8f, transformOrigin = TransformOrigin(1f, 0.5f)),
                exit = fadeOut(tween(100)) + scaleOut(tween(100), targetScale = 0.8f),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        onClick = { onAction(action) },
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shadowElevation = 2.dp,
                    ) {
                        Text(
                            stringResource(action.label),
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    SmallFloatingActionButton(
                        onClick = { onAction(action) },
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        // Centrato sopra il FAB grande (96 dp − 40 dp) / 2.
                        modifier = Modifier.padding(end = 28.dp),
                    ) {
                        Icon(action.icon, contentDescription = stringResource(action.label))
                    }
                }
            }
        }

        val rotation by animateFloatAsState(
            targetValue = if (expanded) 135f else 0f,
            animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow),
            label = "fabRotation",
        )
        LargeFloatingActionButton(onClick = onToggle) {
            Icon(
                Icons.Rounded.Add,
                contentDescription = stringResource(if (expanded) R.string.fab_close else R.string.fab_add),
                modifier = Modifier
                    .size(36.dp)
                    .rotate(rotation),
            )
        }
    }
}

/**
 * Impostazioni › Navigazione: quali voci ha il menu «+» (scelta dell'utente del 21/11/2026; all'inizio tutte, scelta
 * del 24/11/2026). Ne resta sempre almeno una: l'ultima accesa non si spegne.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddActionsChooser(hidden: Set<AddAction>, onChange: (Set<AddAction>) -> Unit) {
    Text(stringResource(R.string.fab_items_title), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
    Text(stringResource(R.string.fab_items_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val shown = AddAction.entries.count { it !in hidden }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        AddAction.entries.forEach { a ->
            val on = a !in hidden
            FilterChip(
                selected = on,
                onClick = { onChange(if (on) hidden + a else hidden - a) },
                label = { Text(stringResource(a.label)) },
                leadingIcon = { Icon(a.icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
                enabled = !on || shown > 1,
            )
        }
    }
}
