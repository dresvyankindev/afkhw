package com.afkhw.study.agent

import com.afkhw.study.files.FileKind
import com.afkhw.study.files.FileTextExtractor
import java.io.File
import java.util.Base64

/**
 * Готовит историю к отправке модели: для сообщений с вложениями извлекает текст
 * (txt, docx, pdf, pptx, xlsx…) и кодирует картинки для vision-моделей.
 * Результат кладётся в @Transient-поля UserMsg и не сохраняется на диск.
 */
object AttachmentPreparer {
    const val MAX_TEXT_PER_FILE = 8000
    const val MAX_TEXT_TOTAL = 16000
    const val MAX_IMAGE_BYTES = 4 * 1024 * 1024

    /** Заменяет в списке сообщения с вложениями на подготовленные копии. */
    fun prepareAll(messages: MutableList<AgentMsg>, resolve: (ChatAttachment) -> File?) {
        for (i in messages.indices) {
            val m = messages[i]
            if (m is UserMsg && m.attachments.isNotEmpty()) messages[i] = prepare(m, resolve)
        }
    }

    fun prepare(m: UserMsg, resolve: (ChatAttachment) -> File?): UserMsg {
        val sb = StringBuilder(m.text)
        val images = ArrayList<ImagePart>()
        var textBudget = MAX_TEXT_TOTAL
        for (a in m.attachments) {
            val f = resolve(a)
            if (f == null || !f.exists()) {
                sb.append("\n\n[Вложение «${a.name}» недоступно]")
                continue
            }
            val bytes = runCatching { f.readBytes() }.getOrNull()
            if (bytes == null || bytes.isEmpty()) {
                sb.append("\n\n[Вложение «${a.name}» не удалось прочитать]")
                continue
            }
            val mime = a.mime.ifEmpty { null }
            val kind = FileTextExtractor.kindOf(a.name, mime)
            if (kind == FileKind.IMAGE) {
                val imgMime = FileTextExtractor.imageMime(a.name, mime)
                when {
                    imgMime == null -> sb.append("\n\n[Изображение «${a.name}»: формат не поддерживается моделями (нужен png, jpg, webp или gif)]")
                    bytes.size > MAX_IMAGE_BYTES -> sb.append("\n\n[Изображение «${a.name}» слишком большое (${FileTextExtractor.humanSize(bytes.size.toLong())}, максимум 4 МБ)]")
                    else -> images.add(ImagePart(imgMime, Base64.getEncoder().encodeToString(bytes)))
                }
                continue
            }
            if (textBudget <= 0) {
                sb.append("\n\n[Вложение «${a.name}» пропущено: превышен лимит текста вложений]")
                continue
            }
            val limit = minOf(MAX_TEXT_PER_FILE, textBudget)
            val text = FileTextExtractor.extractText(bytes, a.name, mime, limit)
            if (text.isNullOrBlank()) {
                sb.append("\n\n[Вложение «${a.name}»: не удалось извлечь текст (${FileTextExtractor.kindLabel(kind)})]")
            } else {
                sb.append("\n\n[Вложение «${a.name}»]\n").append(text)
                textBudget -= text.length
            }
        }
        return m.copy(preparedText = sb.toString(), images = images)
    }
}
