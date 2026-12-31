package com.afkhw.study

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.afkhw.study.agent.AgentLoop
import com.afkhw.study.agent.AgentMsg
import com.afkhw.study.agent.AssistantMsg
import com.afkhw.study.agent.AttachmentPreparer
import com.afkhw.study.agent.ChatAttachment
import com.afkhw.study.agent.HomeworkFileHost
import com.afkhw.study.agent.LlmClients
import com.afkhw.study.agent.LlmException
import com.afkhw.study.agent.LocalToolHost
import com.afkhw.study.agent.ProviderConfig
import com.afkhw.study.agent.ProviderKind
import com.afkhw.study.agent.SystemMsg
import com.afkhw.study.agent.SystemPrompt
import com.afkhw.study.agent.ToolResultMsg
import com.afkhw.study.agent.UserMsg
import com.afkhw.study.agent.VisionSupport
import com.afkhw.study.books.Textbook
import com.afkhw.study.data.Conversation
import com.afkhw.study.data.EposException
import com.afkhw.study.data.HomeworkAttachment
import com.afkhw.study.data.Prefs
import com.afkhw.study.data.TaskItem
import com.afkhw.study.voice.Deepgram
import com.afkhw.study.voice.VoiceRecorder
import com.afkhw.study.work.SyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.YearMonth

/** Элемент ленты чата для отображения объявлен в ChatItem.kt (чистый Kotlin, тестируется на JVM). */

data class AgentUiState(
    val items: List<ChatItem> = emptyList(),
    val busy: Boolean = false,
    val activity: String? = null,
    val history: List<Conversation> = emptyList(),
    val activeId: String? = null,
    /** Файлы, выбранные для следующего сообщения, но ещё не отправленные. */
    val attachments: List<ChatAttachment> = emptyList(),
    /** Идёт копирование выбранных файлов. */
    val attaching: Boolean = false,
)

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

