package ru.urbelyx.staff.design

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp

enum class StaffArea(val labelRes: Int, val icon: ImageVector) {
    HOME(R.string.staff_nav_home, Icons.Default.Home),
    WORK(R.string.staff_nav_work, Icons.AutoMirrored.Filled.Assignment),
    OBJECTS(R.string.staff_nav_houses, Icons.Default.Apartment),
    MESSAGES(R.string.staff_nav_messages, Icons.Default.Sms),
    MORE(R.string.staff_nav_more, Icons.Default.MoreHoriz),
}

@Composable
fun StaffBottomNavigation(
    selected: StaffArea,
    onSelect: (StaffArea) -> Unit,
    modifier: Modifier = Modifier,
    visibleAreas: List<StaffArea> = StaffArea.entries,
) {
    NavigationBar(modifier = modifier, containerColor = androidx.compose.ui.graphics.Color.White) {
        visibleAreas.forEach { area ->
            NavigationBarItem(
                selected = selected == area,
                onClick = { onSelect(area) },
                icon = { Icon(area.icon, contentDescription = null) },
                label = { Text(stringResource(area.labelRes), maxLines = 1, fontSize = 10.sp) },
                modifier = Modifier.testTag("nav_${area.name.lowercase()}"),
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = StaffColors.Teal,
                    selectedTextColor = StaffColors.Teal,
                    indicatorColor = StaffColors.Teal.copy(alpha = 0.12f),
                    unselectedIconColor = StaffColors.Muted,
                    unselectedTextColor = StaffColors.Muted,
                ),
            )
        }
    }
}
