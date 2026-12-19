package dev.rsvp.reader

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.TextView

class ParagraphAdapter(
    private val context: Context,
    private val engine: RsvpEngine,
) : BaseAdapter() {
    private var palette: ThemePalette = UiTheme.resolve(context, ReaderTheme.AMOLED, AccentPreset.RED)
    private var font: FontPreset = FontPreset.SANS

    fun updateStyle(
        newPalette: ThemePalette,
        newFont: FontPreset,
    ) {
        palette = newPalette
        font = newFont
        notifyDataSetChanged()
    }

    override fun getCount(): Int = engine.paragraphCount

    override fun getItem(position: Int): String = engine.getParagraph(position)

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val row: LinearLayout
        val holder: ViewHolder

        if (convertView == null) {
            row =
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(dp(14), dp(10), dp(18), dp(10))
                }
            val marker =
                View(context).apply {
                    layoutParams =
                        LinearLayout
                            .LayoutParams(
                                dp(3),
                                LinearLayout.LayoutParams.MATCH_PARENT,
                            ).apply {
                                rightMargin = dp(12)
                            }
                }
            val textView =
                TextView(context).apply {
                    textSize = 17f
                    setLineSpacing(0f, 1.35f)
                    layoutParams =
                        LinearLayout.LayoutParams(
                            0,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            1f,
                        )
                }
            row.addView(marker)
            row.addView(textView)
            holder = ViewHolder(marker, textView)
            row.tag = holder
        } else {
            row = convertView as LinearLayout
            holder = row.tag as ViewHolder
        }

        val para = engine.getParagraph(position)
        val token = engine.currentToken
        val isActive = token != null && token.paragraphIndex == position

        row.setBackgroundColor(if (isActive) palette.activeRowBg else 0x00000000)
        holder.marker.setBackgroundColor(if (isActive) palette.accent else 0x00000000)
        holder.textView.setTextColor(palette.textPrimary)
        holder.textView.typeface = font.typeface

        if (token != null && token.paragraphIndex == position && token.charStart < token.charEnd && token.charEnd <= para.length) {
            val spannable = SpannableString(para)
            spannable.setSpan(
                ForegroundColorSpan(palette.accent),
                token.charStart,
                token.charEnd,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
            spannable.setSpan(
                StyleSpan(Typeface.BOLD),
                token.charStart,
                token.charEnd,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
            holder.textView.text = spannable
        } else {
            holder.textView.text = para
        }

        return row
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()

    private class ViewHolder(
        val marker: View,
        val textView: TextView,
    )
}
