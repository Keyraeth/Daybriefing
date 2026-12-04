package it.daybriefing.app.shopping

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import it.daybriefing.app.data.shopping.ShoppingRepository
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.ConfirmDialog
import it.daybriefing.app.data.db.FoodEntity
import it.daybriefing.app.data.diet.Diet
import it.daybriefing.app.data.diet.DietEntry
import it.daybriefing.app.data.diet.DietMath
import it.daybriefing.app.data.diet.Meal
import it.daybriefing.app.data.diet.Nutrients
import it.daybriefing.app.data.diet.RecipeMath
import it.daybriefing.app.data.diet.NutritionTotal
import it.daybriefing.app.money.CancelButton
import it.daybriefing.app.money.IconLabel
import it.daybriefing.app.money.MenuItem
import it.daybriefing.app.money.MoneySheet
import it.daybriefing.app.money.MoreMenu
import it.daybriefing.app.money.SheetTitle
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** Pannelli delle diete: elenco, dieta aperta, ricerca degli alimenti. */
@Composable
internal fun DietDialogs(vm: ShoppingViewModel) {
    val diets by vm.diets.collectAsStateWithLifecycle()
    val ops by vm.ops.collectAsStateWithLifecycle()
    if (ops.showDiets) {
        DietsSheet(diets.orEmpty(), onOpen = vm::openDiet, onCreate = vm::createDiet, onDismiss = { vm.showDiets(false) })
    }
    ops.openDietId?.let { id ->
        val d = diets?.firstOrNull { it.id == id }
        if (diets != null && d == null) LaunchedEffect(id) { vm.openDiet(null) }
        d?.let { DietSheet(vm, it) }
    }
    ops.search?.let { target -> FoodSearchSheet(vm, target, diets?.firstOrNull { it.id == target.dietId }) }
    // Ricette sopra le diete: si aprono anche dai pasti.
    RecipeDialogs(vm)
}

// ---------------- Testi ----------------

@Composable
internal fun mealLabel(m: Meal): String = stringResource(
    when (m) {
        Meal.BREAKFAST -> R.string.meal_breakfast
        Meal.LUNCH -> R.string.meal_lunch
        Meal.SNACK -> R.string.meal_snack
        Meal.DINNER -> R.string.meal_dinner
    },
)

internal fun mealIcon(m: Meal) = when (m) {
    Meal.BREAKFAST -> Icons.Rounded.FreeBreakfast
    Meal.LUNCH -> Icons.Rounded.LunchDining
    Meal.SNACK -> Icons.Rounded.Cookie
    Meal.DINNER -> Icons.Rounded.DinnerDining
}

internal fun weekdayName(day: Int, style: TextStyle = TextStyle.FULL_STANDALONE): String =
    DayOfWeek.of(day).getDisplayName(style, Locale.getDefault()).replaceFirstChar { it.titlecase(Locale.getDefault()) }

/** 12,5 → "12,5"; 80.0 → "80". */
internal fun num(v: Double, decimals: Int = 1): String =
    // Senza separatore delle migliaia: lo stesso testo deve potersi rileggere nei campi ("1850", non "1.850").
    NumberFormat.getNumberInstance(Locale.getDefault()).apply { maximumFractionDigits = decimals; minimumFractionDigits = 0; isGroupingUsed = false }.format(v)

@Composable
private fun allergenLabel(key: String): String {
    val res = when (key) {
        "gluten" -> R.string.allergen_gluten
        "crustaceans" -> R.string.allergen_crustaceans
        "eggs" -> R.string.allergen_eggs
        "fish" -> R.string.allergen_fish
        "peanuts" -> R.string.allergen_peanuts
        "soybeans" -> R.string.allergen_soybeans
        "milk" -> R.string.allergen_milk
        "nuts" -> R.string.allergen_nuts
        "celery" -> R.string.allergen_celery
        "mustard" -> R.string.allergen_mustard
        "sesame-seeds" -> R.string.allergen_sesame
        "sulphur-dioxide-and-sulphites" -> R.string.allergen_sulphites
        "lupin" -> R.string.allergen_lupin
        "molluscs" -> R.string.allergen_molluscs
        else -> null
    }
    return res?.let { stringResource(it) } ?: key.replace('-', ' ')
}

