package com.ehmarquez.apriltaggenerator

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import kotlin.math.min

/**
 * Draws the marker plus the freeze-detection aids:
 *  - a bouncing ball that moves every frame,
 *  - a frame counter as text and as a row of binary squares (MSB first,
 *    [COUNTER_BITS] bits, wraps around),
 *  - a corner square that toggles black/white every frame.
 *
 * If a camera watching this screen freezes, all three stop changing.
 */
class MarkerView(context: Context) : View(context) {

    var family: TagFamily = TagFamilies.all[0]
    var tagId: Int = 0
    /** Tag width as a fraction of the view width (0.2 .. 1.0). */
    var tagWidthFraction: Float = 0.85f
    var frame: Long = 0
    /** Seconds of animation time elapsed while running. The ball's position
     *  is a function of this, not of [frame], so it crosses the screen at
     *  the same speed at every frame rate -- only its smoothness changes. */
    var ballTimeSeconds: Float = 0f
    var measuredFps: Float = 0f
    var targetFps: Int = 30
    var running: Boolean = false

    private val black = Paint().apply { color = Color.BLACK; style = Paint.Style.FILL }
    private val white = Paint().apply { color = Color.WHITE; style = Paint.Style.FILL }
    private val ballPaint = Paint().apply {
        color = Color.rgb(220, 30, 30); style = Paint.Style.FILL; isAntiAlias = true
    }
    private val textPaint = Paint().apply {
        color = Color.BLACK; isAntiAlias = true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), white)
        if (width == 0 || height == 0) return

        val density = resources.displayMetrics.density
        val laneHeight = 64f * density          // bouncing-ball lane
        val counterHeight = 40f * density       // binary counter row
        val textHeight = 28f * density
        val reservedBottom = laneHeight + counterHeight + textHeight + 16f * density

        drawTag(canvas, reservedBottom)
        drawBallLane(canvas, height - reservedBottom, laneHeight)
        drawBinaryCounter(canvas, height - counterHeight - textHeight - 8f * density, counterHeight)
        drawText(canvas, height - 8f * density, textHeight)
        drawCornerToggle(canvas, density)
    }

    private fun drawTag(canvas: Canvas, reservedBottom: Float) {
        val grid = family.grid(tagId)
        val n = grid.size
        val availW = width.toFloat()
        val availH = height - reservedBottom
        val tagSize = min(availW * tagWidthFraction, availH)
        // Snap the cell size to whole pixels so cells stay crisp squares.
        val cell = (tagSize / n).toInt().coerceAtLeast(1).toFloat()
        val drawn = cell * n
        val left = (availW - drawn) / 2f
        val top = (availH - drawn) / 2f
        for (r in 0 until n) {
            for (c in 0 until n) {
                val paint = if (grid[r][c]) white else black
                canvas.drawRect(
                    left + c * cell, top + r * cell,
                    left + (c + 1) * cell, top + (r + 1) * cell, paint,
                )
            }
        }
    }

    private fun drawBallLane(canvas: Canvas, top: Float, laneHeight: Float) {
        val radius = laneHeight * 0.32f
        val cy = top + laneHeight / 2f
        // Triangle-wave horizontal motion at a fixed speed: one full
        // crossing every 2 seconds (4 s there-and-back), plus a vertical
        // bounce with a 1 s period. Both are pure functions of elapsed
        // animation time, so the ball moves at the same speed at any frame
        // rate -- low fps just makes the same motion steppier, which is
        // exactly what you want when comparing fluidity across frame rates.
        val periodX = 4f
        val phaseX = (ballTimeSeconds % periodX) / periodX
        val triX = if (phaseX < 0.5f) phaseX * 2f else 2f - phaseX * 2f
        val cx = radius + triX * (width - 2f * radius)
        val periodY = 1f
        val phaseY = (ballTimeSeconds % periodY) / periodY
        val triY = if (phaseY < 0.5f) phaseY * 2f else 2f - phaseY * 2f
        val bounce = (triY - 0.5f) * (laneHeight - 2f * radius)
        canvas.drawCircle(cx, cy + bounce, radius, ballPaint)
    }

    private fun drawBinaryCounter(canvas: Canvas, top: Float, rowHeight: Float) {
        val cell = min(rowHeight, width.toFloat() / (COUNTER_BITS + 2))
        val totalW = cell * COUNTER_BITS
        var x = (width - totalW) / 2f
        val y = top + (rowHeight - cell) / 2f
        val value = frame and ((1L shl COUNTER_BITS) - 1)
        for (i in COUNTER_BITS - 1 downTo 0) {
            val bitSet = (value shr i) and 1L == 1L
            canvas.drawRect(x, y, x + cell, y + cell, if (bitSet) black else white)
            // Thin outline so white (0) squares are still locatable.
            canvas.drawRect(x, y, x + cell, y + 1f, black)
            canvas.drawRect(x, y + cell - 1f, x + cell, y + cell, black)
            canvas.drawRect(x, y, x + 1f, y + cell, black)
            canvas.drawRect(x + cell - 1f, y, x + cell, y + cell, black)
            x += cell
        }
    }

    private fun drawText(canvas: Canvas, baseline: Float, textHeight: Float) {
        textPaint.textSize = textHeight * 0.72f
        val state = if (running) "%.1f fps".format(measuredFps) else "paused"
        val label = "${family.displayName}  id=$tagId  frame=$frame  " +
            "target=$targetFps fps  $state"
        val textWidth = textPaint.measureText(label)
        canvas.drawText(label, (width - textWidth) / 2f, baseline, textPaint)
    }

    private fun drawCornerToggle(canvas: Canvas, density: Float) {
        val size = 36f * density
        val paint = if (frame % 2L == 0L) black else white
        canvas.drawRect(0f, 0f, size, size, paint)
        // Outline so the white state is still visible against the background.
        canvas.drawRect(0f, size - 2f, size, size, black)
        canvas.drawRect(size - 2f, 0f, size, size, black)
    }

    companion object {
        const val COUNTER_BITS = 16
    }
}
