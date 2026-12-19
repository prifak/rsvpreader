package dev.rsvp.reader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.TypedValue
import android.view.Choreographer
import android.view.View

class RsvpView(
    context: Context,
    private val engine: RsvpEngine,
) : View(context) {
    var onStateChanged: (() -> Unit)? = null

    private var palette: ThemePalette = UiTheme.resolve(context, ReaderTheme.AMOLED, AccentPreset.RED)
    private var guideStyle: GuideStyle = GuideStyle.LINES_AND_TICKS

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val orpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val guidePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = dp(1.5f)
            strokeCap = Paint.Cap.ROUND
        }
    private val progressTrackPaint = Paint().apply { style = Paint.Style.FILL }
    private val progressFillPaint = Paint().apply { style = Paint.Style.FILL }

    private val xBounds = Rect()
    private var xHeight = 0f
    private var guideOffsetY = dp(42f)
    private val tickLen = dp(10f)
    private val sideMargin = dp(20f)
    private val progressBarHeight = dp(2.5f)

    private val choreographer = Choreographer.getInstance()
    private var frameScheduled = false

    private val frameCallback =
        object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                frameScheduled = false
                if (!engine.isPlaying) return

                val wordChanged = engine.onFrame(frameTimeNanos)
                if (wordChanged) {
                    invalidate()
                    onStateChanged?.invoke()
                }

                if (engine.isPlaying) {
                    scheduleNextFrame()
                } else {
                    onStateChanged?.invoke()
                }
            }
        }

    init {
        applyAppearance(palette, FontPreset.SANS, 38f, GuideStyle.LINES_AND_TICKS)
    }

    fun applyAppearance(
        newPalette: ThemePalette,
        fontPreset: FontPreset,
        textSizeSp: Float,
        newGuideStyle: GuideStyle,
    ) {
        palette = newPalette
        guideStyle = newGuideStyle

        setBackgroundColor(palette.bg)

        val sizePx = sp(textSizeSp.coerceIn(24f, 54f))
        textPaint.typeface = fontPreset.typeface
        textPaint.textSize = sizePx
        textPaint.color = palette.textPrimary

        orpPaint.typeface = fontPreset.typeface
        orpPaint.textSize = sizePx
        orpPaint.color = palette.accent

        guidePaint.color = palette.guide
        progressTrackPaint.color = palette.progressTrack
        progressFillPaint.color = palette.accent

        textPaint.getTextBounds("х", 0, 1, xBounds)
        xHeight = xBounds.height().toFloat()
        guideOffsetY = maxOf(dp(34f), xHeight * 1.9f)

        invalidate()
    }

    fun startLoop() {
        engine.play()
        invalidate()
        onStateChanged?.invoke()
        scheduleNextFrame()
    }

    fun stopLoop() {
        engine.pause()
        unscheduleFrame()
        invalidate()
        onStateChanged?.invoke()
    }

    fun togglePlayback() {
        if (engine.isPlaying) stopLoop() else startLoop()
    }

    fun refresh() {
        invalidate()
        onStateChanged?.invoke()
    }

    private fun scheduleNextFrame() {
        if (!frameScheduled) {
            frameScheduled = true
            choreographer.postFrameCallback(frameCallback)
        }
    }

    private fun unscheduleFrame() {
        if (frameScheduled) {
            frameScheduled = false
            choreographer.removeFrameCallback(frameCallback)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopLoop()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val pivotX = w * 0.36f
        val centerY = h * 0.46f

        // Alignment guides
        if (guideStyle != GuideStyle.NONE) {
            val topY = centerY - guideOffsetY
            val bottomY = centerY + guideOffsetY
            if (guideStyle == GuideStyle.LINES_AND_TICKS) {
                canvas.drawLine(sideMargin, topY, w - sideMargin, topY, guidePaint)
                canvas.drawLine(sideMargin, bottomY, w - sideMargin, bottomY, guidePaint)
            }
            canvas.drawLine(pivotX, topY, pivotX, topY + tickLen, guidePaint)
            canvas.drawLine(pivotX, bottomY, pivotX, bottomY - tickLen, guidePaint)
        }

        // Thin progress bar at the bottom (stays visible in focus mode)
        val total = engine.totalWords
        if (total > 0) {
            val fraction = ((engine.globalWordIndex + 1).toFloat() / total.toFloat()).coerceIn(0f, 1f)
            val barTop = h - progressBarHeight
            canvas.drawRect(0f, barTop, w, h, progressTrackPaint)
            canvas.drawRect(0f, barTop, w * fraction, h, progressFillPaint)
        }

        val token = engine.currentToken ?: return
        val word = token.text
        val orp = token.orpIndex

        val baselineY = centerY + xHeight * 0.5f

        val prefixWidth = if (orp > 0) textPaint.measureText(word, 0, orp) else 0f
        val orpWidth = orpPaint.measureText(word, orp, orp + 1)
        val suffixWidth = if (orp + 1 < word.length) textPaint.measureText(word, orp + 1, word.length) else 0f

        val leftNeed = prefixWidth + orpWidth * 0.5f
        val rightNeed = suffixWidth + orpWidth * 0.5f
        val leftAvail = (pivotX - sideMargin).coerceAtLeast(1f)
        val rightAvail = (w - sideMargin - pivotX).coerceAtLeast(1f)
        val fitScale =
            minOf(
                1f,
                leftAvail / leftNeed.coerceAtLeast(1f),
                rightAvail / rightNeed.coerceAtLeast(1f),
            )

        if (fitScale < 1f) {
            canvas.save()
            canvas.scale(fitScale, fitScale, pivotX, centerY)
        }

        val orpStartX = pivotX - orpWidth * 0.5f
        if (orp > 0) {
            canvas.drawText(word, 0, orp, orpStartX - prefixWidth, baselineY, textPaint)
        }
        canvas.drawText(word, orp, orp + 1, orpStartX, baselineY, orpPaint)
        if (orp + 1 < word.length) {
            canvas.drawText(word, orp + 1, word.length, orpStartX + orpWidth, baselineY, textPaint)
        }

        if (fitScale < 1f) {
            canvas.restore()
        }
    }

    private fun dp(v: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

    private fun sp(v: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)
}
