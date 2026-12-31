package ru.urbelyx.staff.work

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.urbelyx.staff.network.AccountCard
import ru.urbelyx.staff.network.AccountDebt
import ru.urbelyx.staff.network.AccountReceipt
import ru.urbelyx.staff.network.AccountRow

/** Деньги жителя: скрытая сумма не должна читаться как «долга нет» или «0 ₽». */
class ResidentMoneyTest {
    @Test
    fun hiddenAmountKeepsMonths() {
        assertEquals("Есть, не оплачено месяцев: 4", residentDebt(AccountDebt(null, 4, null)))
        assertNull(residentDebt(AccountDebt(null, 0, "2029-12-10")))
    }

    @Test
    fun visibleAmountStays() {
        assertTrue(residentDebt(AccountDebt(5400.0, 4, null))!!.endsWith("₽, не оплачено месяцев: 4"))
        assertNull(residentDebt(AccountDebt(-10.0, 0, null)))
        assertNull(residentDebt(null))
    }

    @Test
    fun receiptShowsOnlyWhatCame() {
        assertNull(receiptLine(AccountReceipt("2029-12", null, null)))
        assertTrue(receiptLine(AccountReceipt("2029-12", null, 100.0))!!.startsWith("Начислено"))
        assertTrue(receiptLine(AccountReceipt("2029-12", 200.0, 100.0))!!.startsWith("К оплате"))
    }

    @Test
    fun hiddenDebtIsNeverCalledAbsent() {
        assertEquals("Просроченных месяцев нет", noDebtText(card(hidden = true)))
        assertEquals("Нет", noDebtText(card(hidden = false)))
    }

    private fun card(hidden: Boolean) = AccountCard(
        AccountRow("a", "100200", null, "Учебная, 1, кв 5", true), null, null, null, null, false, emptyList(), null, null, emptyList(), emptyList(), emptyList(), null, null, hidden,
    )
}
