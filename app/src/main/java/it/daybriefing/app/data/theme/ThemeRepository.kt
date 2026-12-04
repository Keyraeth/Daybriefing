package it.daybriefing.app.data.theme

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import java.util.UUID

class ThemeRepository(private val store: DataStore<Preferences>) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }
    private val userKey = stringPreferencesKey("themes_user")
    private val lightKey = stringPreferencesKey("theme_light_id")
    private val darkKey = stringPreferencesKey("theme_dark_id")
    private val dynamicColorKey = booleanPreferencesKey("appearance_dynamic_color")

    val state: Flow<ThemesState> = store.data.map { p ->
        val user = p[userKey]?.let { runCatching { json.decodeFromString(ThemeFile.serializer(), it).themes }.getOrNull() }.orEmpty()
        val byId = user.associateBy { it.id }
        // I temi pronti modificati prendono il posto dell'originale (stesso id).
        val all = ThemeCatalog.builtIn.map { byId[it.id] ?: it } + user.filter { it.id !in ThemeCatalog.builtInIds }
        ThemesState(
            all = all,
            edited = user.map { it.id }.filter { it in ThemeCatalog.builtInIds }.toSet(),
            lightId = p[lightKey] ?: ThemeCatalog.DEFAULT_LIGHT,
            darkId = p[darkKey] ?: ThemeCatalog.DEFAULT_DARK,
        )
    }

    private suspend fun userThemes(): List<AppTheme> = state.first().let { s -> s.all.filter { it.id !in ThemeCatalog.builtInIds || it.id in s.edited } }

    private suspend fun writeUser(list: List<AppTheme>) = store.edit { it[userKey] = json.encodeToString(ThemeFile.serializer(), ThemeFile(themes = list)) }

    /** Sceglie il tema (chiaro o scuro): da qui in poi si usano i suoi colori, non quelli del telefono. */
    suspend fun select(t: AppTheme) = store.edit {
        if (t.dark) it[darkKey] = t.id else it[lightKey] = t.id
        it[dynamicColorKey] = false
    }

    private fun newId() = "custom-" + UUID.randomUUID().toString().take(8)

    /** Salva (nuovo o modificato). Restituisce il tema salvato. */
    suspend fun save(t: AppTheme): AppTheme {
        val theme = if (t.id.isBlank()) t.copy(id = newId()) else t
        writeUser(userThemes().filterNot { it.id == theme.id } + theme)
        return theme
    }

    /** Elimina un tema creato o riporta un tema pronto all'originale. */
    suspend fun deleteOrReset(id: String) {
        writeUser(userThemes().filterNot { it.id == id })
        if (id !in ThemeCatalog.builtInIds) {
            store.edit {
                if (it[lightKey] == id) it[lightKey] = ThemeCatalog.DEFAULT_LIGHT
                if (it[darkKey] == id) it[darkKey] = ThemeCatalog.DEFAULT_DARK
            }
        }
    }

    /**
     * Ripristino da backup: i temi creati/modificati del file prendono il posto di quelli attuali
     * (stessi id) e si scelgono gli stessi temi chiaro e scuro.
     */
    suspend fun restore(themes: List<AppTheme>, lightId: String?, darkId: String?) {
        writeUser(themes.take(100).map { it.copy(name = it.name.take(40), corners = it.corners.coerceIn(0, 32)) })
        val ids = ThemeCatalog.builtInIds + themes.map { it.id }
        store.edit {
            if (lightId != null && lightId in ids) it[lightKey] = lightId
            if (darkId != null && darkId in ids) it[darkKey] = darkId
        }
    }

    fun export(themes: List<AppTheme>): String = json.encodeToString(ThemeFile.serializer(), ThemeFile(themes = themes))

    /** Importa i temi di un file: diventano temi nuovi (non sostituiscono quelli esistenti). Restituisce quanti. */
    suspend fun import(text: String): Int {
        val file = json.decodeFromString(ThemeFile.serializer(), text)
        require(file.format == ThemeFile.FORMAT) { "not a theme file" }
        val names = state.first().all.map { it.name }.toMutableSet()
        val imported = file.themes.take(50).map { t ->
            val name = ThemeCatalog.uniqueName(t.name.trim().take(40).ifBlank { "Tema" }, names)
            names += name
            t.copy(id = newId(), name = name, corners = t.corners.coerceIn(0, 32))
        }
        writeUser(userThemes() + imported)
        return imported.size
    }
}
