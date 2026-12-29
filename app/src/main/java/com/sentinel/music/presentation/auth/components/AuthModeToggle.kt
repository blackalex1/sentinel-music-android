package com.sentinel.music.presentation.auth.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sentinel.music.ui.theme.SentinelTheme

@Composable
fun AuthModeToggle(
    isRegisterMode: Boolean,
    onModeChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = SentinelTheme.colors
    TabRow(
        selectedTabIndex = if (isRegisterMode) 1 else 0,
        containerColor = c.bgWell,
        contentColor = c.textPrimary,
        divider = {},
        indicator = { tabPositions ->
            TabRowDefaults.SecondaryIndicator(
                Modifier.tabIndicatorOffset(tabPositions[if (isRegisterMode) 1 else 0]),
                color = c.primary
            )
        },
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, c.borderColor, RoundedCornerShape(12.dp))
    ) {
        Tab(
            selected = !isRegisterMode,
            onClick = { onModeChange(false) },
            selectedContentColor = c.primarySoft,
            unselectedContentColor = c.textMuted,
            text = {
                Text(
                    text = "Вход",
                    fontWeight = if (!isRegisterMode) FontWeight.Bold else FontWeight.Normal,
                    fontSize = 14.sp
                )
            }
        )
        Tab(
            selected = isRegisterMode,
            onClick = { onModeChange(true) },
            selectedContentColor = c.primarySoft,
            unselectedContentColor = c.textMuted,
            text = {
                Text(
                    text = "Регистрация",
                    fontWeight = if (isRegisterMode) FontWeight.Bold else FontWeight.Normal,
                    fontSize = 14.sp
                )
            }
        )
    }
}
