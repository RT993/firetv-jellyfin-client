package io.github.rt993.firetvjellyfin.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import io.github.rt993.firetvjellyfin.R

// Mirrors app/src/main/res/values/colors.xml - kept in sync by hand since Compose color tokens
// and Android color resources aren't the same type.
val TreeHouseBackground = Color(0xFF101418)
val TreeHouseSurface = Color(0xFF202832)
val TreeHouseAccent = Color(0xFF00A4DC)
val TreeHouseTextPrimary = Color(0xFFFFFFFF)
val TreeHouseTextSecondary = Color(0xFFB0B8C0)

// Shared between every server-health visual (Home's Server Status card, the Change Server list's
// per-row status light) so they always read as the same color language, not just coincidentally
// matching hexes defined twice.
val TreeHouseHealthy = Color(0xFF4CAF50)
val TreeHouseUnreachable = Color(0xFFE53935)

/** Gremlins, the TREEHOUSE wordmark's face - see res/values/themes.xml for the View side. */
val TreeHouseFont = FontFamily(Font(R.font.gremlins))

/**
 * Server metadata - titles, episode names, overviews, cast, genres, years, badges - stays in the
 * system font; Gremlins is for the app's own text (menus, buttons, headings, labels).
 */
val MetadataFont = FontFamily.Default

private val TreeHouseTypography = Typography().let { base ->
    fun TextStyle.inFont() = copy(fontFamily = TreeHouseFont)
    Typography(
        displayLarge = base.displayLarge.inFont(),
        displayMedium = base.displayMedium.inFont(),
        displaySmall = base.displaySmall.inFont(),
        headlineLarge = base.headlineLarge.inFont(),
        headlineMedium = base.headlineMedium.inFont(),
        headlineSmall = base.headlineSmall.inFont(),
        titleLarge = base.titleLarge.inFont(),
        titleMedium = base.titleMedium.inFont(),
        titleSmall = base.titleSmall.inFont(),
        bodyLarge = base.bodyLarge.inFont(),
        bodyMedium = base.bodyMedium.inFont(),
        bodySmall = base.bodySmall.inFont(),
        labelLarge = base.labelLarge.inFont(),
        labelMedium = base.labelMedium.inFont(),
        labelSmall = base.labelSmall.inFont(),
    )
}

@Composable
fun TreeHouseTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = TreeHouseAccent,
            onPrimary = TreeHouseTextPrimary,
            background = TreeHouseBackground,
            onBackground = TreeHouseTextPrimary,
            surface = TreeHouseSurface,
            onSurface = TreeHouseTextPrimary,
            surfaceVariant = TreeHouseSurface,
            onSurfaceVariant = TreeHouseTextSecondary,
        ),
        typography = TreeHouseTypography,
        content = content,
    )
}
