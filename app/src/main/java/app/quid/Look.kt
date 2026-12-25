package app.quid

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.quid.core.Category
import kotlin.random.Random

enum class Mode(val title: String) { AUTO("Auto"), LIGHT("Light"), DARK("Dark"), BLACK("Black") }
enum class Palette(val title: String) { BRIGHT("Bright"), SOFT("Soft"), CLEAR("Distinct"), OWN("One colour"), PHONE("My phone’s") }
enum class Fill(val title: String) { AUTO("Auto"), FULL("Full colour"), PLAIN("Plain") }
enum class Metal(val title: String) { GOLD("Gold"), SILVER("Silver"), COPPER("Copper"), SUBJECT("Subject"), OWN("Your colour") }
enum class Moves(val title: String) { OFF("Off"), CALM("Calm"), FULL("Lively") }
enum class Shower(val title: String) { COINS("Coins"), CONFETTI("Confetti"), STARS("Stars"), NONE("Nothing") }
enum class Corners(val title: String, val size: Int) { ROUND("Round", 26), SOFT("Soft", 14), SQUARE("Square", 3) }
enum class Letters(val title: String) { QUID("Quid’s"), PHONE("My phone’s") }

/** How Quid looks and moves on this phone. It's kept here and never sent to the others in a game. */
@Immutable
data class Style(
    val mode: Mode = Mode.AUTO,
    val palette: Palette = Palette.BRIGHT,
    /** For [Palette.OWN] and [Metal.OWN]: 0 to 360 around the colour wheel. */
    val hue: Float = 200f,
    val fill: Fill = Fill.AUTO,
    val metal: Metal = Metal.GOLD,
    val moves: Moves = Moves.FULL,
    val shower: Shower = Shower.COINS,
    val corners: Corners = Corners.SOFT,
    val letters: Letters = Letters.QUID,
) {
    companion object {
        fun surprise(random: Random = Random.Default) = Style(
            mode = Mode.entries.random(random), palette = Palette.entries.random(random), hue = random.nextInt(360).toFloat(),
            fill = Fill.entries.random(random), metal = Metal.entries.random(random), shower = Shower.entries.dropLast(1).random(random),
            corners = Corners.entries.random(random),
        )
    }
}

