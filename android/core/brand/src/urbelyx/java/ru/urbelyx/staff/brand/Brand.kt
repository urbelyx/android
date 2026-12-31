package ru.urbelyx.staff.brand

/** Набор по умолчанию. Состав у всех наборов одинаковый (BrandKitsTest). */
object Brand {
    /** Название само по себе: заголовок уведомления, строка версии. */
    const val NAME = "Urbelyx Про"

    /** Название внутри предложения. */
    const val IN_TEXT = "Urbelyx Про"

    /** Готового логотипа нет: шапка складывается из знака и надписи (BrandHeader). */
    fun logo(dark: Boolean): Int? = null
}
