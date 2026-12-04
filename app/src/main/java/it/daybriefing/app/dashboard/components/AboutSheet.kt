package it.daybriefing.app.dashboard.components

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import android.net.Uri
import androidx.core.net.toUri
import it.daybriefing.app.R
import it.daybriefing.app.news.openArticle
import java.util.Locale

/** Chi pubblica l'app: compare nell'informativa (titolare del trattamento). */
object LegalInfo {
    const val OWNER = "Manuel Benini"
    const val CONTACT = "daybriefingSupport@gmail.com"
}

/** Una fonte di dati da citare; senza [url] la riga non si apre (fonti fatte di tanti siti). */
private data class Credit(val name: Int, val detail: Int, val url: String? = null)

private val dataSources = listOf(
    Credit(R.string.credit_open_meteo_name, R.string.credit_open_meteo, "https://open-meteo.com"),
    Credit(R.string.credit_cams_name, R.string.credit_cams, "https://atmosphere.copernicus.eu"),
    Credit(R.string.credit_geonames_name, R.string.credit_geonames, "https://www.geonames.org"),
    Credit(R.string.credit_meteoalarm_name, R.string.credit_meteoalarm, "https://meteoalarm.org"),
    Credit(R.string.credit_google_news_name, R.string.credit_google_news, "https://news.google.com"),
    Credit(R.string.credit_news_sites_name, R.string.credit_news_sites),
    Credit(R.string.credit_open_food_facts_name, R.string.credit_open_food_facts, "https://world.openfoodfacts.org"),
    Credit(R.string.credit_stores_name, R.string.credit_stores),
    Credit(R.string.credit_couriers_name, R.string.credit_couriers),
    // Voci naturali della lettura ad alta voce (26/11/2026): da dove si scaricano e chi le ha fatte, come
    // chiedono le loro licenze.
    Credit(R.string.credit_piper_voices_name, R.string.credit_piper_voices, "https://huggingface.co/rhasspy/piper-voices"),
    Credit(R.string.credit_voice_paola_name, R.string.credit_voice_paola, "https://huggingface.co/rhasspy/piper-voices/blob/main/it/it_IT/paola/medium/MODEL_CARD"),
    Credit(R.string.credit_voice_riccardo_name, R.string.credit_voice_riccardo, "https://huggingface.co/rhasspy/piper-voices/blob/main/it/it_IT/riccardo/x_low/MODEL_CARD"),
    Credit(R.string.credit_voice_alba_name, R.string.credit_voice_alba, "https://huggingface.co/rhasspy/piper-voices/blob/main/en/en_GB/alba/medium/MODEL_CARD"),
)

private val libraries = listOf(
    "Kotlin, kotlinx.coroutines, kotlinx.serialization" to "https://github.com/JetBrains/kotlin",
    "AndroidX: Jetpack Compose, Material 3, Room, WorkManager, DataStore, Glance, Browser, WebKit, Biometric" to "https://developer.android.com/jetpack/androidx",
    "Material Symbols" to "https://fonts.google.com/icons",
    "Readability4J" to "https://github.com/dankito/Readability4J",
    "Coil" to "https://github.com/coil-kt/coil",
    "Compose Rich Editor" to "https://github.com/MohamedRejeb/compose-rich-editor",
    "jsoup (MIT)" to "https://jsoup.org/license",
    "Firebase (Authentication, Firestore)" to "https://firebase.google.com/terms",
    "Google Play services: Sign-In, Drive" to "https://developers.google.com/terms",
    "Google code scanner (ML Kit)" to "https://developers.google.com/ml-kit/terms",
    "ML Kit Text Recognition" to "https://developers.google.com/ml-kit/terms",
    "ZXing" to "https://github.com/zxing/zxing",
    "EasyList, EasyPrivacy, EasyList Italy (CC BY-SA 3.0)" to "https://easylist.to/pages/licence.html",
    // Voci naturali (26/11/2026): motore, il suo ONNX Runtime e il dizionario di pronuncia dell'inglese.
    "sherpa-onnx (Apache 2.0)" to "https://github.com/k2-fsa/sherpa-onnx/blob/master/LICENSE",
    "ONNX Runtime (MIT)" to "https://github.com/microsoft/onnxruntime/blob/main/LICENSE",
    "CMU Pronouncing Dictionary (BSD, © Carnegie Mellon University)" to "https://github.com/cmusphinx/cmudict/blob/master/LICENSE",
    // Caratteri inclusi nell'app (Impostazioni › Aspetto e note).
    "Noto Serif, Dancing Script (SIL Open Font License 1.1)" to "https://openfontlicense.org",
    // Licenza Apache 2.0. La pagina di Google Fonts non esiste più (collaudo 24.4): si apre il testo della licenza.
    "Droid Sans Mono" to "https://www.apache.org/licenses/LICENSE-2.0",
)