/** "Gabarito" is Portuguese for an answer key, and the typeface was drawn for a learning app. */
@OptIn(ExperimentalTextApi::class)
val Gabarito = FontFamily(
    listOf(500, 700, 900).map {
        Font(R.font.gabarito, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
    },
)

val Ink = Color(0xFF1A1512)
val Cream = Color(0xFFFBF8F1)

fun contrast(a: Color, b: Color): Float {
    val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
    return (hi + 0.05f) / (lo + 0.05f)
}

/** Lightened until dark text is easy to read on it. */
fun readable(color: Color): Color {
    var c = color
    while (contrast(c, Ink) < 6f) c = lerp(c, Color.White, 0.06f)
    return c
}

/** Darkened to stand out on a plain page, but not so far that dark numbers get lost on it. */
fun deeper(color: Color): Color {
    var c = color
    while (contrast(c, Ink) > 4.9f) c = lerp(c, Ink, 0.02f)
    return c
}

private val brights = listOf(0xFF3FC1AE, 0xFFD9A45B, 0xFF6DB1FF, 0xFF86C953, 0xFFF58FB8, 0xFFB9A0FF, 0xFFFFD23F, 0xFFFF8F50, 0xFFFF7F78, 0xFFC4CBD3).map { Color(it) }
private val softs = listOf(0xFFA9DDD3, 0xFFE8CFA9, 0xFFB5D3F2, 0xFFC5DFAE, 0xFFF3C3D6, 0xFFD5C8F2, 0xFFF5E3A1, 0xFFF6C6A5, 0xFFF2B8B3, 0xFFDADDE1).map { Color(it) }

// Far apart in lightness as well as hue, so they can be told apart without seeing red or green.
private val clears = listOf(0xFF00B4A0, 0xFFE69F00, 0xFF56B4E9, 0xFFB8E186, 0xFFFFB3D9, 0xFFA58BFF, 0xFFF0E442, 0xFFFF7A45, 0xFFE8D5C4, 0xFFFFFFFF).map { Color(it) }

/** Everybody's own colour in a game with buzzers, by where they sit. The same on every phone, whatever its style. */
private val seats = listOf(0xFFFF8F50, 0xFF6DB1FF, 0xFFFFD23F, 0xFFB9A0FF, 0xFF86C953, 0xFFF58FB8, 0xFF3FC1AE, 0xFFE3E3E3).map { Color(it) }
fun seatColor(seat: Int): Color = seats[seat.mod(seats.size)]

/** The colours and shapes of everything, worked out from a [Style]. */
@Immutable
class Tone(val style: Style, val dark: Boolean, private val phoneHue: Float) {
    private val black = dark && style.mode == Mode.BLACK
    val back = if (black) Color.Black else if (dark) Color(0xFF15110F) else Cream
    val ink = if (dark) Color(0xFFF7F1E8) else Ink
    val soft = if (dark) Color(0xFFB9AEA3) else Color(0xFF5E554E)
    val slab = if (black) Color(0xFF1C1917) else if (dark) Color(0xFF2B2521) else Color(0xFFFFFDF8)
    val corner: Shape = RoundedCornerShape(style.corners.size.dp)

    /** Whether a question's colour covers the whole screen, or only its timer and numbers. */
    val filled = style.fill == Fill.FULL || style.fill == Fill.AUTO && !dark

    fun color(category: Category): Color {
        val i = category.ordinal
        return readable(
            when (style.palette) {
                Palette.BRIGHT -> brights[i]
                Palette.SOFT -> softs[i]
                Palette.CLEAR -> clears[i]
                Palette.OWN -> shade(style.hue, i)
                Palette.PHONE -> shade(phoneHue, i)
            },
        )
    }

    private fun shade(hue: Float, i: Int) = Color.hsv((hue + (i - 4.5f) * 5f + 360f) % 360f, 0.34f + 0.05f * (i * 7 % 10), 1f - 0.02f * (i * 3 % 10))

    /** What's behind a question in [color]. */
    fun ground(color: Color): Color = if (filled) wash(color) else back

    /** A whole screen of [color], whatever the style. It's how every phone in the room shows who has buzzed. */
    fun wash(color: Color): Color = if (dark) lerp(color, Color.Black, 0.7f) else color

    /** The timer and the numbers, on a background that's [full] of colour or plain. */
    fun accent(color: Color, full: Boolean = filled): Color = if (dark) color else if (full) ink else deeper(color)
    fun onAccent(color: Color, full: Boolean = filled): Color = if (contrast(accent(color, full), Ink) >= 4.5f) Ink else Cream

    fun coin(subject: Color? = null): Coin = when (style.metal) {
        Metal.GOLD -> Coin(Color(0xFFFFD23F), Color(0xFFC4931B))
        Metal.SILVER -> Coin(Color(0xFFD5DCE4), Color(0xFF8792A0))
        Metal.COPPER -> Coin(Color(0xFFF0A070), Color(0xFFAA5B32))
        Metal.SUBJECT -> Coin.of(subject ?: color(Category.SCREEN))
        Metal.OWN -> Coin.of(readable(Color.hsv(style.hue, 0.62f, 1f)))
    }
}

/** The colours of a coin: its rim, and its edge. */
@Immutable
data class Coin(val face: Color, val edge: Color) {
    companion object {
        fun of(color: Color) = Coin(color, lerp(color, Color.Black, 0.35f))
    }
}

val LocalTone = staticCompositionLocalOf { Tone(Style(), dark = false, phoneHue = 200f) }
val Corner: Shape @Composable get() = LocalTone.current.corner

/** The colour that Android has taken from the wallpaper. */
private fun phoneHue(context: Context): Float {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(context.getColor(android.R.color.system_accent1_400), hsv)
    return hsv[0]
}

@Composable
fun Look(style: Style = Style(), night: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = when (style.mode) { Mode.AUTO -> night; Mode.LIGHT -> false; else -> true }
    val tone = remember(style, dark) { Tone(style, dark, phoneHue(context)) }
    SideEffect { Motion.level = style.moves }
    val colors = if (dark) darkColorScheme() else lightColorScheme()
    val family = if (style.letters == Letters.QUID) Gabarito else FontFamily.Default
    val base = TextStyle(fontFamily = family, fontWeight = FontWeight.W500, fontSize = 17.sp, lineHeight = 23.sp)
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
