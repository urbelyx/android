package ru.urbelyx.staff.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StaffAppUpdateTest {
    @Test fun optionalDismissalIsVersionScopedAndMandatoryUpdateAlwaysShows() {
        assertFalse(shouldShowStaffAppUpdate("1.2.0", mandatory = false, dismissedVersion = "1.2.0"))
        assertTrue(shouldShowStaffAppUpdate("1.3.0", mandatory = false, dismissedVersion = "1.2.0"))
        assertTrue(shouldShowStaffAppUpdate("1.2.0", mandatory = true, dismissedVersion = "1.2.0"))
        assertTrue(shouldShowStaffAppUpdate("1.2.0", mandatory = false, dismissedVersion = null))
    }
}