/** Informazioni sull'app: versione, informativa, fonti dei dati e licenze. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutSheet(onOpenPrivacy: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val version = remember { appVersion(context) }
    var showLicenses by remember { mutableStateOf(false) }

    AppSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .sheetPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(R.string.about_version, version),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(stringResource(R.string.about_tagline), style = MaterialTheme.typography.bodyMedium)

            LinkRow(Icons.Rounded.Policy, stringResource(R.string.about_privacy), onOpenPrivacy)
            LinkRow(Icons.Rounded.Email, stringResource(R.string.about_contact, LegalInfo.CONTACT)) { writeToContact(context) }
            LinkRow(Icons.Rounded.Code, stringResource(R.string.about_licenses)) { showLicenses = !showLicenses }
            if (showLicenses) {
                Column(Modifier.padding(start = 40.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.about_licenses_intro), style = MaterialTheme.typography.bodySmall)
                    libraries.forEach { (name, url) -> LicenseLink(name, url) }
                    LicenseLink(stringResource(R.string.about_apache), "https://www.apache.org/licenses/LICENSE-2.0")
                }
            }

            HorizontalDivider()
            Text(
                stringResource(R.string.about_sources),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            dataSources.forEach { c ->
                val url = c.url
                Row(
                    Modifier
                        .fillMaxWidth()
                        .then(if (url != null) Modifier.clickable(role = Role.Button) { openArticle(context, url) } else Modifier)
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(c.name), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(c.detail),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (url != null) Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }
            Text(
                stringResource(R.string.about_disclaimer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LinkRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Nome di una licenza: toccandolo si apre il testo della licenza. */
@Composable
private fun LicenseLink(name: String, url: String) {
    val context = LocalContext.current
    Text(
        name,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.clickable(role = Role.Button) { openArticle(context, url) },
    )
}

private fun appVersion(context: Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"

/**
 * Apre la posta verso [LegalInfo.CONTACT] con l'oggetto «Daybriefing <versione>»: «Scrivici» in Informazioni e
 * «Segnala un problema» dell'invito alla recensione (02/12/2026).
 */
internal fun writeToContact(context: Context) {
    val version = appVersion(context)
    runCatching {
        context.startActivity(
            // Oggetto anche nell'indirizzo: Gmail ignora EXTRA_SUBJECT con SENDTO e apriva la mail senza
            // oggetto (collaudo giro 12); altre app (Proton) leggono l'extra.
            Intent(Intent.ACTION_SENDTO, "mailto:${LegalInfo.CONTACT}?subject=${Uri.encode("Daybriefing $version")}".toUri())
                .putExtra(Intent.EXTRA_SUBJECT, "Daybriefing $version")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

/** Informativa sulla privacy, letta dai file in assets/legal (italiano o inglese). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacySheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val text = remember { privacyText(context) }
    AppSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .sheetPadding(),
        ) {
            SimpleMarkdown(text)
        }
    }
}

private fun privacyText(context: Context): String {
    val lang = if (Locale.getDefault().language == "it") "it" else "en"
    return context.assets.open("legal/privacy_$lang.md").bufferedReader().use { it.readText() }
        .replace("{{OWNER}}", LegalInfo.OWNER)
        .replace("{{CONTACT}}", LegalInfo.CONTACT)
}

/** Markdown minimo: titoli "#"/"##", elenchi "- ", grassetto "**...**", paragrafi. */
@Composable
private fun SimpleMarkdown(md: String) {
    md.lines().forEach { raw ->
        val line = raw.trimEnd()
        when {
            line.isBlank() -> Spacer(Modifier.height(8.dp))
            line.startsWith("# ") -> Text(
                line.removePrefix("# "),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() }.padding(bottom = 4.dp),
            )
            line.startsWith("## ") -> Text(
                line.removePrefix("## "),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() }.padding(top = 8.dp),
            )
            line.startsWith("- ") -> Row(Modifier.padding(start = 4.dp, top = 2.dp)) {
                Text("•  ", style = MaterialTheme.typography.bodyMedium)
                Text(bold(line.removePrefix("- ")), style = MaterialTheme.typography.bodyMedium)
            }
            else -> Text(bold(line), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private fun bold(s: String) = buildAnnotatedString {
    s.split("**").forEachIndexed { i, part ->
        if (i % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(part) } else append(part)
    }
}
