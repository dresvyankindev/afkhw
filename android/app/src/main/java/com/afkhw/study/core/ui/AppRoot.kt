package com.afkhw.study.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.afkhw.study.feature.agent.AgentScreen
import com.afkhw.study.feature.agent.AgentViewModel
import com.afkhw.study.feature.auth.LoginScreen
import com.afkhw.study.feature.grades.GradesScreen
import com.afkhw.study.feature.grades.GradesViewModel
import com.afkhw.study.feature.homework.HomeworkViewModel
import com.afkhw.study.feature.homework.TomorrowScreen
import com.afkhw.study.feature.settings.SettingsScreen
import com.afkhw.study.feature.settings.SettingsViewModel

private enum class Tab(val label: String, val icon: ImageVector) {
    HOMEWORK("Задания", Icons.Rounded.Today),
    AGENT("Агент", Icons.Rounded.AutoAwesome),
    GRADES("Оценки", Icons.Rounded.School),
}

@Composable
fun AppRoot() {
    val homeworkVm: HomeworkViewModel = viewModel()
    val agentVm: AgentViewModel = viewModel()
    val gradesVm: GradesViewModel = viewModel()
    val settingsVm: SettingsViewModel = viewModel()

    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    var showLogin by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var settingsSection by rememberSaveable { mutableStateOf<String?>(null) }

    fun openSettings(section: String?) {
        settingsSection = section
        settingsOpen = true
    }

    if (showLogin) {
        LoginScreen(onCookies = settingsVm::onEposCookies, onClose = { showLogin = false })
        return
    }
    if (settingsOpen) {
        SettingsScreen(
            vm = settingsVm,
            section = settingsSection,
            onSection = { settingsSection = it },
            onOpenLogin = { showLogin = true },
            onClose = {
                settingsOpen = false
                settingsSection = null
            },
        )
        return
    }

    val tabs = Tab.entries
    // Когда открыта клавиатура (в чате), нижнюю панель прячем: поле ввода поднимается прямо над ней.
    val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            if (!keyboardOpen) {
                Column {
                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                    ) {
                        tabs.forEachIndexed { index, tab ->
                            NavigationBarItem(
                                selected = tabIndex == index,
                                onClick = { tabIndex = index },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
        ) {
            when (tabs[tabIndex]) {
                Tab.HOMEWORK -> TomorrowScreen(vm = homeworkVm, onOpenSettings = ::openSettings)
                Tab.AGENT -> AgentScreen(vm = agentVm, onOpenSettings = ::openSettings)
                Tab.GRADES -> GradesScreen(vm = gradesVm, onOpenSettings = ::openSettings)
            }
        }
    }
}
