package com.afkhw.study.data

import android.content.Context
import com.afkhw.study.agent.ProviderConfig
import com.afkhw.study.agent.ProviderKind
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Обычные (не секретные) настройки в SharedPreferences. */
class Prefs(context: Context) {
    private val p = context.getSharedPreferences("afkhw_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    var autoSync: Boolean
        get() = p.getBoolean("auto_sync", false)
        set(value) {
            p.edit().putBoolean("auto_sync", value).apply()
        }

    /** Когда cookie сессии ЭПОС были сохранены (мс). */
    var eposSavedAt: Long
        get() = p.getLong("epos_saved_at", 0L)
        set(value) {
            p.edit().putLong("epos_saved_at", value).apply()
        }

    var providerKind: ProviderKind
        get() = runCatching { ProviderKind.valueOf(p.getString("provider_kind", null) ?: "") }.getOrDefault(ProviderKind.OPENAI)
        set(value) {
            p.edit().putString("provider_kind", value.name).apply()
        }

    fun config(kind: ProviderKind): ProviderConfig {
        val raw = p.getString("provider.${kind.name}", null) ?: return ProviderConfig(kind = kind)
        return runCatching { json.decodeFromString<ProviderConfig>(raw) }.getOrDefault(ProviderConfig(kind = kind)).copy(kind = kind)
    }

    fun saveConfig(cfg: ProviderConfig) {
        p.edit().putString("provider.${cfg.kind.name}", json.encodeToString(cfg)).apply()
    }

    fun apiKeyName(kind: ProviderKind): String = "api_key.${kind.name}"

    /** Свои инструкции агенту (как общаться, стиль ответов и т. п.). Не секрет, но и не секретные данные. */
    var customInstructions: String
        get() = p.getString("custom_instructions", "") ?: ""
        set(value) {
            p.edit().putString("custom_instructions", value.take(MAX_INSTRUCTIONS)).apply()
        }

    companion object {
        /** Ключ Tavily для веб-поиска (необязательный, хранится зашифрованным в SecureStore). */
        const val KEY_SEARCH_TAVILY = "search.tavily"

        /** Ключ Deepgram для голосового ввода (хранится зашифрованным в SecureStore). */
        const val KEY_DEEPGRAM = "voice.deepgram"

        const val MAX_INSTRUCTIONS = 2000
    }
}
