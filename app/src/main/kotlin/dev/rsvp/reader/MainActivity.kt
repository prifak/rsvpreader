package dev.rsvp.reader

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val engine = RsvpEngine()
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private lateinit var store: BookStore
    private lateinit var prefs: ReaderPrefs

    private lateinit var root: FrameLayout
    private lateinit var topBar: LinearLayout
    private lateinit var booksBtn: IconPillButton
    private lateinit var themeBtn: IconPillButton
    private lateinit var settingsBtn: IconPillButton
    private lateinit var titleText: TextView
    private lateinit var statusText: TextView
    private lateinit var rsvpView: RsvpView
    private lateinit var textListView: ListView
    private lateinit var paragraphAdapter: ParagraphAdapter

    private lateinit var rsvpControls: LinearLayout
    private lateinit var textModeBtn: Button
    private lateinit var minusBtn: Button
    private lateinit var playButton: Button
    private lateinit var plusBtn: Button

    private lateinit var textControls: LinearLayout
    private lateinit var backToRsvpBtn: Button
    private lateinit var startFromHereBtn: Button

    private var settings = ReaderSettings()
    private lateinit var palette: ThemePalette

    private var insetLeft = 0
    private var insetTop = 0
    private var insetRight = 0
    private var insetBottom = 0

    private var currentBook: BookRecord? = null
    private var isTextMode = false
    private var isLoading = false
    private var hudVisible = true
    private var immersiveActive = false
    private var loadGeneration = 0
    private var backCallback: Any? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        store = BookStore(this)
        prefs = ReaderPrefs(this)
        settings = prefs.load()
        engine.wpm = settings.wpm

        buildUi()
        setContentView(root)
        applyBarInsets()
        applyAppearance()
        restoreLastBookOrSample()
    }

    private fun buildUi() {
        root = FrameLayout(this)

        rsvpView =
            RsvpView(this, engine).apply {
                setOnClickListener {
                    togglePlaybackFromUi()
                }
                onStateChanged = { updateHud() }
            }
        root
            .addView(
                rsvpView,
                matchParentParams(),
            )

        paragraphAdapter =
            ParagraphAdapter(this, engine)
        textListView =
            ListView(this).apply {
                visibility = View.GONE
                divider = null
                dividerHeight = 0
                isFastScrollEnabled = true
                clipToPadding = false
                adapter = paragraphAdapter
                setOnItemClickListener {
                    _,
                    _,
                    position,
                    _,
                    ->
                    engine.seekToParagraph(position)
                    saveCurrentProgress()
                    paragraphAdapter
                        .notifyDataSetChanged()
                    updateHud()
                }
            }
        root
            .addView(
                textListView,
                matchParentParams(),
            )

        buildTopBar()
        buildBottomBars()
        setupInsetsListener()
    }

    private fun buildTopBar() {
        topBar =
            LinearLayout(this).apply {
                orientation =
                    LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

        val iconSize = dp(40)
        booksBtn =
            IconPillButton(this, UiIcon.BOOKS).apply {
                contentDescription =
                    getString(R.string.cd_library)
                layoutParams =
                    LinearLayout.LayoutParams(
                        iconSize,
                        iconSize,
                    )
                setOnClickListener { openLibrary() }
            }

        val infoCol =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(10), 0, dp(10), 0)
                layoutParams =
                    LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f,
                    )
            }
        titleText =
            TextView(this).apply {
                textSize = 14f
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                typeface = Typeface.DEFAULT_BOLD
            }
        statusText =
            TextView(this).apply {
                textSize = 12f
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
        infoCol.addView(titleText)
        infoCol.addView(statusText)

        themeBtn =
            IconPillButton(this, UiIcon.THEME).apply {
                contentDescription =
                    getString(
                        R.string.cd_switch_theme,
                    )
                layoutParams =
                    LinearLayout
                        .LayoutParams(
                            iconSize,
                            iconSize,
                        ).apply {
                            rightMargin = dp(8)
                        }
                setOnClickListener {
                    val themes = ReaderTheme.entries
                    val next =
                        themes[
                            (
                                settings.theme.ordinal +
                                    1
                            ) %
                                themes.size,
                        ]
                    updateSettings(
                        settings.copy(theme = next),
                    )
                }
            }

        settingsBtn =
            IconPillButton(
                this,
                UiIcon.SETTINGS,
            ).apply {
                contentDescription =
                    getString(R.string.cd_settings)
                layoutParams =
                    LinearLayout.LayoutParams(
                        iconSize,
                        iconSize,
                    )
                setOnClickListener {
                    openSettings()
                }
            }

        topBar.addView(booksBtn)
        topBar.addView(infoCol)
        topBar.addView(themeBtn)
        topBar.addView(settingsBtn)

        root.addView(
            topBar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP,
            ),
        )
    }

    private fun buildBottomBars() {
        rsvpControls =
            LinearLayout(this).apply {
                orientation =
                    LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
        textModeBtn =
            Button(this).apply {
                text = getString(R.string.btn_text)
                layoutParams =
                    pillParams(rightMarginDp = 8)
                setOnClickListener {
                    if (!isLoading) enterTextMode()
                }
            }
        minusBtn =
            Button(this).apply {
                text = "−50"
                layoutParams =
                    pillParams(rightMarginDp = 8)
                setOnClickListener {
                    changeWpm(-50)
                }
            }
        playButton =
            Button(this).apply {
                layoutParams =
                    pillParams(
                        rightMarginDp = 8,
                        minWidthDp = 96,
                    )
                setOnClickListener {
                    togglePlaybackFromUi()
                }
            }
        plusBtn =
            Button(this).apply {
                text = "+50"
                layoutParams = pillParams()
                setOnClickListener { changeWpm(50) }
            }
        rsvpControls.addView(textModeBtn)
        rsvpControls.addView(minusBtn)
        rsvpControls.addView(playButton)
        rsvpControls.addView(plusBtn)

        root.addView(
            rsvpControls,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            ),
        )

        textControls =
            LinearLayout(this).apply {
                orientation =
                    LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                visibility = View.GONE
            }
        backToRsvpBtn =
            Button(this).apply {
                text = getString(R.string.btn_back)
                layoutParams =
                    pillParams(rightMarginDp = 12)
                setOnClickListener {
                    exitTextMode(
                        startPlayback = false,
                    )
                }
            }
        startFromHereBtn =
            Button(this).apply {
                text =
                    getString(
                        R.string.btn_start_here,
                    )
                layoutParams = pillParams()
                setOnClickListener {
                    exitTextMode(
                        startPlayback = true,
                    )
                }
            }
        textControls.addView(backToRsvpBtn)
        textControls.addView(startFromHereBtn)

        root.addView(
            textControls,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            ),
        )
    }

    private fun setupInsetsListener() {
        root.setOnApplyWindowInsetsListener {
            _,
            insets,
            ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars =
                    insets
                        .getInsetsIgnoringVisibility(
                            WindowInsets.Type
                                .systemBars(),
                        )
                insetLeft = bars.left
                insetTop = bars.top
                insetRight = bars.right
                insetBottom = bars.bottom
            } else {
                @Suppress("DEPRECATION")
                val t =
                    insets.systemWindowInsetTop

                @Suppress("DEPRECATION")
                val b =
                    insets.systemWindowInsetBottom

                @Suppress("DEPRECATION")
                val l =
                    insets.systemWindowInsetLeft

                @Suppress("DEPRECATION")
                val r =
                    insets.systemWindowInsetRight
                if (t > 0 || b > 0 ||
                    (
                        insetTop == 0 &&
                            insetBottom == 0
                    )
                ) {
                    insetLeft = l
                    insetTop = t
                    insetRight = r
                    insetBottom = b
                }
            }
            applyBarInsets()
            insets
        }
    }

    // ==================== Настройки и оформление ====================

    private fun updateSettings(next: ReaderSettings) {
        settings = next
        engine.wpm = next.wpm
        prefs.save(next)
        applyAppearance()
    }

    private fun openSettings() {
        rsvpView.stopLoop()
        saveCurrentProgress()
        SettingsDialog.show(
            context = this,
            initial = settings,
            paletteProvider = { palette },
            onChanged = { updateSettings(it) },
        )
    }

    private fun applyBarInsets() {
        topBar
            .setPadding(
                insetLeft + dp(12),
                insetTop + dp(10),
                insetRight + dp(12),
                dp(10),
            )
        rsvpControls
            .setPadding(
                insetLeft + dp(12),
                dp(10),
                insetRight + dp(12),
                insetBottom + dp(18),
            )
        textControls
            .setPadding(
                insetLeft + dp(12),
                dp(10),
                insetRight + dp(12),
                insetBottom + dp(18),
            )
        textListView
            .setPadding(
                insetLeft,
                insetTop + dp(68),
                insetRight,
                insetBottom + dp(82),
            )
    }

    private fun applyAppearance() {
        palette =
            UiTheme.resolve(
                this,
                settings.theme,
                settings.accent,
            )

        root.setBackgroundColor(palette.bg)
        textListView
            .setBackgroundColor(palette.bg)
        rsvpView
            .applyAppearance(
                palette,
                settings.font,
                settings.fontSizeSp,
                settings.guideStyle,
            )
        paragraphAdapter
            .updateStyle(palette, settings.font)

        booksBtn.applyPalette(palette)
        themeBtn.applyPalette(palette)
        settingsBtn.applyPalette(palette)

        titleText
            .setTextColor(palette.textPrimary)
        statusText
            .setTextColor(palette.textSecondary)

        UiKit
            .stylePillButton(
                textModeBtn,
                palette,
            )
        UiKit.stylePillButton(minusBtn, palette)
        UiKit
            .stylePillButton(
                playButton,
                palette,
                prominent = true,
            )
        UiKit.stylePillButton(plusBtn, palette)

        UiKit
            .stylePillButton(
                backToRsvpBtn,
                palette,
            )
        UiKit
            .stylePillButton(
                startFromHereBtn,
                palette,
                prominent = true,
            )

        applySystemBars(palette)
        updateHud()
    }

    @Suppress("DEPRECATION")
    private fun applySystemBars(p: ThemePalette) {
        if (Build.VERSION.SDK_INT < 35) {
            window.statusBarColor = p.bg
            window.navigationBarColor = p.bg
        }

        if (Build.VERSION.SDK_INT >= 30) {
            val mask =
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            val appearance = if (p.isLight) mask else 0
            window.insetsController
                ?.setSystemBarsAppearance(
                    appearance,
                    mask,
                )
        } else if (Build.VERSION.SDK_INT >=
            23
        ) {
            var flags =
                window.decorView.systemUiVisibility
            flags =
                if (p.isLight) {
                    flags or
                        View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                } else {
                    flags and
                        View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
                }
            if (Build.VERSION.SDK_INT >= 26) {
                flags =
                    if (p.isLight) {
                        flags or
                            View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                    } else {
                        flags and
                            View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
                    }
            }
            window.decorView.systemUiVisibility =
                flags
        }
    }

    private fun setHudVisible(visible: Boolean) {
        if (hudVisible == visible) return
        hudVisible = visible
        val targetAlpha = if (visible) 1f else 0f

        for (bar in arrayOf(
            topBar,
            rsvpControls,
        )) {
            bar.animate().cancel()
            if (visible) {
                bar.visibility =
                    View.VISIBLE
            }
            bar
                .animate()
                .alpha(targetAlpha)
                .setDuration(120L)
                .withEndAction {
                    if (!hudVisible &&
                        !isTextMode
                    ) {
                        bar.visibility =
                            View.INVISIBLE
                    }
                }.start()
        }
    }

    @Suppress("DEPRECATION")
    private fun applyImmersiveMode(active: Boolean) {
        if (immersiveActive == active) return
        immersiveActive = active

        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let { controller ->
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (active) {
                    controller
                        .hide(
                            WindowInsets.Type
                                .systemBars(),
                        )
                } else {
                    controller
                        .show(
                            WindowInsets.Type
                                .systemBars(),
                        )
                }
            }
        } else {
            val immersiveFlags =
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            var flags =
                window.decorView.systemUiVisibility
            flags =
                if (active) {
                    flags or immersiveFlags
                } else {
                    flags and
                        immersiveFlags.inv()
                }
            window.decorView.systemUiVisibility =
                flags
        }
    }

    // ==================== Библиотека и загрузка ====================

    private fun restoreLastBookOrSample() {
        val lastId = prefs.lastBookId
        val record =
            lastId?.let { store.getBook(it) }
                ?: store.listBooks().firstOrNull()
        if (record != null) {
            openStoredBook(record)
        } else {
            currentBook = null
            engine
                .loadText(
                    getString(
                        R.string.sample_text,
                    ),
                )
            rsvpView.refresh()
        }
    }

    private fun openLibrary() {
        rsvpView.stopLoop()
        saveCurrentProgress()
        LibraryDialog.show(
            context = this,
            palette = palette,
            books = store.listBooks(),
            activeBookId =
                currentBook
                    ?.id,
            onSelectBook = {
                openStoredBook(
                    it,
                )
            },
            onOpenFile = {
                launchFilePicker()
            },
            onDeleteBook = {
                deleteBook(it)
            },
        )
    }

    private fun deleteBook(target: BookRecord) {
        if (currentBook?.id == target.id) {
            engine.close()
            currentBook = null
        }
        store.deleteBook(target.id)
        if (prefs.lastBookId == target.id) {
            prefs.lastBookId = null
        }
        if (currentBook == null) {
            restoreLastBookOrSample()
        }
        Toast
            .makeText(
                this,
                getString(
                    R.string.toast_deleted,
                    target.title,
                ),
                Toast.LENGTH_SHORT,
            ).show()
    }

    @Suppress("DEPRECATION")
    private fun launchFilePicker() {
        val intent =
            Intent(Intent.ACTION_OPEN_DOCUMENT)
                .apply {
                    addCategory(
                        Intent.CATEGORY_OPENABLE,
                    )
                    type = "*/*"
                }
        startActivityForResult(
            intent,
            REQ_OPEN_BOOK,
        )
    }

    @Deprecated(
        "Native Activity result API for zero-dependency minSdk 21",
    )
    @Suppress("DEPRECATION")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ) {
        super
            .onActivityResult(
                requestCode,
                resultCode,
                data,
            )
        if (requestCode == REQ_OPEN_BOOK &&
            resultCode == RESULT_OK
        ) {
            val uri = data?.data ?: return
            importBookFromUri(uri)
        }
    }

    private fun importBookFromUri(uri: Uri) {
        rsvpView.stopLoop()
        saveCurrentProgress()

        val gen = ++loadGeneration
        isLoading = true
        updateHud()

        ioExecutor.execute {
            try {
                val parsed =
                    BookParser
                        .parseUri(this, uri)
                val record =
                    store.importBook(parsed)
                val source =
                    store.openBookSourceFast(
                        record.id,
                    )
                        ?: throw IllegalStateException(
                            getString(
                                R.string.err_index_open,
                            ),
                        )
                prefs.lastBookId = record.id

                runOnUiThread {
                    if (gen != loadGeneration ||
                        isFinishing
                    ) {
                        source.close()
                        return@runOnUiThread
                    }
                    applyLoadedBook(
                        record,
                        source,
                    )
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (gen != loadGeneration ||
                        isFinishing
                    ) {
                        return@runOnUiThread
                    }
                    isLoading = false
                    updateHud()
                    val reason =
                        e.message
                            ?: getString(
                                R.string.err_unknown_format,
                            )
                    Toast
                        .makeText(
                            this,
                            getString(
                                R.string.toast_open_error,
                                reason,
                            ),
                            Toast.LENGTH_LONG,
                        ).show()
                }
            }
        }
    }

    private fun openStoredBook(record: BookRecord) {
        rsvpView.stopLoop()
        if (currentBook !=
            null
        ) {
            saveCurrentProgress()
        }

        val gen = ++loadGeneration

        val fastSource =
            store
                .openBookSourceFast(
                    record.id,
                )
        if (fastSource != null) {
            prefs.lastBookId = record.id
            applyLoadedBook(
                record
                    .copy(
                        totalTokens = fastSource.totalWords,
                    ),
                fastSource,
            )
            return
        }

        isLoading = true
        updateHud()

        ioExecutor.execute {
            val source =
                try {
                    store
                        .openOrBuildBookSource(
                            record.id,
                        )
                } catch (_: Exception) {
                    null
                }

            if (source == null) {
                runOnUiThread {
                    if (gen !=
                        loadGeneration ||
                        isFinishing
                    ) {
                        return@runOnUiThread
                    }
                    isLoading = false
                    store
                        .deleteBook(
                            record.id,
                        )
                    if (prefs.lastBookId ==
                        record.id
                    ) {
                        prefs.lastBookId =
                            null
                    }
                    Toast
                        .makeText(
                            this,
                            R.string.toast_cache_missing,
                            Toast.LENGTH_LONG,
                        ).show()
                    restoreLastBookOrSample()
                }
                return@execute
            }

            prefs.lastBookId = record.id

            runOnUiThread {
                if (gen != loadGeneration ||
                    isFinishing
                ) {
                    source.close()
                    return@runOnUiThread
                }
                applyLoadedBook(
                    record
                        .copy(
                            totalTokens = source.totalWords,
                        ),
                    source,
                )
            }
        }
    }

    private fun applyLoadedBook(
        record: BookRecord,
        source: ParagraphSource,
    ) {
        isLoading = false
        currentBook = record

        if (record.paragraphIndex >= 0) {
            engine
                .loadSource(
                    source,
                    record.paragraphIndex,
                    record.tokenInParagraph,
                )
        } else {
            engine.loadSource(source, 0, 0)
            if (record.tokenIndex >
                0
            ) {
                engine
                    .seekToApproxWordIndex(
                        record.tokenIndex,
                    )
            }
            saveCurrentProgress()
        }

        paragraphAdapter.notifyDataSetChanged()
        if (isTextMode) {
            textListView
                .setSelectionFromTop(
                    engine.currentParagraphIndex,
                    dp(88),
                )
        }
        rsvpView.refresh()
    }

    private fun saveCurrentProgress() {
        val book = currentBook ?: return
        if (engine.isEmpty) return

        val pIdx =
            engine.currentParagraphIndex
        val tIdx =
            engine.currentTokenInParagraph
        val wordIdx = engine.globalWordIndex
        val total = engine.totalWords

        currentBook =
            book.copy(
                tokenIndex = wordIdx,
                totalTokens = total,
                paragraphIndex = pIdx,
                tokenInParagraph = tIdx,
            )
        ioExecutor.execute {
            store
                .updateProgress(
                    book.id,
                    pIdx,
                    tIdx,
                    wordIdx,
                    total,
                )
        }
    }

    // ==================== Воспроизведение и режим текста ====================

    private fun togglePlaybackFromUi() {
        if (isLoading) return
        val wasPlaying = engine.isPlaying
        rsvpView.togglePlayback()
        if (wasPlaying) saveCurrentProgress()
    }

    private fun enterTextMode() {
        if (isTextMode) return
        rsvpView.stopLoop()
        saveCurrentProgress()
        isTextMode = true

        applyImmersiveMode(false)
        setHudVisible(true)
        topBar.alpha = 1f
        topBar.visibility = View.VISIBLE

        rsvpView.visibility = View.GONE
        rsvpControls.visibility = View.GONE
        textListView.visibility =
            View.VISIBLE
        textControls.visibility =
            View.VISIBLE

        paragraphAdapter
            .notifyDataSetChanged()
        textListView
            .setSelectionFromTop(
                engine.currentParagraphIndex,
                dp(88),
            )

        registerTextModeBackHandler()
        updateHud()
    }

    private fun exitTextMode(startPlayback: Boolean) {
        if (!isTextMode) return
        isTextMode = false

        textListView.visibility = View.GONE
        textControls.visibility = View.GONE
        rsvpView.visibility = View.VISIBLE
        rsvpControls.visibility =
            View.VISIBLE
        rsvpControls.alpha = 1f

        unregisterTextModeBackHandler()
        saveCurrentProgress()

        if (startPlayback) {
            rsvpView
                .startLoop()
        } else {
            rsvpView.refresh()
        }
    }

    private fun registerTextModeBackHandler() {
        if (Build.VERSION.SDK_INT >= 33 &&
            backCallback == null
        ) {
            val cb =
                OnBackInvokedCallback {
                    exitTextMode(
                        startPlayback = false,
                    )
                }
            onBackInvokedDispatcher
                .registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    cb,
                )
            backCallback = cb
        }
    }

    private fun unregisterTextModeBackHandler() {
        if (Build.VERSION.SDK_INT >= 33) {
            (backCallback as? OnBackInvokedCallback)
                ?.let {
                    onBackInvokedDispatcher
                        .unregisterOnBackInvokedCallback(
                            it,
                        )
                }
            backCallback = null
        }
    }

    @Deprecated("Fallback for API < 33")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (isTextMode) {
            exitTextMode(
                startPlayback = false,
            )
        } else {
            super.onBackPressed()
        }
    }

    override fun onPause() {
        super.onPause()
        rsvpView.stopLoop()
        saveCurrentProgress()
    }

    override fun onDestroy() {
        unregisterTextModeBackHandler()
        engine.close()
        ioExecutor.execute { store.close() }
        ioExecutor.shutdown()
        super.onDestroy()
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent?,
    ): Boolean {
        if (isTextMode) {
            return super
                .onKeyDown(keyCode, event)
        }
        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> {
                changeWpm(50)
                true
            }

            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                changeWpm(-50)
                true
            }

            else -> {
                super
                    .onKeyDown(
                        keyCode,
                        event,
                    )
            }
        }
    }

    private fun changeWpm(delta: Int) {
        engine.wpm += delta
        settings =
            settings.copy(wpm = engine.wpm)
        prefs.save(settings)
        updateHud()
    }

    private fun updateHud() {
        val playing = engine.isPlaying

        topBar
            .setBackgroundColor(
                if (isTextMode) palette.bg else 0x00000000,
            )
        textControls
            .setBackgroundColor(palette.bg)

        titleText.text =
            currentBook?.title
                ?: getString(
                    R.string.demo_title,
                )
        statusText.text =
            if (isLoading) {
                getString(R.string.status_indexing)
            } else {
                val curPara =
                    engine.currentParagraphIndex + 1
                val eta =
                    formatEta(
                        engine
                            .estimatedRemainingSeconds(),
                    )
                "${engine.wpm} WPM • $curPara/${engine.paragraphCount} • ${engine.progressPercent}% • ~$eta"
            }

        playButton.isEnabled = !isLoading
        playButton.text =
            getString(
                if (playing) R.string.btn_pause else R.string.btn_start,
            )

        if (!isTextMode) {
            setHudVisible(
                !(
                    playing &&
                        settings.hideHudOnPlay
                ),
            )
            applyImmersiveMode(
                playing &&
                    settings.immersiveOnPlay,
            )
        } else {
            paragraphAdapter
                .notifyDataSetChanged()
        }

        if (playing) {
            window
                .addFlags(
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                )
        } else {
            window
                .clearFlags(
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                )
        }
    }

    private fun matchParentParams() =
        FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        )

    private fun pillParams(
        rightMarginDp: Int = 0,
        minWidthDp: Int = 0,
    ): LinearLayout.LayoutParams =
        LinearLayout
            .LayoutParams(
                if (minWidthDp > 0) dp(minWidthDp) else LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                if (rightMarginDp > 0) rightMargin = dp(rightMarginDp)
            }

    private fun formatEta(seconds: Int): String =
        when {
            seconds < 60 -> {
                getString(
                    R.string.eta_sec,
                    seconds,
                )
            }

            seconds < 3600 -> {
                getString(
                    R.string.eta_min,
                    seconds / 60,
                )
            }

            else -> {
                getString(
                    R.string.eta_hour_min,
                    seconds / 3600,
                    (seconds % 3600) / 60,
                )
            }
        }

    private fun dp(v: Int): Int =
        TypedValue
            .applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                v.toFloat(),
                resources.displayMetrics,
            ).toInt()

    companion object {
        private const val REQ_OPEN_BOOK = 1001
    }
}
