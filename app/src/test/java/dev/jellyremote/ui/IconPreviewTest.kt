package dev.jellyremote.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.jellyremote.BuildConfig
import dev.jellyremote.R
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Draws this flavor's launcher icon, full and monochrome, when STYLE_SCREENSHOT_DIR is set. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IconPreviewTest {

    @Test
    fun icon() {
        val dir = System.getenv("STYLE_SCREENSHOT_DIR")
        assumeTrue("STYLE_SCREENSHOT_DIR not set", dir != null)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val size = 512
        val bitmap = Bitmap.createBitmap(size * 2, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.GRAY)
        for ((index, layers) in listOf(
            listOf(R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground),
            listOf(R.drawable.ic_launcher_monochrome),
        ).withIndex()) {
            if (index == 1) canvas.drawRect(size.toFloat(), 0f, 2f * size, size.toFloat(), android.graphics.Paint().apply { color = Color.DKGRAY })
            for (id in layers) {
                val drawable = checkNotNull(ContextCompat.getDrawable(context, id))
                drawable.setBounds(index * size, 0, index * size + size, size)
                drawable.draw(canvas)
            }
        }
        File(dir).mkdirs()
        File(dir, "icon-${BuildConfig.FLAVOR_server}.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
