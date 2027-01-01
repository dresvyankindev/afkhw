package com.afkhw.study.feature.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.afkhw.study.agent.ProviderKind
import com.afkhw.study.core.SettingsUiState
import com.afkhw.study.core.ui.ErrorC
import com.afkhw.study.core.ui.PrimaryC
import com.afkhw.study.core.ui.SecondaryC
import com.afkhw.study.core.ui.Surface2
import com.afkhw.study.core.ui.Surface3
import com.afkhw.study.core.ui.SurfaceCard
import com.afkhw.study.core.ui.TertiaryC
import com.afkhw.study.core.ui.lastSyncLine
import com.afkhw.study.data.Prefs
import com.afkhw.study.data.SyncSummary

/** Разделы настроек: верхний уровень — список, каждый раздел открывается отдельным экраном. */
enum class SettingsSection(val title: String, val icon: ImageVector) {
    EPOS("ЭПОС", Icons.Rounded.AccountCircle),
    AI("ИИ-агент", Icons.Rounded.AutoAwesome),
    INSTRUCTIONS("Общение и инструкции", Icons.Rounded.ChatBubbleOutline),
    SEARCH("Интернет и поиск", Icons.Rounded.Language),
    VOICE("Голосовой ввод", Icons.Rounded.Mic),
    PRIVACY("Приватность", Icons.Rounded.Lock),
}

@Composable
fun SettingsScreen(
    vm: SettingsViewModel,
    section: String?,
    onSection: (String?) -> Unit,
    onOpenLogin: () -> Unit,
    onClose: () -> Unit,
) {
    val current = SettingsSection.entries.firstOrNull { it.name == section }
    BackHandler {
        if (current != null) onSection(null) else onClose()
    }
    // Surface, а не просто background(): он задаёт светлый цвет текста по умолчанию (LocalContentColor).
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            if (current == null) {
                SettingsRoot(vm = vm, onSection = onSection, onClose = onClose)
            } else {
                SectionScaffold(title = current.title, onBack = { onSection(null) }) {
                    when (current) {
                        SettingsSection.EPOS -> EposSection(vm, onOpenLogin)
                        SettingsSection.AI -> AiSection(vm)
                        SettingsSection.INSTRUCTIONS -> InstructionsSection(vm)
                        SettingsSection.SEARCH -> SearchSection(vm)
                        SettingsSection.VOICE -> VoiceSection(vm)
                        SettingsSection.PRIVACY -> PrivacySection()
                    }
                }
            }
        }
    }
}

// ================= Верхний уровень =================

@Composable
private fun SettingsRoot(vm: SettingsViewModel, onSection: (String?) -> Unit, onClose: () -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val hasSession by vm.hasSession.collectAsStateWithLifecycle()
    val lastSyncAt by vm.lastSyncAt.collectAsStateWithLifecycle()
    val autoSync by vm.autoSync.collectAsStateWithLifecycle()

    fun status(s: SettingsSection): String = when (s) {
        SettingsSection.EPOS -> when {
            !hasSession -> "Не подключён"
            lastSyncAt > 0L -> "Подключён · ${lastSyncLine(lastSyncAt)}"
            else -> "Подключён"
        }
        SettingsSection.AI -> if (settings.apiKey.isNotBlank() && settings.config.model.isNotBlank()) {
            "${settings.config.model} · ${settings.kind.label}"
        } else "Не настроен"
        SettingsSection.INSTRUCTIONS -> if (settings.instructions.isNotBlank()) "Заданы · ${settings.instructions.length} симв." else "По умолчанию"
        SettingsSection.SEARCH -> if (settings.searchKey.isNotBlank()) "Tavily API" else "DuckDuckGo · без ключа"
        SettingsSection.VOICE -> if (settings.voiceKey.isNotBlank()) "Deepgram подключён" else "Не настроен"
        SettingsSection.PRIVACY -> if (autoSync) "Автосинхронизация включена" else "Данные только на устройстве"
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад")
            }
            Spacer(Modifier.width(4.dp))
            Text("Настройки", style = MaterialTheme.typography.headlineMedium)
        }

        SettingsSection.entries.forEach { s ->
            val shape = RoundedCornerShape(20.dp)
            SurfaceCard(modifier = Modifier.clip(shape).clickable { onSection(s.name) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).background(Surface3, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(s.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            status(s),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
            }
        }

        Text(
            "AFKHW 0.1.0 · учебный помощник",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        )
    }
}

