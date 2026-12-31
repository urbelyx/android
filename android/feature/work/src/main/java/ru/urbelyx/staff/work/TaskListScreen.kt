package ru.urbelyx.staff.work

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.staff.network.WorkerApplication
import ru.urbelyx.staff.network.gist
import ru.urbelyx.staff.network.WorkerSession
import ru.urbelyx.staff.design.R
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.StaffMessage
import ru.urbelyx.staff.design.StatusTone
import ru.urbelyx.staff.design.ui.EmptyState
import ru.urbelyx.staff.design.ui.Req
import ru.urbelyx.staff.design.ui.RequestCard
import ru.urbelyx.staff.design.ui.SectionTitle
import androidx.compose.ui.platform.LocalContext

@Composable
fun TaskListScreen(
    user: WorkerSession,
    tasks: List<WorkerApplication>,
    staleTasks: List<WorkerApplication> = emptyList(),
    busy: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    onSelect: (WorkerApplication) -> Unit,
    onLogout: () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.staff_my_applications), color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.staff_assigned_count, tasks.size, user.displayName.ifBlank { user.login }), color = Muted, fontSize = 13.sp)
            }
            TextButton(onClick = onLogout, enabled = !busy) { Text(stringResource(R.string.staff_profile), color = Muted) }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onRefresh, enabled = !busy) { Text(stringResource(R.string.staff_refresh)) }
        }
        if (error != null) { ErrorMessage(error); Spacer(Modifier.height(12.dp)) }
        if (tasks.isEmpty() && staleTasks.isEmpty() && !busy) {
            EmptyState(stringResource(R.string.staff_no_assigned_applications), stringResource(R.string.staff_no_assigned_hint))
        } else {
            LazyColumn(Modifier.testTag("worker_task_list"), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 28.dp)) {
                if (tasks.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.staff_assigned_now)) }
                    items(tasks, key = { "active-${it.id}" }) { task -> TaskCard(task, onClick = { onSelect(task) }, tag = "task_${task.id}") }
                }
                if (staleTasks.isNotEmpty()) {
                    item {
                        StaffMessage(stringResource(R.string.staff_saved_phone_unverified), StatusTone.WARNING)
                    }
                    items(staleTasks, key = { "stale-${it.id}" }) {
                        TaskCard(it, onClick = { onSelect(it) }, tag = "task_${it.id}", stale = true)
                    }
                }
            }
        }
    }
}

/** Request card of the legacy worker list and the home screen: the shared [RequestCard] look. */
@Composable
fun TaskCard(task: WorkerApplication, onClick: () -> Unit, tag: String = "task_${task.id}", stale: Boolean = false) {
    val context = LocalContext.current
    RequestCard(
        Req(
            number = task.publicNumber, topic = task.gist,
            address = task.address.ifBlank { stringResource(R.string.staff_address_unavailable) } + if (stale) " · не сверено" else "",
            due = StaffLanguage.deadline(task.dueAt),
            status = StaffLanguage.status(context, task.status), tone = workerTone(task),
            urgent = urgencyWord(task.priority), waiting = task.wait?.shown,
        ),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).testTag(tag),
    )
}
