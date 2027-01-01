package com.afkhw.study.feature.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.afkhw.study.StudyApp
import com.afkhw.study.agent.ProviderKind
import com.afkhw.study.core.SettingsUiState
import kotlinx.coroutines.flow.StateFlow

/** Экран «Настройки»: ЭПОС-сессия и синхронизация + настройки ИИ/голоса/поиска. */
class SettingsViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as StudyApp).container
    private val repo = container.repo
    private val ctl = container.settings

    val snapshot = repo.snapshot
    val hasSession = repo.hasSession
    val syncing = repo.syncing
    val lastSyncAt = repo.lastSyncAt
    val syncError: StateFlow<String?> = container.sync.error
    val syncInfo: StateFlow<String?> = container.sync.info

    val settings: StateFlow<SettingsUiState> = ctl.settings
    val autoSync: StateFlow<Boolean> = ctl.autoSync

    fun sync(showInfo: Boolean = true) = container.sync.sync(showInfo)

    /** Вызывается после входа через ЕСИА в WebView. */
    fun onEposCookies(cookieHeader: String) {
        repo.saveSession(cookieHeader)
        sync()
    }

    fun logoutEpos() {
        repo.logout()
        container.sync.clearMessages()
    }

    fun setAutoSync(enabled: Boolean) = ctl.setAutoSync(enabled)

    fun selectProvider(kind: ProviderKind) = ctl.selectProvider(kind)
    fun updateBaseUrl(url: String) = ctl.updateBaseUrl(url)
    fun updateModel(model: String) = ctl.updateModel(model)
    fun updateApiKey(key: String) = ctl.updateApiKey(key)
    fun refreshModels() = ctl.refreshModels()
    fun updateInstructions(text: String) = ctl.updateInstructions(text)
    fun updateSearchKey(key: String) = ctl.updateSearchKey(key)
    fun updateVoiceKey(key: String) = ctl.updateVoiceKey(key)
}
