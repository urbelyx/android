package ru.urbelyx.staff.work

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.urbelyx.staff.design.StaffLanguage

/**
 * После 5 неверных паролей Core закрывает вход на 30 минут (429). Раньше приложение писало «Проверьте заполнение полей»,
 * и человек продолжал пробовать, продлевая блокировку.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LoginLockedMessageTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun tooManyAttemptsIsNotReportedAsInvalidInput() =
        assertEquals("Слишком много попыток подряд. Подождите и попробуйте позже.", StaffLanguage.error(context, 429))

    @Test fun otherClientErrorsStayInvalidInput() =
        assertEquals("Проверьте заполнение полей и попробуйте ещё раз.", StaffLanguage.error(context, 400))
}
