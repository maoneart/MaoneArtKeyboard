package com.maoneart.ioskeyboard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.ExtractEditText
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.maoneart.ioskeyboard.audio.AudioHapticManager
import com.maoneart.ioskeyboard.clipboard.ClipboardHistoryManager
import com.maoneart.ioskeyboard.correction.SmartCorrectionEngine
import com.maoneart.ioskeyboard.fonts.FancyFontManager
import com.maoneart.ioskeyboard.keyboard.KeyboardLayout
import com.maoneart.ioskeyboard.preferences.KeyboardPreferences
import com.maoneart.ioskeyboard.settings.SettingsActivity
import com.maoneart.ioskeyboard.translate.LiveTranslateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

class IosInputMethodService : InputMethodService() {

    private enum class Mode {
        QWERTY,
        NUMPAD,
        SYMBOLS_123,
        SYMBOLS_MORE,
        EMOJI,
        CLIPBOARD,
        APP_SHORTCUTS,
        APP_PICKER,
        TEXT_EDIT,
        SNIPPETS,
        AI_ASSISTANT,
        KAOMOJI
    }

    private lateinit var prefs: KeyboardPreferences
    private lateinit var audioHaptic: AudioHapticManager
    private lateinit var correctionEngine: SmartCorrectionEngine
    private lateinit var translateManager: LiveTranslateManager
    private lateinit var clipboardManager: ClipboardHistoryManager
    private lateinit var stickerManager: com.maoneart.ioskeyboard.sticker.StickerManager
    private lateinit var layoutEngine: KeyboardLayout
    private lateinit var textReplacementManager: com.maoneart.ioskeyboard.shortcut.TextReplacementManager
    private lateinit var snippetManager: com.maoneart.ioskeyboard.shortcut.QuickSnippetManager
    private lateinit var aiAssistantManager: com.maoneart.ioskeyboard.ai.AiAssistantManager
    private lateinit var kaomojiManager: com.maoneart.ioskeyboard.emoji.KaomojiManager
    private lateinit var voiceDictationManager: com.maoneart.ioskeyboard.dictation.VoiceDictationManager
    private lateinit var quickPathEngine: com.maoneart.ioskeyboard.keyboard.swipe.QuickPathEngine

    // AI Assistant Context Snapshot & Custom Prompt State
    private var aiSourceText: String = ""
    private var aiTargetMode: String = "none" // "selection", "translate", "field", "clipboard", "none"
    private var aiFieldBeforeLen: Int = 0
    private var aiFieldAfterLen: Int = 0
    private var aiCustomPrompt: String = ""
    private var isAiPromptPanelMode: Boolean = false
    private var autoRunAiCustomPrompt: Boolean = false
    private var aiPreserveContextOnce: Boolean = false
    private var aiJob: Job? = null

    private var currentMode = Mode.QWERTY
    private var isShifted = false
    private var isCapsLock = false
    private var lastShiftPressTime: Long = 0
    private var lastSpacePressTime: Long = 0
    private var lastKeyTypingTime: Long = 0
    private var lastCommittedChar: Char = '\u0000'

    // Live Translate Panel State with Movable Interactive Cursor
    private var isTranslatePanelOpen = false
    private val translatePanelBuffer = StringBuilder()
    private var translateCursorPosition = 0
    private val composingWord = StringBuilder()
    private var lastFinishedWord: String = ""
    private val suggestionGeneration = AtomicInteger(0)
    private val serviceScope = CoroutineScope(Dispatchers.Main + Job())
    private val suggestionHandler = Handler(Looper.getMainLooper())
    private var suggestionRunnable: Runnable? = null

    // Apple iOS Live Emoji Search State
    private var isEmojiSearchMode = false
    private val emojiSearchQuery = StringBuilder()

