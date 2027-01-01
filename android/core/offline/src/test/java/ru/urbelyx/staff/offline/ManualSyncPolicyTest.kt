package ru.urbelyx.staff.offline

import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
import org.junit.Assert.assertEquals
import org.junit.Test

/** «Отправить» после подвала: ждущая паузу задача заменяется, идущая отправка не прерывается. */
class ManualSyncPolicyTest {
    @Test fun waitingAfterFailuresIsReplaced() = assertEquals(ExistingWorkPolicy.REPLACE, manualSyncPolicy(listOf(WorkInfo.State.ENQUEUED)))
    @Test fun nothingQueuedStartsNow() = assertEquals(ExistingWorkPolicy.REPLACE, manualSyncPolicy(emptyList()))
    @Test fun finishedWorkIsReplaced() = assertEquals(ExistingWorkPolicy.REPLACE, manualSyncPolicy(listOf(WorkInfo.State.SUCCEEDED, WorkInfo.State.FAILED)))
    @Test fun newSendingStandsBehindTheRunningOne() =
        assertEquals(List(2) { ExistingWorkPolicy.APPEND_OR_REPLACE }, listOf(::manualSyncPolicy, ::actionSyncPolicy).map { it(listOf(WorkInfo.State.RUNNING)) })
    @Test fun onlyOneSendingWaitsBehindTheRunningOne() =
        assertEquals(List(2) { ExistingWorkPolicy.KEEP }, listOf(::manualSyncPolicy, ::actionSyncPolicy).map { it(listOf(WorkInfo.State.RUNNING, WorkInfo.State.BLOCKED)) })
    @Test fun actionDoesNotBreakThePause() = assertEquals(ExistingWorkPolicy.KEEP, actionSyncPolicy(listOf(WorkInfo.State.ENQUEUED)))

    /** Повторы разных телефонов расходятся, но не раньше 30 секунд и не позже минуты. */
    @Test fun firstRetryIsDifferentOnEachPhone() = assertEquals(listOf(30_000L, 45_000L, 60_000L), listOf(0.0, 0.5, 1.0).map(::firstRetryPauseMs))
}
