package com.afkhw.study.files

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper

/** Извлечение текста из PDF через pdfbox-android (инициализируется в StudyApp). */
object PdfBoxText {
    fun extract(bytes: ByteArray): String? {
        return runCatching {
            PDDocument.load(bytes).use { doc ->
                val stripper = PDFTextStripper()
                stripper.sortByPosition = true
                stripper.getText(doc)
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /** Вызывается один раз при старте приложения. */
    fun init(context: android.content.Context) {
        runCatching { PDFBoxResourceLoader.init(context.applicationContext) }
        FileTextExtractor.pdfExtractor = { bytes -> extract(bytes) }
    }
}
