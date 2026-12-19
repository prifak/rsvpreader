package dev.rsvp.reader

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button

enum class ReaderTheme(
    val labelRes: Int,
) {
    AMOLED(R.string.theme_amoled),
    DARK(R.string.theme_dark),
    LIGHT(R.string.theme_light),
}

enum class AccentPreset(
    val labelRes: Int,
) {
    RED(R.string.accent_red),
    DYNAMIC(R.string.accent_dynamic),
    AMBER(R.string.accent_amber),
    CYAN(R.string.accent_cyan),
    GREEN(R.string.accent_green),
}

enum class FontPreset(
    val labelRes: Int,
    val typeface: Typeface,
) {
    SANS(R.string.font_sans, Typeface.SANS_SERIF),
    SERIF(R.string.font_serif, Typeface.SERIF),
    MONO(R.string.font_mono, Typeface.MONOSPACE),
}

enum class GuideStyle(
    val labelRes: Int,
) {
    LINES_AND_TICKS(R.string.guide_lines),
    TICKS_ONLY(R.string.guide_ticks),
    NONE(R.string.guide_none),
}

data class ThemePalette(
    val theme: ReaderTheme,
    val isLight: Boolean,
    val bg: Int,
    val surface: Int,
    val surfaceBorder: Int,
    val activeRowBg: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val guide: Int,
    val progressTrack: Int,
    val accent: Int,
    val onAccent: Int,
    val ripple: Int,
)

object UiTheme {
    fun resolve(
        context: Context,
        theme: ReaderTheme,
        accentPreset: AccentPreset,
    ): ThemePalette {
        val isLight = theme == ReaderTheme.LIGHT
        val accent = resolveAccent(context, isLight, accentPreset)
        val onAccent = if (isColorLight(accent)) 0xFF111111.toInt() else 0xFFFFFFFF.toInt()

        return when (theme) {
            ReaderTheme.AMOLED -> {
                ThemePalette(
                    theme = theme,
                    isLight = false,
                    bg = 0xFF000000.toInt(),
                    surface = 0xFF151517.toInt(),
                    surfaceBorder = 0xFF28282C.toInt(),
                    activeRowBg = 0xFF121214.toInt(),
                    textPrimary = 0xFFECECEC.toInt(),
                    textSecondary = 0xFF8C8C94.toInt(),
                    guide = 0xFF2A2A2E.toInt(),
                    progressTrack = 0xFF1A1A1D.toInt(),
                    accent = accent,
                    onAccent = onAccent,
                    ripple = 0x33FFFFFF,
                )
            }

            ReaderTheme.DARK -> {
                ThemePalette(
                    theme = theme,
                    isLight = false,
                    bg = 0xFF131317.toInt(),
                    surface = 0xFF22222A.toInt(),
                    surfaceBorder = 0xFF34343E.toInt(),
                    activeRowBg = 0xFF1E1E25.toInt(),
                    textPrimary = 0xFFEEEEEE.toInt(),
                    textSecondary = 0xFF9A9AA6.toInt(),
                    guide = 0xFF34343F.toInt(),
                    progressTrack = 0xFF24242C.toInt(),
                    accent = accent,
                    onAccent = onAccent,
                    ripple = 0x33FFFFFF,
                )
            }

            ReaderTheme.LIGHT -> {
                ThemePalette(
                    theme = theme,
                    isLight = true,
                    bg = 0xFFFAFAFA.toInt(),
                    surface = 0xFFECECEE.toInt(),
                    surfaceBorder = 0xFFD8D8DD.toInt(),
                    activeRowBg = 0xFFEEEEF1.toInt(),
                    textPrimary = 0xFF18181B.toInt(),
                    textSecondary = 0xFF686872.toInt(),
                    guide = 0xFFD2D2D8.toInt(),
                    progressTrack = 0xFFE2E2E6.toInt(),
                    accent = accent,
                    onAccent = onAccent,
                    ripple = 0x22000000,
                )
            }
        }
    }

    private fun resolveAccent(
        context: Context,
        isLight: Boolean,
        preset: AccentPreset,
    ): Int =
        when (preset) {
            AccentPreset.RED -> {
                if (isLight) 0xFFD32F2F.toInt() else 0xFFFF4D4D.toInt()
            }

            AccentPreset.AMBER -> {
                if (isLight) 0xFFD97706.toInt() else 0xFFFFB020.toInt()
            }

            AccentPreset.CYAN -> {
                if (isLight) 0xFF0284C7.toInt() else 0xFF38BDF8.toInt()
            }

            AccentPreset.GREEN -> {
                if (isLight) 0xFF16A34A.toInt() else 0xFF4ADE80.toInt()
            }

            AccentPreset.DYNAMIC -> {
                if (Build.VERSION.SDK_INT >= 31) {
                    val resId =
                        if (isLight) {
                            android.R.color.system_accent1_600
                        } else {
                            android.R.color.system_accent1_300
                        }
                    context.getColor(resId)
                } else {
                    if (isLight) 0xFFD32F2F.toInt() else 0xFFFF4D4D.toInt()
                }
            }
        }

