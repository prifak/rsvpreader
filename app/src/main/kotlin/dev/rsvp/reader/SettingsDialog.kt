package dev.rsvp.reader

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

object SettingsDialog {
    private const val MIN_FONT_SP = 24
    private const val MAX_FONT_SP = 54

    fun show(
        context: Context,
        initial: ReaderSettings,
        paletteProvider: () -> ThemePalette,
        onChanged: (ReaderSettings) -> Unit,
    ) {
        var current = initial
        val initialPalette = paletteProvider()

        fun dp(v: Int): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()

        val container =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(12), dp(20), dp(8))
            }

        val chipUpdaters = ArrayList<() -> Unit>()

        fun refreshChips() {
            for (update in chipUpdaters) update()
        }

        fun notifyUpdate(next: ReaderSettings) {
            current = next
            onChanged(next)
            refreshChips()
        }

        fun addSectionTitle(label: String): TextView {
            val tv =
                TextView(context).apply {
                    text = label
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    setPadding(0, dp(12), 0, dp(6))
                    setTextColor(initialPalette.textSecondary)
                }
            container.addView(tv)
            return tv
        }

        fun <T> addChipRow(
            options: List<T>,
            labelOf: (T) -> String,
            currentOf: () -> T,
            onSelect: (T) -> Unit,
        ) {
            val row =
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
            val buttons = ArrayList<Pair<T, Button>>()
            for (i in options.indices) {
                val opt = options[i]
                val btn =
                    Button(context).apply {
                        text = labelOf(opt)
                        layoutParams =
                            LinearLayout
                                .LayoutParams(
                                    0,
                                    LinearLayout.LayoutParams.WRAP_CONTENT,
                                    1f,
                                ).apply {
                                    if (i < options.lastIndex) rightMargin = dp(6)
                                }
                        setOnClickListener { onSelect(opt) }
                    }
                buttons.add(opt to btn)
                row.addView(btn)
            }
            chipUpdaters.add {
                val pal = paletteProvider()
                val selected = currentOf()
                for ((opt, btn) in buttons) {
                    UiKit.stylePillButton(btn, pal, prominent = (opt == selected), compact = true)
                }
            }
            container.addView(row)
        }

        addSectionTitle(context.getString(R.string.settings_theme))
        addChipRow(
            options = ReaderTheme.entries,
            labelOf = { context.getString(it.labelRes) },
            currentOf = { current.theme },
            onSelect = { notifyUpdate(current.copy(theme = it)) },
        )

        addSectionTitle(context.getString(R.string.settings_accent))
        val accents =
            if (Build.VERSION.SDK_INT >= 31) {
                listOf(AccentPreset.RED, AccentPreset.DYNAMIC, AccentPreset.AMBER, AccentPreset.CYAN, AccentPreset.GREEN)
            } else {
                listOf(AccentPreset.RED, AccentPreset.AMBER, AccentPreset.CYAN, AccentPreset.GREEN)
            }
        addChipRow(
            options = accents.take(3),
            labelOf = { context.getString(it.labelRes) },
            currentOf = { current.accent },
            onSelect = { notifyUpdate(current.copy(accent = it)) },
        )
        val secondRow = accents.drop(3)
        if (secondRow.isNotEmpty()) {
            container.addView(
                View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(1, dp(6))
                },
            )
            addChipRow(
                options = secondRow,
                labelOf = { context.getString(it.labelRes) },
                currentOf = { current.accent },
                onSelect = { notifyUpdate(current.copy(accent = it)) },
            )
        }

        addSectionTitle(context.getString(R.string.settings_font))
        addChipRow(
            options = FontPreset.entries,
            labelOf = { context.getString(it.labelRes) },
            currentOf = { current.font },
            onSelect = { notifyUpdate(current.copy(font = it)) },
        )

        val sizeLabel = addSectionTitle(context.getString(R.string.settings_font_size, current.fontSizeSp.toInt()))
        val sizeSeek =
            SeekBar(context).apply {
                max = MAX_FONT_SP - MIN_FONT_SP
                progress = (current.fontSizeSp.toInt() - MIN_FONT_SP).coerceIn(0, MAX_FONT_SP - MIN_FONT_SP)
                setOnSeekBarChangeListener(
                    object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(
                            seekBar: SeekBar?,
                            progress: Int,
                            fromUser: Boolean,
                        ) {
                            val spVal = (MIN_FONT_SP + progress).toFloat()
                            sizeLabel.text = context.getString(R.string.settings_font_size, spVal.toInt())
                            if (fromUser) {
                                notifyUpdate(current.copy(fontSizeSp = spVal))
                            }
                        }

                        override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

                        override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
                    },
                )
            }
        container.addView(sizeSeek)

        addSectionTitle(context.getString(R.string.settings_guides))
        addChipRow(
            options = GuideStyle.entries,
            labelOf = { context.getString(it.labelRes) },
            currentOf = { current.guideStyle },
            onSelect = { notifyUpdate(current.copy(guideStyle = it)) },
        )

        addSectionTitle(context.getString(R.string.settings_reading))
        val hideHudSwitch =
            Switch(context).apply {
                text = context.getString(R.string.settings_hide_hud)
                isChecked = current.hideHudOnPlay
                setPadding(0, dp(6), 0, dp(6))
                setOnCheckedChangeListener { _, checked ->
                    notifyUpdate(current.copy(hideHudOnPlay = checked))
                }
            }
        val immersiveSwitch =
            Switch(context).apply {
                text = context.getString(R.string.settings_immersive)
                isChecked = current.immersiveOnPlay
                setPadding(0, dp(6), 0, dp(6))
                setOnCheckedChangeListener { _, checked ->
                    notifyUpdate(current.copy(immersiveOnPlay = checked))
                }
            }
        container.addView(hideHudSwitch)
        container.addView(immersiveSwitch)

        refreshChips()

        val scroll = ScrollView(context).apply { addView(container) }
        UiKit
            .alertDialogBuilder(context, initialPalette)
            .setTitle(R.string.settings_title)
            .setView(scroll)
            .setPositiveButton(R.string.btn_done, null)
            .show()
    }
}
