package com.afkhw.study.core

import android.content.Context
import com.afkhw.study.agent.LlmClients
import com.afkhw.study.agent.ProviderConfig
import com.afkhw.study.agent.ProviderKind
import com.afkhw.study.data.Prefs
import com.afkhw.study.security.SecureStore
import com.afkhw.study.work.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

data class SettingsUiState(
    val kind: ProviderKind = ProviderKind.OPENAI,
    val config: ProviderConfig = ProviderConfig(),
    val apiKey: String = "",
    val modelsLoading: Boolean = false,
    val modelsError: String? = null,
    val info: String? = null,
    val searchKey: String = "",
    /** Ключ Deepgram для голосового ввода. */
    val voiceKey: String = "",
    /** Свои инструкции агенту (как общаться). */
    val instructions: String = "",
)

/**
 * Общее состояние настроек: AI-провайдер и ключ, Tavily, Deepgram, свои инструкции, автосинхронизация.
 * Живёт в AppContainer, чтобы экран настроек и чат видели одни и те же значения.
 */
class SettingsController(
    private val context: Context,
    private val prefs: Prefs,
    private val secure: SecureStore,
    private val http: OkHttpClient,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<SettingsUiState> = _settings

    private val _autoSync = MutableStateFlow(prefs.autoSync)
    val autoSync: StateFlow<Boolean> = _autoSync

    private fun loadSettings(): SettingsUiState {
        val kind = prefs.providerKind
        return SettingsUiState(
            kind = kind,
            config = prefs.config(kind),
            apiKey = secure.get(prefs.apiKeyName(kind)) ?: "",
            searchKey = secure.get(Prefs.KEY_SEARCH_TAVILY) ?: "",
            voiceKey = secure.get(Prefs.KEY_DEEPGRAM) ?: "",
            instructions = prefs.customInstructions,
        )
    }

    fun updateSearchKey(key: String) {
        secure.put(Prefs.KEY_SEARCH_TAVILY, key.trim())
        _settings.value = _settings.value.copy(searchKey = key)
    }

    fun updateVoiceKey(key: String) {
        val v = key.trim()
        secure.put(Prefs.KEY_DEEPGRAM, v.ifEmpty { null })
        _settings.value = _settings.value.copy(voiceKey = key)
    }

    /** Свои инструкции агенту: сохраняются сразу при вводе (до 2000 символов). */
    fun updateInstructions(text: String) {
        val t = text.take(Prefs.MAX_INSTRUCTIONS)
        prefs.customInstructions = t
        _settings.value = _settings.value.copy(instructions = t)
    }

    fun selectProvider(kind: ProviderKind) {
        prefs.providerKind = kind
        _settings.value = _settings.value.copy(
            kind = kind,
            config = prefs.config(kind),
            apiKey = secure.get(prefs.apiKeyName(kind)) ?: "",
            modelsLoading = false,
            modelsError = null,
            info = null,
        )
    }

    fun updateBaseUrl(url: String) = saveConfig(_settings.value.config.copy(baseUrl = url))

    fun updateModel(model: String) = saveConfig(_settings.value.config.copy(model = model))

    fun updateApiKey(key: String) {
        secure.put(prefs.apiKeyName(_settings.value.kind), key)
        _settings.value = _settings.value.copy(apiKey = key)
    }

    private fun saveConfig(config: ProviderConfig) {
        prefs.saveConfig(config)
        _settings.value = _settings.value.copy(config = config)
    }

    fun refreshModels() {
        if (_settings.value.modelsLoading) return
        if (_settings.value.apiKey.isBlank()) {
            _settings.value = _settings.value.copy(modelsError = "Сначала укажите API-ключ", info = null)
            return
        }
        scope.launch {
            _settings.value = _settings.value.copy(modelsLoading = true, modelsError = null, info = null)
            try {
                val s = _settings.value
                val client = LlmClients.create(s.config, s.apiKey, http)
                val models = withContext(Dispatchers.IO) { client.listModels() }
                val cur = _settings.value
                val newConfig = cur.config.copy(models = models)
                prefs.saveConfig(newConfig)
                _settings.value = cur.copy(
                    config = newConfig,
                    modelsLoading = false,
                    modelsError = null,
                    info = if (models.isEmpty()) "Список моделей пуст — введите название вручную" else "Доступно моделей: ${models.size}",
                )
            } catch (e: Exception) {
                val cur = _settings.value
                _settings.value = cur.copy(modelsLoading = false, modelsError = e.message ?: "Не удалось загрузить модели")
            }
        }
    }

    fun setAutoSync(enabled: Boolean) {
        prefs.autoSync = enabled
        _autoSync.value = enabled
        SyncWorker.setEnabled(context, enabled)
    }
}
