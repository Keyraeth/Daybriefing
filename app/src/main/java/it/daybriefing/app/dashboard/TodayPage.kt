package it.daybriefing.app.dashboard

import it.daybriefing.app.deadlines.DeadlinesCard
import it.daybriefing.app.health.CycleCard
import it.daybriefing.app.health.HealthViewModel
import it.daybriefing.app.health.MedicinesCard
import it.daybriefing.app.health.MoodCard
import it.daybriefing.app.model.NewsItem
import androidx.compose.material.icons.automirrored.rounded.EventNote
import it.daybriefing.app.news.NewsCard
import it.daybriefing.app.parcels.ParcelDialogs
import it.daybriefing.app.parcels.ParcelsTodayCard
import it.daybriefing.app.parcels.ParcelViewModel
import it.daybriefing.app.prices.PriceDialogs
import it.daybriefing.app.prices.PricesTodayCard
import it.daybriefing.app.prices.PriceViewModel
import it.daybriefing.app.shopping.DietTodayCard
import it.daybriefing.app.shopping.ShoppingTodayCard
import it.daybriefing.app.shopping.ShoppingViewModel
import it.daybriefing.app.tasks.TasksCard
import it.daybriefing.app.weather.WeatherCard
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.*
import it.daybriefing.app.data.support.TodayInvite
import it.daybriefing.app.support.InviteCard
import kotlinx.coroutines.delay
import it.daybriefing.app.model.SectionType
import it.daybriefing.app.model.LocalFahrenheit
import it.daybriefing.app.model.formatTemp
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.platform.LocalContext
import it.daybriefing.app.data.ItalianAd
import kotlinx.coroutines.CoroutineScope
import it.daybriefing.app.model.Deadline
import it.daybriefing.app.model.Medicine
import it.daybriefing.app.model.Todo

/**
 * Cosa apre la pagina di 'Oggi' toccando i suoi riquadri: pannelli e schede stanno in `DashboardScreen`, che li tiene
 * aperti anche cambiando scheda (i loro `rememberSaveable` restano lì).
 */
internal class TodayPageActions(
    val onAddCity: () -> Unit,
    /** Città che il riquadro del meteo mostra adesso (la scheda Meteo si apre su quella). */
    val onShownCity: (String?) -> Unit,
    /** Scheda Meteo sulla città che si stava guardando. */
    val onOpenWeather: () -> Unit,
    /** Scheda Spese su «Spedizioni e prodotti» (più di una spedizione o di un prodotto). */
    val onOpenTracking: () -> Unit,
    val onOpenTab: (AppTab) -> Unit,
    val onOpenDeadline: (Deadline) -> Unit,
    val onArchive: () -> Unit,
    val onOpenMedicine: (Medicine) -> Unit,
    val onMedicineHistory: () -> Unit,
    val onEditTask: (Long) -> Unit,
    val onTaskHistory: () -> Unit,
    val onEditTodo: (Todo) -> Unit,
    val onAddTodo: () -> Unit,
    val onOpenArticle: (NewsItem) -> Unit,
    val onManageSources: () -> Unit,
    val onMood: () -> Unit,
    val onCycle: () -> Unit,
    /** «Sostieni» dell'invito a donare (versione GitHub): apre «Sostieni Daybriefing». */
    val onOpenSupport: () -> Unit,
)

