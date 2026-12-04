package it.daybriefing.app.money

import it.daybriefing.app.dashboard.components.LocalAppMessages
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import it.daybriefing.app.data.money.ExpenseCategory
import it.daybriefing.app.data.money.MoneyRule

/**
 * Regole automatiche (per tutti dal 02/12/2026, prima Premium): "se il testo contiene X, la spesa va nella categoria Y". Valgono per le spese nuove,
 * scritte a mano (nella nota) o lette dalle notifiche (nel testo della notifica, che poi non si conserva).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RulesSheet(
    rules: List<MoneyRule>,
    categories: List<ExpenseCategory>,
    onChange: (List<MoneyRule>) -> Unit,
    onApplyToOld: () -> Unit,
    onDismiss: () -> Unit,
) {
    var keyword by rememberSaveable { mutableStateOf("") }
    var categoryId by rememberSaveable { mutableStateOf<Long?>(null) }
    // «N spese sistemate» come striscia in basso, anche dentro il pannello (prima un Toast; capitolo 3 del consolidamento):
    // la manda `MoneyViewModel.applyRules` come esito, la mostra `MoneyScreen`.
    val messages = LocalAppMessages.current
    MoneySheet(onDismiss = onDismiss, imePadding = true, snackbar = messages.snackbar) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.rules_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
        Text(stringResource(R.string.rules_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

        val cats = remember(categories) { categories.associateBy { it.id } }
        rules.forEachIndexed { i, r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("«${r.keyword}»", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.padding(horizontal = 8.dp).size(18.dp))
                Text(
                    cats[r.categoryId]?.let { "${it.emoji} ${it.name}" } ?: stringResource(R.string.rules_missing_category),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onChange(rules.filterIndexed { j, _ -> j != i }) }) { Text(stringResource(R.string.sharing_remove)) }
            }
        }
        if (rules.isEmpty()) {
            Text(stringResource(R.string.rules_none), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        HorizontalDivider()
        Text(stringResource(R.string.rules_new), style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(
            value = keyword,
            onValueChange = { keyword = it.take(40) },
            label = { Text(stringResource(R.string.rules_keyword)) },
            placeholder = { Text(stringResource(R.string.rules_keyword_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringResource(R.string.rules_category), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            categories.forEach { cat ->
                FilterChip(
                    selected = categoryId == cat.id,
                    onClick = { categoryId = cat.id },
                    label = { Text("${cat.emoji} ${cat.name}") },
                )
            }
        }
        Button(
            onClick = {
                val id = categoryId ?: return@Button
                // Una sola regola per parola: quella nuova sostituisce la vecchia.
                onChange(rules.filterNot { it.keyword.equals(keyword.trim(), ignoreCase = true) } + MoneyRule(keyword.trim(), id))
                keyword = ""
                categoryId = null
            },
            enabled = keyword.isNotBlank() && categoryId != null,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.rules_add)) }

        if (rules.isNotEmpty()) {
            OutlinedButton(
                onClick = onApplyToOld,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.rules_apply_old)) }
        }
    }
}