/** Состояние голосового ввода в чате. */
sealed interface VoiceState {
    data object Idle : VoiceState
    data object Recording : VoiceState
    data object Transcribing : VoiceState
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as StudyApp).container
    private val repo = container.repo
    private val prefs = container.prefs
    private val secure = container.secure

    // --- ЭПОС ---
    val snapshot = repo.snapshot
    val hasSession = repo.hasSession
    val syncing = repo.syncing
    val lastSyncAt = repo.lastSyncAt

    suspend fun homeworkMonth(month: YearMonth) = repo.homeworkMonth(month)

    private val _syncError = MutableStateFlow<String?>(null)
    val syncError: StateFlow<String?> = _syncError

    private val _syncInfo = MutableStateFlow<String?>(null)
    val syncInfo: StateFlow<String?> = _syncInfo

    // --- Задачи ---
    val tasks: StateFlow<List<TaskItem>> = repo.tasks

    // --- Настройки ---
    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<SettingsUiState> = _settings

    private val _autoSync = MutableStateFlow(prefs.autoSync)
    val autoSync: StateFlow<Boolean> = _autoSync

    // --- Агент ---
    private val _agent = MutableStateFlow(
        AgentUiState(items = ChatItems.fromHistory(repo.activeMessages), history = repo.archive.value.history, activeId = repo.archive.value.activeId)
    )
    val agent: StateFlow<AgentUiState> = _agent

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

    // ---- Учебники ----

    val textbooks: StateFlow<List<Textbook>> = container.books.books
    val bookProgress: StateFlow<String?> = container.books.progress

    fun importTextbook(uri: Uri, title: String, subject: String, offset: Int) {
        viewModelScope.launch {
            container.books.import(uri, title, subject, offset)
                .onSuccess { book ->
                    val msg = "«${book.title}» добавлен: страниц ${book.pageCount}, с текстом ${book.textPages}"
                    Toast.makeText(getApplication(), msg, Toast.LENGTH_LONG).show()
                }
                .onFailure { e ->
                    Toast.makeText(getApplication(), e.message ?: "Не удалось добавить учебник", Toast.LENGTH_LONG).show()
                }
        }
    }

    fun deleteTextbook(id: String) {
        container.books.delete(id)
    }

    // ---- Голосовой ввод (Deepgram) ----

    private val _voiceState = MutableStateFlow<VoiceState>(VoiceState.Idle)
    val voiceState: StateFlow<VoiceState> = _voiceState

    /** Распознанный текст, который нужно вставить в поле ввода чата; экран забирает его и вызывает consumeVoiceText(). */
    private val _voiceText = MutableStateFlow<String?>(null)
    val voiceText: StateFlow<String?> = _voiceText

    private var recorder: VoiceRecorder? = null

    fun consumeVoiceText() {
        _voiceText.value = null
    }

    /** Начать запись голоса. false — не вышло (нет ключа, нет микрофона/разрешения). */
    fun startVoiceRecording(): Boolean {
        if (_voiceState.value != VoiceState.Idle) return false
        val key = secure.get(Prefs.KEY_DEEPGRAM).orEmpty().trim()
        if (key.isBlank()) {
            toast("Сначала укажи ключ Deepgram: Настройки → Голосовой ввод")
            return false
        }
        val rec = VoiceRecorder()
        if (!rec.start()) {
            toast("Не удалось начать запись. Проверь разрешение на микрофон.")
            return false
        }
        recorder = rec
        _voiceState.value = VoiceState.Recording
        return true
    }

    /** Остановить запись и распознать речь. */
    fun stopVoiceRecording() {
        if (_voiceState.value != VoiceState.Recording) return
        val rec = recorder ?: return
        recorder = null
        _voiceState.value = VoiceState.Transcribing
        val key = secure.get(Prefs.KEY_DEEPGRAM).orEmpty().trim()
        viewModelScope.launch {
            try {
                val pcm = withContext(Dispatchers.IO) { rec.stop() }
                if (pcm.size < Deepgram.SAMPLE_RATE * 2 / 4) { // меньше ~0,25 с
                    _voiceState.value = VoiceState.Idle
                    toast("Слишком короткая запись — скажи ещё раз и подержи микрофон дольше")
                    return@launch
                }
                val wav = Deepgram.wav(pcm)
                val text = withContext(Dispatchers.IO) { Deepgram.transcribe(container.http, key, wav) }
                _voiceState.value = VoiceState.Idle
                if (text.isBlank()) toast("Речь не распознана — попробуй ещё раз") else _voiceText.value = text
            } catch (e: Exception) {
                _voiceState.value = VoiceState.Idle
                toast(e.message ?: "Не удалось распознать речь")
            }
        }
    }

    /** Отменить запись, ничего не отправляя. */
    fun cancelVoiceRecording() {
        if (_voiceState.value != VoiceState.Recording) return
        val rec = recorder ?: return
        recorder = null
        rec.cancel()
        _voiceState.value = VoiceState.Idle
    }

    private fun toast(msg: String) {
        Toast.makeText(getApplication(), msg, Toast.LENGTH_LONG).show()
    }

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

    // ================= ЭПОС =================

    fun sync(showInfo: Boolean = true) {
        if (repo.syncing.value) return
        viewModelScope.launch {
            _syncError.value = null
            _syncInfo.value = null
            try {
                val res = repo.sync()
                if (showInfo) _syncInfo.value = "Обновлено: уроков ${res.lessons}, ДЗ ${res.homeworks}, оценок ${res.marks}"
            } catch (e: EposException) {
                _syncError.value = e.message ?: "Ошибка ЭПОС"
            } catch (e: Exception) {
                _syncError.value = "Не удалось обновить: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    /** Вызывается после входа через ЕСИА в WebView. */
    fun onEposCookies(cookieHeader: String) {
        repo.saveSession(cookieHeader)
        sync()
    }

    fun logoutEpos() {
        repo.logout()
        _syncError.value = null
        _syncInfo.value = null
    }

    fun setAutoSync(enabled: Boolean) {
        prefs.autoSync = enabled
        _autoSync.value = enabled
        SyncWorker.setEnabled(getApplication(), enabled)
    }

    // ================= Задачи =================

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

    // ================= Настройки ИИ =================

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
        viewModelScope.launch {
            _settings.value = _settings.value.copy(modelsLoading = true, modelsError = null, info = null)
            try {
                val s = _settings.value
                val client = LlmClients.create(s.config, s.apiKey, container.http)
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

    // ================= Агент =================

    fun sendMessage(text: String) {
        val msg = text.trim()
        val state = _agent.value
        val pending = state.attachments
        if (state.busy || (msg.isEmpty() && pending.isEmpty())) return

        val s = _settings.value
        val apiKey = s.apiKey
        if (apiKey.isBlank() || s.config.model.isBlank()) {
            _agent.value = state.copy(
                items = state.items + ChatItem.Error("Сначала выберите провайдера, укажите API-ключ и модель: «Настройки» → «ИИ-агент».")
            )
            return
        }

        viewModelScope.launch {
            val history: MutableList<AgentMsg> = (listOf<AgentMsg>(SystemMsg(SystemPrompt.build(customInstructions = prefs.customInstructions))) + repo.activeMessages + UserMsg(msg, pending)).toMutableList()
            // В историю сохраняем без системного сообщения; вложения (текст/картинки) готовим только для запроса к модели.
            fun persist() = repo.setChat(history.filterNot { it is SystemMsg })
            persist()
            AttachmentPreparer.prepareAll(history) { att -> repo.chatFile(att) }
            _agent.value = AgentUiState(
                items = ChatItems.fromHistory(history),
                busy = true,
                activity = "Думает…",
                history = repo.archive.value.history,
                activeId = repo.archive.value.activeId,
            )

            try {
                val llm = LlmClients.create(s.config, apiKey, container.http)
                val host = LocalToolHost(
                    snapshot = { repo.snapshot.value },
                    tasks = { repo.tasks.value },
                    addTask = { title, date, subject -> repo.addTask(title, date, subject) },
                    setTaskDone = { id, done -> repo.setTaskDone(id, done) },
                    web = container.web,
                    homeworkFiles = object : HomeworkFileHost {
                        override suspend fun readAttachment(id: Long?, url: String?, name: String?): String =
                            repo.readHomeworkAttachment(id, url, name)
                    },
                    docs = container.docs,
                    books = container.books,
                    vision = VisionSupport.modelSupportsVision(s.config.model),
                )
                val loop = AgentLoop(llm, host, maxSteps = 14)
                val reply: AssistantMsg = withContext(Dispatchers.IO) {
                    loop.run(
                        history = history,
                        onToolCall = { call ->
                            _agent.value = _agent.value.copy(activity = LocalToolHost.describeCall(call.name, call.arguments) + "…")
                        },
                        onToolResult = { _, _ ->
                            persist()
                            _agent.value = _agent.value.copy(
                                items = ChatItems.fromHistory(history),
                                activity = "Думает…",
                            )
                        },
                    )
                }
                if (reply.text.isBlank() && reply.toolCalls.isEmpty()) {
                    history.add(AssistantMsg(text = "Готово."))
                }
                persist()
                _agent.value = AgentUiState(
                    items = ChatItems.fromHistory(history),
                    busy = false,
                    activity = null,
                    history = repo.archive.value.history,
                    activeId = repo.archive.value.activeId,
                )
            } catch (e: LlmException) {
                persist()
                _agent.value = AgentUiState(
                    items = ChatItems.fromHistory(history) + ChatItem.Error(e.message ?: "Ошибка ИИ"),
                    busy = false,
                    activity = null,
                    history = repo.archive.value.history,
                    activeId = repo.archive.value.activeId,
                )
            } catch (e: Exception) {
                persist()
                _agent.value = AgentUiState(
                    items = ChatItems.fromHistory(history) + ChatItem.Error("Ошибка: ${e.message ?: e.javaClass.simpleName}"),
                    busy = false,
                    activity = null,
                    history = repo.archive.value.history,
                    activeId = repo.archive.value.activeId,
                )
            }
        }
    }

    /** Прикрепить файл к следующему сообщению (копируется в приватную папку приложения). */
    fun attachChatFile(uri: Uri) {
        if (_agent.value.busy) return
        viewModelScope.launch {
            _agent.value = _agent.value.copy(attaching = true)
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val resolver = getApplication<Application>().contentResolver
                    var name = "file"
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (i >= 0) c.getString(i)?.takeIf { it.isNotBlank() }?.let { name = it }
                        }
                    }
                    val mime = resolver.getType(uri) ?: ""
                    val att = repo.newChatAttachment(File(name).name.ifBlank { "file" }, mime, 0)
                    val dest = repo.chatFile(att)
                    resolver.openInputStream(uri)?.use { ins -> dest.outputStream().use { ins.copyTo(it) } }
                        ?: error("Не удалось открыть файл")
                    val size = dest.length()
                    if (size > MAX_CHAT_FILE_BYTES) {
                        dest.delete()
                        error("Файл «${att.name}» больше ${MAX_CHAT_FILE_BYTES / 1024 / 1024} МБ")
                    }
                    att.copy(size = size)
                }
            }
            result.onSuccess { att ->
                _agent.value = _agent.value.copy(attaching = false, attachments = _agent.value.attachments + att)
            }.onFailure { e ->
                _agent.value = _agent.value.copy(attaching = false)
                Toast.makeText(getApplication(), e.message ?: "Не удалось прикрепить файл", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun removeChatAttachment(att: ChatAttachment) {
        if (_agent.value.busy) return
        repo.deleteChatAttachment(att)
        _agent.value = _agent.value.copy(attachments = _agent.value.attachments.filterNot { it.id == att.id })
    }

    private fun dropPendingAttachments(state: AgentUiState) {
        state.attachments.forEach { repo.deleteChatAttachment(it) }
    }

    /** «Новый чат»: текущий диалог остаётся в истории. */
    fun clearChat() {
        if (_agent.value.busy) return
        dropPendingAttachments(_agent.value)
        repo.clearChat()
        _agent.value = AgentUiState(history = repo.archive.value.history, activeId = null)
    }

    fun openChat(id: String) {
        if (_agent.value.busy) return
        dropPendingAttachments(_agent.value)
        repo.openChat(id)
        _agent.value = AgentUiState(
            items = ChatItems.fromHistory(repo.activeMessages),
            history = repo.archive.value.history,
            activeId = repo.archive.value.activeId,
        )
    }

    fun deleteChat(id: String) {
        if (_agent.value.busy && _agent.value.activeId == id) return
        repo.deleteChat(id)
        val archive = repo.archive.value
        _agent.value = if (archive.activeId == null) {
            AgentUiState(history = archive.history, activeId = null)
        } else {
            _agent.value.copy(items = ChatItems.fromHistory(repo.activeMessages), history = archive.history, activeId = archive.activeId)
        }
    }

    companion object {
        const val MAX_CHAT_FILE_BYTES = 30L * 1024 * 1024

        fun toolLabel(name: String): String = ChatItems.toolLabel(name)
    }
}
