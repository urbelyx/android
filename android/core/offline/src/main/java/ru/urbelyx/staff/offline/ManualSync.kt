package ru.urbelyx.staff.offline

import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
import kotlin.random.Random

/**
 * Политика для «Отправить» в окне очереди. Очередь после неудачных попыток ждёт паузу (до 5 часов), а обычный запуск
 * с KEEP не трогает ждущую задачу — нажатие ничего не делало, пока пауза не кончится. Ручная отправка заменяет ждущую
 * задачу новой без паузы; идущую отправку не прерывает.
 */
internal fun manualSyncPolicy(states: List<WorkInfo.State>): ExistingWorkPolicy =
    if (states.any { it == WorkInfo.State.RUNNING }) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE

/**
 * Пауза перед первым повтором отправки: 30–60 с, у каждого телефона своя. Дальше Android сам её удваивает, и разница растёт.
 * С одинаковой паузой телефоны, потерявшие ядро вместе, вместе бы на него и наваливались.
 */
internal fun firstRetryPauseMs(chance: Double = Random.nextDouble()): Long = 30_000L + (30_000L * chance).toLong()
