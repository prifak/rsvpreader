package dev.rsvp.reader

import android.content.Context

data class ReaderSettings(
    val wpm: Int = 450,
    val theme: ReaderTheme = ReaderTheme.AMOLED,
    val accent: AccentPreset = AccentPreset.RED,
    val font: FontPreset = FontPreset.SANS,
    val fontSizeSp: Float = 38f,
    val guideStyle: GuideStyle = GuideStyle.LINES_AND_TICKS,
    val hideHudOnPlay: Boolean = true,
    val immersiveOnPlay: Boolean = true,
)

class ReaderPrefs(
    context: Context,
) {
    private val prefs = context.applicationContext.getSharedPreferences("rsvp_prefs", Context.MODE_PRIVATE)

    var lastBookId: String?
        get() = prefs.getString(KEY_LAST_BOOK_ID, null)
        set(value) = prefs.edit().putString(KEY_LAST_BOOK_ID, value).apply()

    fun load(): ReaderSettings =
        ReaderSettings(
            wpm = prefs.getInt(KEY_WPM, 450).coerceIn(100, 1200),
            theme =
                ReaderTheme.entries.getOrElse(
                    prefs.getInt(KEY_THEME, ReaderTheme.AMOLED.ordinal),
                ) { ReaderTheme.AMOLED },
            accent =
                AccentPreset.entries.getOrElse(
                    prefs.getInt(KEY_ACCENT, AccentPreset.RED.ordinal),
                ) { AccentPreset.RED },
            font =
                FontPreset.entries.getOrElse(
                    prefs.getInt(KEY_FONT, FontPreset.SANS.ordinal),
                ) { FontPreset.SANS },
            fontSizeSp = prefs.getFloat(KEY_FONT_SIZE, 38f).coerceIn(24f, 54f),
            guideStyle =
                GuideStyle.entries.getOrElse(
                    prefs.getInt(KEY_GUIDE_STYLE, GuideStyle.LINES_AND_TICKS.ordinal),
                ) { GuideStyle.LINES_AND_TICKS },
            hideHudOnPlay = prefs.getBoolean(KEY_HIDE_HUD, true),
            immersiveOnPlay = prefs.getBoolean(KEY_IMMERSIVE, true),
        )

    fun save(settings: ReaderSettings) {
        prefs
            .edit()
            .putInt(KEY_WPM, settings.wpm)
            .putInt(KEY_THEME, settings.theme.ordinal)
            .putInt(KEY_ACCENT, settings.accent.ordinal)
            .putInt(KEY_FONT, settings.font.ordinal)
            .putFloat(KEY_FONT_SIZE, settings.fontSizeSp)
            .putInt(KEY_GUIDE_STYLE, settings.guideStyle.ordinal)
            .putBoolean(KEY_HIDE_HUD, settings.hideHudOnPlay)
            .putBoolean(KEY_IMMERSIVE, settings.immersiveOnPlay)
            .apply()
    }

    private companion object {
        const val KEY_WPM = "wpm"
        const val KEY_THEME = "theme"
        const val KEY_ACCENT = "accent"
        const val KEY_FONT = "font_family"
        const val KEY_FONT_SIZE = "font_size_sp"
        const val KEY_GUIDE_STYLE = "guide_style"
        const val KEY_HIDE_HUD = "hide_hud_on_play"
        const val KEY_IMMERSIVE = "immersive_on_play"
        const val KEY_LAST_BOOK_ID = "last_book_id"
    }
}
