package it.daybriefing.app.widget

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import it.daybriefing.app.MainActivity

/**
 * Pulsanti rapidi nella tendina delle impostazioni rapide del telefono: "Nuova spesa" e "Nuova nota".
 * Aprono l'app direttamente sul pannello giusto (con il blocco all'apertura, se attivo).
 */
abstract class OpenAppTile(private val action: String) : TileService() {
    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val intent = Intent(this, MainActivity::class.java)
            .setAction(MainActivity.SHORTCUT_PREFIX + action)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, action.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

class NewExpenseTile : OpenAppTile("expense")
class NewNoteTile : OpenAppTile("newnote")
