package com.sentinel.music.ui.theme

import android.app.Activity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

enum class SentinelThemeId(
    val id: String,
    val displayName: String,
    val badge: String,
    val description: String,
    val isDark: Boolean,
    val swatchBg: Color,
    val swatchPrimary: Color,
    val swatchAccent: Color
) {
    OBSIDIAN_GLASS(
        id = "obsidian-glass",
        displayName = "Obsidian Glass",
        badge = "По умолчанию",
        description = "Глубокий графитовый фон, сетка, стеклянные слои и индиго",
        isDark = true,
        swatchBg = Color(0xFF0C0D11),
        swatchPrimary = Color(0xFF5E6AD2),
        swatchAccent = Color(0xFF38BDF8)
    ),
    CYBERPUNK_DARK(
        id = "cyberpunk-dark",
        displayName = "Cosmic Cyberpunk",
        badge = "Классика",
        description = "Неоновые фиолетовые и циановые акценты на ночном фоне",
        isDark = true,
        swatchBg = Color(0xFF060812),
        swatchPrimary = Color(0xFF8B5CF6),
        swatchAccent = Color(0xFF06B6D4)
    ),
    MINIMAL_BLUEPRINT(
        id = "minimal-blueprint",
        displayName = "Minimal Blueprint",
        badge = "Сетка",
        description = "Инженерная сетка и холодное sky-blue свечение",
        isDark = true,
        swatchBg = Color(0xFF090D16),
        swatchPrimary = Color(0xFF0EA5E9),
        swatchAccent = Color(0xFF38BDF8)
    ),
    LIGHT_CLEAN(
        id = "light-clean",
        displayName = "Light Clean",
        badge = "Светлая",
        description = "Воздушный светлый интерфейс для ярких экранов",
        isDark = false,
        swatchBg = Color(0xFFF1F5F9),
        swatchPrimary = Color(0xFF4F46E5),
        swatchAccent = Color(0xFF0891B2)
    );

    companion object {
        fun fromId(raw: String?): SentinelThemeId {
            return entries.firstOrNull { it.id == raw } ?: OBSIDIAN_GLASS
        }
    }
}

@Immutable
data class SentinelColors(
    val themeId: SentinelThemeId,
    val isDark: Boolean,
    val bgMain: Color,
    val bgChrome: Color,
    val bgCard: Color,
    val bgCardSolid: Color,
    val bgElevated: Color,
    val bgModal: Color,
    val bgWell: Color,
    val bgSubtle: Color,
    val borderColor: Color,
    val borderSubtle: Color,
    val borderHighlight: Color,
    val gridLine: Color,
    val gridSpacingDp: Int,
    val ambientTop: Color,
    val ambientBottom: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val textDim: Color,
    val textOnAccent: Color,
    val primary: Color,
    val primarySoft: Color,
    val primaryTint: Color,
    val accentCyan: Color,
    val accentGreen: Color,
    val accentAmber: Color,
    val accentRose: Color,
    val accentLike: Color,
    val coverBg: Color,
    val expandedTop: Color,
    val expandedMid: Color,
    val expandedBottom: Color
)

