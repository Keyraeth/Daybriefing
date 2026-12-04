package it.daybriefing.app.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest
import java.util.concurrent.ConcurrentHashMap

/**
 * Connessione a internet sì/no, per l'avviso "sei offline" e per riprovare quando torna.
 *
 * Si tiene l'elenco di tutte le reti con accesso a internet (Wi-Fi, dati, VPN): si è online se ce n'è almeno una.
 * Prima si guardava solo la rete "attiva" nel momento di ogni evento: passando dal Wi-Fi ai dati (o con una VPN)
 * l'ultimo evento poteva arrivare quando la rete attiva non c'era ancora, e l'app restava "offline" per sempre.
 * Inoltre non si aspetta la "verifica" di Android (alcuni telefoni o VPN non la segnalano mai): si scarta solo il
 * Wi-Fi con pagina di accesso (captive portal). "Offline" si mostra solo se dura qualche secondo.
 */
class NetworkMonitor(context: Context) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)

    private fun usable(caps: NetworkCapabilities?): Boolean =
        caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)

    @OptIn(ExperimentalCoroutinesApi::class)
    val online: Flow<Boolean> = callbackFlow {
        val networks = ConcurrentHashMap<Network, Boolean>()
        // Dopo la registrazione Android avvisa di ogni rete presente: basta l'elenco. Guardare anche la rete "attiva"
        // in onLost teneva l'app online per sempre (modalità aereo: la rete persa era ancora quella attiva).
        fun emit() = trySend(networks.values.any { it })
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { networks[network] = usable(cm.getNetworkCapabilities(network)); emit() }
            override fun onLost(network: Network) { networks.remove(network); emit() }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { networks[network] = usable(caps); emit() }
        }
        trySend(onlineNow())
        val request = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        cm.registerNetworkCallback(request, cb)
        awaitClose { cm.unregisterNetworkCallback(cb) }
    }
        .distinctUntilChanged()
        // Online subito; offline solo se lo resta per 3 secondi (niente avvisi durante il passaggio Wi-Fi → dati).
        .transformLatest { on -> if (!on) delay(3_000); emit(on) }
        .distinctUntilChanged()

    /** Rete a consumo (di solito i dati mobili) in questo momento: per gli avvisi sui dati, mai per decidere da soli. */
    val metered: Flow<Boolean> = callbackFlow {
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                trySend(!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
            }
            override fun onLost(network: Network) { trySend(cm.isActiveNetworkMetered) }
        }
        trySend(cm.isActiveNetworkMetered)
        cm.registerDefaultNetworkCallback(cb)
        awaitClose { cm.unregisterNetworkCallback(cb) }
    }.distinctUntilChanged()

    fun meteredNow(): Boolean = cm.isActiveNetworkMetered

    fun onlineNow(): Boolean = usable(cm.getNetworkCapabilities(cm.activeNetwork))
}
