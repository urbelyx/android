package ru.urbelyx.staff.demo

import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions

/**
 * Сверка снимков экранов с запасом на сглаживание шрифтов: Mac и Linux (CI) рисуют края букв
 * с разницей в 1–2 оттенка, и без запаса эталон с одной машины всегда падал на другой.
 * Настоящие изменения экрана (другой текст, цвет, сдвиг) по-прежнему ловятся.
 */
internal val screenshotOptions = RoborazziOptions(
    compareOptions = RoborazziOptions.CompareOptions(imageComparator = SimpleImageComparator(maxDistance = 0.02f)),
)
