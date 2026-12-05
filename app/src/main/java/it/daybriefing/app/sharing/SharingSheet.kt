package it.daybriefing.app.sharing

import android.content.Intent
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import it.daybriefing.app.dashboard.components.AppMessagesHost
import it.daybriefing.app.dashboard.components.AppSheet
import it.daybriefing.app.dashboard.components.ConfirmDialog
import it.daybriefing.app.dashboard.components.LocalAppMessages
import it.daybriefing.app.dashboard.components.sheetPadding
import it.daybriefing.app.data.Failures
import it.daybriefing.app.R
import it.daybriefing.app.data.sharing.CycleDiaryShare
import it.daybriefing.app.data.sharing.Invite
import it.daybriefing.app.data.sharing.InviteKind
import it.daybriefing.app.data.sharing.ShareGroup
import it.daybriefing.app.data.sharing.ShareMember
import it.daybriefing.app.data.sharing.ShareProblem
import it.daybriefing.app.data.sharing.SharedArea
import it.daybriefing.app.data.sharing.SharingRepository
import androidx.compose.foundation.clickable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Impostazioni › Condivisione: il mio nome e i miei gruppi (persone, inviti, cosa vedono gli altri in ciascuno).
 * Più gruppi, senza limiti.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharingSheet(onDismiss: () -> Unit, vm: SharingViewModel = viewModel(factory = SharingViewModel.Factory)) {
    val local by vm.local.collectAsStateWithLifecycle()
    val groups by vm.groups.collectAsStateWithLifecycle()
    val ops by vm.ops.collectAsStateWithLifecycle()
    var showJoin by rememberSaveable { mutableStateOf(false) }
    var showNew by rememberSaveable { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf<String?>(null) }
    var confirmRemove by remember { mutableStateOf<Pair<String, ShareMember>?>(null) }
    var askHealth by remember { mutableStateOf<Pair<String, SharedArea>?>(null) }
    var renaming by remember { mutableStateOf<ShareGroup?>(null) }

    // Il pannello si apre quando i dati sono letti (pochi millisecondi). Prima si apriva subito senza contenuto: alla
    // prima apertura dopo l'avvio si fermava per un contenuto alto zero, in fondo allo schermo, e non risaliva quando il
    // contenuto arrivava (collaudo giro 10, visto durante 9.12 e 13.9). Con un segnaposto si apriva, ma più in basso.
    // Il problema di un'operazione partita dal pannello (invito, nome, uscita, togliere una persona) come striscia in
    // basso, anche qui dentro (scelta dell'utente del 24/11/2026, capitolo 3 del consolidamento; prima un riquadro rosso
    // nel pannello). Quello di «Crea un gruppo» e di «Ho un codice» resta nella loro finestra: è legato al campo.
    val context = LocalContext.current
    val messages = LocalAppMessages.current
    LaunchedEffect(ops.problem, showNew, showJoin) {
        val p = ops.problem ?: return@LaunchedEffect
        if (showNew || showJoin) return@LaunchedEffect
        messages.show(context.getString(problemText(p)))
        vm.clearProblem()
    }
    if (local == null) return
    AppSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
      Box {
        val l = local ?: return@Box
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .sheetPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(stringResource(R.string.sharing_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.sharing_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

            NameField(l.name, vm::setName)

            if (ops.busy) LinearProgressIndicator(Modifier.fillMaxWidth())

            // ---- I miei gruppi ----
            l.groups.forEach { lg ->
                val g = groups?.firstOrNull { it.id == lg.id }
                GroupCard(
                    group = g,
                    areas = lg.areas,
                    busy = ops.busy,
                    onInvite = { vm.invite(lg.id) },
                    onRename = { g?.let { renaming = it } },
                    onRemove = { m -> confirmRemove = lg.id to m },
                    onArea = { area, on -> if (on && area.health) askHealth = lg.id to area else vm.setArea(lg.id, area, on) },
                    onLeave = { confirmLeave = lg.id },
                    cycleDiary = lg.cycleDiary,
                    cycleIntimacy = lg.cycleIntimacy,
                    onCycleShare = { diary, intimacy -> vm.setCycleShare(lg.id, diary, intimacy) },
                )
            }

            // ---- Nuovo gruppo / Ho un codice ----
            val nameOk = l.name.isNotBlank()
            if (!nameOk) {
                Text(stringResource(R.string.sharing_name_needed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { showNew = true },
                    enabled = nameOk && !ops.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(if (l.grouped) R.string.group_new else R.string.group_create))
                }
                OutlinedButton(onClick = { showJoin = true }, enabled = nameOk && !ops.busy, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.GroupAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.sharing_have_code))
                }
            }
        }
        AppMessagesHost(Modifier.align(Alignment.BottomCenter))
      }
    }

    ops.invite?.let { InviteDialog(it, onDismiss = vm::closeInvite) }
    if (showNew) {
        GroupNameDialog(
            title = stringResource(R.string.group_new),
            initial = "",
            busy = ops.busy,
            onSave = { name -> vm.createGroup(name) { showNew = false } },
            onDismiss = { showNew = false; vm.clearProblem() },
            problem = ops.problem,
        )
    }
    renaming?.let { g ->
        GroupNameDialog(
            title = stringResource(R.string.group_rename),
            initial = g.name.orEmpty(),
            busy = ops.busy,
            onSave = { name -> vm.rename(g.id, name); renaming = null },
            onDismiss = { renaming = null },
        )
    }
    if (showJoin) {
        JoinDialog(
            busy = ops.busy,
            problem = ops.problem,
            onJoin = { code -> vm.join(code) { showJoin = false } },
            onDismiss = { showJoin = false; vm.clearProblem() },
        )
    }
    askHealth?.let { (gid, area) ->
        ConfirmDialog(
            icon = Icons.Rounded.HealthAndSafety,
            title = stringResource(R.string.sharing_health_title),
            text = stringResource(R.string.sharing_health_text, stringResource(areaLabel(area))),
            confirmLabel = stringResource(R.string.sharing_health_ok),
            onConfirm = {
                vm.setArea(gid, area, true)
                askHealth = null
            },
            onDismiss = { askHealth = null },
        )
    }
    confirmLeave?.let { gid ->
        ConfirmDialog(
            title = stringResource(R.string.sharing_leave_title),
            text = stringResource(R.string.sharing_leave_text),
            confirmLabel = stringResource(R.string.sharing_leave),
            onConfirm = {
                vm.leave(gid)
                confirmLeave = null
            },
            onDismiss = { confirmLeave = null },
        )
    }
    confirmRemove?.let { (gid, m) ->
        ConfirmDialog(
            title = stringResource(R.string.sharing_remove_title, m.name ?: "?"),
            text = stringResource(R.string.sharing_remove_text),
            confirmLabel = stringResource(R.string.sharing_remove),
            onConfirm = {
                vm.remove(gid, m.uid)
                confirmRemove = null
            },
            onDismiss = { confirmRemove = null },
        )
    }
}

