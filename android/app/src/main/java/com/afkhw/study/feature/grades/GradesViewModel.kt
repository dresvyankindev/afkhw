package com.afkhw.study.feature.grades

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.afkhw.study.StudyApp
import kotlinx.coroutines.flow.StateFlow

/** Экран «Оценки»: снимок ЭПОС и обновление. */
class GradesViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as StudyApp).container

    val snapshot = container.repo.snapshot
    val hasSession: StateFlow<Boolean> = container.repo.hasSession
    val syncing: StateFlow<Boolean> = container.repo.syncing

    fun sync() = container.sync.sync(showInfo = false)
}
