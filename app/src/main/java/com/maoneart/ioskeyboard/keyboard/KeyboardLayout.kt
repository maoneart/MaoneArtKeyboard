package com.maoneart.ioskeyboard.keyboard

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.ImageView
import android.graphics.Bitmap
import androidx.core.content.ContextCompat
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.Typeface
import android.os.Build
import com.maoneart.ioskeyboard.R
import com.maoneart.ioskeyboard.emoji.AnimatedEmojiManager
import com.maoneart.ioskeyboard.emoji.AppleEmojiAssetManager
import com.maoneart.ioskeyboard.emoji.EmojiBoardManager
import com.maoneart.ioskeyboard.emoji.SkinToneManager

class KeyboardLayout(private val context: Context) {

    class ReturnButtonLayout(context: Context) : FrameLayout(context) {
        val textView = TextView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            gravity = Gravity.CENTER
            textSize = 15f
        }
        val imageView = android.widget.ImageView(context).apply {
            layoutParams = LayoutParams(
                (22 * resources.displayMetrics.density).toInt(),
                (22 * resources.displayMetrics.density).toInt(),
                Gravity.CENTER
            )
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            visibility = View.GONE
        }
        init {
            addView(textView)
            addView(imageView)
        }

        fun showIcon(drawableRes: Int, bgRes: Int, customBg: android.graphics.drawable.Drawable? = null) {
            textView.visibility = View.GONE
            imageView.visibility = View.VISIBLE
            imageView.setImageResource(drawableRes)
            if (customBg != null) {
                background = customBg
            } else {
                setBackgroundResource(bgRes)
            }
        }

