package com.afkhw.study.core

import com.afkhw.study.data.EposException
import com.afkhw.study.data.StudyRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Общее состояние синхронизации с ЭПОС: ошибка и итог последнего запуска, сам запуск. */
class SyncController(private val repo: StudyRepository) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private val _info = MutableStateFlow<String?>(null)
    val info: StateFlow<String?> = _info

    fun sync(showInfo: Boolean = true) {
        if (repo.syncing.value) return
        scope.launch {
            _error.value = null
            _info.value = null
            try {
                val res = repo.sync()
                if (showInfo) _info.value = "Обновлено: уроков ${res.lessons}, ДЗ ${res.homeworks}, оценок ${res.marks}"
            } catch (e: EposException) {
                _error.value = e.message ?: "Ошибка ЭПОС"
            } catch (e: Exception) {
                _error.value = "Не удалось обновить: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    fun clearMessages() {
        _error.value = null
        _info.value = null
    }
}