    private fun isColorLight(color: Int): Boolean {
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        val luma = 0.299 * r + 0.587 * g + 0.114 * b
        return luma > 165.0
    }
}

enum class UiIcon {
    BOOKS,
    THEME,
    SETTINGS,
}

class IconPillButton(
    context: Context,
    private val icon: UiIcon,
) : View(context) {
    private val strokePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = dpF(1.8f)
        }
    private val fillPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
    private val arcRect = RectF()

    init {
        isClickable = true
        isFocusable = true
    }

    fun applyPalette(palette: ThemePalette) {
        strokePaint.color = palette.textPrimary
        fillPaint.color = palette.textPrimary
        background =
            UiKit.pillDrawable(
                fillColor = palette.surface,
                strokeColor = palette.surfaceBorder,
                rippleColor = palette.ripple,
                radiusPx = dpF(20f),
                strokePx = dp(1),
            )
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width * 0.5f
        val cy = height * 0.5f
        val s = minOf(width, height) * 0.24f

        when (icon) {
            UiIcon.BOOKS -> {
                val left = cx - s * 0.85f
                val right = cx + s * 0.85f
                val top = cy - s * 0.9f
                val bottom = cy + s * 0.9f
                val r = dpF(2f)
                arcRect.set(left, top, right, bottom)
                canvas.drawRoundRect(arcRect, r, r, strokePaint)
                val spineX = left + s * 0.45f
                canvas.drawLine(spineX, top, spineX, bottom, strokePaint)
                canvas.drawLine(spineX + s * 0.35f, cy - s * 0.25f, right - s * 0.25f, cy - s * 0.25f, strokePaint)
                canvas.drawLine(spineX + s * 0.35f, cy + s * 0.25f, right - s * 0.25f, cy + s * 0.25f, strokePaint)
            }

            UiIcon.THEME -> {
                val radius = s * 0.82f
                canvas.drawCircle(cx, cy, radius, strokePaint)
                arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)
                canvas.drawArc(arcRect, 90f, 180f, true, fillPaint)
            }

            UiIcon.SETTINGS -> {
                val left = cx - s * 0.9f
                val right = cx + s * 0.9f
                val y1 = cy - s * 0.6f
                val y2 = cy
                val y3 = cy + s * 0.6f
                val knob = dpF(2.4f)

                canvas.drawLine(left, y1, right, y1, strokePaint)
                canvas.drawLine(left, y2, right, y2, strokePaint)
                canvas.drawLine(left, y3, right, y3, strokePaint)

                canvas.drawCircle(cx - s * 0.35f, y1, knob, fillPaint)
                canvas.drawCircle(cx + s * 0.35f, y2, knob, fillPaint)
                canvas.drawCircle(cx - s * 0.1f, y3, knob, fillPaint)
            }
        }
    }

    private fun dp(v: Int): Int = dpF(v.toFloat()).toInt()

    private fun dpF(v: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)
}

object UiKit {
    fun pillDrawable(
        fillColor: Int,
        strokeColor: Int,
        rippleColor: Int,
        radiusPx: Float,
        strokePx: Int = 0,
    ): Drawable {
        val shape =
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusPx
                setColor(fillColor)
                if (strokePx > 0 && Color.alpha(strokeColor) > 0) {
                    setStroke(strokePx, strokeColor)
                }
            }
        return RippleDrawable(ColorStateList.valueOf(rippleColor), shape, null)
    }

    fun stylePillButton(
        button: Button,
        palette: ThemePalette,
        prominent: Boolean = false,
        compact: Boolean = false,
    ) {
        val metrics = button.resources.displayMetrics
        val radius = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 22f, metrics)
        val stroke = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 1f, metrics).toInt()
        val padH = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, if (compact) 12f else 16f, metrics).toInt()
        val padV = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, if (compact) 7f else 10f, metrics).toInt()

        button.isAllCaps = false
        button.stateListAnimator = null
        button.minWidth = 0
        button.minimumWidth = 0
        button.minHeight = 0
        button.minimumHeight = 0
        button.gravity = Gravity.CENTER
        button.textSize = if (compact) 13f else 14f
        button.typeface = if (prominent) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        button.setPadding(padH, padV, padH, padV)

        if (prominent) {
            button.setTextColor(palette.onAccent)
            button.background =
                pillDrawable(
                    fillColor = palette.accent,
                    strokeColor = 0,
                    rippleColor = if (palette.isLight) 0x33FFFFFF else 0x33000000,
                    radiusPx = radius,
                )
        } else {
            button.setTextColor(palette.textPrimary)
            button.background =
                pillDrawable(
                    fillColor = palette.surface,
                    strokeColor = palette.surfaceBorder,
                    rippleColor = palette.ripple,
                    radiusPx = radius,
                    strokePx = stroke,
                )
        }
    }

    fun alertDialogBuilder(
        context: Context,
        palette: ThemePalette,
    ): AlertDialog.Builder {
        val themeRes =
            if (palette.isLight) {
                android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
            } else {
                android.R.style.Theme_DeviceDefault_Dialog_Alert
            }
        return AlertDialog.Builder(context, themeRes)
    }
}
