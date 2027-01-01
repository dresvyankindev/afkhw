package com.afkhw.study.feature.agent

import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.afkhw.study.core.ui.Bg
import com.afkhw.study.core.ui.ErrorC
import com.afkhw.study.core.ui.HintText
import com.afkhw.study.core.ui.Surface1
import com.afkhw.study.core.ui.Surface2
import com.afkhw.study.core.ui.SurfaceCard
import com.afkhw.study.core.ui.TertiaryC
import com.afkhw.study.core.ui.TextMutedC
import com.afkhw.study.StudyApp
import com.afkhw.study.books.Textbook
import com.afkhw.study.books.renderBookPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextbookLibrarySheet(vm: AgentViewModel, onDismiss: () -> Unit, onAsk: (String) -> Unit) {
    val books by vm.textbooks.collectAsStateWithLifecycle()
    val progress by vm.bookProgress.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var pending by rememberSaveable { mutableStateOf<Uri?>(null) }
    var previewId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { pending = it }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Учебники", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "Закрыть библиотеку") }
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                val status = progress
                if (status != null) {
                    Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(status, style = MaterialTheme.typography.bodyMedium)
                    }
                } else {
                    Button(
                        onClick = {
                            runCatching { picker.launch(arrayOf("application/pdf")) }.onFailure {
                                Toast.makeText(context, "Не удалось открыть выбор PDF", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Добавить PDF")
                    }
                }
                Text(
                    "До 200 МиБ и 2000 страниц. ИИ получает только запрошенный текст, фрагменты или изображения страниц. " +
                        "Текст сохраняется в истории чата.",
                    style = MaterialTheme.typography.bodySmall, color = TextMutedC, modifier = Modifier.padding(top = 6.dp),
                )
            }
            if (books.isEmpty() && progress == null) {
                item { HintText("Добавь учебник, чтобы читать его и задавать вопросы в чате.", Modifier.fillMaxWidth().padding(12.dp)) }
            }
            items(books, key = { it.id }) { book ->
                SurfaceCard(color = Surface2) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val subject = book.subject.takeIf { it.isNotBlank() }?.let { "$it · " }.orEmpty()
                            Text("$subject${book.pageCount} стр.", style = MaterialTheme.typography.bodySmall, color = TextMutedC)
                        }
                        IconButton(onClick = { deleteId = book.id }, enabled = progress == null) {
                            Icon(Icons.Rounded.DeleteOutline, "Удалить «${book.title}»")
                        }
                    }
                    if (book.textPages == 0) {
                        Text("Похоже на скан. В вопросе укажи номер страницы.", style = MaterialTheme.typography.bodySmall, color = TertiaryC)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { previewId = book.id }) {
                            Icon(Icons.Rounded.MenuBook, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Открыть")
                        }
                        TextButton(onClick = {
                            val subject = book.subject.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                            onAsk("Как решить задание из учебника «${book.title}»$subject? ")
                            onDismiss()
                        }) { Text("Спросить") }
                    }
                }
            }
        }
    }

    pending?.let { uri ->
        ImportBookDialog(uri, busy = progress != null, onDismiss = { pending = null }) { title, subject, offset ->
            pending = null
            vm.importTextbook(uri, title, subject, offset)
        }
    }
    previewId?.let { TextbookPageDialog(it, 1) { previewId = null } }
    books.firstOrNull { it.id == deleteId }?.let { book ->
        AlertDialog(
            onDismissRequest = { deleteId = null }, containerColor = Surface2,
            title = { Text("Удалить учебник?") },
            text = { Text("«${book.title}» исчезнет из библиотеки. Исходный PDF и история чата останутся.") },
            confirmButton = {
                TextButton(onClick = { deleteId = null; vm.deleteTextbook(book.id) }, enabled = progress == null) {
                    Text("Удалить", color = ErrorC)
                }
            },
            dismissButton = { TextButton(onClick = { deleteId = null }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun ImportBookDialog(uri: Uri, busy: Boolean, onDismiss: () -> Unit, onImport: (String, String, Int) -> Unit) {
    val resolver = LocalContext.current.contentResolver
    var title by rememberSaveable(uri) { mutableStateOf<String?>(null) }
    var subject by rememberSaveable(uri) { mutableStateOf("") }
    var shift by rememberSaveable(uri) { mutableStateOf("0") }
    val offset = shift.trim().toIntOrNull()?.takeIf { it in -2000..2000 }
    LaunchedEffect(uri) {
        if (title != null) return@LaunchedEffect
        val name = withContext(Dispatchers.IO) {
            runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null
                }
            }.getOrNull().orEmpty().trim()
        }
        if (title == null) title = if (name.endsWith(".pdf", ignoreCase = true)) name.dropLast(4) else name
    }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Surface2,
        title = { Text("Добавить учебник") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title.orEmpty(), onValueChange = { title = it }, singleLine = true,
                    label = { Text("Название") }, isError = title != null && title.isNullOrBlank(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                )
                OutlinedTextField(
                    value = subject, onValueChange = { subject = it }, singleLine = true,
                    label = { Text("Предмет (необязательно)") }, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                )
                OutlinedTextField(
                    value = shift, onValueChange = { shift = it.replace('−', '-') }, singleLine = true,
                    label = { Text("Смещение страниц") }, isError = offset == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
                    supportingText = { if (offset == null) Text("Введи целое число от −2000 до +2000") },
                )
                Text("Страница PDF = печатная страница + смещение. Например, при +2 страница 5 в книге станет страницей 7 в PDF.",
                    style = MaterialTheme.typography.bodySmall, color = TextMutedC)
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (offset != null) onImport(title.orEmpty().trim(), subject.trim(), offset) },
                enabled = !busy && !title.isNullOrBlank() && offset != null,
            ) { Text("Добавить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

@Composable
fun TextbookPageDialog(bookId: String, pdfPage: Int, onDismiss: () -> Unit) {
    val library = (LocalContext.current.applicationContext as StudyApp).container.books
    val books by library.books.collectAsStateWithLifecycle()
    val book = books.firstOrNull { it.id == bookId }
    val (page, setPage) = rememberSaveable(bookId, pdfPage) { mutableStateOf(pdfPage) }
    if (book == null || page !in 1..book.pageCount) {
        AlertDialog(
            onDismissRequest = onDismiss, containerColor = Surface2,
            title = { Text("Страница недоступна") },
            text = { Text(if (book == null) "Учебник удалён или не найден в библиотеке." else "В PDF нет страницы $page.") },
            confirmButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } },
        )
        return
    }

    var jump by rememberSaveable(bookId, pdfPage) { mutableStateOf(false) }
    var result by remember(bookId, page) { mutableStateOf<Result<ImageBitmap>?>(null) }
    if (result == null) {
        LaunchedEffect(bookId, page) {
            result = withContext(Dispatchers.IO) {
                runCatching { renderBookPage(library.pdfFile(bookId), page).asImageBitmap() }
            }
        }
    }
    val image = result?.getOrNull()
    var scale by remember(image) { mutableFloatStateOf(1f) }
    var pan by remember(image) { mutableStateOf(Offset.Zero) }
    val printed = page - book.offset
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = Surface1) {
            Column(Modifier.safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(book.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = { scale = if (scale > 1f) 1f else 2f; pan = Offset.Zero }, enabled = image != null) {
                        if (scale > 1f) Icon(Icons.Rounded.ZoomOutMap, "Вписать страницу") else Icon(Icons.Rounded.ZoomIn, "Увеличить")
                    }
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "Закрыть учебник") }
                }
                Box(Modifier.weight(1f).fillMaxWidth().background(Bg).clipToBounds(), contentAlignment = Alignment.Center) {
                    when {
                        result == null -> CircularProgressIndicator()
                        image == null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            HintText("Не удалось открыть страницу $page в PDF.")
                            TextButton(onClick = { result = null }) { Text("Повторить") }
                        }
                        else -> Image(
                            bitmap = image, contentDescription = "Страница PDF $page", contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().pointerInput(image) {
                                detectTransformGestures { focus, drag, zoom, _ ->
                                    val next = (scale * zoom).coerceIn(1f, 5f)
                                    // Сохраняем точку под пальцами и ограничиваем сдвиг краями вписанного листа.
                                    val anchor = focus - Offset(size.width / 2f, size.height / 2f)
                                    val moved = anchor + (pan - anchor) * (next / scale) + drag
                                    val fit = minOf(size.width.toFloat() / image.width, size.height.toFloat() / image.height)
                                    val x = ((image.width * fit * next - size.width) / 2f).coerceAtLeast(0f)
                                    val y = ((image.height * fit * next - size.height) / 2f).coerceAtLeast(0f)
                                    pan = Offset(moved.x.coerceIn(-x, x), moved.y.coerceIn(-y, y))
                                    scale = next
                                }
                            }.graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = pan.x
                                translationY = pan.y
                            },
                        )
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { setPage(page - 1) }, enabled = result != null && page > 1) {
                        Icon(Icons.Rounded.ChevronLeft, "Предыдущая страница")
                    }
                    TextButton(onClick = { jump = true }, enabled = result != null, modifier = Modifier.weight(1f)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("PDF $page из ${book.pageCount}")
                            Text(if (printed > 0) "В книге: стр. $printed" else "Без печатного номера",
                                style = MaterialTheme.typography.bodySmall, color = TextMutedC)
                        }
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.Rounded.Edit, "Перейти к странице", Modifier.size(16.dp))
                    }
                    IconButton(onClick = { setPage(page + 1) }, enabled = result != null && page < book.pageCount) {
                        Icon(Icons.Rounded.ChevronRight, "Следующая страница")
                    }
                }
            }
        }
    }
    if (jump) {
        PageJumpDialog(book, onDismiss = { jump = false }) { jump = false; setPage(it) }
    }
}

@Composable
private fun PageJumpDialog(book: Textbook, onDismiss: () -> Unit, onJump: (Int) -> Unit) {
    var number by rememberSaveable { mutableStateOf("") }
    var printed by rememberSaveable { mutableStateOf(false) }
    val shift = if (printed) book.offset else 0
    val range = maxOf(1, 1 - shift)..(book.pageCount - shift)
    val target = number.toIntOrNull()?.takeIf { it in range }?.plus(shift)
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Surface2,
        title = { Text("Перейти к странице") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (book.offset != 0 && book.offset < book.pageCount) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !printed, onClick = { printed = false }, label = { Text("В PDF") })
                        FilterChip(selected = printed, onClick = { printed = true }, label = { Text("В книге") })
                    }
                }
                OutlinedTextField(
                    value = number, onValueChange = { number = it }, singleLine = true,
                    label = { Text(if (printed) "Печатная страница" else "Страница PDF") },
                    supportingText = { Text("От ${range.first} до ${range.last}") }, isError = number.isNotEmpty() && target == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { target?.let(onJump) }),
                )
            }
        },
        confirmButton = { TextButton(onClick = { target?.let(onJump) }, enabled = target != null) { Text("Перейти") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}
