package com.healthify.app.fern

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

/**
 * Draws with the same DrawScope code as the screens, into a software
 * bitmap: no window, no composition, any thread, API 26+. Used for the
 * notification icon now, and for share cards and the widget later.
 */
object ArtRenderer {
    fun render(width: Int, height: Int, block: DrawScope.() -> Unit): Bitmap {
        val image = ImageBitmap(width, height, ImageBitmapConfig.Argb8888)
        CanvasDrawScope().draw(
            Density(1f), LayoutDirection.Ltr, Canvas(image),
            Size(width.toFloat(), height.toFloat()), block,
        )
        return image.asAndroidBitmap()
    }

    /** The fern alone, [px] square, on transparent or on [background]. */
    fun fern(state: FernState, px: Int, showPot: Boolean = true, background: Color? = null): Bitmap = render(px, px) {
        background?.let { drawRect(it) }
        drawFern(FernSkeletons.build(FernShape.of(state)), state.vigor, state.frost, showPot = showPot)
    }
}