/**
 * La pagina di 'Oggi': saluto con le chip, avviso offline, riquadri delle sezioni nell'ordine di [state], «trascina per
 * aggiornare» (consolidamento, capitolo 8: prima era una funzione dentro `DashboardScreen`, con lo stesso codice).
 * [listState], [seen] e [scope] arrivano da `DashboardScreen`, così la posizione nella lista e le animazioni d'entrata
 * restano tornando da un'altra scheda, come prima.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TodayPage(
    padding: PaddingValues,
    state: DashboardUiState,
    vm: DashboardViewModel,
    health: HealthViewModel,
    shoppingVm: ShoppingViewModel,
    parcelsVm: ParcelViewModel,
    pricesVm: PriceViewModel,
    listState: LazyListState,
    seen: MutableSet<Any>,
    scope: CoroutineScope,
    now: LocalTime,
    a: TodayPageActions,
) {
    // Lo stato sempre aggiornato per `snapshotFlow` qui sotto: [state] è un valore che non cambia, e letto lì dentro
    // l'indicatore di «trascina per aggiornare» non si sarebbe più fermato (prima si leggeva lo stato della schermata).
    val currentState by rememberUpdatedState(state)
    // L'indicatore in alto compare solo quando è l'utente a trascinare verso il basso.
    var pulled by remember { mutableStateOf(false) }
    val shoppingCurrency by shoppingVm.currency.collectAsStateWithLifecycle()
    val recipes by shoppingVm.recipes.collectAsStateWithLifecycle()
    val loyaltyCards by shoppingVm.cards.collectAsStateWithLifecycle()
    ParcelDialogs(parcelsVm, request = null, onRequestHandled = {})
    PriceDialogs(pricesVm, addRequest = null, onAddRequestHandled = {})
    // L'indicatore deve passare da "in corso" a "finito" anche quando i dati arrivano subito dalla cache:
    // resta visibile almeno un attimo, poi si chiude appena il meteo è pronto.
    // L'indicatore in alto segue solo il meteo (veloce); le notizie si aggiornano in background col loro indicatore.
    LaunchedEffect(pulled) {
        if (pulled) {
            delay(350)
            snapshotFlow { currentState.weather.loading }.first { loading -> !loading }
            pulled = false
        }
    }
    PullToRefreshBox(
      isRefreshing = pulled,
      onRefresh = {
          pulled = true
          vm.refreshAll()
      },
      modifier = Modifier.padding(top = padding.calculateTopPadding()),
    ) {
    // Su tablet e in orizzontale le schede restano leggibili: colonna centrata, larga al massimo 680 dp.
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
      LazyColumn(
          state = listState,
          modifier = Modifier
              .fillMaxHeight()
              .widthIn(max = 680.dp)
              .fillMaxWidth(),
          contentPadding = PaddingValues(
              start = 16.dp,
              end = 16.dp,
              top = 4.dp,
              bottom = padding.calculateBottomPadding() + 140.dp, // spazio per il FAB
          ),
          verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
          item(key = "header") {
              SummaryHeader(
                  state = state,
                  onJump = { type ->
                      // Se la sezione è compressa, toccando il suo riquadro in alto si riapre.
                      if (type in state.collapsed) vm.toggleCollapsed(type)
                      val index = state.sections.indexOf(type)
                      // Prima delle sezioni: saluto, avviso offline e invito, se ci sono.
                      val above = 1 + (if (state.offline) 1 else 0) + (if (state.invite != TodayInvite.NONE) 1 else 0)
                      if (index >= 0) scope.launch { listState.animateScrollToItem(index + above) }
                  },
                  modifier = Modifier.entrance("header", 0, seen),
              )
          }
          if (state.offline) {
              item(key = "offline") {
                  Surface(
                      color = MaterialTheme.colorScheme.secondaryContainer,
                      shape = MaterialTheme.shapes.medium,
                      modifier = Modifier.animateItem().fillMaxWidth(),
                  ) {
                      Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                          Icon(Icons.Rounded.CloudOff, contentDescription = null, modifier = Modifier.size(20.dp))
                          Spacer(Modifier.width(10.dp))
                          Text(stringResource(R.string.offline_banner), style = MaterialTheme.typography.bodyMedium)
                      }
                  }
              }
          }
          // Invito sotto il saluto (scelta dell'utente del 02/12/2026: «In cima, sotto il saluto»): recensione nella
          // versione Play, donazione nella versione GitHub.
          if (state.invite != TodayInvite.NONE) {
              item(key = "invite") {
                  InviteCard(state.invite, onClose = vm::closeInvite, onSupport = a.onOpenSupport, modifier = Modifier.animateItem())
              }
          }
          itemsIndexed(state.sections, key = { _, type -> type }) { i, type ->
              val m = Modifier
                  .animateItem(
                      placementSpec = spring(
                          stiffness = Spring.StiffnessMediumLow,
                          visibilityThreshold = IntOffset.VisibilityThreshold,
                      ),
                  )
                  .entrance(type, i + 1, seen)
              // Spesa e dieta: si apre la lista (la prima ancora da fare) o la dieta, non la scheda Spese.
              val openSection: () -> Unit = when (type) {
                  SectionType.SHOPPING -> fun() {
                      val l = state.shoppingToday.firstOrNull { !it.completed } ?: state.shoppingToday.firstOrNull() ?: return
                      shoppingVm.openList(l.id)
                  }
                  SectionType.DIET -> fun() {
                      val d = state.dietsToday.firstOrNull() ?: return
                      shoppingVm.openDiet(d.id)
                  }
                  // Una sola spedizione o un solo prodotto: si apre il dettaglio; più di uno: la scheda Spese.
                  SectionType.PARCELS -> fun() {
                      state.parcelsToday.singleOrNull()?.let { parcelsVm.open(it.id) } ?: a.onOpenTracking()
                  }
                  SectionType.PRICES -> fun() {
                      state.pricesBelow.singleOrNull()?.let { pricesVm.open(it.id) } ?: a.onOpenTracking()
                  }
                  // Meteo: la scheda si apre sulla città che si stava guardando qui.
                  SectionType.WEATHER -> fun() {
                      a.onOpenWeather()
                  }
                  // Le altre aprono la loro scheda. Scritte una per una (prima un `else`): una sezione nuova
                  // deve decidere qui cosa apre.
                  SectionType.DEADLINES, SectionType.MEDICINES, SectionType.TASKS, SectionType.NEWS,
                  SectionType.MOOD, SectionType.CYCLE -> fun() { a.onOpenTab(AppTab.of(type)) }
              }
              // Toccando l'icona di una sezione la si comprime alla sola intestazione (scelta ricordata).
              CompositionLocalProvider(
                  LocalSectionCollapse provides SectionCollapse(type in state.collapsed) { vm.toggleCollapsed(type) },
                  LocalSectionOpen provides openSection,
              ) {
              when (type) {
                  SectionType.WEATHER -> WeatherCard(
                      weather = state.weather,
                      onAddCity = a.onAddCity,
                      onRemoveCity = vm::removeCity,
                      onRetry = vm::refreshWeather,
                      modifier = m,
                      notes = weatherNotes(state),
                      onShownCity = a.onShownCity,
                      offline = state.offline,
                  )
                  SectionType.DEADLINES -> DeadlinesCard(
                      deadlines = state.visibleDeadlines,
                      next = state.nextDeadline,
                      today = state.today,
                      onDone = vm::markDeadlineDone,
                      onOpen = a.onOpenDeadline,
                      birthdays = state.visibleBirthdays,
                      onArchive = if (state.deadlineArchive.isNotEmpty()) (a.onArchive) else null,
                      modifier = m,
                  )
                  SectionType.MEDICINES -> MedicinesCard(
                      doses = state.doses,
                      medicines = state.medicines,
                      now = now,
                      onToggle = vm::toggleDose,
                      onOpen = a.onOpenMedicine,
                      onHistory = a.onMedicineHistory,
                      asNeededToday = remember(state.intakes, state.today) { state.asNeededToday },
                      onTakeAsNeeded = health::takeAsNeeded,
                      modifier = m,
                  )
                  SectionType.TASKS -> TasksCard(
                      tasks = state.tasks,
                      currentRun = state.taskStats?.currentRun ?: 0,
                      onToggle = vm::toggleTask,
                      onEdit = a.onEditTask,
                      onHistory = a.onTaskHistory,
                      modifier = m,
                      todos = state.todos,
                      undated = state.undatedTodos,
                      upcoming = state.upcomingTodos,
                      onToggleTodo = vm::toggleTodo,
                      onEditTodo = a.onEditTodo,
                      onAddTodo = a.onAddTodo,
                  )
                  SectionType.NEWS -> NewsCard(
                      items = state.news,
                      newCount = state.newsUnread,
                      loading = state.newsLoading,
                      onOpen = { item ->
                          vm.markNewsRead(item)
                          // L'articolo si legge dentro Daybriefing (testo o pagina completa).
                          a.onOpenArticle(item)
                      },
                      onMarkAllRead = vm::markAllNewsRead,
                      onManage = a.onManageSources,
                      onSave = vm::swipeSaveNews,
                      onIgnore = vm::hideNews,
                      modifier = m,
                  )
                  SectionType.MOOD -> MoodCard(
                      today = state.moods[state.today],
                      week = remember(state.moods, state.today, state.intakes, state.medicineHistory) { vm.moodWeek(state) },
                      onPick = vm::pickMood,
                      onOpen = a.onMood,
                      modifier = m,
                  )
                  SectionType.CYCLE -> state.cycle?.let { info ->
                      CycleCard(info, onStart = vm::startPeriod, onEnd = vm::endPeriod, onOpen = a.onCycle, modifier = m)
                  }
                  SectionType.SHOPPING -> ShoppingTodayCard(
                      lists = state.shoppingToday,
                      currency = shoppingCurrency,
                      onBought = { id -> shoppingVm.setBought(id, true) },
                      onOpen = shoppingVm::openList,
                      modifier = m,
                      cards = loyaltyCards,
                      onOpenCard = shoppingVm::openCard,
                  )
                  SectionType.DIET -> DietTodayCard(
                      state.dietsToday, state.today, onOpen = shoppingVm::openDiet, modifier = m,
                      recipes = recipes.orEmpty(), onOpenRecipe = { r, row -> shoppingVm.openRecipe(r.key, row) },
                  )
                  SectionType.PARCELS -> ParcelsTodayCard(state.parcelsToday, onOpen = parcelsVm::open, modifier = m)
                  SectionType.PRICES -> PricesTodayCard(state.pricesBelow, onOpen = pricesVm::open, modifier = m)
              }
              }
          }
      }
    }
    }
}

/** Righe in più nel riquadro del meteo: pollini alti (per chi ha indicato le allergie) e meteo del prossimo impegno. */
@Composable
private fun weatherNotes(state: DashboardUiState): List<Pair<ImageVector, String>> = buildList {
    pollenHighText(state)?.let { add(Icons.Rounded.Grass to it) }
    // Il primo impegno fuori città (di solito il più vicino nel tempo).
    state.eventWeather.firstOrNull()?.let { e ->
        // "Evento a Milano domani: …": il giorno va dentro la frase, in minuscolo. Gli impegni coprono 48 ore: oltre
        // domani giorno e data come nella scheda Meteo (`EventWeatherRow`); prima diceva «domani» anche per dopodomani.
        val day = when (e.start.toLocalDate()) {
            state.today -> stringResource(R.string.todo_today).lowercase(Locale.getDefault())
            state.today.plusDays(1) -> stringResource(R.string.events_tomorrow).lowercase(Locale.getDefault())
            else -> e.start.format(DateTimeFormatter.ofPattern("EEE d"))
        }
        add(
            Icons.AutoMirrored.Rounded.EventNote to ItalianAd.text(
                LocalContext.current.resources,
                stringResource(R.string.events_weather_line, day, e.place, formatTemp(e.temp, LocalFahrenheit.current), e.rainChance),
                e.place,
            ),
        )
    }
}
