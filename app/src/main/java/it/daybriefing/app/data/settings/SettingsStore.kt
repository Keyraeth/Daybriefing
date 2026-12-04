package it.daybriefing.app.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore

/**
 * Il DataStore delle impostazioni di tutta l'app (città, impostazioni, temi, spese, salute…), uno solo per il file
 * «settings»: il nome del file è salvato sul telefono e non si cambia. Fino al capitolo 7 del consolidamento stava nel
 * file delle città del meteo.
 */
val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")