@Composable
private fun SectionScaffold(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад")
            }
            Spacer(Modifier.width(4.dp))
            Text(title, style = MaterialTheme.typography.headlineSmall)
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
        ) {
            content()
        }
    }
}

// ================= ЭПОС =================

@Composable
private fun EposSection(vm: SettingsViewModel, onOpenLogin: () -> Unit) {
    val hasSession by vm.hasSession.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val snapshot by vm.snapshot.collectAsStateWithLifecycle()
    val lastSyncAt by vm.lastSyncAt.collectAsStateWithLifecycle()
    val syncError by vm.syncError.collectAsStateWithLifecycle()
    val syncInfo by vm.syncInfo.collectAsStateWithLifecycle()
    val autoSync by vm.autoSync.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.setAutoSync(true)
        if (!granted) {
            Toast.makeText(context, "Уведомления запрещены — синхронизация будет работать без них", Toast.LENGTH_LONG).show()
        }
    }

    fun onAutoSyncToggle(enabled: Boolean) {
        if (!enabled) {
            vm.setAutoSync(false)
            return
        }
        val needPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needPermission) permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.setAutoSync(true)
    }

    SurfaceCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(if (hasSession) SecondaryC else TertiaryC, CircleShape))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(if (hasSession) "Подключён" else "Не подключён", style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        hasSession && snapshot?.student?.profileId != null ->
                            "Профиль № ${snapshot?.student?.profileId} · ${lastSyncLine(lastSyncAt)}"
                        hasSession -> lastSyncLine(lastSyncAt)
                        else -> "Войдите через ЕСИА, чтобы загружать расписание, домашние задания и оценки"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        if (!hasSession) {
            Button(onClick = onOpenLogin, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                Icon(Icons.Rounded.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Войти через ЕСИА")
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { vm.sync() },
                    enabled = !syncing,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    if (syncing) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(if (syncing) "Обновляю…" else "Обновить")
                }
                OutlinedButton(onClick = { vm.logoutEpos() }, shape = RoundedCornerShape(14.dp)) { Text("Выйти") }
            }
        }
        if (syncError != null) {
            Spacer(Modifier.height(8.dp))
            Text(syncError!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (syncInfo != null) {
            Spacer(Modifier.height(8.dp))
            Text(syncInfo!!, style = MaterialTheme.typography.bodySmall, color = SecondaryC)
        }
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Автосинхронизация", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Каждые 6 часов в фоне; уведомление о новых оценках и ДЗ",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = autoSync, onCheckedChange = { onAutoSyncToggle(it) })
        }
    }
}