/** Un gruppo: nome, persone, invito, cosa vedono gli altri qui, uscita. */
@Composable
private fun GroupCard(
    group: ShareGroup?,
    areas: Set<SharedArea>,
    busy: Boolean,
    onInvite: () -> Unit,
    onRename: () -> Unit,
    onRemove: (ShareMember) -> Unit,
    onArea: (SharedArea, Boolean) -> Unit,
    onLeave: () -> Unit,
    cycleDiary: CycleDiaryShare,
    cycleIntimacy: Boolean,
    onCycleShare: (CycleDiaryShare, Boolean) -> Unit,
) {
    OutlinedCard(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Groups, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text(
                    group?.name ?: stringResource(R.string.group_default_name),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (group?.iAmOwner == true) IconButton(onClick = onRename) {
                    Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.group_rename))
                }
            }
            if (group == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                group.members.forEach { m -> MemberRow(m, canRemove = group.iAmOwner && !m.me && !busy) { onRemove(m) } }
                if (group.members.size < group.max) {
                    Button(onClick = onInvite, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.sharing_invite))
                    }
                } else {
                    Text(stringResource(R.string.sharing_full, group.max), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            HorizontalDivider()
            Text(stringResource(R.string.sharing_what), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.sharing_what_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Column {
                areaOrder.forEach { area ->
                    AreaRow(area, on = area in areas) { on -> onArea(area, on) }
                    // Ciclo acceso: quanto del diario e se anche i rapporti (scelte dell'utente del 23/11/2026).
                    if (area == SharedArea.CYCLE && area in areas) CycleShareOptions(cycleDiary, cycleIntimacy, onCycleShare)
                }
            }
            TextButton(
                onClick = onLeave,
                enabled = !busy,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.sharing_leave))
            }
        }
    }
}

