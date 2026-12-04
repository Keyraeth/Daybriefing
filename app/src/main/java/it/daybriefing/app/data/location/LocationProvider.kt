package it.daybriefing.app.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import androidx.core.content.ContextCompat
import it.daybriefing.app.data.alerts.MeteoAlarmCountries
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * Posizione approssimativa (permesso "COARSE"): per il meteo basta, ed è più rispettosa della privacy.
 * Usa solo le API di sistema, senza Google Play Services. Funziona da Android 8 in su:
 * sulle versioni recenti usa le API nuove, sulle vecchie le equivalenti di allora.
 */
class LocationProvider(private val context: Context) {

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    suspend fun current(): Location? {
        if (!hasPermission()) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val provider = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && lm.hasProvider(LocationManager.FUSED_PROVIDER) ->
                LocationManager.FUSED_PROVIDER
            else -> LocationManager.NETWORK_PROVIDER
        }
        // Una posizione di pochi minuti fa va benissimo per il meteo: niente attese per un nuovo rilevamento.
        val last = runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
        if (last != null && System.currentTimeMillis() - last.time < RECENT_MS) return last
        val fresh = withTimeoutOrNull(6_000) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                suspendCancellableCoroutine { cont ->
                    val signal = CancellationSignal()
                    cont.invokeOnCancellation { signal.cancel() }
                    lm.getCurrentLocation(provider, signal, ContextCompat.getMainExecutor(context)) { loc -> cont.resume(loc) }
                }
            } else {
                singleUpdateLegacy(lm, provider)
            }
        }
        return fresh ?: last
    }

    private companion object {
        const val RECENT_MS = 15 * 60_000L
    }

    /** Nomi dei luoghi già trovati (per zona di circa 1 km), per non interrogare il geocoder a ogni aggiornamento. */
    private val placeCache = ConcurrentHashMap<String, Place>()

    /** Android 8–10: una richiesta di aggiornamento che si chiude al primo risultato. */
    @SuppressLint("MissingPermission")
    private suspend fun singleUpdateLegacy(lm: LocationManager, provider: String): Location? =
        suspendCancellableCoroutine { cont ->
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    lm.removeUpdates(this)
                    if (cont.isActive) cont.resume(location)
                }

                @Deprecated("Richiesto dalle versioni vecchie di Android")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                override fun onProviderEnabled(provider: String) = Unit
                override fun onProviderDisabled(provider: String) {
                    lm.removeUpdates(this)
                    if (cont.isActive) cont.resume(null)
                }
            }
            runCatching { lm.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper()) }
                .onFailure { if (cont.isActive) cont.resume(null) }
            cont.invokeOnCancellation { lm.removeUpdates(listener) }
        }

    data class Place(
        val name: String?,
        val region: String?,
        val countryCode: String?,
        /** Comune e provincia (per le allerte). */
        val areaNames: List<String> = emptyList(),
        /** Regione (per le allerte, solo corrispondenza esatta). */
        val broadNames: List<String> = emptyList(),
    )

    /**
     * Comune, regione e nazione per una coordinata, se il servizio di sistema è disponibile.
     * Fuori dall'Italia aggiunge anche i nomi nella lingua del posto, come li usa MeteoAlarm.
     */
    suspend fun place(latitude: Double, longitude: Double): Place? {
        val key = "%.2f,%.2f".format(Locale.US, latitude, longitude)
        placeCache[key]?.let { return it }
        return resolvePlace(latitude, longitude)?.also { placeCache[key] = it }
    }

    private suspend fun resolvePlace(latitude: Double, longitude: Double): Place? {
        val p = place(latitude, longitude, Locale.getDefault()) ?: return null
        val cc = p.countryCode ?: return p
        val lang = MeteoAlarmCountries.language(cc)
        if (cc.equals("IT", true) || lang == Locale.getDefault().language) return p
        val localLocale = runCatching { Locale.Builder().setLanguage(lang).setRegion(cc).build() }.getOrNull() ?: return p
        val local = place(latitude, longitude, localLocale) ?: return p
        return p.copy(areaNames = (p.areaNames + local.areaNames).distinct(), broadNames = (p.broadNames + local.broadNames).distinct())
    }

    private suspend fun place(latitude: Double, longitude: Double, locale: Locale): Place? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, locale)
        fun toPlace(a: Address?) = a?.let {
            Place(
                name = it.locality ?: it.subAdminArea ?: it.adminArea,
                region = it.adminArea,
                countryCode = it.countryCode,
                areaNames = listOfNotNull(it.locality, it.subLocality, it.subAdminArea),
                broadNames = listOfNotNull(it.adminArea),
            )
        }
        return withTimeoutOrNull(4_000) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocation(latitude, longitude, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            cont.resume(toPlace(addresses.firstOrNull()))
                        }

                        override fun onError(errorMessage: String?) {
                            cont.resume(null)
                        }
                    })
                }
            } else {
                // Prima di Android 13 l'API è bloccante: la eseguiamo fuori dal thread principale.
                withContext(Dispatchers.IO) {
                    @Suppress("DEPRECATION")
                    runCatching { toPlace(geocoder.getFromLocation(latitude, longitude, 1)?.firstOrNull()) }.getOrNull()
                }
            }
        }
    }
}
