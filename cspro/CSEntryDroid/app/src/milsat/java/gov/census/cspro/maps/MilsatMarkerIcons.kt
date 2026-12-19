package gov.census.cspro.maps

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.ByteArrayOutputStream

/** Draws the icons the Milsat map cannot make itself: a CSPro text marker, and a loaded image. */
object MilsatMarkerIcons {
    private const val MAX_TEXT_SP = 14f
    private const val MIN_TEXT_SP = 8f
    private const val PADDING_DP = 6f

    /** A rounded bubble with [look]'s text, at the bottom of the square the map scales an icon to. */
    fun text(context: Context, look: MarkerLook.Text): ByteArray {
        val density = context.resources.displayMetrics.density
        val side = (MilsatMapData.ICON_SIZE_DP * density).toInt()
        val pad = PADDING_DP * density
        val plain = MapFragment.textToMapSupportedHtml(look.text).toString().trim()
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = look.foreground }
        var size = MAX_TEXT_SP * density
        var layout = layoutOf(plain, paint, size, side - 2 * pad)
        while (size > MIN_TEXT_SP * density && layout.height > side / 2f) {
            size -= density
            layout = layoutOf(plain, paint, size, side - 2 * pad)
        }
        val bubbleHeight = minOf(layout.height + 2 * pad, side.toFloat())
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = look.background }
        canvas.drawRoundRect(RectF(0f, side - bubbleHeight, side.toFloat(), side.toFloat()), pad, pad, fill)
        canvas.translate(pad, side - bubbleHeight + pad)
        layout.draw(canvas)
        return png(bitmap)
    }

    /** [source] fitted into the square the map scales an icon to, at its bottom, so the picture sits on the point. */
    fun image(context: Context, source: Bitmap): ByteArray {
        val side = (MilsatMapData.ICON_SIZE_DP * context.resources.displayMetrics.density).toInt()
        val scale = minOf(side.toFloat() / source.width, side.toFloat() / source.height)
        val width = (source.width * scale).toInt().coerceAtLeast(1)
        val height = (source.height * scale).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawBitmap(Bitmap.createScaledBitmap(source, width, height, true), (side - width) / 2f, (side - height).toFloat(), null)
        return png(bitmap)
    }

    private fun layoutOf(text: String, paint: TextPaint, size: Float, width: Float): StaticLayout {
        paint.textSize = size
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, width.toInt().coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .build()
    }

    private fun png(bitmap: Bitmap): ByteArray =
        ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}
