package com.afkhw.study.files

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/** Сохранение файлов: в общую папку «Загрузки/AFKHW» и во внутреннюю папку приложения. */
object FileSaver {
    const val PUBLIC_SUBDIR = "AFKHW"

    /**
     * Сохранить файл в «Загрузки/AFKHW» (Android 10+ через MediaStore, иначе — в папку загрузок приложения).
     * Возвращает человекочитаемое место: «Загрузки/AFKHW/имя».
     */
    fun saveToDownloads(context: Context, displayName: String, mime: String, bytes: ByteArray): String {
        val safe = sanitizeFileName(displayName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, safe)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + PUBLIC_SUBDIR)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { it.write(bytes) }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    return "Загрузки/$PUBLIC_SUBDIR/$safe"
                }
            }
        }
        // запасной путь (Android 8–9 или если MediaStore не сработал)
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.resolve(PUBLIC_SUBDIR) ?: File(context.filesDir, "downloads")
        dir.mkdirs()
        val f = uniqueFile(dir, safe)
        f.writeBytes(bytes)
        return f.absolutePath
    }

    fun sanitizeFileName(name: String): String {
        val cleaned = name.replace(Regex("[\\\\/:*?\"<>|\\r\\n\\t]"), " ").replace(Regex("\\s+"), " ").trim().trim('.')
        return cleaned.take(120).ifEmpty { "file" }
    }

    /** Файл с таким именем уже есть — добавляет « (2)», « (3)»… */
    fun uniqueFile(dir: File, name: String): File {
        var f = File(dir, name)
        if (!f.exists()) return f
        val base = name.substringBeforeLast('.', name)
        val ext = if (name.contains('.')) "." + name.substringAfterLast('.') else ""
        var i = 2
        while (f.exists()) {
            f = File(dir, "$base ($i)$ext")
            i++
        }
        return f
    }
}
