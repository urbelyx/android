package ru.urbelyx.staff.work

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Сумма долга в заявке электромонтёру: ядро отдаёт её не всем. */
class DebtTextTest {
    @Test
    fun hiddenAmountIsNotZero() {
        assertEquals("есть, месяцев: 4", debtText(null, 4))
    }

    @Test
    fun visibleAmountStays() {
        assertTrue(debtText(5400.0, 4)!!.endsWith("₽, месяцев: 4"))
    }

    @Test
    fun noDebtNoLine() {
        assertNull(debtText(null, 0))
        assertNull(debtText(null, null))
        assertNull(debtText(0.0, 0))
    }
}
