package com.sentinel.music.presentation.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sentinel.music.ui.theme.SentinelTheme

@Composable
fun AppBottomNavigation(
    selectedTab: MainTab,
    onTabSelected: (MainTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = SentinelTheme.colors
    val navColors = NavigationBarItemDefaults.colors(
        selectedIconColor = c.primarySoft,
        selectedTextColor = c.primarySoft,
        unselectedIconColor = c.textMuted,
        unselectedTextColor = c.textMuted,
        indicatorColor = c.primaryTint
    )
    val navItems = listOf(
        Triple(MainTab.HOME, Icons.Filled.Home, "Главная"),
        Triple(MainTab.STREAM, Icons.Filled.ElectricBolt, "Поток"),
        Triple(MainTab.TRACKS, Icons.Filled.LibraryMusic, "Треки"),
        Triple(MainTab.PLAYLISTS, Icons.AutoMirrored.Filled.QueueMusic, "Плейлисты"),
        Triple(MainTab.SETTINGS, Icons.Filled.Settings, "Настройки")
    )

    Column(modifier = modifier) {
        HorizontalDivider(color = c.borderSubtle, thickness = 1.dp)
        NavigationBar(
            containerColor = c.bgChrome,
            contentColor = c.textPrimary
        ) {
            navItems.forEach { (tab, icon, label) ->
                NavigationBarItem(
                    selected = selectedTab == tab,
                    onClick = { onTabSelected(tab) },
                    icon = { Icon(icon, contentDescription = null) },
                    label = { Text(label, fontSize = 10.sp, maxLines = 1, softWrap = false) },
                    colors = navColors
                )
            }
        }
    }
}
