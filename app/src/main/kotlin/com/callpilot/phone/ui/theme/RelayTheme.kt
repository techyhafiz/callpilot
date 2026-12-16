package com.callpilot.phone.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.callpilot.phone.R

val PhonexaBodyFont = FontFamily(
    Font(R.font.exo2_regular, FontWeight.Normal),
    Font(R.font.exo2_medium, FontWeight.Medium),
    Font(R.font.exo2_semibold, FontWeight.SemiBold),
    Font(R.font.exo2_bold, FontWeight.Bold),
)

val PhonexaTitleFont = PhonexaBodyFont

val PhonexaNumberFont = FontFamily(
    Font(R.font.azeret_mono_regular, FontWeight.Normal),
    Font(R.font.azeret_mono_medium, FontWeight.Medium),
    Font(R.font.azeret_mono_semibold, FontWeight.SemiBold),
    Font(R.font.azeret_mono_bold, FontWeight.Bold),
)

@Immutable
data class RelayExtendedColors(
    val success: Color = Color(0xFF166534),
    val onSuccess: Color = Color(0xFFFFFFFF),
    val successContainer: Color = Color(0xFFDCFCE7),
    val onSuccessContainer: Color = Color(0xFF14532D),
    val surfaceDim: Color = Color(0xFFD8DADA),
    val surfaceBright: Color = Color(0xFFFFFFFF),
    val surfaceContainerLowest: Color = Color(0xFFFFFFFF),
    val surfaceContainerLow: Color = Color(0xFFEDF4F4),
    val surfaceContainer: Color = Color(0xFFE5F0EF),
    val surfaceContainerHigh: Color = Color(0xFFDAECEB),
    val surfaceContainerHighest: Color = Color(0xFFD4E7E6),
)

val LocalRelayColors = staticCompositionLocalOf { RelayExtendedColors() }

private val RelayLightColorScheme = lightColorScheme(
    primary = Color(0xFF00494C),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF006862),
    onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Color(0xFF396564),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDDF3F0),
    onSecondaryContainer = Color(0xFF005B58),
    tertiary = Color(0xFF5C310E),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFEDE4),
    onTertiaryContainer = Color(0xFF4E2504),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF93000A),
    background = Color(0xFFF3F6F7),
    onBackground = Color(0xFF132629),
    surface = Color(0xFFF3F6F7),
    onSurface = Color(0xFF132629),
    surfaceVariant = Color(0xFFE9F1F1),
    onSurfaceVariant = Color(0xFF54696C),
    outline = Color(0xFF6F797A),
    outlineVariant = Color(0xFFDAE5E5),
    inverseSurface = Color(0xFF2E3131),
    inverseOnSurface = Color(0xFFEFF1F1),
    inversePrimary = Color(0xFF90D1D9),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFEDF4F4),
    surfaceContainer = Color(0xFFE5F0EF),
    surfaceContainerHigh = Color(0xFFDAECEB),
    surfaceContainerHighest = Color(0xFFD4E7E6),
)

private val RelayLineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)

@Suppress("DEPRECATION")
private fun relayTextStyle(
    fontFamily: FontFamily,
    fontWeight: FontWeight,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    letterSpacing: TextUnit = 0.sp,
    fontFeatureSettings: String? = null,
): TextStyle = TextStyle(
    fontFamily = fontFamily,
    fontWeight = fontWeight,
    fontSize = fontSize,
    lineHeight = lineHeight,
    letterSpacing = letterSpacing,
    fontFeatureSettings = fontFeatureSettings,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = RelayLineHeightStyle,
)

object RelayTextTokens {
    val displayLg = relayTextStyle(
        fontFamily = PhonexaTitleFont,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = 0.3.sp,
    )
    val displayLgMobile = relayTextStyle(
        fontFamily = PhonexaTitleFont,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.65).sp,
    )
    val headlineLg = relayTextStyle(
        fontFamily = PhonexaTitleFont,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.3.sp,
    )
    val headlineMd = relayTextStyle(
        fontFamily = PhonexaTitleFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 25.sp,
        letterSpacing = 0.2.sp,
    )
    val titleLg = relayTextStyle(
        fontFamily = PhonexaTitleFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.2.sp,
    )
    val titleMd = relayTextStyle(
        fontFamily = PhonexaBodyFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    )
    val bodyLg = relayTextStyle(
        fontFamily = PhonexaBodyFont,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    )
    val bodyMd = relayTextStyle(
        fontFamily = PhonexaBodyFont,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    )
    val bodySm = relayTextStyle(
        fontFamily = PhonexaBodyFont,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.15.sp,
    )
    val labelLg = relayTextStyle(
        fontFamily = PhonexaBodyFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.15.sp,
    )
    val labelMd = relayTextStyle(
        fontFamily = PhonexaBodyFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.25.sp,
    )
    val labelSm = relayTextStyle(
        fontFamily = PhonexaBodyFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.6.sp,
    )
    val monoMd = relayTextStyle(
        fontFamily = PhonexaNumberFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontFeatureSettings = "tnum",
    )
    val monoSm = relayTextStyle(
        fontFamily = PhonexaNumberFont,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.15.sp,
        fontFeatureSettings = "tnum",
    )
    val keypadDigit = relayTextStyle(
        fontFamily = PhonexaNumberFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 25.sp,
        lineHeight = 28.sp,
        fontFeatureSettings = "tnum",
    )
    val monoDisplay = relayTextStyle(
        fontFamily = PhonexaNumberFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.5).sp,
        fontFeatureSettings = "tnum",
    )
}

private val RelayMaterialTypography = Typography(
    displayLarge = RelayTextTokens.displayLg,
    displayMedium = RelayTextTokens.displayLgMobile,
    displaySmall = RelayTextTokens.headlineLg,
    headlineLarge = RelayTextTokens.headlineLg,
    headlineMedium = RelayTextTokens.headlineMd,
    headlineSmall = RelayTextTokens.titleLg,
    titleLarge = RelayTextTokens.titleLg,
    titleMedium = RelayTextTokens.titleMd,
    titleSmall = RelayTextTokens.labelLg,
    bodyLarge = RelayTextTokens.bodyLg,
    bodyMedium = RelayTextTokens.bodyMd,
    bodySmall = RelayTextTokens.bodySm,
    labelLarge = RelayTextTokens.labelLg,
    labelMedium = RelayTextTokens.labelMd,
    labelSmall = RelayTextTokens.labelSm,
)

object RelayDimens {
    val gutterXs = 4.dp
    val gutterSm = 8.dp
    val gutterMd = 12.dp
    val gutterLg = 16.dp
    val gutterXl = 24.dp
    val pageMargin = 16.dp
}

private val DefaultRelayExtendedColors = RelayExtendedColors()

object RelayTheme {
    val colors: RelayExtendedColors
        @Composable get() = LocalRelayColors.current
}

@Composable
fun RelayTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalRelayColors provides DefaultRelayExtendedColors,
    ) {
        MaterialTheme(
            colorScheme = RelayLightColorScheme,
            typography = RelayMaterialTypography,
            shapes = Shapes(
                medium = RoundedCornerShape(16.dp),
                large = RoundedCornerShape(22.dp),
                extraLarge = RoundedCornerShape(28.dp),
            ),
            content = content,
        )
    }
}
