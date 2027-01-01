package com.afkhw.study

import android.app.Application
import android.content.Context
import com.afkhw.study.books.TextbookLibrary
import com.afkhw.study.core.SettingsController
import com.afkhw.study.core.SyncController
import com.afkhw.study.data.EposDefaults
import com.afkhw.study.data.Prefs
import com.afkhw.study.data.StudyRepository
import com.afkhw.study.docs.DocumentHostImpl
import com.afkhw.study.files.PdfBoxText
import com.afkhw.study.security.SecureStore
import com.afkhw.study.web.WebTools
import com.afkhw.study.work.Notifier
import com.afkhw.study.work.SyncWorker

/** Ручной DI: всё общее создаётся один раз здесь и раздаётся ViewModel'ям по фичам. */
class AppContainer(context: Context) {
    val secure = SecureStore(context)
    val prefs = Prefs(context)
    val http = EposDefaults.httpClient()
    val repo = StudyRepository(context, secure, prefs, http)
    val web = WebTools(http, tavilyKey = { secure.get(Prefs.KEY_SEARCH_TAVILY) })
    val docs = DocumentHostImpl(context)
    val books = TextbookLibrary(context)
    val settings = SettingsController(context, prefs, secure, http)
    val sync = SyncController(repo)
}

class StudyApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        PdfBoxText.init(this)
        container = AppContainer(this)
        Notifier.createChannel(this)
        if (container.prefs.autoSync) {
            SyncWorker.setEnabled(this, true)
        }
    }
}
