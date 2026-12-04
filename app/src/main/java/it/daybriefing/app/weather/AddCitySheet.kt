package it.daybriefing.app.weather

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.AppSheet
import it.daybriefing.app.dashboard.components.sheetCloser
import it.daybriefing.app.dashboard.components.sheetPadding
import it.daybriefing.app.model.SavedCity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.util.Locale

/** Pannello dal basso: usa la posizione oppure cerca e aggiungi una città. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddCitySheet(
    useGps: Boolean,
    savedIds: Set<Long>,
    search: suspend (query: String, language: String) -> List<SavedCity>,
    onAdd: (SavedCity) -> Unit,
    onEnableGps: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val close = sheetCloser(sheetState, onDismiss)
    val context = LocalContext.current

    var permissionDenied by remember { mutableStateOf(false) }
    fun hasPermission() = ContextCompat.checkSelfPermission(
        context, Manifest.permission.ACCESS_COARSE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED
    fun locationOn() = context.getSystemService(LocationManager::class.java)
        ?.let { LocationManagerCompat.isLocationEnabled(it) } != false
    // Ricontrollati al ritorno dalle impostazioni del telefono (permesso o GPS cambiati lì).
    var permissionOk by remember { mutableStateOf(hasPermission()) }
    var gpsOn by remember { mutableStateOf(locationOn()) }
    LifecycleResumeEffect(Unit) {
        permissionOk = hasPermission()
        gpsOn = locationOn()
        onPauseOrDispose { }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionOk = granted
        if (granted) {
            onEnableGps()
            close()
        } else {
            permissionDenied = true
        }
    }
    // Posizione già scelta ma non utilizzabile: si dice perché, e il tocco porta a sistemarla.
    val gpsProblem = when {
        !useGps -> null
        !permissionOk -> R.string.add_city_location_no_permission
        !gpsOn -> R.string.add_city_location_off
        else -> null
    }

    AppSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .sheetPadding()
                .imePadding(),
        ) {
            Text(
                stringResource(R.string.add_city_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(16.dp))

            // Posizione attuale
            Surface(
                onClick = {
                    when {
                        // Già chiesto e negato: Android non mostra più la richiesta, si va alle impostazioni dell'app.
                        !hasPermission() && permissionDenied -> context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                        )
                        !hasPermission() -> permissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                        !locationOn() -> context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                        else -> {
                            onEnableGps()
                            close()
                        }
                    }
                },
                enabled = !useGps || gpsProblem != null,
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.MyLocation,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.add_city_use_location),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            stringResource(
                                when {
                                    gpsProblem != null -> gpsProblem
                                    useGps -> R.string.add_city_location_on
                                    else -> R.string.add_city_location_hint
                                },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (gpsProblem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    if (gpsProblem != null) Icon(Icons.Rounded.LocationOff, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    else if (useGps) Icon(Icons.Rounded.Check, contentDescription = null)
                }
            }
            AnimatedVisibility(permissionDenied) {
                Text(
                    stringResource(R.string.add_city_permission_denied),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Spacer(Modifier.height(16.dp))

            // Ricerca
            CitySearchField(
                savedIds = savedIds,
                search = search,
                onAdd = {
                    onAdd(it)
                    close()
                },
            )
        }
    }
}

/**
 * Campo di ricerca città con i risultati sotto (usato nel pannello e nella prima configurazione).
 * La ricerca parte con un piccolo ritardo, così non si chiama il server a ogni lettera.
 */
@Composable
fun CitySearchField(
    savedIds: Set<Long>,
    search: suspend (query: String, language: String) -> List<SavedCity>,
    onAdd: (SavedCity) -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    clearAfterAdd: Boolean = false,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SavedCity>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(query) {
        failed = false
        if (query.trim().length < 2) {
            results = emptyList()
            searching = false
            return@LaunchedEffect
        }
        searching = true
        delay(350)
        try {
            results = search(query, Locale.getDefault().language)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
            results = emptyList()
        }
        searching = false
    }

    Column(modifier) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier
                .fillMaxWidth()
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
            placeholder = { Text(stringResource(R.string.add_city_search)) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (searching) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            },
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
        )
        Spacer(Modifier.height(8.dp))

        results.forEach { city ->
            val already = city.id in savedIds
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .clickable(enabled = !already) {
                        onAdd(city)
                        if (clearAfterAdd) query = ""
                    }
                    .padding(vertical = 10.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.LocationCity, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(city.name, style = MaterialTheme.typography.bodyLarge)
                    if (city.subtitle.isNotBlank()) {
                        Text(
                            city.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (already) Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
        }

        val message = when {
            failed -> R.string.add_city_search_error
            !searching && results.isEmpty() && query.trim().length >= 2 -> R.string.add_city_no_results
            else -> null
        }
        if (message != null) {
            Text(
                stringResource(message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        }
    }
}
