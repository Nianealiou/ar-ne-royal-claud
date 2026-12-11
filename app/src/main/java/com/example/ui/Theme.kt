package com.example.ui

import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R

object AreneColors {
    val DeepViolet = Color(0xFF150B3A)
    val CardViolet = Color(0xFF2B1A6B)
    val BrightViolet = Color(0xFF4A2BB0)
    val GoldYellow = Color(0xFFFFD23F)
    val CyanAccent = Color(0xFF36E2FF)
    val MagentaHot = Color(0xFFFF3FA4)
    val MagentaDark = Color(0xFFB0155A)
    val HealthGreen = Color(0xFF3FD35F)
    val HealthLime = Color(0xFFB6FF5A)
    val ShieldBlue = Color(0xFF1F8BFF)
    val SurfaceDark = Color(0xCC150B3A)
    val TextLight = Color(0xFFF3F6FA)
}

val BarlowDisplayFont = FontFamily(
    Font(R.font.barlow_condensed, FontWeight.Black, FontStyle.Italic),
    Font(R.font.barlow_condensed, FontWeight.Bold, FontStyle.Normal)
)

val InterBodyFont = FontFamily(
    Font(R.font.inter, FontWeight.Normal),
    Font(R.font.inter, FontWeight.SemiBold),
    Font(R.font.inter, FontWeight.Bold)
)

fun SlantedButtonShape(skewFraction: Float = 0.05f) = GenericShape { size, _ ->
    val dx = size.width * skewFraction
    moveTo(dx, 0f)
    lineTo(size.width, 0f)
    lineTo(size.width - dx, size.height)
    lineTo(0f, size.height)
    close()
}

private val AreneDarkScheme = darkColorScheme(
    primary = AreneColors.GoldYellow,
    onPrimary = Color(0xFF1A0B4A),
    secondary = AreneColors.CyanAccent,
    onSecondary = Color(0xFF10143A),
    tertiary = AreneColors.MagentaHot,
    background = AreneColors.DeepViolet,
    onBackground = AreneColors.TextLight,
    surface = AreneColors.CardViolet,
    onSurface = AreneColors.TextLight,
    surfaceVariant = Color(0xFF1F1249),
    onSurfaceVariant = Color(0xFFCFD8EE),
    error = AreneColors.MagentaHot
)

private val AreneTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = BarlowDisplayFont,
        fontWeight = FontWeight.Black,
        fontStyle = FontStyle.Italic,
        fontSize = 44.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = BarlowDisplayFont,
        fontWeight = FontWeight.Black,
        fontStyle = FontStyle.Italic,
        fontSize = 24.sp
    ),
    titleMedium = TextStyle(
        fontFamily = BarlowDisplayFont,
        fontWeight = FontWeight.Black,
        fontStyle = FontStyle.Italic,
        fontSize = 18.sp
    ),
    labelLarge = TextStyle(
        fontFamily = BarlowDisplayFont,
        fontWeight = FontWeight.Black,
        fontStyle = FontStyle.Italic,
        fontSize = 14.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = InterBodyFont,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp
    ),
    bodySmall = TextStyle(
        fontFamily = InterBodyFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp
    )
)

@Composable
fun AreneRoyaleTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AreneDarkScheme,
        typography = AreneTypography,
        content = content
    )
}