fun colorsForTheme(themeId: SentinelThemeId): SentinelColors = when (themeId) {
    SentinelThemeId.OBSIDIAN_GLASS -> SentinelColors(
        themeId = themeId,
        isDark = true,
        bgMain = Color(0xFF0C0D11),
        bgChrome = Color(0xE60D0E13),
        bgCard = Color(0xB815161C),
        bgCardSolid = Color(0xFF15161C),
        bgElevated = Color(0xE01C1E27),
        bgModal = Color(0xF5101117),
        bgWell = Color(0xAD08090D),
        bgSubtle = Color(0x0DFFFFFF),
        borderColor = Color(0x17FFFFFF),
        borderSubtle = Color(0x0FFFFFFF),
        borderHighlight = Color(0x6B8A92E6),
        gridLine = Color(0x07FFFFFF),
        gridSpacingDp = 24,
        ambientTop = Color(0x245E6AD2),
        ambientBottom = Color(0x1438B266),
        textPrimary = Color(0xFFFFFFFF),
        textSecondary = Color(0xFFCBD5E1),
        textMuted = Color(0xFF9FA3B2),
        textDim = Color(0xFF6B7080),
        textOnAccent = Color(0xFFFFFFFF),
        primary = Color(0xFF5E6AD2),
        primarySoft = Color(0xFF8A92E6),
        primaryTint = Color(0x295E6AD2),
        accentCyan = Color(0xFF38BDF8),
        accentGreen = Color(0xFF38B266),
        accentAmber = Color(0xFFD99A2B),
        accentRose = Color(0xFFE0453F),
        accentLike = Color(0xFFF43F5E),
        coverBg = Color(0xFF1A1C24),
        expandedTop = Color(0xFF191D34),
        expandedMid = Color(0xFF101117),
        expandedBottom = Color(0xFF0C0D11)
    )

    SentinelThemeId.CYBERPUNK_DARK -> SentinelColors(
        themeId = themeId,
        isDark = true,
        bgMain = Color(0xFF060812),
        bgChrome = Color(0xE60A0D1A),
        bgCard = Color(0xAD0F1426),
        bgCardSolid = Color(0xFF0F1426),
        bgElevated = Color(0xE0141A30),
        bgModal = Color(0xEB0F1426),
        bgWell = Color(0xAD0A0E1C),
        bgSubtle = Color(0x0FFFFFFF),
        borderColor = Color(0x14FFFFFF),
        borderSubtle = Color(0x0DFFFFFF),
        borderHighlight = Color(0x738B5CF6),
        gridLine = Color.Transparent,
        gridSpacingDp = 0,
        ambientTop = Color(0x248B5CF6),
        ambientBottom = Color(0x1A06B6D4),
        textPrimary = Color(0xFFF8FAFC),
        textSecondary = Color(0xFFCBD5E1),
        textMuted = Color(0xFF94A3B8),
        textDim = Color(0xFF64748B),
        textOnAccent = Color(0xFFFFFFFF),
        primary = Color(0xFF8B5CF6),
        primarySoft = Color(0xFFA78BFA),
        primaryTint = Color(0x298B5CF6),
        accentCyan = Color(0xFF06B6D4),
        accentGreen = Color(0xFF10B981),
        accentAmber = Color(0xFFF59E0B),
        accentRose = Color(0xFFF43F5E),
        accentLike = Color(0xFFF43F5E),
        coverBg = Color(0xFF14182B),
        expandedTop = Color(0xFF23133D),
        expandedMid = Color(0xFF0D1120),
        expandedBottom = Color(0xFF060812)
    )

    SentinelThemeId.MINIMAL_BLUEPRINT -> SentinelColors(
        themeId = themeId,
        isDark = true,
        bgMain = Color(0xFF090D16),
        bgChrome = Color(0xE60B1120),
        bgCard = Color(0xDB0F172A),
        bgCardSolid = Color(0xFF0F172A),
        bgElevated = Color(0xF5141E36),
        bgModal = Color(0xF70B1120),
        bgWell = Color(0xD90B1120),
        bgSubtle = Color(0x1438BDF8),
        borderColor = Color(0x3838BDF8),
        borderSubtle = Color(0x1F38BDF8),
        borderHighlight = Color(0x9938BDF8),
        gridLine = Color(0x0D38BDF8),
        gridSpacingDp = 28,
        ambientTop = Color(0x1F0EA5E9),
        ambientBottom = Color(0x1038BDF8),
        textPrimary = Color(0xFFF8FAFC),
        textSecondary = Color(0xFFCBD5E1),
        textMuted = Color(0xFF94A3B8),
        textDim = Color(0xFF64748B),
        textOnAccent = Color(0xFFFFFFFF),
        primary = Color(0xFF0EA5E9),
        primarySoft = Color(0xFF38BDF8),
        primaryTint = Color(0x260EA5E9),
        accentCyan = Color(0xFF38BDF8),
        accentGreen = Color(0xFF10B981),
        accentAmber = Color(0xFFF59E0B),
        accentRose = Color(0xFFF43F5E),
        accentLike = Color(0xFFF43F5E),
        coverBg = Color(0xFF111C33),
        expandedTop = Color(0xFF0B233D),
        expandedMid = Color(0xFF0C1220),
        expandedBottom = Color(0xFF090D16)
    )

    SentinelThemeId.LIGHT_CLEAN -> SentinelColors(
        themeId = themeId,
        isDark = false,
        bgMain = Color(0xFFF1F5F9),
        bgChrome = Color(0xEBFFFFFF),
        bgCard = Color(0xF5FFFFFF),
        bgCardSolid = Color(0xFFFFFFFF),
        bgElevated = Color(0xFFF8FAFC),
        bgModal = Color(0xFAFFFFFF),
        bgWell = Color(0xFFF8FAFC),
        bgSubtle = Color(0x0C0F172A),
        borderColor = Color(0x1A0F172A),
        borderSubtle = Color(0x110F172A),
        borderHighlight = Color(0x6B4F46E5),
        gridLine = Color(0x080F172A),
        gridSpacingDp = 24,
        ambientTop = Color(0x174F46E5),
        ambientBottom = Color(0x120891B2),
        textPrimary = Color(0xFF0F172A),
        textSecondary = Color(0xFF334155),
        textMuted = Color(0xFF64748B),
        textDim = Color(0xFF94A3B8),
        textOnAccent = Color(0xFFFFFFFF),
        primary = Color(0xFF4F46E5),
        primarySoft = Color(0xFF4338CA),
        primaryTint = Color(0x1A4F46E5),
        accentCyan = Color(0xFF0891B2),
        accentGreen = Color(0xFF059669),
        accentAmber = Color(0xFFD97706),
        accentRose = Color(0xFFE11D48),
        accentLike = Color(0xFFE11D48),
        coverBg = Color(0xFFE2E8F0),
        expandedTop = Color(0xFFE0E7FF),
        expandedMid = Color(0xFFF1F5F9),
        expandedBottom = Color(0xFFE2E8F0)
    )
}