@Composable
private fun allergensText(raw: String): String = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { allergenLabel(it) }.joinToString(", ")

/** "Marca · 500 g · 120 kcal/100 g". */
@Composable
private fun foodSubtitle(f: FoodEntity, grams: Double? = null): String = listOfNotNull(
    f.brand.ifBlank { null },
    grams?.let { stringResource(R.string.diet_grams, num(it)) } ?: f.quantity.ifBlank { null },
    (DietMath.portion(f, grams)?.kcal ?: f.kcal.takeIf { grams == null })?.let { k ->
        if (grams != null) stringResource(R.string.diet_kcal, num(k, 0)) else stringResource(R.string.diet_kcal_100, num(k, 0))
    },
).joinToString(" · ")

/** Foto scelta dall'utente, altrimenti l'immagine di Open Food Facts, altrimenti un'icona. */
@Composable
internal fun FoodImage(f: FoodEntity, size: androidx.compose.ui.unit.Dp) {
    val context = LocalContext.current
    val model: Any? = f.photo?.let { ShoppingRepository.photoFile(context, it) } ?: f.imageUrl
    Box(Modifier.size(size).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        if (model != null) {
            coil.compose.AsyncImage(
                model = model,
                contentDescription = null,
                // La foto dell'utente riempie il riquadro; le immagini dei prodotti si vedono intere.
                contentScale = if (f.photo != null) ContentScale.Crop else ContentScale.Fit,
                modifier = Modifier.fillMaxSize().background(Color.White),
            )
        } else {
            Icon(Icons.Rounded.Restaurant, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(size * 0.5f))
        }
    }
}

// ---------------- Elenco diete ----------------

@Composable
private fun DietsSheet(diets: List<Diet>, onOpen: (Long) -> Unit, onCreate: (String, Boolean) -> Unit, onDismiss: () -> Unit) {
    var creating by remember { mutableStateOf(false) }
    MoneySheet(onDismiss = onDismiss, fullHeight = true) {
        SheetTitle(stringResource(R.string.diet_title))
        Text(stringResource(R.string.diet_intro), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        diets.forEach { d ->
            ElevatedCard(onClick = { onOpen(d.id) }, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Restaurant, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(d.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOf(
                                stringResource(if (d.byWeekday) R.string.diet_by_weekday_short else R.string.diet_generic_short),
                                pluralStringResource(R.plurals.diet_foods_count, d.entries.size, d.entries.size),
                                d.recipes.size.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.diet_recipes_count, it, it) },
                            ).filterNotNull().joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        FilledTonalButton(onClick = { creating = true }) { IconLabel(Icons.Rounded.Add, stringResource(R.string.diet_new)) }
    }
    if (creating) {
        DietNameDialog(
            title = stringResource(R.string.diet_new),
            initial = "",
            askWeekday = true,
            onSave = { name, weekly -> creating = false; onCreate(name, weekly) },
            onDismiss = { creating = false },
        )
    }
}

@Composable
private fun DietNameDialog(title: String, initial: String, askWeekday: Boolean, onSave: (String, Boolean) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    var weekly by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.diet_name)) },
                    placeholder = { Text(stringResource(R.string.diet_name_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (askWeekday) {
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).toggleable(value = weekly, role = Role.Switch) { weekly = it }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.diet_by_weekday), style = MaterialTheme.typography.bodyLarge)
                            Text(stringResource(R.string.diet_by_weekday_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(checked = weekly, onCheckedChange = null)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, weekly) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.prices_save)) } },
        dismissButton = { CancelButton(onDismiss) },
    )
}

// ---------------- Dieta ----------------

