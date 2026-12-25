package app.quid

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class IconTest {
    /** Draws the icon as Android builds it, into build/screens. */
    @Test fun `the icon has every layer`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val icon = app.getDrawable(app.applicationInfo.icon) as AdaptiveIconDrawable
        assertNotNull(icon.monochrome)
        for ((name, layers) in mapOf("icon" to listOf(icon.background, icon.foreground), "icon-themed" to listOf(icon.background, icon.monochrome!!))) {
            val bitmap = Bitmap.createBitmap(432, 432, Bitmap.Config.ARGB_8888)
            for (layer in layers) layer.run { setBounds(0, 0, 432, 432); draw(Canvas(bitmap)) }
            File("build/screens").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
