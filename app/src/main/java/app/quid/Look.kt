package app.quid

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.quid.core.Category

/** "Gabarito" is Portuguese for an answer key, and the typeface was drawn for a learning app. */
@OptIn(ExperimentalTextApi::class)
val Gabarito = FontFamily(
    listOf(500, 700, 900).map {
        Font(R.font.gabarito, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
    },
)

/** Each subject has a colour of its own, which fills the screen while its question is up. */
val Category.color: Color
    get() = when (this) {
        Category.GEOGRAPHY -> Color(0xFF3FC1AE)
        Category.HISTORY -> Color(0xFFD9A45B)
        Category.SCIENCE -> Color(0xFF6DB1FF)
        Category.NATURE -> Color(0xFF86C953)
        Category.ARTS -> Color(0xFFF58FB8)
        Category.MUSIC -> Color(0xFFB9A0FF)
        Category.SCREEN -> Color(0xFFFFD23F)
        Category.SPORT -> Color(0xFFFF8F50)
        Category.FOOD -> Color(0xFFFF7F78)
        Category.GENERAL -> Color(0xFFC4CBD3)
    }

@Immutable
data class Tone(val back: Color, val ink: Color, val soft: Color, val slab: Color, val dark: Boolean)

private val Light = Tone(Color(0xFFFBF8F1), Color(0xFF1A1512), Color(0xFF5E554E), Color(0xFFFFFDF8), false)
private val Dark = Tone(Color(0xFF15110F), Color(0xFFF7F1E8), Color(0xFFB9AEA3), Color(0xFF2B2521), true)

val LocalTone = staticCompositionLocalOf { Light }

@Composable
fun Look(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val tone = if (dark) Dark else Light
    val colors = if (dark) darkColorScheme() else lightColorScheme()
    val base = TextStyle(fontFamily = Gabarito, fontWeight = FontWeight.W500, fontSize = 17.sp, lineHeight = 23.sp)
    MaterialTheme(
        colorScheme = colors.copy(
            primary = tone.ink, onPrimary = tone.back, background = tone.back, onBackground = tone.ink,
            surface = tone.back, onSurface = tone.ink, onSurfaceVariant = tone.soft, outline = tone.soft,
            surfaceContainerHigh = tone.slab, surfaceContainerHighest = tone.slab,
        ),
        typography = Typography(
            bodyLarge = base, bodyMedium = base, labelLarge = base.copy(fontWeight = FontWeight.W700),
            headlineSmall = base.copy(fontWeight = FontWeight.W700, fontSize = 24.sp, lineHeight = 30.sp),
        ),
    ) { CompositionLocalProvider(LocalTone provides tone, content = content) }
}
