package com.afkhw.study.feature.homework

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.afkhw.study.StudyApp
import com.afkhw.study.data.HomeworkAttachment
import com.afkhw.study.data.TaskItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.time.YearMonth

/** Экран «Задания»: снимок ЭПОС, синхронизация, вложения ДЗ и личные задачи. */
class HomeworkViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as StudyApp).container
    private val repo = container.repo

    val snapshot = repo.snapshot
    val hasSession = repo.hasSession
    val syncing = repo.syncing
    val lastSyncAt = repo.lastSyncAt
    val syncError: StateFlow<String?> = container.sync.error
    val syncInfo: StateFlow<String?> = container.sync.info

    val tasks: StateFlow<List<TaskItem>> = repo.tasks

    suspend fun homeworkMonth(month: YearMonth) = repo.homeworkMonth(month)

    fun sync(showInfo: Boolean = true) = container.sync.sync(showInfo)

    // ---- Вложения домашних заданий ЭПОС ----

    private val _attachmentBusy = MutableStateFlow<Set<String>>(emptySet())
    val attachmentBusy: StateFlow<Set<String>> = _attachmentBusy

    fun attachmentKey(att: HomeworkAttachment): String = "${att.id ?: att.url ?: att.name}"

    /** Скачать вложение ДЗ в «Загрузки/AFKHW» и открыть. */
    fun downloadEposAttachment(att: HomeworkAttachment, onDone: (ok: Boolean, message: String, file: File?) -> Unit) {
        val key = attachmentKey(att)
        if (key in _attachmentBusy.value) return
        _attachmentBusy.value = _attachmentBusy.value + key
        viewModelScope.launch {
            try {
                val (file, where) = repo.saveHomeworkAttachment(att)
                _attachmentBusy.value = _attachmentBusy.value - key
                onDone(true, "Сохранено: $where", file)
            } catch (e: Exception) {
                _attachmentBusy.value = _attachmentBusy.value - key
                onDone(false, e.message ?: "Не удалось скачать вложение", null)
            }
        }
    }

    // ---- Личные задачи ----

    fun addTask(title: String, date: String?, subject: String?) {
        if (title.isBlank()) return
        repo.addTask(title, date, subject)
    }

    fun toggleTask(id: String) {
        val t = repo.tasks.value.firstOrNull { it.id == id } ?: return
        repo.setTaskDone(id, !t.done)
    }

    fun deleteTask(id: String) {
        repo.deleteTask(id)
    }
}