@Composable
private fun DietSheet(vm: ShoppingViewModel, d: Diet) {
    var day by rememberSaveable { mutableIntStateOf(LocalDate.now().dayOfWeek.value) }
    var renaming by remember { mutableStateOf(false) }
    var confirmSplit by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var makingList by remember { mutableStateOf(false) }
    var openEntry by remember { mutableStateOf<Long?>(null) }
    val weekday = if (d.byWeekday) day else 0
    val entries = remember(d, weekday) { d.day(weekday) }
    val dayRecipes = remember(d, weekday) { d.recipesOn(weekday) }
    val allRecipes by vm.recipes.collectAsStateWithLifecycle()
    val total = remember(entries) { DietMath.total(entries) }

    MoneySheet(onDismiss = { vm.openDiet(null) }, fullHeight = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SheetTitle(d.name)
                Text(
                    stringResource(if (d.byWeekday) R.string.diet_by_weekday_short else R.string.diet_generic_short),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            MoreMenu { close ->
                MenuItem(stringResource(R.string.diet_rename), Icons.Rounded.Edit, onClick = { close(); renaming = true })
                MenuItem(
                    stringResource(R.string.diet_show_today), Icons.Rounded.Today,
                    onClick = { close(); vm.setShowToday(d.id, !d.showToday) },
                    trailing = { Checkbox(checked = d.showToday, onCheckedChange = null) },
                )
                if (!d.byWeekday) {
                    MenuItem(stringResource(R.string.diet_split), Icons.Rounded.CalendarViewWeek, onClick = { close(); confirmSplit = true })
                }
                MenuItem(stringResource(R.string.diet_delete), Icons.Rounded.Delete, onClick = { close(); confirmDelete = true })
            }
        }

        // ---- Giorni della settimana ----
        if (d.byWeekday) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..7).forEach { w ->
                    FilterChip(
                        selected = w == day,
                        onClick = { day = w },
                        label = { Text(weekdayName(w, TextStyle.SHORT_STANDALONE)) },
                    )
                }
            }
            Text(weekdayName(day), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }

        NutritionCard(total)

        // ---- Pasti ----
        Meal.entries.forEach { meal ->
            val inMeal = entries.filter { it.meal == meal }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(mealIcon(meal), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(mealLabel(meal), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                DietMath.total(inMeal).nutrients.kcal?.let { k ->
                    Text(stringResource(R.string.diet_kcal, num(k, 0)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { vm.openSearch(FoodTarget(d.id, meal, weekday)) }) {
                    Icon(Icons.Rounded.AddCircleOutline, contentDescription = stringResource(R.string.diet_add_to, mealLabel(meal)))
                }
            }
            val mealRecipes = dayRecipes.filter { it.meal == meal }
            if (inMeal.isEmpty() && mealRecipes.isEmpty()) {
                Text(
                    stringResource(R.string.diet_meal_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 28.dp),
                )
            }
            mealRecipes.forEach { x -> RecipeRow(x.recipe, size = 40.dp) { vm.openRecipe(x.recipe.key, x.id) } }
            inMeal.forEach { e -> EntryRow(e) { openEntry = e.id } }
            // Alimenti che insieme fanno una ricetta salvata: si dice quale, e un tocco la apre.
            val recognized = remember(d, weekday, meal, allRecipes) { RecipeMath.recognizedIn(d, weekday, meal, allRecipes.orEmpty()) }
            recognized.forEach { r ->
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(role = Role.Button) { vm.openRecipe(r.key) }.padding(start = 28.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.recipe_recognized, r.name), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        HorizontalDivider()
        Button(onClick = { makingList = true }, enabled = remember(d) { RecipeMath.dietShoppingNames(d).isNotEmpty() }, modifier = Modifier.fillMaxWidth()) {
            IconLabel(Icons.Rounded.AddShoppingCart, stringResource(R.string.diet_to_shopping))
        }
        Text(
            stringResource(if (d.byWeekday) R.string.diet_to_shopping_week else R.string.diet_to_shopping_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(stringResource(R.string.diet_source), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    openEntry?.let { id ->
        val e = d.entries.firstOrNull { it.id == id }
        if (e == null) {
            LaunchedEffect(id) { openEntry = null }
        } else {
            EntrySheet(vm, e, onDismiss = { openEntry = null })
        }
    }
    if (renaming) {
        DietNameDialog(
            title = stringResource(R.string.diet_rename),
            initial = d.name,
            askWeekday = false,
            onSave = { name, _ -> renaming = false; vm.renameDiet(d.id, name) },
            onDismiss = { renaming = false },
        )
    }
    if (confirmSplit) {
        ConfirmDialog(
            title = stringResource(R.string.diet_split),
            text = stringResource(R.string.diet_split_text),
            confirmLabel = stringResource(R.string.diet_split_confirm),
            onConfirm = { confirmSplit = false; vm.splitByWeekday(d.id) },
            onDismiss = { confirmSplit = false },
        )
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.diet_delete_title),
            text = stringResource(R.string.diet_delete_text),
            confirmLabel = stringResource(R.string.shop_delete),
            onConfirm = { confirmDelete = false; vm.deleteDiet(d.id) },
            onDismiss = { confirmDelete = false },
        )
    }
    if (makingList) {
        DayPicker(
            initial = LocalDate.now(),
            onPick = { day -> makingList = false; vm.shoppingFromDiet(d, day) },
            onClear = { makingList = false; vm.shoppingFromDiet(d, null) },
            onDismiss = { makingList = false },
            clearLabel = R.string.shop_no_date,
        )
    }
}

@Composable
private fun EntryRow(e: DietEntry, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FoodImage(e.food, 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(e.food.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = foodSubtitle(e.food, e.grams)
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Totali del giorno: calorie e macronutrienti degli alimenti con grammi e valori. */
@Composable
private fun NutritionCard(t: NutritionTotal) {
    if (t.count == 0) return
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val n = t.nutrients
            Text(
                n.kcal?.let { stringResource(R.string.diet_kcal, num(it, 0)) } ?: stringResource(R.string.diet_total_none),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            val macros = listOfNotNull(
                n.proteins?.let { stringResource(R.string.nut_proteins) + " " + stringResource(R.string.diet_grams, num(it)) },
                n.carbs?.let { stringResource(R.string.nut_carbs) + " " + stringResource(R.string.diet_grams, num(it)) },
                n.fat?.let { stringResource(R.string.nut_fat) + " " + stringResource(R.string.diet_grams, num(it)) },
            )
            if (macros.isNotEmpty()) Text(macros.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
            if (t.partial) Text(stringResource(R.string.diet_total_partial), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Un alimento della dieta: dati, porzione, modifica e "Togli dal pasto". */
@Composable
private fun EntrySheet(vm: ShoppingViewModel, e: DietEntry, onDismiss: () -> Unit) {
    var editing by remember { mutableStateOf(false) }
    FoodSheet(
        food = e.food,
        grams = e.grams,
        onGrams = { g -> vm.setGrams(e.id, g) },
        confirmText = null,
        onConfirm = {},
        onEdit = { _ -> editing = true },
        onRemove = { vm.removeFromDiet(e.id); onDismiss() },
        onDismiss = onDismiss,
    )
    if (editing) {
        FoodFormSheet(
            vm = vm,
            initial = e.food,
            prefillName = e.food.name,
            askGrams = false,
            onSave = { f, _ -> editing = false; vm.saveFood(f, e.food.photo) },
            onDelete = { editing = false; vm.deleteFood(e.food); onDismiss() },
            onDismiss = { editing = false },
        )
    }
}

// ---------------- Ricerca ----------------

@Composable
private fun FoodSearchSheet(vm: ShoppingViewModel, target: FoodTarget, diet: Diet?) {
    val search by vm.search.collectAsStateWithLifecycle()
    val foods by vm.foods.collectAsStateWithLifecycle()
    val recipes by vm.recipes.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf("") }
    var preview by remember { mutableStateOf<FoodEntity?>(null) }
    var editPreview by remember { mutableStateOf<Pair<FoodEntity, Double?>?>(null) }
    var manual by remember { mutableStateOf(false) }
    val mine = remember(foods, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) foods.take(20) else foods.filter { q in it.name.lowercase() || q in it.brand.lowercase() }.take(20)
    }
    // Un solo risultato: si mostra subito, da confermare.
    LaunchedEffect(search.results) {
        val r = search.results
        if (r != null && r.size == 1) preview = r[0]
    }
    val dismiss = { vm.openSearch(null) }

    MoneySheet(onDismiss = dismiss, spacing = 10.dp, fullHeight = true) {
        SheetTitle(stringResource(R.string.diet_add_to, mealLabel(target.meal)) + if (diet?.byWeekday == true && target.weekday in 1..7) " · " + weekdayName(target.weekday) else "")
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(stringResource(R.string.diet_search)) },
            placeholder = { Text(stringResource(R.string.diet_search_hint)) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); vm.search(query) }),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { focus.clearFocus(); vm.search(query) }, enabled = query.isNotBlank() && !search.loading) {
                IconLabel(Icons.Rounded.TravelExplore, stringResource(R.string.diet_search_online))
            }
            OutlinedButton(onClick = { focus.clearFocus(); manual = true }) { IconLabel(Icons.Rounded.EditNote, stringResource(R.string.diet_manual)) }
        }

        // Ricette salvate: per nome o per ingrediente; entrano nel pasto come una riga sola.
        val myRecipes = remember(recipes, query) { RecipeMath.search(query, recipes.orEmpty()).take(20) }
        if (myRecipes.isNotEmpty()) {
            Text(stringResource(R.string.diet_my_recipes), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            myRecipes.forEach { r -> RecipeRow(r) { vm.addRecipe(target, r.id) } }
        }
        if (mine.isNotEmpty()) {
            Text(stringResource(R.string.diet_my_foods), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            mine.forEach { f -> FoodRow(f) { preview = f } }
        }

        when {
            search.loading -> {
                Text(stringResource(R.string.diet_searching), style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            search.failed -> Text(stringResource(R.string.diet_search_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            search.results?.isEmpty() == true -> Text(stringResource(R.string.diet_search_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            search.results != null -> {
                Text(stringResource(R.string.diet_results), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.diet_results_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                search.results!!.forEach { f -> FoodRow(f) { preview = f } }
                Text(stringResource(R.string.diet_source), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    preview?.let { f ->
        FoodSheet(
            food = f,
            grams = null,
            onGrams = null,
            confirmText = stringResource(R.string.diet_add_to, mealLabel(target.meal)),
            onConfirm = { g -> preview = null; vm.addFood(target, f, g) },
            // Anche un prodotto trovato online si può correggere (o avere una foto propria) prima di aggiungerlo.
            onEdit = { g -> editPreview = f to g },
            onRemove = null,
            onDismiss = { preview = null },
        )
    }
    editPreview?.let { (f, g) ->
        FoodFormSheet(
            vm = vm,
            initial = f,
            prefillName = f.name,
            askGrams = true,
            initialGrams = g,
            onSave = { food, grams -> editPreview = null; preview = null; vm.addFood(target, food, grams, previousPhoto = f.photo) },
            onDelete = null,
            onDismiss = { editPreview = null },
            saveText = stringResource(R.string.diet_add_to, mealLabel(target.meal)),
        )
    }
    if (manual) {
        FoodFormSheet(
            vm = vm,
            initial = null,
            prefillName = query.trim(),
            askGrams = true,
            onSave = { f, g -> manual = false; vm.addFood(target, f, g) },
            onDelete = null,
            onDismiss = { manual = false },
        )
    }
}

@Composable
private fun FoodRow(f: FoodEntity, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FoodImage(f, 48.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(f.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val sub = foodSubtitle(f)
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (f.nutriScore.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            NutriScoreBadge(f.nutriScore)
        }
    }
}

@Composable
private fun NutriScoreBadge(grade: String) {
    val color = when (grade) {
        "a" -> Color(0xFF038141)
        "b" -> Color(0xFF85BB2F)
        "c" -> Color(0xFFFECB02)
        "d" -> Color(0xFFEE8100)
        else -> Color(0xFFE63E11)
    }
    Box(
        Modifier.size(28.dp).clip(CircleShape).background(color).semantics(mergeDescendants = true) {},
        contentAlignment = Alignment.Center,
    ) {
        Text(grade.uppercase(), color = if (grade == "c") Color.Black else Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
    }
}

// ---------------- Scheda alimento ----------------

/**
 * Tutti i dati di un alimento (valori per 100 g e per porzione, ingredienti, allergeni). [confirmText] = aggiunta
 * dalla ricerca (con la porzione da scegliere); [onGrams] = porzione di un alimento già nella dieta.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FoodSheet(
    food: FoodEntity,
    grams: Double?,
    onGrams: ((Double?) -> Unit)?,
    confirmText: String?,
    onConfirm: (Double?) -> Unit,
    /** Modifica dell'alimento (con la porzione scelta qui). */
    onEdit: ((Double?) -> Unit)?,
    onRemove: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var portion by remember(grams) { mutableStateOf(grams) }
    var editingGrams by remember { mutableStateOf(false) }
    MoneySheet(onDismiss = onDismiss, fullHeight = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FoodImage(food, 72.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(food.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
                listOfNotNull(food.brand.ifBlank { null }, food.quantity.ifBlank { null }).joinToString(" · ").takeIf { it.isNotEmpty() }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (food.nutriScore.isNotEmpty()) {
                AssistChip(onClick = {}, label = { Text(stringResource(R.string.food_nutriscore, food.nutriScore.uppercase())) }, leadingIcon = { NutriScoreBadge(food.nutriScore) })
            }
            food.nova?.let { AssistChip(onClick = {}, label = { Text(stringResource(R.string.food_nova, it)) }) }
            if (food.servingSize.isNotBlank()) AssistChip(onClick = {}, label = { Text(stringResource(R.string.food_serving, food.servingSize)) })
        }

        // ---- Porzione ----
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                portion?.let { stringResource(R.string.food_portion, num(it)) } ?: stringResource(R.string.food_portion_none),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { editingGrams = true }) { Text(stringResource(if (portion == null) R.string.food_portion_set else R.string.shop_change_day)) }
        }

        NutritionTable(food, portion)

        if (food.ingredients.isNotBlank()) {
            Text(stringResource(R.string.food_ingredients), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(food.ingredients, style = MaterialTheme.typography.bodySmall)
        }
        if (food.allergens.isNotBlank()) {
            Text(stringResource(R.string.food_allergens), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(allergensText(food.allergens), style = MaterialTheme.typography.bodySmall)
        }
        if (food.barcode.isNotBlank()) {
            Text(stringResource(R.string.food_from_off, food.barcode), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        if (confirmText != null) {
            Button(onClick = { onConfirm(portion) }, modifier = Modifier.fillMaxWidth()) { Text(confirmText) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onEdit != null) {
                TextButton(onClick = { onEdit(portion) }) { IconLabel(Icons.Rounded.Edit, stringResource(R.string.food_edit)) }
            }
            if (onRemove != null) {
                TextButton(onClick = onRemove) { IconLabel(Icons.Rounded.RemoveCircleOutline, stringResource(R.string.food_remove)) }
            }
        }
    }
    if (editingGrams) {
        var text by rememberSaveable { mutableStateOf(portion?.let { num(it) }.orEmpty()) }
        val parsed = DietMath.parseNumber(text)
        AlertDialog(
            onDismissRequest = { editingGrams = false },
            title = { Text(stringResource(R.string.food_portion_title)) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.food_grams)) },
                    suffix = { Text("g") },
                    isError = text.isNotBlank() && parsed == null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val g = parsed?.takeIf { it > 0 }
                    portion = g
                    onGrams?.invoke(g)
                    editingGrams = false
                }, enabled = text.isBlank() || parsed != null) { Text(stringResource(R.string.prices_save)) }
            },
            dismissButton = { CancelButton { editingGrams = false } },
        )
    }
}

@Composable
private fun NutritionTable(food: FoodEntity, grams: Double?) {
    val per100 = Nutrients(food.kcal, food.proteins, food.carbs, food.sugars, food.fat, food.fiber, food.salt)
    val portion = DietMath.portion(food, grams)
    val rows = listOf(
        Triple(R.string.nut_energy, per100.kcal to portion?.kcal, "kcal"),
        Triple(R.string.nut_fat, per100.fat to portion?.fat, "g"),
        Triple(R.string.nut_saturated, food.saturatedFat to food.saturatedFat?.let { v -> grams?.let { v * it / 100 } }, "g"),
        Triple(R.string.nut_carbs, per100.carbs to portion?.carbs, "g"),
        Triple(R.string.nut_sugars, per100.sugars to portion?.sugars, "g"),
        Triple(R.string.nut_fiber, per100.fiber to portion?.fiber, "g"),
        Triple(R.string.nut_proteins, per100.proteins to portion?.proteins, "g"),
        Triple(R.string.nut_salt, per100.salt to portion?.salt, "g"),
    ).filter { it.second.first != null }
    if (rows.isEmpty()) {
        Text(stringResource(R.string.food_no_values), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row {
                Text(stringResource(R.string.food_values), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                Text(stringResource(R.string.food_per_100), style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(80.dp), textAlign = TextAlign.End)
                if (portion != null) {
                    Text(stringResource(R.string.diet_grams, num(grams!!)), style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(80.dp), textAlign = TextAlign.End)
                }
            }
            rows.forEach { (label, values, unit) ->
                val indent = label == R.string.nut_saturated || label == R.string.nut_sugars
                Row {
                    Text(
                        stringResource(label),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f).padding(start = if (indent) 12.dp else 0.dp),
                    )
                    Text("${num(values.first!!, if (unit == "kcal") 0 else 1)} $unit", style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(80.dp), textAlign = TextAlign.End)
                    if (portion != null) {
                        Text(
                            values.second?.let { "${num(it, if (unit == "kcal") 0 else 1)} $unit" } ?: "—",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.width(80.dp),
                            textAlign = TextAlign.End,
                        )
                    }
                }
            }
        }
    }
}

// ---------------- Inserimento a mano ----------------

/** Dati di un alimento scritti dall'utente: tutti facoltativi tranne il nome. Valori per 100 g. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FoodFormSheet(
    vm: ShoppingViewModel,
    initial: FoodEntity?,
    prefillName: String,
    askGrams: Boolean,
    onSave: (FoodEntity, Double?) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
    initialGrams: Double? = null,
    saveText: String? = null,
) {
    fun Double?.text() = this?.let { num(it, 2) }.orEmpty()
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf(initial?.name ?: prefillName) }
    var brand by rememberSaveable { mutableStateOf(initial?.brand.orEmpty()) }
    var quantity by rememberSaveable { mutableStateOf(initial?.quantity.orEmpty()) }
    var grams by rememberSaveable { mutableStateOf(initialGrams?.let { num(it, 2) }.orEmpty()) }
    // Foto scelta qui: una nuova non ancora salvata si cancella se si annulla.
    var photo by rememberSaveable { mutableStateOf(initial?.photo) }
    var loadingPhoto by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf(false) }
    fun dropNewPhoto() = photo?.takeIf { it != initial?.photo }?.let(vm::discardPhoto)
    val picker = rememberPhotoImport(vm, onBusy = { loadingPhoto = it }) { n ->
        dropNewPhoto()
        photo = n
    }
    val cancel = { dropNewPhoto(); onDismiss() }
    var kcal by rememberSaveable { mutableStateOf(initial?.kcal.text()) }
    var proteins by rememberSaveable { mutableStateOf(initial?.proteins.text()) }
    var carbs by rememberSaveable { mutableStateOf(initial?.carbs.text()) }
    var sugars by rememberSaveable { mutableStateOf(initial?.sugars.text()) }
    var fat by rememberSaveable { mutableStateOf(initial?.fat.text()) }
    var saturated by rememberSaveable { mutableStateOf(initial?.saturatedFat.text()) }
    var fiber by rememberSaveable { mutableStateOf(initial?.fiber.text()) }
    var salt by rememberSaveable { mutableStateOf(initial?.salt.text()) }
    var ingredients by rememberSaveable { mutableStateOf(initial?.ingredients.orEmpty()) }
    val allergensShown = initial?.allergens?.let { allergensText(it) }.orEmpty()
    var allergens by rememberSaveable { mutableStateOf(allergensShown) }
    var nutri by rememberSaveable { mutableStateOf(initial?.nutriScore.orEmpty()) }
    var nova by rememberSaveable { mutableStateOf(initial?.nova) }
    var confirmDelete by remember { mutableStateOf(false) }
    val numbers = listOf(grams, kcal, proteins, carbs, sugars, fat, saturated, fiber, salt)
    val invalid = numbers.any { it.isNotBlank() && DietMath.parseNumber(it) == null }

    MoneySheet(onDismiss = cancel, spacing = 10.dp, fullHeight = true, imePadding = true) {
        SheetTitle(stringResource(if (initial == null) R.string.food_new else R.string.food_edit))
        Text(stringResource(R.string.food_form_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FormField(name, { name = it }, R.string.food_name, text = true)
        FormField(brand, { brand = it }, R.string.food_brand, text = true)
        FormField(quantity, { quantity = it }, R.string.food_quantity, text = true)

        // ---- Foto ----
        Text(stringResource(R.string.shop_item_photo), style = MaterialTheme.typography.labelLarge)
        val shown = (initial ?: FoodEntity(name = "")).copy(photo = photo)
        if (shown.photo != null || shown.imageUrl != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.clip(MaterialTheme.shapes.small).clickable(enabled = photo != null, role = Role.Image) { viewing = true }) { FoodImage(shown, 64.dp) }
                Spacer(Modifier.width(10.dp))
                if (photo != null) {
                    TextButton(onClick = { dropNewPhoto(); photo = null }) { Text(stringResource(R.string.shop_photo_remove)) }
                } else {
                    Text(stringResource(R.string.food_photo_online), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { PhotoSourceChips(picker) }
        if (loadingPhoto) LinearProgressIndicator(Modifier.fillMaxWidth())

        if (askGrams) FormField(grams, { grams = it }, R.string.food_grams, suffix = "g")
        Text(stringResource(R.string.food_values_100), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        FormField(kcal, { kcal = it }, R.string.nut_energy, suffix = "kcal")
        FormField(fat, { fat = it }, R.string.nut_fat, suffix = "g")
        FormField(saturated, { saturated = it }, R.string.nut_saturated, suffix = "g")
        FormField(carbs, { carbs = it }, R.string.nut_carbs, suffix = "g")
        FormField(sugars, { sugars = it }, R.string.nut_sugars, suffix = "g")
        FormField(fiber, { fiber = it }, R.string.nut_fiber, suffix = "g")
        FormField(proteins, { proteins = it }, R.string.nut_proteins, suffix = "g")
        FormField(salt, { salt = it }, R.string.nut_salt, suffix = "g")
        Text(stringResource(R.string.food_nutriscore_label), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("a", "b", "c", "d", "e").forEach { g ->
                FilterChip(selected = nutri == g, onClick = { nutri = if (nutri == g) "" else g }, label = { Text(g.uppercase()) })
            }
        }
        Text(stringResource(R.string.food_nova_label), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (1..4).forEach { n -> FilterChip(selected = nova == n, onClick = { nova = if (nova == n) null else n }, label = { Text("$n") }) }
        }
        OutlinedTextField(
            value = ingredients,
            onValueChange = { ingredients = it },
            label = { Text(stringResource(R.string.food_ingredients)) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        FormField(allergens, { allergens = it }, R.string.food_allergens, text = true)
        if (invalid) Text(stringResource(R.string.food_invalid_number), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        Button(
            onClick = {
                fun d(s: String) = DietMath.parseNumber(s)
                val food = (initial ?: FoodEntity(name = "")).copy(
                    name = name.trim(),
                    brand = brand.trim(),
                    quantity = quantity.trim(),
                    kcal = d(kcal), proteins = d(proteins), carbs = d(carbs), sugars = d(sugars), fat = d(fat),
                    saturatedFat = d(saturated), fiber = d(fiber), salt = d(salt),
                    ingredients = ingredients.trim(),
                    // Allergeni non toccati: restano i codici di Open Food Facts (tradotti quando si mostrano).
                    allergens = if (allergens == allergensShown) initial?.allergens.orEmpty() else allergens.trim(),
                    nutriScore = nutri,
                    nova = nova,
                    photo = photo,
                )
                onSave(food, d(grams)?.takeIf { it > 0 })
            },
            enabled = name.isNotBlank() && !invalid && !loadingPhoto,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(saveText ?: stringResource(R.string.prices_save)) }
        if (onDelete != null) {
            TextButton(onClick = { confirmDelete = true }) { IconLabel(Icons.Rounded.Delete, stringResource(R.string.food_delete)) }
        }
    }
    if (viewing) photo?.let { PhotoViewer(ShoppingRepository.photoFile(context, it)) { viewing = false } }
    if (confirmDelete && onDelete != null) {
        ConfirmDialog(
            title = stringResource(R.string.food_delete),
            text = stringResource(R.string.food_delete_text),
            confirmLabel = stringResource(R.string.shop_delete),
            onConfirm = { confirmDelete = false; onDelete() },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun FormField(value: String, onChange: (String) -> Unit, label: Int, text: Boolean = false, suffix: String? = null) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        suffix = suffix?.let { s -> { Text(s) } },
        isError = !text && value.isNotBlank() && DietMath.parseNumber(value) == null,
        singleLine = true,
        keyboardOptions = if (text) KeyboardOptions(capitalization = KeyboardCapitalization.Sentences) else KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
    )
}
