package it.daybriefing.app.dashboard.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import it.daybriefing.app.R
import it.daybriefing.app.data.settings.BannerPhoto
import it.daybriefing.app.model.HeaderBanner

/**
 * Sfumature pronte, fatte con i colori del tema (così vanno bene con qualsiasi tema, chiaro o scuro);
 * senza sfumatura (niente o foto) un fondo pieno.
 */
@Composable
private fun bannerBrush(b: HeaderBanner): Brush {
    val c = MaterialTheme.colorScheme
    val colors = when (b) {
        HeaderBanner.PRIMARY -> listOf(c.primaryContainer, c.secondaryContainer)
        HeaderBanner.TERTIARY -> listOf(c.tertiaryContainer, c.primaryContainer)
        HeaderBanner.DEEP -> listOf(c.secondary, c.primary)
        HeaderBanner.VIVID -> listOf(c.primary, c.tertiary)
        HeaderBanner.NONE, HeaderBanner.PHOTO -> return SolidColor(c.surfaceVariant)
    }
    return Brush.linearGradient(colors)
}

/** Colore del testo sopra lo sfondo; sulla foto c'è un velo scuro, quindi bianco. */
@Composable
private fun bannerContentColor(b: HeaderBanner): Color {
    val c = MaterialTheme.colorScheme
    return when (b) {
        HeaderBanner.PRIMARY -> c.onPrimaryContainer
        HeaderBanner.TERTIARY -> c.onTertiaryContainer
        HeaderBanner.DEEP, HeaderBanner.VIVID -> c.onPrimary
        HeaderBanner.PHOTO -> Color.White
        HeaderBanner.NONE -> LocalContentColor.current
    }
}

/**
 * Sfondo del saluto in 'Oggi'. Con [HeaderBanner.NONE] (o la foto mancante) il contenuto resta com'era; altrimenti
 * sta in un riquadro arrotondato con la sfumatura o la foto. [content] riceve true quando c'è uno sfondo.
 */
@Composable
fun HeaderBannerBox(banner: HeaderBanner, savedPhoto: String?, modifier: Modifier = Modifier, content: @Composable ColumnScope.(Boolean) -> Unit) {
    val context = LocalContext.current
    // Foto salvata ma file sparito = nessuna foto (come NONE), non un riquadro scuro vuoto.
    val photo = remember(savedPhoto) { BannerPhoto.existing(context, savedPhoto) }
    val shown = if (banner == HeaderBanner.PHOTO && photo == null) HeaderBanner.NONE else banner
    if (shown == HeaderBanner.NONE) {
        Column(modifier.fillMaxWidth()) { content(false) }
        return
    }
    val shape = MaterialTheme.shapes.large
    Box(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bannerBrush(shown)),
    ) {
        if (shown == HeaderBanner.PHOTO && photo != null) {
            AsyncImage(
                model = BannerPhoto.file(LocalContext.current, photo),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            // Velo scuro: il saluto bianco si legge su qualsiasi foto.
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.25f)))))
        }
        CompositionLocalProvider(LocalContentColor provides bannerContentColor(shown)) {
            Column(
                Modifier.fillMaxWidth().heightIn(min = 148.dp).padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) { content(true) }
        }
    }
}

/** Scelta dello sfondo del saluto (Impostazioni › Aspetto): niente, quattro sfumature o una foto della galleria. */
@Composable
fun HeaderBannerChooser(banner: HeaderBanner, savedPhoto: String?, onBanner: (HeaderBanner) -> Unit, onPhoto: (Uri) -> Unit) {
    val context = LocalContext.current
    // File sparito: «La tua foto» torna a chiedere una foto invece di attivarne una che non c'è.
    val photo = remember(savedPhoto) { BannerPhoto.existing(context, savedPhoto) }
    // Selettore delle foto di sistema: nessun permesso, l'app riceve solo la foto scelta.
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) onPhoto(uri) }
    val pickPhoto = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.banner_title), style = MaterialTheme.typography.labelLarge)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HeaderBanner.entries.forEach { b ->
                val name = when (b) {
                    HeaderBanner.NONE -> stringResource(R.string.banner_none)
                    HeaderBanner.PHOTO -> stringResource(R.string.banner_photo)
                    HeaderBanner.PRIMARY, HeaderBanner.TERTIARY, HeaderBanner.DEEP, HeaderBanner.VIVID ->
                        stringResource(R.string.banner_gradient, b.ordinal)
                }
                val shape = MaterialTheme.shapes.small
                // Anello esterno sullo sfondo scelto, come per l'icona dell'app.
                val ring = if (b == banner) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, shape) else Modifier
                Box(ring.padding(4.dp)) {
                    Box(
                        Modifier
                            .size(width = 64.dp, height = 40.dp)
                            .clip(shape)
                            .background(bannerBrush(b))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                            .clickable(role = Role.RadioButton) {
                                // La foto si sceglie la prima volta e quando è già quella attiva (per cambiarla).
                                if (b == HeaderBanner.PHOTO && (photo == null || banner == HeaderBanner.PHOTO)) pickPhoto() else onBanner(b)
                            }
                            .semantics { contentDescription = name },
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            b == HeaderBanner.NONE -> Icon(Icons.Rounded.Block, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            b == HeaderBanner.PHOTO && photo != null -> AsyncImage(
                                model = BannerPhoto.file(LocalContext.current, photo),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            b == HeaderBanner.PHOTO -> Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            else -> {}
                        }
                    }
                }
            }
        }
        if (banner == HeaderBanner.PHOTO) {
            TextButton(onClick = pickPhoto) { Text(stringResource(R.string.banner_change_photo)) }
        }
        Text(stringResource(R.string.banner_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
