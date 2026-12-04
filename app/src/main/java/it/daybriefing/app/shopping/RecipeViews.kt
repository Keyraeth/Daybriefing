package it.daybriefing.app.shopping

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.ConfirmDialog
import it.daybriefing.app.dashboard.components.singleLineWidth
import it.daybriefing.app.data.diet.Recipe
import it.daybriefing.app.data.diet.RecipeIngredient
import it.daybriefing.app.data.diet.RecipeMath
import it.daybriefing.app.data.shopping.ShoppingRepository
import it.daybriefing.app.money.IconLabel
import it.daybriefing.app.money.MenuItem
import it.daybriefing.app.money.MoneySheet
import it.daybriefing.app.money.MoreMenu
import it.daybriefing.app.money.SheetTitle
import java.time.LocalDate

/** Pannelli delle ricette: elenco, ricetta aperta, modifica. Sopra quelli delle diete, che le aprono. */
@Composable
internal fun RecipeDialogs(vm: ShoppingViewModel) {
    val recipes by vm.recipes.collectAsStateWithLifecycle()
    // Con quelle che gli altri condividono con me: si vedono nell'elenco e si aprono, ma non si modificano.
    val all by vm.allRecipes.collectAsStateWithLifecycle()
    val ops by vm.ops.collectAsStateWithLifecycle()
    if (ops.showRecipes) {
        RecipesSheet(all.orEmpty(), onOpen = { vm.openRecipe(it) }, onCreate = { vm.editRecipe(0) }, onDismiss = { vm.showRecipes(false) })
    }
    ops.openRecipe?.let { open ->
        val r = all?.firstOrNull { it.key == open.recipeKey }
        if (all != null && r == null) LaunchedEffect(open) { vm.openRecipe(null) }
        r?.let {
            RecipeSheet(
                it,
                onDismiss = { vm.openRecipe(null) },
                onMakeList = { day -> vm.shoppingFromRecipe(it, day) },
                onEdit = if (it.mine) ({ vm.editRecipe(it.id) }) else null,
                onDelete = if (it.mine) ({ vm.deleteRecipe(it.id) }) else null,
                onRemoveFromDiet = open.dietRecipeId?.takeIf { _ -> it.mine }?.let { row -> { vm.removeRecipeFromDiet(row) } },
            )
        }
    }
    ops.editRecipeId?.let { id ->
        val r = if (id == 0L) null else recipes?.firstOrNull { it.id == id }
        if (id != 0L && recipes != null && r == null) LaunchedEffect(id) { vm.editRecipe(null) }
        if (id == 0L || r != null) RecipeFormSheet(vm, r)
    }
}

/** Foto della ricetta, altrimenti un'icona. */
@Composable
internal fun RecipeImage(photo: String?, size: Dp) {
    val context = LocalContext.current
    Box(Modifier.size(size).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        if (photo != null) {
            coil.compose.AsyncImage(
                model = ShoppingRepository.photoFile(context, photo),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(size * 0.5f))
        }
    }
}

/** "3 ingredienti · Per 2 persone", con chi la condivide se è di un'altra persona. */
@Composable
private fun recipeSubtitle(r: Recipe): String = listOfNotNull(
    if (r.ingredients.isEmpty()) stringResource(R.string.recipe_ingredients_none)
    else pluralStringResource(R.plurals.recipe_ingredients_count, r.ingredients.size, r.ingredients.size),
    r.servings?.let { pluralStringResource(R.plurals.recipe_servings_count, it, it) },
    if (r.mine) null else recipeOwner(r),
).joinToString(" · ")

/** «Condivisa da Anna». */
@Composable
private fun recipeOwner(r: Recipe) = stringResource(R.string.recipe_shared_by, r.ownerName ?: stringResource(R.string.sharing_no_name))