/** Nome del gruppo, con qualche proposta pronta. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupNameDialog(
    title: String,
    initial: String,
    busy: Boolean,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    problem: ShareProblem? = null,
) {
    var name by rememberSaveable { mutableStateOf(initial) }
    var saved by remember { mutableStateOf(false) }
    val suggestions = stringResource(R.string.group_suggestions).split('|')
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text(stringResource(R.string.group_name)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    shape = MaterialTheme.shapes.medium,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    suggestions.forEach { s -> FilterChip(selected = name == s, onClick = { name = s }, label = { Text(s) }) }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                // Il messaggio (es. senza internet) si vede qui: prima finiva nel pannello, dietro la finestra (collaudo 20.11).
                // Solo dopo «Salva» in questa finestra, non quello rimasto da un'altra operazione.
                if (saved) problem?.let { Text(stringResource(problemText(it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = { saved = true; onSave(name.trim()) }, enabled = name.isNotBlank() && !busy) { Text(stringResource(R.string.split_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

/**
 * Il mio nome: una riga con "Modifica", che apre una piccola finestra per scriverlo. Un campo di testo sempre aperto
 * nel pannello si riprendeva il cursore a ogni riapertura (e la tastiera si apriva da sola).
 */
@Composable
private fun NameField(saved: String, onSave: (String) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button) { editing = true }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.sharing_name), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                saved.ifBlank { stringResource(R.string.sharing_name_needed) },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (saved.isBlank()) FontWeight.Normal else FontWeight.SemiBold,
            )
            Text(stringResource(R.string.sharing_name_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = { editing = true }) { Text(stringResource(R.string.themes_edit)) }
    }
    if (editing) {
        var text by rememberSaveable { mutableStateOf(saved) }
        val focusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) { focusRequester.requestFocus() }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(stringResource(R.string.sharing_name)) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(40) },
                    supportingText = { Text(stringResource(R.string.sharing_name_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        if (text.isNotBlank()) { onSave(text.trim()); editing = false }
                    }),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                )
            },
            confirmButton = {
                TextButton(onClick = { onSave(text.trim()); editing = false }, enabled = text.isNotBlank()) { Text(stringResource(R.string.split_save)) }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

@Composable
private fun MemberRow(m: ShareMember, canRemove: Boolean, onRemove: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                m.name?.firstOrNull()?.uppercase() ?: "?",
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            (m.name ?: stringResource(R.string.sharing_no_name)) + if (m.me) " (${stringResource(R.string.sharing_you)})" else "",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        if (canRemove) TextButton(onClick = onRemove) { Text(stringResource(R.string.sharing_remove)) }
    }
}