// ================= ИИ-агент =================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AiSection(vm: SettingsViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    var keyVisible by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }

    SurfaceCard {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            ProviderKind.entries.forEach { k ->
                FilterChip(
                    selected = settings.kind == k,
                    onClick = { vm.selectProvider(k) },
                    label = { Text(k.label) },
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = settings.config.baseUrl,
            onValueChange = vm::updateBaseUrl,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Адрес API (endpoint)") },
            placeholder = { Text(settings.kind.basePlaceholder) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
        )
        Spacer(Modifier.height(4.dp))
        Text(settings.kind.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = settings.apiKey,
            onValueChange = vm::updateApiKey,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("API-ключ") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            visualTransformation = if (keyVisible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { keyVisible = !keyVisible }) {
                    Icon(
                        if (keyVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (keyVisible) "Скрыть ключ" else "Показать ключ",
                    )
                }
            },
        )
        Spacer(Modifier.height(10.dp))
        Box {
            OutlinedTextField(
                value = settings.config.model,
                onValueChange = vm::updateModel,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Модель") },
                placeholder = { Text("например, gpt-4o-mini") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                trailingIcon = {
                    if (settings.modelsLoading) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Rounded.ArrowDropDown, contentDescription = "Выбрать из списка")
                        }
                    }
                },
            )
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                containerColor = Surface2,
            ) {
                if (settings.config.models.isEmpty()) {
                    DropdownMenuItem(
                        text = { Text("Список пуст — нажмите «Загрузить список моделей»") },
                        onClick = { menuOpen = false },
                    )
                } else {
                    settings.config.models.forEach { m ->
                        DropdownMenuItem(
                            text = { Text(m, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            onClick = {
                                vm.updateModel(m)
                                menuOpen = false
                            },
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = vm::refreshModels,
            enabled = !settings.modelsLoading,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        ) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (settings.modelsLoading) "Загружаю список…" else "Загрузить список моделей")
        }
        if (settings.modelsError != null) {
            Spacer(Modifier.height(8.dp))
            Text(settings.modelsError!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (settings.info != null) {
            Spacer(Modifier.height(8.dp))
            Text(settings.info!!, style = MaterialTheme.typography.bodySmall, color = SecondaryC)
        }
        if (settings.config.model.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Выбрана модель: ${settings.config.model}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ================= Свои инструкции =================

@Composable
private fun InstructionsSection(vm: SettingsViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    SurfaceCard {
        Text(
            "Напиши, как агент должен с тобой общаться и что важно учитывать. Эти пожелания добавляются в начало каждого диалога.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = settings.instructions,
            onValueChange = vm::updateInstructions,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Свои инструкции агенту") },
            placeholder = { Text("Например: обращайся на «ты», отвечай кратко, объясняй как учитель, в конце давай короткий итог…") },
            minLines = 3,
            maxLines = 8,
            shape = RoundedCornerShape(14.dp),
            supportingText = {
                Text("${settings.instructions.length} / ${Prefs.MAX_INSTRUCTIONS} · сохраняется сразу")
            },
        )
    }
}

// ================= Интернет и поиск =================

@Composable
private fun SearchSection(vm: SettingsViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    var keyVisible by remember { mutableStateOf(false) }
    SurfaceCard {
        Text(
            "Агент умеет искать в интернете и читать страницы/файлы по ссылкам (read_url). Поиск по умолчанию идёт через DuckDuckGo и не требует ключа.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = settings.searchKey,
            onValueChange = vm::updateSearchKey,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Ключ Tavily API (необязательно)") },
            placeholder = { Text("tvly-…") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            visualTransformation = if (keyVisible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { keyVisible = !keyVisible }) {
                    Icon(
                        if (keyVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (keyVisible) "Скрыть ключ" else "Показать ключ",
                    )
                }
            },
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Если указать ключ Tavily (бесплатный тариф на tavily.com), поиск будет стабильнее. Ключ хранится зашифрованным только на телефоне.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ================= Голосовой ввод =================

@Composable
private fun VoiceSection(vm: SettingsViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    var keyVisible by remember { mutableStateOf(false) }
    SurfaceCard {
        Text(
            "В чате нажми на микрофон, скажи вопрос и нажми ещё раз — запись уйдёт в Deepgram и распознанный текст появится в поле ввода.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = settings.voiceKey,
            onValueChange = vm::updateVoiceKey,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Ключ Deepgram API") },
            placeholder = { Text("ключ с console.deepgram.com") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            visualTransformation = if (keyVisible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { keyVisible = !keyVisible }) {
                    Icon(
                        if (keyVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (keyVisible) "Скрыть ключ" else "Показать ключ",
                    )
                }
            },
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Бесплатного лимита Deepgram хватает на десятки часов распознавания. Аудио отправляется только в Deepgram (api.deepgram.com) и нигде не сохраняется; ключ хранится зашифрованным только на телефоне.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ================= Приватность =================

@Composable
private fun PrivacySection() {
    SurfaceCard {
        PrivacyRow("Данные только на устройстве", "Расписание, оценки, задачи и история чата хранятся в памяти приложения на этом телефоне.")
        Spacer(Modifier.height(10.dp))
        PrivacyRow("Секреты зашифрованы", "Cookie сессии ЭПОС и API-ключи шифруются ключом Android Keystore.")
        Spacer(Modifier.height(10.dp))
        PrivacyRow("Без резервных копий", "Облачный бэкап и перенос данных отключены.")
        Spacer(Modifier.height(10.dp))
        PrivacyRow("Запросы к ИИ — напрямую", "Сообщения и данные, которые агент прочитал инструментами, уходят только выбранному провайдеру ИИ.")
    }
}

@Composable
private fun PrivacyRow(title: String, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            Icons.Rounded.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 2.dp).size(16.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
