package ru.urbelyx.app.tasks.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.launch
import ru.urbelyx.app.design.ui.AppDrawerSheet
import ru.urbelyx.app.design.ui.EmptyState
import ru.urbelyx.app.design.ui.NavItem
import ru.urbelyx.app.design.ui.TopBar
import ru.urbelyx.app.model.Permission
import ru.urbelyx.app.model.RoleTitles
import ru.urbelyx.app.tasks.AppController
import ru.urbelyx.app.tasks.Section
import ru.urbelyx.app.tasks.Sections
import ru.urbelyx.app.tasks.SignedIn

/** Рабочие экраны: боковое меню по правам, список, карточка задачи, сотрудники, профиль. */
@Composable
fun MainShell(controller: AppController, session: SignedIn, version: String) {
    val sections = Sections.of(session.me)
    var sectionIndex by rememberSaveable { mutableIntStateOf(0) }
    var profile by rememberSaveable { mutableStateOf(false) }
    var openTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    var refreshKey by rememberSaveable { mutableIntStateOf(0) }
    var creating by rememberSaveable { mutableStateOf(false) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    // Хранит выбранную вкладку и поиск списка, пока открыта карточка: иначе после «назад» вкладка сбрасывалась.
    val saved = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()
    val section = sections.getOrNull(sectionIndex)
    // Нажали на уведомление — открыть его задачу поверх текущего раздела.
    val fromNotification = controller.taskToOpen
    LaunchedEffect(controller.peopleToOpen) {
        if (controller.peopleToOpen) {
            sections.indexOf(Section.PEOPLE).takeIf { it >= 0 }?.let { sectionIndex = it; profile = false; openTaskId = null; creating = false }
            controller.peopleOpened()
        }
    }
    LaunchedEffect(fromNotification) {
        if (fromNotification != null) { creating = false; profile = false; openTaskId = fromNotification; controller.taskOpened() }
    }

    if (creating) {
        BackHandler { creating = false }
        Column(Modifier.fillMaxSize()) {
            TopBar("Новая заявка", onBack = { creating = false })
            // Box обязателен: лист выбора ложится поверх экрана. В Column ему осталась бы нулевая высота.
            Box(Modifier.weight(1f)) {
                CreateTaskScreen(session, onCreated = { creating = false; refreshKey++; openTaskId = it.id },
                    onCancel = { creating = false }, onSignedOut = controller::signedOut)
            }
        }
        return
    }
    if (openTaskId != null) {
        BackHandler { openTaskId = null }
        Column(Modifier.fillMaxSize()) {
            TopBar("Заявка", onBack = { openTaskId = null })
            // Box обязателен: листы действий ложатся поверх карточки. В Column им осталась бы нулевая высота.
            Box(Modifier.weight(1f)) {
                TaskDetailScreen(session, openTaskId!!, onChanged = { refreshKey++ }, onSignedOut = controller::signedOut)
            }
        }
        return
    }
    BackHandler(enabled = drawer.isOpen) { scope.launch { drawer.close() } }
    ModalNavigationDrawer(drawerState = drawer, drawerContent = {
        AppDrawerSheet(
            name = session.me.name, roleLine = RoleTitles.line(session.me.roles),
            items = sections.map { NavItem(it.title, icon(it), tag = "nav_${it.name.lowercase()}") },
            selected = sectionIndex, onSelect = { sectionIndex = it; profile = false; scope.launch { drawer.close() } },
            profile = NavItem("Профиль и настройки", Icons.Filled.Settings, tag = "nav_profile"), profileSelected = profile,
            onProfile = { profile = true; scope.launch { drawer.close() } }, version = "Версия $version",
        )
    }) {
        Column(Modifier.fillMaxSize()) {
            val title = if (profile) "Профиль" else section?.title ?: "Urbelyx"
            TopBar(title, subtitle = session.me.name, onMenu = { scope.launch { drawer.open() } }) {
                if (!profile && section == Section.TASKS && session.me.can(Permission.TASKS_CREATE)) {
                    IconButton(onClick = { creating = true }, Modifier.testTag("new_task")) { Icon(Icons.Filled.Add, "Новая заявка") }
                }
                if (!profile && section != Section.PEOPLE) IconButton(onClick = { refreshKey++ }, Modifier.testTag("refresh")) { Icon(Icons.Filled.Refresh, "Обновить") }
            }
            when {
                profile -> ProfileScreen(session, version, controller::askPasswordChange, controller::askPinChange,
                    controller.panelSecret(), controller::logout)
                section == Section.MY_TASKS -> saved.SaveableStateProvider("my_tasks") {
                    TaskListScreen(session, mine = true, refreshKey, { openTaskId = it.id }, controller::signedOut)
                }
                section == Section.TASKS -> saved.SaveableStateProvider("tasks") {
                    TaskListScreen(session, mine = false, refreshKey, { openTaskId = it.id }, controller::signedOut)
                }
                section == Section.DUTY -> DutyScreen(session, refreshKey, controller::signedOut)
                section == Section.NOTICES -> NoticesScreen(session, refreshKey, controller::signedOut)
                section == Section.PEOPLE -> PeopleScreen(session)
                else -> EmptyState("Разделов нет", "Для вашей роли в приложении пока нет разделов. Обратитесь к администратору.")
            }
        }
    }
}

private fun icon(section: Section) = when (section) {
    Section.MY_TASKS -> Icons.AutoMirrored.Outlined.Assignment
    Section.TASKS -> Icons.AutoMirrored.Filled.List
    Section.DUTY -> Icons.Outlined.Schedule
    Section.NOTICES -> Icons.Outlined.Campaign
    Section.PEOPLE -> Icons.Outlined.Groups
}