/** Una ricetta in un elenco (Ricette, ricerca della dieta, pasto della dieta). */
@Composable
internal fun RecipeRow(r: Recipe, size: Dp = 48.dp, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RecipeImage(r.photo, size)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(r.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(recipeSubtitle(r), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}

// ---------------- Elenco ----------------

@Composable
private fun RecipesSheet(recipes: List<Recipe>, onOpen: (String) -> Unit, onCreate: () -> Unit, onDismiss: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val found = remember(recipes, query) { RecipeMath.search(query, recipes) }
    MoneySheet(onDismiss = onDismiss, spacing = 10.dp, fullHeight = true, imePadding = true) {
        SheetTitle(stringResource(R.string.recipe_title))
        Text(stringResource(R.string.recipe_intro), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (recipes.isNotEmpty()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(stringResource(R.string.recipe_search)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (recipes.isNotEmpty() && found.isEmpty()) {
            Text(stringResource(R.string.recipe_search_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        found.forEach { r -> key(r.key) { RecipeRow(r) { onOpen(r.key) } } }
        FilledTonalButton(onClick = onCreate) { IconLabel(Icons.Rounded.Add, stringResource(R.string.recipe_new)) }
    }
}

// ---------------- Ricetta ----------------

/**
 * Ricetta aperta. [onEdit] e [onDelete] null = niente menu (ricette degli altri, 01/12/2026); [onRemoveFromDiet] =
 * «Togli dal pasto», se la si è aperta da un pasto della dieta. [onMakeList] riceve il giorno (null = senza data).
 */
@Composable
internal fun RecipeSheet(
    r: Recipe,
    onDismiss: () -> Unit,
    onMakeList: (LocalDate?) -> Unit,
    onEdit: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onRemoveFromDiet: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    var makingList by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<String?>(null) }
    MoneySheet(onDismiss = onDismiss, fullHeight = true) {
        val hasMenu = onEdit != null || onDelete != null
        val photo: @Composable () -> Unit = {
            Box(Modifier.clip(MaterialTheme.shapes.small).clickable(enabled = r.photo != null, role = Role.Image) { viewing = r.photo }) {
                RecipeImage(r.photo, 72.dp)
            }
        }
        val menu: @Composable () -> Unit = {
            if (hasMenu) MoreMenu { close ->
                onEdit?.let { MenuItem(stringResource(R.string.recipe_edit), Icons.Rounded.Edit, onClick = { close(); it() }) }
                if (onDelete != null) MenuItem(stringResource(R.string.recipe_delete), Icons.Rounded.Delete, onClick = { close(); confirmDelete = true })
            }
        }
        val title: @Composable (Modifier) -> Unit = { m ->
            Column(m) {
                SheetTitle(r.name)
                r.servings?.let {
                    Text(pluralStringResource(R.plurals.recipe_servings_count, it, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!r.mine) Text(recipeOwner(r), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
            }
        }
        val longestWord = singleLineWidth(r.name.split(' '), MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold))
        BoxWithConstraints {
            // Il titolo va sotto la foto se accanto (foto 72 dp, spazio 14, menu 48) non ci sta la parola più lunga del
            // nome: con il carattere del telefono al massimo andava a capo a metà parola («pomodo / ro», 01/12/2026, R1
            // del giro 16).
            if (maxWidth - 86.dp - (if (hasMenu) 48.dp else 0.dp) >= longestWord) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    photo()
                    Spacer(Modifier.width(14.dp))
                    title(Modifier.weight(1f))
                    menu()
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        photo()
                        Spacer(Modifier.weight(1f))
                        menu()
                    }
                    title(Modifier.fillMaxWidth())
                }
            }
        }

        Text(stringResource(R.string.recipe_ingredients), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (r.ingredients.isEmpty()) {
            Text(stringResource(R.string.recipe_ingredients_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        r.ingredients.forEach { i ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (i.photo != null) {
                    PhotoThumb(ShoppingRepository.photoFile(context, i.photo), 40.dp) { viewing = i.photo }
                } else {
                    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Circle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(8.dp))
                    }
                }
                Spacer(Modifier.width(12.dp))
                Text(i.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                if (i.quantity.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Text(i.quantity, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (r.steps.isNotBlank()) {
            Text(stringResource(R.string.recipe_steps), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(r.steps, style = MaterialTheme.typography.bodyMedium)
        }

        HorizontalDivider()
        Button(onClick = { makingList = true }, enabled = r.ingredients.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
            IconLabel(Icons.Rounded.AddShoppingCart, stringResource(R.string.diet_to_shopping))
        }
        Text(stringResource(R.string.recipe_to_shopping_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (onRemoveFromDiet != null) {
            TextButton(onClick = onRemoveFromDiet) { IconLabel(Icons.Rounded.RemoveCircleOutline, stringResource(R.string.food_remove)) }
        }
    }
    viewing?.let { PhotoViewer(ShoppingRepository.photoFile(context, it)) { viewing = null } }
    if (confirmDelete && onDelete != null) {
        ConfirmDialog(
            title = stringResource(R.string.recipe_delete_title),
            text = stringResource(R.string.recipe_delete_text),
            confirmLabel = stringResource(R.string.shop_delete),
            onConfirm = { confirmDelete = false; onDelete() },
            onDismiss = { confirmDelete = false },
        )
    }
    if (makingList) {
        DayPicker(
            initial = LocalDate.now(),
            onPick = { day -> makingList = false; onMakeList(day) },
            onClear = { makingList = false; onMakeList(null) },
            onDismiss = { makingList = false },
            clearLabel = R.string.shop_no_date,
        )
    }
}

// ---------------- Modifica ----------------

/** Riga di ingrediente in modifica; [key] tiene ferma la riga sullo schermo (negativa = nuova). */
private data class IngredientDraft(val key: Long, val name: String = "", val quantity: String = "", val photo: String? = null)

private val draftsSaver = Saver<SnapshotStateList<IngredientDraft>, List<String>>(
    save = { list -> list.flatMap { listOf(it.key.toString(), it.name, it.quantity, it.photo.orEmpty()) } },
    restore = { flat ->
        flat.chunked(4).map { (k, n, q, p) -> IngredientDraft(k.toLong(), n, q, p.ifEmpty { null }) }.toMutableStateList()
    },
)

/** Ricetta nuova ([initial] null) o da modificare: nome, persone, foto, ingredienti con quantità e foto, procedimento. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecipeFormSheet(vm: ShoppingViewModel, initial: Recipe?) {
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf(initial?.name.orEmpty()) }
    var servings by rememberSaveable { mutableStateOf(initial?.servings?.toString().orEmpty()) }
    var steps by rememberSaveable { mutableStateOf(initial?.steps.orEmpty()) }
    var photo by rememberSaveable { mutableStateOf(initial?.photo) }
    val drafts = rememberSaveable(saver = draftsSaver) {
        (initial?.ingredients.orEmpty().map { IngredientDraft(it.id, it.name, it.quantity, it.photo) }
            .ifEmpty { listOf(IngredientDraft(-1)) }).toMutableStateList()
    }
    var nextKey by rememberSaveable { mutableLongStateOf(-2L) }
    var loadingPhoto by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<String?>(null) }
    // Foto già salvate con la ricetta: le altre sono nuove e si cancellano se si cambiano o si annulla.
    val savedPhotos = remember(initial) { (initial?.ingredients.orEmpty().mapNotNull { it.photo } + listOfNotNull(initial?.photo)).toSet() }
    fun dropIfNew(p: String?) { if (p != null && p !in savedPhotos) vm.discardPhoto(p) }

    val recipePicker = rememberPhotoImport(vm, onBusy = { loadingPhoto = it }) { n -> dropIfNew(photo); photo = n }
    // Una sola scelta di foto per tutti gli ingredienti: si ricorda per quale riga. Mentre una foto si copia le altre
    // scelte sono spente, così non finisce nella riga sbagliata.
    var photoFor by rememberSaveable { mutableStateOf<Long?>(null) }
    val ingredientPicker = rememberPhotoImport(vm, onBusy = { loadingPhoto = it }) { n ->
        val i = drafts.indexOfFirst { it.key == photoFor }
        if (i >= 0) { dropIfNew(drafts[i].photo); drafts[i] = drafts[i].copy(photo = n) } else dropIfNew(n)
        photoFor = null
    }
    val cancel = {
        (drafts.map { it.photo } + photo).forEach { dropIfNew(it) }
        vm.editRecipe(null)
    }
    val servingsValue = servings.trim().toIntOrNull()
    val servingsInvalid = servings.isNotBlank() && (servingsValue == null || servingsValue <= 0)

    MoneySheet(onDismiss = cancel, spacing = 10.dp, fullHeight = true, imePadding = true) {
        SheetTitle(stringResource(if (initial == null) R.string.recipe_new else R.string.recipe_edit))
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(R.string.recipe_name)) },
            placeholder = { Text(stringResource(R.string.recipe_name_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = servings,
            onValueChange = { servings = it.filter(Char::isDigit).take(3) },
            label = { Text(stringResource(R.string.recipe_servings)) },
            isError = servingsInvalid,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )

        // ---- Foto della ricetta ----
        Text(stringResource(R.string.recipe_photo), style = MaterialTheme.typography.labelLarge)
        photo?.let { p ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                PhotoThumb(ShoppingRepository.photoFile(context, p), 64.dp) { viewing = p }
                Spacer(Modifier.width(10.dp))
                TextButton(onClick = { dropIfNew(p); photo = null }) { Text(stringResource(R.string.shop_photo_remove)) }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { PhotoSourceChips(recipePicker, enabled = !loadingPhoto) }

        // ---- Ingredienti ----
        Text(stringResource(R.string.recipe_ingredients), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        drafts.forEachIndexed { index, d ->
            key(d.key) {
                IngredientEditor(
                    draft = d,
                    photoEnabled = !loadingPhoto,
                    onChange = { drafts[index] = it },
                    onPhoto = { camera -> photoFor = d.key; if (camera) ingredientPicker.camera() else ingredientPicker.gallery() },
                    onRemovePhoto = { dropIfNew(d.photo); drafts[index] = d.copy(photo = null) },
                    onViewPhoto = { viewing = d.photo },
                    onRemove = { dropIfNew(d.photo); drafts.removeAt(index) },
                )
            }
        }
        TextButton(onClick = { drafts.add(IngredientDraft(nextKey)); nextKey -= 1 }) {
            IconLabel(Icons.Rounded.Add, stringResource(R.string.recipe_ingredient_add))
        }
        if (loadingPhoto) LinearProgressIndicator(Modifier.fillMaxWidth())

        OutlinedTextField(
            value = steps,
            onValueChange = { steps = it },
            label = { Text(stringResource(R.string.recipe_steps)) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = {
                // Righe senza nome: non si salvano; la loro foto nuova si toglie.
                drafts.filter { it.name.isBlank() }.forEach { dropIfNew(it.photo) }
                vm.saveRecipe(
                    Recipe(
                        id = initial?.id ?: 0,
                        name = name.trim(),
                        servings = servingsValue,
                        steps = steps,
                        photo = photo,
                        ingredients = drafts.filter { it.name.isNotBlank() }.map { RecipeIngredient(0, it.name.trim(), it.quantity.trim(), it.photo) },
                        createdAt = initial?.createdAt ?: 0,
                    ),
                )
            },
            enabled = name.isNotBlank() && !servingsInvalid && !loadingPhoto,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.prices_save)) }
    }
    viewing?.let { PhotoViewer(ShoppingRepository.photoFile(context, it)) { viewing = null } }
}

/** Un ingrediente in modifica: foto (tocco = fotocamera, galleria, togli), nome, quantità, togli. */
@Composable
private fun IngredientEditor(
    draft: IngredientDraft,
    photoEnabled: Boolean,
    onChange: (IngredientDraft) -> Unit,
    onPhoto: (camera: Boolean) -> Unit,
    onRemovePhoto: () -> Unit,
    onViewPhoto: () -> Unit,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val nameLabel = stringResource(R.string.recipe_ingredient_name)
    val quantityLabel = stringResource(R.string.recipe_ingredient_quantity)
    val nameWidth = singleLineWidth(listOf(nameLabel), MaterialTheme.typography.bodyLarge)
    val quantityWidth = singleLineWidth(listOf(quantityLabel), MaterialTheme.typography.bodyLarge)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box {
            val photoLabel = stringResource(R.string.recipe_ingredient_photo)
            if (draft.photo != null) {
                Box(Modifier.clip(MaterialTheme.shapes.small).clickable(enabled = photoEnabled, role = Role.Button, onClickLabel = photoLabel) { menu = true }) {
                    coil.compose.AsyncImage(
                        model = ShoppingRepository.photoFile(context, draft.photo),
                        contentDescription = photoLabel,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(48.dp),
                    )
                }
            } else {
                IconButton(onClick = { menu = true }, enabled = photoEnabled) { Icon(Icons.Rounded.AddAPhoto, contentDescription = photoLabel) }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.shop_photo_camera)) },
                    leadingIcon = { Icon(Icons.Rounded.PhotoCamera, contentDescription = null) },
                    onClick = { menu = false; onPhoto(true) },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.shop_photo_gallery)) },
                    leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, contentDescription = null) },
                    onClick = { menu = false; onPhoto(false) },
                )
                if (draft.photo != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.shop_photo_view)) },
                        leadingIcon = { Icon(Icons.Rounded.Image, contentDescription = null) },
                        onClick = { menu = false; onViewPhoto() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.shop_photo_remove)) },
                        leadingIcon = { Icon(Icons.Rounded.HideImage, contentDescription = null) },
                        onClick = { menu = false; onRemovePhoto() },
                    )
                }
            }
        }
        Spacer(Modifier.width(6.dp))
        val nameField: @Composable (Modifier) -> Unit = { m ->
            OutlinedTextField(
                value = draft.name,
                onValueChange = { onChange(draft.copy(name = it)) },
                label = { Text(nameLabel) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = m,
            )
        }
        val quantityField: @Composable (Modifier) -> Unit = { m ->
            OutlinedTextField(
                value = draft.quantity,
                onValueChange = { onChange(draft.copy(quantity = it)) },
                label = { Text(quantityLabel) },
                placeholder = { Text(stringResource(R.string.recipe_ingredient_quantity_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                singleLine = true,
                modifier = m,
            )
        }
        val remove: @Composable () -> Unit = {
            IconButton(onClick = onRemove) { Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.recipe_ingredient_remove)) }
        }
        BoxWithConstraints(Modifier.weight(1f)) {
            // Nome e quantità affiancati se in tutti e due l'etichetta ci sta intera (bordi interni 16 + 16 dp; spazio
            // 6 dp e X 48 dp). Con lo schermo ingrandito andavano a capo a metà parola («Ingredie / nte») e il nome si
            // tagliava («Pomoc»): allora quantità e X vanno sotto il nome, che prende tutta la larghezza (scelta
            // dell'utente del 01/12/2026, R1 del giro 16). Si misurano solo le etichette, non ciò che si scrive: la riga
            // non deve cambiare forma mentre si scrive.
            val fields = maxWidth - 54.dp
            val sideBySide = fields * (1.4f / 2.4f) >= nameWidth + 32.dp && fields * (1f / 2.4f) >= quantityWidth + 32.dp
            if (sideBySide) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    nameField(Modifier.weight(1.4f))
                    Spacer(Modifier.width(6.dp))
                    quantityField(Modifier.weight(1f))
                    remove()
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    nameField(Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        quantityField(Modifier.weight(1f))
                        remove()
                    }
                }
            }
        }
    }
}