private fun toMaterialColorScheme(c: SentinelColors): ColorScheme = if (c.isDark) {
    darkColorScheme(
        primary = c.primary,
        onPrimary = c.textOnAccent,
        secondary = c.accentCyan,
        onSecondary = c.textOnAccent,
        tertiary = c.accentGreen,
        background = c.bgMain,
        onBackground = c.textPrimary,
        surface = c.bgCardSolid,
        onSurface = c.textPrimary,
        surfaceVariant = c.bgElevated,
        onSurfaceVariant = c.textMuted,
        outline = c.borderColor,
        error = c.accentRose
    )
} else {
    lightColorScheme(
        primary = c.primary,
        onPrimary = c.textOnAccent,
        secondary = c.accentCyan,
        onSecondary = c.textOnAccent,
        tertiary = c.accentGreen,
        background = c.bgMain,
        onBackground = c.textPrimary,
        surface = c.bgCardSolid,
        onSurface = c.textPrimary,
        surfaceVariant = c.bgElevated,
        onSurfaceVariant = c.textMuted,
        outline = c.borderColor,
        error = c.accentRose
    )
}

val LocalSentinelColors = staticCompositionLocalOf { colorsForTheme(SentinelThemeId.OBSIDIAN_GLASS) }

object SentinelTheme {
    val colors: SentinelColors
        @Composable
        @ReadOnlyComposable
        get() = LocalSentinelColors.current
}

@Composable
fun SentinelAppTheme(
    themeId: SentinelThemeId = SentinelThemeId.OBSIDIAN_GLASS,
    content: @Composable () -> Unit
) {
    val sentinelColors = colorsForTheme(themeId)
    val materialScheme = toMaterialColorScheme(sentinelColors)

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !sentinelColors.isDark
                controller.isAppearanceLightNavigationBars = !sentinelColors.isDark
            }
        }
    }

    CompositionLocalProvider(LocalSentinelColors provides sentinelColors) {
        MaterialTheme(
            colorScheme = materialScheme,
            content = content
        )
    }
}

/**
 * Единый фоновый слой Obsidian Glass / Blueprint / Cyberpunk / Light Clean с амбиентными
 * свечениями и деликатной архитектурной сеткой.
 */
@Composable
fun SentinelAmbientBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val c = SentinelTheme.colors
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(c.bgMain)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(c.ambientTop, Color.Transparent),
                    center = Offset(size.width * 0.16f, size.height * 0.10f),
                    radius = maxOf(size.width, size.height) * 0.65f
                )
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(c.ambientBottom, Color.Transparent),
                    center = Offset(size.width * 0.88f, size.height * 0.82f),
                    radius = maxOf(size.width, size.height) * 0.55f
                )
            )
            if (c.gridSpacingDp > 0 && c.gridLine.alpha > 0f) {
                val stepPx = c.gridSpacingDp.dp.toPx()
                if (stepPx >= 8f) {
                    var x = stepPx
                    while (x < size.width) {
                        drawLine(
                            color = c.gridLine,
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = 1f
                        )
                        x += stepPx
                    }
                    var y = stepPx
                    while (y < size.height) {
                        drawLine(
                            color = c.gridLine,
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 1f
                        )
                        y += stepPx
                    }
                }
            }
        }
        content()
    }
}
