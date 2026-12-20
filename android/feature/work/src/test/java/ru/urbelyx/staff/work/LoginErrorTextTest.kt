package ru.urbelyx.staff.work

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.urbelyx.staff.design.R

/**
 * Поля «адрес организации» на экране входа нет с тех пор, как адрес сервера встроен в приложение. Неудачный вход у
 * сотрудника без доступа к приложению выглядит так же, как неверный пароль (Core их нарочно не различает), поэтому
 * текст должен подсказывать и про доступ.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LoginErrorTextTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun credentialsErrorMentionsAccessNotMissingAddressField() {
        val text = context.getString(R.string.staff_error_credentials)
        assertFalse(text, text.contains("адрес"))
        assertTrue(text, text.contains("доступ"))
    }

    @Test fun savedSessionErrorDoesNotPointToMissingAddressField() {
        val text = context.getString(R.string.staff_session_saved)
        assertFalse(text, text.contains("адрес"))
    }
}
