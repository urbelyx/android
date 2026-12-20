package ru.urbelyx.staff

import android.Manifest
import android.os.Build
import androidx.test.runner.AndroidJUnitRunner

/**
 * After the first sign-in the app asks for the notification permission (Android 13+). The system dialog
 * covers the app and the instrumented tests then lose its window. Tests do not check that dialog, so the
 * permission is granted up front for every run. The request itself stays in the app unchanged.
 */
class StaffTestRunner : AndroidJUnitRunner() {
    override fun onStart() {
        if (Build.VERSION.SDK_INT >= 33) {
            uiAutomation.grantRuntimePermission(targetContext.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        super.onStart()
    }
}
