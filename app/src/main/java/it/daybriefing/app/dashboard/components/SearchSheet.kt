package it.daybriefing.app.dashboard.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import it.daybriefing.app.data.search.Search
import it.daybriefing.app.data.search.SearchData
import it.daybriefing.app.data.search.SearchHit
import it.daybriefing.app.data.search.SearchKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Ricerca in tutta l'app: note, scadenze, cose da fare, abitudini, medicine, spese, notizie, compleanni, umore. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchSheet(load: suspend () -> SearchData, onOpen: (SearchHit) -> Unit, onDismiss: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val data by produceState<SearchData?>(null) { value = load() }
    // Si cerca dopo una breve pausa nella scrittura, fuori dal thread dell'interfaccia.
    val hits by produceState(emptyList<SearchHit>(), query, data) {
        val d = data ?: return@produceState
        delay(150)
        value = withContext(Dispatchers.Default) { Search.run(query, d) }
    }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    AppSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight().padding(horizontal = 16.dp).imePadding()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.search_clear)) }
                },
                placeholder = { Text(stringResource(R.string.search_hint)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            Spacer(Modifier.height(8.dp))
            when {
                data == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                query.isBlank() -> Text(
                    stringResource(R.string.search_where),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(8.dp),
                )
                hits.isEmpty() -> Text(
                    stringResource(R.string.search_none, query.trim()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(8.dp),
                )
                else -> {
                    val groups = remember(hits) { hits.groupBy { it.kind } }
                    LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
                        item(key = "count") {
                            Text(
                                pluralStringResource(R.plurals.search_results, hits.size, hits.size),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                        groups.forEach { (kind, list) ->
                            item(key = "h$kind") {
                                Text(
                                    stringResource(kindTitle(kind)),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(start = 8.dp, top = 14.dp, bottom = 4.dp),
                                )
                            }
                            items(list, key = { h -> "${h.kind}-${h.id}-${h.title.hashCode()}-${h.date}" }) { h -> HitRow(h) { keyboard?.hide(); onOpen(h) } }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HitRow(h: SearchHit, onClick: () -> Unit) {
    val dateText = h.date?.let { d ->
        if (h.kind == SearchKind.BIRTHDAY) d.format(DateTimeFormatter.ofPattern("d MMMM")) else d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    }
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(kindIcon(h.kind), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(h.title.ifBlank { "—" }, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val sub = listOfNotNull(h.detail.takeIf { it.isNotBlank() }, dateText).joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun kindTitle(k: SearchKind): Int = when (k) {
    SearchKind.NOTE -> R.string.tab_notes
    SearchKind.DEADLINE -> R.string.deadlines_title
    SearchKind.DEADLINE_DONE -> R.string.search_kind_done
    SearchKind.TODO -> R.string.cal_kind_todos
    SearchKind.HABIT -> R.string.cal_kind_habits
    SearchKind.MEDICINE -> R.string.medicines_title
    SearchKind.EXPENSE -> R.string.tab_money
    SearchKind.NEWS -> R.string.news_title
    SearchKind.BIRTHDAY -> R.string.cal_kind_birthdays
    SearchKind.MOOD -> R.string.mood_title
}

private fun kindIcon(k: SearchKind): ImageVector = when (k) {
    SearchKind.NOTE -> Icons.AutoMirrored.Rounded.StickyNote2
    SearchKind.DEADLINE -> Icons.Rounded.Event
    SearchKind.DEADLINE_DONE -> Icons.Rounded.EventAvailable
    SearchKind.TODO -> Icons.Rounded.TaskAlt
    SearchKind.HABIT -> Icons.Rounded.Checklist
    SearchKind.MEDICINE -> Icons.Rounded.Medication
    SearchKind.EXPENSE -> Icons.Rounded.Payments
    SearchKind.NEWS -> Icons.Rounded.Newspaper
    SearchKind.BIRTHDAY -> Icons.Rounded.Cake
    SearchKind.MOOD -> Icons.Rounded.Mood
}
