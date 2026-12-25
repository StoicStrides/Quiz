package app.quid

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import app.quid.core.Category
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class StyleTest {
    /** Whatever somebody chooses, they have to be able to read it. */
    @Test fun `every style is easy to read`() {
        for (palette in Palette.entries) for (fill in Fill.entries) for (mode in Mode.entries) for (dark in listOf(false, true)) for (hue in 0 until 360 step 15) {
            if (hue > 0 && palette != Palette.OWN && palette != Palette.PHONE) continue
            val tone = Tone(Style(mode, palette, hue.toFloat(), fill), if (mode == Mode.AUTO) dark else mode != Mode.LIGHT, hue.toFloat())
            val what = "$palette $fill $mode $dark $hue"
            for (category in Category.entries) {
                val color = tone.color(category)
                val ground = tone.ground(color)
                assertTrue("$what text ${contrast(tone.ink, ground)}", contrast(tone.ink, ground) >= 4.5f)
                assertTrue("$what timer ${contrast(tone.accent(color), ground)}", contrast(tone.accent(color), ground) >= 3f || palette == Palette.SOFT || !tone.dark && !tone.filled)
                assertTrue("$what number ${contrast(tone.onAccent(color), tone.accent(color))}", contrast(tone.onAccent(color), tone.accent(color)) >= 4.5f)
                assertTrue("$what answer", contrast(tone.ink, tone.ticket(ground)) >= 4.5f)
                assertTrue("$what tile", contrast(Ink, color) >= 4.5f)
            }
            for (seat in 0..7) assertTrue("$what seat $seat", contrast(tone.ink, tone.wash(seatColor(seat))) >= 4.5f)
            assertTrue("$what soft", contrast(tone.soft, tone.back) >= 4.5f)
        }
    }

    @Test fun `a style is kept`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val random = Random(4)
        repeat(20) {
            val choices = Choices(style = Style.surprise(random).copy(moves = Moves.entries.random(random), letters = Letters.entries.random(random)), horn = Horn.entries.random(random))
            Store(app).choices = choices
            assertEquals(choices, Store(app).choices)
        }
    }

    /** When there's no room for a subject's picture, it goes behind the question. Some of them are mostly white. */
    @Test fun `words can be read over every picture`() {
        val side = 100
        for (palette in Palette.entries) for (dark in listOf(false, true)) {
            val tone = Tone(Style(if (dark) Mode.DARK else Mode.LIGHT, palette, 200f, Fill.entries[0]), dark, 200f)
            for (category in Category.entries) for (paper in listOf(tone.ground(tone.color(category)), tone.wash(seatColor(1)))) {
                val image = ImageBitmap(side, side)
                CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(side.toFloat(), side.toFloat())) {
                    drawRect(paper)
                    watermark(category, tone.inks(category, tone.color(category)), 1.3f, side.toFloat(), dark)
                }
                val pixels = image.toPixelMap()
                var worst = 100f
                var marked = 0
                for (y in 0 until side) for (x in 0 until side) { worst = minOf(worst, contrast(tone.ink, pixels[x, y])); if (pixels[x, y] != pixels[0, 0]) marked++ }
                // A hair's breadth for rounding.
                assertTrue("$palette $dark $category $worst", worst >= contrast(tone.ink, paper) * 0.98f)
                // That one's paper is pure white or black, so there's nowhere for it to go.
                assertTrue("$palette $dark $category can't be seen", marked > side * side / 10 || palette == Palette.CLEAR)
            }
        }
    }
}