    // Broadcast receiver for Voice Dictation runtime audio permission
    private val dictationPermissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == com.maoneart.ioskeyboard.dictation.DictationPermissionActivity.ACTION_PERMISSION_GRANTED) {
                handleDictationAction()
            }
        }
    }

    // Broadcast receiver for Screenshot / Media runtime permission
    private val screenshotPermissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == com.maoneart.ioskeyboard.clipboard.ScreenshotPermissionActivity.ACTION_PERMISSION_GRANTED) {
                clipboardManager.registerMediaObserverIfAllowed()
                clipboardManager.refreshAsync(fromListener = false, includeScreenshots = true)
                if (currentMode == Mode.CLIPBOARD) {
                    renderCurrentLayout()
                }
            }
        }
    }

    // 0.2ms View-Cache for QWERTY Layout to eliminate view inflation overhead when toggling 123 ⇄ ABC
    private var cachedQwertyView: View? = null
    private var cachedQwertyKeySignature: String = ""

    // View References
    private var rootView: View? = null
    private var keyboardContainer: FrameLayout? = null
    private var oneHandedLeftDock: LinearLayout? = null
    private var oneHandedRightDock: LinearLayout? = null
    private var candidatesRow: LinearLayout? = null

    // Swipe-Backspace Word Delete & Undo State
    private var swipeDeleteWordsCount = 0
    private var swipeDeleteBaseBefore = ""
    private var swipeDeleteSelectedLen = 0
    private var swipeDeleteAnchorEnd = -1
    private var lastDeletedUndoText: String? = null
    private var lastDeletedUndoTimeMs: Long = 0L
    private var candidate1: TextView? = null
    private var candidate2: TextView? = null
    private var candidate3: TextView? = null
    private var badgeLanguage: TextView? = null
    private var btnQuickApps: ImageButton? = null
    private var btnQuickFonts: TextView? = null

    // Fancy Fonts Styler Panel Views
    private var fontsPanel: LinearLayout? = null
    private var layoutFontChips: LinearLayout? = null
    private var btnCloseFontsPanel: TextView? = null
    private var isFontsPanelOpen = false

    // Translate Panel Views
    private var translatePanel: LinearLayout? = null
    private var scrollTranslateLangs: HorizontalScrollView? = null
    private var layoutTranslateLangs: LinearLayout? = null
    private var tvTranslateLangPair: TextView? = null
    private var tvTranslateStatus: TextView? = null
    private var scrollTranslateInput: HorizontalScrollView? = null
    private var tvTranslateInputBox: TextView? = null
    private var btnTranslateSend: TextView? = null
    private var btnCloseTranslate: TextView? = null

    override fun onCreate() {
        try {
            setTheme(R.style.Theme_IosKeyboard)
        } catch (_: Throwable) {}
        super.onCreate()

        try {
            prefs = KeyboardPreferences(this)
            audioHaptic = AudioHapticManager(this, prefs)
            correctionEngine = SmartCorrectionEngine(this)
            translateManager = LiveTranslateManager()
            clipboardManager = ClipboardHistoryManager(this).apply {
                onNewClipCopied = {
                    suggestionHandler.post { updateSuggestions(immediate = true) }
                }
                onClipboardUpdated = {
                    suggestionHandler.post {
                        if (currentMode == Mode.CLIPBOARD) {
                            renderCurrentLayout()
                        }
                        updateSuggestions(immediate = true)
                    }
                }
            }
            stickerManager = com.maoneart.ioskeyboard.sticker.StickerManager(this)
            layoutEngine = KeyboardLayout(this)
            layoutEngine.onTrackpadStateChanged = { isActive ->
                if (isActive) {
                    initTrackpadSession()
                } else {
                    finishTrackpadSession()
                }
            }
            textReplacementManager = com.maoneart.ioskeyboard.shortcut.TextReplacementManager(this)
            snippetManager = com.maoneart.ioskeyboard.shortcut.QuickSnippetManager(prefs)
            aiAssistantManager = com.maoneart.ioskeyboard.ai.AiAssistantManager(prefs)
            kaomojiManager = com.maoneart.ioskeyboard.emoji.KaomojiManager(prefs)
            quickPathEngine = com.maoneart.ioskeyboard.keyboard.swipe.QuickPathEngine(correctionEngine)
            voiceDictationManager = com.maoneart.ioskeyboard.dictation.VoiceDictationManager(
                this,
                onPartialResult = { partial ->
                    candidate2?.text = "🎙️ $partial..."
                },
                onFinalResult = { text ->
                    currentInputConnection?.commitText("$text ", 1)
                    updateSuggestions()
                },
                onStatusChange = { isListening, statusMsg ->
                    layoutEngine.updateDictationVisual(isListening, isDarkMode(), prefs.themeMode)
                    if (isListening) {
                        candidate2?.text = "🎙️ ılı.lıllılı. Mendengarkan..."
                    } else if (statusMsg.isNotEmpty() && statusMsg != "Selesai") {
                        candidate2?.text = statusMsg
                    } else {
                        updateSuggestions()
                    }
                },
                onAudioRmsChanged = { rms ->
                    if (voiceDictationManager.isListening) {
                        val wave = when {
                            rms > 6f -> "🎙️ ılılllıııl"
                            rms > 3f -> "🎙️ ı.lıllılı."
                            rms > 1f -> "🎙️ ılı.lıll."
                            else -> "🎙️ ıl..ıl..."
                        }
                        candidate2?.text = "$wave Mendengarkan..."
                    }
                }
            )

            try {
                val filter = IntentFilter(com.maoneart.ioskeyboard.dictation.DictationPermissionActivity.ACTION_PERMISSION_GRANTED)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    registerReceiver(dictationPermissionReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    registerReceiver(dictationPermissionReceiver, filter)
                }
            } catch (_: Throwable) {}
            try {
                val mediaFilter = IntentFilter(com.maoneart.ioskeyboard.clipboard.ScreenshotPermissionActivity.ACTION_PERMISSION_GRANTED)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    registerReceiver(screenshotPermissionReceiver, mediaFilter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    registerReceiver(screenshotPermissionReceiver, mediaFilter)
                }
            } catch (_: Throwable) {}
        } catch (t: Throwable) {
            Log.e("IosInputMethodService", "Error in onCreate", t)
        }
    }

    override fun onCreateInputView(): View {
        return try {
            val themedContext = ContextThemeWrapper(this, R.style.Theme_IosKeyboard)
            val inflater = LayoutInflater.from(themedContext)
            val view = inflater.inflate(R.layout.keyboard_view, null)
            rootView = view
            audioHaptic.activeRootView = view

            keyboardContainer = view.findViewById(R.id.keyboardContainer)
            oneHandedLeftDock = view.findViewById(R.id.oneHandedLeftDock)
            oneHandedRightDock = view.findViewById(R.id.oneHandedRightDock)
            candidatesRow = view.findViewById(R.id.candidatesRow)
            candidate1 = view.findViewById(R.id.candidate1)
            candidate2 = view.findViewById(R.id.candidate2)
            candidate3 = view.findViewById(R.id.candidate3)
            badgeLanguage = view.findViewById(R.id.badgeLanguage)

            // Setup App Shortcuts Button
            btnQuickApps = view.findViewById<ImageButton>(R.id.btnQuickApps)

            // Setup Fancy Fonts Styler Button & Panel
            btnQuickFonts = view.findViewById<TextView>(R.id.btnQuickFonts)
            fontsPanel = view.findViewById(R.id.fontsPanel)
            layoutFontChips = view.findViewById(R.id.layoutFontChips)
            btnCloseFontsPanel = view.findViewById(R.id.btnCloseFontsPanel)

            btnQuickFonts?.setOnClickListener {
                audioHaptic.playClickSound(it)
                audioHaptic.triggerHapticFeedback(it)
                toggleFontsPanel()
            }
            btnQuickFonts?.setOnLongClickListener {
                audioHaptic.playClickSound(it)
                audioHaptic.triggerHapticFeedback(it)
                switchMode(if (currentMode == Mode.KAOMOJI) Mode.QWERTY else Mode.KAOMOJI)
                true
            }

            btnCloseFontsPanel?.setOnClickListener {
                audioHaptic.playClickSound(it)
                audioHaptic.triggerHapticFeedback(it)
                closeFontsPanel()
            }

            // Setup Translate Panel
            translatePanel = view.findViewById(R.id.translatePanel)
            scrollTranslateLangs = view.findViewById(R.id.scrollTranslateLangs)
            layoutTranslateLangs = view.findViewById(R.id.layoutTranslateLangs)
            tvTranslateLangPair = view.findViewById(R.id.tvTranslateLangPair)
            tvTranslateStatus = view.findViewById(R.id.tvTranslateStatus)
            scrollTranslateInput = view.findViewById(R.id.scrollTranslateInput)
            tvTranslateInputBox = view.findViewById(R.id.tvTranslateInputBox)
            btnTranslateSend = view.findViewById(R.id.btnTranslateSend)
            btnCloseTranslate = view.findViewById(R.id.btnCloseTranslate)

            // Interactive Cursor Touch Listener ("tap to place cursor, drag to scroll")
            var downX = 0f
            var downY = 0f
            var isDragging = false
            val touchSlop = ViewConfiguration.get(this).scaledTouchSlop

            tvTranslateInputBox?.setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                        isDragging = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = Math.abs(event.x - downX)
                        val dy = Math.abs(event.y - downY)
                        if (dx > touchSlop || dy > touchSlop) {
                            isDragging = true
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!isDragging) {
                            val layout = tvTranslateInputBox?.layout
                            if (layout != null && translatePanelBuffer.isNotEmpty()) {
                                val x = event.x - (tvTranslateInputBox?.totalPaddingLeft ?: 0)
                                val y = event.y - (tvTranslateInputBox?.totalPaddingTop ?: 0)
                                val line = layout.getLineForVertical(y.toInt().coerceIn(0, (layout.lineCount - 1).coerceAtLeast(0)))
                                val offset = layout.getOffsetForHorizontal(line, x)
                                translateCursorPosition = offset.coerceIn(0, translatePanelBuffer.length)
                                updateTranslateInputBoxVisual()
                                audioHaptic.triggerHapticFeedback()
                            }
                            v.performClick()
                        }
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        isDragging = false
                        true
                    }
                    else -> false
                }
            }

            val btnQuickTranslate = view.findViewById<ImageButton>(R.id.btnQuickTranslate)
            val btnQuickClipboard = view.findViewById<ImageButton>(R.id.btnQuickClipboard)

            btnQuickApps?.setOnClickListener {
                audioHaptic.playClickSound(it)
                audioHaptic.triggerHapticFeedback(it)
                if (currentMode == Mode.APP_SHORTCUTS) {
                    switchMode(Mode.QWERTY)
                } else {
                    switchMode(Mode.APP_SHORTCUTS)
                }
            }
            btnQuickApps?.setOnLongClickListener {
                audioHaptic.playClickSound(it)
                audioHaptic.triggerHapticFeedback(it)
                switchMode(if (currentMode == Mode.TEXT_EDIT) Mode.QWERTY else Mode.TEXT_EDIT)
                true
            }

            btnQuickTranslate?.setOnClickListener {
                audioHaptic.playClickSound(it)
                audioHaptic.triggerHapticFeedback(it)
                toggleTranslatePanel()
            }
            btnQuickTranslate?.setOnLongClickListener {
                audioHaptic.playClickSound(it)
                audioHaptic.triggerHapticFeedback(it)
                switchMode(if (currentMode == Mode.AI_ASSISTANT) Mode.QWERTY else Mode.AI_ASSISTANT)
                true
            }

            btnQuickClipboard?.setOnClickListener {
                audioHaptic.playClickSound(it)
                audioHaptic.triggerHapticFeedback(it)
                if (currentMode == Mode.CLIPBOARD) {
                    switchMode(Mode.QWERTY)
                } else {
                    switchMode(Mode.CLIPBOARD)
                }
            }
            btnQuickClipboard?.setOnLongClickListener {
                audioHaptic.playClickSound(it)
                audioHaptic.triggerHapticFeedback(it)
                switchMode(if (currentMode == Mode.SNIPPETS) Mode.QWERTY else Mode.SNIPPETS)
                true
            }

            badgeLanguage?.setOnClickListener {
                audioHaptic.playClickSound(it)
                audioHaptic.triggerHapticFeedback(it)
                prefs.activeLanguage = if (prefs.activeLanguage == "id") "en" else "id"
                updateLanguageBadge()
                renderCurrentLayout()
                updateSuggestions()
            }

            candidate1?.setOnClickListener { selectCandidate(candidate1?.text?.toString()) }
            candidate2?.setOnClickListener { selectCandidate(candidate2?.text?.toString()) }
            candidate3?.setOnClickListener { selectCandidate(candidate3?.text?.toString()) }

            tvTranslateLangPair?.setOnClickListener {
                audioHaptic.playClickSound(it)
                audioHaptic.triggerHapticFeedback(it)
                val temp = prefs.translateSourceLang
                prefs.translateSourceLang = prefs.translateTargetLang
                prefs.translateTargetLang = temp
                updateTranslatePanelUI()
            }

            tvTranslateLangPair?.setOnLongClickListener {
                audioHaptic.playClickSound(it)
                audioHaptic.triggerHapticFeedback(it)
                showAllLanguagesDialog()
                true
            }

            btnTranslateSend?.setOnClickListener {
                audioHaptic.playClickSound(it)
                audioHaptic.triggerHapticFeedback(it)
                sendTranslatedSentence()
            }

            btnCloseTranslate?.setOnClickListener {
                audioHaptic.playClickSound(it)
                audioHaptic.triggerHapticFeedback(it)
                closeTranslatePanel()
            }

            updateLanguageBadge()
            updateTranslatePanelUI()
            applyThemeStyling(view)
            adjustLayoutForOrientation(resources.configuration.orientation)
            updateExtractTextTheme()
            renderCurrentLayout()

            view
        } catch (t: Throwable) {
            Log.e("IosInputMethodService", "Error in onCreateInputView", t)
            createFallbackKeyboard()
        }
    }

    private var extractContainer: LinearLayout? = null
    private var extractEditText: ExtractEditText? = null
    private var extractActionButton: Button? = null

    override fun onEvaluateFullscreenMode(): Boolean {
        val config = resources.configuration
        if (config.orientation != Configuration.ORIENTATION_LANDSCAPE) return false
        // Keep Termux/raw terminals non-fullscreen so PTY stays visible
        if (isTerminalOrRawInput()) return false
        // Tablets/large screens have plenty of vertical room in landscape
        if (config.screenHeightDp >= 480) return false
        val info = currentInputEditorInfo
        if (info != null) {
            val noExtract = (info.imeOptions and EditorInfo.IME_FLAG_NO_EXTRACT_UI) != 0 ||
                (info.imeOptions and EditorInfo.IME_FLAG_NO_FULLSCREEN) != 0
            if (noExtract) return false
        }
        // Enable clean iOS extract box in compact phone landscape (e.g. WhatsApp) so typed text stays visible
        return true
    }

    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return true
    }

    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean {
        return true
    }

    override fun updateFullscreenMode() {
        super.updateFullscreenMode()
        setExtractViewShown(isFullscreenMode)
        updateExtractTextTheme()
    }

    override fun onCreateExtractTextView(): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }

        val edit = ExtractEditText(this).apply {
            id = android.R.id.inputExtractEditText
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                .apply { setMargins(0, 0, dp(10), 0) }
            minHeight = dp(76)
            maxLines = 4
            textSize = 18f
            gravity = Gravity.TOP or Gravity.START
            setPadding(dp(14), dp(10), dp(14), dp(10))
            includeFontPadding = false
        }

        val accessories = LinearLayout(this).apply {
            id = android.R.id.inputExtractAccessories
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val actionBtn = Button(this).apply {
            id = android.R.id.inputExtractAction
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(40)
            )
            minWidth = dp(76)
            setPadding(dp(14), 0, dp(14), 0)
            textSize = 13.5f
            isAllCaps = false
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }

        accessories.addView(actionBtn)
        container.addView(edit)
        container.addView(accessories)

        extractContainer = container
        extractEditText = edit
        extractActionButton = actionBtn
        updateExtractTextTheme()
        return container
    }

    private fun updateExtractTextTheme() {
        val container = extractContainer ?: return
        val edit = extractEditText ?: return
        val actionBtn = extractActionButton ?: return

        val isDark = isDarkMode()
        val themeMode = prefs.themeMode
        val isWoody = (themeMode == "woody")
        val isOnePiece = (themeMode == "onepiece")
        val isAvengers = (themeMode == "avengers")
        val isPhoto = (themeMode == "photo")

        val bgOuter = when {
            isAvengers -> Color.parseColor("#0B1410")
            isOnePiece -> Color.parseColor("#1A120B")
            isWoody -> Color.parseColor("#2B1B12")
            isDark || isPhoto -> Color.parseColor("#1C1C1E")
            else -> Color.parseColor("#D1D5DB")
        }
        val boxFill = when {
            isAvengers -> Color.parseColor("#12261D")
            isOnePiece -> Color.parseColor("#2E1F14")
            isWoody -> Color.parseColor("#3E2723")
            isDark || isPhoto -> Color.parseColor("#2C2C2E")
            else -> Color.parseColor("#FFFFFF")
        }
        val boxStroke = when {
            isAvengers -> Color.parseColor("#4D8B68")
            isOnePiece -> Color.parseColor("#8D6E63")
            isWoody -> Color.parseColor("#6D4C41")
            isDark || isPhoto -> Color.parseColor("#48484A")
            else -> Color.parseColor("#CBD5E1")
        }
        val txtColor = when {
            isAvengers -> Color.parseColor("#C9FFD9")
            isDark || isWoody || isOnePiece || isPhoto -> Color.WHITE
            else -> Color.BLACK
        }
        val hintColor = when {
            isAvengers -> Color.parseColor("#7AB894")
            isDark || isWoody || isOnePiece || isPhoto -> Color.parseColor("#AEAEB2")
            else -> Color.parseColor("#64748B")
        }
        val btnColor = when {
            isAvengers -> Color.parseColor("#1B6E46")
            isOnePiece -> Color.parseColor("#D97706")
            isWoody -> Color.parseColor("#8D6E63")
            else -> Color.parseColor("#007AFF")
        }

        container.setBackgroundColor(bgOuter)
        edit.background = GradientDrawable().apply {
            setColor(boxFill)
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), boxStroke)
        }
        edit.setTextColor(txtColor)
        edit.setHintTextColor(hintColor)
        actionBtn.background = GradientDrawable().apply {
            setColor(btnColor)
            cornerRadius = dp(10).toFloat()
        }
        actionBtn.setTextColor(Color.WHITE)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        try {
            cachedQwertyView = null
            cachedQwertyKeySignature = ""
            layoutEngine.resetTrackpadState()
            layoutEngine.resetAllPressedStates()
            layoutEngine.clearHitBoxCache()
            adjustLayoutForOrientation(newConfig.orientation)
            updateFullscreenMode()
            renderCurrentLayout()
            if (!isTerminalOrRawInput()) {
                updateSuggestions()
            }
        } catch (t: Throwable) {
            Log.e("IosInputMethodService", "Error in onConfigurationChanged", t)
        }
    }

    private fun adjustLayoutForOrientation(orientation: Int) {
        try {
            val isLandscape = (orientation == Configuration.ORIENTATION_LANDSCAPE)
            val isTerminalLandscape = isLandscape && isTerminalOrRawInput()
            val toolbar = rootView?.findViewById<LinearLayout>(R.id.topToolbar)
            val container = keyboardContainer

            if (toolbar != null) {
                val tbLp = toolbar.layoutParams
                tbLp.height = dp(when {
                    isTerminalLandscape -> 28
                    isLandscape -> 34
                    else -> 38
                })
                toolbar.layoutParams = tbLp

                val btnSize = dp(when {
                    isTerminalLandscape -> 24
                    isLandscape -> 28
                    else -> 32
                })
                listOf(
                    R.id.btnQuickTranslate,
                    R.id.btnQuickClipboard,
                    R.id.btnQuickApps
                ).forEach { id ->
                    val btn = toolbar.findViewById<ImageButton>(id)
                    btn?.layoutParams?.let { lp ->
                        lp.width = btnSize
                        lp.height = btnSize
                        btn.layoutParams = lp
                    }
                }
            }

            if (container != null) {
                val cLp = container.layoutParams
                val scale = prefs.keyboardHeightScale / 100f
                val numRowBonus = if (prefs.isNumberRowEnabled && !isTerminalLandscape) {
                    if (isLandscape) 26 else 36
                } else 0
                val baseDp = when {
                    isTerminalLandscape -> 124
                    isLandscape -> ((172 * scale).toInt().coerceIn(148, 210) + numRowBonus)
                    else -> ((210 * scale).toInt().coerceIn(176, 266) + numRowBonus)
                }
                cLp.height = dp(baseDp)
                container.layoutParams = cLp
                val padH = dp(if (isLandscape) 6 else 3)
                val padV = dp(if (isTerminalLandscape) 2 else if (isLandscape) 3 else 2)
                container.setPadding(padH, padV, padH, padV)
            }
            applyOneHandedLayout(orientation)
        } catch (_: Throwable) {}
    }

    private fun applyOneHandedLayout(orientation: Int = resources.configuration.orientation) {
        try {
            val leftDock = oneHandedLeftDock ?: return
            val rightDock = oneHandedRightDock ?: return
            val isLandscape = (orientation == Configuration.ORIENTATION_LANDSCAPE)
            val mode = if (isLandscape) "off" else prefs.oneHandedMode

            when (mode) {
                "right" -> {
                    populateOneHandedDock(leftDock, isLeftDock = true)
                    leftDock.visibility = View.VISIBLE
                    rightDock.visibility = View.GONE
                }
                "left" -> {
                    populateOneHandedDock(rightDock, isLeftDock = false)
                    rightDock.visibility = View.VISIBLE
                    leftDock.visibility = View.GONE
                }
                else -> {
                    leftDock.visibility = View.GONE
                    rightDock.visibility = View.GONE
                }
            }
            keyboardContainer?.post { layoutEngine.rebuildHitBoxCache() }
        } catch (_: Throwable) {}
    }

    private fun populateOneHandedDock(dock: LinearLayout, isLeftDock: Boolean) {
        dock.removeAllViews()
        val isDark = isDarkMode()
        val isOnePiece = (prefs.themeMode == "onepiece")
        val isWoody = (prefs.themeMode == "woody")
        val btnBgColor = when {
            isOnePiece -> Color.parseColor("#992A0E06")
            isWoody -> Color.parseColor("#4D1A0E08")
            isDark -> Color.parseColor("#3A3A3C")
            else -> Color.parseColor("#FFFFFF")
        }
        val iconColor = when {
            isOnePiece -> Color.parseColor("#FFE082")
            isWoody -> Color.parseColor("#FFF3E0")
            isDark -> Color.WHITE
            else -> Color.parseColor("#1C1C1E")
        }

        fun addDockBtn(symbol: String, desc: String, onClick: () -> Unit) {
            val btn = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply {
                    setMargins(0, dp(5), 0, dp(5))
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(btnBgColor)
                }
                text = symbol
                setTextColor(iconColor)
                textSize = 16f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                contentDescription = desc
                isClickable = true
                isFocusable = false
                setOnClickListener {
                    audioHaptic.playClickSound(it)
                    audioHaptic.triggerHapticFeedback(it)
                    onClick()
                }
            }
            dock.addView(btn)
        }

        // 1. Expand back to Full Width
        addDockBtn("⛶", "Mode Penuh") {
            prefs.oneHandedMode = "off"
            applyOneHandedLayout()
        }
        // 2. Flip Left <-> Right
        addDockBtn(if (isLeftDock) "◀" else "▶", "Pindah Sisi") {
            prefs.oneHandedMode = if (isLeftDock) "left" else "right"
            applyOneHandedLayout()
        }
        // 3. Quick Height Cycle (Normal 100% -> Lega 112% -> Ringkas 90%)
        addDockBtn("↕", "Ubah Tinggi") {
            val cur = prefs.keyboardHeightScale
            prefs.keyboardHeightScale = when {
                cur < 96 -> 100
                cur < 108 -> 112
                else -> 90
            }
            adjustLayoutForOrientation(resources.configuration.orientation)
        }
    }

    private fun createFallbackKeyboard(): View {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.LTGRAY)
            val tv = TextView(this@IosInputMethodService).apply {
                text = "MaoneArt iOS Keyboard (Safe Mode)"
                setTextColor(Color.BLACK)
                textSize = 16f
                setPadding(20, 20, 20, 20)
            }
            addView(tv)
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        try {
            audioHaptic.activeRootView = rootView
            audioHaptic.refreshAudioState()
            composingWord.clear()
            lastFinishedWord = ""
            lastCommittedChar = '\u0000'
            layoutEngine.resetTrackpadState()
            layoutEngine.resetAllPressedStates()

            // Auto-detect Numeric / Phone / Bank Transfer / PIN input fields vs standard Text fields
            currentMode = if (isNumericOrPhoneField(info)) {
                Mode.NUMPAD
            } else {
                Mode.QWERTY
            }

            // Auto-Close translate panel ONLY when opening a completely new input field (NOT restarting)
            if (!restarting) {
                aiPreserveContextOnce = false
                aiSourceText = ""
                aiTargetMode = "none"
                if (isTranslatePanelOpen) {
                    closeTranslatePanel()
                }
            }

            // Android 10-15 Clipboard Focus Sync: fetch immediately + after window focus settles (120ms & 350ms)
            if (isTerminalOrRawInput()) {
                candidate1?.text = ""
                candidate2?.text = ""
                candidate3?.text = ""
            } else {
                // Non-blocking async clipboard + screenshot sync (ZERO UI thread lag!)
                clipboardManager.refreshAsync(fromListener = false, includeScreenshots = true)
                suggestionHandler.postDelayed({
                    clipboardManager.refreshAsync(fromListener = false, includeScreenshots = false)
                }, 180L)
            }

            adjustLayoutForOrientation(resources.configuration.orientation)
            updateExtractTextTheme()
            if (!isTerminalOrRawInput()) {
                updateSuggestions()
            }
            updateLanguageBadge()
            updateTranslatePanelUI()
            rootView?.let { applyThemeStyling(it) }

            if (!isCapsLock) {
                isShifted = shouldAutoCapitalize()
            }

            renderCurrentLayout()
            layoutEngine.updateShiftState(isShifted || isCapsLock)
            layoutEngine.updateReturnButton(info, themeMode = prefs.themeMode, isDark = isDarkMode())
            layoutEngine.updateShiftButtonVisual(isShifted, isCapsLock, isDarkMode(), prefs.themeMode)

            // Re-verify after Android binds the target field / cursor position
            keyboardContainer?.postDelayed({
                if (!isCapsLock && !isTerminalOrRawInput()) {
                    updateAutoCapitalization()
                }
            }, 60L)
        } catch (t: Throwable) {
            Log.e("IosInputMethodService", "Error onStartInputView", t)
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        try {
            // Always reset mode to QWERTY when keyboard is closed
            currentMode = Mode.QWERTY
            aiJob?.cancel()
            aiPreserveContextOnce = false
            aiSourceText = ""
            aiTargetMode = "none"
            layoutEngine.resetTrackpadState()
            layoutEngine.resetAllPressedStates()
            if (isTranslatePanelOpen) {
                closeTranslatePanel()
            }
            if (isFontsPanelOpen) {
                closeFontsPanel()
            }
            FancyFontManager.currentStyle = FancyFontManager.FancyStyle.NORMAL
            updateQuickFontsButtonVisual()
            if (voiceDictationManager.isListening) {
                voiceDictationManager.stopListening()
                layoutEngine.updateDictationVisual(false, isDarkMode(), prefs.themeMode)
            }
        } catch (_: Throwable) {}
    }

    override fun onWindowShown() {
        super.onWindowShown()
        try {
            audioHaptic.refreshAudioState()
            // Ensure Android 10+ clipboard is captured the exact moment IME window is shown & focused
            if (!isTerminalOrRawInput()) {
                clipboardManager.registerMediaObserverIfAllowed()
                clipboardManager.refreshAsync(fromListener = false, includeScreenshots = true)
                suggestionHandler.postDelayed({
                    clipboardManager.refreshAsync(fromListener = false, includeScreenshots = false)
                }, 180L)
            }
        } catch (_: Throwable) {}
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        try {
            // Always reset mode to QWERTY when keyboard window is hidden
            currentMode = Mode.QWERTY
            aiJob?.cancel()
            layoutEngine.resetTrackpadState()
            layoutEngine.resetAllPressedStates()
            if (isTranslatePanelOpen) {
                closeTranslatePanel()
            }
            if (isFontsPanelOpen) {
                closeFontsPanel()
            }
            FancyFontManager.currentStyle = FancyFontManager.FancyStyle.NORMAL
            updateQuickFontsButtonVisual()
            if (voiceDictationManager.isListening) {
                voiceDictationManager.stopListening()
                layoutEngine.updateDictationVisual(false, isDarkMode(), prefs.themeMode)
            }
        } catch (_: Throwable) {}
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int,
        newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (isTerminalOrRawInput()) return
        val now = System.currentTimeMillis()
        val delta = newSelStart - oldSelStart
        val isRecentTypingForward = (now - lastKeyTypingTime < 180L) &&
            newSelStart == newSelEnd &&
            delta in 1..4 &&
            composingWord.isNotEmpty()
        if (isRecentTypingForward) {
            // Fast two-thumb typing often batches 2-4 characters into one onUpdateSelection callback:
            // never clear composingWord or fire synchronous getTextBeforeCursor IPC during active typing!
            return
        }
        val isSingleForwardStep = (newSelStart == newSelEnd && delta == 1 && composingWord.isNotEmpty())
        // Reset composingWord only when cursor genuinely jumps, selects range, or resets to 0
        if ((newSelStart == 0 && newSelEnd == 0) || newSelStart != newSelEnd || Math.abs(delta) > 1) {
            composingWord.clear()
            lastFinishedWord = ""
            lastCommittedChar = '\u0000'
            updateSuggestions(immediate = false)
        }
        if (!isCapsLock && !isSingleForwardStep) {
            updateAutoCapitalization()
        }
    }

    private fun isDarkMode(): Boolean {
        return try {
            when (prefs.themeMode) {
                "avengers" -> true
                "onepiece" -> true
                "woody" -> true
                "photo" -> true
                "dark" -> true
                "light" -> false
                else -> {
                    val nightModeFlags = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                    nightModeFlags == Configuration.UI_MODE_NIGHT_YES
                }
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun applyThemeStyling(view: View) {
        try {
            val isDark = isDarkMode()
            val isWoody = (prefs.themeMode == "woody")
            val isOnePiece = (prefs.themeMode == "onepiece")
            val isAvengers = (prefs.themeMode == "avengers")
            val isPhoto = (prefs.themeMode == "photo")
            val keyboardRoot = view.findViewById<LinearLayout>(R.id.keyboardRoot)
            val topToolbar = view.findViewById<LinearLayout>(R.id.topToolbar)
            val textColor = when {
                isAvengers -> Color.parseColor("#C2F5D0")
                isOnePiece -> Color.parseColor("#2A1808")
                isWoody -> Color.parseColor("#FFF3E0")
                isDark || isPhoto -> Color.WHITE
                else -> Color.BLACK
            }
            val secondaryText = when {
                isAvengers -> Color.parseColor("#8CCCA0")
                isOnePiece -> Color.parseColor("#FFE082")
                isWoody -> Color.parseColor("#C4A587")
                isDark || isPhoto -> Color.LTGRAY
                else -> Color.DKGRAY
            }
            val iconTint = when {
                isAvengers -> Color.parseColor("#BFF5CE")
                isOnePiece -> Color.parseColor("#FFE082")
                isWoody -> Color.parseColor("#E8D5B5")
                isDark || isPhoto -> Color.WHITE
                else -> Color.BLACK
            }

            val translateBoxTextColor = when {
                isAvengers -> Color.parseColor("#C9FFD9")
                isOnePiece || isWoody -> Color.parseColor("#FFF3E0")
                isDark || isPhoto -> Color.WHITE
                else -> Color.BLACK
            }

            if (isAvengers) {
                val rawBg = ContextCompat.getDrawable(this, R.drawable.avengers_bg)
                keyboardRoot?.background = if (rawBg != null) {
                    com.maoneart.ioskeyboard.theme.CenterCropDrawable(rawBg, verticalBias = 0.25f)
                } else {
                    ContextCompat.getDrawable(this, R.drawable.theme_avengers_bg)
                }
                keyboardRoot?.minimumHeight = 0
                topToolbar?.setBackgroundColor(Color.parseColor("#CC0A1410"))
                translatePanel?.setBackgroundColor(Color.parseColor("#E60D1A14"))
                scrollTranslateInput?.setBackgroundResource(R.drawable.key_bg_avengers)
                btnTranslateSend?.setBackgroundResource(R.drawable.key_bg_avengers_action)
                btnTranslateSend?.setTextColor(Color.parseColor("#C9FFD9"))
                tvTranslateInputBox?.background = null
                tvTranslateInputBox?.setTextColor(translateBoxTextColor)
            } else if (isOnePiece) {
                // Background One Piece asli murni dari gambar sampel (Luffy & Sunny)
                keyboardRoot?.setBackgroundResource(R.drawable.theme_onepiece_bg)
                keyboardRoot?.minimumHeight = 0
                topToolbar?.setBackgroundColor(Color.parseColor("#E6261108"))
                translatePanel?.setBackgroundColor(Color.parseColor("#F02A140A"))
                scrollTranslateInput?.setBackgroundResource(R.drawable.key_bg_onepiece)
                btnTranslateSend?.setBackgroundResource(R.drawable.key_bg_onepiece_action)
                btnTranslateSend?.setTextColor(Color.WHITE)
                tvTranslateInputBox?.background = null
                tvTranslateInputBox?.setTextColor(translateBoxTextColor)
            } else if (isWoody) {
                keyboardRoot?.setBackgroundResource(R.drawable.theme_woody_bg)
                keyboardRoot?.minimumHeight = 0
                topToolbar?.setBackgroundColor(Color.parseColor("#4D1A0E08"))
                translatePanel?.setBackgroundColor(Color.parseColor("#661A0E08"))
                scrollTranslateInput?.setBackgroundResource(R.drawable.key_bg_woody)
                btnTranslateSend?.setBackgroundResource(R.drawable.key_bg_woody_action)
                btnTranslateSend?.setTextColor(Color.WHITE)
                tvTranslateInputBox?.background = null
                tvTranslateInputBox?.setTextColor(translateBoxTextColor)
            } else if (isPhoto) {
                val photoBg = com.maoneart.ioskeyboard.theme.CustomThemeManager.getBackgroundDrawable(
                    this, prefs.customPhotoUpdatedAt, prefs.customPhotoDarkness
                )
                if (photoBg != null) {
                    keyboardRoot?.background = photoBg
                } else {
                    keyboardRoot?.setBackgroundColor(ContextCompat.getColor(this, R.color.ios_bg_dark))
                }
                keyboardRoot?.minimumHeight = 0
                topToolbar?.setBackgroundColor(Color.parseColor("#7312141C"))
                translatePanel?.setBackgroundColor(Color.parseColor("#8C12141C"))
                scrollTranslateInput?.background = com.maoneart.ioskeyboard.theme.CustomThemeManager.createGlassKeyDrawable(
                    this, prefs.customKeyOpacity, isSpecial = false
                )
                btnTranslateSend?.background = com.maoneart.ioskeyboard.theme.CustomThemeManager.createGlassKeyDrawable(
                    this, prefs.customKeyOpacity, isAction = true
                )
                btnTranslateSend?.setTextColor(Color.WHITE)
                tvTranslateInputBox?.background = null
                tvTranslateInputBox?.setTextColor(translateBoxTextColor)
            } else {
                keyboardRoot?.setBackgroundColor(ContextCompat.getColor(this, if (isDark) R.color.ios_bg_dark else R.color.ios_bg_light))
                keyboardRoot?.minimumHeight = 0
                topToolbar?.setBackgroundColor(ContextCompat.getColor(this, if (isDark) R.color.ios_toolbar_dark else R.color.ios_toolbar_light))
                translatePanel?.setBackgroundColor(ContextCompat.getColor(this, if (isDark) R.color.ios_toolbar_dark else R.color.ios_toolbar_light))
                scrollTranslateInput?.background = ContextCompat.getDrawable(
                    this@IosInputMethodService,
                    if (isDark) R.drawable.input_bg_apple_translate_dark else R.drawable.input_bg_apple_translate
                )
                btnTranslateSend?.setBackgroundResource(R.drawable.btn_apple_translate_send)
                btnTranslateSend?.setTextColor(Color.WHITE)
                tvTranslateInputBox?.background = null
                tvTranslateInputBox?.setTextColor(translateBoxTextColor)
            }

            val toolbarCandidateColor = if (isOnePiece) Color.parseColor("#FFE082") else textColor
            val toolbarSecondaryColor = if (isOnePiece) Color.parseColor("#C4A587") else secondaryText
            candidate1?.setTextColor(toolbarSecondaryColor)
            candidate2?.setTextColor(toolbarCandidateColor)
            candidate3?.setTextColor(toolbarSecondaryColor)

            val btnTranslate = view.findViewById<ImageButton>(R.id.btnQuickTranslate)
            val btnClipboard = view.findViewById<ImageButton>(R.id.btnQuickClipboard)
            val btnApps = view.findViewById<ImageButton>(R.id.btnQuickApps)

            val isAppsActive = (currentMode == Mode.APP_SHORTCUTS || currentMode == Mode.APP_PICKER)
            val isClipboardActive = (currentMode == Mode.CLIPBOARD)
            val isTranslateActive = isTranslatePanelOpen || (currentMode == Mode.AI_ASSISTANT)

            btnTranslate?.setColorFilter(if (isTranslateActive) ContextCompat.getColor(this, R.color.ios_blue) else iconTint)
            btnClipboard?.setColorFilter(if (isClipboardActive) ContextCompat.getColor(this, R.color.ios_blue) else iconTint)
            btnApps?.setColorFilter(if (isAppsActive) ContextCompat.getColor(this, R.color.ios_blue) else iconTint)
            badgeLanguage?.setTextColor(iconTint)
            val fontsPanelBg = when {
                isAvengers -> Color.parseColor("#0F241B")
                isOnePiece -> Color.parseColor("#4A2814")
                isWoody -> Color.parseColor("#3B2215")
                isPhoto -> Color.parseColor("#9912141C")
                isDark -> Color.parseColor("#1C1C1E")
                else -> Color.parseColor("#E5E5EA")
            }
            fontsPanel?.setBackgroundColor(fontsPanelBg)
            btnCloseFontsPanel?.setTextColor(if (isAvengers) Color.parseColor("#C2F5D0") else if (isDark || isOnePiece || isWoody || isPhoto) Color.parseColor("#E5E5EA") else Color.parseColor("#3C3C43"))
            updateQuickFontsButtonVisual()
        } catch (_: Throwable) {}
    }

    private fun toggleFontsPanel() {
        isFontsPanelOpen = !isFontsPanelOpen
        if (isFontsPanelOpen) {
            if (isTranslatePanelOpen) {
                closeTranslatePanel()
            }
            fontsPanel?.visibility = View.VISIBLE
            populateFontChips()
        } else {
            fontsPanel?.visibility = View.GONE
        }
        updateQuickFontsButtonVisual()
    }

    private fun closeFontsPanel() {
        isFontsPanelOpen = false
        fontsPanel?.visibility = View.GONE
        updateQuickFontsButtonVisual()
    }

    private fun updateQuickFontsButtonVisual() {
        try {
            val isDark = isDarkMode()
            val isCustomTheme = (prefs.themeMode == "onepiece" || prefs.themeMode == "woody" || prefs.themeMode == "photo" || prefs.themeMode == "avengers")
            val defaultColor = if (isCustomTheme) {
                when (prefs.themeMode) {
                    "avengers" -> Color.parseColor("#BFF5CE")
                    "onepiece" -> Color.parseColor("#FFE082")
                    "photo" -> Color.WHITE
                    else -> Color.parseColor("#FFF3E0")
                }
            } else {
                if (isDark) Color.WHITE else Color.BLACK
            }

            val isActive = (FancyFontManager.currentStyle != FancyFontManager.FancyStyle.NORMAL) || isFontsPanelOpen || (currentMode == Mode.KAOMOJI)
            btnQuickFonts?.setTextColor(if (isActive) Color.parseColor("#007AFF") else defaultColor)
            if (isActive) {
                btnQuickFonts?.setTypeface(null, Typeface.BOLD)
            } else {
                btnQuickFonts?.setTypeface(null, Typeface.NORMAL)
            }
        } catch (_: Throwable) {}
    }

    private fun populateFontChips() {
        val container = layoutFontChips ?: return
        container.removeAllViews()
        val isDark = isDarkMode()
        val isOnePiece = (prefs.themeMode == "onepiece")
        val isWoody = (prefs.themeMode == "woody")
        val isAvengers = (prefs.themeMode == "avengers")
        val density = resources.displayMetrics.density

        for (style in FancyFontManager.FancyStyle.values()) {
            val isSelected = (style == FancyFontManager.currentStyle)

            val chipDrawable = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 14 * density
                if (isSelected) {
                    setColor(if (isAvengers) Color.parseColor("#1B6E46") else Color.parseColor("#007AFF"))
                } else {
                    when {
                        isAvengers -> {
                            setColor(Color.parseColor("#163326"))
                            setStroke((1 * density).toInt(), Color.parseColor("#4D8B68"))
                        }
                        isOnePiece -> {
                            setColor(Color.parseColor("#5A361E"))
                            setStroke((1 * density).toInt(), Color.parseColor("#8B5A34"))
                        }
                        isWoody -> {
                            setColor(Color.parseColor("#422A1A"))
                            setStroke((1 * density).toInt(), Color.parseColor("#6B472F"))
                        }
                        isDark -> {
                            setColor(Color.parseColor("#2C2C2E")) // iOS Dark Surface
                            setStroke((1 * density).toInt(), Color.parseColor("#3A3A3C"))
                        }
                        else -> {
                            setColor(Color.parseColor("#FFFFFF")) // Pure White Pill in light mode
                            setStroke((1 * density).toInt(), Color.parseColor("#D1D1D6"))
                        }
                    }
                }
            }

            val chipTextColor = if (isSelected) {
                Color.WHITE
            } else {
                when {
                    isOnePiece -> Color.parseColor("#FFE082") // Golden Cream
                    isWoody -> Color.parseColor("#F5EBE1")    // Warm Ivory
                    isDark -> Color.parseColor("#FFFFFF")     // 100% Crisp Pure White
                    else -> Color.parseColor("#000000")       // Deep Solid Black
                }
            }

            val chip = TextView(this).apply {
                text = style.previewName
                textSize = 13.5f
                gravity = Gravity.CENTER
                setPadding((12 * density).toInt(), (4 * density).toInt(), (12 * density).toInt(), (4 * density).toInt())
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    (28 * density).toInt()
                ).apply {
                    rightMargin = (6 * density).toInt()
                }
                layoutParams = lp
                background = chipDrawable
                setTextColor(chipTextColor)
                setTypeface(null, if (isSelected) Typeface.BOLD else Typeface.NORMAL)

                setOnClickListener {
                    audioHaptic.playClickSound(it)
                    audioHaptic.triggerHapticFeedback(it)
                    FancyFontManager.currentStyle = style
                    populateFontChips()
                    updateQuickFontsButtonVisual()
                }
            }
            container.addView(chip)
        }
    }

    private fun updateLanguageBadge() {
        try {
            val lang = prefs.activeLanguage.uppercase()
            badgeLanguage?.text = lang
        } catch (_: Throwable) {}
    }

    private fun toggleTranslatePanel() {
        isTranslatePanelOpen = !isTranslatePanelOpen
        if (isTranslatePanelOpen) {
            if (isFontsPanelOpen) {
                closeFontsPanel()
            }
            translateCursorPosition = translatePanelBuffer.length
            if (currentMode != Mode.QWERTY) {
                switchMode(Mode.QWERTY)
            }
        } else {
            isAiPromptPanelMode = false
            if (currentMode != Mode.QWERTY) {
                switchMode(Mode.QWERTY)
            }
        }
        updateTranslatePanelUI()
    }

    private fun closeTranslatePanel() {
        isTranslatePanelOpen = false
        isAiPromptPanelMode = false
        aiPreserveContextOnce = false
        translatePanelBuffer.clear()
        translateCursorPosition = 0
        layoutTranslateLangs?.visibility = View.VISIBLE
        scrollTranslateLangs?.visibility = View.VISIBLE
        btnTranslateSend?.text = "Kirim"
        scrollTranslateInput?.scrollTo(0, 0)
        if (currentMode != Mode.QWERTY) {
            switchMode(Mode.QWERTY)
        }
        updateTranslatePanelUI()
    }

    private fun openAiPromptComposer() {
        isAiPromptPanelMode = true
        isTranslatePanelOpen = true
        aiPreserveContextOnce = true
        translatePanelBuffer.clear()
        translatePanelBuffer.append(aiCustomPrompt)
        translateCursorPosition = translatePanelBuffer.length
        if (isFontsPanelOpen) closeFontsPanel()
        switchMode(Mode.QWERTY)
        updateTranslatePanelUI()
    }

    private fun getInstalledLauncherApps(): List<KeyboardLayout.AppShortcutItem> {
        return try {
            val pm = packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PackageManager.MATCH_ALL
            } else {
                0
            }
            val list = pm.queryIntentActivities(mainIntent, flags)
            list.mapNotNull { resolveInfo ->
                val pkg = resolveInfo.activityInfo.packageName
                if (pkg == packageName) return@mapNotNull null // Exclude ourselves
                val label = resolveInfo.loadLabel(pm).toString()
                val icon = resolveInfo.loadIcon(pm)
                KeyboardLayout.AppShortcutItem(pkg, label, icon)
            }.distinctBy { it.packageName }.sortedBy { it.appName.lowercase() }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun toggleAppShortcutPackage(pkg: String) {
        val current = prefs.getAppShortcuts().toMutableList()
        if (current.contains(pkg)) {
            current.remove(pkg)
        } else {
            current.add(pkg)
        }
        prefs.saveAppShortcuts(current)
    }

    /**
     * Ultra-slim 1.8dp iOS-style vertical cursor span with ZERO side-bearing gap
     * (replaces wide Unicode '│' glyph U+2502 that caused a wide gap next to text).
     */
    private class SlimCursorSpan(
        private val color: Int,
        private val widthPx: Float,
        private val extraGapPx: Float = 0f
    ) : android.text.style.ReplacementSpan() {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
        }
        override fun getSize(
            p: android.graphics.Paint, text: CharSequence?, start: Int, end: Int,
            fm: android.graphics.Paint.FontMetricsInt?
        ): Int = (widthPx + extraGapPx).toInt().coerceAtLeast(2)

        override fun draw(
            canvas: android.graphics.Canvas, text: CharSequence?, start: Int, end: Int,
            x: Float, top: Int, y: Int, bottom: Int, p: android.graphics.Paint
        ) {
            val fm = p.fontMetrics
            val barTop = y + fm.ascent * 0.88f
            val barBottom = y + fm.descent * 0.90f
            val rect = android.graphics.RectF(x, barTop, x + widthPx, barBottom)
            val r = widthPx * 0.5f
            canvas.drawRoundRect(rect, r, r, paint)
        }
    }

    // Render sleek hugging iOS cursor bar in Translate / AI Prompt Input Box and auto-scroll
    private fun updateTranslateInputBoxVisual() {
        try {
            val box = tvTranslateInputBox ?: return
            if (!isTranslatePanelOpen) return

            val isDark = isDarkMode()
            val isWoody = (prefs.themeMode == "woody")
            val isOnePiece = (prefs.themeMode == "onepiece")
            val isAvengers = (prefs.themeMode == "avengers")
            val textColor = when {
                isAvengers -> Color.parseColor("#C9FFD9")
                isOnePiece || isWoody -> Color.parseColor("#FFF3E0")
                isDark -> Color.WHITE
                else -> Color.parseColor("#1C1C1E")
            }
            val cursorColor = when {
                isAvengers -> Color.parseColor("#2ECC71")
                isOnePiece -> Color.parseColor("#FFE082")
                else -> Color.parseColor("#007AFF")
            }
            val density = resources.displayMetrics.density
            val cursorWidth = 1.9f * density
            box.setTextColor(textColor)

            if (translatePanelBuffer.isEmpty()) {
                val hintStr = if (isAiPromptPanelMode) "Ketik perintah AI..." else "Ketik kalimat di sini..."
                val ssb = SpannableStringBuilder("|").append(hintStr)
                ssb.setSpan(SlimCursorSpan(cursorColor, cursorWidth, extraGapPx = 2.0f * density), 0, 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                val hintColor = if (isAvengers) Color.parseColor("#7AB894") else if (isDark || isOnePiece || isWoody) Color.parseColor("#8E8E93") else Color.parseColor("#AEAEB2")
                ssb.setSpan(ForegroundColorSpan(hintColor), 1, ssb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                box.text = ssb
                scrollTranslateInput?.scrollTo(0, 0)
                return
            }

            val pos = translateCursorPosition.coerceIn(0, translatePanelBuffer.length)
            val ssb = SpannableStringBuilder(translatePanelBuffer)
            ssb.setSpan(ForegroundColorSpan(textColor), 0, ssb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)

            // Insert ultra-slim cursor hugging adjacent characters with zero hollow gap
            ssb.insert(pos, "|")
            ssb.setSpan(SlimCursorSpan(cursorColor, cursorWidth, extraGapPx = 1.0f * density), pos, pos + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            box.text = ssb
            scrollTranslateBoxToCursor()
        } catch (_: Throwable) {}
    }

    private fun scrollTranslateBoxToCursor() {
        val box = tvTranslateInputBox ?: return
        val scrollView = scrollTranslateInput ?: return
        box.post {
            try {
                if (translatePanelBuffer.isEmpty()) {
                    scrollView.scrollTo(0, 0)
                    return@post
                }
                val layout = box.layout ?: return@post
                val pos = translateCursorPosition.coerceIn(0, translatePanelBuffer.length)
                val safeOffset = pos.coerceIn(0, (layout.text?.length ?: 0))
                val cursorX = layout.getPrimaryHorizontal(safeOffset).toInt() + box.totalPaddingLeft
                val scrollX = scrollView.scrollX
                val viewportWidth = scrollView.width
                if (viewportWidth <= 0) return@post

                val margin = dp(28)
                if (cursorX > scrollX + viewportWidth - margin) {
                    val targetScrollX = cursorX - viewportWidth + margin + dp(24)
                    scrollView.scrollTo(targetScrollX.coerceAtLeast(0), 0)
                } else if (cursorX < scrollX + margin) {
                    val targetScrollX = (cursorX - margin).coerceAtLeast(0)
                    scrollView.scrollTo(targetScrollX, 0)
                }
            } catch (_: Throwable) {}
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private val availableTargetLanguages = listOf(
        Pair("🇺🇸 English", "en"),
        Pair("🇸🇦 Arab", "ar"),
        Pair("🇯🇵 Jepang", "ja"),
        Pair("🇰🇷 Korea", "ko"),
        Pair("🇨🇳 Mandarin", "zh"),
        Pair("🇪🇸 Spanyol", "es"),
        Pair("🇫🇷 Prancis", "fr"),
        Pair("🇩🇪 Jerman", "de"),
        Pair("🇷🇺 Rusia", "ru"),
        Pair("🇹🇷 Turki", "tr"),
        Pair("🇮🇩 Indonesia", "id"),
        Pair("🌐 Semua...", "MORE")
    )

    private fun renderQuickLanguageChips() {
        val container = layoutTranslateLangs ?: return
        container.removeAllViews()
        val isDark = isDarkMode()
        val isWoody = (prefs.themeMode == "woody")
        val isOnePiece = (prefs.themeMode == "onepiece")
        val isAvengers = (prefs.themeMode == "avengers")
        val currentTarget = prefs.translateTargetLang.lowercase()

        for ((label, code) in availableTargetLanguages) {
            val isSelected = (code == currentTarget)
            val chip = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(24)
                ).apply { setMargins(dp(2), 0, dp(2), 0) }
                setPadding(dp(8), 0, dp(8), 0)
                gravity = Gravity.CENTER
                text = label
                textSize = 11f

                if (isSelected) {
                    val activeBg = if (isAvengers) R.drawable.key_bg_avengers_action else if (isOnePiece) R.drawable.key_bg_onepiece_action else if (isWoody) R.drawable.key_bg_woody_action else R.drawable.btn_apple_translate_send
                    background = ContextCompat.getDrawable(this@IosInputMethodService, activeBg)
                    setTextColor(if (isAvengers) Color.parseColor("#C9FFD9") else Color.WHITE)
                    setTypeface(typeface, Typeface.BOLD)
                } else {
                    background = when {
                        isAvengers -> ContextCompat.getDrawable(this@IosInputMethodService, R.drawable.key_bg_avengers)
                        isOnePiece -> ContextCompat.getDrawable(this@IosInputMethodService, R.drawable.key_bg_onepiece)
                        isWoody -> ContextCompat.getDrawable(this@IosInputMethodService, R.drawable.key_bg_woody)
                        else -> GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = dp(12).toFloat()
                            setColor(if (isDark) Color.parseColor("#2C2C2E") else Color.parseColor("#E9E9EE"))
                        }
                    }
                    val unselectedTextColor = if (isAvengers) Color.parseColor("#AEE8BF") else if (isOnePiece) Color.parseColor("#FFE082") else if (isWoody) Color.parseColor("#C4A587") else if (isDark) Color.parseColor("#D1D1D6") else Color.parseColor("#3C3C43")
                    setTextColor(unselectedTextColor)
                    setTypeface(typeface, Typeface.NORMAL)
                }

                setOnClickListener {
                    audioHaptic.playClickSound(it)
                    audioHaptic.triggerHapticFeedback(it)
                    if (code == "MORE") {
                        showAllLanguagesDialog()
                    } else {
                        prefs.translateTargetLang = code
                        updateTranslatePanelUI()
                    }
                }
            }
            container.addView(chip)
        }
    }

    private fun showAllLanguagesDialog() {
        try {
            val allLanguages = listOf(
                Pair("🇺🇸 Inggris (English)", "en"),
                Pair("🇮🇩 Indonesia", "id"),
                Pair("🇸🇦 Arab (العربية)", "ar"),
                Pair("🇯🇵 Jepang (日本語)", "ja"),
                Pair("🇰🇷 Korea (한국어)", "ko"),
                Pair("🇨🇳 Mandarin (中文)", "zh"),
                Pair("🇪🇸 Spanyol (Español)", "es"),
                Pair("🇫🇷 Prancis (Français)", "fr"),
                Pair("🇩🇪 Jerman (Deutsch)", "de"),
                Pair("🇷🇺 Rusia (Русский)", "ru"),
                Pair("🇹🇷 Turki (Türkçe)", "tr"),
                Pair("🇳🇱 Belanda (Nederlands)", "nl"),
                Pair("🇮🇹 Italia (Italiano)", "it"),
                Pair("🇵🇹 Portugis (Português)", "pt"),
                Pair("🇻🇳 Vietnam (Tiếng Việt)", "vi"),
                Pair("🇹🇭 Thailand (ไทย)", "th"),
                Pair("🇮🇳 Hindi (हिन्दी)", "hi"),
                Pair("🇵🇭 Filipina (Tagalog)", "tl"),
                Pair("🇲🇾 Melayu", "ms")
            )
            val names = allLanguages.map { it.first }.toTypedArray()
            val themeRes = if (isDarkMode()) androidx.appcompat.R.style.Theme_AppCompat_Dialog_Alert else androidx.appcompat.R.style.Theme_AppCompat_Light_Dialog_Alert
            val builder = androidx.appcompat.app.AlertDialog.Builder(ContextThemeWrapper(this, themeRes))
            builder.setTitle("Pilih Bahasa Tujuan")
            builder.setItems(names) { _, which ->
                prefs.translateTargetLang = allLanguages[which].second
                updateTranslatePanelUI()
            }
            builder.setNegativeButton("Batal", null)
            val token = rootView?.windowToken ?: return
            val dialog = builder.create()
            val window = dialog.window
            if (window != null) {
                val lp = window.attributes
                lp.token = token
                lp.type = WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG
                window.attributes = lp
                dialog.setCanceledOnTouchOutside(true)
                dialog.show()
            }
        } catch (_: Throwable) {}
    }

    private fun updateTranslatePanelUI() {
        try {
            if (isTranslatePanelOpen) {
                translatePanel?.visibility = View.VISIBLE
                val isDark = isDarkMode()
                val isWoody = (prefs.themeMode == "woody")
                val isOnePiece = (prefs.themeMode == "onepiece")
                val isAvengers = (prefs.themeMode == "avengers")
                val isPhoto = (prefs.themeMode == "photo")
                val translateBoxTextColor = if (isAvengers) Color.parseColor("#C9FFD9") else if (isOnePiece || isWoody) Color.parseColor("#FFF3E0") else if (isDark || isPhoto) Color.WHITE else Color.BLACK

                if (isAvengers) {
                    translatePanel?.setBackgroundColor(Color.parseColor("#E60D1A14"))
                    scrollTranslateInput?.setBackgroundResource(R.drawable.key_bg_avengers)
                    btnTranslateSend?.setBackgroundResource(R.drawable.key_bg_avengers_action)
                    btnTranslateSend?.setTextColor(Color.parseColor("#C9FFD9"))
                    tvTranslateLangPair?.setBackgroundResource(R.drawable.key_bg_avengers_action)
                    tvTranslateLangPair?.setTextColor(Color.parseColor("#C9FFD9"))
                    btnCloseTranslate?.setTextColor(Color.parseColor("#8CCCA0"))
                } else if (isOnePiece) {
                    translatePanel?.setBackgroundColor(Color.parseColor("#F02A140A"))
                    scrollTranslateInput?.setBackgroundResource(R.drawable.key_bg_onepiece)
                    btnTranslateSend?.setBackgroundResource(R.drawable.key_bg_onepiece_action)
                    btnTranslateSend?.setTextColor(Color.WHITE)
                    tvTranslateLangPair?.setBackgroundResource(R.drawable.key_bg_onepiece_action)
                    tvTranslateLangPair?.setTextColor(Color.parseColor("#FFE082"))
                    btnCloseTranslate?.setTextColor(Color.parseColor("#FFE082"))
                } else if (isWoody) {
                    translatePanel?.setBackgroundColor(Color.parseColor("#661A0E08"))
                    scrollTranslateInput?.setBackgroundResource(R.drawable.key_bg_woody)
                    btnTranslateSend?.setBackgroundResource(R.drawable.key_bg_woody_action)
                    btnTranslateSend?.setTextColor(Color.WHITE)
                    tvTranslateLangPair?.setBackgroundResource(R.drawable.key_bg_woody_action)
                    tvTranslateLangPair?.setTextColor(Color.parseColor("#FFF3E0"))
                    btnCloseTranslate?.setTextColor(Color.parseColor("#C4A587"))
                } else if (isPhoto) {
                    translatePanel?.setBackgroundColor(Color.parseColor("#8C12141C"))
                    scrollTranslateInput?.background = com.maoneart.ioskeyboard.theme.CustomThemeManager.createGlassKeyDrawable(
                        this@IosInputMethodService, prefs.customKeyOpacity, isSpecial = false
                    )
                    btnTranslateSend?.background = com.maoneart.ioskeyboard.theme.CustomThemeManager.createGlassKeyDrawable(
                        this@IosInputMethodService, prefs.customKeyOpacity, isAction = true
                    )
                    btnTranslateSend?.setTextColor(Color.WHITE)
                    tvTranslateLangPair?.background = com.maoneart.ioskeyboard.theme.CustomThemeManager.createGlassKeyDrawable(
                        this@IosInputMethodService, prefs.customKeyOpacity, isSpecial = true
                    )
                    tvTranslateLangPair?.setTextColor(Color.WHITE)
                    btnCloseTranslate?.setTextColor(Color.parseColor("#E5E5EA"))
                } else {
                    translatePanel?.background = ContextCompat.getDrawable(
                        this@IosInputMethodService,
                        if (isDark) R.drawable.panel_bg_apple_translate_dark else R.drawable.panel_bg_apple_translate
                    )
                    scrollTranslateInput?.background = ContextCompat.getDrawable(
                        this@IosInputMethodService,
                        if (isDark) R.drawable.input_bg_apple_translate_dark else R.drawable.input_bg_apple_translate
                    )
                    btnTranslateSend?.setBackgroundResource(R.drawable.btn_apple_translate_send)
                    btnTranslateSend?.setTextColor(Color.WHITE)
                    tvTranslateLangPair?.background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(12).toFloat()
                        setColor(if (isDark) Color.parseColor("#26007AFF") else Color.parseColor("#1A007AFF"))
                    }
                    tvTranslateLangPair?.setTextColor(ContextCompat.getColor(this, R.color.ios_blue))
                    btnCloseTranslate?.background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(if (isDark) Color.parseColor("#3A3A3C") else Color.parseColor("#E5E5EA"))
                    }
                    btnCloseTranslate?.setTextColor(if (isDark) Color.parseColor("#E5E5EA") else Color.parseColor("#636366"))
                }
                tvTranslateInputBox?.background = null
                tvTranslateInputBox?.setTextColor(translateBoxTextColor)

                if (isAiPromptPanelMode) {
                    scrollTranslateLangs?.visibility = View.GONE
                    layoutTranslateLangs?.visibility = View.GONE
                    tvTranslateLangPair?.text = "Prompt AI"
                    btnTranslateSend?.text = "Jalankan"
                    val statusColor = if (isAvengers) Color.parseColor("#8CCCA0") else if (isOnePiece) Color.parseColor("#FFE082") else if (isWoody) Color.parseColor("#C4A587") else if (isDark) Color.parseColor("#AEAEB2") else Color.parseColor("#8E8E93")
                    tvTranslateStatus?.setTextColor(statusColor)
                    tvTranslateStatus?.text = if (translatePanelBuffer.isEmpty()) {
                        "Ketik perintah AI lalu tap Jalankan"
                    } else {
                        "Siap dijalankan (${aiAssistantManager.currentProvider().displayName})"
                    }
                    updateTranslateInputBoxVisual()
                } else {
                    scrollTranslateLangs?.visibility = View.VISIBLE
                    layoutTranslateLangs?.visibility = View.VISIBLE
                    btnTranslateSend?.text = "Kirim"
                    val src = prefs.translateSourceLang.uppercase()
                    val tgt = prefs.translateTargetLang.uppercase()
                    tvTranslateLangPair?.text = "$src ⇄ $tgt"

                    val statusColor = if (isAvengers) Color.parseColor("#8CCCA0") else if (isOnePiece) Color.parseColor("#FFE082") else if (isWoody) Color.parseColor("#C4A587") else if (isDark) Color.parseColor("#AEAEB2") else Color.parseColor("#8E8E93")
                    tvTranslateStatus?.setTextColor(statusColor)

                    if (translatePanelBuffer.isEmpty()) {
                        tvTranslateStatus?.text = "Ketik kalimat lalu tap Kirim"
                    } else {
                        tvTranslateStatus?.text = "Siap diterjemahkan ($src → $tgt)"
                    }
                    updateTranslateInputBoxVisual()
                    renderQuickLanguageChips()
                }
            } else {
                translatePanel?.visibility = View.GONE
                translatePanelBuffer.clear()
                translateCursorPosition = 0
                scrollTranslateInput?.scrollTo(0, 0)
                tvTranslateInputBox?.text = ""
            }
            // Always sync toolbar Translate icon tint immediately (fixes icon stuck blue after closing!)
            val isDark = isDarkMode()
            val iconTint = when (prefs.themeMode) {
                "avengers" -> Color.parseColor("#BFF5CE")
                "onepiece" -> Color.parseColor("#FFE082")
                "woody" -> Color.parseColor("#E8D5B5")
                "photo" -> Color.WHITE
                else -> if (isDark) Color.WHITE else Color.BLACK
            }
            val isTranslateActive = isTranslatePanelOpen || (currentMode == Mode.AI_ASSISTANT)
            rootView?.findViewById<ImageButton>(R.id.btnQuickTranslate)?.setColorFilter(
                if (isTranslateActive) ContextCompat.getColor(this, R.color.ios_blue) else iconTint
            )
        } catch (_: Throwable) {}
    }

    private fun sendTranslatedSentence() {
        val sentence = translatePanelBuffer.toString().trim()
        if (isAiPromptPanelMode) {
            if (sentence.isEmpty()) {
                tvTranslateStatus?.text = "Ketik prompt AI terlebih dahulu..."
                return
            }
            aiCustomPrompt = sentence
            autoRunAiCustomPrompt = true
            aiPreserveContextOnce = true
            isAiPromptPanelMode = false
            isTranslatePanelOpen = false
            translatePanelBuffer.clear()
            translateCursorPosition = 0
            layoutTranslateLangs?.visibility = View.VISIBLE
            btnTranslateSend?.text = "Kirim"
            translatePanel?.visibility = View.GONE
            switchMode(Mode.AI_ASSISTANT)
            return
        }
        if (sentence.isEmpty()) {
            tvTranslateStatus?.text = "Ketik kalimat terlebih dahulu..."
            return
        }

        tvTranslateStatus?.text = "⏳ Sedang menerjemahkan..."

        serviceScope.launch {
            try {
                val translated = translateManager.translateText(
                    sentence,
                    prefs.translateSourceLang,
                    prefs.translateTargetLang
                )
                // Commit translated sentence directly into host app (WhatsApp, etc.)
                val ic = currentInputConnection ?: getCurrentInputConnection()
                if (ic != null) {
                    ic.commitText("$translated ", 1)
                    closeTranslatePanel()
                } else {
                    tvTranslateStatus?.text = "Gagal mengirim ke chat (fokus hilang)"
                }
            } catch (_: Throwable) {
                tvTranslateStatus?.text = "Gagal menerjemahkan (periksa koneksi)"
            }
        }
    }

    private fun switchMode(mode: Mode) {
        currentMode = mode
        if (mode == Mode.QWERTY && !isCapsLock) {
            isShifted = shouldAutoCapitalize()
        }
        rootView?.let { applyThemeStyling(it) }
        renderCurrentLayout()
        if (mode == Mode.QWERTY) {
            layoutEngine.updateShiftState(isShifted || isCapsLock)
            layoutEngine.updateShiftButtonVisual(isShifted, isCapsLock, isDarkMode(), prefs.themeMode)
        }
    }

    private fun renderCurrentLayout() {
        try {
            val container = keyboardContainer ?: return
            container.removeAllViews()

            val isDark = isDarkMode()
            layoutEngine.customKeyOpacity = prefs.customKeyOpacity

            val contentView = when (currentMode) {
                Mode.QWERTY -> {
                    val orientation = resources.configuration.orientation
                    val sig = "$isDark|${prefs.themeMode}|${prefs.customKeyOpacity}|${prefs.customPhotoUpdatedAt}|${prefs.customPhotoDarkness}|${prefs.activeLanguage}|${prefs.isSwipeTypingEnabled}|${prefs.isKeyPopupEnabled}|${prefs.isDictationEnabled}|${prefs.isNumberRowEnabled}|${prefs.isLongPressSymbolEnabled}|$orientation"
                    val existing = cachedQwertyView
                    if (existing != null && cachedQwertyKeySignature == sig) {
                        (existing.parent as? android.view.ViewGroup)?.removeView(existing)
                        layoutEngine.updateShiftState(isShifted || isCapsLock)
                        existing.post { layoutEngine.rebuildHitBoxCache() }
                        existing
                    } else {
                        val created = layoutEngine.createQwertyView(
                            isShifted = isShifted || isCapsLock,
                            isDark = isDark,
                            themeMode = prefs.themeMode,
                            activeLanguage = prefs.activeLanguage,
                            isSwipeEnabled = prefs.isSwipeTypingEnabled,
                            isKeyPopupEnabled = prefs.isKeyPopupEnabled,
                            isDictationEnabled = prefs.isDictationEnabled,
                            isNumberRowEnabled = prefs.isNumberRowEnabled,
                            isLongPressSymbolEnabled = prefs.isLongPressSymbolEnabled,
                            onKeyAction = { handleKeyAction(it) },
                            onCursorMove = { dx, dy, isSelecting -> moveCursor2D(dx, dy, isSelecting) },
                            onSwipeComplete = { handleSwipeComplete(it) },
                            onSwipeHaptic = { audioHaptic.triggerHapticFeedback() },
                            onSwipeLiveUpdate = { handleSwipeLiveUpdate(it) },
                            onSwipeBackspaceStep = { delta -> handleSwipeBackspaceStep(delta) },
                            onSwipeBackspaceCommit = { handleSwipeBackspaceCommit() },
                            onSwipeBackspaceCancel = { handleSwipeBackspaceCancel() }
                        )
                        cachedQwertyView = created
                        cachedQwertyKeySignature = sig
                        created
                    }
                }
                Mode.NUMPAD -> layoutEngine.createNumpadView(
                    isDark = isDark,
                    themeMode = prefs.themeMode,
                    isPhoneInput = ((currentInputEditorInfo?.inputType ?: 0) and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_PHONE,
                    onKeyAction = { handleKeyAction(it) }
                )
                Mode.SYMBOLS_123 -> layoutEngine.createSymbolsView(
                    isMoreSymbols = false,
                    isDark = isDark,
                    themeMode = prefs.themeMode,
                    isDictationEnabled = prefs.isDictationEnabled,
                    isNumberRowEnabled = prefs.isNumberRowEnabled,
                    onKeyAction = { handleKeyAction(it) },
                    onCursorMove = { dx, dy, isSelecting -> moveCursor2D(dx, dy, isSelecting) }
                )
                Mode.SYMBOLS_MORE -> layoutEngine.createSymbolsView(
                    isMoreSymbols = true,
                    isDark = isDark,
                    themeMode = prefs.themeMode,
                    isDictationEnabled = prefs.isDictationEnabled,
                    isNumberRowEnabled = prefs.isNumberRowEnabled,
                    onKeyAction = { handleKeyAction(it) },
                    onCursorMove = { dx, dy, isSelecting -> moveCursor2D(dx, dy, isSelecting) }
                )
                Mode.EMOJI -> layoutEngine.createEmojiView(
                    isDark = isDark,
                    onEmojiAction = { handleEmojiAction(it) },
                    onStickerAction = { stickerFile ->
                        sendStickerToApp(stickerFile)
                    },
                    onAddStickerAction = {
                        openStickerUploadScreen()
                    },
                    onBackAction = { switchMode(Mode.QWERTY) },
                    onStartEmojiSearchAction = { startEmojiSearch() }
                )
                Mode.CLIPBOARD -> {
                    clipboardManager.refreshAsync(fromListener = false, includeScreenshots = true)
                    layoutEngine.createClipboardView(
                        isDark = isDark,
                        themeMode = prefs.themeMode,
                        items = clipboardManager.getItemsFast(),
                        currentViewMode = prefs.clipboardViewMode,
                        hasMediaPermission = clipboardManager.hasMediaPermission(),
                        onRequestMediaPermission = {
                            try {
                                val intent = Intent(this, com.maoneart.ioskeyboard.clipboard.ScreenshotPermissionActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                }
                                startActivity(intent)
                            } catch (_: Throwable) {}
                        },
                        onPasteAction = { text ->
                            commitDirectText(text)
                            switchMode(Mode.QWERTY)
                        },
                        onPasteImageAction = { item ->
                            sendClipboardImage(item)
                            switchMode(Mode.QWERTY)
                        },
                        onTogglePinAction = { id ->
                            clipboardManager.togglePin(id)
                            renderCurrentLayout()
                        },
                        onDeleteAction = { id ->
                            clipboardManager.deleteItem(id)
                            renderCurrentLayout()
                        },
                        onClearUnpinnedAction = {
                            clipboardManager.clearAllUnpinned()
                            renderCurrentLayout()
                        },
                        onToggleViewMode = { mode ->
                            prefs.clipboardViewMode = mode
                            renderCurrentLayout()
                        },
                        onCloseAction = { switchMode(Mode.QWERTY) }
                    )
                }
                Mode.APP_SHORTCUTS -> {
                    val shortcuts = prefs.getAppShortcuts()
                    val pm = packageManager
                    val appItems = mutableListOf<KeyboardLayout.AppShortcutItem>()
                    for (pkg in shortcuts) {
                        try {
                            val appInfo = pm.getApplicationInfo(pkg, 0)
                            val label = pm.getApplicationLabel(appInfo).toString()
                            val icon = pm.getApplicationIcon(appInfo)
                            appItems.add(KeyboardLayout.AppShortcutItem(pkg, label, icon))
                        } catch (_: Throwable) {}
                    }
                    layoutEngine.createAppShortcutsView(
                        isDark = isDark,
                        themeMode = prefs.themeMode,
                        shortcuts = appItems,
                        oneHandedMode = prefs.oneHandedMode,
                        onLaunchApp = { pkg ->
                            audioHaptic.playClickSound(null)
                            audioHaptic.triggerHapticFeedback()
                            try {
                                val intent = packageManager.getLaunchIntentForPackage(pkg)?.apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                if (intent != null) {
                                    startActivity(intent)
                                }
                            } catch (t: Throwable) {
                                Log.e("IosInputMethodService", "Failed to launch $pkg", t)
                            }
                        },
                        onOpenAppPicker = {
                            audioHaptic.playClickSound(null)
                            audioHaptic.triggerHapticFeedback()
                            switchMode(Mode.APP_PICKER)
                        },
                        onOpenSettings = {
                            audioHaptic.playClickSound(null)
                            audioHaptic.triggerHapticFeedback()
                            try {
                                val intent = Intent(this, SettingsActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                }
                                startActivity(intent)
                            } catch (_: Throwable) {}
                        },
                        onOpenTextEdit = {
                            audioHaptic.playClickSound(null)
                            audioHaptic.triggerHapticFeedback()
                            switchMode(Mode.TEXT_EDIT)
                        },
                        onOpenSnippets = {
                            audioHaptic.playClickSound(null)
                            audioHaptic.triggerHapticFeedback()
                            switchMode(Mode.SNIPPETS)
                        },
                        onOpenAiAssistant = {
                            audioHaptic.playClickSound(null)
                            audioHaptic.triggerHapticFeedback()
                            switchMode(Mode.AI_ASSISTANT)
                        },
                        onOpenKaomoji = {
                            audioHaptic.playClickSound(null)
                            audioHaptic.triggerHapticFeedback()
                            switchMode(Mode.KAOMOJI)
                        },
                        onToggleOneHanded = {
                            audioHaptic.playClickSound(null)
                            audioHaptic.triggerHapticFeedback()
                            prefs.oneHandedMode = when (prefs.oneHandedMode) {
                                "off" -> "right"
                                "right" -> "left"
                                else -> "off"
                            }
                            applyOneHandedLayout()
                            switchMode(Mode.QWERTY)
                        },
                        onCloseAction = {
                            audioHaptic.playClickSound(null)
                            audioHaptic.triggerHapticFeedback()
                            switchMode(Mode.QWERTY)
                        }
                    )
                }
                Mode.APP_PICKER -> {
                    val installedApps = getInstalledLauncherApps()
                    val currentShortcuts = prefs.getAppShortcuts().toSet()
                    layoutEngine.createAppPickerView(
                        isDark = isDark,
                        themeMode = prefs.themeMode,
                        installedApps = installedApps,
                        selectedPackages = currentShortcuts,
                        onToggleShortcut = { pkg ->
                            toggleAppShortcutPackage(pkg)
                        },
                        onCloseAction = {
                            audioHaptic.playClickSound(null)
                            audioHaptic.triggerHapticFeedback()
                            switchMode(Mode.APP_SHORTCUTS)
                        }
                    )
                }
                Mode.TEXT_EDIT -> {
                    initTrackpadSession()
                    layoutEngine.createTextEditView(
                        isDark = isDark,
                        themeMode = prefs.themeMode,
                        onMoveCursor = { dx, dy, isSelecting ->
                            audioHaptic.playClickSound(effectType = AudioManager.FX_KEYPRESS_STANDARD)
                            audioHaptic.triggerHapticFeedback(skipViewHaptic = true)
                            moveCursor2D(dx, dy, isSelecting)
                        },
                        onLineBoundary = { toEnd, isSelecting ->
                            audioHaptic.playClickSound(effectType = AudioManager.FX_KEYPRESS_RETURN)
                            audioHaptic.triggerHapticFeedback(skipViewHaptic = true)
                            handleTextEditLineBoundary(toEnd, isSelecting)
                        },
                        onSelectAll = {
                            handleTextEditContextAction(android.R.id.selectAll)
                        },
                        onCopy = {
                            handleTextEditContextAction(android.R.id.copy)
                        },
                        onCut = {
                            handleTextEditContextAction(android.R.id.cut)
                        },
                        onPaste = {
                            handleTextEditContextAction(android.R.id.paste)
                        },
                        onUndo = {
                            handleTextEditContextAction(android.R.id.undo)
                        },
                        onRedo = {
                            handleTextEditContextAction(android.R.id.redo)
                        },
                        onBackspace = {
                            audioHaptic.playClickSound(effectType = AudioManager.FX_KEYPRESS_DELETE)
                            audioHaptic.triggerHapticFeedback(skipViewHaptic = true)
                            handleBackspace()
                            initTrackpadSession()
                        },
                        onOpenSnippets = {
                            finishTrackpadSession()
                            switchMode(Mode.SNIPPETS)
                        },
                        onCloseAction = {
                            finishTrackpadSession()
                            switchMode(Mode.QWERTY)
                        }
                    )
                }
                Mode.SNIPPETS -> {
                    clipboardManager.fetchCurrentClip()
                    val latestClip = clipboardManager.getItems().firstOrNull { !it.isImage && it.text.isNotBlank() }?.text
                    layoutEngine.createSnippetsView(
                        isDark = isDark,
                        themeMode = prefs.themeMode,
                        snippets = snippetManager.getSnippets(),
                        latestClipPreview = latestClip,
                        onInsertSnippet = { content ->
                            audioHaptic.playClickSound(effectType = AudioManager.FX_KEYPRESS_SPACEBAR)
                            audioHaptic.triggerHapticFeedback()
                            commitDirectText(content)
                            switchMode(Mode.QWERTY)
                        },
                        onSaveClipboardAsSnippet = {
                            audioHaptic.playClickSound(effectType = AudioManager.FX_KEYPRESS_RETURN)
                            audioHaptic.triggerHapticFeedback()
                            val clipText = latestClip?.trim()
                            if (!clipText.isNullOrEmpty()) {
                                val autoTitle = "📌 " + clipText.replace("\n", " ").take(16)
                                snippetManager.addSnippet(autoTitle, clipText)
                                renderCurrentLayout()
                            }
                        },
                        onDeleteSnippet = { id ->
                            audioHaptic.playClickSound(effectType = AudioManager.FX_KEYPRESS_DELETE)
                            audioHaptic.triggerHapticFeedback()
                            snippetManager.deleteSnippet(id)
                            renderCurrentLayout()
                        },
                        onOpenManageSettings = {
                            audioHaptic.playClickSound(null)
                            audioHaptic.triggerHapticFeedback()
                            try {
                                val intent = Intent(this, SettingsActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                    putExtra("open_snippets", true)
                                }
                                startActivity(intent)
                            } catch (_: Throwable) {}
                        },
                        onOpenTextEdit = {
                            switchMode(Mode.TEXT_EDIT)
                        },
                        onCloseAction = {
                            switchMode(Mode.QWERTY)
                        }
                    )
                }
                Mode.AI_ASSISTANT -> {
                    captureAiInputContext()
                    val previewText = aiSourceText.take(280)
                    val ctxLabel = when (aiTargetMode) {
                        "selection" -> "Teks dipilih"
                        "translate" -> "Panel terjemahan"
                        "field" -> "Kotak ketik"
                        "clipboard" -> "Clipboard terbaru"
                        else -> ""
                    }
                    val provLabel = when (aiAssistantManager.currentProvider()) {
                        com.maoneart.ioskeyboard.ai.AiAssistantManager.Provider.GEMINI -> "Gemini"
                        com.maoneart.ioskeyboard.ai.AiAssistantManager.Provider.CLAUDE -> "Claude"
                        com.maoneart.ioskeyboard.ai.AiAssistantManager.Provider.OPENAI -> "OpenAI"
                        com.maoneart.ioskeyboard.ai.AiAssistantManager.Provider.ANTIGRAVITY -> "Antigravity"
                        com.maoneart.ioskeyboard.ai.AiAssistantManager.Provider.CUSTOM -> "Custom"
                    }
                    layoutEngine.createAiAssistantView(
                        isDark = isDark,
                        themeMode = prefs.themeMode,
                        providerLabel = provLabel,
                        initialContextPreview = previewText,
                        contextSourceLabel = ctxLabel,
                        customPromptText = aiCustomPrompt,
                        onRefreshContext = {
                            audioHaptic.playClickSound(null)
                            audioHaptic.triggerHapticFeedback()
                            aiPreserveContextOnce = false
                            aiSourceText = ""
                            aiTargetMode = "none"
                            clipboardManager.refreshAsync(fromListener = false, includeScreenshots = false)
                            renderCurrentLayout()
                        },
                        onEditCustomPrompt = {
                            openAiPromptComposer()
                        },
                        onRunCustomPrompt = { controller ->
                            runAiCustomPrompt(controller)
                        },
                        onRunAction = { action, controller ->
                            runAiWritingAction(action, controller)
                        },
                        onReplaceText = { result ->
                            applyAiResult(result, replace = true)
                        },
                        onInsertText = { result ->
                            applyAiResult(result, replace = false)
                        },
                        onOpenAiSettings = {
                            audioHaptic.playClickSound(null)
                            audioHaptic.triggerHapticFeedback()
                            try {
                                val intent = Intent(this, SettingsActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                    putExtra("open_ai_settings", true)
                                }
                                startActivity(intent)
                            } catch (_: Throwable) {}
                        },
                        onCloseAction = {
                            aiJob?.cancel()
                            autoRunAiCustomPrompt = false
                            aiPreserveContextOnce = false
                            switchMode(Mode.QWERTY)
                        },
                        onControllerReady = { controller ->
                            if (autoRunAiCustomPrompt && aiCustomPrompt.isNotBlank()) {
                                autoRunAiCustomPrompt = false
                                runAiCustomPrompt(controller)
                            }
                        }
                    )
                }
                Mode.KAOMOJI -> {
                    layoutEngine.createKaomojiView(
                        isDark = isDark,
                        themeMode = prefs.themeMode,
                        categories = kaomojiManager.getCategories(),
                        onInsertItem = { item ->
                            audioHaptic.playClickSound(effectType = AudioManager.FX_KEYPRESS_STANDARD)
                            audioHaptic.triggerHapticFeedback()
                            if (item != " ") {
                                kaomojiManager.recordUsage(item)
                            }
                            commitDirectText(item)
                        },
                        onBackspace = {
                            audioHaptic.playClickSound(effectType = AudioManager.FX_KEYPRESS_DELETE)
                            audioHaptic.triggerHapticFeedback(skipViewHaptic = true)
                            handleBackspace()
                        },
                        onCloseAction = {
                            switchMode(Mode.QWERTY)
                        }
                    )
                }
            }

            container.addView(contentView)
            layoutEngine.updateReturnButton(currentInputEditorInfo, themeMode = prefs.themeMode, isDark = isDarkMode())
        } catch (t: Throwable) {
            Log.e("IosInputMethodService", "Error in renderCurrentLayout", t)
        }
    }

    private fun captureAiInputContext() {
        if (aiPreserveContextOnce) {
            aiPreserveContextOnce = false
            return
        }
        aiSourceText = ""
        aiTargetMode = "none"
        aiFieldBeforeLen = 0
        aiFieldAfterLen = 0

        if (isTranslatePanelOpen && translatePanelBuffer.isNotBlank()) {
            aiSourceText = translatePanelBuffer.toString().trim()
            aiTargetMode = "translate"
            return
        }

        if (!isTerminalOrRawInput()) {
            val ic = currentInputConnection
            if (ic != null) {
                try {
                    val selected = ic.getSelectedText(0)?.toString().orEmpty()
                    if (selected.isNotBlank()) {
                        aiSourceText = selected.trim()
                        aiTargetMode = "selection"
                        return
                    }
                    val before = ic.getTextBeforeCursor(400, 0)?.toString().orEmpty()
                    val after = ic.getTextAfterCursor(120, 0)?.toString().orEmpty()
                    val combined = (before + after)
                    if (combined.isNotBlank()) {
                        aiSourceText = combined.trim()
                        aiTargetMode = "field"
                        aiFieldBeforeLen = before.length
                        aiFieldAfterLen = after.length
                        return
                    }
                } catch (_: Throwable) {}
            }
        }

        // Fallback to latest clipboard text INSTANTLY (synchronous read avoids stale async cache!)
        try {
            val freshClip = clipboardManager.getLatestSystemTextClip()
            if (freshClip.isNotEmpty()) {
                aiSourceText = freshClip
                aiTargetMode = "clipboard"
                clipboardManager.refreshAsync(fromListener = false, includeScreenshots = false)
            } else {
                val cachedClip = clipboardManager.getItemsFast()
                    .firstOrNull { !it.isImage && it.text.isNotBlank() }?.text?.trim().orEmpty()
                if (cachedClip.isNotEmpty()) {
                    aiSourceText = cachedClip
                    aiTargetMode = "clipboard"
                }
            }
        } catch (_: Throwable) {}
    }

    private fun runAiWritingAction(
        action: com.maoneart.ioskeyboard.ai.AiAssistantManager.Action,
        controller: KeyboardLayout.AiPanelController
    ) {
        if (aiSourceText.isBlank()) {
            captureAiInputContext()
        }
        val source = aiSourceText.trim()
        if (source.isEmpty()) {
            controller.updateState("Teks kosong", "Ketik kalimat di kotak teks atau salin pesan chat dulu.", false)
            return
        }
        aiJob?.cancel()
        controller.updateState("Memproses ${action.label}...", "Menghubungi ${aiAssistantManager.currentProvider().displayName}...", false)
        aiJob = serviceScope.launch {
            val res = aiAssistantManager.processText(source, action)
            if (currentMode != Mode.AI_ASSISTANT) return@launch
            if (res.success) {
                val tag = if (res.usedModel.isNotEmpty()) "Selesai • ${res.usedModel}" else "Selesai"
                controller.updateState(tag, res.output, true)
                audioHaptic.triggerHapticFeedback()
            } else {
                controller.updateState("Gagal", res.output, false)
            }
        }
    }

    private fun runAiCustomPrompt(controller: KeyboardLayout.AiPanelController) {
        val prompt = aiCustomPrompt.trim()
        if (prompt.isEmpty()) {
            openAiPromptComposer()
            return
        }
        aiJob?.cancel()
        val providerName = aiAssistantManager.currentProvider().displayName
        controller.updateState("Memproses...", "Menghubungi $providerName...", false)
        aiJob = serviceScope.launch {
            val res = aiAssistantManager.processCustomPrompt(prompt, aiSourceText)
            if (currentMode != Mode.AI_ASSISTANT) return@launch
            if (res.success) {
                val tag = if (res.usedModel.isNotEmpty()) "Selesai • ${res.usedModel}" else "Selesai"
                controller.updateState(tag, res.output, true)
                audioHaptic.triggerHapticFeedback()
            } else {
                controller.updateState("Gagal", res.output, false)
            }
        }
    }

    private fun applyAiResult(result: String, replace: Boolean) {
        val clean = result.trim()
        if (clean.isEmpty()) return
        audioHaptic.playClickSound(effectType = AudioManager.FX_KEYPRESS_SPACEBAR)
        audioHaptic.triggerHapticFeedback()

        if (!replace) {
            commitDirectText(clean)
            switchMode(Mode.QWERTY)
            return
        }

        when (aiTargetMode) {
            "translate" -> {
                translatePanelBuffer.clear()
                translatePanelBuffer.append(clean)
                translateCursorPosition = clean.length
                updateTranslateInputBoxVisual()
                switchMode(Mode.QWERTY)
            }
            "selection" -> {
                val ic = currentInputConnection
                if (ic != null) {
                    ic.beginBatchEdit()
                    ic.commitText(clean, 1)
                    ic.endBatchEdit()
                    composingWord.clear()
                }
                switchMode(Mode.QWERTY)
            }
            "field" -> {
                val ic = currentInputConnection
                if (ic != null) {
                    ic.beginBatchEdit()
                    if (aiFieldBeforeLen > 0 || aiFieldAfterLen > 0) {
                        ic.deleteSurroundingText(aiFieldBeforeLen, aiFieldAfterLen)
                    }
                    ic.commitText(clean, 1)
                    ic.endBatchEdit()
                    composingWord.clear()
                }
                switchMode(Mode.QWERTY)
            }
            else -> {
                // clipboard / none: commit directly
                commitDirectText(clean)
                switchMode(Mode.QWERTY)
            }
        }
    }

    // Spacebar Trackpad Session State (Zero focus-escape, 100% confined to text box)
    private var trackpadSessionActive = false
    private var trackpadCursorPos = 0
    private var trackpadAnchorPos = -1
    private var trackpadTextLength = 0
    private var trackpadFullText = ""

    private fun initTrackpadSession() {
        val ic = currentInputConnection ?: return
        trackpadSessionActive = true
        trackpadAnchorPos = -1

        var text = ""
        var cursorPos = 0

        try {
            val req = android.view.inputmethod.ExtractedTextRequest().apply {
                token = 0
                flags = 0
                hintMaxLines = 1000
                hintMaxChars = 100000
            }
            val ext = ic.getExtractedText(req, 0)
            if (ext != null && ext.text != null) {
                text = ext.text.toString()
                cursorPos = ext.selectionEnd
            }
        } catch (_: Throwable) {}

        if (text.isEmpty()) {
            val before = ic.getTextBeforeCursor(10000, 0)?.toString() ?: ""
            val after = ic.getTextAfterCursor(10000, 0)?.toString() ?: ""
            text = before + after
            cursorPos = before.length
        }

        trackpadFullText = text
        trackpadTextLength = text.length
        trackpadCursorPos = cursorPos.coerceIn(0, trackpadTextLength)
    }

    private fun finishTrackpadSession() {
        trackpadSessionActive = false
        trackpadAnchorPos = -1
        // Selection remains untouched so user can copy, cut or delete selected block!
    }

    private fun moveCursor2D(dx: Int, dy: Int, isSelecting: Boolean = false) {
        try {
            if (!prefs.isSpaceTrackpadEnabled) return

            if (isTranslatePanelOpen) {
                if (dx > 0) {
                    translateCursorPosition = (translateCursorPosition + dx).coerceAtMost(translatePanelBuffer.length)
                } else if (dx < 0) {
                    translateCursorPosition = (translateCursorPosition + dx).coerceAtLeast(0)
                }
                updateTranslateInputBoxVisual()
                audioHaptic.triggerHapticFeedback()
                return
            }

            val ic = currentInputConnection ?: return

            if (!trackpadSessionActive) {
                initTrackpadSession()
            }

            // 1. Horizontal Cursor Navigation (strictly within text bounds)
            if (dx != 0) {
                trackpadCursorPos = (trackpadCursorPos + dx).coerceIn(0, trackpadTextLength)
            }

            // 2. Vertical Multiline Navigation (within message lines only, NEVER escapes to WhatsApp chat list!)
            if (dy < 0 && trackpadFullText.isNotEmpty()) {
                val currentLineStart = trackpadFullText.lastIndexOf('\n', (trackpadCursorPos - 1).coerceAtLeast(0))
                if (currentLineStart >= 0) {
                    val prevLineStart = trackpadFullText.lastIndexOf('\n', (currentLineStart - 1).coerceAtLeast(0))
                    val lineStart = if (prevLineStart >= 0) prevLineStart + 1 else 0
                    val col = trackpadCursorPos - (currentLineStart + 1)
                    val prevLineLen = currentLineStart - lineStart
                    trackpadCursorPos = (lineStart + col.coerceIn(0, prevLineLen)).coerceIn(0, trackpadTextLength)
                } else {
                    // Top line reached: clamp to index 0, DO NOT ESCAPE VIEW!
                    trackpadCursorPos = 0
                }
            } else if (dy > 0 && trackpadFullText.isNotEmpty()) {
                val nextNewline = trackpadFullText.indexOf('\n', trackpadCursorPos)
                if (nextNewline >= 0) {
                    val currentLineStart = trackpadFullText.lastIndexOf('\n', (trackpadCursorPos - 1).coerceAtLeast(0))
                    val col = trackpadCursorPos - if (currentLineStart >= 0) currentLineStart + 1 else 0
                    val nextLineEnd = trackpadFullText.indexOf('\n', nextNewline + 1).let { if (it >= 0) it else trackpadTextLength }
                    val nextLineLen = nextLineEnd - (nextNewline + 1)
                    trackpadCursorPos = (nextNewline + 1 + col.coerceIn(0, nextLineLen)).coerceIn(0, trackpadTextLength)
                } else {
                    // Bottom line reached: clamp to end, DO NOT ESCAPE VIEW!
                    trackpadCursorPos = trackpadTextLength
                }
            }

            // 3. Selection Anchor or Single Cursor Positioning (Direct Editable selection, zero focus leak)
            if (isSelecting) {
                if (trackpadAnchorPos < 0) {
                    trackpadAnchorPos = (trackpadCursorPos - dx).coerceIn(0, trackpadTextLength)
                }
                val selStart = minOf(trackpadAnchorPos, trackpadCursorPos)
                val selEnd = maxOf(trackpadAnchorPos, trackpadCursorPos)
                ic.setSelection(selStart, selEnd)
            } else {
                trackpadAnchorPos = -1
                ic.setSelection(trackpadCursorPos, trackpadCursorPos)
            }

            audioHaptic.triggerHapticFeedback()
            updateSuggestions()
        } catch (_: Throwable) {}
    }

    private fun handleDictationAction() {
        try {
            if (!prefs.isDictationEnabled) return
            if (composingWord.isNotEmpty()) {
                currentInputConnection?.finishComposingText()
                composingWord.clear()
            }
            if (androidx.core.content.ContextCompat.checkSelfPermission(
                    this,
                    android.Manifest.permission.RECORD_AUDIO
                ) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                val intent = Intent(this, com.maoneart.ioskeyboard.dictation.DictationPermissionActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(intent)
                candidate2?.text = "🎙️ Meminta izin mikrofon..."
                return
            }
            audioHaptic.triggerHapticFeedback()
            if (voiceDictationManager.isListening) {
                voiceDictationManager.stopListening()
            } else {
                voiceDictationManager.startListening(prefs.activeLanguage)
            }
        } catch (_: Throwable) {}
    }

    private fun startEmojiSearch() {
        isEmojiSearchMode = true
        emojiSearchQuery.clear()
        switchMode(Mode.QWERTY)
        updateEmojiSearchCandidates()
    }

    private fun exitEmojiSearch() {
        isEmojiSearchMode = false
        emojiSearchQuery.clear()
        updateSuggestions()
    }

    private fun updateEmojiSearchCandidates() {
        if (!isEmojiSearchMode) return
        val query = emojiSearchQuery.toString().trim()
        if (query.isEmpty()) {
            candidate1?.text = "🔍 Cari..."
            candidate2?.text = "Ketik: cinta, api, kopi..."
            candidate3?.text = "✕ Keluar"
        } else {
            val results = com.maoneart.ioskeyboard.emoji.EmojiSearchEngine.searchEmojis(query, 10)
            candidate1?.text = "🔍 $query"
            candidate2?.text = results.getOrNull(0) ?: "🔍"
            candidate3?.text = results.getOrNull(1) ?: (if (results.isEmpty()) "✕" else results.getOrNull(2) ?: "✕")
        }
    }

    private fun handleKeyAction(action: String) {
        try {
            val soundEffect = when (action) {
                " " -> AudioManager.FX_KEYPRESS_SPACEBAR
                "ACTION_BACKSPACE" -> AudioManager.FX_KEYPRESS_DELETE
                "ACTION_RETURN", "ACTION_SHIFT", "ACTION_SYMBOLS", "ACTION_ABC",
                "ACTION_EMOJI", "ACTION_NUMPAD", "ACTION_MORE_SYMBOLS" -> AudioManager.FX_KEYPRESS_RETURN
                else -> AudioManager.FX_KEYPRESS_STANDARD
            }
            audioHaptic.playClickSound(effectType = soundEffect)
            // View touch listeners in KeyboardLayout / QuickPathContainerLayout already fired 0ms KEYBOARD_TAP
            audioHaptic.triggerHapticFeedback(skipViewHaptic = true)

            if (isEmojiSearchMode) {
                when (action) {
                    "ACTION_BACKSPACE" -> {
                        if (emojiSearchQuery.isNotEmpty()) {
                            emojiSearchQuery.deleteCharAt(emojiSearchQuery.length - 1)
                            updateEmojiSearchCandidates()
                        } else {
                            exitEmojiSearch()
                        }
                        return
                    }
                    "ACTION_RETURN", "ACTION_HIDE_KEYBOARD" -> {
                        exitEmojiSearch()
                        return
                    }
                    "ACTION_EMOJI" -> {
                        exitEmojiSearch()
                        switchMode(Mode.EMOJI)
                        return
                    }
                    "ACTION_ABC", "ACTION_SYMBOLS", "ACTION_MORE_SYMBOLS", "ACTION_NUMPAD" -> {
                        exitEmojiSearch()
                    }
                    " " -> {
                        emojiSearchQuery.append(" ")
                        updateEmojiSearchCandidates()
                        return
                    }
                    else -> {
                        if (action.length == 1 && !action.startsWith("ACTION_")) {
                            emojiSearchQuery.append(action.lowercase())
                            updateEmojiSearchCandidates()
                            return
                        }
                    }
                }
            }

            when (action) {
                "ACTION_SHIFT" -> {
                    val now = System.currentTimeMillis()
                    if (now - lastShiftPressTime < 350) {
                        isCapsLock = !isCapsLock
                        isShifted = isCapsLock
                    } else {
                        isCapsLock = false
                        isShifted = !isShifted
                    }
                    lastShiftPressTime = now
                    layoutEngine.updateShiftState(isShifted || isCapsLock)
                    layoutEngine.updateShiftButtonVisual(isShifted, isCapsLock, isDarkMode(), prefs.themeMode)
                }
                "ACTION_BACKSPACE" -> {
                    handleBackspace()
                }
                "ACTION_SYMBOLS" -> {
                    switchMode(Mode.SYMBOLS_123)
                }
                "ACTION_NUMPAD" -> {
                    switchMode(Mode.NUMPAD)
                }
                "ACTION_MORE_SYMBOLS" -> {
                    switchMode(Mode.SYMBOLS_MORE)
                }
                "ACTION_ABC" -> {
                    switchMode(Mode.QWERTY)
                }
                "ACTION_EMOJI" -> {
                    switchMode(Mode.EMOJI)
                }
                "ACTION_DICTATION" -> {
                    handleDictationAction()
                }
                "ACTION_RETURN" -> {
                    handleReturn()
                }
                "ACTION_HIDE_KEYBOARD" -> {
                    requestHideSelf(0)
                }
                " " -> {
                    handleSpace()
                }
                else -> {
                    if (action.startsWith("ACTION_REPLACE_LAST:")) {
                        val sym = action.removePrefix("ACTION_REPLACE_LAST:")
                        handleReplaceLastWithSymbol(sym)
                    } else {
                        handleCharacterInput(action)
                    }
                }
            }
        } catch (_: Throwable) {}
    }

    // --- Auto-Capitalization Engine (Awal Kalimat & Setelah Tanda Titik) ---
    private fun shouldAutoCapitalize(): Boolean {
        if (isTerminalOrRawInput()) return false
        if (!prefs.isAutoCapitalizationEnabled) return false
        if (isCapsLock) return false

        val info = currentInputEditorInfo ?: return false
        val inputType = info.inputType

        // Jangan auto-kapitalisasi pada field password, angka, phone, email, URL
        val cls = inputType and InputType.TYPE_MASK_CLASS
        if (cls != InputType.TYPE_CLASS_TEXT) {
            return false
        }
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        if (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_URI ||
            variation == InputType.TYPE_TEXT_VARIATION_FILTER) {
            return false
        }

        // Support ALL CAPS fields (misal nomor plat, kode voucher, dsb)
        if ((inputType and InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS) != 0) {
            return true
        }

        val isCapWords = (inputType and InputType.TYPE_TEXT_FLAG_CAP_WORDS) != 0

        // 1. Periksa buffer panel terjemahan jika terbuka
        if (isTranslatePanelOpen) {
            if (translateCursorPosition == 0 || translatePanelBuffer.isEmpty()) {
                composingWord.clear()
                return true
            }
            val textBefore = translatePanelBuffer.substring(0, translateCursorPosition.coerceIn(0, translatePanelBuffer.length))
            if (textBefore.trim().isEmpty() || textBefore.endsWith("\n") || textBefore.endsWith("\r")) {
                composingWord.clear()
                return true
            }
            if (isCapWords && textBefore.endsWith(" ")) {
                return true
            }
            if (Regex("""[.!?…][’”"'\)\]]*\s+$""").containsMatchIn(textBefore)) {
                composingWord.clear()
                return true
            }
            return false
        }

        // 2. Inspeksi teks sebelum kursor dari InputConnection
        val ic = currentInputConnection ?: return false
        val textBefore = ic.getTextBeforeCursor(48, 0)?.toString()

        // Jika benar-benar kosong atau hanya spasi awal -> awal kalimat pertama / pesan baru (misal setelah kirim WA)
        if (textBefore.isNullOrEmpty() || textBefore.trim().isEmpty()) {
            return true
        }

        // Jika berada tepat setelah baris baru (Enter)
        if (textBefore.endsWith("\n") || textBefore.endsWith("\r")) {
            return true
        }

        // Jika field meminta kapitalisasi tiap kata (CAP_WORDS) dan kursor setelah spasi
        if (isCapWords && textBefore.endsWith(" ")) {
            return true
        }

        // HANYA aktif jika teks berakhiran tanda baca (.!?…) diikuti spasi (misal ". ", "? ", "! ", "… ", atau '." ')
        if (Regex("""[.!?…][’”"'\)\]]*\s+$""").containsMatchIn(textBefore)) {
            return true
        }

        // Jika sedang aktif mengetik huruf dalam suatu kata (misal "Ha..."), huruf berikutnya wajib huruf kecil!
        return false
    }

    private fun updateAutoCapitalization() {
        try {
            if (isCapsLock) return
            val shouldCap = shouldAutoCapitalize()
            if (isShifted != shouldCap) {
                isShifted = shouldCap
                layoutEngine.updateShiftState(isShifted)
                layoutEngine.updateShiftButtonVisual(isShifted, false, isDarkMode(), prefs.themeMode)
            }
        } catch (_: Throwable) {}
    }

    // --- Apple iOS Smart Punctuation Engine (-- -> —, ... -> …, 1/2 -> ½, (c) -> ©) ---
    private fun checkSmartPunctuation(charStr: String): Pair<Int, String>? {
        if (!prefs.isSmartPunctuationEnabled) return null
        if (isTerminalOrRawInput()) return null
        if (charStr.length != 1) return null

        val ch = charStr[0]
        // Zero-IPC fast-path: skip Binder getTextBeforeCursor() completely for ordinary letter keystrokes!
        val isTriggerChar = when (ch) {
            '-', '.', '>', '=', '2', '3', '4', '8', ')' -> true
            'o', 'O', '0' -> lastCommittedChar == '^'
            else -> false
        }
        if (!isTriggerChar) return null

        val textBefore = if (isTranslatePanelOpen) {
            val pos = translateCursorPosition.coerceIn(0, translatePanelBuffer.length)
            if (pos > 0) translatePanelBuffer.substring(0, pos) else ""
        } else {
            val fromIc = currentInputConnection?.getTextBeforeCursor(12, 0)?.toString() ?: ""
            if (fromIc.isNotEmpty()) fromIc else composingWord.toString()
        }
        if (textBefore.isEmpty()) return null

        // 1. Double dash "--" -> em-dash "—"
        if (charStr == "-" && textBefore.endsWith("-") && !textBefore.endsWith("--")) {
            return Pair(1, "—")
        }

        // 2. Triple dot "..." -> single ellipsis "…"
        if (charStr == "." && textBefore.endsWith("..") && !textBefore.endsWith("...")) {
            return Pair(2, "…")
        }

        // 3. Symmetrical Arrows: "->" -> "⟶", "<-" -> "⟵", "<->" -> "⟷", "=>" -> "⇒"
        if (charStr == ">") {
            if (textBefore.endsWith("<->") || textBefore.endsWith("<-")) return Pair(if (textBefore.endsWith("<->")) 3 else 2, "⟷")
            if (textBefore.endsWith("-->")) return Pair(3, "⟶")
            if (textBefore.endsWith("--")) return Pair(2, "⟶")
            if (textBefore.endsWith("- ") || textBefore.endsWith("- ")) return Pair(2, "⟶")
            if (textBefore.endsWith("-")) return Pair(1, "⟶")
            if (textBefore.endsWith("<=>") || textBefore.endsWith("<=")) return Pair(if (textBefore.endsWith("<=>")) 3 else 2, "⇔")
            if (textBefore.endsWith("= ") || textBefore.endsWith("= ")) return Pair(2, "⇒")
            if (textBefore.endsWith("==")) return Pair(2, "⇒")
            if (textBefore.endsWith("=")) return Pair(1, "⇒")
        }
        if (charStr == "-") {
            if (textBefore.endsWith("< -") || textBefore.endsWith("< -")) return Pair(3, "⟵")
            if (textBefore.endsWith("<-")) return Pair(2, "⟵")
            if (textBefore.endsWith("<")) return Pair(1, "⟵")
        }

        // 4. Comparison & Math: "!=" -> "≠", ">=" -> "≥", "<=" -> "≤", "+-" -> "±"
        if (charStr == "=" && textBefore.endsWith("!")) return Pair(1, "≠")
        if (charStr == "=" && textBefore.endsWith(">")) return Pair(1, "≥")
        if (charStr == "=" && textBefore.endsWith("<")) return Pair(1, "≤")
        if (charStr == "-" && textBefore.endsWith("+")) return Pair(1, "±")

        // 5. Fractions: "1/2" -> "½", "1/4" -> "¼", "3/4" -> "¾", "1/3" -> "⅓", "2/3" -> "⅔"
        if (charStr == "2" && textBefore.endsWith("1/")) return Pair(2, "½")
        if (charStr == "4" && textBefore.endsWith("1/")) return Pair(2, "¼")
        if (charStr == "4" && textBefore.endsWith("3/")) return Pair(2, "¾")
        if (charStr == "3" && textBefore.endsWith("1/")) return Pair(2, "⅓")
        if (charStr == "3" && textBefore.endsWith("2/")) return Pair(2, "⅔")
        if (charStr == "8" && textBefore.endsWith("1/")) return Pair(2, "⅛")
        if (charStr == "8" && textBefore.endsWith("3/")) return Pair(2, "⅜")
        if (charStr == "8" && textBefore.endsWith("5/")) return Pair(2, "⅝")
        if (charStr == "8" && textBefore.endsWith("7/")) return Pair(2, "⅞")

        // 6. Special symbols & Dot Besar in parentheses: (.) -> •, (c) -> ©, (r) -> ®, (tm) -> ™, (p) -> ℗
        if (charStr == ")") {
            if (textBefore.endsWith("(.")) return Pair(2, "•")
            if (textBefore.endsWith("(*")) return Pair(2, "•")
            if (textBefore.endsWith("(o", ignoreCase = true)) return Pair(2, "•")
            if (textBefore.endsWith("(c", ignoreCase = true)) return Pair(2, "©")
            if (textBefore.endsWith("(r", ignoreCase = true)) return Pair(2, "®")
            if (textBefore.endsWith("(tm", ignoreCase = true)) return Pair(3, "™")
            if (textBefore.endsWith("(p", ignoreCase = true)) return Pair(2, "℗")
        }

        // 7. Degree symbol: "^o" or "^0" -> "°"
        if ((charStr == "o" || charStr == "O" || charStr == "0") && textBefore.endsWith("^")) {
            return Pair(1, "°")
        }

        return null
    }

    private fun applySmartReplacement(deleteCount: Int, replacement: String) {
        try {
            audioHaptic.playClickSound()
            audioHaptic.triggerHapticFeedback()

            if (isTranslatePanelOpen) {
                val pos = translateCursorPosition.coerceIn(0, translatePanelBuffer.length)
                if (pos >= deleteCount) {
                    translatePanelBuffer.delete(pos - deleteCount, pos)
                    translateCursorPosition = pos - deleteCount
                }
                translatePanelBuffer.insert(translateCursorPosition, replacement)
                translateCursorPosition += replacement.length
                updateTranslateInputBoxVisual()
                updateSuggestions(immediate = false)
                return
            }

            val ic = currentInputConnection ?: return
            ic.beginBatchEdit()
            try {
                var deleted = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    try {
                        deleted = ic.deleteSurroundingTextInCodePoints(deleteCount, 0)
                    } catch (_: Throwable) {}
                }
                if (!deleted) {
                    try {
                        deleted = ic.deleteSurroundingText(deleteCount, 0)
                    } catch (_: Throwable) {}
                }
                if (!deleted) {
                    repeat(deleteCount) {
                        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                    }
                }
                ic.commitText(replacement, 1)
            } finally {
                ic.endBatchEdit()
            }
            composingWord.clear()
            updateSuggestions(immediate = false)
        } catch (_: Throwable) {}
    }

    private fun handleReplaceLastWithSymbol(sym: String) {
        try {
            if (sym.isEmpty()) return
            lastKeyTypingTime = System.currentTimeMillis()
            lastDeletedUndoText = null

            if (isTranslatePanelOpen) {
                val pos = translateCursorPosition.coerceIn(0, translatePanelBuffer.length)
                if (pos > 0) {
                    translatePanelBuffer.deleteCharAt(pos - 1)
                    translateCursorPosition = pos - 1
                }
                translatePanelBuffer.insert(translateCursorPosition, sym)
                translateCursorPosition += sym.length
                updateTranslateInputBoxVisual()
                updateSuggestions(immediate = false)
                return
            }

            val ic = currentInputConnection ?: return
            if (isTerminalOrRawInput()) {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                ic.commitText(sym, 1)
            } else {
                ic.beginBatchEdit()
                try {
                    var deleted = false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        try {
                            deleted = ic.deleteSurroundingTextInCodePoints(1, 0)
                        } catch (_: Throwable) {}
                    }
                    if (!deleted) {
                        try {
                            deleted = ic.deleteSurroundingText(1, 0)
                        } catch (_: Throwable) {}
                    }
                    if (!deleted) {
                        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                    }
                    ic.commitText(sym, 1)
                } finally {
                    ic.endBatchEdit()
                }
            }
            if (composingWord.isNotEmpty()) {
                composingWord.deleteCharAt(composingWord.length - 1)
            }
            if (sym.length == 1 && !sym[0].isLetterOrDigit()) {
                composingWord.clear()
            } else {
                composingWord.append(sym)
            }
            lastCommittedChar = sym.lastOrNull() ?: '\u0000'
            updateSuggestions(immediate = false)
        } catch (_: Throwable) {}
    }

    private fun computeBackwardWordSpanLength(text: String, wordCount: Int): Int {
        if (text.isEmpty() || wordCount <= 0) return 0
        var idx = text.length
        var remaining = wordCount
        while (remaining > 0 && idx > 0) {
            // Skip trailing spaces/newlines attached to word
            while (idx > 0 && text[idx - 1].isWhitespace()) {
                idx--
            }
            if (idx == 0) break
            // Consume whole word or punctuation token
            val isWord = isWordChar(text[idx - 1])
            while (idx > 0 && !text[idx - 1].isWhitespace() && isWordChar(text[idx - 1]) == isWord) {
                idx--
            }
            remaining--
        }
        return text.length - idx
    }

    private fun handleSwipeBackspaceStep(deltaWords: Int) {
        try {
            if (isTerminalOrRawInput()) return

            if (isTranslatePanelOpen) {
                if (swipeDeleteWordsCount == 0 && deltaWords > 0) {
                    val pos = translateCursorPosition.coerceIn(0, translatePanelBuffer.length)
                    swipeDeleteBaseBefore = translatePanelBuffer.substring(0, pos)
                    swipeDeleteAnchorEnd = pos
                }
                swipeDeleteWordsCount = (swipeDeleteWordsCount + deltaWords).coerceAtLeast(0)
                swipeDeleteSelectedLen = computeBackwardWordSpanLength(swipeDeleteBaseBefore, swipeDeleteWordsCount)
                if (swipeDeleteSelectedLen > 0) {
                    val preview = swipeDeleteBaseBefore.takeLast(swipeDeleteSelectedLen).trim().takeLast(18)
                    candidate2?.text = "⌫ \"$preview\""
                } else {
                    candidate2?.text = ""
                }
                return
            }

            val ic = currentInputConnection ?: return
            if (swipeDeleteWordsCount == 0 && deltaWords > 0) {
                var fullBefore = ""
                var anchorEnd = -1
                try {
                    val req = android.view.inputmethod.ExtractedTextRequest().apply {
                        token = 0
                        flags = 0
                        hintMaxLines = 500
                        hintMaxChars = 50000
                    }
                    val ext = ic.getExtractedText(req, 0)
                    if (ext != null && ext.text != null) {
                        anchorEnd = ext.selectionEnd.coerceIn(0, ext.text.length)
                        val startSlice = (anchorEnd - 400).coerceAtLeast(0)
                        fullBefore = ext.text.subSequence(startSlice, anchorEnd).toString()
                    }
                } catch (_: Throwable) {}
                if (anchorEnd < 0) {
                    fullBefore = ic.getTextBeforeCursor(400, 0)?.toString() ?: ""
                }
                swipeDeleteBaseBefore = fullBefore
                swipeDeleteAnchorEnd = anchorEnd
            }

            swipeDeleteWordsCount = (swipeDeleteWordsCount + deltaWords).coerceAtLeast(0)
            swipeDeleteSelectedLen = computeBackwardWordSpanLength(swipeDeleteBaseBefore, swipeDeleteWordsCount)

            if (swipeDeleteAnchorEnd >= 0) {
                val selStart = (swipeDeleteAnchorEnd - swipeDeleteSelectedLen).coerceAtLeast(0)
                ic.setSelection(selStart, swipeDeleteAnchorEnd)
            }

            if (swipeDeleteSelectedLen > 0) {
                val preview = swipeDeleteBaseBefore.takeLast(swipeDeleteSelectedLen).trim().replace("\n", " ").takeLast(18)
                candidate1?.text = ""
                candidate2?.text = "⌫ Hapus: \"$preview\""
                candidate3?.text = "${swipeDeleteWordsCount} kata"
            } else {
                updateSuggestions(immediate = false)
            }
        } catch (_: Throwable) {}
    }

    private fun handleSwipeBackspaceCommit() {
        try {
            val delLen = swipeDeleteSelectedLen
            val deletedSlice = if (delLen > 0 && delLen <= swipeDeleteBaseBefore.length) {
                swipeDeleteBaseBefore.takeLast(delLen)
            } else ""
            val anchorEnd = swipeDeleteAnchorEnd

            swipeDeleteWordsCount = 0
            swipeDeleteBaseBefore = ""
            swipeDeleteSelectedLen = 0
            swipeDeleteAnchorEnd = -1

            if (delLen <= 0) {
                updateSuggestions(immediate = false)
                return
            }

            if (isTranslatePanelOpen) {
                val pos = translateCursorPosition.coerceIn(0, translatePanelBuffer.length)
                val safeDel = delLen.coerceAtMost(pos)
                if (safeDel > 0) {
                    translatePanelBuffer.delete(pos - safeDel, pos)
                    translateCursorPosition = pos - safeDel
                    updateTranslateInputBoxVisual()
                }
            } else {
                val ic = currentInputConnection
                if (ic != null) {
                    ic.beginBatchEdit()
                    try {
                        val selectedNow = ic.getSelectedText(0)
                        if (!selectedNow.isNullOrEmpty() && anchorEnd >= 0) {
                            ic.commitText("", 1)
                        } else {
                            val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                                try { ic.deleteSurroundingTextInCodePoints(delLen, 0) } catch (_: Throwable) { false }
                            } else false
                            if (!ok) {
                                ic.deleteSurroundingText(delLen, 0)
                            }
                        }
                    } finally {
                        ic.endBatchEdit()
                    }
                }
            }

            composingWord.clear()
            lastCommittedChar = '\u0000'
            if (deletedSlice.isNotEmpty()) {
                lastDeletedUndoText = deletedSlice
                lastDeletedUndoTimeMs = System.currentTimeMillis()
                candidate1?.text = ""
                candidate2?.text = "↩️ Urungkan"
                candidate3?.text = "✕"
            } else {
                updateSuggestions(immediate = false)
            }
            updateAutoCapitalization()
        } catch (_: Throwable) {}
    }

    private fun handleSwipeBackspaceCancel() {
        try {
            val anchorEnd = swipeDeleteAnchorEnd
            swipeDeleteWordsCount = 0
            swipeDeleteBaseBefore = ""
            swipeDeleteSelectedLen = 0
            swipeDeleteAnchorEnd = -1
            if (anchorEnd >= 0 && !isTranslatePanelOpen && !isTerminalOrRawInput()) {
                currentInputConnection?.setSelection(anchorEnd, anchorEnd)
            }
            updateSuggestions(immediate = false)
        } catch (_: Throwable) {}
    }

    private fun handleTextEditLineBoundary(toEnd: Boolean, isSelecting: Boolean) {
        try {
            if (isTranslatePanelOpen) {
                translateCursorPosition = if (toEnd) translatePanelBuffer.length else 0
                updateTranslateInputBoxVisual()
                return
            }
            val ic = currentInputConnection ?: return
            if (!trackpadSessionActive) {
                initTrackpadSession()
            }
            val targetPos = if (toEnd) {
                val nextNl = trackpadFullText.indexOf('\n', trackpadCursorPos)
                if (nextNl >= 0) nextNl else trackpadTextLength
            } else {
                val prevNl = trackpadFullText.lastIndexOf('\n', (trackpadCursorPos - 1).coerceAtLeast(0))
                if (prevNl >= 0) prevNl + 1 else 0
            }
            if (isSelecting) {
                if (trackpadAnchorPos < 0) trackpadAnchorPos = trackpadCursorPos
                trackpadCursorPos = targetPos.coerceIn(0, trackpadTextLength)
                ic.setSelection(minOf(trackpadAnchorPos, trackpadCursorPos), maxOf(trackpadAnchorPos, trackpadCursorPos))
            } else {
                trackpadAnchorPos = -1
                trackpadCursorPos = targetPos.coerceIn(0, trackpadTextLength)
                ic.setSelection(trackpadCursorPos, trackpadCursorPos)
            }
        } catch (_: Throwable) {}
    }

    private fun handleTextEditContextAction(actionId: Int) {
        try {
            audioHaptic.playClickSound(effectType = AudioManager.FX_KEYPRESS_RETURN)
            audioHaptic.triggerHapticFeedback(skipViewHaptic = true)
            val ic = currentInputConnection ?: return

            if (actionId == android.R.id.selectAll) {
                val ok = ic.performContextMenuAction(android.R.id.selectAll)
                if (!ok) {
                    initTrackpadSession()
                    ic.setSelection(0, trackpadTextLength)
                }
                return
            }

            if (actionId == android.R.id.paste) {
                val ok = ic.performContextMenuAction(android.R.id.paste)
                if (!ok) {
                    clipboardManager.fetchCurrentClip()
                    val latest = clipboardManager.getItems().firstOrNull { !it.isImage && it.text.isNotEmpty() }?.text
                    if (!latest.isNullOrEmpty()) {
                        commitDirectText(latest)
                    }
                }
                initTrackpadSession()
                return
            }

            if (actionId == android.R.id.undo && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val ok = ic.performContextMenuAction(android.R.id.undo)
                if (!ok && !lastDeletedUndoText.isNullOrEmpty()) {
                    val t = lastDeletedUndoText
                    lastDeletedUndoText = null
                    if (!t.isNullOrEmpty()) commitDirectText(t)
                }
                initTrackpadSession()
                return
            }

            ic.performContextMenuAction(actionId)
            if (actionId == android.R.id.cut || actionId == android.R.id.copy) {
                suggestionHandler.postDelayed({ clipboardManager.fetchCurrentClip() }, 120L)
            }
            initTrackpadSession()
        } catch (_: Throwable) {}
    }

    private fun handleCharacterInput(charStr: String) {
        try {
            if (voiceDictationManager.isListening) {
                voiceDictationManager.stopListening()
            }
            lastDeletedUndoText = null
            lastKeyTypingTime = System.currentTimeMillis()

            // 1. Apple iOS Smart Punctuation (-- -> —, ... -> …, 1/2 -> ½, (c) -> ©)
            val smartPunct = checkSmartPunctuation(charStr)
            if (smartPunct != null) {
                val (deleteCount, replacement) = smartPunct
                applySmartReplacement(deleteCount, replacement)

                val isAllCapField = (currentInputEditorInfo?.inputType?.and(InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS) ?: 0) != 0
                if (isShifted && !isCapsLock && !isAllCapField) {
                    isShifted = false
                    layoutEngine.updateShiftState(false)
                    layoutEngine.updateShiftButtonVisual(false, false, isDarkMode(), prefs.themeMode)
                }
                return
            }

            val finalStr = if (FancyFontManager.currentStyle != FancyFontManager.FancyStyle.NORMAL && !isTranslatePanelOpen && charStr.length == 1) {
                FancyFontManager.transformChar(charStr[0])
            } else {
                charStr
            }

            if (isTranslatePanelOpen) {
                val pos = translateCursorPosition.coerceIn(0, translatePanelBuffer.length)
                translatePanelBuffer.insert(pos, charStr)
                translateCursorPosition = pos + charStr.length
                updateTranslateInputBoxVisual()
                tvTranslateStatus?.text = "Kalimat siap (${prefs.translateSourceLang.uppercase()} ➔ ${prefs.translateTargetLang.uppercase()})"
                updateSuggestions(immediate = false)
            } else {
                currentInputConnection?.commitText(finalStr, 1)
                if (charStr.length == 1 && !charStr[0].isLetterOrDigit() && charStr[0] != '\'' && charStr[0] != '-') {
                    composingWord.clear()
                } else {
                    composingWord.append(charStr)
                }
                updateSuggestions(immediate = false)
            }
            lastCommittedChar = charStr.lastOrNull() ?: '\u0000'

            val isAllCapField = (currentInputEditorInfo?.inputType?.and(InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS) ?: 0) != 0
            if (isShifted && !isCapsLock && !isAllCapField) {
                isShifted = false
                layoutEngine.updateShiftState(false)
                layoutEngine.updateShiftButtonVisual(false, false, isDarkMode(), prefs.themeMode)
            }
        } catch (_: Throwable) {}
    }

    private fun isNumericOrPhoneField(info: EditorInfo?): Boolean {
        if (info == null) return false
        val inputType = info.inputType
        val cls = inputType and InputType.TYPE_MASK_CLASS
        if (cls == InputType.TYPE_CLASS_NUMBER ||
            cls == InputType.TYPE_CLASS_PHONE ||
            cls == InputType.TYPE_CLASS_DATETIME
        ) {
            return true
        }
        // Also check common bank/amount/PIN hint or field name when app uses custom text inputType
        val hint = (info.hintText?.toString() ?: "").lowercase()
        val label = (info.label?.toString() ?: "").lowercase()
        val fieldName = (info.fieldName ?: "").lowercase()
        val combined = "$hint $label $fieldName"
        if (combined.contains("nominal") ||
            combined.contains("jumlah transfer") ||
            combined.contains("nomor rekening") ||
            combined.contains("no. rek") ||
            combined.contains("kode otp") ||
            combined.contains("masukkan pin") ||
            combined.contains("nomor hp") ||
            combined.contains("nomor telepon")
        ) {
            return true
        }
        return false
    }

    private fun isTerminalOrRawInput(): Boolean {
        val editor = currentInputEditorInfo ?: return false
        val pkg = (editor.packageName ?: "").lowercase()
        val type = editor.inputType
        return (type and InputType.TYPE_MASK_CLASS) == InputType.TYPE_NULL ||
               type == 0 ||
               pkg.contains("termux") ||
               pkg.contains("terminal") ||
               pkg.contains("connectbot") ||
               pkg.contains("juicessh") ||
               pkg.contains("ssh")
    }

    private fun handleBackspace() {
        try {
            lastCommittedChar = '\u0000'
            if (isTranslatePanelOpen) {
                if (translatePanelBuffer.isNotEmpty() && translateCursorPosition > 0) {
                    val pos = translateCursorPosition.coerceIn(1, translatePanelBuffer.length)
                    val charBefore = translatePanelBuffer[pos - 1]
                    val charsToDelete = if (Character.isLowSurrogate(charBefore) && pos >= 2 && Character.isHighSurrogate(translatePanelBuffer[pos - 2])) 2 else 1
                    translatePanelBuffer.delete(pos - charsToDelete, pos)
                    translateCursorPosition = pos - charsToDelete
                    updateTranslateInputBoxVisual()
                }
                updateSuggestions()
                updateAutoCapitalization()
                return
            }

            val ic = currentInputConnection
            if (isTerminalOrRawInput()) {
                if (composingWord.isNotEmpty()) {
                    composingWord.deleteCharAt(composingWord.length - 1)
                }
                if (ic != null) {
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                }
                updateSuggestions()
                updateAutoCapitalization()
                return
            }

            if (composingWord.isNotEmpty()) {
                val lastIdx = composingWord.length - 1
                val lastCh = composingWord[lastIdx]
                val charsToDel = if (Character.isLowSurrogate(lastCh) && composingWord.length >= 2 && Character.isHighSurrogate(composingWord[lastIdx - 1])) 2 else 1
                composingWord.delete(composingWord.length - charsToDel, composingWord.length)
            }

            if (ic != null) {
                val selectedText = ic.getSelectedText(0)
                if (!selectedText.isNullOrEmpty()) {
                    ic.commitText("", 1)
                } else {
                    val deleted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        ic.deleteSurroundingTextInCodePoints(1, 0)
                    } else {
                        false
                    }
                    if (!deleted) {
                        val textBefore = ic.getTextBeforeCursor(4, 0)?.toString()
                        if (!textBefore.isNullOrEmpty()) {
                            val lastChar = textBefore.last()
                            val charsToDelete = if (Character.isLowSurrogate(lastChar) && textBefore.length >= 2 && Character.isHighSurrogate(textBefore[textBefore.length - 2])) 2 else 1
                            val delOk = try { ic.deleteSurroundingText(charsToDelete, 0) } catch (_: Throwable) { false }
                            if (!delOk) {
                                sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                            }
                        } else {
                            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                        }
                    }
                }
            }

            updateSuggestions()
            updateAutoCapitalization()
        } catch (_: Throwable) {}
    }

    private fun handleSpace() {
        try {
            lastKeyTypingTime = System.currentTimeMillis()
            if (isTerminalOrRawInput()) {
                currentInputConnection?.commitText(" ", 1)
                composingWord.clear()
                lastFinishedWord = ""
                updateSuggestions(immediate = false)
                return
            }

            // Single Binder IPC read per spacebar press (reused across smart punctuation, auto-correct, double-space & auto-cap)
            val ic = currentInputConnection
            val textBeforeCursor = if (isTranslatePanelOpen) {
                val pos = translateCursorPosition.coerceIn(0, translatePanelBuffer.length)
                if (pos > 0) translatePanelBuffer.substring(0, pos) else ""
            } else {
                ic?.getTextBeforeCursor(64, 0)?.toString() ?: composingWord.toString()
            }

            // 0. Smart Punctuation on Space (e.g. "->" -> "⟶ ", "--" -> "— ", "1/2" -> "½ ")
            if (prefs.isSmartPunctuationEnabled && textBeforeCursor.isNotEmpty()) {
                val spaceReplacement: Pair<Int, String>? = when {
                    textBeforeCursor.endsWith("<->") -> Pair(3, "⟷ ")
                    textBeforeCursor.endsWith("<=>") -> Pair(3, "⇔ ")
                    textBeforeCursor.endsWith("-->") -> Pair(3, "⟶ ")
                    textBeforeCursor.endsWith("->") -> Pair(2, "⟶ ")
                    textBeforeCursor.endsWith("- >") -> Pair(3, "⟶ ")
                    textBeforeCursor.endsWith("==>") -> Pair(3, "⇒ ")
                    textBeforeCursor.endsWith("=>") -> Pair(2, "⇒ ")
                    textBeforeCursor.endsWith("= >") -> Pair(3, "⇒ ")
                    textBeforeCursor.endsWith("<--") -> Pair(3, "⟵ ")
                    textBeforeCursor.endsWith("<-") -> Pair(2, "⟵ ")
                    textBeforeCursor.endsWith("< -") -> Pair(3, "⟵ ")
                    textBeforeCursor.endsWith("<==") -> Pair(3, "⇐ ")
                    textBeforeCursor.endsWith("<=") -> Pair(2, "≤ ")
                    textBeforeCursor.endsWith("!=") -> Pair(2, "≠ ")
                    textBeforeCursor.endsWith(">=") -> Pair(2, "≥ ")
                    textBeforeCursor.endsWith("+-") -> Pair(2, "± ")
                    textBeforeCursor.endsWith("--") -> Pair(2, "— ")
                    textBeforeCursor.endsWith("...") -> Pair(3, "… ")
                    textBeforeCursor.endsWith("1/2") -> Pair(3, "½ ")
                    textBeforeCursor.endsWith("1/4") -> Pair(3, "¼ ")
                    textBeforeCursor.endsWith("3/4") -> Pair(3, "¾ ")
                    textBeforeCursor.endsWith("1/3") -> Pair(3, "⅓ ")
                    textBeforeCursor.endsWith("2/3") -> Pair(3, "⅔ ")
                    textBeforeCursor.endsWith("(.)") -> Pair(3, "• ")
                    textBeforeCursor.endsWith("(*)") -> Pair(3, "• ")
                    textBeforeCursor.endsWith("(c)", true) -> Pair(3, "© ")
                    textBeforeCursor.endsWith("(r)", true) -> Pair(3, "® ")
                    textBeforeCursor.endsWith("(tm)", true) -> Pair(4, "™ ")
                    textBeforeCursor.endsWith("(p)", true) -> Pair(3, "℗ ")
                    else -> null
                }

                if (spaceReplacement != null) {
                    val (delLen, repStr) = spaceReplacement
                    applySmartReplacement(delLen, repStr)
                    return
                }
            }

            val (activeWord, _) = if (textBeforeCursor.isNotEmpty()) {
                extractWordsFromContext(textBeforeCursor)
            } else {
                Pair(composingWord.toString(), "")
            }

            // 1. Apple Text Replacement on Space (e.g. "otw" -> "On the way")
            if (activeWord.isNotEmpty()) {
                val replacement = textReplacementManager.getReplacement(activeWord)
                if (replacement != null) {
                    val len = activeWord.length
                    if (isTranslatePanelOpen) {
                        val pos = translateCursorPosition.coerceIn(0, translatePanelBuffer.length)
                        if (pos >= len) {
                            translatePanelBuffer.delete(pos - len, pos)
                            translateCursorPosition = pos - len
                        }
                        translatePanelBuffer.insert(translateCursorPosition, "$replacement ")
                        translateCursorPosition += replacement.length + 1
                        updateTranslateInputBoxVisual()
                    } else {
                        ic?.let { conn ->
                            conn.beginBatchEdit()
                            try {
                                conn.deleteSurroundingText(len, 0)
                                conn.commitText("$replacement ", 1)
                            } finally {
                                conn.endBatchEdit()
                            }
                        }
                    }
                    correctionEngine.recordWordUsage(replacement, 2, forceLearn = true)
                    lastFinishedWord = replacement
                    composingWord.clear()
                    lastCommittedChar = ' '
                    updateSuggestions(immediate = false)
                    updateAutoCapitalization()
                    return
                }
            }

            // 2. Apple Auto-Correction on Spacebar (synchronous & race-free against 20ms UI debounce)
            val hasInternalCaseOrDigit = activeWord.any { it.isDigit() } || activeWord.drop(1).any { it.isUpperCase() }
            if (FancyFontManager.currentStyle == FancyFontManager.FancyStyle.NORMAL &&
                prefs.isAutoCorrectEnabled &&
                activeWord.length >= 3 &&
                !hasInternalCaseOrDigit
            ) {
                val isMidWordCursor = if (!isTranslatePanelOpen) {
                    val afterCh = ic?.getTextAfterCursor(1, 0)?.firstOrNull()
                    afterCh != null && isWordChar(afterCh)
                } else false

                val bestCorrection = if (!isMidWordCursor) {
                    correctionEngine.getBestAutoCorrection(activeWord, prefs.activeLanguage)
                } else null

                if (bestCorrection != null && !bestCorrection.equals(activeWord, ignoreCase = true)) {
                    val formattedTarget = formatCandidateCase(bestCorrection, activeWord)
                    val len = activeWord.length
                    if (isTranslatePanelOpen) {
                        val pos = translateCursorPosition.coerceIn(0, translatePanelBuffer.length)
                        if (pos >= len) {
                            translatePanelBuffer.delete(pos - len, pos)
                            translateCursorPosition = pos - len
                        }
                        translatePanelBuffer.insert(translateCursorPosition, "$formattedTarget ")
                        translateCursorPosition += formattedTarget.length + 1
                        updateTranslateInputBoxVisual()
                    } else {
                        ic?.let { conn ->
                            conn.beginBatchEdit()
                            try {
                                conn.deleteSurroundingText(len, 0)
                                conn.commitText("$formattedTarget ", 1)
                            } finally {
                                conn.endBatchEdit()
                            }
                        }
                    }
                    correctionEngine.recordWordUsage(bestCorrection, 2, forceLearn = true)
                    lastFinishedWord = bestCorrection
                    composingWord.clear()
                    lastCommittedChar = ' '
                    updateSuggestions(immediate = false)
                    return
                }
            }

            if (activeWord.length >= 2) {
                correctionEngine.recordWordUsage(activeWord, 1)
            }
            if (activeWord.isNotEmpty()) {
                lastFinishedWord = activeWord
            }
            lastCommittedChar = ' '

            val preSpaceText = textBeforeCursor
            val isSentenceEndingBeforeSpace = preSpaceText.isNotEmpty() && (
                preSpaceText.endsWith(".") || preSpaceText.endsWith("?") ||
                preSpaceText.endsWith("!") || preSpaceText.endsWith("…") ||
                preSpaceText.endsWith(".\"") || preSpaceText.endsWith("?\"") ||
                preSpaceText.endsWith("!\"") || preSpaceText.endsWith(".\'") ||
                preSpaceText.endsWith("?\'") || preSpaceText.endsWith("!\'") ||
                preSpaceText.endsWith(".)") || preSpaceText.endsWith("?)") ||
                preSpaceText.endsWith("!)")
            )

            val isCapWords = ((currentInputEditorInfo?.inputType ?: 0) and InputType.TYPE_TEXT_FLAG_CAP_WORDS) != 0
            val shouldCapAfterSpace = !isCapsLock && prefs.isAutoCapitalizationEnabled &&
                (isSentenceEndingBeforeSpace || isCapWords || preSpaceText.isBlank() || preSpaceText.endsWith("\n") || preSpaceText.endsWith("\r"))

            if (isTranslatePanelOpen) {
                val pos = translateCursorPosition.coerceIn(0, translatePanelBuffer.length)
                val now = System.currentTimeMillis()
                if (prefs.isDoubleSpacePeriodEnabled && (now - lastSpacePressTime < 500) && composingWord.isEmpty() && pos > 0 && translatePanelBuffer[pos - 1] == ' ' && (pos < 2 || translatePanelBuffer[pos - 2] != '.')) {
                    translatePanelBuffer.delete(pos - 1, pos)
                    translatePanelBuffer.insert(pos - 1, ". ")
                    translateCursorPosition = pos + 1
                    lastSpacePressTime = 0
                    updateTranslateInputBoxVisual()
                    if (!isCapsLock && prefs.isAutoCapitalizationEnabled) {
                        isShifted = true
                        layoutEngine.updateShiftState(true)
                        layoutEngine.updateShiftButtonVisual(true, false, isDarkMode(), prefs.themeMode)
                    }
                    updateSuggestions(immediate = false)
                    return
                }
                lastSpacePressTime = now
                translatePanelBuffer.insert(pos, " ")
                translateCursorPosition = pos + 1
                updateTranslateInputBoxVisual()
                if (isShifted != shouldCapAfterSpace && !isCapsLock) {
                    isShifted = shouldCapAfterSpace
                    layoutEngine.updateShiftState(isShifted)
                    layoutEngine.updateShiftButtonVisual(isShifted, false, isDarkMode(), prefs.themeMode)
                }
                updateSuggestions(immediate = false)
                return
            }

            val now = System.currentTimeMillis()
            if (prefs.isDoubleSpacePeriodEnabled && (now - lastSpacePressTime < 500) && composingWord.isEmpty() && textBeforeCursor.endsWith(" ") && !textBeforeCursor.endsWith(". ")) {
                ic?.beginBatchEdit()
                try {
                    ic?.deleteSurroundingText(1, 0)
                    ic?.commitText(". ", 1)
                } finally {
                    ic?.endBatchEdit()
                }
                lastSpacePressTime = 0
                if (!isCapsLock && prefs.isAutoCapitalizationEnabled) {
                    isShifted = true
                    layoutEngine.updateShiftState(true)
                    layoutEngine.updateShiftButtonVisual(true, false, isDarkMode(), prefs.themeMode)
                }
                updateSuggestions(immediate = false)
                return
            }

            lastSpacePressTime = now
            ic?.commitText(" ", 1)
            composingWord.clear()
            if (!isCapsLock && isShifted != shouldCapAfterSpace) {
                isShifted = shouldCapAfterSpace
                layoutEngine.updateShiftState(isShifted)
                layoutEngine.updateShiftButtonVisual(isShifted, false, isDarkMode(), prefs.themeMode)
            }
            updateSuggestions(immediate = false)
        } catch (_: Throwable) {}
    }

    // Dynamic Enter / Return Key handling (Search, WhatsApp new line, Send support)
    private fun handleReturn() {
        try {
            lastCommittedChar = '\n'
            val (activeWord, _) = getTypingContext()
            if (activeWord.length >= 2) {
                correctionEngine.recordWordUsage(activeWord, 1)
            }

            if (isTranslatePanelOpen && translatePanelBuffer.isNotBlank()) {
                sendTranslatedSentence()
                return
            }

            val ic = currentInputConnection ?: return
            val info = currentInputEditorInfo

            // Commit/finish any pending composing text so target field has complete input
            ic.finishComposingText()
            composingWord.clear()

            if (info == null) {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                updateSuggestions()
                updateAutoCapitalization()
                return
            }

            if (isTerminalOrRawInput()) {
                // Termux / Terminal PTY: Always send standard hardware enter key
                sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                updateSuggestions()
                updateAutoCapitalization()
                return
            }

            val imeAction = info.imeOptions and EditorInfo.IME_MASK_ACTION
            val variation = info.inputType and InputType.TYPE_MASK_VARIATION
            val isMultiLine = (info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
            val hasNoEnterAction = (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0

            val isSearchAction = (imeAction == EditorInfo.IME_ACTION_SEARCH) ||
                    (variation == InputType.TYPE_TEXT_VARIATION_FILTER) ||
                    (info.actionId == EditorInfo.IME_ACTION_SEARCH)

            if (isSearchAction) {
                // Play Store search or filter search field: Execute Search Action
                val handled = ic.performEditorAction(EditorInfo.IME_ACTION_SEARCH)
                if (!handled) {
                    if (!sendDefaultEditorAction(false)) {
                        sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                    }
                }
            } else if (hasNoEnterAction) {
                // App explicitly requested NO action on enter key (e.g. WhatsApp with Enter is send OFF)
                if (isMultiLine) {
                    ic.commitText("\n", 1)
                } else {
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                }
            } else if (isMultiLine) {
                // Multiline chat fields (WhatsApp, Telegram, Notes, Messages):
                // If user enabled "Enter is send" in WhatsApp:
                if (imeAction == EditorInfo.IME_ACTION_SEND) {
                    val handled = ic.performEditorAction(EditorInfo.IME_ACTION_SEND)
                    if (!handled) {
                        ic.commitText("\n", 1)
                    }
                } else {
                    // Always insert a clean newline in multiline fields!
                    ic.commitText("\n", 1)
                }
            } else {
                // Single-line inputs: execute editor actions
                val targetAction = when {
                    imeAction == EditorInfo.IME_ACTION_GO || variation == InputType.TYPE_TEXT_VARIATION_URI -> EditorInfo.IME_ACTION_GO
                    imeAction == EditorInfo.IME_ACTION_SEND -> EditorInfo.IME_ACTION_SEND
                    imeAction == EditorInfo.IME_ACTION_NEXT -> EditorInfo.IME_ACTION_NEXT
                    imeAction == EditorInfo.IME_ACTION_DONE -> EditorInfo.IME_ACTION_DONE
                    info.actionId != 0 -> info.actionId
                    imeAction != EditorInfo.IME_ACTION_NONE && imeAction != EditorInfo.IME_ACTION_UNSPECIFIED -> imeAction
                    else -> EditorInfo.IME_ACTION_NONE
                }

                if (targetAction != EditorInfo.IME_ACTION_NONE) {
                    val handled = ic.performEditorAction(targetAction)
                    if (!handled) {
                        if (!sendDefaultEditorAction(false)) {
                            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                        }
                    }
                } else {
                    if (!sendDefaultEditorAction(true)) {
                        sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                    }
                }
            }

            updateSuggestions()
            if ((isMultiLine || (!isSearchAction && !isTerminalOrRawInput())) && !isCapsLock && prefs.isAutoCapitalizationEnabled) {
                isShifted = true
                layoutEngine.updateShiftState(true)
                layoutEngine.updateShiftButtonVisual(true, false, isDarkMode(), prefs.themeMode)
            } else {
                updateAutoCapitalization()
            }
        } catch (_: Throwable) {}
    }

    private fun handleEmojiAction(emoji: String) {
        try {
            audioHaptic.playClickSound()
            audioHaptic.triggerHapticFeedback()

            if (emoji == "ACTION_BACKSPACE") {
                handleBackspace()
            } else {
                commitDirectText(emoji)
            }
        } catch (_: Throwable) {}
    }

    private fun sendStickerToApp(stickerFile: java.io.File) {
        try {
            audioHaptic.playClickSound()
            audioHaptic.triggerHapticFeedback()

            val success = stickerManager.sendSticker(
                currentInputConnection,
                currentInputEditorInfo,
                stickerFile
            )

            if (!success) {
                android.widget.Toast.makeText(
                    this,
                    "Aplikasi ini tidak mendukung stiker langsung",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        } catch (_: Throwable) {}
    }

    private fun sendClipboardImage(item: com.maoneart.ioskeyboard.clipboard.ClipboardItem): Boolean {
        return try {
            val path = item.imagePath ?: return false
            val file = java.io.File(path)
            if (!file.exists()) return false

            audioHaptic.playClickSound()
            audioHaptic.triggerHapticFeedback()

            val success = stickerManager.sendImage(
                currentInputConnection,
                currentInputEditorInfo,
                file,
                item.mimeType
            )

            if (!success) {
                android.widget.Toast.makeText(
                    this,
                    "Aplikasi ini tidak mendukung kirim gambar langsung",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
            success
        } catch (_: Throwable) {
            false
        }
    }

    private fun openStickerUploadScreen() {
        try {
            audioHaptic.playClickSound()
            audioHaptic.triggerHapticFeedback()
            val intent = Intent(this, com.maoneart.ioskeyboard.sticker.StickerUploadActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                putExtra("auto_open_picker", true)
            }
            startActivity(intent)
        } catch (_: Throwable) {}
    }

    private fun commitDirectText(text: String) {
        try {
            if (isTranslatePanelOpen) {
                val pos = translateCursorPosition.coerceIn(0, translatePanelBuffer.length)
                translatePanelBuffer.insert(pos, text)
                translateCursorPosition = pos + text.length
                updateTranslateInputBoxVisual()
                updateSuggestions()
            } else {
                currentInputConnection?.commitText(text, 1)
                composingWord.clear()
                updateSuggestions()
            }
        } catch (_: Throwable) {}
    }

    /**
     * Context extraction for Predictive Typing & Typo Correction:
     * Returns Pair(currentWordBeingTyped, lastFinishedWordBeforeSpace)
     */
    private fun getTypingContext(): Pair<String, String> {
        try {
            if (isTranslatePanelOpen) {
                val pos = translateCursorPosition.coerceIn(0, translatePanelBuffer.length)
                val textBefore = translatePanelBuffer.substring(0, pos)
                if (textBefore.isEmpty()) return Pair("", "")
                return extractWordsFromContext(textBefore)
            }

            if (isTerminalOrRawInput()) {
                return Pair(composingWord.toString(), "")
            }

            val ic = currentInputConnection
            val chars = ic?.getTextBeforeCursor(64, 0)
            if (chars == null) {
                return Pair(composingWord.toString(), "")
            }
            val textBefore = chars.toString()
            if (textBefore.isEmpty()) {
                composingWord.clear()
                return Pair("", "")
            }

            val extracted = extractWordsFromContext(textBefore)
            composingWord.clear()
            if (extracted.first.isNotEmpty()) {
                composingWord.append(extracted.first)
            }
            return extracted
        } catch (_: Throwable) {
            return Pair(composingWord.toString(), "")
        }
    }

    private fun isWordChar(c: Char): Boolean {
        return c.isLetterOrDigit() || c == '\'' || c == '-'
    }

    private fun extractWordsFromContext(textBefore: String): Pair<String, String> {
        if (textBefore.isEmpty()) return Pair("", "")

        // If cursor directly follows non-word character (e.g. whitespace or punctuation):
        if (!isWordChar(textBefore.last())) {
            val trimmed = textBefore.trimEnd { !isWordChar(it) }
            if (trimmed.isEmpty()) return Pair("", "")
            var i = trimmed.length - 1
            while (i >= 0 && isWordChar(trimmed[i])) {
                i--
            }
            val lastWord = trimmed.substring(i + 1)
            return Pair("", lastWord)
        }

        // Otherwise, cursor is at the end of a word being typed or backspaced:
        var i = textBefore.length - 1
        while (i >= 0 && isWordChar(textBefore[i])) {
            i--
        }
        val currentWord = textBefore.substring(i + 1)

        // Also find previous word before this current word
        val priorText = textBefore.substring(0, (i + 1).coerceAtLeast(0)).trimEnd { !isWordChar(it) }
        var j = priorText.length - 1
        while (j >= 0 && isWordChar(priorText[j])) {
            j--
        }
        val previousWord = if (priorText.isNotEmpty()) priorText.substring(j + 1) else ""

        return Pair(currentWord, previousWord)
    }

    /**
     * Updates QuickType Candidate Bar:
     * - In-word typing -> Typo correction, Slang expansion, Prefix completions (debounced 20ms)
     * - Space boundary / backspace -> Next-Word Prediction / Instant Update
     */
    private fun updateSuggestions(immediate: Boolean = true) {
        if (!immediate) {
            suggestionRunnable?.let { suggestionHandler.removeCallbacks(it) }
            val r = Runnable { executeSuggestionUpdate() }
            suggestionRunnable = r
            suggestionHandler.postDelayed(r, 20L)
            return
        }
        suggestionRunnable?.let { suggestionHandler.removeCallbacks(it) }
        executeSuggestionUpdate()
    }

    private fun executeSuggestionUpdate() {
        try {
            if (isEmojiSearchMode) {
                updateEmojiSearchCandidates()
                return
            }

            if (isTerminalOrRawInput()) {
                candidate1?.text = ""
                candidate2?.text = ""
                candidate3?.text = ""
                return
            }

            if (!prefs.isPredictiveTextEnabled) {
                candidate1?.text = ""
                candidate2?.text = ""
                candidate3?.text = ""
                return
            }

            val now = System.currentTimeMillis()
            // Fast-path during active rapid burst typing: avoid synchronous Binder IPC stalls on UI thread
            val isFastLocalBurst = !isTranslatePanelOpen &&
                composingWord.length >= 2 &&
                (now - lastKeyTypingTime < 140L)

            val (beforeWord, previousWord) = if (isFastLocalBurst) {
                Pair(composingWord.toString(), lastFinishedWord)
            } else {
                getTypingContext()
            }

            val midWordSuffix = if (!isFastLocalBurst && !isTranslatePanelOpen && !isTerminalOrRawInput() && beforeWord.isNotEmpty()) {
                val afterChars = currentInputConnection?.getTextAfterCursor(32, 0)?.toString() ?: ""
                if (afterChars.isNotEmpty() && isWordChar(afterChars[0])) {
                    afterChars.takeWhile { isWordChar(it) }
                } else ""
            } else ""
            val currentWord = beforeWord + midWordSuffix

            // 0A. Instant In-Keyboard Math Calculator (zero-IPC unless digits/math operators are involved)
            val mightBeMath = prefs.isCalculatorEnabled && (
                currentWord.any { it.isDigit() } ||
                lastCommittedChar.isDigit() ||
                lastCommittedChar in charArrayOf('=', '+', '-', '*', '/', 'x', 'X', '×', '÷')
            )
            val mathExprCandidate = if (mightBeMath) {
                try {
                    val rawContext = if (isTranslatePanelOpen) {
                        val pos = translateCursorPosition.coerceIn(0, translatePanelBuffer.length)
                        translatePanelBuffer.substring(0, pos)
                    } else {
                        currentInputConnection?.getTextBeforeCursor(40, 0)?.toString() ?: currentWord
                    }
                    evaluateInlineMath(rawContext)
                } catch (_: Throwable) { null }
            } else null

            if (mathExprCandidate != null) {
                suggestionGeneration.incrementAndGet()
                candidate1?.text = "🧮 = ${mathExprCandidate.second}"
                candidate2?.text = "🧮 = ${mathExprCandidate.first}"
                candidate3?.text = currentWord
                return
            }

            // 0A-Undo. One-Tap Undo Pill right after Swipe-Backspace Word Delete
            if (!lastDeletedUndoText.isNullOrEmpty() && (now - lastDeletedUndoTimeMs) < 9000L && currentWord.isEmpty()) {
                suggestionGeneration.incrementAndGet()
                candidate1?.text = ""
                candidate2?.text = "↩️ Urungkan"
                candidate3?.text = "✕"
                return
            }

            // 0B. Gboard-style Recent Screenshot Pill when input is empty & fresh screenshot exists
            val freshScreenshot = if (currentWord.isEmpty() && !isTerminalOrRawInput()) clipboardManager.getRecentScreenshot() else null
            if (freshScreenshot != null) {
                suggestionGeneration.incrementAndGet()
                candidate1?.text = "📸 Screenshot Baru"
                candidate2?.text = "📸 Kirim Screenshot"
                candidate3?.text = "✕"
                return
            }

            val lang = prefs.activeLanguage
            val shouldCapNext = currentWord.isEmpty() && (isShifted || (!isFastLocalBurst && shouldAutoCapitalize()))
            val freshClip = if (currentWord.isEmpty()) clipboardManager.getRecentFreshClip() else null
            val gen = suggestionGeneration.incrementAndGet()

            // Offload heavy KBBI prefix search, Typo Buster Damerau-Levenshtein & emoji prediction off UI thread
            // so the 120 FPS touch & typing loop is NEVER stalled by dictionary lookup.
            serviceScope.launch(Dispatchers.Default) {
                try {
                    if (gen != suggestionGeneration.get()) return@launch

                    val nextChars = if (currentWord.isNotEmpty()) {
                        correctionEngine.predictNextCharacters(currentWord, lang)
                    } else emptySet()

                    if (!freshClip.isNullOrEmpty()) {
                        val cleanSingleLine = freshClip.replace("\n", " ").trim()
                        val shortLabel = if (cleanSingleLine.length > 18) cleanSingleLine.take(18) + "…" else cleanSingleLine
                        val nextSuggs = if (previousWord.isNotEmpty()) {
                            correctionEngine.getNextWordPredictions(previousWord, lang)
                        } else {
                            correctionEngine.getSuggestions("", lang)
                        }
                        val c1 = nextSuggs.getOrNull(0) ?: ""
                        val c2 = "📋 $shortLabel"
                        val c3 = nextSuggs.getOrNull(1) ?: ""
                        withContext(Dispatchers.Main) {
                            if (gen == suggestionGeneration.get()) {
                                layoutEngine.updatePredictedNextChars(nextChars)
                                candidate1?.text = c1
                                candidate2?.text = c2
                                candidate3?.text = c3
                            }
                        }
                        return@launch
                    }

                    val suggestions = if (currentWord.isNotEmpty()) {
                        val shortcutMatch = textReplacementManager.getReplacement(currentWord)
                        val rawSuggs = correctionEngine.getSuggestions(currentWord, lang)
                        if (shortcutMatch != null) {
                            val list = mutableListOf<String>()
                            list.add("⚡ $shortcutMatch")
                            list.addAll(rawSuggs.filter { !it.equals(shortcutMatch, ignoreCase = true) })
                            list
                        } else {
                            rawSuggs
                        }
                    } else if (previousWord.isNotEmpty()) {
                        correctionEngine.getNextWordPredictions(previousWord, lang)
                    } else {
                        correctionEngine.getSuggestions("", lang)
                    }

                    if (gen != suggestionGeneration.get()) return@launch

                    var out1 = ""
                    var out2 = ""
                    var out3 = ""

                    if (suggestions.isNotEmpty()) {
                        val refWord = if (currentWord.isNotEmpty()) currentWord else ""
                        val contextualEmojis = com.maoneart.ioskeyboard.emoji.EmojiSearchEngine.getContextualEmojis(
                            if (currentWord.isNotEmpty()) currentWord else previousWord
                        )

                        if (contextualEmojis.isNotEmpty()) {
                            out3 = contextualEmojis[0]
                            if (suggestions.isNotEmpty()) {
                                out2 = formatCandidateCase(suggestions[0], refWord, shouldCapNext)
                            }
                            if (suggestions.size >= 2) {
                                out1 = formatCandidateCase(suggestions[1], refWord, shouldCapNext)
                            } else if (suggestions.size == 1) {
                                out1 = formatCandidateCase(suggestions[0], refWord, shouldCapNext)
                            }
                        } else if (currentWord.isNotEmpty() && !correctionEngine.isKnownWord(currentWord, lang)) {
                            val top = suggestions.firstOrNull() ?: currentWord
                            val topClean = top.removePrefix("⚡ ").removePrefix("✦ ").trim()
                            val isTopShortcut = top.startsWith("⚡ ")
                            val isTopRelevant = isTopShortcut ||
                                topClean.equals(currentWord, ignoreCase = true) ||
                                topClean.startsWith(currentWord, ignoreCase = true) ||
                                correctionEngine.isCorrectionMatch(currentWord, topClean, lang)

                            if (isTopRelevant && !topClean.equals(currentWord, ignoreCase = true)) {
                                out1 = currentWord
                                out2 = formatCandidateCase(top, refWord, shouldCapNext)
                                val third = suggestions.drop(1).firstOrNull { !it.equals(currentWord, ignoreCase = true) }
                                out3 = if (third != null) formatCandidateCase(third, refWord, shouldCapNext) else ""
                            } else {
                                out2 = currentWord
                                val alt1 = suggestions.firstOrNull { !it.equals(currentWord, ignoreCase = true) }
                                val alt2 = suggestions.drop(1).firstOrNull { !it.equals(currentWord, ignoreCase = true) && !it.equals(alt1, ignoreCase = true) }
                                out1 = if (alt1 != null) formatCandidateCase(alt1, refWord, shouldCapNext) else ""
                                out3 = if (alt2 != null) formatCandidateCase(alt2, refWord, shouldCapNext) else ""
                            }
                        } else if (suggestions.size == 1) {
                            out2 = formatCandidateCase(suggestions[0], refWord, shouldCapNext)
                        } else if (suggestions.size == 2) {
                            out1 = formatCandidateCase(suggestions[1], refWord, shouldCapNext)
                            out2 = formatCandidateCase(suggestions[0], refWord, shouldCapNext)
                        } else {
                            out1 = formatCandidateCase(suggestions[1], refWord, shouldCapNext)
                            out2 = formatCandidateCase(suggestions[0], refWord, shouldCapNext)
                            out3 = formatCandidateCase(suggestions[2], refWord, shouldCapNext)
                        }
                    }

                    withContext(Dispatchers.Main) {
                        if (gen == suggestionGeneration.get()) {
                            layoutEngine.updatePredictedNextChars(nextChars)
                            candidate1?.text = out1
                            candidate2?.text = out2
                            candidate3?.text = out3
                        }
                    }
                } catch (_: Throwable) {}
            }
        } catch (_: Throwable) {}
    }

    private fun formatCandidateCase(candidate: String, original: String, forceCapitalizeFirst: Boolean = false): String {
        if (candidate.isEmpty()) return candidate
        if (candidate.startsWith("⚡ ")) {
            val phrase = candidate.removePrefix("⚡ ").trim()
            val formatted = if (forceCapitalizeFirst || (original.isNotEmpty() && original[0].isUpperCase())) {
                phrase.replaceFirstChar { it.uppercase() }
            } else {
                phrase
            }
            return "⚡ $formatted"
        }
        if (candidate.startsWith("✦ ")) return candidate
        if (original.isNotEmpty() && original.all { it.isUpperCase() } && original.length > 1) {
            return candidate.uppercase()
        }
        if (forceCapitalizeFirst || (original.isNotEmpty() && original[0].isUpperCase())) {
            return candidate.replaceFirstChar { it.uppercase() }
        }
        return candidate
    }

    private fun isEmojiCandidate(str: String): Boolean {
        val t = str.trim()
        if (t.isEmpty()) return false
        val cp = t.codePointAt(0)
        return (Character.charCount(cp) == t.length || t.length <= 4) &&
               (cp in 0x1F300..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x1F600..0x1F64F || cp in 0x1F900..0x1F9FF)
    }

    private fun selectCandidate(candidate: String?) {
        try {
            if (candidate.isNullOrBlank()) return
            audioHaptic.playClickSound()
            audioHaptic.triggerHapticFeedback()

            var cleanCandidate = candidate.trim()

            if (isEmojiSearchMode) {
                if (cleanCandidate == "✕ Keluar" || cleanCandidate == "✕") {
                    exitEmojiSearch()
                    return
                }
                if (cleanCandidate.startsWith("🔍") || cleanCandidate.startsWith("Ketik:")) {
                    return
                }
                commitDirectText(cleanCandidate)
                audioHaptic.triggerHapticFeedback()
                return
            }

            if (isEmojiCandidate(cleanCandidate)) {
                val ic = currentInputConnection
                if (isTranslatePanelOpen) {
                    val pos = translateCursorPosition.coerceIn(0, translatePanelBuffer.length)
                    val (currentWord, _) = getTypingContext()
                    val lengthToDelete = currentWord.length
                    if (lengthToDelete > 0 && pos >= lengthToDelete) {
                        translatePanelBuffer.delete(pos - lengthToDelete, pos)
                        translateCursorPosition = pos - lengthToDelete
                    }
                    translatePanelBuffer.insert(translateCursorPosition, "$cleanCandidate ")
                    translateCursorPosition += cleanCandidate.length + 1
                    updateTranslateInputBoxVisual()
                } else if (ic != null) {
                    ic.beginBatchEdit()
                    try {
                        val textBefore = ic.getTextBeforeCursor(40, 0)?.toString() ?: ""
                        val (currentWord, _) = extractWordsFromContext(textBefore)
                        val wordToDelete = if (currentWord.isNotEmpty()) currentWord else (if (composingWord.isNotEmpty()) composingWord.toString() else "")
                        if (wordToDelete.isNotEmpty()) {
                            // Apple iOS QuickType: replace the typed word (e.g., "senyum") with the emoji!
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                                try {
                                    ic.deleteSurroundingTextInCodePoints(wordToDelete.length, 0)
                                } catch (_: Throwable) {
                                    ic.deleteSurroundingText(wordToDelete.length, 0)
                                }
                            } else {
                                ic.deleteSurroundingText(wordToDelete.length, 0)
                            }
                        }
                        ic.commitText("$cleanCandidate ", 1)
                    } finally {
                        ic.endBatchEdit()
                    }
                }
                composingWord.clear()
                updateSuggestions()
                return
            }

            // Handle Swipe-Backspace Undo Pill ("↩️ Urungkan")
            if (cleanCandidate == "↩️ Urungkan") {
                val undoText = lastDeletedUndoText
                lastDeletedUndoText = null
                if (!undoText.isNullOrEmpty()) {
                    commitDirectText(undoText)
                } else {
                    updateSuggestions(immediate = true)
                }
                return
            }

            if (cleanCandidate == "✕" && !lastDeletedUndoText.isNullOrEmpty()) {
                lastDeletedUndoText = null
                updateSuggestions(immediate = true)
                return
            }

            // Handle Recent Screenshot Pill ("📸 ...")
            if (cleanCandidate.startsWith("📸 ")) {
                val sc = clipboardManager.getRecentScreenshot()
                if (sc != null) {
                    val sent = sendClipboardImage(sc)
                    if (sent) {
                        clipboardManager.consumeRecentScreenshot()
                    }
                }
                updateSuggestions(immediate = true)
                return
            }

            // Dismiss Screenshot / Smart Paste pill ("✕")
            if (cleanCandidate == "✕" && clipboardManager.getRecentScreenshot() != null) {
                clipboardManager.consumeRecentScreenshot()
                updateSuggestions(immediate = true)
                return
            }

            // Handle iOS 18 Smart Paste Pill ("📋 ...")
            if (cleanCandidate.startsWith("📋 ")) {
                val fullClip = clipboardManager.getRecentFreshClip()
                    ?: clipboardManager.getItems().firstOrNull()?.text
                    ?: cleanCandidate.removePrefix("📋 ").trim()
                clipboardManager.consumeFreshClip()
                commitDirectText(fullClip)
                return
            }

            // Handle Instant Math Calculator Result ("🧮 = ...")
            if (cleanCandidate.startsWith("🧮 = ")) {
                val resultValue = cleanCandidate.removePrefix("🧮 = ").trim()
                val ic = currentInputConnection
                if (isTranslatePanelOpen) {
                    val pos = translateCursorPosition.coerceIn(0, translatePanelBuffer.length)
                    val before = translatePanelBuffer.substring(0, pos)
                    val eqSuffix = if (before.trimEnd().endsWith("=")) "" else " = "
                    val insertStr = if (before.trimEnd().endsWith("=")) " $resultValue" else "$eqSuffix$resultValue"
                    translatePanelBuffer.insert(pos, insertStr)
                    translateCursorPosition = pos + insertStr.length
                    updateTranslateInputBoxVisual()
                } else if (ic != null) {
                    val before = ic.getTextBeforeCursor(40, 0)?.toString() ?: ""
                    val insertStr = if (before.trimEnd().endsWith("=")) " $resultValue " else " = $resultValue "
                    ic.commitText(insertStr, 1)
                }
                composingWord.clear()
                updateSuggestions()
                return
            }

            if (cleanCandidate.startsWith("⚡ ")) {
                cleanCandidate = cleanCandidate.removePrefix("⚡ ").trim()
            }
            if (cleanCandidate.startsWith("✦ ")) {
                cleanCandidate = cleanCandidate.removePrefix("✦ ").trim()
            }

            if (FancyFontManager.currentStyle != FancyFontManager.FancyStyle.NORMAL && !isTranslatePanelOpen) {
                cleanCandidate = FancyFontManager.transformText(cleanCandidate)
            }

            val ic = currentInputConnection

            // Dynamic Self-Learning: Catat kata yang dipilih pengguna dengan prioritas frekuensi tinggi!
            correctionEngine.recordWordUsage(cleanCandidate, 2, forceLearn = true)

            if (isTranslatePanelOpen) {
                val (beforeWord, previousWord) = getTypingContext()
            val midWordSuffix = if (!isTranslatePanelOpen && !isTerminalOrRawInput() && beforeWord.isNotEmpty()) {
                val afterChars = currentInputConnection?.getTextAfterCursor(32, 0)?.toString() ?: ""
                if (afterChars.isNotEmpty() && isWordChar(afterChars[0])) {
                    afterChars.takeWhile { isWordChar(it) }
                } else ""
            } else ""
            val currentWord = beforeWord + midWordSuffix
                val pos = translateCursorPosition.coerceIn(0, translatePanelBuffer.length)
                val textBefore = if (pos > 0) translatePanelBuffer.substring(0, pos) else ""

                var lengthToDelete = currentWord.length
                if (lengthToDelete == 0 && textBefore.isNotEmpty() && textBefore.last().isWhitespace() && previousWord.isNotEmpty()) {
                    if (cleanCandidate.startsWith(previousWord, ignoreCase = true) ||
                        correctionEngine.isCorrectionMatch(previousWord, cleanCandidate, prefs.activeLanguage)) {
                        var wsCount = 0
                        var k = textBefore.length - 1
                        while (k >= 0 && textBefore[k].isWhitespace()) {
                            wsCount++
                            k--
                        }
                        lengthToDelete = previousWord.length + wsCount
                    }
                }

                if (lengthToDelete > 0 && pos >= lengthToDelete) {
                    translatePanelBuffer.delete(pos - lengthToDelete, pos)
                    translateCursorPosition = pos - lengthToDelete
                }
                translatePanelBuffer.insert(translateCursorPosition, "$cleanCandidate ")
                translateCursorPosition += cleanCandidate.length + 1
                updateTranslateInputBoxVisual()
            } else if (isTerminalOrRawInput()) {
                // In Termux PTY, deleteSurroundingText() is ignored by the terminal buffer.
                // We MUST use KEYCODE_DEL key events, and rely on composingWord or cursor context.
                val textBefore = ic?.getTextBeforeCursor(64, 0)?.toString() ?: ""
                val (currentWord, previousWord) = extractWordsFromContext(textBefore)
                var lengthToDelete = if (currentWord.isNotEmpty()) currentWord.length else composingWord.length

                if (lengthToDelete == 0 && textBefore.isNotEmpty() && textBefore.last().isWhitespace() && previousWord.isNotEmpty()) {
                    if (cleanCandidate.startsWith(previousWord, ignoreCase = true) ||
                        correctionEngine.isCorrectionMatch(previousWord, cleanCandidate, prefs.activeLanguage)) {
                        var wsCount = 0
                        var k = textBefore.length - 1
                        while (k >= 0 && textBefore[k].isWhitespace()) {
                            wsCount++
                            k--
                        }
                        lengthToDelete = previousWord.length + wsCount
                    }
                }

                if (lengthToDelete > 0 && ic != null) {
                    repeat(lengthToDelete) {
                        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                    }
                }
                ic?.commitText("$cleanCandidate ", 1)
            } else {
                // In normal apps (WhatsApp, Chrome, Notes, Instagram, WebViews, etc.):
                val textBefore = ic?.getTextBeforeCursor(64, 0)?.toString() ?: ""
                val (currentWord, previousWord) = extractWordsFromContext(textBefore)
                val textAfter = if (currentWord.isNotEmpty()) ic?.getTextAfterCursor(32, 0)?.toString() ?: "" else ""
                val afterWord = if (textAfter.isNotEmpty() && isWordChar(textAfter[0])) {
                    textAfter.takeWhile { isWordChar(it) }
                } else ""
                val afterDeleteLen = afterWord.length

                var lengthToDelete = currentWord.length
                if (lengthToDelete == 0 && textBefore.isNotEmpty() && textBefore.last().isWhitespace() && previousWord.isNotEmpty()) {
                    if (cleanCandidate.startsWith(previousWord, ignoreCase = true) ||
                        correctionEngine.isCorrectionMatch(previousWord, cleanCandidate, prefs.activeLanguage)) {
                        var wsCount = 0
                        var k = textBefore.length - 1
                        while (k >= 0 && textBefore[k].isWhitespace()) {
                            wsCount++
                            k--
                        }
                        lengthToDelete = previousWord.length + wsCount
                    }
                }

                if (lengthToDelete == 0 && composingWord.isNotEmpty()) {
                    lengthToDelete = composingWord.length
                }

                if (ic != null) {
                    ic.beginBatchEdit()
                    try {
                        if (lengthToDelete > 0 || afterDeleteLen > 0) {
                            var deleted = false
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                                try {
                                    deleted = ic.deleteSurroundingTextInCodePoints(lengthToDelete, afterDeleteLen)
                                } catch (_: Throwable) {}
                            }
                            if (!deleted) {
                                try {
                                    deleted = ic.deleteSurroundingText(lengthToDelete, afterDeleteLen)
                                } catch (_: Throwable) {}
                            }
                            // Fallback for apps/custom text views that silently ignore deleteSurroundingText:
                            if (!deleted) {
                                repeat(lengthToDelete) {
                                    sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                                }
                                repeat(afterDeleteLen) {
                                    sendDownUpKeyEvents(KeyEvent.KEYCODE_FORWARD_DEL)
                                }
                            }
                        }
                        ic.commitText("$cleanCandidate ", 1)
                    } finally {
                        ic.endBatchEdit()
                    }
                }
            }

            composingWord.clear()
            // Immediately chain to the next word prediction! ("Nulis Otomatis")
            updateSuggestions()
            val isCapWords = (currentInputEditorInfo?.inputType?.and(InputType.TYPE_TEXT_FLAG_CAP_WORDS) ?: 0) != 0
            if (isCapWords && !isCapsLock && prefs.isAutoCapitalizationEnabled) {
                isShifted = true
                layoutEngine.updateShiftState(true)
                layoutEngine.updateShiftButtonVisual(true, false, isDarkMode(), prefs.themeMode)
            } else {
                updateAutoCapitalization()
            }
        } catch (_: Throwable) {}
    }

    private fun handleSwipeLiveUpdate(swipedChars: List<Char>) {
        try {
            if (swipedChars.size < 2) return
            val rawMatched = quickPathEngine.matchSwipe(swipedChars, prefs.activeLanguage) ?: swipedChars.joinToString("")
            val shouldCapitalize = (isCapsLock || (composingWord.isNotEmpty() && composingWord.first().isUpperCase()))
            val displayWord = if (shouldCapitalize) rawMatched.replaceFirstChar { it.uppercase() } else rawMatched
            candidate2?.text = "✦ $displayWord"
            candidate1?.text = ""
            candidate3?.text = ""
        } catch (_: Throwable) {}
    }

    private fun handleSwipeComplete(swipedChars: List<Char>) {
        try {
            if (swipedChars.size < 2) return
            audioHaptic.playClickSound()
            audioHaptic.triggerHapticFeedback()

            val shouldCapitalize = (isCapsLock || (composingWord.isNotEmpty() && composingWord.first().isUpperCase()))

            // Remove the 1 initial char that was committed on ACTION_DOWN
            if (isTranslatePanelOpen) {
                if (translatePanelBuffer.isNotEmpty() && translateCursorPosition > 0) {
                    translatePanelBuffer.deleteCharAt(translateCursorPosition - 1)
                    translateCursorPosition--
                    updateTranslateInputBoxVisual()
                }
            } else if (isTerminalOrRawInput()) {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            } else {
                val delOk = try { currentInputConnection?.deleteSurroundingText(1, 0) ?: false } catch (_: Throwable) { false }
                if (!delOk) {
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                }
            }
            if (composingWord.isNotEmpty()) {
                composingWord.deleteCharAt(composingWord.length - 1)
            }

            val rawMatched = quickPathEngine.matchSwipe(swipedChars, prefs.activeLanguage)
            val matchedWord = if (rawMatched != null && shouldCapitalize) {
                rawMatched.replaceFirstChar { it.uppercase() }
            } else {
                rawMatched
            }

            if (matchedWord != null) {
                if (isTranslatePanelOpen) {
                    val pos = translateCursorPosition.coerceIn(0, translatePanelBuffer.length)
                    translatePanelBuffer.insert(pos, "$matchedWord ")
                    translateCursorPosition = pos + matchedWord.length + 1
                    updateTranslateInputBoxVisual()
                } else {
                    currentInputConnection?.commitText("$matchedWord ", 1)
                }
                correctionEngine.recordWordUsage(rawMatched ?: matchedWord, 2, forceLearn = true)
                composingWord.clear()
                updateSuggestions()
                updateAutoCapitalization()
            } else {
                val rawFallback = swipedChars.joinToString("")
                val fallback = if (shouldCapitalize) rawFallback.replaceFirstChar { it.uppercase() } else rawFallback
                if (isTranslatePanelOpen) {
                    val pos = translateCursorPosition.coerceIn(0, translatePanelBuffer.length)
                    translatePanelBuffer.insert(pos, "$fallback ")
                    translateCursorPosition = pos + fallback.length + 1
                    updateTranslateInputBoxVisual()
                } else {
                    currentInputConnection?.commitText("$fallback ", 1)
                }
                composingWord.clear()
                updateSuggestions()
                updateAutoCapitalization()
            }
        } catch (_: Throwable) {}
    }

    /**
     * Evaluates simple inline math expressions at the end of the text before cursor
     * (e.g., "25000*4", "150000/3=", "12500+7500") and returns Pair(formattedIdr, rawString).
     */
    private fun evaluateInlineMath(textBefore: String): Pair<String, String>? {
        if (textBefore.isBlank()) return null
        val trimmed = textBefore.trimEnd()
        val match = Regex("""([0-9]+(?:\.[0-9]+)?(?:\s*[\+\-\*\/xX×÷]\s*[0-9]+(?:\.[0-9]+)?)+)\s*=?\s*$""").find(trimmed)
            ?: return null
        val expr = match.groupValues[1]
            .replace(" ", "")
            .replace("x", "*")
            .replace("X", "*")
            .replace("×", "*")
            .replace("÷", "/")

        val tokens = Regex("""([0-9]+(?:\.[0-9]+)?|[\+\-\*\/])""").findAll(expr).map { it.value }.toList()
        if (tokens.size < 3 || tokens.size % 2 == 0) return null

        // First pass: * and /
        val nums = mutableListOf<Double>()
        val ops = mutableListOf<String>()
        var current = tokens[0].toDoubleOrNull() ?: return null
        var i = 1
        while (i < tokens.size) {
            val op = tokens[i]
            val next = tokens[i + 1].toDoubleOrNull() ?: return null
            when (op) {
                "*" -> current *= next
                "/" -> {
                    if (next == 0.0) return null
                    current /= next
                }
                "+", "-" -> {
                    nums.add(current)
                    ops.add(op)
                    current = next
                }
                else -> return null
            }
            i += 2
        }
        nums.add(current)

        // Second pass: + and -
        var total = nums[0]
        for (j in ops.indices) {
            when (ops[j]) {
                "+" -> total += nums[j + 1]
                "-" -> total -= nums[j + 1]
            }
        }
        if (total.isNaN() || total.isInfinite()) return null

        val isWhole = (total % 1.0 == 0.0)
        val rawStr = if (isWhole) total.toLong().toString() else String.format(java.util.Locale.US, "%.2f", total).trimEnd('0').trimEnd('.')
        val formattedStr = if (isWhole) {
            java.text.NumberFormat.getNumberInstance(java.util.Locale("id", "ID")).format(total.toLong())
        } else {
            rawStr
        }
        return Pair(formattedStr, rawStr)
    }

    override fun onDestroy() {
        try {
            try {
                unregisterReceiver(dictationPermissionReceiver)
            } catch (_: Throwable) {}
            try {
                unregisterReceiver(screenshotPermissionReceiver)
            } catch (_: Throwable) {}
            suggestionHandler.removeCallbacksAndMessages(null)
            clipboardManager.destroy()
            voiceDictationManager.destroy()
            audioHaptic.destroy()
            correctionEngine.destroy()
            aiJob?.cancel()
            serviceScope.cancel()
        } catch (_: Throwable) {}
        super.onDestroy()
    }
}
