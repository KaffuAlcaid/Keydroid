// SPDX-License-Identifier: MIT
package moe.keydroid.app

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class KeyColors(
    val bgCanvas: Color,
    val bgSurface: Color,
    val bgElevated: Color,
    val borderSubtle: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accentPrimary: Color,
    val statusSuccess: Color,
    val statusWarning: Color,
    val statusError: Color,
    val isDark: Boolean,
)

@Immutable
data class KeyTypography(
    val pageTitle: TextStyle,
    val cardTitle: TextStyle,
    val body: TextStyle,
    val metaMono: TextStyle,
    val badge: TextStyle,
)

val KeyDarkPalette = KeyColors(
    bgCanvas = Color(0xFF0B0C0E),
    bgSurface = Color(0xFF141619),
    bgElevated = Color(0xFF1C1F24),
    borderSubtle = Color(0xFF262A31),
    textPrimary = Color(0xFFF3F4F6),
    textSecondary = Color(0xFF9CA3AF),
    textMuted = Color(0xFF6B7280),
    accentPrimary = Color(0xFF3B82F6),
    statusSuccess = Color(0xFF10B981),
    statusWarning = Color(0xFFF59E0B),
    statusError = Color(0xFFEF4444),
    isDark = true,
)

val KeyLightPalette = KeyColors(
    bgCanvas = Color(0xFFF8F9FA),
    bgSurface = Color(0xFFFFFFFF),
    bgElevated = Color(0xFFF1F3F5),
    borderSubtle = Color(0xFFE2E5E9),
    textPrimary = Color(0xFF111827),
    textSecondary = Color(0xFF4B5563),
    textMuted = Color(0xFF9CA3AF),
    accentPrimary = Color(0xFF2563EB),
    statusSuccess = Color(0xFF059669),
    statusWarning = Color(0xFFD97706),
    statusError = Color(0xFFDC2626),
    isDark = false,
)

val KeyTypographyTokens = KeyTypography(
    pageTitle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 28.sp,
        fontFeatureSettings = "tnum",
    ),
    cardTitle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontFeatureSettings = "tnum",
    ),
    body = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontFeatureSettings = "tnum",
    ),
    metaMono = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum",
    ),
    badge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontFeatureSettings = "tnum",
    ),
)

val LocalKeyColors = staticCompositionLocalOf { KeyDarkPalette }
val LocalKeyTypography = staticCompositionLocalOf { KeyTypographyTokens }

object KeyTheme {
    val colors: KeyColors
        @Composable get() = LocalKeyColors.current

    val typography: KeyTypography
        @Composable get() = LocalKeyTypography.current
}

@Composable
fun KeyDroidTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) KeyDarkPalette else KeyLightPalette
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = palette.accentPrimary,
            onPrimary = Color.White,
            background = palette.bgCanvas,
            onBackground = palette.textPrimary,
            surface = palette.bgSurface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.bgElevated,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.borderSubtle,
            error = palette.statusError,
            onError = Color.White,
        )
    } else {
        lightColorScheme(
            primary = palette.accentPrimary,
            onPrimary = Color.White,
            background = palette.bgCanvas,
            onBackground = palette.textPrimary,
            surface = palette.bgSurface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.bgElevated,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.borderSubtle,
            error = palette.statusError,
            onError = Color.White,
        )
    }
    val materialTypography = Typography(
        titleLarge = KeyTypographyTokens.pageTitle,
        titleMedium = KeyTypographyTokens.cardTitle,
        bodyMedium = KeyTypographyTokens.body,
        bodySmall = KeyTypographyTokens.metaMono,
        labelSmall = KeyTypographyTokens.badge,
    )
    val shapes = Shapes(
        small = RoundedCornerShape(6.dp),
        medium = RoundedCornerShape(8.dp),
        large = RoundedCornerShape(12.dp),
    )

    CompositionLocalProvider(
        LocalKeyColors provides palette,
        LocalKeyTypography provides KeyTypographyTokens,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = materialTypography,
            shapes = shapes,
            content = content,
        )
    }
}

@Composable
fun KeyIcon(
    @DrawableRes resId: Int,
    contentDescription: String?,
    tint: Color = KeyTheme.colors.textPrimary,
    size: Dp = 20.dp,
) {
    Icon(
        painter = painterResource(id = resId),
        contentDescription = contentDescription,
        tint = tint,
        modifier = Modifier.size(size),
    )
}

@Composable
fun KeySurfaceCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    cornerRadius: Dp = 8.dp,
    containerColor: Color = KeyTheme.colors.bgSurface,
    borderColor: Color = KeyTheme.colors.borderSubtle,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cardModifier = if (onClick != null) {
        modifier.clickable(onClick = onClick)
    } else {
        modifier
    }
    Surface(
        modifier = cardModifier,
        shape = RoundedCornerShape(cornerRadius),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Column(content = content)
    }
}

@Composable
fun KeyBadge(
    text: String,
    containerColor: Color = KeyTheme.colors.bgElevated,
    contentColor: Color = KeyTheme.colors.textSecondary,
    borderColor: Color? = null,
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = containerColor,
        border = borderColor?.let { BorderStroke(1.dp, it) },
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Text(
            text = text,
            style = KeyTheme.typography.badge,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
fun KeyStatusBanner(
    semanticColor: Color,
    @DrawableRes iconRes: Int,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    detailText: String? = null,
    detailExpanded: Boolean = false,
    onToggleDetail: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = KeyTheme.colors
    val type = KeyTheme.typography
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = semanticColor.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, semanticColor.copy(alpha = 0.35f)),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(modifier = Modifier.padding(top = 1.dp)) {
                    KeyIcon(
                        resId = iconRes,
                        contentDescription = null,
                        tint = semanticColor,
                        size = 18.dp,
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = title,
                        style = type.cardTitle,
                        color = semanticColor,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = type.body,
                            color = semanticColor,
                        )
                    }
                }
                if (trailing != null) {
                    Row(content = trailing)
                }
            }
            if (!detailText.isNullOrBlank() && onToggleDetail != null) {
                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clickable(onClick = onToggleDetail)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(
                            if (detailExpanded) R.string.action_hide_details else R.string.action_view_details
                        ),
                        style = type.badge,
                        color = semanticColor,
                    )
                    KeyIcon(
                        resId = if (detailExpanded) R.drawable.ic_lucide_chevron_up else R.drawable.ic_lucide_chevron_down,
                        contentDescription = null,
                        tint = semanticColor,
                        size = 16.dp,
                    )
                }
                if (detailExpanded) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = colors.bgSurface,
                        border = BorderStroke(1.dp, colors.borderSubtle),
                        shadowElevation = 0.dp,
                        tonalElevation = 0.dp,
                    ) {
                        Text(
                            text = detailText,
                            style = type.metaMono,
                            color = colors.textPrimary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun KeySectionHeader(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title,
        style = KeyTheme.typography.cardTitle,
        color = KeyTheme.colors.textPrimary,
        modifier = modifier,
    )
}

@Composable
fun KeyHorizontalHairline(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp),
        color = KeyTheme.colors.borderSubtle,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {}
}