/**
 * Sotto «Ciclo» acceso: quanto del diario vedono gli altri (niente, solo oggi, tutto il calendario) e, a parte, se anche
 * rapporti e masturbazione. Di base niente (23/11/2026). La riga sotto dice esattamente cosa parte.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CycleShareOptions(diary: CycleDiaryShare, intimacy: Boolean, onChange: (CycleDiaryShare, Boolean) -> Unit) {
    Column(Modifier.padding(start = 36.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.sharing_cycle_diary), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                CycleDiaryShare.NONE to R.string.sharing_cycle_diary_none,
                CycleDiaryShare.TODAY to R.string.sharing_cycle_diary_today,
                CycleDiaryShare.ALL to R.string.sharing_cycle_diary_all,
            ).forEach { (mode, label) ->
                FilterChip(selected = diary == mode, onClick = { onChange(mode, intimacy) }, label = { Text(stringResource(label)) })
            }
        }
        if (diary != CycleDiaryShare.NONE) {
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).toggleable(value = intimacy, role = Role.Checkbox) { onChange(diary, it) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = intimacy, onCheckedChange = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.sharing_cycle_intimacy), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Text(
            stringResource(
                when {
                    diary == CycleDiaryShare.NONE -> R.string.sharing_cycle_sends_none
                    diary == CycleDiaryShare.TODAY && intimacy -> R.string.sharing_cycle_sends_today_all
                    diary == CycleDiaryShare.TODAY -> R.string.sharing_cycle_sends_today
                    intimacy -> R.string.sharing_cycle_sends_all_all
                    else -> R.string.sharing_cycle_sends_all
                },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AreaRow(area: SharedArea, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .toggleable(value = on, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(areaIcon(area), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(areaLabel(area)), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(areaDetail(area)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        if (area.health) {
            Icon(
                Icons.Rounded.HealthAndSafety,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
        }
        Switch(checked = on, onCheckedChange = null)
    }
}

/** QR (scuro su bianco: i lettori non riconoscono quelli chiari su scuro), codice e invio con le altre app. */
@Composable
internal fun InviteDialog(
    invite: Invite,
    onDismiss: () -> Unit,
    text: String = pluralStringResource(R.plurals.sharing_invite_text, SharingRepository.INVITE_HOURS, SharingRepository.INVITE_HOURS),
    message: String = pluralStringResource(R.plurals.sharing_invite_message, SharingRepository.INVITE_HOURS, SharingRepository.INVITE_HOURS, invite.code()),
) {
    val context = LocalContext.current
    val code = remember(invite) { invite.code() }
    val qr = remember(code) { qrBitmap(code) }
    val chooserTitle = stringResource(R.string.sharing_invite_share)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sharing_invite_title)) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(text, style = MaterialTheme.typography.bodyMedium)
                Box(Modifier.clip(MaterialTheme.shapes.medium).background(Color.White).padding(12.dp)) {
                    Image(
                        qr,
                        contentDescription = stringResource(R.string.sharing_qr_desc),
                        filterQuality = FilterQuality.None,
                        modifier = Modifier.size(220.dp),
                    )
                }
                Text(code, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message)
                runCatching { context.startActivity(Intent.createChooser(send, chooserTitle)) }
            }) { Text(chooserTitle) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.fab_close)) } },
    )
}

/**
 * «Ho un codice»: entra in un gruppo o in una lista di spese in comune, da tutti e due i pannelli. Il titolo dice dove
 * si è ([title]); il rifiuto di un invito segue il codice scritto, che può essere dell'altro tipo.
 */
