package com.maoneart.ioskeyboard.keyboard.swipe

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.maoneart.ioskeyboard.R
import kotlin.math.hypot

class QuickPathContainerLayout(
    context: Context,
    private val isSwipeEnabled: Boolean,
    private val isKeyPopupEnabled: Boolean,
    private val themeMode: String = "auto",
    private val isDark: Boolean = false,
    private val findKeyAtCoords: (Float, Float) -> Pair<String, Rect>?,
    private val findKeyViewAtCoords: (Float, Float) -> View? = { _, _ -> null },
    private val onFallbackKeyAction: (String, View?) -> Unit = { _, _ -> },
    private val onSwipeCompleted: (List<Char>) -> Unit,
    private val onSwipeCharDetected: () -> Unit,
    private val onSwipeLiveUpdate: (List<Char>) -> Unit = {}
) : FrameLayout(context) {

    private var startX = 0f
    private var startY = 0f
    private var activeSwipePointerId = -1
    private var swipeStartedOnLetter = false
    private var isSwiping = false
    private val swipedChars = mutableListOf<Char>()
    private val swipeTrailView = SwipeTrailView(context).apply {
        isClickable = false
        isFocusable = false
    }

    // 52dp slop (> 1 key width ~36dp) prevents accidental swipe hijacking during fast rolling-thumb taps
    private val touchSlop = 52f * resources.displayMetrics.density
    private val twoCharSwipeDistance = 64f * resources.displayMetrics.density
    private var activeFallbackView: View? = null
    private val activeFallbackViews = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<View, Boolean>())
    private val keyPopupPositions = HashMap<View, Pair<Float, Float>>()
    private var currentPopupOwner: View? = null
    private var hidePopupRunnable: Runnable? = null
    var onLayoutChanged: (() -> Unit)? = null

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (changed) {
            keyPopupPositions.clear()
            onLayoutChanged?.invoke()
        }
    }

    private fun computeRelativeOffset(child: View): Pair<Float, Float>? {
        var relX = 0f
        var relY = 0f
        var cur: View? = child
        while (cur != null && cur !== this) {
            relX += cur.left.toFloat()
            relY += cur.top.toFloat()
            cur = cur.parent as? View
        }
        return if (cur === this) Pair(relX, relY) else null
    }

    fun clearPopupPositionCache() {
        keyPopupPositions.clear()
    }

    private val popupW = (46 * resources.displayMetrics.density).toInt()
    private val popupH = (52 * resources.displayMetrics.density).toInt()
    private val popupOffsetTop = (6 * resources.displayMetrics.density).toInt()

    // Authentic Apple iOS Key Preview Bubble (Centered & Anti-Clip Safe for Top Number Row)
    private val tvPopupChar = TextView(context).apply {
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        gravity = Gravity.CENTER
        setPadding(0, 0, 0, (4 * resources.displayMetrics.density).toInt())
        textSize = 25f
        includeFontPadding = false
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }

    private val popupBubble = FrameLayout(context).apply {
        visibility = View.GONE
        isClickable = false
        isFocusable = false
        elevation = 20f * resources.displayMetrics.density
        addView(tvPopupChar)
    }

    init {
        clipChildren = false
        clipToPadding = false
        isMotionEventSplittingEnabled = true

        val isWoody = (themeMode == "woody")
        val isOnePiece = (themeMode == "onepiece")
        val isAvengers = (themeMode == "avengers")
        when {
            isAvengers -> {
                popupBubble.background = ContextCompat.getDrawable(context, R.drawable.ios_key_popup_avengers)
                tvPopupChar.setTextColor(Color.parseColor("#C9FFD9"))
            }
            isOnePiece -> {
                popupBubble.background = ContextCompat.getDrawable(context, R.drawable.ios_key_popup_onepiece)
                tvPopupChar.setTextColor(Color.parseColor("#2A1808"))
            }
            isWoody -> {
                popupBubble.background = ContextCompat.getDrawable(context, R.drawable.ios_key_popup_woody)
                tvPopupChar.setTextColor(Color.parseColor("#FFF3E0"))
            }
            isDark -> {
                popupBubble.background = ContextCompat.getDrawable(context, R.drawable.ios_key_popup_dark)
                tvPopupChar.setTextColor(Color.WHITE)
            }
            else -> {
                popupBubble.background = ContextCompat.getDrawable(context, R.drawable.ios_key_popup_light)
                tvPopupChar.setTextColor(Color.BLACK)
            }
        }

        addView(
            swipeTrailView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        )
        // Fixed dimensions once: zero requestLayout() passes during rapid typing
        addView(
            popupBubble,
            LayoutParams(popupW, popupH)
        )
    }

    fun setKeyboardContentView(content: View) {
        if (content is android.view.ViewGroup) {
            content.clipChildren = false
            content.clipToPadding = false
            content.isMotionEventSplittingEnabled = true
        }
        // Keyboard keys go underneath the swipe trail and popup bubble
        addView(content, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun setTrailColor(color: Int) {
        swipeTrailView.setTrailColor(color)
    }

    /**
     * Ultra-Snappy 120 FPS Key Bubble:
     * Uses local container-relative coordinates (zero getLocationOnScreen() drift during IME animations)
     * and pure GPU translation/scale properties with zero requestLayout() passes.
     */
    fun showPopupForKey(keyView: View, label: String) {
        if (!isKeyPopupEnabled) return
        if (keyView.width <= 0 || !keyView.isShown) return

        hidePopupRunnable?.let { removeCallbacks(it) }
        hidePopupRunnable = null

        var pos = keyPopupPositions[keyView]
        if (pos == null) {
            val rel = computeRelativeOffset(keyView) ?: return
            val density = resources.displayMetrics.density
            // Compute actual headroom above this container inside the IME window (e.g. topToolbar height)
            var headroomAbove = 0f
            var p: View? = this
            while (p != null) {
                headroomAbove += p.top.toFloat()
                val nextParent = p.parent as? View ?: break
                if (nextParent.id == android.R.id.content) break
                p = nextParent
            }
            val safeMinY = -(headroomAbove - 2f * density).coerceAtLeast(0f)

            val keyCenterX = rel.first + keyView.width / 2f
            val rawTargetX = keyCenterX - popupW / 2f
            val maxX = (width - popupW - 2f * density).coerceAtLeast(2f * density)
            val targetX = rawTargetX.coerceIn(2f * density, maxX)

            val rawTargetY = rel.second - popupH + popupOffsetTop.toFloat()
            val targetY = rawTargetY.coerceAtLeast(safeMinY)

            pos = Pair(targetX, targetY)
            keyPopupPositions[keyView] = pos
        }

        val switchingKey = (currentPopupOwner !== keyView || popupBubble.visibility != View.VISIBLE)
        currentPopupOwner = keyView
        popupBubble.translationX = pos.first
        popupBubble.translationY = pos.second

        tvPopupChar.text = label
        if (popupBubble.visibility != View.VISIBLE) {
            popupBubble.visibility = View.VISIBLE
        }
        if (switchingKey) {
            popupBubble.animate().cancel()
            popupBubble.scaleX = 0.90f
            popupBubble.scaleY = 0.90f
            popupBubble.alpha = 0.92f
            popupBubble.animate()
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1f)
                .setDuration(42L)
                .start()
        }
    }

    fun hidePopup(owner: View? = null, delayed: Boolean = false) {
        if (owner != null && currentPopupOwner != null && currentPopupOwner !== owner) {
            return
        }
        hidePopupRunnable?.let { removeCallbacks(it) }
        hidePopupRunnable = null

        if (delayed && popupBubble.visibility == View.VISIBLE) {
            val ownerSnapshot = owner
            val r = Runnable {
                if (ownerSnapshot == null || currentPopupOwner === ownerSnapshot) {
                    currentPopupOwner = null
                    popupBubble.animate().cancel()
                    popupBubble.visibility = View.GONE
                }
                hidePopupRunnable = null
            }
            hidePopupRunnable = r
            postDelayed(r, 36L)
            return
        }

        currentPopupOwner = null
        popupBubble.animate().cancel()
        if (popupBubble.visibility != View.GONE) {
            popupBubble.visibility = View.GONE
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!isSwipeEnabled) return false
        if (ev.pointerCount > 1) {
            swipeStartedOnLetter = false
            activeSwipePointerId = -1
            if (isSwiping) {
                isSwiping = false
                swipedChars.clear()
                swipeTrailView.clearTrail()
                hidePopup()
            }
            return false
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val pIdx = ev.actionIndex
                activeSwipePointerId = ev.getPointerId(pIdx)
                val lx = ev.getX(pIdx)
                val ly = ev.getY(pIdx)
                startX = lx
                startY = ly

                isSwiping = false
                swipedChars.clear()
                val keyInfo = findKeyAtCoords(lx, ly)
                if (keyInfo != null && keyInfo.first.isNotEmpty() && keyInfo.first[0].isLetter()) {
                    swipeStartedOnLetter = true
                    swipedChars.add(keyInfo.first[0].lowercaseChar())
                } else {
                    swipeStartedOnLetter = false
                }
                return false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // Multi-touch means user is typing with two thumbs -> cancel swipe detection immediately!
                swipeStartedOnLetter = false
                activeSwipePointerId = -1
                isSwiping = false
                swipedChars.clear()
                swipeTrailView.clearTrail()
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!isSwiping && swipeStartedOnLetter && ev.pointerCount == 1) {
                    val pIdx = if (activeSwipePointerId != -1) ev.findPointerIndex(activeSwipePointerId) else 0
                    if (pIdx < 0 || pIdx >= ev.pointerCount) return false
                    val lx = ev.getX(pIdx)
                    val ly = ev.getY(pIdx)
                    val dist = hypot((lx - startX).toDouble(), (ly - startY).toDouble()).toFloat()
                    // Require deliberate glide beyond 52dp (> 1 key width) AND visiting a distinct letter key
                    // (or >= 64dp for 2-letter glides) so fast rolling-thumb taps never accidentally trigger swipe.
                    if (isSwipeEnabled && dist > touchSlop) {
                        val currentKey = findKeyAtCoords(lx, ly)
                        if (currentKey != null && currentKey.first.isNotEmpty() && currentKey.first[0].isLetter()) {
                            val c = currentKey.first[0].lowercaseChar()
                            if (swipedChars.isNotEmpty() && swipedChars.last() != c && dist >= twoCharSwipeDistance) {
                                hidePopup()
                                isSwiping = true
                                swipeTrailView.addPoint(lx, ly)
                                swipedChars.add(c)
                                onSwipeCharDetected()
                                onSwipeLiveUpdate(ArrayList(swipedChars))
                                return true // Intercept touch! Letter key gets ACTION_CANCEL
                            }
                        }
                    }
                }
                return isSwiping
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                swipeStartedOnLetter = false
                activeSwipePointerId = -1
                isSwiping = false
                swipedChars.clear()
                swipeTrailView.clearTrail()
                return false
            }
        }
        return false
    }

    fun resetFallbackPressedViews() {
        hidePopup()
        for (v in activeFallbackViews) {
            v.isPressed = false
            v.animate().cancel()
            v.scaleX = 1f
            v.scaleY = 1f
        }
        activeFallbackViews.clear()
        activeFallbackView?.let {
            it.isPressed = false
            it.animate().cancel()
            it.scaleX = 1f
            it.scaleY = 1f
        }
        activeFallbackView = null
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        resetFallbackPressedViews()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != View.VISIBLE) {
            resetFallbackPressedViews()
        }
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val pIdx = ev.actionIndex
                val lx = ev.getX(pIdx)
                val ly = ev.getY(pIdx)

                // Fallback Hit-Resolver: Catches touches landing in margins, padding, or dead gaps (local coords)
                val keyInfo = findKeyAtCoords(lx, ly)
                if (keyInfo != null && keyInfo.first.isNotEmpty()) {
                    val targetView = findKeyViewAtCoords(lx, ly)
                    targetView?.let { tv ->
                        tv.isPressed = true
                        tv.animate().cancel()
                        tv.scaleX = 0.955f
                        tv.scaleY = 0.955f
                        activeFallbackViews.add(tv)
                        try {
                            tv.performHapticFeedback(
                                HapticFeedbackConstants.KEYBOARD_TAP,
                                HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                            )
                        } catch (_: Throwable) {}
                        showPopupForKey(tv, keyInfo.first)
                        // Anti-mendem watchdog: auto-release fallback key after 180ms
                        tv.postDelayed({
                            tv.isPressed = false
                            tv.animate().scaleX(1f).scaleY(1f).setDuration(60L).start()
                            activeFallbackViews.remove(tv)
                            hidePopup(tv, delayed = false)
                        }, 180L)
                    }
                    onFallbackKeyAction(keyInfo.first, targetView)
                    activeFallbackView = targetView
                    return true
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (isSwiping && isSwipeEnabled) {
                    val pIdx = if (activeSwipePointerId != -1) ev.findPointerIndex(activeSwipePointerId) else 0
                    if (pIdx < 0 || pIdx >= ev.pointerCount) return true
                    val lx = ev.getX(pIdx)
                    val ly = ev.getY(pIdx)
                    hidePopup()
                    swipeTrailView.addPoint(lx, ly)
                    val keyInfo = findKeyAtCoords(lx, ly)
                    if (keyInfo != null && keyInfo.first.isNotEmpty() && keyInfo.first[0].isLetter()) {
                        val c = keyInfo.first[0].lowercaseChar()
                        if (swipedChars.isEmpty() || swipedChars.last() != c) {
                            swipedChars.add(c)
                            onSwipeCharDetected()
                            onSwipeLiveUpdate(ArrayList(swipedChars))
                        }
                    }
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                hidePopup(delayed = !isSwiping)
                for (v in activeFallbackViews) {
                    v.isPressed = false
                    v.animate().scaleX(1f).scaleY(1f).setDuration(60L).start()
                }
                activeFallbackViews.clear()
                activeFallbackView?.let {
                    it.isPressed = false
                    it.animate().scaleX(1f).scaleY(1f).setDuration(60L).start()
                }
                activeFallbackView = null
                swipeTrailView.clearTrail()
                if (isSwiping && swipedChars.size >= 2) {
                    onSwipeCompleted(ArrayList(swipedChars))
                }
                swipeStartedOnLetter = false
                activeSwipePointerId = -1
                isSwiping = false
                swipedChars.clear()
                return true
            }
        }
        return super.onTouchEvent(ev)
    }
}
