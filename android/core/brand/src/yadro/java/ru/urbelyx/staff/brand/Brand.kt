package ru.urbelyx.staff.brand

/** Набор «Ядро» для ИРКЦ. */
object Brand {
    /** Название само по себе: заголовок уведомления, строка версии. */
    const val NAME = "Ядро"

    /** Название внутри предложения: в кавычках и без склонения. */
    const val IN_TEXT = "«Ядро»"

    /** Название уже внутри логотипа, рядом текстом его не пишем. Рисунок цветной: без tint. */
    fun logo(dark: Boolean): Int? = if (dark) R.drawable.brand_logo_dark else R.drawable.brand_logo_light
}