@Composable
internal fun JoinDialog(busy: Boolean, problem: ShareProblem?, onJoin: (String) -> Unit, onDismiss: () -> Unit, @StringRes title: Int = R.string.sharing_join_title) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by rememberSaveable { mutableStateOf("") }
    var scanUnavailable by remember { mutableStateOf(false) }
    // Il messaggio si mostra solo dopo un tentativo da questa finestra: prima compariva quello rimasto da un'altra
    // operazione (es. «Serve la connessione» di «Crea un gruppo»), anche con la rete tornata (revisione, punto 71).
    var tried by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.sharing_join_text), style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
                            runCatching { GmsBarcodeScanning.getClient(context, options).startScan().await() }
                                .onSuccess { b ->
                                    val text = b.rawValue.orEmpty()
                                    code = text
                                    if (Invite.parse(text) != null) { tried = true; onJoin(text) }
                                }
                                .onFailure { e ->
                                    // Annullato dall'utente: niente messaggio. Modulo non disponibile: si incolla il codice.
                                    // Chiuso con X o indietro, lo scanner annulla il suo compito e `await()` lancia una
                                    // CancellationException: prima diventava «non si può inquadrare» (collaudo 13.3).
                                    // Chiuso con «indietro», lo scanner di Google finisce invece con «Failed to scan
                                    // code» e il codice INTERNAL (collaudo giro 11, test 10.1, letto sull'Android 16).
                                    val canceled = e is CancellationException ||
                                        (e as? MlKitException)?.errorCode in setOf(MlKitException.CODE_SCANNER_CANCELLED, MlKitException.INTERNAL)
                                    if (!canceled) { Failures.log("Scanner del QR non disponibile (codice ${(e as? MlKitException)?.errorCode})", e); scanUnavailable = true }
                                }
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.sharing_scan))
                }
                if (scanUnavailable) {
                    Text(stringResource(R.string.sharing_scan_unavailable), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = { Text(stringResource(R.string.sharing_code)) },
                    maxLines = 4,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (tried) problem?.let { Text(stringResource(joinProblemText(it, code)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = { tried = true; onJoin(code) }, enabled = code.isNotBlank() && !busy) { Text(stringResource(R.string.sharing_join)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

private fun qrBitmap(text: String): ImageBitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
    val pixels = IntArray(m.width * m.height) { i -> if (m.get(i % m.width, i / m.width)) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
    return android.graphics.Bitmap.createBitmap(pixels, m.width, m.height, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** Come [problemText], ma un invito di una lista rifiutato parla di lista e non di gruppo. */
private fun joinProblemText(p: ShareProblem, code: String) =
    if (p == ShareProblem.INVITE_UNUSABLE && Invite.parse(code)?.kind == InviteKind.SPLIT) R.string.split_err_invite else problemText(p)

internal fun problemText(p: ShareProblem) = when (p) {
    ShareProblem.OFFLINE -> R.string.sharing_err_offline
    ShareProblem.BAD_CODE -> R.string.sharing_err_code
    ShareProblem.INVITE_UNUSABLE -> R.string.sharing_err_invite
    ShareProblem.FAILED -> R.string.sharing_err_failed
}

fun areaLabel(a: SharedArea) = when (a) {
    SharedArea.DEADLINES -> R.string.sharing_area_deadlines
    SharedArea.TASKS -> R.string.backup_part_tasks
    SharedArea.MONEY -> R.string.tab_money
    SharedArea.NOTES -> R.string.backup_part_notes
    SharedArea.MEDICINES -> R.string.backup_part_medicines
    SharedArea.MOOD -> R.string.backup_part_mood
    SharedArea.CYCLE -> R.string.backup_part_cycle
    SharedArea.SHOPPING -> R.string.shop_title
    SharedArea.DIET -> R.string.section_diet
    SharedArea.PARCELS -> R.string.parcels_title
    SharedArea.PRICES -> R.string.prices_title
    SharedArea.LOYALTY -> R.string.loyalty_title
    SharedArea.RECIPES -> R.string.recipe_title
}

/** Ordine delle voci: le parti della scheda Spese vicine, la salute in fondo (l'enum ha i valori nuovi in fondo). */
internal val areaOrder = listOf(
    SharedArea.DEADLINES, SharedArea.TASKS, SharedArea.MONEY, SharedArea.SHOPPING, SharedArea.LOYALTY, SharedArea.DIET,
    SharedArea.RECIPES, SharedArea.PARCELS, SharedArea.PRICES, SharedArea.NOTES, SharedArea.MEDICINES, SharedArea.MOOD, SharedArea.CYCLE,
)

/** Cosa parte davvero per ogni sezione (deve corrispondere a `SharingSync.payloads` e `SharedCodec`). */
private fun areaDetail(a: SharedArea) = when (a) {
    SharedArea.DEADLINES -> R.string.sharing_area_deadlines_desc
    SharedArea.TASKS -> R.string.sharing_area_tasks_desc
    SharedArea.MONEY -> R.string.sharing_area_money_desc
    SharedArea.NOTES -> R.string.sharing_area_notes_desc
    SharedArea.MEDICINES -> R.string.sharing_area_medicines_desc
    SharedArea.MOOD -> R.string.sharing_area_mood_desc
    SharedArea.CYCLE -> R.string.sharing_area_cycle_desc
    SharedArea.SHOPPING -> R.string.sharing_area_shopping_desc
    SharedArea.DIET -> R.string.sharing_area_diet_desc
    SharedArea.PARCELS -> R.string.sharing_area_parcels_desc
    SharedArea.PRICES -> R.string.sharing_area_prices_desc
    SharedArea.LOYALTY -> R.string.sharing_area_loyalty_desc
    SharedArea.RECIPES -> R.string.sharing_area_recipes_desc
}

private fun areaIcon(a: SharedArea) = when (a) {
    SharedArea.DEADLINES -> Icons.Rounded.Event
    SharedArea.TASKS -> Icons.Rounded.TaskAlt
    SharedArea.MONEY -> Icons.Rounded.Payments
    SharedArea.NOTES -> Icons.Rounded.EditNote
    SharedArea.MEDICINES -> Icons.Rounded.Medication
    SharedArea.MOOD -> Icons.Rounded.Mood
    SharedArea.CYCLE -> Icons.Rounded.WaterDrop
    SharedArea.SHOPPING -> Icons.Rounded.ShoppingCart
    SharedArea.DIET -> Icons.Rounded.Restaurant
    SharedArea.PARCELS -> Icons.Rounded.LocalShipping
    SharedArea.PRICES -> Icons.Rounded.Sell
    SharedArea.LOYALTY -> Icons.Rounded.CardMembership
    SharedArea.RECIPES -> Icons.AutoMirrored.Rounded.MenuBook
}
