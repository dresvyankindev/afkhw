package com.afkhw.study.feature.agent

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.afkhw.study.ChatItem
import com.afkhw.study.ChatItems
import com.afkhw.study.StudyApp
import com.afkhw.study.agent.AgentLoop
import com.afkhw.study.agent.AgentMsg
import com.afkhw.study.agent.AssistantMsg
import com.afkhw.study.agent.AttachmentPreparer
import com.afkhw.study.agent.ChatAttachment
import com.afkhw.study.agent.HomeworkFileHost
import com.afkhw.study.agent.LlmClients
import com.afkhw.study.agent.LlmException
import com.afkhw.study.agent.LocalToolHost
import com.afkhw.study.agent.SystemMsg
import com.afkhw.study.agent.SystemPrompt
import com.afkhw.study.agent.UserMsg
import com.afkhw.study.agent.VisionSupport
import com.afkhw.study.books.Textbook
import com.afkhw.study.core.SettingsUiState
import com.afkhw.study.data.Conversation
import com.afkhw.study.data.Prefs
import com.afkhw.study.voice.Deepgram
import com.afkhw.study.voice.VoiceRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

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

/** Состояние голосового ввода в чате. */
sealed interface VoiceState {
    data object Idle : VoiceState
    data object Recording : VoiceState
    data object Transcribing : VoiceState
}

/** Чат с агентом: диалог, вложения, голосовой ввод и библиотека учебников. */
class AgentViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as StudyApp).container
    private val repo = container.repo
    private val prefs = container.prefs
    private val secure = container.secure

    /** Настройки провайдера и ключей (те же, что на экране «Настройки»). */
    val settings: StateFlow<SettingsUiState> = container.settings.settings

    // ---- Агент ----

    private val _agent = MutableStateFlow(
        AgentUiState(items = ChatItems.fromHistory(repo.activeMessages), history = repo.archive.value.history, activeId = repo.archive.value.activeId)
    )
    val agent: StateFlow<AgentUiState> = _agent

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

    // ---- Сообщения ----

    fun sendMessage(text: String) {
        val msg = text.trim()
        val state = _agent.value
        val pending = state.attachments
        if (state.busy || (msg.isEmpty() && pending.isEmpty())) return

        val s = settings.value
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
    }
}
