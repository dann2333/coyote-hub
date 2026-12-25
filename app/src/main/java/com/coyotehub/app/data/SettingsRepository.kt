package com.coyotehub.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "coyotehub_store")

class SettingsRepository(private val context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    private val dataKey = stringPreferencesKey("app_data_v1")

    val dataFlow: Flow<PersistedAppData> = context.dataStore.data.map { prefs ->
        val raw = prefs[dataKey]
        if (raw.isNullOrBlank()) {
            PersistedAppData()
        } else {
            runCatching { json.decodeFromString<PersistedAppData>(raw) }
                .getOrElse { PersistedAppData() }
        }
    }

    suspend fun load(): PersistedAppData = dataFlow.first()

    suspend fun save(data: PersistedAppData) {
        context.dataStore.edit { prefs ->
            prefs[dataKey] = json.encodeToString(data)
        }
    }

    suspend fun update(transform: (PersistedAppData) -> PersistedAppData) {
        context.dataStore.edit { prefs ->
            val current = prefs[dataKey]?.let {
                runCatching { json.decodeFromString<PersistedAppData>(it) }.getOrNull()
            } ?: PersistedAppData()
            prefs[dataKey] = json.encodeToString(transform(current))
        }
    }

    fun exportJson(data: PersistedAppData): String =
        Json { prettyPrint = true; encodeDefaults = true }.encodeToString(data)

    fun importJson(raw: String): Result<PersistedAppData> =
        runCatching { json.decodeFromString<PersistedAppData>(raw) }
}
