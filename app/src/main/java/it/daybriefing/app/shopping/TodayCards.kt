package it.daybriefing.app.shopping

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.SectionCard
import it.daybriefing.app.data.diet.Diet
import it.daybriefing.app.data.diet.DietMath
import it.daybriefing.app.data.diet.Meal
import it.daybriefing.app.data.diet.Recipe
import it.daybriefing.app.data.diet.RecipeMath
import it.daybriefing.app.data.money.Currencies
import it.daybriefing.app.data.shopping.LoyaltyCard
import it.daybriefing.app.data.shopping.LoyaltyMath
import it.daybriefing.app.data.shopping.ShoppingList
import it.daybriefing.app.ui.theme.StatusColors
import java.time.LocalDate

/** Articoli da comprare mostrati per ogni lista in Oggi; gli altri si vedono aprendo la lista. */
private const val TODAY_ITEMS = 6

/** Riquadro di Oggi: le spese di oggi, con gli articoli da spuntare direttamente. */
@Composable
fun ShoppingTodayCard(
    lists: List<ShoppingList>,
    currency: String,
    onBought: (itemId: Long) -> Unit,
    onOpen: (listId: Long) -> Unit,
    modifier: Modifier = Modifier,
    /** Nella giornata di un'altra persona la lista non si apre: si mostrano tutti gli articoli. */
    maxItems: Int = TODAY_ITEMS,
    /** Carte fedeltà: quella del negozio della lista si apre da qui. Vuota nella giornata di un'altra persona. */
    cards: List<LoyaltyCard> = emptyList(),
    onOpenCard: (cardKey: String) -> Unit = {},
) {
    SectionCard(title = stringResource(R.string.shop_title), icon = Icons.Rounded.ShoppingCart, modifier = modifier) {
        lists.forEachIndexed { i, l ->
            if (i > 0) HorizontalDivider(Modifier.padding(vertical = 8.dp))
            val card = remember(cards, l.store) { LoyaltyMath.cardFor(l.store, cards) }
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.Button) { onOpen(l.id) }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(listTitle(l), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(
                            l.store.takeIf { it.isNotBlank() },
                            if (l.completed) stringResource(R.string.shop_today_done) else pluralStringResource(R.plurals.shop_bought_of, l.boughtCount, l.boughtCount, l.items.size),
                            l.total.shortText(currency),
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (l.completed) StatusColors.Success else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (l.completed) Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = StatusColors.Success)
            }
            if (card != null) {
                Spacer(Modifier.height(4.dp))
                CardChip(card) { onOpenCard(card.key) }
            }
            if (!l.completed) {
                val toBuy = remember(l.items) { l.items.filterNot { it.bought } }
                toBuy.take(maxItems).forEach { item ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Con il nome dell'articolo: TalkBack diceva solo «casella di controllo» (collaudo 25.5).
                        Checkbox(
                            checked = false,
                            onCheckedChange = { onBought(item.id) },
                            modifier = Modifier.semantics { contentDescription = item.name },
                        )
                        Text(item.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        item.priceCents?.let { Text(Currencies.format(it, currency), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                val more = toBuy.size - maxItems
                if (more > 0) {
                    TextButton(onClick = { onOpen(l.id) }) { Text(pluralStringResource(R.plurals.shop_today_more, more, more)) }
                }
            }
        }
    }
}

/** Riquadro di Oggi: cosa mangiare oggi secondo le diete scelte, pasto per pasto. */
@Composable
fun DietTodayCard(
    diets: List<Diet>,
    today: LocalDate,
    /** Apre la dieta; null = la dieta non si apre (giornata dell'altra persona). */
    onOpen: ((dietId: Long) -> Unit)?,
    modifier: Modifier = Modifier,
    /** Ricette salvate, per dire quali fanno gli alimenti di un pasto (vuoto = non si cercano). */
    recipes: List<Recipe> = emptyList(),
    /** Apre una ricetta; il secondo valore è la sua riga nel pasto, se c'è. null = le ricette non si aprono. */
    onOpenRecipe: ((recipe: Recipe, dietRecipeId: Long?) -> Unit)? = null,
) {
    SectionCard(title = stringResource(R.string.section_diet), icon = Icons.Rounded.Restaurant, modifier = modifier) {
        diets.forEachIndexed { i, d ->
            if (i > 0) HorizontalDivider(Modifier.padding(vertical = 8.dp))
            val weekday = today.dayOfWeek.value
            val entries = remember(d, today) { d.day(weekday) }
            val dayRecipes = remember(d, today) { d.recipesOn(weekday) }
            val kcal = remember(entries) { DietMath.total(entries).nutrients.kcal }
            Column(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                    .then(if (onOpen != null) Modifier.clickable(role = Role.Button) { onOpen(d.id) } else Modifier)
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        d.name + if (d.byWeekday) " · " + weekdayName(today.dayOfWeek.value) else "",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    kcal?.let { Text(stringResource(R.string.diet_kcal, num(it, 0)), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                Meal.entries.forEach { meal ->
                    val inMeal = entries.filter { it.meal == meal }
                    // Ricette del pasto: messe nella dieta, poi quelle che gli alimenti fanno insieme.
                    val mealRecipes = remember(d, today, meal, recipes) {
                        dayRecipes.filter { it.meal == meal }.map { it.recipe to it.id } +
                            RecipeMath.recognizedIn(d, weekday, meal, recipes).map { it to null }
                    }
                    if (inMeal.isNotEmpty() || mealRecipes.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(mealIcon(meal), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(mealLabel(meal), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                mealRecipes.forEach { (r, rowId) ->
                                    val openLabel = stringResource(R.string.recipe_open, r.name)
                                    Row(
                                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                                            .then(if (onOpenRecipe != null) Modifier.clickable(role = Role.Button, onClickLabel = openLabel) { onOpenRecipe(r, rowId) } else Modifier)
                                            .padding(vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(r.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                                if (inMeal.isNotEmpty()) Text(inMeal.joinToString(", ") { it.food.name }, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}
