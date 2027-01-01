package com.afkhw.study.feature.agent

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Assignment
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.EventNote
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.afkhw.study.ChatItem
import com.afkhw.study.agent.ChatAttachment
import com.afkhw.study.core.markdown.LocalBookPageOpener
import com.afkhw.study.core.markdown.MarkdownContent
import com.afkhw.study.core.ui.EmptyHint
import com.afkhw.study.core.ui.ErrorC
import com.afkhw.study.core.ui.ErrorContainerC
import com.afkhw.study.core.ui.OnErrorContainerC
import com.afkhw.study.core.ui.PrimaryC
import com.afkhw.study.core.ui.PrimaryContainerC
import com.afkhw.study.core.ui.SecondaryC
import com.afkhw.study.core.ui.Surface2
import com.afkhw.study.core.ui.Surface3
import com.afkhw.study.core.ui.SurfaceCard
import com.afkhw.study.core.ui.TertiaryC
import com.afkhw.study.data.Conversation
import com.afkhw.study.files.FileOpener
import com.afkhw.study.files.FileTextExtractor
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentScreen(vm: AgentViewModel, onOpenSettings: (String?) -> Unit) {
    val state by vm.agent.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val voice by vm.voiceState.collectAsStateWithLifecycle()
    val transcript by vm.voiceText.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf("") }
    var inputFocused by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showBooks by remember { mutableStateOf(false) }
    var bookPage by remember { mutableStateOf<Pair<String, Int>?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()
    val ready = settings.apiKey.isNotBlank() && settings.config.model.isNotBlank()
    val subtitle = if (ready) "${settings.config.model} · ${settings.kind.label}" else "модель не выбрана"
    val context = LocalContext.current
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { vm.attachChatFile(it) }
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            vm.startVoiceRecording()
        } else {
            Toast.makeText(context, "Без доступа к микрофону голосовой ввод не работает", Toast.LENGTH_LONG).show()
        }
    }
    // Распознанный текст дописываем в поле ввода
    LaunchedEffect(transcript) {
        val t = transcript ?: return@LaunchedEffect
        input = if (input.isBlank()) t else input.trimEnd() + " " + t
        vm.consumeVoiceText()
    }
    // Ушли с экрана во время записи — отменяем, ничего не отправляем
    DisposableEffect(Unit) { onDispose { vm.cancelVoiceRecording() } }
    fun onMicClick() {
        if (voice != VoiceState.Idle || state.busy) return
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted) vm.startVoiceRecording() else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }
    val canSend = (input.isNotBlank() || state.attachments.isNotEmpty()) && !state.busy && !state.attaching && voice == VoiceState.Idle
    val canAttach = !state.busy && !state.attaching && voice == VoiceState.Idle
    fun openChatFile(att: ChatAttachment) {
        val f = File(File(context.filesDir, "chat-files"), att.id)
        if (!FileOpener.open(context, f, att.mime.ifEmpty { null })) {
            Toast.makeText(context, "Не удалось открыть «${att.name}»", Toast.LENGTH_SHORT).show()
        }
    }

    val feed = remember(state.items) { buildFeed(state.items) }
    val showWelcome = state.items.isEmpty() && !state.busy
    val total = (if (showWelcome) 1 else 0) + feed.size + (if (state.attaching) 1 else 0) + (if (state.busy) 1 else 0)
    LaunchedEffect(total, state.activity, state.activeId) {
        if (total > 1) runCatching { listState.animateScrollToItem(total - 1) }
    }

    CompositionLocalProvider(LocalBookPageOpener provides { bookId, page -> bookPage = bookId to page }) {
        Column(Modifier.fillMaxSize().imePadding().background(MaterialTheme.colorScheme.background)) {
            // ---- Шапка ----
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Агент", style = MaterialTheme.typography.headlineMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(6.dp).background(if (ready) SecondaryC else TertiaryC, CircleShape))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                HeaderIconButton(Icons.Rounded.MenuBook, "Учебники", enabled = !state.busy) { showBooks = true }
                if (state.history.isNotEmpty()) {
                    HeaderIconButton(Icons.Rounded.History, "История чатов") { showHistory = true }
                }
                HeaderIconButton(Icons.Rounded.Add, "Новый чат", enabled = state.items.isNotEmpty() && !state.busy) { vm.clearChat() }
            }

            // ---- Лента сообщений ----
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (showWelcome) {
                    item(key = "welcome") {
                        AgentWelcome(
                            ready = ready,
                            onOpenSettings = { onOpenSettings("AI") },
                            onSuggestion = { vm.sendMessage(it) },
                        )
                    }
                }
                itemsIndexed(feed) { index, entry ->
                    when (entry) {
                        is FeedEntry.Message -> ChatMessage(entry.item, onOpenAttachment = ::openChatFile)
                        is FeedEntry.Tools -> ToolGroupView(
                            actions = entry.actions,
                            groupKey = "g:" + entry.actions.firstOrNull()?.callId.orEmpty().ifEmpty { "idx$index" },
                        )
                    }
                }
                if (state.attaching) {
                    item(key = "attaching") { StatusLine("Прикрепляю файл…") }
                }
                if (state.busy) {
                    item(key = "busy") { StatusLine(state.activity ?: "Думает…") }
                }
            }

            // ---- Поле ввода: одна скруглённая «капсула», кнопки внутри неё ----
            Surface(
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp),
                shape = RoundedCornerShape(28.dp),
                color = Surface2,
                border = BorderStroke(
                    1.dp,
                    if (inputFocused) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant,
                ),
            ) {
                Column(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 8.dp, bottom = 6.dp)) {
                    if (state.attachments.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 6.dp, end = 6.dp, bottom = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            state.attachments.forEach { att ->
                                PendingAttachmentChip(att, onRemove = { vm.removeChatAttachment(att) }, onOpen = { openChatFile(att) })
                            }
                        }
                    }
                    when (voice) {
                        VoiceState.Recording -> Row(
                            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(8.dp).background(ErrorC, CircleShape))
                            Spacer(Modifier.width(8.dp))
                            Text("Идёт запись — говори. Нажми ■, чтобы остановить", style = MaterialTheme.typography.labelMedium, color = ErrorC)
                        }
                        VoiceState.Transcribing -> Row(
                            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp, color = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text("Распознаю речь…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        VoiceState.Idle -> Unit
                    }
                    BasicTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .onFocusChanged { inputFocused = it.isFocused },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        maxLines = 7,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        decorationBox = { innerTextField ->
                            Box(Modifier.padding(vertical = 4.dp)) {
                                if (input.isEmpty()) {
                                    Text(
                                        if (voice == VoiceState.Recording) "Говори…" else "Напиши вопрос…",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    )
                                }
                                innerTextField()
                            }
                        },
                    )
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        // Прикрепить файл
                        Box(
                            Modifier
                                .minimumInteractiveComponentSize()
                                .size(40.dp)
                                .clip(CircleShape)
                                .clickable(enabled = canAttach) { runCatching { filePicker.launch(arrayOf("*/*")) } },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.AttachFile,
                                contentDescription = "Прикрепить файл",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (canAttach) 1f else 0.35f),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        // Голосовой ввод
                        val micEnabled = voice != VoiceState.Transcribing && (voice == VoiceState.Recording || (!state.busy && !state.attaching))
                        Box(
                            Modifier
                                .minimumInteractiveComponentSize()
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(if (voice == VoiceState.Recording) ErrorC.copy(alpha = 0.18f) else Color.Transparent)
                                .clickable(enabled = micEnabled) {
                                    when (voice) {
                                        VoiceState.Idle -> onMicClick()
                                        VoiceState.Recording -> vm.stopVoiceRecording()
                                        VoiceState.Transcribing -> Unit
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            when (voice) {
                                VoiceState.Recording -> Icon(Icons.Rounded.Stop, contentDescription = "Остановить запись и распознать", tint = ErrorC, modifier = Modifier.size(22.dp))
                                VoiceState.Transcribing -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
                                VoiceState.Idle -> Icon(
                                    Icons.Rounded.Mic,
                                    contentDescription = "Голосовой ввод",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                        alpha = when {
                                            !micEnabled -> 0.35f
                                            settings.voiceKey.isNotBlank() -> 1f
                                            else -> 0.55f
                                        }
                                    ),
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                        Spacer(Modifier.width(4.dp))
                        // Отправить
                        Box(
                            Modifier
                                .minimumInteractiveComponentSize()
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(if (canSend) MaterialTheme.colorScheme.primary else Surface3)
                                .clickable(enabled = canSend) {
                                    vm.sendMessage(input)
                                    input = ""
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.ArrowUpward,
                                contentDescription = "Отправить",
                                tint = if (canSend) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }

        if (showHistory) {
            ModalBottomSheet(
                onDismissRequest = { showHistory = false },
                sheetState = sheetState,
                containerColor = MaterialTheme.colorScheme.surface,
            ) {
                HistorySheet(
                    history = state.history,
                    activeId = state.activeId,
                    onOpen = { id ->
                        vm.openChat(id)
                        showHistory = false
                    },
                    onDelete = { id -> vm.deleteChat(id) },
                    onNew = {
                        vm.clearChat()
                        showHistory = false
                    },
                    onClose = { showHistory = false },
                )
            }
        }

        if (showBooks) {
            TextbookLibrarySheet(
                vm = vm,
                onDismiss = { showBooks = false },
                onAsk = { prompt ->
                    input = prompt
                    showBooks = false
                },
            )
        }
        bookPage?.let { (id, page) ->
            TextbookPageDialog(bookId = id, pdfPage = page, onDismiss = { bookPage = null })
        }
    }
}

// ---------- Лента: сообщения и сгруппированные действия агента ----------

private sealed interface FeedEntry {
    data class Message(val item: ChatItem) : FeedEntry
    data class Tools(val actions: List<ChatItem.Tool>) : FeedEntry
}

/** Подряд идущие действия агента (Tool) собираются в один раскрывающийся блок. */
private fun buildFeed(items: List<ChatItem>): List<FeedEntry> {
    val out = ArrayList<FeedEntry>()
    val tools = ArrayList<ChatItem.Tool>()
    fun flush() {
        if (tools.isNotEmpty()) {
            out.add(FeedEntry.Tools(tools.toList()))
            tools.clear()
        }
    }
    for (item in items) {
        if (item is ChatItem.Tool) {
            tools.add(item)
        } else {
            flush()
            out.add(FeedEntry.Message(item))
        }
    }
    flush()
    return out
}

@Composable
private fun HeaderIconButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .padding(start = 4.dp)
            .minimumInteractiveComponentSize()
            .size(40.dp)
            .clip(CircleShape)
            .background(Surface2)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.4f),
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun StatusLine(text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun toolIcon(name: String): ImageVector = when (name) {
    "get_schedule" -> Icons.Rounded.CalendarMonth
    "get_homework" -> Icons.Rounded.Assignment
    "get_grades" -> Icons.Rounded.School
    "get_tasks", "add_task", "complete_task" -> Icons.Rounded.Checklist
    "web_search" -> Icons.Rounded.Search
    "read_url" -> Icons.Rounded.Language
    "read_homework_file", "create_document" -> Icons.Rounded.Description
    "create_presentation" -> Icons.Rounded.Slideshow
    "create_spreadsheet" -> Icons.Rounded.TableChart
    "list_textbooks", "read_textbook", "search_textbook" -> Icons.Rounded.MenuBook
    else -> Icons.Rounded.Build
}

/**
 * Действия агента — как в Claude Code: одна строка с шевроном, по нажатию раскрывается список.
 * У одного действия заголовок — его подпись, у нескольких — «Действия агента · N».
 */
@Composable
private fun ToolGroupView(actions: List<ChatItem.Tool>, groupKey: String) {
    var expanded by rememberSaveable(groupKey) { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val primary = MaterialTheme.colorScheme.primary
    val single = actions.size == 1
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable { expanded = !expanded }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (expanded) Icons.Rounded.ExpandMore else Icons.Rounded.ChevronRight,
                contentDescription = if (expanded) "Свернуть действия" else "Развернуть действия",
                tint = muted,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(4.dp))
            Icon(
                if (single) toolIcon(actions[0].name) else Icons.Rounded.Bolt,
                contentDescription = null,
                tint = primary.copy(alpha = 0.85f),
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                if (single) actions[0].text else "Действия агента · ${actions.size}",
                style = MaterialTheme.typography.bodyMedium,
                color = muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(Modifier.fillMaxWidth().padding(start = 10.dp, top = 2.dp)) {
                if (single) {
                    ToolDetails(actions[0])
                } else {
                    actions.forEachIndexed { i, a ->
                        ToolActionRow(a, key = groupKey + ":" + i + ":" + a.callId)
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolActionRow(action: ChatItem.Tool, key: String) {
    var open by rememberSaveable(key) { mutableStateOf(false) }
    val hasDetails = action.args.isNotBlank() || action.result.isNotBlank()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = hasDetails) { open = !open }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(6.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.7f), CircleShape))
            Spacer(Modifier.width(10.dp))
            Icon(toolIcon(action.name), contentDescription = null, tint = muted, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                action.text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                modifier = Modifier.weight(1f),
            )
            if (hasDetails) {
                Icon(
                    if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (open) "Скрыть подробности" else "Показать подробности",
                    tint = muted,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        AnimatedVisibility(open) { ToolDetails(action) }
    }
}

@Composable
private fun ToolDetails(action: ChatItem.Tool) {
    if (action.args.isBlank() && action.result.isBlank()) return
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 2.dp, bottom = 6.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (action.args.isNotBlank()) {
            Text("Аргументы", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            DetailText(action.args)
        }
        if (action.result.isNotBlank()) {
            Text("Результат", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            DetailText(action.result)
        }
    }
}

@Composable
private fun DetailText(text: String) {
    Box(Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
        Text(
            text,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, lineHeight = 16.sp),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
        )
    }
}

@Composable
private fun HistorySheet(
    history: List<Conversation>,
    activeId: String?,
    onOpen: (String) -> Unit,
    onDelete: (String) -> Unit,
    onNew: () -> Unit,
    onClose: () -> Unit,
) {
    val fmt = remember { SimpleDateFormat("dd.MM, HH:mm", Locale.getDefault()) }
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("История чатов", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            Button(onClick = onNew, shape = RoundedCornerShape(14.dp)) { Text("Новый чат") }
        }
        Spacer(Modifier.height(12.dp))
        if (history.isEmpty()) {
            EmptyHint(Icons.Rounded.History, "Пока пусто. Напиши агенту — диалог сохранится и появится здесь.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(history, key = { _, c -> c.id }) { _, c ->
                    val isActive = c.id == activeId
                    val shape = RoundedCornerShape(16.dp)
                    Surface(
                        shape = shape,
                        color = if (isActive) PrimaryContainerC else Surface2,
                        border = BorderStroke(1.dp, if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth().clip(shape).clickable { onOpen(c.id) },
                    ) {
                        Row(Modifier.padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.ChatBubbleOutline,
                                contentDescription = null,
                                tint = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    c.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    fmt.format(Date(c.updatedAt)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { onDelete(c.id) }) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = "Удалить диалог",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentWelcome(ready: Boolean, onOpenSettings: () -> Unit, onSuggestion: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 20.dp)) {
        Surface(shape = CircleShape, color = PrimaryContainerC, modifier = Modifier.size(52.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = PrimaryC, modifier = Modifier.size(26.dp))
            }
        }
        Text("Чем помочь?", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Агент видит расписание, домашку, оценки и твои задачи, умеет искать в интернете, создавать документы и читать учебники",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!ready) {
            Spacer(Modifier.height(4.dp))
            SurfaceCard {
                Text(
                    "Подключи ИИ: выбери провайдера (OpenAI, Anthropic или свой API), укажи ключ и модель.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Button(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                    Text("Настроить ИИ")
                }
            }
        } else {
            Spacer(Modifier.height(4.dp))
            val suggestions = listOf(
                Triple("Что задали на завтра?", Icons.Rounded.Assignment, "Домашка"),
                Triple("Какое расписание на завтра?", Icons.Rounded.CalendarMonth, "Расписание"),
                Triple("Какие у меня оценки?", Icons.Rounded.School, "Оценки"),
                Triple("Помоги составить план на неделю", Icons.Rounded.EventNote, "План"),
            )
            suggestions.forEach { (text, icon, tag) ->
                val shape = RoundedCornerShape(18.dp)
                Surface(
                    shape = shape,
                    color = Surface2,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth().clip(shape).clickable { onSuggestion(text) },
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(34.dp).clip(CircleShape).background(Surface3), contentAlignment = Alignment.Center) {
                            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(tag, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatMessage(item: ChatItem, onOpenAttachment: (ChatAttachment) -> Unit = {}) {
    when (item) {
        // Сообщение пользователя — компактный «пузырь» справа
        is ChatItem.User -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(
                color = Surface3,
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp),
                modifier = Modifier.widthIn(max = 300.dp),
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (item.text.isNotBlank()) {
                        Text(
                            item.text,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    item.attachments.forEach { att ->
                        UserAttachmentChip(att, onClick = { onOpenAttachment(att) })
                    }
                }
            }
        }

        // Ответ агента — без подложки и рамки, во всю ширину (как в Claude Code)
        is ChatItem.Assistant -> SelectionContainer {
            MarkdownContent(
                text = item.text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        is ChatItem.Tool -> ToolGroupView(listOf(item), groupKey = "t:" + item.callId.ifEmpty { item.text })

        is ChatItem.Error -> Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(ErrorContainerC.copy(alpha = 0.6f))
                .padding(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(Icons.Rounded.Warning, contentDescription = null, tint = ErrorC, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(item.text, style = MaterialTheme.typography.bodyMedium, color = OnErrorContainerC)
        }
    }
}

@Composable
private fun PendingAttachmentChip(att: ChatAttachment, onRemove: () -> Unit, onOpen: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        shape = shape,
        color = Surface3,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.clip(shape).clickable { onOpen() },
    ) {
        Row(Modifier.padding(start = 8.dp, end = 2.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Column {
                Text(att.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp))
                if (att.size > 0) {
                    Text(FileTextExtractor.humanSize(att.size), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            IconButton(onClick = onRemove, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "Убрать файл", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun UserAttachmentChip(att: ChatAttachment, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
        modifier = Modifier.widthIn(max = 270.dp).clip(shape).clickable { onClick() },
    ) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f, fill = false)) {
                Text(att.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val meta = listOfNotNull(FileTextExtractor.humanSize(att.size).takeIf { it.isNotEmpty() }, "нажми, чтобы открыть").joinToString(" · ")
                Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}