        fun showText(textStr: String, sizeSp: Float, textColor: Int, bgRes: Int, customBg: android.graphics.drawable.Drawable? = null) {
            imageView.visibility = View.GONE
            textView.visibility = View.VISIBLE
            textView.text = textStr
            textView.textSize = sizeSp
            textView.setTextColor(textColor)
            if (customBg != null) {
                background = customBg
            } else {
                setBackgroundResource(bgRes)
            }
        }
    }

    class SwipeableEmojiContainer(context: Context) : FrameLayout(context) {
        var onSwipeLeft: (() -> Unit)? = null
        var onSwipeRight: (() -> Unit)? = null

        private var startX = 0f
        private var startY = 0f
        private var isHorizontalSwipe = false
        private val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop * 1.2f
        private val minSwipeDistance = 35 * resources.displayMetrics.density

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = ev.x
                    startY = ev.y
                    isHorizontalSwipe = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.x - startX
                    val dy = ev.y - startY
                    if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) * 1.35f) {
                        isHorizontalSwipe = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                }
            }
            return super.onInterceptTouchEvent(ev)
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.x - startX
                    val dy = ev.y - startY
                    if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) * 1.35f) {
                        isHorizontalSwipe = true
                    }
                }
                MotionEvent.ACTION_UP -> {
                    val dx = ev.x - startX
                    val dy = ev.y - startY
                    if (isHorizontalSwipe && Math.abs(dx) >= minSwipeDistance && Math.abs(dx) > Math.abs(dy) * 1.2f) {
                        try {
                            performHapticFeedback(
                                android.view.HapticFeedbackConstants.KEYBOARD_TAP,
                                android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                            )
                        } catch (_: Throwable) {}
                        if (dx < 0) {
                            onSwipeLeft?.invoke()
                        } else {
                            onSwipeRight?.invoke()
                        }
                        isHorizontalSwipe = false
                        return true
                    }
                    isHorizontalSwipe = false
                }
                MotionEvent.ACTION_CANCEL -> {
                    isHorizontalSwipe = false
                }
            }
            return true
        }
    }

    private val letterKeyViews = mutableListOf<Pair<TextView, String>>()
    private var shiftButtonRef: ImageButton? = null
    private var returnButtonRef: ReturnButtonLayout? = null
    private var popupController: com.maoneart.ioskeyboard.keyboard.swipe.QuickPathContainerLayout? = null
    private var onKeyActionCallback: ((String) -> Unit)? = null
    private var predictedNextChars: Set<Char> = emptySet()
    private var currentThemeMode: String = "auto"
    var customKeyOpacity: Int = 58
    private var longPressSymbolsActive: Boolean = true
    private var numberRowActive: Boolean = false

    private fun resolveKeyBg(resId: Int, isSpecial: Boolean = false, isAction: Boolean = false): android.graphics.drawable.Drawable? {
        return if (currentThemeMode == "photo") {
            com.maoneart.ioskeyboard.theme.CustomThemeManager.createGlassKeyDrawable(
                context = context,
                opacityPct = customKeyOpacity,
                isSpecial = isSpecial,
                isAction = isAction
            )
        } else {
            ContextCompat.getDrawable(context, resId)
        }
    }

    // Secondary long-press map when Number Row is OFF (Q-P act as 1-0)
    private val secondaryKeyMap: Map<String, String> = mapOf(
        "q" to "1", "w" to "2", "e" to "3", "r" to "4", "t" to "5",
        "y" to "6", "u" to "7", "i" to "8", "o" to "9", "p" to "0",
        "a" to "@", "s" to "#", "d" to "$", "f" to "_", "g" to "&",
        "h" to "-", "j" to "+", "k" to "(", "l" to ")",
        "z" to "*", "x" to "\"", "c" to "'", "v" to ":", "b" to ";",
        "n" to "!", "m" to "?"
    )

    // Secondary long-press map when Permanent Number Row (1-0) is ON (Q-P upgraded to 10 essential symbols!)
    private val secondaryKeyMapWithNumRow: Map<String, String> = mapOf(
        "q" to "%", "w" to "~", "e" to "=", "r" to "/", "t" to "\\",
        "y" to "[", "u" to "]", "i" to "{", "o" to "}", "p" to "|",
        "a" to "@", "s" to "#", "d" to "$", "f" to "_", "g" to "&",
        "h" to "-", "j" to "+", "k" to "(", "l" to ")",
        "z" to "*", "x" to "\"", "c" to "'", "v" to ":", "b" to ";",
        "n" to "!", "m" to "?"
    )

    /**
     * Zero-overhead TextView that paints a subtle top-right secondary symbol/digit hint
     * directly in onDraw() — zero extra child Views, zero layout passes, 120 FPS safe.
     */
    private class KeyTextView(context: Context) : TextView(context) {
        var secondaryHint: String? = null
        private val density = context.resources.displayMetrics.density
        private val hintPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.RIGHT
            textSize = 8.5f * context.resources.displayMetrics.scaledDensity
            typeface = Typeface.DEFAULT_BOLD
        }
        private var hintPadX = 3.5f * density
        private var hintPadY = 10f * density

        fun setHintStyle(color: Int, padXDp: Float = 3.5f, padYDp: Float = 10f, shadowColor: Int = Color.TRANSPARENT) {
            hintPaint.color = color
            hintPadX = padXDp * density
            hintPadY = padYDp * density
            if (shadowColor != Color.TRANSPARENT) {
                hintPaint.setShadowLayer(1.5f * density, 0f, 1f * density, shadowColor)
            } else {
                hintPaint.clearShadowLayer()
            }
        }

        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            val hint = secondaryHint ?: return
            if (hint.isNotEmpty() && width > 0 && height > 0) {
                canvas.drawText(hint, width - hintPadX, hintPadY, hintPaint)
            }
        }
    }

    private class CenteredIconDrawable(
        private val icon: android.graphics.drawable.Drawable,
        private val width: Int,
        private val height: Int
    ) : android.graphics.drawable.Drawable() {
        override fun draw(canvas: android.graphics.Canvas) {
            val b = bounds
            val cx = b.exactCenterX()
            val cy = b.exactCenterY()
            val l = (cx - width / 2f).toInt()
            val t = (cy - height / 2f).toInt()
            icon.setBounds(l, t, l + width, t + height)
            icon.draw(canvas)
        }
        override fun setAlpha(alpha: Int) {
            icon.alpha = alpha
        }
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
            icon.colorFilter = colorFilter
        }
        @Suppress("DEPRECATION")
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    }

    private val isLandscape: Boolean
        get() = context.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    // Global Spacebar Trackpad Coordination (Touch-anywhere text selection)
    var isSpaceTrackpadActive = false
        private set
    var onTrackpadSelectionToggle: (() -> Unit)? = null
    var onTrackpadStateChanged: ((isActive: Boolean) -> Unit)? = null
    private var cancelCurrentTrackpad: (() -> Unit)? = null

    // Rolling-Thumb Spacebar Coordination:
    // If thumb A is holding Space (not yet in trackpad mode) and thumb B taps a letter,
    // flush Space immediately BEFORE the letter so fast two-thumb typing never transposes "aku mau" -> "akum au".
    private var pendingSpaceFlush: (() -> Unit)? = null

    fun flushPendingSpaceIfNeeded() {
        val flush = pendingSpaceFlush
        if (flush != null) {
            pendingSpaceFlush = null
            flush.invoke()
        }
    }

    private fun animateKeyPressDown(v: View) {
        v.animate().cancel()
        v.scaleX = 0.955f
        v.scaleY = 0.955f
    }

    private fun animateKeyRelease(v: View) {
        v.animate().cancel()
        if (v.scaleX != 1f || v.scaleY != 1f) {
            v.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(60L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
    }

    fun resetTrackpadState() {
        pendingSpaceFlush = null
        isSpaceTrackpadActive = false
        cancelCurrentTrackpad?.invoke()
        cancelCurrentTrackpad = null
        onTrackpadSelectionToggle = null
        onTrackpadStateChanged?.invoke(false)
    }

    fun clearHitBoxCache() {
        cachedHitBoxes = emptyList()
        maxLetterRowBottom = 0
        popupController?.clearPopupPositionCache()
    }

    fun resetAllPressedStates() {
        pendingSpaceFlush = null
        for ((tv, _) in letterKeyViews) {
            tv.isPressed = false
            tv.animate().cancel()
            tv.scaleX = 1f
            tv.scaleY = 1f
        }
        for (box in cachedHitBoxes) {
            box.tv.isPressed = false
            box.tv.animate().cancel()
            box.tv.scaleX = 1f
            box.tv.scaleY = 1f
        }
        popupController?.resetFallbackPressedViews()
        popupController?.hidePopup()
    }

    fun updatePredictedNextChars(chars: Set<Char>) {
        predictedNextChars = chars
    }

    data class KeyHitBox(
        val tv: TextView,
        val charStr: String,
        val hitRect: android.graphics.Rect,
        val centerX: Float,
        val centerY: Float
    )

    private var cachedHitBoxes: List<KeyHitBox> = emptyList()
    private var maxLetterRowBottom: Int = 0

    /**
     * Builds hit-boxes strictly in local coordinates relative to QuickPathContainerLayout.
     * 100% immune to IME slide-up window animations, split-screen offsets, and zero JNI getLocationOnScreen() overhead.
     */
    fun rebuildHitBoxCache() {
        val container = popupController ?: return
        val boxes = mutableListOf<KeyHitBox>()
        var bottomEdge = 0
        for ((tv, charStr) in letterKeyViews) {
            if (!tv.isShown || tv.width == 0 || tv.height == 0) continue
            var relX = 0
            var relY = 0
            var cur: View? = tv
            while (cur != null && cur !== container) {
                relX += cur.left
                relY += cur.top
                cur = cur.parent as? View
            }
            if (cur !== container) continue
            val l = relX
            val t = relY
            val r = l + tv.width
            val b = t + tv.height
            if (b > bottomEdge) bottomEdge = b
            boxes.add(
                KeyHitBox(
                    tv = tv,
                    charStr = charStr,
                    hitRect = android.graphics.Rect(l, t, r, b),
                    centerX = l + tv.width / 2f,
                    centerY = t + tv.height / 2f
                )
            )
        }
        if (boxes.isNotEmpty()) {
            cachedHitBoxes = boxes
            maxLetterRowBottom = bottomEdge
            popupController?.clearPopupPositionCache()
        }
    }

    private var micButtonRef: ImageButton? = null

    fun updateDictationVisual(isListening: Boolean, isDark: Boolean, themeMode: String = "auto") {
        micButtonRef?.let { btn ->
            if (isListening) {
                btn.setColorFilter(Color.parseColor("#FF3B30")) // Distinct Apple Red recording indicator
                btn.animate()
                    .scaleX(1.15f)
                    .scaleY(1.15f)
                    .setDuration(160L)
                    .start()
            } else {
                val isWoody = (themeMode == "woody")
                val isOnePiece = (themeMode == "onepiece")
                val isAvengers = (themeMode == "avengers")
                val isPhoto = (themeMode == "photo")
                val normalColor = when {
                    isAvengers -> Color.parseColor("#BFF5CE")
                    isOnePiece -> Color.parseColor("#FFE082")
                    isWoody -> Color.parseColor("#FFF3E0")
                    isDark || isPhoto -> Color.WHITE
                    else -> Color.BLACK
                }
                btn.setColorFilter(normalColor)
                btn.animate()
                    .scaleX(1.0f)
                    .scaleY(1.0f)
                    .setDuration(150L)
                    .start()
            }
        }
    }


    // Update letter cases in 0.1ms without rebuilding views
    fun updateShiftState(isShifted: Boolean) {
        val isOnePiece = (currentThemeMode == "onepiece")
        for ((tv, baseChar) in letterKeyViews) {
            val charLower = baseChar.lowercase()
            val targetChar = if (isShifted) baseChar.uppercase() else charLower
            tv.tag = targetChar
            if (isOnePiece && (charLower == "o" || charLower == "x")) {
                // Ikon helm kemudi & pedang bajak laut tetap terpasang, tag diperbarui untuk output
            } else {
                tv.text = targetChar
            }
        }
    }

    fun updateShiftButtonVisual(isShifted: Boolean, isCapsLock: Boolean, isDark: Boolean, themeMode: String = "auto") {
        shiftButtonRef?.let { btn ->
            val isWoody = (themeMode == "woody")
            val isOnePiece = (themeMode == "onepiece")
            val isAvengers = (themeMode == "avengers")
            val isPhoto = (themeMode == "photo")
            val activeColor = when {
                isAvengers -> Color.parseColor("#5EFF9E")
                isOnePiece -> Color.parseColor("#FFD54F")
                isWoody -> Color.parseColor("#FFA726")
                else -> ContextCompat.getColor(context, R.color.ios_blue)
            }
            val normalColor = when {
                isAvengers -> Color.parseColor("#BFF5CE")
                isOnePiece -> Color.parseColor("#FFE082")
                isWoody -> Color.parseColor("#FFF3E0")
                isDark || isPhoto -> Color.WHITE
                else -> Color.BLACK
            }
            btn.setColorFilter(if (isShifted || isCapsLock) activeColor else normalColor)
        }
    }

    // Dynamic Context-Adaptive Enter / Return / Search Button (iOS Smart Action)
    fun updateReturnButton(editorInfo: EditorInfo?, themeMode: String = "auto", isDark: Boolean = false) {
        val btn = returnButtonRef ?: return
        val isWoody = (themeMode == "woody")
        val isOnePiece = (themeMode == "onepiece")
        val isAvengers = (themeMode == "avengers")
        val isPhoto = (themeMode == "photo")
        val specialKeyBg = when {
            isAvengers -> R.drawable.key_bg_avengers_action
            isOnePiece -> R.drawable.key_bg_onepiece_special
            isWoody -> R.drawable.key_bg_woody_special
            isDark || isPhoto -> R.drawable.key_bg_special_dark
            else -> R.drawable.key_bg_special_light
        }
        val actionKeyBg = when {
            isAvengers -> R.drawable.key_bg_avengers_action
            isOnePiece -> R.drawable.key_bg_onepiece_action
            isWoody -> R.drawable.key_bg_woody_action
            else -> R.drawable.key_bg_blue
        }
        val textColor = when {
            isAvengers -> Color.parseColor("#C9FFD9")
            isOnePiece || isPhoto -> Color.WHITE
            isWoody -> Color.parseColor("#FFF3E0")
            isDark -> Color.WHITE
            else -> Color.BLACK
        }
        val customSpecial = if (isPhoto) com.maoneart.ioskeyboard.theme.CustomThemeManager.createGlassKeyDrawable(context, customKeyOpacity, isSpecial = true) else null
        val customAction = if (isPhoto) com.maoneart.ioskeyboard.theme.CustomThemeManager.createGlassKeyDrawable(context, customKeyOpacity, isAction = true) else null

        if (editorInfo == null) {
            btn.showText("return", 15f, textColor, specialKeyBg, customSpecial)
            return
        }

        val imeAction = editorInfo.imeOptions and EditorInfo.IME_MASK_ACTION
        val variation = editorInfo.inputType and InputType.TYPE_MASK_VARIATION
        val isMultiLine = (editorInfo.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
        val hasNoEnterAction = (editorInfo.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0

        val isSearchAction = (imeAction == EditorInfo.IME_ACTION_SEARCH) ||
                (variation == InputType.TYPE_TEXT_VARIATION_FILTER) ||
                (editorInfo.actionId == EditorInfo.IME_ACTION_SEARCH)

        // 1. Web Search or Filter: Show Flat White Search Icon with Action BG (100% Dead Center)
        if (isSearchAction) {
            btn.showIcon(R.drawable.ic_search_white, actionKeyBg, customAction)
            return
        }

        // 2. Multiline or No Enter Action (WhatsApp, Telegram, Notes): Always show authentic iOS "return"
        if (hasNoEnterAction || isMultiLine) {
            if (isMultiLine && imeAction == EditorInfo.IME_ACTION_SEND && !hasNoEnterAction) {
                btn.showText("Kirim", 14f, Color.WHITE, actionKeyBg, customAction)
            } else {
                btn.showText("return", 15f, textColor, specialKeyBg, customSpecial)
            }
            return
        }

        // 3. Browser URL or Web Address: Show "Buka" (Action BG)
        if (imeAction == EditorInfo.IME_ACTION_GO || variation == InputType.TYPE_TEXT_VARIATION_URI) {
            btn.showText("Buka", 14f, Color.WHITE, actionKeyBg, customAction)
            return
        }

        // 4. Form Send Action: Show "Kirim" (Action BG)
        if (imeAction == EditorInfo.IME_ACTION_SEND) {
            btn.showText("Kirim", 14f, Color.WHITE, actionKeyBg, customAction)
            return
        }

        // 5. Form Next / Done:
        if (imeAction == EditorInfo.IME_ACTION_NEXT) {
            btn.showText("Lanjut", 14f, Color.WHITE, actionKeyBg, customAction)
            return
        }
        if (imeAction == EditorInfo.IME_ACTION_DONE) {
            btn.showText("Selesai", 14f, Color.WHITE, actionKeyBg, customAction)
            return
        }

        // Default: authentic iOS "return"
        btn.showText("return", 15f, textColor, specialKeyBg, customSpecial)
    }

    // --- 1. QWERTY LAYOUT ---
    fun createQwertyView(
        isShifted: Boolean,
        isDark: Boolean,
        themeMode: String = "auto",
        activeLanguage: String,
        isSwipeEnabled: Boolean = true,
        isKeyPopupEnabled: Boolean = true,
        isDictationEnabled: Boolean = true,
        isNumberRowEnabled: Boolean = false,
        isLongPressSymbolEnabled: Boolean = true,
        onKeyAction: (String) -> Unit,
        onCursorMove: (Int, Int, Boolean) -> Unit = { _, _, _ -> },
        onSwipeComplete: (List<Char>) -> Unit = {},
        onSwipeHaptic: () -> Unit = {},
        onSwipeLiveUpdate: (List<Char>) -> Unit = {},
        onSwipeBackspaceStep: (Int) -> Unit = {},
        onSwipeBackspaceCommit: () -> Unit = {},
        onSwipeBackspaceCancel: () -> Unit = {}
    ): View {
        letterKeyViews.clear()
        cachedHitBoxes = emptyList()
        onKeyActionCallback = onKeyAction
        currentThemeMode = themeMode
        longPressSymbolsActive = isLongPressSymbolEnabled
        numberRowActive = isNumberRowEnabled

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isMotionEventSplittingEnabled = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            gravity = Gravity.CENTER
            setOnTouchListener { _, event ->
                if (isSpaceTrackpadActive) {
                    if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                        onTrackpadSelectionToggle?.invoke()
                    }
                    return@setOnTouchListener true
                }
                false
            }
        }

        val row1 = listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p")
        val row2 = listOf("a", "s", "d", "f", "g", "h", "j", "k", "l")
        val row3 = listOf("z", "x", "c", "v", "b", "n", "m")

        val isWoody = (themeMode == "woody")
        val isOnePiece = (themeMode == "onepiece")
        val isAvengers = (themeMode == "avengers")
        val keyBg = when {
            isAvengers -> R.drawable.key_bg_avengers
            isOnePiece -> R.drawable.key_bg_onepiece
            isWoody -> R.drawable.key_bg_woody
            isDark -> R.drawable.key_bg_ios_dark
            else -> R.drawable.key_bg_ios_light
        }
        val specialKeyBg = when {
            isAvengers -> R.drawable.key_bg_avengers_special
            isOnePiece -> R.drawable.key_bg_onepiece_special
            isWoody -> R.drawable.key_bg_woody_special
            isDark -> R.drawable.key_bg_special_dark
            else -> R.drawable.key_bg_special_light
        }
        val textColor = when {
            isAvengers -> Color.parseColor("#C2F5D0")
            isOnePiece -> Color.parseColor("#FFF2D6")
            isWoody -> Color.parseColor("#FFF3E0")
            isDark -> Color.WHITE
            else -> Color.BLACK
        }
        val specialTextColor = when {
            isAvengers -> Color.parseColor("#E3ECE7")
            isOnePiece -> Color.parseColor("#FFE082")
            isWoody -> Color.parseColor("#FFF3E0")
            isDark -> Color.WHITE
            else -> Color.BLACK
        }
        val secondaryTextColor = when {
            isAvengers -> Color.parseColor("#9FDDB1")
            isOnePiece -> Color.parseColor("#FFE082")
            isWoody -> Color.parseColor("#C4A587")
            isDark -> Color.parseColor("#98989D")
            else -> Color.parseColor("#8E8E93")
        }

        if (isLandscape) {
            populateSplitLandscapeQwerty(
                root = root,
                isShifted = isShifted,
                isDark = isDark,
                themeMode = themeMode,
                activeLanguage = activeLanguage,
                isDictationEnabled = isDictationEnabled,
                isNumberRowEnabled = isNumberRowEnabled,
                keyBg = keyBg,
                specialKeyBg = specialKeyBg,
                textColor = textColor,
                specialTextColor = specialTextColor,
                secondaryTextColor = secondaryTextColor,
                onKeyAction = onKeyAction,
                onCursorMove = onCursorMove,
                onSwipeBackspaceStep = onSwipeBackspaceStep,
                onSwipeBackspaceCommit = onSwipeBackspaceCommit,
                onSwipeBackspaceCancel = onSwipeBackspaceCancel
            )
        } else {
            // Optional Permanent Number Row (1-0)
            if (isNumberRowEnabled) {
                val numRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    isMotionEventSplittingEnabled = true
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        0,
                        0.86f
                    ).apply { setMargins(dp(2), dp(1), dp(2), dp(2)) }
                }
                for (digit in listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")) {
                    val btn = createKeyButton(digit, 1.0f, keyBg, textColor, onKeyAction, baseChar = digit).apply {
                        textSize = 17.5f
                    }
                    numRow.addView(btn)
                }
                root.addView(numRow)
            }

            // Row 1
            val r1Layout = createRow(row1, isShifted, keyBg, textColor, onKeyAction)
        r1Layout.isMotionEventSplittingEnabled = true
        root.addView(r1Layout)

        // Row 2 (Padded for iOS stagger)
        val r2Layout = createRow(row2, isShifted, keyBg, textColor, onKeyAction)
        r2Layout.isMotionEventSplittingEnabled = true
        r2Layout.setPadding(dp(18), 0, dp(18), 0)
        root.addView(r2Layout)

        // Row 3 (Shift + Letters + Backspace)
        val r3Layout = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            isMotionEventSplittingEnabled = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1.0f
            ).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
        }

        // Shift Button
        val btnShift = ImageButton(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.4f)
                .apply { setMargins(dp(2), 0, dp(2), 0) }
            background = resolveKeyBg(if (isAvengers) R.drawable.key_bg_avengers_action else specialKeyBg, isSpecial = true)
            setImageResource(if (isAvengers) R.drawable.ic_avengers_shift else R.drawable.ic_shift)
            val shiftActiveColor = when {
                isAvengers -> Color.parseColor("#5EFF9E")
                isOnePiece -> Color.parseColor("#FFD54F")
                isWoody -> Color.parseColor("#FFA726")
                else -> ContextCompat.getColor(context, R.color.ios_blue)
            }
            val shiftIdleColor = if (isAvengers) Color.parseColor("#BFF5CE") else specialTextColor
            setColorFilter(if (isShifted) shiftActiveColor else shiftIdleColor)
            isClickable = true
            isFocusable = false
            setupInstantTouch(this) { onKeyAction("ACTION_SHIFT") }
        }
        shiftButtonRef = btnShift
        r3Layout.addView(btnShift)

        for (ch in row3) {
            val label = if (isShifted) ch.uppercase() else ch
            val keyBtn = createKeyButton(label, 1.0f, keyBg, textColor, onKeyAction, baseChar = ch)
            letterKeyViews.add(Pair(keyBtn, ch))
            r3Layout.addView(keyBtn)
        }

        // Backspace Button with High-Speed Auto Repeat ("Hapus Ngebut")
        val btnBackspace = ImageButton(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.4f)
                .apply { setMargins(dp(2), 0, dp(2), 0) }
            background = resolveKeyBg(specialKeyBg, isSpecial = true)
            setImageResource(if (isAvengers) R.drawable.ic_avengers_backspace else R.drawable.ic_backspace)
            if (isAvengers) clearColorFilter() else setColorFilter(specialTextColor)
            isClickable = true
            isFocusable = false
            setupRapidBackspaceTouch(
                this,
                onBackspace = { onKeyAction("ACTION_BACKSPACE") },
                onSwipeDeleteStep = onSwipeBackspaceStep,
                onSwipeDeleteCommit = onSwipeBackspaceCommit,
                onSwipeDeleteCancel = onSwipeBackspaceCancel
            )
        }
        r3Layout.addView(btnBackspace)
        root.addView(r3Layout)

        // Row 4 (123 + iOS Flat Outline Smiley + Space + Dictation Mic + Return/Enter)
        val r4Layout = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            isMotionEventSplittingEnabled = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1.0f
            ).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
        }

        // 123 / !@# Symbol Switch Button
        val btn123 = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, if (isLandscape) 1.2f else 1.35f)
                .apply { setMargins(dp(2), 0, dp(2), 0) }
            background = resolveKeyBg(specialKeyBg, isSpecial = true)
            text = if (isNumberRowEnabled) "!@#" else "123"
            setTextColor(specialTextColor)
            textSize = 15f
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = false
            setupInstantTouch(this) { onKeyAction("ACTION_SYMBOLS") }
        }
        r4Layout.addView(btn123)

        // Emoji Button (Apple iOS Outline Smiley Icon or One Piece Luffy Button)
        val emojiWeight = if (isLandscape) 1.0f else (if (isOnePiece) 1.25f else 1.15f)
        val btnEmoji = ImageButton(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, emojiWeight)
                .apply { setMargins(dp(2), 0, dp(2), 0) }
            if (isOnePiece) {
                setPadding(0, 0, 0, 0)
                background = ContextCompat.getDrawable(context, R.drawable.btn_onepiece_emoji)
                setImageDrawable(null)
            } else if (isAvengers) {
                background = resolveKeyBg(specialKeyBg, isSpecial = true)
                setPadding(dp(3), dp(3), dp(3), dp(3))
                setImageResource(R.drawable.ic_avengers_emoji)
                clearColorFilter()
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            } else {
                background = resolveKeyBg(specialKeyBg, isSpecial = true)
                setImageResource(R.drawable.ic_emoji_smile)
                setColorFilter(textColor)
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            }
            isClickable = true
            isFocusable = false
            setupInstantTouch(this) { onKeyAction("ACTION_EMOJI") }
        }
        r4Layout.addView(btnEmoji)

        // Landscape Extra: Comma Key
        if (isLandscape) {
            val btnComma = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.95f)
                    .apply { setMargins(dp(2), 0, dp(2), 0) }
                background = resolveKeyBg(keyBg, isSpecial = false)
                text = ","
                setTextColor(textColor)
                textSize = 16f
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = false
                setupLetterKeyTouch(this) { onKeyAction(",") }
            }
            r4Layout.addView(btnComma)
        }

        // Space Button with Spacebar Trackpad Mode
        val langLabel = if (isOnePiece || isAvengers) "" else (if (activeLanguage == "en") "space" else "spasi")
        val spaceWeight = if (isLandscape) {
            2.5f
        } else {
            if (isOnePiece || isAvengers) {
                if (isDictationEnabled) 3.55f else 4.35f
            } else {
                if (isDictationEnabled) 3.6f else 4.4f
            }
        }
        val spaceKeyBg = when {
            isAvengers -> R.drawable.key_bg_avengers_space_slim
            isOnePiece -> R.drawable.key_bg_onepiece_space
            else -> keyBg
        }
        val btnSpace = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, spaceWeight)
                .apply { setMargins(dp(2), 0, dp(2), 0) }
            background = resolveKeyBg(spaceKeyBg, isSpecial = false)
            if (isAvengers) {
                ContextCompat.getDrawable(context, R.drawable.ic_avengers_space_logo)?.let { logo ->
                    foreground = com.maoneart.ioskeyboard.theme.FitCenterDrawable(logo, insetPx = dp(6))
                }
            }
            text = langLabel
            setTextColor(if (isOnePiece) Color.parseColor("#FFE082") else secondaryTextColor)
            textSize = if (isOnePiece) 14.5f else 14f
            if (isOnePiece) {
                setTypeface(typeface, Typeface.BOLD)
                letterSpacing = 0.15f
                setShadowLayer(dp(2).toFloat(), 0f, dp(1.5f).toFloat(), Color.parseColor("#CC100602"))
            }
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = false
            setupSpacebarTrackpadTouch(this, langLabel, isDark, themeMode, { onKeyAction(" ") }, onCursorMove)
        }
        r4Layout.addView(btnSpace)

        // Landscape Extra: Period Key
        if (isLandscape) {
            val btnPeriod = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.95f)
                    .apply { setMargins(dp(2), 0, dp(2), 0) }
                background = resolveKeyBg(keyBg, isSpecial = false)
                text = "."
                setTextColor(textColor)
                textSize = 16f
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = false
                setupLetterKeyTouch(this) { onKeyAction(".") }
            }
            r4Layout.addView(btnPeriod)
        }

        // Dictation Microphone Button (Apple iOS Monochrome Mic) with Anti-Accidental Touch
        if (isDictationEnabled) {
            val btnMic = ImageButton(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, if (isLandscape) 0.85f else 0.95f)
                    .apply { setMargins(dp(2), 0, dp(2), 0) }
                background = resolveKeyBg(specialKeyBg, isSpecial = true)
                setImageResource(R.drawable.ic_mic_ios)
                setColorFilter(specialTextColor)
                scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
                isClickable = true
                isFocusable = false
                setupDictationKeyTouch(this) { onKeyAction("ACTION_DICTATION") }
            }
            micButtonRef = btnMic
            r4Layout.addView(btnMic)
        } else {
            micButtonRef = null
        }

        // Return / Enter Action Button (return / Dead Center Search Icon)
        val btnReturn = ReturnButtonLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 2.2f)
                .apply { setMargins(dp(2), 0, dp(2), 0) }
            showText("return", 15f, if (isOnePiece) Color.parseColor("#FFE082") else textColor, specialKeyBg)
            isClickable = true
            isFocusable = false
            setupInstantTouch(this) { onKeyAction("ACTION_RETURN") }
        }
        returnButtonRef = btnReturn
        r4Layout.addView(btnReturn)
        root.addView(r4Layout)
        }

        val container = com.maoneart.ioskeyboard.keyboard.swipe.QuickPathContainerLayout(
            context = context,
            isSwipeEnabled = isSwipeEnabled,
            isKeyPopupEnabled = isKeyPopupEnabled,
            themeMode = themeMode,
            isDark = isDark,
            findKeyAtCoords = { lx, ly -> findKeyAt(lx, ly) },
            findKeyViewAtCoords = { lx, ly -> findKeyViewAt(lx, ly) },
            onFallbackKeyAction = { keyStr, _ ->
                flushPendingSpaceIfNeeded()
                onKeyAction(keyStr)
            },
            onSwipeCompleted = onSwipeComplete,
            onSwipeCharDetected = onSwipeHaptic,
            onSwipeLiveUpdate = onSwipeLiveUpdate
        )
        if (isAvengers) {
            container.setTrailColor(Color.parseColor("#992ECC71"))
        } else if (isOnePiece) {
            container.setTrailColor(Color.parseColor("#99FFE082"))
        } else if (isWoody) {
            container.setTrailColor(Color.parseColor("#99FFA726"))
        } else if (isDark) {
            container.setTrailColor(Color.parseColor("#9964D2FF"))
        } else {
            container.setTrailColor(Color.parseColor("#99007AFF"))
        }
        popupController = container
        root.clipChildren = false
        root.clipToPadding = false
        container.setKeyboardContentView(root)
        container.onLayoutChanged = { container.post { rebuildHitBoxCache() } }

        root.post { rebuildHitBoxCache() }

        return container
    }

    private fun populateSplitLandscapeQwerty(
        root: LinearLayout,
        isShifted: Boolean,
        isDark: Boolean,
        themeMode: String,
        activeLanguage: String,
        isDictationEnabled: Boolean,
        isNumberRowEnabled: Boolean,
        keyBg: Int,
        specialKeyBg: Int,
        textColor: Int,
        specialTextColor: Int,
        secondaryTextColor: Int,
        onKeyAction: (String) -> Unit,
        onCursorMove: (Int, Int, Boolean) -> Unit,
        onSwipeBackspaceStep: (Int) -> Unit = {},
        onSwipeBackspaceCommit: () -> Unit = {},
        onSwipeBackspaceCancel: () -> Unit = {}
    ) {
        val isWoody = (themeMode == "woody")
        val isOnePiece = (themeMode == "onepiece")
        val isAvengers = (themeMode == "avengers")
        val splitGapWeight = 1.35f

        fun newSplitRow(weight: Float = 1.0f): LinearLayout = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            isMotionEventSplittingEnabled = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                weight
            ).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
        }

        fun addSplitGap(row: LinearLayout, weight: Float = splitGapWeight) {
            row.addView(android.widget.Space(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weight)
            })
        }

        // Optional Split Number Row: 1 2 3 4 5 | [gap] | 6 7 8 9 0
        if (isNumberRowEnabled) {
            val rNum = newSplitRow(0.82f)
            for (d in listOf("1", "2", "3", "4", "5")) {
                rNum.addView(createKeyButton(d, 1.0f, keyBg, textColor, onKeyAction, baseChar = d).apply {
                    textSize = 15.5f
                })
            }
            addSplitGap(rNum)
            for (d in listOf("6", "7", "8", "9", "0")) {
                rNum.addView(createKeyButton(d, 1.0f, keyBg, textColor, onKeyAction, baseChar = d).apply {
                    textSize = 15.5f
                })
            }
            root.addView(rNum)
        }

        // Row 1: q w e r t | [gap] | y u i o p
        val r1 = newSplitRow()
        for (ch in listOf("q", "w", "e", "r", "t")) {
            val label = if (isShifted) ch.uppercase() else ch
            val btn = createKeyButton(label, 1.0f, keyBg, textColor, onKeyAction, baseChar = ch)
            letterKeyViews.add(Pair(btn, ch))
            r1.addView(btn)
        }
        addSplitGap(r1)
        for (ch in listOf("y", "u", "i", "o", "p")) {
            val label = if (isShifted) ch.uppercase() else ch
            val btn = createKeyButton(label, 1.0f, keyBg, textColor, onKeyAction, baseChar = ch)
            letterKeyViews.add(Pair(btn, ch))
            r1.addView(btn)
        }
        root.addView(r1)

        // Row 2: [indent] a s d f g | [gap] | h j k l [indent]
        val r2 = newSplitRow()
        addSplitGap(r2, 0.4f)
        for (ch in listOf("a", "s", "d", "f", "g")) {
            val label = if (isShifted) ch.uppercase() else ch
            val btn = createKeyButton(label, 1.0f, keyBg, textColor, onKeyAction, baseChar = ch)
            letterKeyViews.add(Pair(btn, ch))
            r2.addView(btn)
        }
        addSplitGap(r2)
        for (ch in listOf("h", "j", "k", "l")) {
            val label = if (isShifted) ch.uppercase() else ch
            val btn = createKeyButton(label, 1.0f, keyBg, textColor, onKeyAction, baseChar = ch)
            letterKeyViews.add(Pair(btn, ch))
            r2.addView(btn)
        }
        addSplitGap(r2, 0.55f)
        root.addView(r2)

        // Row 3: Shift z x c v | [gap] | b n m Backspace
        val r3 = newSplitRow()
        val btnShift = ImageButton(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.35f)
                .apply { setMargins(dp(2), 0, dp(2), 0) }
            background = resolveKeyBg(if (isAvengers) R.drawable.key_bg_avengers_action else specialKeyBg, isSpecial = true)
            setImageResource(if (isAvengers) R.drawable.ic_avengers_shift else R.drawable.ic_shift)
            val shiftActiveColor = when {
                isAvengers -> Color.parseColor("#5EFF9E")
                isOnePiece -> Color.parseColor("#FFD54F")
                isWoody -> Color.parseColor("#FFA726")
                else -> ContextCompat.getColor(context, R.color.ios_blue)
            }
            val shiftIdleColor = if (isAvengers) Color.parseColor("#BFF5CE") else specialTextColor
            setColorFilter(if (isShifted) shiftActiveColor else shiftIdleColor)
            isClickable = true
            isFocusable = false
            setupInstantTouch(this) { onKeyAction("ACTION_SHIFT") }
        }
        shiftButtonRef = btnShift
        r3.addView(btnShift)

        for (ch in listOf("z", "x", "c", "v")) {
            val label = if (isShifted) ch.uppercase() else ch
            val btn = createKeyButton(label, 1.0f, keyBg, textColor, onKeyAction, baseChar = ch)
            letterKeyViews.add(Pair(btn, ch))
            r3.addView(btn)
        }
        addSplitGap(r3)
        for (ch in listOf("b", "n", "m")) {
            val label = if (isShifted) ch.uppercase() else ch
            val btn = createKeyButton(label, 1.0f, keyBg, textColor, onKeyAction, baseChar = ch)
            letterKeyViews.add(Pair(btn, ch))
            r3.addView(btn)
        }
        val btnBackspace = ImageButton(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.45f)
                .apply { setMargins(dp(2), 0, dp(2), 0) }
            background = resolveKeyBg(specialKeyBg, isSpecial = true)
            setImageResource(if (isAvengers) R.drawable.ic_avengers_backspace else R.drawable.ic_backspace)
            if (isAvengers) clearColorFilter() else setColorFilter(specialTextColor)
            isClickable = true
            isFocusable = false
            setupRapidBackspaceTouch(
                this,
                onBackspace = { onKeyAction("ACTION_BACKSPACE") },
                onSwipeDeleteStep = onSwipeBackspaceStep,
                onSwipeDeleteCommit = onSwipeBackspaceCommit,
                onSwipeDeleteCancel = onSwipeBackspaceCancel
            )
        }
        r3.addView(btnBackspace)
        root.addView(r3)

        // Row 4: !@#/123 Emoji , Space-L | [gap] | Space-R . [Mic] Return
        val r4 = newSplitRow()
        val btn123 = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.15f)
                .apply { setMargins(dp(2), 0, dp(2), 0) }
            background = resolveKeyBg(specialKeyBg, isSpecial = true)
            text = if (isNumberRowEnabled) "!@#" else "123"
            setTextColor(specialTextColor)
            textSize = 15f
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = false
            setupInstantTouch(this) { onKeyAction("ACTION_SYMBOLS") }
        }
        r4.addView(btn123)

        val btnEmoji = ImageButton(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.95f)
                .apply { setMargins(dp(2), 0, dp(2), 0) }
            if (isOnePiece) {
                setPadding(0, 0, 0, 0)
                background = ContextCompat.getDrawable(context, R.drawable.btn_onepiece_emoji)
                setImageDrawable(null)
            } else if (isAvengers) {
                background = resolveKeyBg(specialKeyBg, isSpecial = true)
                setPadding(dp(3), dp(3), dp(3), dp(3))
                setImageResource(R.drawable.ic_avengers_emoji)
                clearColorFilter()
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            } else {
                background = resolveKeyBg(specialKeyBg, isSpecial = true)
                setImageResource(R.drawable.ic_emoji_smile)
                setColorFilter(textColor)
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            }
            isClickable = true
            isFocusable = false
            setupInstantTouch(this) { onKeyAction("ACTION_EMOJI") }
        }
        r4.addView(btnEmoji)

        val btnComma = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.8f)
                .apply { setMargins(dp(2), 0, dp(2), 0) }
            background = resolveKeyBg(keyBg, isSpecial = false)
            text = ","
            setTextColor(textColor)
            textSize = 17f
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = false
            setupLetterKeyTouch(this) { onKeyAction(",") }
        }
        r4.addView(btnComma)

        val langLabel = if (isOnePiece) "" else (if (activeLanguage == "en") "space" else "spasi")
        val spaceKeyBg = when {
            isAvengers -> R.drawable.key_bg_avengers_space_slim
            isOnePiece -> R.drawable.key_bg_onepiece_space
            else -> keyBg
        }
        fun createSplitSpace(): TextView = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 2.35f)
                .apply { setMargins(dp(2), 0, dp(2), 0) }
            background = resolveKeyBg(spaceKeyBg, isSpecial = false)
            text = langLabel
            setTextColor(if (isOnePiece) Color.parseColor("#FFE082") else secondaryTextColor)
            textSize = 14f
            if (isOnePiece) {
                setTypeface(typeface, Typeface.BOLD)
                letterSpacing = 0.12f
                setShadowLayer(dp(2).toFloat(), 0f, dp(1.5f).toFloat(), Color.parseColor("#CC100602"))
            }
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = false
            setupSpacebarTrackpadTouch(this, langLabel, isDark, themeMode, { onKeyAction(" ") }, onCursorMove)
        }
        r4.addView(createSplitSpace())

        addSplitGap(r4)

        r4.addView(createSplitSpace())

        val btnPeriod = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.8f)
                .apply { setMargins(dp(2), 0, dp(2), 0) }
            background = resolveKeyBg(keyBg, isSpecial = false)
            text = "."
            setTextColor(textColor)
            textSize = 17f
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = false
            setupLetterKeyTouch(this) { onKeyAction(".") }
        }
        r4.addView(btnPeriod)

        if (isDictationEnabled) {
            val btnMic = ImageButton(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.85f)
                    .apply { setMargins(dp(2), 0, dp(2), 0) }
                background = resolveKeyBg(specialKeyBg, isSpecial = true)
                setImageResource(R.drawable.ic_mic_ios)
                setColorFilter(specialTextColor)
                scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
                isClickable = true
                isFocusable = false
                setupDictationKeyTouch(this) { onKeyAction("ACTION_DICTATION") }
            }
            micButtonRef = btnMic
            r4.addView(btnMic)
        } else {
            micButtonRef = null
        }

        val btnReturn = ReturnButtonLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.55f)
                .apply { setMargins(dp(2), 0, dp(2), 0) }
            showText("return", 14.5f, if (isOnePiece) Color.parseColor("#FFE082") else textColor, specialKeyBg)
            isClickable = true
            isFocusable = false
            setupInstantTouch(this) { onKeyAction("ACTION_RETURN") }
        }
        returnButtonRef = btnReturn
        r4.addView(btnReturn)
        root.addView(r4)
    }

    private fun findBestHitBox(localX: Float, localY: Float): KeyHitBox? {
        var boxes = cachedHitBoxes
        if (boxes.isEmpty()) {
            rebuildHitBoxCache()
            boxes = cachedHitBoxes
        }
        if (boxes.isEmpty()) return null

        // Do not hijack taps landing in Row 4 (Spacebar / 123 / Return zone) into Row 3 letters!
        if (maxLetterRowBottom > 0 && localY > maxLetterRowBottom + dp(8)) {
            return null
        }

        val lx = localX.toInt()
        val ly = localY.toInt()
        val exactTol = dp(2)
        for (box in boxes) {
            val r = box.hitRect
            if (lx in (r.left - exactTol)..(r.right + exactTol) &&
                ly in (r.top - exactTol)..(r.bottom + exactTol)) {
                return box
            }
        }

        // Zero dead-zone fallback up to 36dp with tighter vertical axis weighting (prevents cross-row jumps)
        // and subtle predictive tie-breaker (max ~3% boundary shift) so thumbs never get hijacked.
        val maxSnapRadius = dp(36).toFloat()
        val maxSnapRadiusSq = maxSnapRadius * maxSnapRadius

        var bestBox: KeyHitBox? = null
        var bestScore = Float.MAX_VALUE

        for (box in boxes) {
            val dx = localX - box.centerX
            val dy = (localY - box.centerY) * 1.25f
            val distSq = dx * dx + dy * dy
            if (distSq <= maxSnapRadiusSq) {
                val charC = box.charStr.firstOrNull()?.lowercaseChar() ?: ' '
                val weight = if (predictedNextChars.contains(charC)) 0.94f else 1.0f
                val weightedDist = distSq * weight
                if (weightedDist < bestScore) {
                    bestScore = weightedDist
                    bestBox = box
                }
            }
        }

        return bestBox
    }

    private fun findKeyAt(localX: Float, localY: Float): Pair<String, android.graphics.Rect>? {
        val bestBox = findBestHitBox(localX, localY) ?: return null
        val activeText = (bestBox.tv.tag as? String)?.ifEmpty { null }
            ?: bestBox.tv.text.toString().ifEmpty { bestBox.charStr }
        return Pair(activeText, bestBox.hitRect)
    }

    private fun findKeyViewAt(localX: Float, localY: Float): View? {
        return findBestHitBox(localX, localY)?.tv
    }

    // --- 2. SYMBOLS LAYOUT (123/!@# & #+=) ---
    fun createSymbolsView(
        isMoreSymbols: Boolean,
        isDark: Boolean,
        themeMode: String = "auto",
        isDictationEnabled: Boolean = true,
        isNumberRowEnabled: Boolean = false,
        onKeyAction: (String) -> Unit,
        onCursorMove: (Int, Int, Boolean) -> Unit = { _, _, _ -> }
    ): View {
        currentThemeMode = themeMode
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isMotionEventSplittingEnabled = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            gravity = Gravity.CENTER
            setOnTouchListener { _, event ->
                if (isSpaceTrackpadActive) {
                    if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                        onTrackpadSelectionToggle?.invoke()
                    }
                    return@setOnTouchListener true
                }
                false
            }
        }

        // When Permanent Number Row is active, remove digits 1-0 from Symbol pages and pack 52 rich symbols across 2 pages!
        val row1 = if (isNumberRowEnabled) {
            if (!isMoreSymbols)
                listOf("@", "#", "$", "%", "&", "-", "+", "(", ")", "/")
            else
                listOf("{", "}", "\\", "|", "^", "`", "°", "•", "√", "π")
        } else {
            if (!isMoreSymbols)
                listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
            else
                listOf("[", "]", "{", "}", "#", "%", "^", "*", "+", "=")
        }

        val row2 = if (isNumberRowEnabled) {
            if (!isMoreSymbols)
                listOf("*", "\"", "'", ":", ";", "!", "?", "_", "=", "~")
            else
                listOf("€", "£", "¥", "¢", "×", "÷", "±", "≠", "≤", "≥")
        } else {
            if (!isMoreSymbols)
                listOf("-", "/", ":", ";", "(", ")", "$", "&", "@", "\"")
            else
                listOf("_", "\\", "|", "~", "<", ">", "€", "£", "¥", "•")
        }

        val row3 = if (isNumberRowEnabled) {
            if (!isMoreSymbols)
                listOf(".", ",", "[", "]", "<", ">")
            else
                listOf("©", "®", "™", "⟵", "⟶", "…")
        } else {
            listOf(".", ",", "?", "!", "'")
        }

        val isWoody = (themeMode == "woody")
        val isOnePiece = (themeMode == "onepiece")
        val isAvengers = (themeMode == "avengers")
        val keyBg = when {
            isAvengers -> R.drawable.key_bg_avengers
            isOnePiece -> R.drawable.key_bg_onepiece
            isWoody -> R.drawable.key_bg_woody
            isDark -> R.drawable.key_bg_ios_dark
            else -> R.drawable.key_bg_ios_light
        }
        val specialKeyBg = when {
            isAvengers -> R.drawable.key_bg_avengers_special
            isOnePiece -> R.drawable.key_bg_onepiece_special
            isWoody -> R.drawable.key_bg_woody_special
            isDark -> R.drawable.key_bg_special_dark
            else -> R.drawable.key_bg_special_light
        }
        val textColor = when {
            isAvengers -> Color.parseColor("#C2F5D0")
            isOnePiece -> Color.parseColor("#FFF2D6")
            isWoody -> Color.parseColor("#FFF3E0")
            isDark -> Color.WHITE
            else -> Color.BLACK
        }
        val specialTextColor = when {
            isAvengers -> Color.parseColor("#E3ECE7")
            isOnePiece -> Color.parseColor("#FFE082")
            isWoody -> Color.parseColor("#FFF3E0")
            isDark -> Color.WHITE
            else -> Color.BLACK
        }
        val secondaryTextColor = when {
            isAvengers -> Color.parseColor("#9FDDB1")
            isOnePiece -> Color.parseColor("#FFE082")
            isWoody -> Color.parseColor("#C4A587")
            isDark -> Color.parseColor("#98989D")
            else -> Color.parseColor("#8E8E93")
        }

        val symRowWeight = if (isNumberRowEnabled) 1.43f else 1.0f
        val symRow3Weight = 1.0f
        // Total weight with number row ON = 1.43 + 1.43 + 1.0 + 1.0 = 4.86f (Row 3 Backspace & Row 4 Emoji/Space/Voice/Return match QWERTY 1.0/4.86f identically!)
        fun createSymbolRow(keys: List<String>): LinearLayout {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                isMotionEventSplittingEnabled = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    symRowWeight
                ).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
            }
            for (k in keys) {
                row.addView(createKeyButton(k, 1.0f, keyBg, textColor, onKeyAction, baseChar = k).apply {
                    textSize = if (isLandscape) 17.5f else 20f
                })
            }
            return row
        }

        root.addView(createSymbolRow(row1))
        root.addView(createSymbolRow(row2))

        // Row 3
        val r3 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            isMotionEventSplittingEnabled = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                symRow3Weight
            ).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
        }

        val btnToggleMore = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.4f)
                .apply { setMargins(dp(2), 0, dp(2), 0) }
            background = resolveKeyBg(specialKeyBg, isSpecial = true)
            setPadding(0, 0, 0, 0)
            text = if (!isMoreSymbols) "#+=" else (if (isNumberRowEnabled) "!@#" else "123")
            setTextColor(specialTextColor)
            textSize = 14f
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = false
            setupInstantTouch(this) { onKeyAction(if (!isMoreSymbols) "ACTION_MORE_SYMBOLS" else "ACTION_SYMBOLS") }
        }
        r3.addView(btnToggleMore)

        // Quick Big Numpad ("1234") Switch Button for Bank Transfer / Numeric Entry
        val btnNumpad = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, if (isNumberRowEnabled) 1.0f else 1.2f)
                .apply { setMargins(dp(2), 0, dp(2), 0) }
            background = resolveKeyBg(specialKeyBg, isSpecial = true)
            setPadding(0, 0, 0, 0)
            text = "🔢"
            setTextColor(specialTextColor)
            textSize = 15f
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = false
            setupInstantTouch(this) { onKeyAction("ACTION_NUMPAD") }
        }
        r3.addView(btnNumpad)

        val row3SymWeight = if (isNumberRowEnabled) 1.0f else 1.2f
        for (sym in row3) {
            r3.addView(createKeyButton(sym, row3SymWeight, keyBg, textColor, onKeyAction).apply {
                textSize = if (isLandscape) 17.5f else 20f
            })
        }

        val btnBackspace = ImageButton(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.4f)
                .apply { setMargins(dp(2), 0, dp(2), 0) }
            background = resolveKeyBg(specialKeyBg, isSpecial = true)
            setImageResource(if (isAvengers) R.drawable.ic_avengers_backspace else R.drawable.ic_backspace)
            if (isAvengers) clearColorFilter() else setColorFilter(specialTextColor)
            isClickable = true
            isFocusable = false
            setupRapidBackspaceTouch(this, onBackspace = { onKeyAction("ACTION_BACKSPACE") })
        }
        r3.addView(btnBackspace)
        root.addView(r3)

        // Row 4
        val r4 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1.0f
            ).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
        }

        val btnAbc = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, if (isLandscape) 1.2f else 1.35f)
                .apply { setMargins(dp(2), 0, dp(2), 0) }
            background = resolveKeyBg(specialKeyBg, isSpecial = true)
            text = "ABC"
            setTextColor(specialTextColor)
            textSize = 15f
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = false
            setupInstantTouch(this) { onKeyAction("ACTION_ABC") }
        }
        r4.addView(btnAbc)

        val emojiWeight = if (isLandscape) 1.0f else (if (isOnePiece) 1.25f else 1.15f)
        val btnEmoji = ImageButton(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, emojiWeight)
                .apply { setMargins(dp(2), 0, dp(2), 0) }
            if (isOnePiece) {
                setPadding(0, 0, 0, 0)
                background = ContextCompat.getDrawable(context, R.drawable.btn_onepiece_emoji)
                setImageDrawable(null)
            } else if (isAvengers) {
                background = resolveKeyBg(specialKeyBg, isSpecial = true)
                setPadding(dp(3), dp(3), dp(3), dp(3))
                setImageResource(R.drawable.ic_avengers_emoji)
                clearColorFilter()
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            } else {
                background = resolveKeyBg(specialKeyBg, isSpecial = true)
                setImageResource(R.drawable.ic_emoji_smile)
                setColorFilter(textColor)
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            }
            isClickable = true
            isFocusable = false
            setupInstantTouch(this) { onKeyAction("ACTION_EMOJI") }
        }
        r4.addView(btnEmoji)

        // Landscape Extra: Comma Key
        if (isLandscape) {
            val btnComma = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.95f)
                    .apply { setMargins(dp(2), 0, dp(2), 0) }
                background = resolveKeyBg(keyBg, isSpecial = false)
                text = ","
                setTextColor(textColor)
                textSize = 16f
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = false
                setupLetterKeyTouch(this) { onKeyAction(",") }
            }
            r4.addView(btnComma)
        }

        val spaceWeight = if (isLandscape) {
            2.5f
        } else {
            if (isOnePiece || isAvengers) {
                if (isDictationEnabled) 3.55f else 4.35f
            } else {
                if (isDictationEnabled) 3.6f else 4.4f
            }
        }
        val symSpaceKeyBg = when {
            isAvengers -> R.drawable.key_bg_avengers_space_slim
            isOnePiece -> R.drawable.key_bg_onepiece_space
            else -> keyBg
        }
        val symSpaceLabel = if (isOnePiece || isAvengers) "" else "spasi"
        val btnSpace = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, spaceWeight)
                .apply { setMargins(dp(2), 0, dp(2), 0) }
            background = resolveKeyBg(symSpaceKeyBg, isSpecial = false)
            if (isAvengers) {
                ContextCompat.getDrawable(context, R.drawable.ic_avengers_space_logo)?.let { logo ->
                    foreground = com.maoneart.ioskeyboard.theme.FitCenterDrawable(logo, insetPx = dp(6))
                }
            }
            text = symSpaceLabel
            setTextColor(if (isOnePiece) Color.parseColor("#FFE082") else secondaryTextColor)
            textSize = if (isOnePiece) 14.5f else 14f
            if (isOnePiece) {
                setTypeface(typeface, Typeface.BOLD)
                letterSpacing = 0.15f
                setShadowLayer(dp(2).toFloat(), 0f, dp(1.5f).toFloat(), Color.parseColor("#CC100602"))
            }
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = false
            setupSpacebarTrackpadTouch(this, symSpaceLabel, isDark, themeMode, { onKeyAction(" ") }, onCursorMove)
        }
        r4.addView(btnSpace)

        // Landscape Extra: Period Key
        if (isLandscape) {
            val btnPeriod = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.95f)
                    .apply { setMargins(dp(2), 0, dp(2), 0) }
                background = resolveKeyBg(keyBg, isSpecial = false)
                text = "."
                setTextColor(textColor)
                textSize = 16f
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = false
                setupLetterKeyTouch(this) { onKeyAction(".") }
            }
            r4.addView(btnPeriod)
        }

        // Dictation Microphone Button (Apple iOS Monochrome Mic) with Anti-Accidental Touch
        if (isDictationEnabled) {
            val btnMic = ImageButton(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, if (isLandscape) 0.85f else 0.95f)
                    .apply { setMargins(dp(2), 0, dp(2), 0) }
                background = resolveKeyBg(specialKeyBg, isSpecial = true)
                setImageResource(R.drawable.ic_mic_ios)
                setColorFilter(specialTextColor)
                scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
                isClickable = true
                isFocusable = false
                setupDictationKeyTouch(this) { onKeyAction("ACTION_DICTATION") }
            }
            micButtonRef = btnMic
            r4.addView(btnMic)
        } else {
            micButtonRef = null
        }

        // Return / Enter Action Button (return / Dead Center Search Icon)
        val btnReturn = ReturnButtonLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 2.2f)
                .apply { setMargins(dp(2), 0, dp(2), 0) }
            showText("return", 15f, if (isOnePiece) Color.parseColor("#FFE082") else textColor, specialKeyBg)
            isClickable = true
            isFocusable = false
            setupInstantTouch(this) { onKeyAction("ACTION_RETURN") }
        }
        returnButtonRef = btnReturn
        r4.addView(btnReturn)
        root.addView(r4)

        return root
    }

    // --- 2B. DEDICATED iOS NUMERIC KEYPAD (BANK TRANSFER, NOMINAL, REKENING, PIN, PHONE) ---
    fun createNumpadView(
        isDark: Boolean,
        themeMode: String = "auto",
        isPhoneInput: Boolean = false,
        onKeyAction: (String) -> Unit
    ): View {
        currentThemeMode = themeMode
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isMotionEventSplittingEnabled = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(2), dp(4), dp(2))
        }

        val isWoody = (themeMode == "woody")
        val isOnePiece = (themeMode == "onepiece")
        val isAvengers = (themeMode == "avengers")
        val keyBg = when {
            isAvengers -> R.drawable.key_bg_avengers
            isOnePiece -> R.drawable.key_bg_onepiece
            isWoody -> R.drawable.key_bg_woody
            isDark -> R.drawable.key_bg_ios_dark
            else -> R.drawable.key_bg_ios_light
        }
        val specialKeyBg = when {
            isAvengers -> R.drawable.key_bg_avengers_special
            isOnePiece -> R.drawable.key_bg_onepiece_special
            isWoody -> R.drawable.key_bg_woody_special
            isDark -> R.drawable.key_bg_special_dark
            else -> R.drawable.key_bg_special_light
        }
        val actionKeyBg = when {
            isAvengers -> R.drawable.key_bg_avengers_action
            isOnePiece -> R.drawable.key_bg_onepiece_action
            isWoody -> R.drawable.key_bg_woody_action
            else -> R.drawable.key_bg_blue
        }
        val textColor = when {
            isAvengers -> Color.parseColor("#C2F5D0")
            isOnePiece -> Color.parseColor("#FFF2D6")
            isWoody -> Color.parseColor("#FFF3E0")
            isDark -> Color.WHITE
            else -> Color.BLACK
        }
        val specialTextColor = when {
            isAvengers -> Color.parseColor("#E3ECE7")
            isOnePiece -> Color.parseColor("#FFE082")
            isWoody -> Color.parseColor("#FFF3E0")
            isDark -> Color.WHITE
            else -> Color.BLACK
        }
        val subColor = when {
            isAvengers -> Color.parseColor("#9FDDB1")
            isOnePiece -> Color.parseColor("#FFE082")
            isWoody -> Color.parseColor("#C4A587")
            isDark -> Color.parseColor("#98989D")
            else -> Color.parseColor("#8E8E93")
        }

        fun createNumpadDigitButton(digit: String, subLabel: String, weight: Float = 1.0f): View {
            return LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weight)
                    .apply { setMargins(dp(3), 0, dp(3), 0) }
                background = resolveKeyBg(keyBg, isSpecial = false)
                isClickable = true
                isFocusable = false

                val tvDigit = TextView(context).apply {
                    text = digit
                    setTextColor(textColor)
                    textSize = if (isLandscape) 20f else 23f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                }
                addView(tvDigit)

                if (subLabel.isNotEmpty()) {
                    val tvSub = TextView(context).apply {
                        text = subLabel
                        setTextColor(subColor)
                        textSize = 9f
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                        gravity = Gravity.CENTER
                        includeFontPadding = false
                    }
                    addView(tvSub)
                }

                setupInstantTouch(this) { onKeyAction(digit) }
            }
        }

        fun createNumpadSpecialButton(label: String, output: String, bgRes: Int = specialKeyBg, txtColor: Int = specialTextColor, weight: Float = 0.85f): TextView {
            return TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weight)
                    .apply { setMargins(dp(3), 0, dp(3), 0) }
                background = ContextCompat.getDrawable(context, bgRes)
                text = label
                setTextColor(txtColor)
                textSize = 16f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = false
                setupInstantTouch(this) { onKeyAction(output) }
            }
        }

        // Row 1: 1 | 2 ABC | 3 DEF | - (or +)
        val r1 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            isMotionEventSplittingEnabled = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f)
                .apply { setMargins(0, dp(2), 0, dp(2)) }
        }
        r1.addView(createNumpadDigitButton("1", " "))
        r1.addView(createNumpadDigitButton("2", "ABC"))
        r1.addView(createNumpadDigitButton("3", "DEF"))
        r1.addView(createNumpadSpecialButton(if (isPhoneInput) "+" else "-", if (isPhoneInput) "+" else "-"))
        root.addView(r1)

        // Row 2: 4 GHI | 5 JKL | 6 MNO | 000 (Ribuan Cepat Transfer Bank!)
        val r2 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            isMotionEventSplittingEnabled = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f)
                .apply { setMargins(0, dp(2), 0, dp(2)) }
        }
        r2.addView(createNumpadDigitButton("4", "GHI"))
        r2.addView(createNumpadDigitButton("5", "JKL"))
        r2.addView(createNumpadDigitButton("6", "MNO"))
        r2.addView(createNumpadSpecialButton("000", "000"))
        root.addView(r2)

        // Row 3: 7 PQRS | 8 TUV | 9 WXYZ | Backspace
        val r3 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            isMotionEventSplittingEnabled = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f)
                .apply { setMargins(0, dp(2), 0, dp(2)) }
        }
        r3.addView(createNumpadDigitButton("7", "PQRS"))
        r3.addView(createNumpadDigitButton("8", "TUV"))
        r3.addView(createNumpadDigitButton("9", "WXYZ"))
        val btnBackspace = ImageButton(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.85f)
                .apply { setMargins(dp(3), 0, dp(3), 0) }
            background = resolveKeyBg(specialKeyBg, isSpecial = true)
            setImageResource(R.drawable.ic_backspace)
            setColorFilter(specialTextColor)
            isClickable = true
            isFocusable = false
            setupRapidBackspaceTouch(this, onBackspace = { onKeyAction("ACTION_BACKSPACE") })
        }
        r3.addView(btnBackspace)
        root.addView(r3)

        // Row 4: ABC | 0 | . , | Return / Selesai
        val r4 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            isMotionEventSplittingEnabled = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f)
                .apply { setMargins(0, dp(2), 0, dp(2)) }
        }
        r4.addView(createNumpadSpecialButton("ABC", "ACTION_ABC", weight = 1.0f))
        r4.addView(createNumpadDigitButton("0", "", weight = 1.0f))
        r4.addView(createNumpadSpecialButton(".", ".", bgRes = keyBg, txtColor = textColor, weight = 1.0f))

        val btnReturn = ReturnButtonLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.85f)
                .apply { setMargins(dp(3), 0, dp(3), 0) }
            showText("✓", 18f, Color.WHITE, actionKeyBg)
            isClickable = true
            isFocusable = false
            setupInstantTouch(this) { onKeyAction("ACTION_RETURN") }
        }
        returnButtonRef = btnReturn
        r4.addView(btnReturn)
        root.addView(r4)

        return root
    }

    // --- 3. APPLE EMOJI & WHATSAPP STICKER BOARD LAYOUT ---
    fun createEmojiView(
        isDark: Boolean,
        onEmojiAction: (String) -> Unit,
        onStickerAction: (java.io.File) -> Unit,
        onAddStickerAction: () -> Unit,
        onBackAction: () -> Unit,
        onStartEmojiSearchAction: (() -> Unit)? = null
    ): View {
        val root = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val mainLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        // Modal Action Container (Overlay Glassmorphism)
        var modalOverlay: FrameLayout? = null

        fun hideModal() {
            modalOverlay?.let { root.removeView(it) }
            modalOverlay = null
        }

        fun showDeleteStickerModal(stickerFile: java.io.File, onDeleted: () -> Unit) {
            hideModal()
            val overlay = FrameLayout(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(Color.parseColor("#99000000"))
                isClickable = true
                isFocusable = true
                setOnClickListener { hideModal() }
            }

            val dialogCard = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                ).apply { setMargins(dp(28), 0, dp(28), 0) }
                background = ContextCompat.getDrawable(context, if (isDark) R.drawable.key_bg_special_dark else R.drawable.card_bg_ios)
                setPadding(dp(18), dp(16), dp(18), dp(16))
                isClickable = true
            }

            // Preview Image
            val ivPreview = android.widget.ImageView(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(72), dp(72)).apply {
                    setMargins(0, 0, 0, dp(10))
                }
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                try {
                    val bmp = android.graphics.BitmapFactory.decodeFile(stickerFile.absolutePath)
                    setImageBitmap(bmp)
                } catch (_: Throwable) {}
            }
            dialogCard.addView(ivPreview)

            val tvTitle = TextView(context).apply {
                text = "Hapus Stiker?"
                textSize = 15.5f
                setTextColor(if (isDark) Color.WHITE else Color.BLACK)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                gravity = Gravity.CENTER
            }
            dialogCard.addView(tvTitle)

            val tvSubtitle = TextView(context).apply {
                text = "Stiker ini akan dihapus permanen dari keyboard."
                textSize = 12f
                setTextColor(if (isDark) Color.parseColor("#98989D") else Color.parseColor("#8E8E93"))
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, dp(12))
            }
            dialogCard.addView(tvSubtitle)

            // Symmetrical 2-Column Action Grid (MaoneArt Glassmorphism Modal Rule)
            val btnRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(42)
                )
            }

            // Button 1: Batal
            val btnCancel = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f).apply {
                    setMargins(0, 0, dp(6), 0)
                }
                background = ContextCompat.getDrawable(context, if (isDark) R.drawable.key_bg_ios_dark else R.drawable.key_bg_special_light)
                text = "Batal"
                setTextColor(if (isDark) Color.WHITE else Color.BLACK)
                textSize = 13.5f
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = false
                setupInstantTouch(this) { hideModal() }
            }
            btnRow.addView(btnCancel)

            // Button 2: Hapus
            val btnDelete = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f).apply {
                    setMargins(dp(6), 0, 0, 0)
                }
                background = ContextCompat.getDrawable(context, if (isDark) R.drawable.key_bg_ios_dark else R.drawable.key_bg_special_light)
                text = "🗑️ Hapus"
                setTextColor(Color.parseColor("#FF3B30"))
                textSize = 13.5f
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = false
                setupInstantTouch(this) {
                    hideModal()
                    onDeleted()
                }
            }
            btnRow.addView(btnDelete)
            dialogCard.addView(btnRow)

            overlay.addView(dialogCard)
            modalOverlay = overlay
            root.addView(overlay)
        }

        var skinTonePopupOverlay: FrameLayout? = null

        fun hideSkinTonePopup() {
            skinTonePopupOverlay?.let { root.removeView(it) }
            skinTonePopupOverlay = null
        }

        fun showSkinTonePopup(baseEmoji: String, variants: List<String>, anchorView: View) {
            hideSkinTonePopup()
            val overlay = FrameLayout(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(Color.TRANSPARENT)
                isClickable = true
                isFocusable = true
                setOnClickListener { hideSkinTonePopup() }
            }

            val popupCard = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = ContextCompat.getDrawable(context, if (isDark) R.drawable.key_bg_special_dark else R.drawable.card_bg_ios)
                elevation = dp(8).toFloat()
                setPadding(dp(6), dp(4), dp(6), dp(4))
                isClickable = true
            }

            val allOptions = listOf(baseEmoji) + variants
            for (opt in allOptions) {
                val optFrame = FrameLayout(context).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply {
                        setMargins(dp(2), 0, dp(2), 0)
                    }
                    isClickable = true
                    setOnClickListener {
                        hideSkinTonePopup()
                        onEmojiAction(opt)
                    }
                }

                val optBmp = AppleEmojiAssetManager.getEmojiBitmap(context, opt)
                if (optBmp != null) {
                    val ivOpt = android.widget.ImageView(context).apply {
                        layoutParams = FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER)
                        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                        setImageBitmap(optBmp)
                    }
                    optFrame.addView(ivOpt)
                } else {
                    val tvOpt = TextView(context).apply {
                        layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                        text = opt
                        textSize = 20f
                        gravity = Gravity.CENTER
                    }
                    optFrame.addView(tvOpt)
                }
                popupCard.addView(optFrame)
            }

            val loc = IntArray(2)
            anchorView.getLocationInWindow(loc)
            val rootLoc = IntArray(2)
            root.getLocationInWindow(rootLoc)

            val relX = (loc[0] - rootLoc[0]) - dp(60)
            val relY = (loc[1] - rootLoc[1]) - dp(46)

            val lp = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                leftMargin = relX.coerceIn(dp(8), (root.width - dp(240)).coerceAtLeast(dp(8)))
                topMargin = relY.coerceAtLeast(dp(8))
            }

            overlay.addView(popupCard, lp)
            skinTonePopupOverlay = overlay
            root.addView(overlay)

            popupCard.scaleX = 0.5f
            popupCard.scaleY = 0.5f
            popupCard.alpha = 0f
            popupCard.animate()
                .scaleX(1.0f)
                .scaleY(1.0f)
                .alpha(1.0f)
                .setDuration(130L)
                .setInterpolator(OvershootInterpolator(2.0f))
                .start()
        }

        // Top Category Bar (Full iOS Emoji Library from iphoneemoji.com)
        val tabCategories = listOf(
            Pair("ANIMATED", "⚡ Gerak"),
            Pair("Smileys", "😀"),
            Pair("People", "👋"),
            Pair("Animals", "🐶"),
            Pair("Food", "🍔"),
            Pair("Activity", "⚽"),
            Pair("Travel", "✈️"),
            Pair("Objects", "💡"),
            Pair("Symbols", "💯"),
            Pair("Flags", "🚩"),
            Pair("STICKERS", "🖼️ Stiker"),
            Pair("ADD_STICKER", "➕")
        )

        val contentTabKeys = listOf(
            "ANIMATED", "Smileys", "People", "Animals", "Food", "Activity", "Travel", "Objects", "Symbols", "Flags", "STICKERS"
        )

        var activeCat = "ANIMATED"
        val tabViews = mutableMapOf<String, TextView>()

        val tabsScroll = android.widget.HorizontalScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(38)
            )
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(if (isDark) ContextCompat.getColor(context, R.color.ios_toolbar_dark) else ContextCompat.getColor(context, R.color.ios_toolbar_light))
        }

        val tabsLayout = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), 0, dp(6), 0)
        }

        var switchToCategoryRef: ((String, Int) -> Unit)? = null

        val contentContainer = SwipeableEmojiContainer(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1.0f
            )
            onSwipeLeft = {
                val currentIndex = contentTabKeys.indexOf(activeCat)
                if (currentIndex in 0 until contentTabKeys.size - 1) {
                    val nextCat = contentTabKeys[currentIndex + 1]
                    switchToCategoryRef?.invoke(nextCat, 1)
                }
            }
            onSwipeRight = {
                val currentIndex = contentTabKeys.indexOf(activeCat)
                if (currentIndex > 0) {
                    val prevCat = contentTabKeys[currentIndex - 1]
                    switchToCategoryRef?.invoke(prevCat, -1)
                }
            }
        }

        fun applySlideTransition(view: View, direction: Int) {
            if (direction != 0) {
                val startX = if (direction > 0) dp(80).toFloat() else -dp(80).toFloat()
                view.translationX = startX
                view.alpha = 0.45f
                view.animate()
                    .translationX(0f)
                    .alpha(1.0f)
                    .setDuration(160L)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            }
        }

        fun renderContent(selectedCategory: String, direction: Int = 0) {
            contentContainer.removeAllViews()

            if (selectedCategory == "ANIMATED") {
                // Render Live Animated Apple Emojis Grid (Hardware Animated WebP at 60 FPS)
                val scroll = ScrollView(context).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                    isVerticalScrollBarEnabled = true
                    isFillViewport = true
                }

                val layout = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(6), dp(4), dp(6), dp(4))
                }

                val items = AnimatedEmojiManager.items
                val columns = 6
                var row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48))
                }
                var count = 0
                var rowIndex = 0

                for (item in items) {
                    val itemContainer = FrameLayout(context).apply {
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f)
                        isClickable = true
                        isFocusable = false

                        val delay = (rowIndex * 20L).coerceAtMost(200L)
                        alpha = 0f
                        scaleX = 0.5f
                        scaleY = 0.5f
                        animate()
                            .alpha(1.0f)
                            .scaleX(1.0f)
                            .scaleY(1.0f)
                            .setStartDelay(delay)
                            .setDuration(220L)
                            .setInterpolator(OvershootInterpolator(2.0f))
                            .start()

                        setOnClickListener { v ->
                            v.animate().cancel()
                            v.scaleX = 1.0f
                            v.scaleY = 1.0f
                            v.rotation = 0f

                            try {
                                v.performHapticFeedback(
                                    android.view.HapticFeedbackConstants.KEYBOARD_TAP,
                                    android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                                )
                            } catch (_: Throwable) {}

                            val wobbleAngle = if (item.unicode.hashCode() % 2 == 0) 16f else -16f

                            v.animate()
                                .scaleX(1.5f)
                                .scaleY(1.5f)
                                .rotation(wobbleAngle)
                                .setDuration(120L)
                                .setInterpolator(OvershootInterpolator(3.5f))
                                .withEndAction {
                                    v.animate()
                                        .scaleX(1.0f)
                                        .scaleY(1.0f)
                                        .rotation(0f)
                                        .setDuration(180L)
                                        .setInterpolator(DecelerateInterpolator())
                                        .start()
                                }
                                .start()

                            onEmojiAction(item.unicode)
                        }
                    }

                    val ivEmoji = android.widget.ImageView(context).apply {
                        layoutParams = FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER)
                        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                    }

                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            val source = ImageDecoder.createSource(context.assets, "animated_emojis/${item.fileName}")
                            val drawable = ImageDecoder.decodeDrawable(source)
                            ivEmoji.setImageDrawable(drawable)
                            if (drawable is AnimatedImageDrawable) {
                                drawable.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                                drawable.start()
                            }
                        } else {
                            context.assets.open("animated_emojis/${item.fileName}").use { stream ->
                                val bmp = BitmapFactory.decodeStream(stream)
                                ivEmoji.setImageBitmap(bmp)
                            }
                        }
                        itemContainer.addView(ivEmoji)
                    } catch (_: Throwable) {
                        val bmp = AppleEmojiAssetManager.getEmojiBitmap(context, item.unicode)
                        if (bmp != null) {
                            val ivFallback = android.widget.ImageView(context).apply {
                                layoutParams = FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER)
                                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                                setImageBitmap(bmp)
                            }
                            itemContainer.addView(ivFallback)
                        } else {
                            val fallbackTv = TextView(context).apply {
                                text = item.unicode
                                textSize = 25f
                                gravity = Gravity.CENTER
                                layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                            }
                            itemContainer.addView(fallbackTv)
                        }
                    }

                    row.addView(itemContainer)
                    count++

                    if (count == columns) {
                        layout.addView(row)
                        rowIndex++
                        row = LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48))
                        }
                        count = 0
                    }
                }

                if (count > 0) {
                    while (count < columns) {
                        val spacer = View(context).apply {
                            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f)
                        }
                        row.addView(spacer)
                        count++
                    }
                    layout.addView(row)
                }

                scroll.addView(layout)
                contentContainer.addView(scroll)
                applySlideTransition(scroll, direction)
            } else if (selectedCategory == "STICKERS") {
                // Authentic iOS 18 Sticker Grid (120 FPS RecyclerView + LRU async thumb decode + "+" tile first!)
                val stickerManager = com.maoneart.ioskeyboard.sticker.StickerManager(context)
                val stickers = stickerManager.getStickers()

                val wrapper = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                    setPadding(dp(8), dp(4), dp(8), dp(2))
                }

                // Compact iOS Header Strip
                val headerStrip = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(22)
                    ).apply { setMargins(dp(4), 0, dp(4), dp(4)) }
                }
                headerStrip.addView(TextView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    text = if (stickers.isEmpty()) "Stiker WhatsApp" else "Stiker • ${stickers.size}"
                    setTextColor(if (isDark) Color.parseColor("#AEAEB2") else Color.parseColor("#6C6C70"))
                    textSize = 11.5f
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                })
                headerStrip.addView(TextView(context).apply {
                    text = if (stickers.isEmpty()) "Ketuk + untuk tambah" else "Tahan untuk hapus"
                    setTextColor(Color.parseColor("#8E8E93"))
                    textSize = 10.5f
                })
                wrapper.addView(headerStrip)

                val cols = if (isLandscape) 6 else 4
                val thumbSize = dp(68)
                val recycler = androidx.recyclerview.widget.RecyclerView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        0,
                        1f
                    )
                    layoutManager = androidx.recyclerview.widget.GridLayoutManager(context, cols)
                    setItemViewCacheSize(24)
                    overScrollMode = View.OVER_SCROLL_NEVER
                }

                recycler.adapter = object : androidx.recyclerview.widget.RecyclerView.Adapter<androidx.recyclerview.widget.RecyclerView.ViewHolder>() {
                    override fun getItemCount(): Int = stickers.size + 1 // Slot 0 = "+" Add Tile

                    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): androidx.recyclerview.widget.RecyclerView.ViewHolder {
                        val itemFrame = FrameLayout(context).apply {
                            layoutParams = androidx.recyclerview.widget.RecyclerView.LayoutParams(
                                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                dp(74)
                            ).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
                            isClickable = true
                            isFocusable = false
                        }
                        val ivSticker = android.widget.ImageView(context).apply {
                            layoutParams = FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT,
                                FrameLayout.LayoutParams.MATCH_PARENT
                            ).apply { setMargins(dp(6), dp(6), dp(6), dp(6)) }
                            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                        }
                        val addGroup = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            gravity = Gravity.CENTER
                            layoutParams = FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT,
                                FrameLayout.LayoutParams.MATCH_PARENT
                            )
                            val plusCircle = TextView(context).apply {
                                layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
                                background = GradientDrawable().apply {
                                    shape = GradientDrawable.OVAL
                                    setColor(Color.parseColor("#007AFF"))
                                }
                                text = "+"
                                setTextColor(Color.WHITE)
                                textSize = 18f
                                typeface = Typeface.DEFAULT_BOLD
                                gravity = Gravity.CENTER
                                includeFontPadding = false
                            }
                            val label = TextView(context).apply {
                                text = "Tambah"
                                setTextColor(Color.parseColor("#007AFF"))
                                textSize = 10.5f
                                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                                setPadding(0, dp(3), 0, 0)
                            }
                            addView(plusCircle)
                            addView(label)
                        }
                        itemFrame.addView(ivSticker)
                        itemFrame.addView(addGroup)
                        return object : androidx.recyclerview.widget.RecyclerView.ViewHolder(itemFrame) {}
                    }

                    override fun onBindViewHolder(holder: androidx.recyclerview.widget.RecyclerView.ViewHolder, position: Int) {
                        val itemFrame = holder.itemView as FrameLayout
                        val ivSticker = itemFrame.getChildAt(0) as android.widget.ImageView
                        val addGroup = itemFrame.getChildAt(1) as LinearLayout

                        if (position == 0) {
                            ivSticker.visibility = View.GONE
                            ivSticker.tag = null
                            addGroup.visibility = View.VISIBLE
                            itemFrame.background = GradientDrawable().apply {
                                shape = GradientDrawable.RECTANGLE
                                cornerRadius = dp(14).toFloat()
                                setColor(if (isDark) Color.parseColor("#26007AFF") else Color.parseColor("#14007AFF"))
                                setStroke(dp(1), Color.parseColor("#66007AFF"))
                            }
                            itemFrame.setOnLongClickListener(null)
                            itemFrame.setOnClickListener {
                                it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                                onAddStickerAction()
                            }
                        } else {
                            val stickerFile = stickers[position - 1]
                            addGroup.visibility = View.GONE
                            ivSticker.visibility = View.VISIBLE
                            itemFrame.background = GradientDrawable().apply {
                                shape = GradientDrawable.RECTANGLE
                                cornerRadius = dp(14).toFloat()
                                setColor(if (isDark) Color.parseColor("#2C2C2E") else Color.parseColor("#F5F5F7"))
                                setStroke(1, if (isDark) Color.parseColor("#26FFFFFF") else Color.parseColor("#E5E5EA"))
                            }
                            loadClipboardThumbAsync(ivSticker, stickerFile.absolutePath, thumbSize, thumbSize)

                            itemFrame.setOnClickListener { v ->
                                v.animate().cancel()
                                v.animate()
                                    .scaleX(1.18f)
                                    .scaleY(1.18f)
                                    .setDuration(95L)
                                    .setInterpolator(OvershootInterpolator(2.4f))
                                    .withEndAction {
                                        v.animate().scaleX(1.0f).scaleY(1.0f).setDuration(110L).start()
                                    }
                                    .start()
                                onStickerAction(stickerFile)
                            }
                            itemFrame.setOnLongClickListener {
                                it.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                                showDeleteStickerModal(stickerFile) {
                                    stickerManager.deleteSticker(stickerFile)
                                    renderContent("STICKERS")
                                }
                                true
                            }
                        }
                    }
                }

                wrapper.addView(recycler)
                contentContainer.addView(wrapper)
                applySlideTransition(wrapper, direction)
            } else {
                // Render Emojis for selected category using 120 FPS Hardware-Recycled Grid (Butter-smooth transitions)
                val emojiList = if (selectedCategory.startsWith("FILTER:")) {
                    val query = selectedCategory.removePrefix("FILTER:")
                    com.maoneart.ioskeyboard.emoji.EmojiSearchEngine.searchEmojis(query, 80)
                } else {
                    EmojiBoardManager.emojis[selectedCategory] ?: emptyList()
                }

                val recyclerView = androidx.recyclerview.widget.RecyclerView(context).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                    layoutManager = androidx.recyclerview.widget.GridLayoutManager(context, if (isLandscape) 14 else 8)
                    setPadding(dp(4), dp(4), dp(4), dp(4))
                    clipToPadding = false
                    isVerticalScrollBarEnabled = true
                    setItemViewCacheSize(32)
                }

                val adapter = object : androidx.recyclerview.widget.RecyclerView.Adapter<androidx.recyclerview.widget.RecyclerView.ViewHolder>() {
                    override fun getItemCount(): Int = emojiList.size

                    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): androidx.recyclerview.widget.RecyclerView.ViewHolder {
                        val itemContainer = FrameLayout(context).apply {
                            layoutParams = android.view.ViewGroup.LayoutParams(
                                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                dp(44)
                            )
                            isClickable = true
                            isFocusable = false
                        }
                        val ivEmoji = android.widget.ImageView(context).apply {
                            layoutParams = FrameLayout.LayoutParams(dp(29), dp(29), Gravity.CENTER)
                            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                        }
                        val tvFallback = TextView(context).apply {
                            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                            textSize = 24f
                            gravity = Gravity.CENTER
                            visibility = View.GONE
                        }
                        itemContainer.addView(ivEmoji)
                        itemContainer.addView(tvFallback)
                        return object : androidx.recyclerview.widget.RecyclerView.ViewHolder(itemContainer) {}
                    }

                    override fun onBindViewHolder(holder: androidx.recyclerview.widget.RecyclerView.ViewHolder, position: Int) {
                        val emo = emojiList[position]
                        val container = holder.itemView as FrameLayout
                        val iv = container.getChildAt(0) as android.widget.ImageView
                        val tv = container.getChildAt(1) as TextView

                        val bmp = AppleEmojiAssetManager.getEmojiBitmap(context, emo)
                        if (bmp != null) {
                            iv.setImageBitmap(bmp)
                            iv.visibility = View.VISIBLE
                            tv.visibility = View.GONE
                        } else {
                            tv.text = emo
                            tv.visibility = View.VISIBLE
                            iv.visibility = View.GONE
                        }

                        val variants = SkinToneManager.skinToneMap[emo]
                        if (variants != null) {
                            container.setOnLongClickListener { v ->
                                try {
                                    v.performHapticFeedback(
                                        android.view.HapticFeedbackConstants.LONG_PRESS,
                                        android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                                    )
                                } catch (_: Throwable) {}
                                showSkinTonePopup(emo, variants, v)
                                true
                            }
                        } else {
                            container.setOnLongClickListener(null)
                        }

                        container.setOnClickListener { v ->
                            v.animate().cancel()
                            v.scaleX = 1.0f
                            v.scaleY = 1.0f
                            v.rotation = 0f

                            try {
                                v.performHapticFeedback(
                                    android.view.HapticFeedbackConstants.KEYBOARD_TAP,
                                    android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                                )
                            } catch (_: Throwable) {}

                            val wobbleAngle = if (emo.hashCode() % 2 == 0) 16f else -16f

                            v.animate()
                                .scaleX(1.6f)
                                .scaleY(1.6f)
                                .rotation(wobbleAngle)
                                .setDuration(120L)
                                .setInterpolator(OvershootInterpolator(3.5f))
                                .withEndAction {
                                    v.animate()
                                        .scaleX(1.0f)
                                        .scaleY(1.0f)
                                        .rotation(0f)
                                        .setDuration(180L)
                                        .setInterpolator(DecelerateInterpolator())
                                        .start()
                                }
                                .start()

                            onEmojiAction(emo)
                        }
                    }
                }

                recyclerView.adapter = adapter
                contentContainer.addView(recyclerView)
                applySlideTransition(recyclerView, direction)
            }
        }

        fun updateTabStyles() {
            for ((key, btn) in tabViews) {
                if (key == activeCat) {
                    btn.setBackgroundResource(R.drawable.key_bg_blue)
                    btn.setTextColor(Color.WHITE)
                } else {
                    btn.setBackgroundColor(Color.TRANSPARENT)
                    btn.setTextColor(if (isDark) Color.LTGRAY else Color.DKGRAY)
                }
                btn.setTypeface(btn.typeface, if (key == activeCat) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            }
        }

        fun switchToCategory(newCat: String, direction: Int = 0) {
            if (newCat == activeCat && direction == 0) return
            activeCat = newCat
            updateTabStyles()
            renderContent(activeCat, direction)

            tabViews[newCat]?.let { tabBtn ->
                tabsScroll.post {
                    val scrollX = tabBtn.left - (tabsScroll.width / 2) + (tabBtn.width / 2)
                    tabsScroll.smoothScrollTo(scrollX.coerceAtLeast(0), 0)
                }
            }
        }
        switchToCategoryRef = { cat, dir -> switchToCategory(cat, dir) }

        // Build Tab Buttons
        for ((catKey, catLabel) in tabCategories) {
            val tabBtn = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(28)
                ).apply { setMargins(dp(3), 0, dp(3), 0) }
                setPadding(dp(10), 0, dp(10), 0)
                gravity = Gravity.CENTER
                text = catLabel
                textSize = 13.5f
                isClickable = true
                isFocusable = false

                setOnClickListener { v ->
                    v.animate().cancel()
                    v.animate()
                        .scaleX(1.18f)
                        .scaleY(1.18f)
                        .setDuration(90L)
                        .setInterpolator(OvershootInterpolator(2.5f))
                        .withEndAction {
                            v.animate().scaleX(1.0f).scaleY(1.0f).setDuration(100L).start()
                        }
                        .start()

                    if (catKey == "ADD_STICKER") {
                        onAddStickerAction()
                    } else {
                        val oldIdx = contentTabKeys.indexOf(activeCat)
                        val newIdx = contentTabKeys.indexOf(catKey)
                        val dir = if (newIdx > oldIdx) 1 else if (newIdx < oldIdx) -1 else 0
                        switchToCategory(catKey, dir)
                    }
                }
            }
            tabViews[catKey] = tabBtn
            tabsLayout.addView(tabBtn)
        }

        tabsScroll.addView(tabsLayout)

        mainLayout.addView(tabsScroll)

        // Initial content render
        updateTabStyles()
        renderContent(activeCat, 0)

        mainLayout.addView(contentContainer)

        // Bottom Bar (ABC + Backspace)
        val bottomBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(42)
            ).apply { setMargins(dp(6), dp(2), dp(6), dp(4)) }
        }

        val btnAbc = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(70), LinearLayout.LayoutParams.MATCH_PARENT)
            background = ContextCompat.getDrawable(context, if (isDark) R.drawable.key_bg_special_dark else R.drawable.key_bg_special_light)
            text = "ABC"
            setTextColor(if (isDark) Color.WHITE else Color.BLACK)
            textSize = 15f
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = false
            setupInstantTouch(this) { onBackAction() }
        }
        bottomBar.addView(btnAbc)

        val spacer = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, 0, 1.0f)
        }
        bottomBar.addView(spacer)

        val btnBackspace = ImageButton(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(70), LinearLayout.LayoutParams.MATCH_PARENT)
            background = ContextCompat.getDrawable(context, if (isDark) R.drawable.key_bg_special_dark else R.drawable.key_bg_special_light)
            setImageResource(R.drawable.ic_backspace)
            setColorFilter(if (isDark) Color.WHITE else Color.BLACK)
            isClickable = true
            isFocusable = false
            setupRapidBackspaceTouch(this, onBackspace = { onEmojiAction("ACTION_BACKSPACE") })
        }
        bottomBar.addView(btnBackspace)
        mainLayout.addView(bottomBar)

        root.addView(mainLayout)
        return root
    }


    private fun decodeSampledBitmap(path: String, reqWidth: Int, reqHeight: Int): Bitmap? {
        return try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, options)
            var inSampleSize = 1
            if (options.outHeight > reqHeight || options.outWidth > reqWidth) {
                val halfHeight = options.outHeight / 2
                val halfWidth = options.outWidth / 2
                while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
                    inSampleSize *= 2
                }
            }
            val decodeOptions = BitmapFactory.Options().apply {
                this.inSampleSize = inSampleSize.coerceAtLeast(1)
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(path, decodeOptions)
        } catch (_: Throwable) {
            null
        }
    }

    // In-memory LRU thumbnail cache & async decoder for 120 FPS lag-free Clipboard
    private val clipThumbExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val clipMainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val clipThumbCache = object : android.util.LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private fun loadClipboardThumbAsync(imageView: ImageView, path: String, reqW: Int, reqH: Int) {
        val cacheKey = "$path|${reqW}x$reqH"
        imageView.tag = cacheKey
        val cached = clipThumbCache.get(cacheKey)
        if (cached != null && !cached.isRecycled) {
            imageView.setImageBitmap(cached)
            return
        }
        imageView.setImageDrawable(null)
        try {
            clipThumbExecutor.execute {
                val bm = decodeSampledBitmap(path, reqW, reqH)
                if (bm != null) {
                    clipThumbCache.put(cacheKey, bm)
                    clipMainHandler.post {
                        if (imageView.tag == cacheKey && !bm.isRecycled) {
                            imageView.setImageBitmap(bm)
                        }
                    }
                }
            }
        } catch (_: Throwable) {}
    }

    // --- 4. CLIPBOARD HISTORY VIEW (120 FPS RecyclerView Card & List Mode + Pin/Delete Glassmorphic Action Modal) ---
    fun createClipboardView(
        isDark: Boolean,
        themeMode: String = "auto",
        items: List<com.maoneart.ioskeyboard.clipboard.ClipboardItem>,
        currentViewMode: String = "card",
        hasMediaPermission: Boolean = true,
        onRequestMediaPermission: (() -> Unit)? = null,
        onPasteAction: (String) -> Unit,
        onPasteImageAction: ((com.maoneart.ioskeyboard.clipboard.ClipboardItem) -> Unit)? = null,
        onTogglePinAction: (String) -> Unit,
        onDeleteAction: (String) -> Unit,
        onClearUnpinnedAction: () -> Unit,
        onToggleViewMode: (String) -> Unit,
        onCloseAction: () -> Unit
    ): View {
        val root = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val mainLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }

        val isWoody = (themeMode == "woody")
        val isOnePiece = (themeMode == "onepiece")
        val isAvengers = (themeMode == "avengers")
        val cardBg = when {
            isAvengers -> R.drawable.key_bg_avengers
            isOnePiece -> R.drawable.key_bg_onepiece
            isWoody -> R.drawable.key_bg_woody
            isDark -> R.drawable.key_bg_ios_dark
            else -> R.drawable.key_bg_ios_light
        }
        val textColor = when {
            isAvengers -> Color.parseColor("#C2F5D0")
            isOnePiece -> Color.parseColor("#FFE082")
            isWoody -> Color.parseColor("#FFF3E0")
            isDark -> Color.WHITE
            else -> Color.BLACK
        }
        val subtextColor = when {
            isAvengers -> Color.parseColor("#8CCCA0")
            isOnePiece -> Color.parseColor("#C4A587")
            isWoody -> Color.parseColor("#C4A587")
            isDark -> Color.parseColor("#98989D")
            else -> Color.parseColor("#8E8E93")
        }

        // Header Row
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(38)
            ).apply { setMargins(0, 0, 0, dp(4)) }
        }

        val title = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f)
            text = "📋 Papan Klip"
            setTextColor(textColor)
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        headerRow.addView(title)

        // View Mode Toggle Button (Card vs List)
        val btnMode = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(72), dp(30)).apply { setMargins(0, 0, dp(6), 0) }
            background = ContextCompat.getDrawable(context, if (isOnePiece) R.drawable.key_bg_onepiece_special else if (isWoody) R.drawable.key_bg_woody_special else if (isDark) R.drawable.key_bg_special_dark else R.drawable.key_bg_special_light)
            text = if (currentViewMode == "card") "🎴 Card" else "📑 List"
            setTextColor(textColor)
            textSize = 12f
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = false
            setupInstantTouch(this) {
                onToggleViewMode(if (currentViewMode == "card") "list" else "card")
            }
        }
        headerRow.addView(btnMode)

        // Modal Action Container (Overlay Glassmorphism)
        var modalOverlay: FrameLayout? = null

        fun hideModal() {
            modalOverlay?.let { root.removeView(it) }
            modalOverlay = null
        }

        fun showClearConfirmModal() {
            hideModal()
            val overlay = FrameLayout(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(Color.parseColor("#99000000"))
                isClickable = true
                isFocusable = true
                setOnClickListener { hideModal() }
            }

            val dialogCard = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                ).apply { setMargins(dp(22), 0, dp(22), 0) }
                background = ContextCompat.getDrawable(context, if (isWoody) R.drawable.key_bg_woody else if (isDark) R.drawable.key_bg_special_dark else R.drawable.card_bg_ios)
                setPadding(dp(18), dp(16), dp(18), dp(16))
                isClickable = true
            }

            val tvTitle = TextView(context).apply {
                text = "Bersihkan Papan Klip?"
                textSize = 15.5f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(textColor)
                gravity = Gravity.CENTER
            }
            dialogCard.addView(tvTitle)

            val tvDesc = TextView(context).apply {
                text = "Semua riwayat yang tidak disematkan akan dihapus. Item yang di-pin (📌) akan tetap tersimpan aman."
                textSize = 12.5f
                setTextColor(subtextColor)
                gravity = Gravity.CENTER
                setPadding(0, dp(6), 0, dp(14))
            }
            dialogCard.addView(tvDesc)

            // Symmetrical 2-Column Action Grid (MaoneArt Glassmorphism Rule)
            val btnRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(42)
                )
            }

            val btnCancel = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f).apply {
                    setMargins(0, 0, dp(6), 0)
                }
                background = ContextCompat.getDrawable(context, if (isDark || isWoody) R.drawable.key_bg_special_dark else R.drawable.key_bg_special_light)
                text = "Batal"
                setTextColor(textColor)
                textSize = 13.5f
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = false
                setupInstantTouch(this) { hideModal() }
            }
            btnRow.addView(btnCancel)

            val btnConfirm = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f).apply {
                    setMargins(dp(6), 0, 0, 0)
                }
                background = ContextCompat.getDrawable(context, if (isWoody) R.drawable.key_bg_woody_action else R.drawable.key_bg_blue)
                text = "🗑️ Bersihkan"
                setTextColor(Color.WHITE)
                textSize = 13.5f
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = false
                setupInstantTouch(this) {
                    hideModal()
                    onClearUnpinnedAction()
                }
            }
            btnRow.addView(btnConfirm)
            dialogCard.addView(btnRow)

            overlay.addView(dialogCard)
            modalOverlay = overlay
            root.addView(overlay)
        }

        // Clear Unpinned Button
        if (items.any { !it.isPinned }) {
            val btnClear = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(72), dp(30)).apply { setMargins(0, 0, dp(6), 0) }
                background = ContextCompat.getDrawable(context, if (isOnePiece) R.drawable.key_bg_onepiece_special else if (isWoody) R.drawable.key_bg_woody_special else if (isDark) R.drawable.key_bg_special_dark else R.drawable.key_bg_special_light)
                text = "🗑️ Bersih"
                setTextColor(subtextColor)
                textSize = 11.5f
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = false
                setupInstantTouch(this) { showClearConfirmModal() }
            }
            headerRow.addView(btnClear)
        }

        // Close Button
        val btnClose = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(60), dp(30))
            background = ContextCompat.getDrawable(context, if (isOnePiece) R.drawable.key_bg_onepiece_action else if (isWoody) R.drawable.key_bg_woody_action else R.drawable.key_bg_blue)
            text = "Tutup"
            setTextColor(Color.WHITE)
            textSize = 12.5f
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = false
            setupInstantTouch(this) { onCloseAction() }
        }
        headerRow.addView(btnClose)
        mainLayout.addView(headerRow)

        fun showActionModal(item: com.maoneart.ioskeyboard.clipboard.ClipboardItem) {
            hideModal()
            val overlay = FrameLayout(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(Color.parseColor("#99000000"))
                isClickable = true
                isFocusable = true
                setOnClickListener { hideModal() }
            }

            val dialogCard = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                ).apply { setMargins(dp(20), 0, dp(20), 0) }
                background = ContextCompat.getDrawable(context, if (isWoody) R.drawable.key_bg_woody else if (isDark) R.drawable.key_bg_special_dark else R.drawable.card_bg_ios)
                setPadding(dp(16), dp(14), dp(16), dp(14))
                isClickable = true
            }

            // Preview snippet or screenshot image
            if (item.isImage && item.imagePath != null) {
                val ivPreview = ImageView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(110)
                    ).apply { setMargins(0, 0, 0, dp(4)) }
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    background = ContextCompat.getDrawable(context, if (isWoody) R.drawable.key_bg_woody_special else if (isDark) R.drawable.key_bg_ios_dark else R.drawable.key_bg_ios_light)
                    try {
                        val bm = decodeSampledBitmap(item.imagePath, dp(240), dp(110))
                        if (bm != null) setImageBitmap(bm)
                    } catch (_: Throwable) {}
                }
                dialogCard.addView(ivPreview)

                val tvLabel = TextView(context).apply {
                    text = "📸 Tangkapan Layar (Screenshot)"
                    textSize = 12f
                    setTextColor(subtextColor)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(2), 0, dp(6))
                }
                dialogCard.addView(tvLabel)
            } else {
                val tvPreview = TextView(context).apply {
                    text = item.text
                    maxLines = 3
                    textSize = 13.5f
                    setTextColor(textColor)
                    setPadding(dp(10), dp(8), dp(10), dp(10))
                    background = ContextCompat.getDrawable(context, if (isWoody) R.drawable.key_bg_woody_special else if (isDark) R.drawable.key_bg_ios_dark else R.drawable.key_bg_ios_light)
                }
                dialogCard.addView(tvPreview)
            }

            // Symmetrical 2-Column Action Grid (MaoneArt Rule)
            val btnRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(42)
                ).apply { setMargins(0, dp(12), 0, 0) }
            }

            // Button 1: Pin / Unpin
            val btnPin = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f).apply {
                    setMargins(0, 0, dp(6), 0)
                }
                background = ContextCompat.getDrawable(context, if (isWoody) R.drawable.key_bg_woody_action else R.drawable.key_bg_blue)
                text = if (item.isPinned) "📌 Batal Pin" else "📌 Sematkan"
                setTextColor(Color.WHITE)
                textSize = 13.5f
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = false
                setupInstantTouch(this) {
                    hideModal()
                    onTogglePinAction(item.id)
                }
            }
            btnRow.addView(btnPin)

            // Button 2: Delete
            val btnDelete = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f).apply {
                    setMargins(dp(6), 0, 0, 0)
                }
                background = ContextCompat.getDrawable(context, if (isDark || isWoody) R.drawable.key_bg_special_dark else R.drawable.key_bg_special_light)
                text = "🗑️ Hapus"
                setTextColor(Color.parseColor("#FF3B30"))
                textSize = 13.5f
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = false
                setupInstantTouch(this) {
                    hideModal()
                    onDeleteAction(item.id)
                }
            }
            btnRow.addView(btnDelete)
            dialogCard.addView(btnRow)

            overlay.addView(dialogCard)
            modalOverlay = overlay
            root.addView(overlay)
        }

            if (!hasMediaPermission && onRequestMediaPermission != null) {
                val btnPerm = TextView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(34)).apply {
                        setMargins(0, 0, 0, dp(4))
                    }
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(9).toFloat()
                        setColor(if (isAvengers) Color.parseColor("#CC183D2B") else if (isDark) Color.parseColor("#2C2C2E") else Color.parseColor("#E8F2FF"))
                        setStroke(dp(1), Color.parseColor(if (isAvengers) "#2ECC71" else "#007AFF"))
                    }
                    text = "📸 Izinkan akses foto agar screenshot otomatis masuk ke papan klip"
                    setTextColor(if (isAvengers) Color.parseColor("#BFF5CE") else Color.parseColor("#007AFF"))
                    textSize = 11.5f
                    setTypeface(typeface, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    isClickable = true
                    setupInstantTouch(this) { onRequestMediaPermission() }
                }
                mainLayout.addView(btnPerm)
            }

        // 120 FPS Hardware-Recycled Content (Zero lag even with 50+ items & screenshots!)
        if (items.isEmpty()) {
            val empty = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1.0f
                )
                text = "Belum ada teks atau screenshot tersimpan."
                setTextColor(subtextColor)
                textSize = 13f
                setPadding(dp(16), dp(32), dp(16), dp(32))
                gravity = Gravity.CENTER
            }
            mainLayout.addView(empty)
        } else {
            val isCardMode = (currentViewMode == "card")
            val recycler = androidx.recyclerview.widget.RecyclerView(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1.0f
                )
                layoutManager = if (isCardMode) {
                    androidx.recyclerview.widget.GridLayoutManager(context, 2)
                } else {
                    androidx.recyclerview.widget.LinearLayoutManager(context)
                }
                setHasFixedSize(true)
                setItemViewCacheSize(16)
                isVerticalScrollBarEnabled = true
                overScrollMode = View.OVER_SCROLL_NEVER
            }

            val thumbCardW = dp(160)
            val thumbCardH = dp(76)
            val thumbListSize = dp(44)
            val cardBgDrawable = ContextCompat.getDrawable(context, cardBg)

            recycler.adapter = object : androidx.recyclerview.widget.RecyclerView.Adapter<androidx.recyclerview.widget.RecyclerView.ViewHolder>() {
                override fun getItemCount(): Int = items.size

                override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): androidx.recyclerview.widget.RecyclerView.ViewHolder {
                    if (isCardMode) {
                        val card = FrameLayout(context).apply {
                            layoutParams = androidx.recyclerview.widget.RecyclerView.LayoutParams(
                                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                dp(76)
                            ).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }
                            background = cardBgDrawable?.constantState?.newDrawable()?.mutate() ?: ContextCompat.getDrawable(context, cardBg)
                            setPadding(dp(8), dp(7), dp(8), dp(7))
                            isClickable = true
                            isFocusable = false
                        }
                        val ivThumb = ImageView(context).apply {
                            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            visibility = View.GONE
                        }
                        val badgeLabel = TextView(context).apply {
                            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
                            text = "📸 Screenshot"
                            textSize = 10f
                            setTextColor(Color.WHITE)
                            setBackgroundColor(Color.parseColor("#A6000000"))
                            setPadding(dp(6), dp(2), dp(6), dp(2))
                            visibility = View.GONE
                        }
                        val tvText = TextView(context).apply {
                            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                            maxLines = 3
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            textSize = 12.5f
                            setTextColor(textColor)
                        }
                        val pinBadge = TextView(context).apply {
                            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END)
                            text = "📌"
                            textSize = 11f
                            visibility = View.GONE
                        }
                        card.addView(ivThumb)
                        card.addView(badgeLabel)
                        card.addView(tvText)
                        card.addView(pinBadge)
                        return object : androidx.recyclerview.widget.RecyclerView.ViewHolder(card) {}
                    } else {
                        val listCard = FrameLayout(context).apply {
                            layoutParams = androidx.recyclerview.widget.RecyclerView.LayoutParams(
                                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply { setMargins(0, dp(3), 0, dp(3)) }
                            background = cardBgDrawable?.constantState?.newDrawable()?.mutate() ?: ContextCompat.getDrawable(context, cardBg)
                            setPadding(dp(12), dp(10), dp(12), dp(10))
                            isClickable = true
                            isFocusable = false
                        }
                        val rowLayout = LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
                        }
                        val pinTv = TextView(context).apply {
                            text = "📌 "
                            textSize = 13f
                            visibility = View.GONE
                        }
                        val ivThumb = ImageView(context).apply {
                            layoutParams = LinearLayout.LayoutParams(thumbListSize, thumbListSize).apply {
                                setMargins(0, 0, dp(10), 0)
                            }
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            visibility = View.GONE
                        }
                        val snippetView = TextView(context).apply {
                            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f)
                            maxLines = 2
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            textSize = 13.5f
                            setTextColor(textColor)
                        }
                        rowLayout.addView(pinTv)
                        rowLayout.addView(ivThumb)
                        rowLayout.addView(snippetView)
                        listCard.addView(rowLayout)
                        return object : androidx.recyclerview.widget.RecyclerView.ViewHolder(listCard) {}
                    }
                }

                override fun onBindViewHolder(holder: androidx.recyclerview.widget.RecyclerView.ViewHolder, position: Int) {
                    val item = items[position]
                    val container = holder.itemView as FrameLayout

                    container.setOnClickListener {
                        if (item.isImage && onPasteImageAction != null) {
                            onPasteImageAction(item)
                        } else {
                            onPasteAction(item.text)
                        }
                    }
                    container.setOnLongClickListener {
                        container.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                        showActionModal(item)
                        true
                    }

                    if (isCardMode) {
                        val ivThumb = container.getChildAt(0) as ImageView
                        val badgeLabel = container.getChildAt(1) as TextView
                        val tvText = container.getChildAt(2) as TextView
                        val pinBadge = container.getChildAt(3) as TextView

                        if (item.isImage && item.imagePath != null) {
                            ivThumb.visibility = View.VISIBLE
                            badgeLabel.visibility = View.VISIBLE
                            badgeLabel.text = item.text.ifBlank { "📸 Screenshot" }
                            tvText.visibility = View.GONE
                            loadClipboardThumbAsync(ivThumb, item.imagePath, thumbCardW, thumbCardH)
                        } else {
                            ivThumb.visibility = View.GONE
                            ivThumb.tag = null
                            badgeLabel.visibility = View.GONE
                            tvText.visibility = View.VISIBLE
                            tvText.text = item.text
                        }
                        pinBadge.visibility = if (item.isPinned) View.VISIBLE else View.GONE
                    } else {
                        val rowLayout = container.getChildAt(0) as LinearLayout
                        val pinTv = rowLayout.getChildAt(0) as TextView
                        val ivThumb = rowLayout.getChildAt(1) as ImageView
                        val snippetView = rowLayout.getChildAt(2) as TextView

                        pinTv.visibility = if (item.isPinned) View.VISIBLE else View.GONE
                        if (item.isImage && item.imagePath != null) {
                            ivThumb.visibility = View.VISIBLE
                            loadClipboardThumbAsync(ivThumb, item.imagePath, thumbListSize, thumbListSize)
                            snippetView.text = "${item.text} (Ketuk untuk kirim)"
                        } else {
                            ivThumb.visibility = View.GONE
                            ivThumb.tag = null
                            snippetView.text = item.text
                        }
                    }
                }
            }
            mainLayout.addView(recycler)
        }

        root.addView(mainLayout)
        return root
    }


    // Helper functions
    private fun createRow(
        keys: List<String>,
        isShifted: Boolean,
        keyBg: Int,
        textColor: Int,
        onKeyAction: (String) -> Unit
    ): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            isMotionEventSplittingEnabled = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1.0f
            ).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
        }
        for (k in keys) {
            val label = if (isShifted) k.uppercase() else k.lowercase()
            val btn = createKeyButton(label, 1.0f, keyBg, textColor, onKeyAction, baseChar = k)
            letterKeyViews.add(Pair(btn, k))
            row.addView(btn)
        }
        return row
    }

    private fun createKeyButton(
        label: String,
        weight: Float,
        keyBg: Int,
        textColor: Int,
        onKeyAction: (String) -> Unit,
        baseChar: String? = null
    ): TextView {
        val isOnePiece = (currentThemeMode == "onepiece")
        val charLower = (baseChar ?: label).lowercase()
        val isOnePieceSpecialIcon = isOnePiece && (charLower == "o" || charLower == "x")
        val activeSecondaryMap = if (numberRowActive) secondaryKeyMapWithNumRow else secondaryKeyMap
        val secChar = if (longPressSymbolsActive) activeSecondaryMap[charLower] else null
        val showHint = secChar != null

        return KeyTextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weight)
                .apply { setMargins(dp(2), 0, dp(2), 0) }
            background = resolveKeyBg(keyBg, isSpecial = false)
            setPadding(0, 0, 0, 0)
            tag = label

            if (showHint) {
                secondaryHint = secChar
                when (currentThemeMode) {
                    "avengers" -> setHintStyle(
                        color = Color.parseColor("#B3BFF5CE"),
                        padXDp = 6.0f,
                        padYDp = 12.0f,
                        shadowColor = Color.parseColor("#CC06140D")
                    )
                    "onepiece" -> setHintStyle(
                        color = Color.parseColor("#E6FFE082"),
                        padXDp = 6.0f,
                        padYDp = 13.0f,
                        shadowColor = Color.parseColor("#E6100502")
                    )
                    "woody" -> setHintStyle(
                        color = Color.parseColor("#CCFFF3E0"),
                        padXDp = 5.0f,
                        padYDp = 12.0f,
                        shadowColor = Color.parseColor("#991A0C06")
                    )
                    "photo" -> setHintStyle(
                        color = Color.parseColor("#CCF2F2F7"),
                        padXDp = 4.0f,
                        padYDp = 10.5f,
                        shadowColor = Color.parseColor("#CC000000")
                    )
                    else -> {
                        val hintAlpha = (Color.alpha(textColor) * 0.45f).toInt().coerceIn(90, 150)
                        setHintStyle(
                            color = Color.argb(hintAlpha, Color.red(textColor), Color.green(textColor), Color.blue(textColor)),
                            padXDp = 3.5f,
                            padYDp = 10.0f
                        )
                    }
                }
            }

            if (isOnePieceSpecialIcon) {
                val iconRes = if (charLower == "o") R.drawable.ic_onepiece_key_o else R.drawable.ic_onepiece_key_x
                val d = ContextCompat.getDrawable(context, iconRes)?.mutate()
                if (d != null) {
                    val iconSize = if (showHint) dp(20) else dp(24)
                    foreground = CenteredIconDrawable(d, iconSize, iconSize)
                    text = ""
                } else {
                    text = label
                    setTextColor(textColor)
                }
            } else {
                text = label
                setTextColor(textColor)
                if (isOnePiece) {
                    setTypeface(typeface, Typeface.BOLD)
                    setShadowLayer(dp(1.5f).toFloat(), 0f, dp(1).toFloat(), Color.parseColor("#CC0A0502"))
                } else if (currentThemeMode == "avengers") {
                    setTypeface(typeface, Typeface.BOLD)
                    setShadowLayer(dp(1.5f).toFloat(), 0f, dp(1).toFloat(), Color.parseColor("#CC06140D"))
                } else if (currentThemeMode == "photo") {
                    setShadowLayer(dp(1.5f).toFloat(), 0f, dp(1).toFloat(), Color.parseColor("#B3000000"))
                }
            }

            textSize = if (isLandscape) 19f else 22f
            includeFontPadding = false
            minHeight = 0
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = false
            isHapticFeedbackEnabled = true
            val isLetter = label.length == 1 && label[0].isLetter()
            if (isLetter) {
                setupLetterKeyTouch(
                    view = this,
                    secondaryChar = secChar,
                    onLongPressSecondary = if (secChar != null) {
                        { sym -> onKeyAction("ACTION_REPLACE_LAST:$sym") }
                    } else null
                ) {
                    val commitChar = (tag as? String) ?: text.toString()
                    onKeyAction(commitChar)
                }
            } else {
                setupSymbolKeyTouch(this) {
                    val commitChar = (tag as? String) ?: text.toString()
                    onKeyAction(commitChar)
                }
            }
        }
    }

    // Apple iOS 2D Spacebar Trackpad Cursor Mover (Left, Right, Up, Down & Text Selection)
    private fun setupSpacebarTrackpadTouch(
        view: TextView,
        defaultText: String,
        isDark: Boolean,
        themeMode: String = "auto",
        onSpaceAction: () -> Unit,
        onCursorMove: (Int, Int, Boolean) -> Unit
    ) {
        view.isHapticFeedbackEnabled = true
        val handler = Handler(Looper.getMainLooper())
        var isTrackpadActive = false
        var isSelectingText = false
        var spaceCommittedEarly = false
        var activePointerId = -1
        var startX = 0f
        var startY = 0f
        var lastStepX = 0f
        var lastStepY = 0f
        val stepDistanceX = dp(12).toFloat()
        val stepDistanceY = dp(14).toFloat()
        val isWoody = (themeMode == "woody")
        val isOnePiece = (themeMode == "onepiece")
        val isAvengers = (themeMode == "avengers")
        val isPhoto = (themeMode == "photo")
        val normalTextColor = when {
            isAvengers -> Color.parseColor("#C2F5D0")
            isOnePiece -> Color.parseColor("#FFF2D6")
            isWoody -> Color.parseColor("#FFF3E0")
            isDark || isPhoto -> Color.WHITE
            else -> Color.BLACK
        }

        fun restoreLetterKeyText() {
            for ((tv, baseChar) in letterKeyViews) {
                val charLower = baseChar.lowercase()
                if (isOnePiece && (charLower == "o" || charLower == "x")) {
                    tv.foreground?.alpha = 255
                } else {
                    tv.alpha = 1f
                    tv.setTextColor(normalTextColor)
                }
            }
        }

        fun endTrackpadSession() {
            isTrackpadActive = false
            isSpaceTrackpadActive = false
            isSelectingText = false
            view.foreground?.alpha = 255
            view.text = defaultText
            view.setTextColor(if (isAvengers) Color.parseColor("#9FDDB1") else if (isOnePiece) Color.parseColor("#FFE082") else if (isWoody) Color.parseColor("#C4A587") else if (isDark) Color.parseColor("#98989D") else Color.parseColor("#8E8E93"))
            view.setTypeface(view.typeface, android.graphics.Typeface.NORMAL)
            restoreLetterKeyText()
            onTrackpadStateChanged?.invoke(false)
        }

        val activateRunnable = Runnable {
            pendingSpaceFlush = null
            isTrackpadActive = true
            isSpaceTrackpadActive = true
            isSelectingText = false
            view.foreground?.alpha = 0
            view.text = "│   geser kursor   │"
            view.setTextColor(if (isOnePiece) Color.parseColor("#FFD54F") else if (isWoody) Color.parseColor("#FFA726") else ContextCompat.getColor(context, R.color.ios_blue))
            view.setTypeface(view.typeface, android.graphics.Typeface.BOLD)
            view.parent?.requestDisallowInterceptTouchEvent(true)

            // Hide ONLY the letter label text (A-Z), keeping key button shapes & layout completely intact
            for ((tv, baseChar) in letterKeyViews) {
                val charLower = baseChar.lowercase()
                if (isOnePiece && (charLower == "o" || charLower == "x")) {
                    tv.foreground?.alpha = 0
                } else {
                    tv.setTextColor(Color.TRANSPARENT)
                }
            }

            try {
                view.performHapticFeedback(
                    android.view.HapticFeedbackConstants.LONG_PRESS,
                    android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                )
            } catch (_: Throwable) {}

            onTrackpadStateChanged?.invoke(true)
        }

        cancelCurrentTrackpad = {
            handler.removeCallbacks(activateRunnable)
            endTrackpadSession()
        }

        onTrackpadSelectionToggle = {
            if (isTrackpadActive) {
                isSelectingText = !isSelectingText
                if (isSelectingText) {
                    view.text = "│   blok teks   │"
                    view.setTextColor(Color.parseColor("#34C759"))
                    try {
                        view.performHapticFeedback(
                            android.view.HapticFeedbackConstants.LONG_PRESS,
                            android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                        )
                    } catch (_: Throwable) {}
                } else {
                    view.text = "│   geser kursor   │"
                    view.setTextColor(if (isWoody) Color.parseColor("#FFA726") else ContextCompat.getColor(context, R.color.ios_blue))
                    try {
                        view.performHapticFeedback(
                            android.view.HapticFeedbackConstants.KEYBOARD_TAP,
                            android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                        )
                    } catch (_: Throwable) {}
                }
                onCursorMove(0, 0, isSelectingText)
            }
        }

        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    animateKeyPressDown(v)
                    activePointerId = event.getPointerId(0)
                    startX = event.x
                    startY = event.y
                    lastStepX = event.x
                    lastStepY = event.y
                    isTrackpadActive = false
                    isSelectingText = false
                    spaceCommittedEarly = false
                    try {
                        v.performHapticFeedback(
                            android.view.HapticFeedbackConstants.KEYBOARD_TAP,
                            android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                        )
                    } catch (_: Throwable) {}
                    pendingSpaceFlush = {
                        if (!isTrackpadActive && !spaceCommittedEarly) {
                            handler.removeCallbacks(activateRunnable)
                            spaceCommittedEarly = true
                            onSpaceAction()
                        }
                    }
                    handler.postDelayed(activateRunnable, 280L)
                    true
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    if (isTrackpadActive) {
                        onTrackpadSelectionToggle?.invoke()
                    } else {
                        handler.removeCallbacks(activateRunnable)
                    }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (isTrackpadActive) {
                        v.parent?.requestDisallowInterceptTouchEvent(true)

                        val pIdx = if (activePointerId != -1) event.findPointerIndex(activePointerId) else 0
                        val currentX = if (pIdx >= 0 && pIdx < event.pointerCount) event.getX(pIdx) else event.x
                        val currentY = if (pIdx >= 0 && pIdx < event.pointerCount) event.getY(pIdx) else event.y

                        // 1. Sumbu Horisontal (Kiri / Kanan)
                        val deltaX = currentX - lastStepX
                        if (deltaX > stepDistanceX) {
                            val steps = (deltaX / stepDistanceX).toInt()
                            onCursorMove(steps, 0, isSelectingText)
                            lastStepX += steps * stepDistanceX
                            try {
                                v.performHapticFeedback(
                                    android.view.HapticFeedbackConstants.KEYBOARD_TAP,
                                    android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                                )
                            } catch (_: Throwable) {}
                        } else if (deltaX < -stepDistanceX) {
                            val steps = (kotlin.math.abs(deltaX) / stepDistanceX).toInt()
                            onCursorMove(-steps, 0, isSelectingText)
                            lastStepX -= steps * stepDistanceX
                            try {
                                v.performHapticFeedback(
                                    android.view.HapticFeedbackConstants.KEYBOARD_TAP,
                                    android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                                )
                            } catch (_: Throwable) {}
                        }

                        // 2. Sumbu Vertikal (Atas / Bawah baris teks)
                        val deltaY = currentY - lastStepY
                        if (deltaY < -stepDistanceY) {
                            val steps = (kotlin.math.abs(deltaY) / stepDistanceY).toInt()
                            onCursorMove(0, -steps, isSelectingText)
                            lastStepY -= steps * stepDistanceY
                            try {
                                v.performHapticFeedback(
                                    android.view.HapticFeedbackConstants.KEYBOARD_TAP,
                                    android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                                )
                            } catch (_: Throwable) {}
                        } else if (deltaY > stepDistanceY) {
                            val steps = (deltaY / stepDistanceY).toInt()
                            onCursorMove(0, steps, isSelectingText)
                            lastStepY += steps * stepDistanceY
                            try {
                                v.performHapticFeedback(
                                    android.view.HapticFeedbackConstants.KEYBOARD_TAP,
                                    android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                                )
                            } catch (_: Throwable) {}
                        }
                    } else {
                        val moveDist = kotlin.math.hypot((event.x - startX).toDouble(), (event.y - startY).toDouble()).toFloat()
                        if (moveDist > dp(25)) {
                            handler.removeCallbacks(activateRunnable)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    val pIdx = event.actionIndex
                    if (event.getPointerId(pIdx) == activePointerId) {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        handler.removeCallbacks(activateRunnable)
                        pendingSpaceFlush = null
                        v.isPressed = false
                        animateKeyRelease(v)
                        activePointerId = -1
                        if (isTrackpadActive) {
                            endTrackpadSession()
                        } else if (!spaceCommittedEarly) {
                            onSpaceAction()
                        }
                        spaceCommittedEarly = false
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    handler.removeCallbacks(activateRunnable)
                    pendingSpaceFlush = null
                    v.isPressed = false
                    animateKeyRelease(v)
                    activePointerId = -1
                    if (isTrackpadActive) {
                        endTrackpadSession()
                    } else if (!spaceCommittedEarly) {
                        onSpaceAction()
                    }
                    spaceCommittedEarly = false
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    handler.removeCallbacks(activateRunnable)
                    pendingSpaceFlush = null
                    v.isPressed = false
                    animateKeyRelease(v)
                    activePointerId = -1
                    spaceCommittedEarly = false
                    endTrackpadSession()
                    true
                }
                else -> false
            }
        }
    }

    // iOS Key Pop-up Preview Touch Handler (0ms Latency, Hardware Accelerated with Haptic Feedback, Multi-Touch & Long-Press Symbol)
    // Direct view isolation: each key manages ONLY its own pressed state to completely eliminate ghost presses & stuck "mendem" keys.
    private fun setupLetterKeyTouch(
        view: TextView,
        secondaryChar: String? = null,
        onLongPressSecondary: ((String) -> Unit)? = null,
        onTrigger: () -> Unit
    ) {
        view.isHapticFeedbackEnabled = true
        var watchdogRunnable: Runnable? = null
        var longPressRunnable: Runnable? = null
        var downX = 0f
        var downY = 0f
        val moveCancelDist = dp(24).toFloat()

        view.setOnTouchListener { v, event ->
            if (isSpaceTrackpadActive) {
                if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                    onTrackpadSelectionToggle?.invoke()
                }
                return@setOnTouchListener true
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    flushPendingSpaceIfNeeded()
                    watchdogRunnable?.let { v.removeCallbacks(it) }
                    longPressRunnable?.let { v.removeCallbacks(it) }
                    longPressRunnable = null
                    v.isPressed = true
                    animateKeyPressDown(v)
                    downX = event.x
                    downY = event.y

                    try {
                        v.performHapticFeedback(
                            android.view.HapticFeedbackConstants.KEYBOARD_TAP,
                            android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                        )
                    } catch (_: Throwable) {}

                    val popupChar = (v.tag as? String) ?: view.text.toString()
                    popupController?.showPopupForKey(v, popupChar)
                    onTrigger()

                    // Optional Long-Press secondary digit/symbol (340ms hold on single finger):
                    // Keeps 0ms instant tap untouched, swaps last char with secondary symbol when deliberately held.
                    if (event.actionMasked == MotionEvent.ACTION_DOWN && secondaryChar != null && onLongPressSecondary != null) {
                        val lp = Runnable {
                            longPressRunnable = null
                            if (v.isPressed) {
                                try {
                                    v.performHapticFeedback(
                                        android.view.HapticFeedbackConstants.LONG_PRESS,
                                        android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                                    )
                                } catch (_: Throwable) {}
                                popupController?.showPopupForKey(v, secondaryChar)
                                onLongPressSecondary(secondaryChar)
                            }
                        }
                        longPressRunnable = lp
                        v.postDelayed(lp, 340L)
                    }

                    // Anti-mendem watchdog: longer timeout when long-press is armed, auto-releases if Android drops ACTION_UP
                    val watchdogDelay = if (secondaryChar != null && event.actionMasked == MotionEvent.ACTION_DOWN) 650L else 180L
                    val r = Runnable {
                        longPressRunnable?.let { v.removeCallbacks(it) }
                        longPressRunnable = null
                        v.isPressed = false
                        animateKeyRelease(v)
                        popupController?.hidePopup(v, delayed = false)
                    }
                    watchdogRunnable = r
                    v.postDelayed(r, watchdogDelay)

                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (longPressRunnable != null) {
                        val dx = event.x - downX
                        val dy = event.y - downY
                        if (dx * dx + dy * dy > moveCancelDist * moveCancelDist) {
                            longPressRunnable?.let { v.removeCallbacks(it) }
                            longPressRunnable = null
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                    watchdogRunnable?.let { v.removeCallbacks(it) }
                    watchdogRunnable = null
                    longPressRunnable?.let { v.removeCallbacks(it) }
                    longPressRunnable = null
                    v.isPressed = false
                    animateKeyRelease(v)
                    popupController?.hidePopup(v, delayed = true)
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    watchdogRunnable?.let { v.removeCallbacks(it) }
                    watchdogRunnable = null
                    longPressRunnable?.let { v.removeCallbacks(it) }
                    longPressRunnable = null
                    v.isPressed = false
                    animateKeyRelease(v)
                    popupController?.hidePopup(v, delayed = false)
                    true
                }
                else -> false
            }
        }
    }

    // Symbol / Number Key Touch Handler (Zero predictive redirection: always sends exact symbol typed!)
    private fun setupSymbolKeyTouch(view: TextView, onTrigger: () -> Unit) {
        view.isHapticFeedbackEnabled = true
        var watchdogRunnable: Runnable? = null
        view.setOnTouchListener { v, event ->
            if (isSpaceTrackpadActive) {
                if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                    onTrackpadSelectionToggle?.invoke()
                }
                return@setOnTouchListener true
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    flushPendingSpaceIfNeeded()
                    watchdogRunnable?.let { v.removeCallbacks(it) }
                    v.isPressed = true
                    animateKeyPressDown(v)
                    try {
                        v.performHapticFeedback(
                            android.view.HapticFeedbackConstants.KEYBOARD_TAP,
                            android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                        )
                    } catch (_: Throwable) {}
                    val popupChar = (v.tag as? String) ?: view.text.toString()
                    popupController?.showPopupForKey(v, popupChar)
                    onTrigger()
                    val r = Runnable {
                        v.isPressed = false
                        animateKeyRelease(v)
                        popupController?.hidePopup(v, delayed = false)
                    }
                    watchdogRunnable = r
                    v.postDelayed(r, 180L)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                    watchdogRunnable?.let { v.removeCallbacks(it) }
                    watchdogRunnable = null
                    v.isPressed = false
                    animateKeyRelease(v)
                    popupController?.hidePopup(v, delayed = true)
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    watchdogRunnable?.let { v.removeCallbacks(it) }
                    watchdogRunnable = null
                    v.isPressed = false
                    animateKeyRelease(v)
                    popupController?.hidePopup(v, delayed = false)
                    true
                }
                else -> false
            }
        }
    }

    // 0ms Latency Instant Touch Down Listener with Hardware Haptic Trigger & Multi-Touch + Safety Watchdog
    private fun setupInstantTouch(view: View, onTrigger: () -> Unit) {
        view.isHapticFeedbackEnabled = true
        var watchdogRunnable: Runnable? = null
        view.setOnTouchListener { v, event ->
            if (isSpaceTrackpadActive) {
                if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                    onTrackpadSelectionToggle?.invoke()
                }
                return@setOnTouchListener true
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    flushPendingSpaceIfNeeded()
                    watchdogRunnable?.let { v.removeCallbacks(it) }
                    v.isPressed = true
                    animateKeyPressDown(v)
                    try {
                        v.performHapticFeedback(
                            android.view.HapticFeedbackConstants.KEYBOARD_TAP,
                            android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                        )
                    } catch (_: Throwable) {}
                    onTrigger()
                    val r = Runnable {
                        v.isPressed = false
                        animateKeyRelease(v)
                    }
                    watchdogRunnable = r
                    v.postDelayed(r, 180L)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                    watchdogRunnable?.let { v.removeCallbacks(it) }
                    watchdogRunnable = null
                    v.isPressed = false
                    animateKeyRelease(v)
                    true
                }
                else -> false
            }
        }
    }

    // Anti-Accidental Touch Dictation Key Listener:
    // Requires deliberate single-pointer tap-and-release within view bounds.
    // Strictly ignores multi-touch ACTION_POINTER_DOWN during fast two-thumb typing.
    private fun setupDictationKeyTouch(view: View, onTrigger: () -> Unit) {
        view.isHapticFeedbackEnabled = true
        var isEligibleDown = false
        var downTime = 0L
        var watchdogRunnable: Runnable? = null

        view.setOnTouchListener { v, event ->
            if (isSpaceTrackpadActive) {
                if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                    onTrackpadSelectionToggle?.invoke()
                }
                return@setOnTouchListener true
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    watchdogRunnable?.let { v.removeCallbacks(it) }
                    isEligibleDown = true
                    downTime = System.currentTimeMillis()
                    v.isPressed = true
                    val r = Runnable {
                        v.isPressed = false
                        isEligibleDown = false
                    }
                    watchdogRunnable = r
                    v.postDelayed(r, 1200L)
                    true
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    // Multi-touch means user is typing letters with two thumbs -> cancel mic touch!
                    watchdogRunnable?.let { v.removeCallbacks(it) }
                    isEligibleDown = false
                    v.isPressed = false
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (isEligibleDown) {
                        val inBounds = event.x in 0f..v.width.toFloat() && event.y in 0f..v.height.toFloat()
                        if (!inBounds) {
                            watchdogRunnable?.let { v.removeCallbacks(it) }
                            isEligibleDown = false
                            v.isPressed = false
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    watchdogRunnable?.let { v.removeCallbacks(it) }
                    v.isPressed = false
                    if (isEligibleDown) {
                        val inBounds = event.x in 0f..v.width.toFloat() && event.y in 0f..v.height.toFloat()
                        val duration = System.currentTimeMillis() - downTime
                        if (inBounds && duration in 20L..1200L) {
                            try {
                                v.performHapticFeedback(
                                    android.view.HapticFeedbackConstants.KEYBOARD_TAP,
                                    android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                                )
                            } catch (_: Throwable) {}
                            onTrigger()
                        }
                    }
                    isEligibleDown = false
                    true
                }
                MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                    watchdogRunnable?.let { v.removeCallbacks(it) }
                    isEligibleDown = false
                    v.isPressed = false
                    true
                }
                else -> false
            }
        }
    }

    // High-Speed Auto Repeat Backspace ("Hapus Ngebut") + Swipe-Left Word Delete Gesture
    private fun setupRapidBackspaceTouch(
        view: View,
        onBackspace: () -> Unit,
        onSwipeDeleteStep: ((Int) -> Unit)? = null,
        onSwipeDeleteCommit: (() -> Unit)? = null,
        onSwipeDeleteCancel: (() -> Unit)? = null
    ) {
        view.isHapticFeedbackEnabled = true
        val handler = Handler(Looper.getMainLooper())
        var repeatRunnable: Runnable? = null
        var deleteCount = 0
        var activePointerId = -1
        var downRawX = 0f
        var isSwipeDeleting = false
        var lastSwipeSteps = 0
        val swipeStartThreshold = dp(22).toFloat()
        val swipeStepPx = dp(22).toFloat()

        fun cancelRepeat(v: View) {
            v.isPressed = false
            animateKeyRelease(v)
            repeatRunnable?.let { handler.removeCallbacks(it) }
            repeatRunnable = null
            activePointerId = -1
            isSwipeDeleting = false
            lastSwipeSteps = 0
        }

        view.setOnTouchListener { v, event ->
            if (isSpaceTrackpadActive) {
                if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                    onTrackpadSelectionToggle?.invoke()
                }
                return@setOnTouchListener true
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    flushPendingSpaceIfNeeded()
                    cancelRepeat(v)
                    v.isPressed = true
                    animateKeyPressDown(v)
                    activePointerId = event.getPointerId(0)
                    downRawX = event.rawX
                    isSwipeDeleting = false
                    lastSwipeSteps = 0
                    deleteCount = 0
                    try {
                        v.performHapticFeedback(
                            android.view.HapticFeedbackConstants.KEYBOARD_TAP,
                            android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                        )
                    } catch (_: Throwable) {}
                    // 1. Delete character immediately
                    onBackspace()

                    // 2. Start repeating delete job
                    val r = object : Runnable {
                        override fun run() {
                            if (isSwipeDeleting) return
                            deleteCount++
                            try {
                                v.performHapticFeedback(
                                    android.view.HapticFeedbackConstants.KEYBOARD_TAP,
                                    android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                                )
                            } catch (_: Throwable) {}
                            onBackspace()
                            // Accelerate: after 8 deletions switch from 60ms to 35ms (super ngebut!)
                            val nextDelay = if (deleteCount > 8) 35L else 60L
                            handler.postDelayed(this, nextDelay)
                        }
                    }
                    repeatRunnable = r
                    handler.postDelayed(r, 320L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (onSwipeDeleteStep != null && activePointerId != -1) {
                        val deltaLeft = downRawX - event.rawX
                        if (!isSwipeDeleting && deltaLeft >= swipeStartThreshold) {
                            repeatRunnable?.let { handler.removeCallbacks(it) }
                            repeatRunnable = null
                            isSwipeDeleting = true
                            lastSwipeSteps = 1
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                            try {
                                v.performHapticFeedback(
                                    android.view.HapticFeedbackConstants.LONG_PRESS,
                                    android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                                )
                            } catch (_: Throwable) {}
                            onSwipeDeleteStep(1)
                        } else if (isSwipeDeleting) {
                            val targetSteps = if (deltaLeft < swipeStartThreshold * 0.45f) {
                                0
                            } else {
                                (((deltaLeft - swipeStartThreshold).coerceAtLeast(0f)) / swipeStepPx).toInt() + 1
                            }
                            if (targetSteps != lastSwipeSteps) {
                                val diff = targetSteps - lastSwipeSteps
                                lastSwipeSteps = targetSteps
                                try {
                                    v.performHapticFeedback(
                                        android.view.HapticFeedbackConstants.KEYBOARD_TAP,
                                        android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                                    )
                                } catch (_: Throwable) {}
                                onSwipeDeleteStep(diff)
                            }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    // Secondary finger touch shouldn't restart or interfere with repeating backspace
                    true
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    val pIdx = event.actionIndex
                    if (event.getPointerId(pIdx) == activePointerId) {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        val wasSwipe = isSwipeDeleting
                        val steps = lastSwipeSteps
                        cancelRepeat(v)
                        if (wasSwipe) {
                            if (steps > 0) onSwipeDeleteCommit?.invoke() else onSwipeDeleteCancel?.invoke()
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    val wasSwipe = isSwipeDeleting
                    val steps = lastSwipeSteps
                    cancelRepeat(v)
                    if (wasSwipe) {
                        if (steps > 0) onSwipeDeleteCommit?.invoke() else onSwipeDeleteCancel?.invoke()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    val wasSwipe = isSwipeDeleting
                    cancelRepeat(v)
                    if (wasSwipe) {
                        onSwipeDeleteCancel?.invoke()
                    }
                    true
                }
                else -> false
            }
        }
    }

    data class AppShortcutItem(
        val packageName: String,
        val appName: String,
        val icon: android.graphics.drawable.Drawable?
    )

    fun createAppShortcutsView(
        isDark: Boolean,
        themeMode: String = "auto",
        shortcuts: List<AppShortcutItem>,
        oneHandedMode: String = "off",
        onLaunchApp: (String) -> Unit,
        onOpenAppPicker: () -> Unit,
        onOpenSettings: () -> Unit,
        onOpenTextEdit: () -> Unit = {},
        onOpenSnippets: () -> Unit = {},
        onOpenAiAssistant: () -> Unit = {},
        onOpenKaomoji: () -> Unit = {},
        onToggleOneHanded: () -> Unit = {},
        onCloseAction: () -> Unit
    ): View {
        val root = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val isWoody = (themeMode == "woody")
        val isOnePiece = (themeMode == "onepiece")
        val textColor = when {
            isOnePiece -> Color.parseColor("#FFE082")
            isWoody -> Color.parseColor("#FFF3E0")
            isDark -> Color.WHITE
            else -> Color.parseColor("#000000")
        }
        val subtextColor = when {
            isOnePiece -> Color.parseColor("#C4A587")
            isWoody -> Color.parseColor("#C4A587")
            isDark -> Color.parseColor("#98989D")
            else -> Color.parseColor("#8E8E93")
        }
        val surfaceColor = when {
            isOnePiece -> Color.parseColor("#802A0E06")
            isWoody -> Color.parseColor("#331A0E08")
            isDark -> Color.parseColor("#2C2C2E")
            else -> Color.parseColor("#FFFFFF")
        }
        val circularBtnBg = when {
            isOnePiece -> Color.parseColor("#CC2A0E06")
            isWoody -> Color.parseColor("#4D1A0E08")
            isDark -> Color.parseColor("#2C2C2E")
            else -> Color.parseColor("#E5E5EA")
        }

        val mainLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }

        // Header Row: Authentic iOS Cupertino Navigation Bar
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(36)
            ).apply { setMargins(0, 0, 0, dp(4)) }
        }

        val titleContainer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f)
        }

        val title = TextView(context).apply {
            text = "Pintasan"
            setTextColor(textColor)
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
        }
        titleContainer.addView(title)

        val countBadge = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(18)).apply {
                setMargins(dp(6), 0, 0, 0)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(9).toFloat()
                setColor(circularBtnBg)
            }
            setPadding(dp(6), 0, dp(6), 0)
            gravity = Gravity.CENTER
            text = "${shortcuts.size}"
            setTextColor(subtextColor)
            textSize = 10.5f
            setTypeface(typeface, Typeface.BOLD)
        }
        titleContainer.addView(countBadge)
        headerRow.addView(titleContainer)

        // Apple Settings Circular Button (⚙️)
        val btnSettings = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply {
                setMargins(0, 0, dp(8), 0)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(circularBtnBg)
            }
            isClickable = true
            isFocusable = false
            setOnClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                onOpenSettings()
            }
        }
        val ivSettings = android.widget.ImageView(context).apply {
            layoutParams = FrameLayout.LayoutParams(dp(15), dp(15), Gravity.CENTER)
            setImageResource(R.drawable.ic_settings)
            setColorFilter(textColor)
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        }
        btnSettings.addView(ivSettings)
        headerRow.addView(btnSettings)

        // Apple Close Circular Button (✕)
        val btnClose = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(circularBtnBg)
            }
            isClickable = true
            isFocusable = false
            setOnClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                onCloseAction()
            }
        }
        val tvClose = TextView(context).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            gravity = Gravity.CENTER
            text = "✕"
            setTextColor(textColor)
            textSize = 11.5f
            setTypeface(typeface, Typeface.BOLD)
        }
        btnClose.addView(tvClose)
        headerRow.addView(btnClose)
        mainLayout.addView(headerRow)

        // Pro Tools Quick Action Strip (AI Assistant, Kaomoji, Text Edit Pro, Quick Snippets, One-Handed Mode)
        val toolsScroll = android.widget.HorizontalScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(34)
            ).apply { setMargins(0, 0, 0, dp(6)) }
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val toolsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val oneHandLabel = when (oneHandedMode) {
            "right" -> "🤚 Kanan"
            "left" -> "🤚 Kiri"
            else -> "🤚 1 Tangan"
        }
        val proTools = listOf(
            Triple("✨ AI Tulis", false, onOpenAiAssistant),
            Triple("(◕‿◕) Kaomoji", false, onOpenKaomoji),
            Triple("✂️ Edit Teks", false, onOpenTextEdit),
            Triple("💬 Balasan", false, onOpenSnippets),
            Triple(oneHandLabel, oneHandedMode != "off", onToggleOneHanded)
        )
        for ((idx, tool) in proTools.withIndex()) {
            val (label, isActive, action) = tool
            val chip = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.MATCH_PARENT
                ).apply {
                    setMargins(if (idx == 0) 0 else dp(4), 0, if (idx == proTools.lastIndex) 0 else dp(4), 0)
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(9).toFloat()
                    setColor(if (isActive) Color.parseColor("#007AFF") else surfaceColor)
                }
                setPadding(dp(11), 0, dp(11), 0)
                text = label
                setTextColor(if (isActive) Color.WHITE else textColor)
                textSize = 11.5f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                maxLines = 1
                isClickable = true
                isFocusable = false
                setOnClickListener {
                    it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                    action()
                }
            }
            toolsRow.addView(chip)
        }
        toolsScroll.addView(toolsRow)
        mainLayout.addView(toolsScroll)

        // Grid of Apps in a Smooth ScrollView
        val scrollView = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1.0f
            )
            isFillViewport = true
            isVerticalScrollBarEnabled = true
        }

        val gridLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val isLandscape = (context.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE)
        val itemsPerRow = if (isLandscape) 6 else 4

        // All items = current shortcuts + the authentic iOS "+ Tambah" Card at the end
        data class GridItem(val app: AppShortcutItem?, val isAddButton: Boolean)
        val allItems = mutableListOf<GridItem>()
        for (sc in shortcuts) {
            allItems.add(GridItem(sc, false))
        }
        allItems.add(GridItem(null, true)) // Add Tile!

        val rows = allItems.chunked(itemsPerRow)
        for (chunk in rows) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, dp(2), 0, dp(4)) }
            }

            for (item in chunk) {
                if (item.isAddButton) {
                    // Authentic Apple iOS Add Tile (Square card with rounded corners, translucent blue tint & '+' symbol)
                    val addTile = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f).apply {
                            setMargins(dp(3), 0, dp(3), 0)
                        }
                        isClickable = true
                        isFocusable = false
                        setOnClickListener {
                            it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                            onOpenAppPicker()
                        }
                    }

                    val addIconBox = FrameLayout(context).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = dp(11).toFloat()
                            setColor(Color.parseColor(if (isDark) "#26007AFF" else "#14007AFF"))
                            setStroke(dp(1.2f), Color.parseColor(if (isDark) "#55007AFF" else "#33007AFF"))
                        }
                    }

                    val plusTv = TextView(context).apply {
                        layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                        gravity = Gravity.CENTER
                        text = "+"
                        setTextColor(Color.parseColor("#007AFF"))
                        textSize = 22f
                        setTypeface(typeface, Typeface.NORMAL)
                    }
                    addIconBox.addView(plusTv)
                    addTile.addView(addIconBox)

                    val addLabel = TextView(context).apply {
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                            setMargins(0, dp(3), 0, 0)
                        }
                        text = "Tambah"
                        setTextColor(Color.parseColor("#007AFF"))
                        textSize = 10.5f
                        setTypeface(typeface, Typeface.BOLD)
                        maxLines = 1
                    }
                    addTile.addView(addLabel)
                    row.addView(addTile)
                } else {
                    val app = item.app ?: continue
                    val itemCell = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f).apply {
                            setMargins(dp(3), 0, dp(3), 0)
                        }
                        isClickable = true
                        isFocusable = false
                        setOnClickListener {
                            it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                            onLaunchApp(app.packageName)
                        }
                    }

                    val iconWrapper = FrameLayout(context).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = dp(11).toFloat()
                            setColor(surfaceColor)
                        }
                        clipToOutline = true
                        elevation = dp(1).toFloat()
                    }

                    val iconView = android.widget.ImageView(context).apply {
                        layoutParams = FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER)
                        if (app.icon != null) {
                            setImageDrawable(app.icon)
                        } else {
                            setImageResource(R.drawable.ic_launcher)
                        }
                        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                    }
                    iconWrapper.addView(iconView)
                    itemCell.addView(iconWrapper)

                    val labelView = TextView(context).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { setMargins(0, dp(3), 0, 0) }
                        text = app.appName
                        setTextColor(textColor)
                        textSize = 10.5f
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    }
                    itemCell.addView(labelView)
                    row.addView(itemCell)
                }
            }

            // Fill empty slots in last row to maintain alignment
            val remaining = itemsPerRow - chunk.size
            for (i in 0 until remaining) {
                val dummy = View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(0, 1, 1.0f).apply {
                        setMargins(dp(3), 0, dp(3), 0)
                    }
                }
                row.addView(dummy)
            }

            gridLayout.addView(row)
        }

        scrollView.addView(gridLayout)
        mainLayout.addView(scrollView)
        root.addView(mainLayout)

        return root
    }

    fun createAppPickerView(
        isDark: Boolean,
        themeMode: String = "auto",
        installedApps: List<AppShortcutItem>,
        selectedPackages: Set<String>,
        onToggleShortcut: (String) -> Unit,
        onCloseAction: () -> Unit
    ): View {
        val root = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val isWoody = (themeMode == "woody")
        val isOnePiece = (themeMode == "onepiece")
        val textColor = when {
            isOnePiece -> Color.parseColor("#FFE082")
            isWoody -> Color.parseColor("#FFF3E0")
            isDark -> Color.WHITE
            else -> Color.parseColor("#000000")
        }
        val subtextColor = when {
            isOnePiece -> Color.parseColor("#C4A587")
            isWoody -> Color.parseColor("#C4A587")
            isDark -> Color.parseColor("#98989D")
            else -> Color.parseColor("#8E8E93")
        }
        val rowBg = when {
            isOnePiece -> Color.parseColor("#802A0E06")
            isWoody -> Color.parseColor("#331A0E08")
            isDark -> Color.parseColor("#242426")
            else -> Color.parseColor("#FFFFFF")
        }
        val searchBg = when {
            isOnePiece -> Color.parseColor("#CC2A0E06")
            isWoody -> Color.parseColor("#4D1A0E08")
            isDark -> Color.parseColor("#2C2C2E")
            else -> Color.parseColor("#E5E5EA")
        }

        val selectedSet = selectedPackages.toMutableSet()

        val mainLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }

        // Header Row: Title + Subtitle + Apple Blue "Selesai" Pill Button
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(36)
            ).apply { setMargins(dp(2), 0, dp(2), dp(4)) }
        }

        val titleContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f)
        }

        val title = TextView(context).apply {
            text = "Pilih Pintasan"
            setTextColor(textColor)
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
        }
        titleContainer.addView(title)

        val subTitle = TextView(context).apply {
            text = "${selectedSet.size} aplikasi dipilih"
            setTextColor(subtextColor)
            textSize = 11f
        }
        titleContainer.addView(subTitle)
        headerRow.addView(titleContainer)

        // Apple Blue "Selesai" Pill Button
        val btnDone = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(28))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor("#007AFF"))
            }
            setPadding(dp(14), 0, dp(14), 0)
            text = "Selesai"
            setTextColor(Color.WHITE)
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = false
            setOnClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                onCloseAction()
            }
        }
        headerRow.addView(btnDone)
        mainLayout.addView(headerRow)

        // Scrollable List of Installed Apps
        val scrollView = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1.0f
            )
            isFillViewport = true
            isVerticalScrollBarEnabled = true
        }

        val listContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        for (app in installedApps) {
            val isSelected = selectedSet.contains(app.packageName)
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                tag = app.appName
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(44)
                ).apply { setMargins(0, dp(1.5f), 0, dp(1.5f)) }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(9).toFloat()
                    setColor(rowBg)
                }
                setPadding(dp(10), dp(4), dp(10), dp(4))
                isClickable = true
                isFocusable = false
            }

            // iOS Squircle Icon Wrapper
            val iconWrapper = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(7.5f).toFloat()
                    setColor(Color.parseColor(if (isDark) "#2C2C2E" else "#F2F2F7"))
                }
                clipToOutline = true
            }

            val iconView = android.widget.ImageView(context).apply {
                layoutParams = FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)
                if (app.icon != null) {
                    setImageDrawable(app.icon)
                } else {
                    setImageResource(R.drawable.ic_launcher)
                }
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            }
            iconWrapper.addView(iconView)
            row.addView(iconWrapper)

            // App Name
            val nameView = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f).apply {
                    setMargins(dp(10), 0, dp(8), 0)
                }
                text = app.appName
                setTextColor(textColor)
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            row.addView(nameView)

            // Apple Circular Checkmark Indicator
            val checkCircle = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    if (isSelected) {
                        setColor(Color.parseColor("#007AFF"))
                        setStroke(0, Color.TRANSPARENT)
                    } else {
                        setColor(Color.TRANSPARENT)
                        setStroke(dp(1.5f), Color.parseColor(if (isDark) "#48484A" else "#C7C7CC"))
                    }
                }
            }

            val checkText = TextView(context).apply {
                layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                gravity = Gravity.CENTER
                text = if (isSelected) "✓" else ""
                setTextColor(Color.WHITE)
                textSize = 12f
                setTypeface(typeface, Typeface.BOLD)
            }
            checkCircle.addView(checkText)
            row.addView(checkCircle)

            // In-place Toggle: No full re-render, zero scroll displacement!
            row.setOnClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                val pkg = app.packageName
                val isNowSelected = if (selectedSet.contains(pkg)) {
                    selectedSet.remove(pkg)
                    false
                } else {
                    selectedSet.add(pkg)
                    true
                }

                subTitle.text = "${selectedSet.size} aplikasi dipilih"

                val bg = checkCircle.background as? GradientDrawable
                if (isNowSelected) {
                    bg?.setColor(Color.parseColor("#007AFF"))
                    bg?.setStroke(0, Color.TRANSPARENT)
                    checkText.text = "✓"
                } else {
                    bg?.setColor(Color.TRANSPARENT)
                    bg?.setStroke(dp(1.5f), Color.parseColor(if (isDark) "#48484A" else "#C7C7CC"))
                    checkText.text = ""
                }

                onToggleShortcut(pkg)
            }

            listContainer.addView(row)
        }

        scrollView.addView(listContainer)
        mainLayout.addView(scrollView)
        root.addView(mainLayout)

        return root
    }

    // --- 5. PRO TEXT EDITING PANEL (D-Pad 4 Arah, Pilih/Seleksi, Pilih Semua, Salin, Potong, Tempel, Undo/Redo) ---
    fun createTextEditView(
        isDark: Boolean,
        themeMode: String = "auto",
        onMoveCursor: (dx: Int, dy: Int, isSelecting: Boolean) -> Unit,
        onLineBoundary: (toEnd: Boolean, isSelecting: Boolean) -> Unit,
        onSelectAll: () -> Unit,
        onCopy: () -> Unit,
        onCut: () -> Unit,
        onPaste: () -> Unit,
        onUndo: () -> Unit,
        onRedo: () -> Unit,
        onBackspace: () -> Unit,
        onOpenSnippets: () -> Unit,
        onCloseAction: () -> Unit
    ): View {
        val isWoody = (themeMode == "woody")
        val isOnePiece = (themeMode == "onepiece")
        val keyBg = when {
            isOnePiece -> R.drawable.key_bg_onepiece
            isWoody -> R.drawable.key_bg_woody
            isDark -> R.drawable.key_bg_ios_dark
            else -> R.drawable.key_bg_ios_light
        }
        val specialKeyBg = when {
            isOnePiece -> R.drawable.key_bg_onepiece_special
            isWoody -> R.drawable.key_bg_woody_special
            isDark -> R.drawable.key_bg_special_dark
            else -> R.drawable.key_bg_special_light
        }
        val actionKeyBg = when {
            isOnePiece -> R.drawable.key_bg_onepiece_action
            isWoody -> R.drawable.key_bg_woody_action
            else -> R.drawable.key_bg_blue
        }
        val textColor = when {
            isOnePiece -> Color.parseColor("#FFF2D6")
            isWoody -> Color.parseColor("#FFF3E0")
            isDark -> Color.WHITE
            else -> Color.BLACK
        }
        val specialTextColor = when {
            isOnePiece -> Color.parseColor("#FFE082")
            isWoody -> Color.parseColor("#FFF3E0")
            isDark -> Color.WHITE
            else -> Color.BLACK
        }

        var isSelectMode = false

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isMotionEventSplittingEnabled = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setPadding(dp(4), dp(2), dp(4), dp(2))
        }

        fun makeActionKey(
            label: String,
            bgRes: Int = keyBg,
            txtColor: Int = textColor,
            sizeSp: Float = 13f,
            weight: Float = 1.0f,
            onTap: () -> Unit
        ): TextView {
            return TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weight)
                    .apply { setMargins(dp(2.5f), dp(2), dp(2.5f), dp(2)) }
                background = ContextCompat.getDrawable(context, bgRes)
                text = label
                setTextColor(txtColor)
                textSize = sizeSp
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                includeFontPadding = false
                isClickable = true
                isFocusable = false
                setupInstantTouch(this, onTap)
            }
        }

        fun makeRepeatableArrowKey(label: String, dx: Int, dy: Int, weight: Float = 1.0f): TextView {
            val tv = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weight)
                    .apply { setMargins(dp(2.5f), dp(2), dp(2.5f), dp(2)) }
                background = resolveKeyBg(keyBg, isSpecial = false)
                text = label
                setTextColor(textColor)
                textSize = 18f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                includeFontPadding = false
                isClickable = true
                isFocusable = false
            }
            val handler = Handler(Looper.getMainLooper())
            var rep: Runnable? = null
            tv.setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        rep?.let { handler.removeCallbacks(it) }
                        v.isPressed = true
                        animateKeyPressDown(v)
                        try {
                            v.performHapticFeedback(
                                android.view.HapticFeedbackConstants.KEYBOARD_TAP,
                                android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                            )
                        } catch (_: Throwable) {}
                        onMoveCursor(dx, dy, isSelectMode)
                        val r = object : Runnable {
                            override fun run() {
                                try {
                                    v.performHapticFeedback(
                                        android.view.HapticFeedbackConstants.KEYBOARD_TAP,
                                        android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                                    )
                                } catch (_: Throwable) {}
                                onMoveCursor(dx, dy, isSelectMode)
                                handler.postDelayed(this, 65L)
                            }
                        }
                        rep = r
                        handler.postDelayed(r, 280L)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                        rep?.let { handler.removeCallbacks(it) }
                        rep = null
                        v.isPressed = false
                        animateKeyRelease(v)
                        true
                    }
                    else -> false
                }
            }
            return tv
        }

        // Row 1: Pilih Semua | ⇤ | ▲ | ⇥ | Salin
        val r1 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f)
        }
        r1.addView(makeActionKey("Pilih Semua", specialKeyBg, specialTextColor, 11.5f, 1.25f) { onSelectAll() })
        r1.addView(makeActionKey("⇤", specialKeyBg, specialTextColor, 16f, 1.0f) { onLineBoundary(false, isSelectMode) })
        r1.addView(makeRepeatableArrowKey("▲", 0, -1, 1.0f))
        r1.addView(makeActionKey("⇥", specialKeyBg, specialTextColor, 16f, 1.0f) { onLineBoundary(true, isSelectMode) })
        r1.addView(makeActionKey("Salin", specialKeyBg, specialTextColor, 12.5f, 1.25f) { onCopy() })
        root.addView(r1)

        // Row 2: Pilih (Toggle) | ◀ | ▼ | ▶ | Potong
        val r2 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f)
        }
        lateinit var btnSelectToggle: TextView
        btnSelectToggle = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.25f)
                .apply { setMargins(dp(2.5f), dp(2), dp(2.5f), dp(2)) }
            background = resolveKeyBg(specialKeyBg, isSpecial = true)
            text = "Pilih"
            setTextColor(specialTextColor)
            textSize = 12.5f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = false
            setupInstantTouch(this) {
                isSelectMode = !isSelectMode
                btnSelectToggle.background = ContextCompat.getDrawable(context, if (isSelectMode) actionKeyBg else specialKeyBg)
                btnSelectToggle.setTextColor(if (isSelectMode) Color.WHITE else specialTextColor)
                btnSelectToggle.text = if (isSelectMode) "Blok ✓" else "Pilih"
            }
        }
        r2.addView(btnSelectToggle)
        r2.addView(makeRepeatableArrowKey("◀", -1, 0, 1.0f))
        r2.addView(makeRepeatableArrowKey("▼", 0, 1, 1.0f))
        r2.addView(makeRepeatableArrowKey("▶", 1, 0, 1.0f))
        r2.addView(makeActionKey("Potong", specialKeyBg, specialTextColor, 12.5f, 1.25f) { onCut() })
        root.addView(r2)

        // Row 3: ↩ Undo | ↪ Redo | Tempel | Backspace
        val r3 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f)
        }
        r3.addView(makeActionKey("↩ Undo", keyBg, textColor, 12.5f, 1.2f) { onUndo() })
        r3.addView(makeActionKey("↪ Redo", keyBg, textColor, 12.5f, 1.2f) { onRedo() })
        r3.addView(makeActionKey("Tempel", actionKeyBg, Color.WHITE, 13f, 1.45f) { onPaste() })
        val btnBack = ImageButton(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.15f)
                .apply { setMargins(dp(2.5f), dp(2), dp(2.5f), dp(2)) }
            background = resolveKeyBg(specialKeyBg, isSpecial = true)
            setImageResource(R.drawable.ic_backspace)
            setColorFilter(specialTextColor)
            isClickable = true
            isFocusable = false
            setupRapidBackspaceTouch(this, onBackspace = onBackspace)
        }
        r3.addView(btnBack)
        root.addView(r3)

        // Row 4: ABC | 💬 Balasan Cepat | Selesai
        val r4 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.90f)
        }
        r4.addView(makeActionKey("ABC", specialKeyBg, specialTextColor, 14f, 1.4f) { onCloseAction() })
        r4.addView(makeActionKey("💬 Balasan Cepat", keyBg, textColor, 12.5f, 2.2f) { onOpenSnippets() })
        r4.addView(makeActionKey("Selesai", actionKeyBg, Color.WHITE, 13.5f, 1.4f) { onCloseAction() })
        root.addView(r4)

        return root
    }

    // --- 6. QUICK SNIPPETS / TEMPLATE BALASAN CEPAT PANEL ---
    fun createSnippetsView(
        isDark: Boolean,
        themeMode: String = "auto",
        snippets: List<com.maoneart.ioskeyboard.shortcut.QuickSnippet>,
        latestClipPreview: String?,
        onInsertSnippet: (String) -> Unit,
        onSaveClipboardAsSnippet: () -> Unit,
        onDeleteSnippet: (String) -> Unit,
        onOpenManageSettings: () -> Unit,
        onOpenTextEdit: () -> Unit,
        onCloseAction: () -> Unit
    ): View {
        val root = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val isWoody = (themeMode == "woody")
        val isOnePiece = (themeMode == "onepiece")
        val textColor = when {
            isOnePiece -> Color.parseColor("#FFE082")
            isWoody -> Color.parseColor("#FFF3E0")
            isDark -> Color.WHITE
            else -> Color.parseColor("#000000")
        }
        val subtextColor = when {
            isOnePiece -> Color.parseColor("#C4A587")
            isWoody -> Color.parseColor("#C4A587")
            isDark -> Color.parseColor("#AEAEB2")
            else -> Color.parseColor("#636366")
        }
        val cardBg = when {
            isOnePiece -> Color.parseColor("#992A0E06")
            isWoody -> Color.parseColor("#4D1A0E08")
            isDark -> Color.parseColor("#2C2C2E")
            else -> Color.parseColor("#FFFFFF")
        }
        val pillBg = when {
            isOnePiece -> Color.parseColor("#CC2A0E06")
            isWoody -> Color.parseColor("#4D1A0E08")
            isDark -> Color.parseColor("#3A3A3C")
            else -> Color.parseColor("#E5E5EA")
        }

        var modalOverlay: FrameLayout? = null
        fun hideModal() {
            modalOverlay?.let { root.removeView(it) }
            modalOverlay = null
        }

        fun showDeleteSnippetModal(snippet: com.maoneart.ioskeyboard.shortcut.QuickSnippet) {
            hideModal()
            val overlay = FrameLayout(context).apply {
                layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                setBackgroundColor(Color.parseColor("#99000000"))
                isClickable = true
                isFocusable = true
                setOnClickListener { hideModal() }
            }
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                ).apply { setMargins(dp(24), 0, dp(24), 0) }
                background = ContextCompat.getDrawable(context, if (isDark) R.drawable.key_bg_special_dark else R.drawable.card_bg_ios)
                setPadding(dp(16), dp(14), dp(16), dp(14))
                isClickable = true
            }
            card.addView(TextView(context).apply {
                text = "Hapus Template?"
                textSize = 15f
                setTextColor(if (isDark) Color.WHITE else Color.BLACK)
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
            })
            card.addView(TextView(context).apply {
                text = "\"${snippet.title}\" akan dihapus permanen."
                textSize = 12f
                setTextColor(if (isDark) Color.parseColor("#AEAEB2") else Color.parseColor("#636366"))
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, dp(12))
            })
            // Symmetrical 2-column action grid (MaoneArt Glassmorphism Modal standard)
            val btnRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40))
            }
            btnRow.addView(TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f).apply { setMargins(0, 0, dp(6), 0) }
                background = ContextCompat.getDrawable(context, if (isDark) R.drawable.key_bg_ios_dark else R.drawable.key_bg_special_light)
                text = "Batal"
                setTextColor(if (isDark) Color.WHITE else Color.BLACK)
                textSize = 13.5f
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = false
                setupInstantTouch(this) { hideModal() }
            })
            btnRow.addView(TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f).apply { setMargins(dp(6), 0, 0, 0) }
                background = ContextCompat.getDrawable(context, if (isDark) R.drawable.key_bg_ios_dark else R.drawable.key_bg_special_light)
                text = "🗑️ Hapus"
                setTextColor(Color.parseColor("#FF3B30"))
                textSize = 13.5f
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = false
                setupInstantTouch(this) {
                    hideModal()
                    onDeleteSnippet(snippet.id)
                }
            })
            card.addView(btnRow)
            overlay.addView(card)
            modalOverlay = overlay
            root.addView(overlay)
        }

        val mainLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }

        // Header Row
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(32)).apply {
                setMargins(0, 0, 0, dp(4))
            }
        }
        header.addView(TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            text = "💬 Balasan Cepat"
            setTextColor(textColor)
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
        })
        if (!latestClipPreview.isNullOrBlank()) {
            header.addView(TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(26)).apply {
                    setMargins(0, 0, dp(6), 0)
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(13).toFloat()
                    setColor(Color.parseColor("#007AFF"))
                }
                setPadding(dp(10), 0, dp(10), 0)
                gravity = Gravity.CENTER
                text = "+ Clipboard"
                setTextColor(Color.WHITE)
                textSize = 11f
                setTypeface(typeface, Typeface.BOLD)
                isClickable = true
                isFocusable = false
                setOnClickListener {
                    it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                    onSaveClipboardAsSnippet()
                }
            })
        }
        header.addView(TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(26)).apply {
                setMargins(0, 0, dp(6), 0)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(13).toFloat()
                setColor(pillBg)
            }
            setPadding(dp(9), 0, dp(9), 0)
            gravity = Gravity.CENTER
            text = "✂️ Edit"
            setTextColor(textColor)
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            isClickable = true
            isFocusable = false
            setOnClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                onOpenTextEdit()
            }
        })
        header.addView(TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26)).apply { setMargins(0, 0, dp(5), 0) }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(pillBg)
            }
            gravity = Gravity.CENTER
            text = "⚙"
            setTextColor(textColor)
            textSize = 13f
            isClickable = true
            isFocusable = false
            setOnClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                onOpenManageSettings()
            }
        })
        header.addView(TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(pillBg)
            }
            gravity = Gravity.CENTER
            text = "✕"
            setTextColor(textColor)
            textSize = 11.5f
            setTypeface(typeface, Typeface.BOLD)
            isClickable = true
            isFocusable = false
            setOnClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                onCloseAction()
            }
        })
        mainLayout.addView(header)

        // Scrollable 2-Column Cards Grid
        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            isFillViewport = true
        }
        val grid = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }

        if (snippets.isEmpty()) {
            grid.addView(TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(100))
                gravity = Gravity.CENTER
                text = "Belum ada template.\nKetuk ⚙ untuk tambah atau salin teks lalu ketuk + Clipboard."
                setTextColor(subtextColor)
                textSize = 12.5f
            })
        } else {
            val cols = if (isLandscape) 3 else 2
            for (rowItems in snippets.chunked(cols)) {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                        .apply { setMargins(0, dp(2), 0, dp(4)) }
                }
                for (snip in rowItems) {
                    val card = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f)
                            .apply { setMargins(dp(3), 0, dp(3), 0) }
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = dp(10).toFloat()
                            setColor(cardBg)
                        }
                        setPadding(dp(10), dp(8), dp(10), dp(8))
                        isClickable = true
                        isFocusable = false
                        setOnClickListener {
                            it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                            onInsertSnippet(snip.content)
                        }
                        setOnLongClickListener {
                            it.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                            showDeleteSnippetModal(snip)
                            true
                        }
                    }
                    card.addView(TextView(context).apply {
                        text = snip.title
                        setTextColor(textColor)
                        textSize = 12.5f
                        setTypeface(typeface, Typeface.BOLD)
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    })
                    card.addView(TextView(context).apply {
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                            .apply { setMargins(0, dp(2), 0, 0) }
                        text = snip.content
                        setTextColor(subtextColor)
                        textSize = 11f
                        maxLines = 2
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    })
                    row.addView(card)
                }
                repeat(cols - rowItems.size) {
                    row.addView(View(context).apply {
                        layoutParams = LinearLayout.LayoutParams(0, 1, 1.0f).apply { setMargins(dp(3), 0, dp(3), 0) }
                    })
                }
                grid.addView(row)
            }
        }

        scroll.addView(grid)
        mainLayout.addView(scroll)
        root.addView(mainLayout)
        return root
    }

    // --- 7. AI WRITING ASSISTANT PANEL (Multi-Provider API Key: Gemini, Claude, OpenAI/Codex, Antigravity) ---
    class AiPanelController(
        val tvStatus: TextView,
        val tvPreview: TextView,
        val btnReplace: TextView,
        val btnInsert: TextView
    ) {
        var latestResult: String = ""
        fun updateState(status: String, preview: String, hasOutput: Boolean) {
            tvStatus.text = status
            tvPreview.text = preview
            if (hasOutput) latestResult = preview
            btnReplace.alpha = if (hasOutput) 1f else 0.45f
            btnInsert.alpha = if (hasOutput) 1f else 0.45f
            btnReplace.isEnabled = hasOutput
            btnInsert.isEnabled = hasOutput
        }
    }

    fun createAiAssistantView(
        isDark: Boolean,
        themeMode: String = "auto",
        providerLabel: String = "OpenAI",
        initialContextPreview: String,
        contextSourceLabel: String = "",
        customPromptText: String = "",
        onRefreshContext: () -> Unit = {},
        onEditCustomPrompt: () -> Unit = {},
        onRunCustomPrompt: (AiPanelController) -> Unit = {},
        onRunAction: (com.maoneart.ioskeyboard.ai.AiAssistantManager.Action, AiPanelController) -> Unit,
        onReplaceText: (String) -> Unit,
        onInsertText: (String) -> Unit,
        onOpenAiSettings: () -> Unit,
        onCloseAction: () -> Unit,
        onControllerReady: (AiPanelController) -> Unit = {}
    ): View {
        val isWoody = (themeMode == "woody")
        val isOnePiece = (themeMode == "onepiece")
        val isAvengers = (themeMode == "avengers")
        val isPhoto = (themeMode == "photo")
        val accentColor = if (isAvengers) Color.parseColor("#2ECC71") else Color.parseColor("#007AFF")
        val textColor = when {
            isAvengers -> Color.parseColor("#C2F5D0")
            isOnePiece -> Color.parseColor("#FFE082")
            isWoody -> Color.parseColor("#FFF3E0")
            isDark || isPhoto -> Color.WHITE
            else -> Color.parseColor("#1C1C1E")
        }
        val subColor = when {
            isAvengers -> Color.parseColor("#8CCCA0")
            isOnePiece || isWoody -> Color.parseColor("#D7B48A")
            isDark || isPhoto -> Color.parseColor("#AEAEB2")
            else -> Color.parseColor("#8E8E93")
        }
        val cardBg = when {
            isAvengers -> Color.parseColor("#CC0F271C")
            isOnePiece -> Color.parseColor("#B32A0E06")
            isWoody -> Color.parseColor("#803A2213")
            isPhoto -> Color.parseColor("#B31C1C22")
            isDark -> Color.parseColor("#2C2C2E")
            else -> Color.parseColor("#FFFFFF")
        }
        val strokeColor = when {
            isAvengers -> Color.parseColor("#662ECC71")
            isDark || isPhoto -> Color.parseColor("#33FFFFFF")
            else -> Color.parseColor("#E5E5EA")
        }
        val pillBg = when {
            isAvengers -> Color.parseColor("#CC183D2B")
            isOnePiece -> Color.parseColor("#CC2A0E06")
            isWoody -> Color.parseColor("#992A180D")
            isPhoto -> Color.parseColor("#B32C2C34")
            isDark -> Color.parseColor("#3A3A3C")
            else -> Color.parseColor("#E5E5EA")
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }

        // 1. Sleek Header: Sparkle Icon + AI Tulis + Active Provider Badge + Settings + Close
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(28)).apply {
                setMargins(0, 0, 0, dp(6))
            }
        }
        header.addView(ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(16), dp(16)).apply { setMargins(0, 0, dp(5), 0) }
            setImageResource(R.drawable.ic_sf_sparkle)
            setColorFilter(accentColor)
        })
        header.addView(TextView(context).apply {
            text = "AI Tulis"
            setTextColor(textColor)
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        })
        header.addView(TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(20)).apply {
                setMargins(dp(7), 0, dp(6), 0)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(Color.argb(36, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
            }
            setPadding(dp(8), 0, dp(8), 0)
            gravity = Gravity.CENTER
            text = providerLabel
            setTextColor(accentColor)
            textSize = 10.5f
            typeface = Typeface.DEFAULT_BOLD
            isClickable = true
            setOnClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                onOpenAiSettings()
            }
        })
        val tvStatus = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, dp(6), 0)
            }
            text = if (initialContextPreview.isNotBlank()) "Siap" else ""
            setTextColor(subColor)
            textSize = 11f
            gravity = Gravity.END
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        header.addView(tvStatus)

        header.addView(TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26)).apply { setMargins(0, 0, dp(5), 0) }
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(pillBg) }
            gravity = Gravity.CENTER
            text = "↻"
            setTextColor(textColor)
            textSize = 13.5f
            setTypeface(typeface, Typeface.BOLD)
            isClickable = true
            setOnClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                onRefreshContext()
            }
        })
        header.addView(TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26)).apply { setMargins(0, 0, dp(5), 0) }
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(pillBg) }
            gravity = Gravity.CENTER
            text = "⚙"
            setTextColor(textColor)
            textSize = 12.5f
            isClickable = true
            setOnClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                onOpenAiSettings()
            }
        })
        header.addView(TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(pillBg) }
            gravity = Gravity.CENTER
            text = "✕"
            setTextColor(textColor)
            textSize = 11.5f
            setTypeface(typeface, Typeface.BOLD)
            isClickable = true
            setOnClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                onCloseAction()
            }
        })
        root.addView(header)

        // 2. Spacious Scrollable Output/Context Preview Card
        val previewScroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f).apply {
                setMargins(0, 0, 0, dp(6))
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(cardBg)
                setStroke(1, strokeColor)
            }
            setPadding(dp(12), dp(9), dp(12), dp(9))
        }
        val tvPreview = TextView(context).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
            text = if (initialContextPreview.isNotBlank()) {
                val srcHeader = if (contextSourceLabel.isNotBlank()) "Konteks ($contextSourceLabel):" else "Konteks:"
                "$srcHeader\n$initialContextPreview"
            } else {
                "Belum ada konteks. Salin pesan WhatsApp yang ingin dibalas lalu ketuk ↻ di atas — atau tulis prompt bebas di bawah."
            }
            setTextColor(textColor)
            textSize = 13f
            setLineSpacing(dp(2).toFloat(), 1.0f)
        }
        previewScroll.addView(tvPreview)
        root.addView(previewScroll)

        // 3. Bottom Apply Row (initialized before actions so controller can reference buttons)
        val applyRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36)).apply {
                setMargins(0, dp(5), 0, 0)
            }
        }
        val btnInsert = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(0, 0, dp(4), 0) }
            background = GradientDrawable().apply { shape = GradientDrawable.RECTANGLE; cornerRadius = dp(10).toFloat(); setColor(pillBg) }
            text = "+ Sisipkan"
            setTextColor(textColor)
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            alpha = 0.45f
            isEnabled = false
            isClickable = true
        }
        val btnReplace = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(dp(4), 0, 0, 0) }
            background = GradientDrawable().apply { shape = GradientDrawable.RECTANGLE; cornerRadius = dp(10).toFloat(); setColor(accentColor) }
            text = "✓ Ganti Teks"
            setTextColor(Color.WHITE)
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            alpha = 0.45f
            isEnabled = false
            isClickable = true
        }
        val controller = AiPanelController(tvStatus, tvPreview, btnReplace, btnInsert)
        btnInsert.setOnClickListener {
            if (controller.latestResult.isNotBlank()) {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                onInsertText(controller.latestResult)
            }
        }
        btnReplace.setOnClickListener {
            if (controller.latestResult.isNotBlank()) {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                onReplaceText(controller.latestResult)
            }
        }

        // 4. Interactive Custom Prompt Bar (tap to type with full QWERTY keyboard!)
        val promptBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(38)).apply {
                setMargins(0, 0, 0, dp(5))
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(cardBg)
                setStroke(dp(1), strokeColor)
            }
            setPadding(dp(12), 0, dp(6), 0)
        }
        val tvPromptInput = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            gravity = Gravity.CENTER_VERTICAL
            text = if (customPromptText.isNotBlank()) customPromptText else "Tulis prompt AI sendiri..."
            setTextColor(if (customPromptText.isNotBlank()) textColor else subColor)
            textSize = 12.5f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            isClickable = true
            setOnClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                onEditCustomPrompt()
            }
        }
        val btnRunPrompt = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(54), dp(28))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(9).toFloat()
                setColor(accentColor)
            }
            alpha = if (customPromptText.isNotBlank()) 1f else 0.5f
            text = "Kirim"
            setTextColor(Color.WHITE)
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            isClickable = true
            setOnClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                if (customPromptText.isNotBlank()) {
                    onRunCustomPrompt(controller)
                } else {
                    onEditCustomPrompt()
                }
            }
        }
        promptBar.addView(tvPromptInput)
        promptBar.addView(btnRunPrompt)
        root.addView(promptBar)

        // 5. Horizontal Scroll Quick-Action Chips (clean 1-row strip for maximum comfort)
        val actionsScroll = android.widget.HorizontalScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(32))
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val actionsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        val actions = com.maoneart.ioskeyboard.ai.AiAssistantManager.Action.values().toList()
        for ((idx, act) in actions.withIndex()) {
            val chip = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.MATCH_PARENT
                ).apply {
                    setMargins(if (idx == 0) 0 else dp(4), 0, if (idx == actions.lastIndex) 0 else dp(4), 0)
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(10).toFloat()
                    setColor(cardBg)
                    setStroke(1, strokeColor)
                }
                setPadding(dp(12), 0, dp(12), 0)
                text = act.label
                setTextColor(textColor)
                textSize = 12f
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
                maxLines = 1
                isClickable = true
                setupInstantTouch(this) { onRunAction(act, controller) }
            }
            actionsRow.addView(chip)
        }
        actionsScroll.addView(actionsRow)
        root.addView(actionsScroll)

        applyRow.addView(btnInsert)
        applyRow.addView(btnReplace)
        root.addView(applyRow)
        onControllerReady(controller)
        return root
    }

    // --- 8. KAOMOJI & AESTHETIC SYMBOLS BOARD (with Persistent Recent Favorites) ---
    fun createKaomojiView(
        isDark: Boolean,
        themeMode: String = "auto",
        categories: List<com.maoneart.ioskeyboard.emoji.KaomojiManager.Category>,
        onInsertItem: (String) -> Unit,
        onBackspace: () -> Unit,
        onCloseAction: () -> Unit
    ): View {
        val isWoody = (themeMode == "woody")
        val isOnePiece = (themeMode == "onepiece")
        val isAvengers = (themeMode == "avengers")
        val isPhoto = (themeMode == "photo")
        val textColor = when {
            isAvengers -> Color.parseColor("#C2F5D0")
            isOnePiece -> Color.parseColor("#FFE082")
            isWoody -> Color.parseColor("#FFF3E0")
            isDark || isPhoto -> Color.WHITE
            else -> Color.parseColor("#111827")
        }
        val cardBg = when {
            isAvengers -> Color.parseColor("#CC0F271C")
            isOnePiece -> Color.parseColor("#B32A0E06")
            isWoody -> Color.parseColor("#803A2213")
            isPhoto -> Color.parseColor("#A61C1C22")
            isDark -> Color.parseColor("#2C2C2E")
            else -> Color.parseColor("#FFFFFF")
        }
        val pillBg = when {
            isAvengers -> Color.parseColor("#CC183D2B")
            isOnePiece -> Color.parseColor("#CC2A0E06")
            isWoody -> Color.parseColor("#992A180D")
            isPhoto -> Color.parseColor("#B32C2C34")
            isDark -> Color.parseColor("#3A3A3C")
            else -> Color.parseColor("#E5E5EA")
        }

        var selectedCatIdx = 0

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setPadding(dp(6), dp(4), dp(6), dp(4))
        }

        val tabsScroll = android.widget.HorizontalScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(32)).apply {
                setMargins(0, 0, 0, dp(4))
            }
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val tabsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        tabsScroll.addView(tabsRow)
        root.addView(tabsScroll)

        val gridScroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            isFillViewport = true
        }
        val gridContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
        }
        gridScroll.addView(gridContainer)
        root.addView(gridScroll)

        val tabViews = mutableListOf<TextView>()

        fun renderCategory(index: Int) {
            selectedCatIdx = index.coerceIn(0, (categories.size - 1).coerceAtLeast(0))
            for ((i, tv) in tabViews.withIndex()) {
                val active = (i == selectedCatIdx)
                tv.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12).toFloat()
                    setColor(if (active) Color.parseColor("#007AFF") else pillBg)
                }
                tv.setTextColor(if (active) Color.WHITE else textColor)
            }
            gridContainer.removeAllViews()
            val cat = categories.getOrNull(selectedCatIdx) ?: return
            val cols = if (isLandscape) (cat.columns + 1) else cat.columns
            val itemHeight = if (cat.columns >= 6) dp(38) else dp(36)
            val fontSp = if (cat.columns >= 6) 18f else 12.5f

            for (rowItems in cat.items.chunked(cols)) {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, itemHeight).apply {
                        setMargins(0, dp(2), 0, dp(2))
                    }
                }
                for (item in rowItems) {
                    val cell = TextView(context).apply {
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                            setMargins(dp(2.5f), 0, dp(2.5f), 0)
                        }
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = dp(8).toFloat()
                            setColor(cardBg)
                        }
                        text = item
                        setTextColor(textColor)
                        textSize = fontSp
                        gravity = Gravity.CENTER
                        maxLines = 1
                        isClickable = true
                        isFocusable = false
                        setupInstantTouch(this) { onInsertItem(item) }
                    }
                    row.addView(cell)
                }
                repeat(cols - rowItems.size) {
                    row.addView(View(context).apply {
                        layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply { setMargins(dp(2.5f), 0, dp(2.5f), 0) }
                    })
                }
                gridContainer.addView(row)
            }
            gridScroll.scrollTo(0, 0)
        }

        for ((idx, cat) in categories.withIndex()) {
            val tab = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT).apply {
                    setMargins(0, 0, dp(5), 0)
                }
                setPadding(dp(11), 0, dp(11), 0)
                gravity = Gravity.CENTER
                text = cat.tabLabel
                textSize = 11.5f
                setTypeface(typeface, Typeface.BOLD)
                isClickable = true
                setOnClickListener {
                    it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                    renderCategory(idx)
                }
            }
            tabViews.add(tab)
            tabsRow.addView(tab)
        }
        renderCategory(0)

        // Bottom Bar: ABC | Space | Backspace
        val bottomBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36)).apply {
                setMargins(0, dp(4), 0, 0)
            }
        }
        bottomBar.addView(TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.4f).apply { setMargins(0, 0, dp(4), 0) }
            background = GradientDrawable().apply { shape = GradientDrawable.RECTANGLE; cornerRadius = dp(8).toFloat(); setColor(pillBg) }
            text = "ABC"
            setTextColor(textColor)
            textSize = 13.5f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            isClickable = true
            setupInstantTouch(this) { onCloseAction() }
        })
        bottomBar.addView(TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 2.4f).apply { setMargins(dp(2), 0, dp(2), 0) }
            background = GradientDrawable().apply { shape = GradientDrawable.RECTANGLE; cornerRadius = dp(8).toFloat(); setColor(cardBg) }
            text = "spasi"
            setTextColor(textColor)
            textSize = 13f
            gravity = Gravity.CENTER
            isClickable = true
            setupInstantTouch(this) { onInsertItem(" ") }
        })
        bottomBar.addView(ImageButton(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.4f).apply { setMargins(dp(4), 0, 0, 0) }
            background = GradientDrawable().apply { shape = GradientDrawable.RECTANGLE; cornerRadius = dp(8).toFloat(); setColor(pillBg) }
            setImageResource(R.drawable.ic_backspace)
            setColorFilter(textColor)
            isClickable = true
            setupRapidBackspaceTouch(this, onBackspace = onBackspace)
        })
        root.addView(bottomBar)
        return root
    }

    private fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).toInt()
    private fun dp(v: Float): Int = (v * context.resources.displayMetrics.density).toInt()
}
