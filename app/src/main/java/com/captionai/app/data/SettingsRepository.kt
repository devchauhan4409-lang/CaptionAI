package com.captionai.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.captionai.app.domain.model.LanguageOption
import com.captionai.app.domain.model.WhisperModelCatalog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.captionAiDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "captionai_settings"
)

data class AppSettings(
    val defaultModelId: String = WhisperModelCatalog.DEFAULT_MODEL_ID,
    val defaultLanguage: LanguageOption = LanguageOption.AUTO,
    val cpuThreads: Int = defaultRecommendedThreads()
) {
    companion object {
        fun defaultRecommendedThreads(): Int {
            val cores = Runtime.getRuntime().availableProcessors()
            return (cores - 2).coerceIn(2, 6)
        }
    }
}

class SettingsRepository(private val context: Context) {

    private object Keys {
        val DEFAULT_MODEL_ID = stringPreferencesKey("default_model_id")
        val DEFAULT_LANGUAGE = stringPreferencesKey("default_language")
        val CPU_THREADS = intPreferencesKey("cpu_threads")
    }

    val settings: Flow<AppSettings> = context.captionAiDataStore.data.map { prefs ->
        val modelId = prefs[Keys.DEFAULT_MODEL_ID] ?: WhisperModelCatalog.DEFAULT_MODEL_ID
        val langName = prefs[Keys.DEFAULT_LANGUAGE]
        val lang = LanguageOption.entries.firstOrNull { it.name == langName } ?: LanguageOption.AUTO
        val threads = prefs[Keys.CPU_THREADS] ?: AppSettings.defaultRecommendedThreads()
        AppSettings(
            defaultModelId = modelId,
            defaultLanguage = lang,
            cpuThreads = threads.coerceIn(1, 8)
        )
    }

    suspend fun setDefaultModelId(modelId: String) {
        context.captionAiDataStore.edit { it[Keys.DEFAULT_MODEL_ID] = modelId }
    }

    suspend fun setDefaultLanguage(language: LanguageOption) {
        context.captionAiDataStore.edit { it[Keys.DEFAULT_LANGUAGE] = language.name }
    }

    suspend fun setCpuThreads(threads: Int) {
        context.captionAiDataStore.edit { it[Keys.CPU_THREADS] = threads.coerceIn(1, 8) }
    }
}
