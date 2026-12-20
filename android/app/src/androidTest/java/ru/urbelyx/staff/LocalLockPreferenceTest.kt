package ru.urbelyx.staff

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import ru.urbelyx.staff.network.SessionVault

@RunWith(AndroidJUnit4::class)
class LocalLockPreferenceTest {
    @Test
    fun localDeviceLockSurvivesLogoutWithoutKeepingTheSession() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val vault = SessionVault(context)
        val previous = vault.isLocalLockEnabled()
        try {
            vault.setLocalLockEnabled(true)
            vault.writeSession("pilot-token", "https://qa.example", "pilot-profile")
            assertTrue(vault.read() == "pilot-token")

            vault.clear()

            assertTrue(vault.isLocalLockEnabled())
            assertTrue(vault.read() == null)
            assertTrue(vault.readProfileKey() == null)
        } finally {
            vault.clear()
            vault.setLocalLockEnabled(previous)
        }
        assertFalse(vault.read() != null)
    }
}
