package ru.urbelyx.staff.offline

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlin.random.Random

/**
 * Политика для «Отправить» в окне очереди. Очередь после неудачных попыток ждёт паузу (до 5 часов), а обычный запуск
 * с KEEP не трогает ждущую задачу — нажатие ничего не делало, пока пауза не кончится. Ручная отправка заменяет ждущую
 * задачу новой без паузы; идущую отправку не прерывает, а встаёт за ней.
 */
internal fun manualSyncPolicy(states: List<WorkInfo.State>): ExistingWorkPolicy =
    if (WorkInfo.State.RUNNING in states) behindRunning(states) else ExistingWorkPolicy.REPLACE

/** Обычный запуск после действия: ждущую паузу задачу не трогает, за идущей отправкой ставит ещё одну. */
internal fun actionSyncPolicy(states: List<WorkInfo.State>): ExistingWorkPolicy =
    if (WorkInfo.State.RUNNING in states) behindRunning(states) else ExistingWorkPolicy.KEEP

/**
 * Идущая отправка могла уже прочитать очередь и нового действия не увидит, поэтому за ней нужна ещё одна.
 * Если следующая уже стоит (BLOCKED), она заберёт всё сама.
 */
private fun behindRunning(states: List<WorkInfo.State>): ExistingWorkPolicy =
    if (WorkInfo.State.BLOCKED in states) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.APPEND_OR_REPLACE

/** Поставить отправку; [policy] решает по тому, что сейчас стоит под этим именем. Главный поток не ждёт. */
internal fun enqueueSync(context: Context, name: String, request: OneTimeWorkRequest, policy: (List<WorkInfo.State>) -> ExistingWorkPolicy) {
    val manager = WorkManager.getInstance(context.applicationContext)
    val current = manager.getWorkInfosForUniqueWork(name)
    current.addListener({
        val states = runCatching { current.get().map { it.state } }.getOrDefault(emptyList())
        manager.enqueueUniqueWork(name, policy(states), request)
    }, Runnable::run)
}

/**
 * Пауза перед первым повтором отправки: 30–60 с, у каждого телефона своя. Дальше Android сам её удваивает, и разница растёт.
 * С одинаковой паузой телефоны, потерявшие ядро вместе, вместе бы на него и наваливались.
 */
internal fun firstRetryPauseMs(chance: Double = Random.nextDouble()): Long = 30_000L + (30_000L * chance).toLong()
