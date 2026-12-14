package dev.serephus.kibo.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import dev.serephus.kibo.core.Candidate
import dev.serephus.kibo.core.CompactMode
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class KeyboardUiState(
    val preset: LayoutPreset = LayoutPreset.QWERTY,
    val chinese: Boolean = true,
    val shift: Boolean = false,
    val caps: Boolean = false,
    val chinesePunctuation: Boolean = true,
    val haptics: Boolean = true,
    val compactMode: CompactMode = CompactMode.AUTO,
    val candidates: List<Candidate> = emptyList(),
    val preedit: String = "",
    val status: String = "",
)

/**
 * A custom-drawn keyboard. Everything is sized from the current view width, so
 * the same instance works on a 800dp tablet and on the ~376dp Galaxy Z Flip
 * cover display.
 */
class KeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    interface Listener {
        fun onKey(action: KeyAction)
        fun onCandidate(candidate: Candidate)
        fun onStatusClick()
    }

    var listener: Listener? = null

    var state: KeyboardUiState = KeyboardUiState()
        private set

    private var symbols = false
    private var symbolPage = 0
    private var pressedRow = -1
    private var pressedColumn = -1
    private var pressedCandidate = -1
    private var pressedStatus = false

    private var cachedPage: KeyboardPage? = null
    private var rowsLayout: List<List<KeyLayout>> = emptyList()
    private var candidateRects: List<CandidateLayout> = emptyList()
    private var candidateViewport: RectF? = null
    private var statusRect: RectF? = null

    // Candidate strip scrolling. The strip is one continuous row: a drag moves
    // it under the finger, and a fling scrolls it with momentum.
    private var candidateScroll = 0f
    private var candidateMaxScroll = 0f
    private var candidateTouch = false
    private var candidateDragging = false
    private var candidateDownIndex = -1
    private var pageSwipeTracking = false
    private var pageSwipeHandled = false
    private var downX = 0f
    private var downY = 0f
    private var scrollDown = 0f
    private var velocityTracker: VelocityTracker? = null
    private val scroller = OverScroller(context)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var compactNow = false
    private var keyHeight = 0f
    private var candidateHeight = 0f
    private var gap = 0f
    private var sidePadding = 0f

    var bottomInsetPx: Int = 0
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
                invalidate()
            }
        }

    private val density = resources.displayMetrics.density

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val regularTypeface = Typeface.create("sans-serif", Typeface.NORMAL)
    private val mediumTypeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val candidatePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        textAlign = Paint.Align.LEFT
    }
    private val preeditPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.LEFT
    }
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val previewPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val previewTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val repeatHandler = Handler(Looper.getMainLooper())
    private val repeatRunnable = object : Runnable {
        override fun run() {
            val key = pressedKey()
            if (key?.def?.action == KeyAction.Backspace) {
                listener?.onKey(KeyAction.Backspace)
                repeatHandler.postDelayed(this, 55L)
            }
        }
    }

    init {
        isClickable = true
        isFocusable = false
    }

    fun render(newState: KeyboardUiState) {
        val old = state
        state = newState
        if (old.compactMode != newState.compactMode) requestLayout()
        if (old.candidates != newState.candidates) {
            candidateScroll = 0f
            scroller.forceFinished(true)
            candidateDownIndex = -1
            candidateDragging = false
        }
        if (old.preset != newState.preset) cachedPage = null
        cachedPage = null
        invalidate()
    }

    fun resetToLetters() {
        symbols = false
        symbolPage = 0
        candidateScroll = 0f
        scroller.forceFinished(true)
        pressedRow = -1
        pressedColumn = -1
        pressedCandidate = -1
        pressedStatus = false
        candidateViewport = null
        statusRect = null
        cachedPage = null
        invalidate()
    }

    fun showLetters() {
        symbols = false
        cachedPage = null
        invalidate()
    }

    fun showSymbols() {
        symbols = true
        symbolPage = 0
        cachedPage = null
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val compact = when (state.compactMode) {
            CompactMode.ALWAYS -> true
            CompactMode.NEVER -> false
            CompactMode.AUTO -> {
                // Height is the discriminator: a normal phone in portrait is
                // tall, the Z Flip Flex Window and landscape are short.
                resources.configuration.screenHeightDp < 560
            }
        }
        val tiny = resources.configuration.screenHeightDp < 420
        compactNow = compact
        sidePadding = dp(if (compact) 3f else 4f)
        gap = dp(if (compact) 2.5f else 3.5f)
        candidateHeight = dp(
            when {
                !compact -> 42f
                tiny -> 29f
                else -> 33f
            },
        )
        val available = (width - sidePadding * 2f).coerceAtLeast(1f)
        val base = available / 10f
        keyHeight = if (compact) {
            base * 0.94f
        } else {
            base * 1.22f
        }.coerceIn(dp(if (compact) (if (tiny) 28f else 30f) else 42f), dp(if (compact) 38f else 58f))

        val height = (
            candidateHeight + gap +
                4f * keyHeight + 3f * gap + gap +
                bottomInsetPx
            ).toInt()

        buildLayout(width, height)
        setMeasuredDimension(width, height)
    }

    private fun buildLayout(width: Int, height: Int) {
        val page = currentPage()
        val rows = ArrayList<List<KeyLayout>>(page.rows.size)
        var y = candidateHeight + gap
        for (row in page.rows) {
            val totalWeight = row.keys.sumOf { it.weight.toDouble() }.toFloat()
            val available = width - sidePadding * 2f
            val unit = (available - gap * (row.keys.size - 1)) / totalWeight
            var x = sidePadding
            val rowLayout = ArrayList<KeyLayout>(row.keys.size)
            for ((column, def) in row.keys.withIndex()) {
                val keyWidth = unit * def.weight
                rowLayout.add(
                    KeyLayout(
                        def = def,
                        row = rows.size,
                        column = column,
                        rect = RectF(x, y, x + keyWidth, y + keyHeight),
                    ),
                )
                x += keyWidth + gap
            }
            rows.add(rowLayout)
            y += keyHeight + gap
        }
        rowsLayout = rows

        layoutCandidates(width, height)
    }

    private fun layoutCandidates(width: Int, height: Int) {
        candidateRects = emptyList()
        candidateViewport = null
        statusRect = null

        candidatePaint.textSize = sp(if (compactNow) 16f else 19f)
        preeditPaint.textSize = sp(if (compactNow) 12.5f else 14f)
        val preeditWidth = min(
            width * 0.34f,
            max(dp(54f), preeditPaint.measureText(state.preedit.ifBlank { state.status }) + dp(16f)),
        )
        val left = sidePadding + preeditWidth + dp(6f)
        val right = width - sidePadding
        if (left >= right) return

        if (state.preedit.isBlank() && state.status.isNotEmpty()) {
            statusRect = RectF(sidePadding, 0f, sidePadding + preeditWidth, candidateHeight)
        }

        val candidates = state.candidates
        if (candidates.isEmpty()) return

        val viewport = RectF(left, 0f, right, candidateHeight)
        candidateViewport = viewport
        val centerY = candidateHeight / 2f
        val textTop = centerY - (candidatePaint.ascent() + candidatePaint.descent()) / 2f
        val padding = dp(if (compactNow) 16f else 22f)
        val maxLabelWidth = (viewport.width() - padding).coerceAtLeast(1f)

        // Measure first so the scroll range is known before placing the row.
        val labels = ArrayList<String>(candidates.size)
        var contentWidth = 0f
        for (candidate in candidates) {
            val text = candidate.word
            val label = if (candidatePaint.measureText(text) > maxLabelWidth) {
                TextUtils.ellipsize(
                    text,
                    candidatePaint,
                    maxLabelWidth,
                    TextUtils.TruncateAt.END,
                ).toString()
            } else {
                text
            }
            labels.add(label)
            contentWidth += candidatePaint.measureText(label) + padding
        }

        candidateMaxScroll = max(0f, contentWidth - viewport.width())
        candidateScroll = candidateScroll.coerceIn(0f, candidateMaxScroll)

        val rects = ArrayList<CandidateLayout>(candidates.size)
        var x = viewport.left - candidateScroll
        for (index in candidates.indices) {
            val itemWidth = candidatePaint.measureText(labels[index]) + padding
            rects.add(
                CandidateLayout(
                    index = index,
                    rect = RectF(x, 0f, x + itemWidth, candidateHeight),
                    textTop = textTop,
                    label = labels[index],
                ),
            )
            x += itemWidth
        }
        candidateRects = rects
    }

    private fun currentPage(): KeyboardPage {
        cachedPage?.let { return it }
        val page = if (symbols) {
            KeyboardLayouts.symbolPage(symbolPage, state.chinese, state.chinesePunctuation)
        } else {
            KeyboardLayouts.letterPage(
                preset = state.preset,
                shift = state.shift,
                caps = state.caps,
                chinese = state.chinese,
                chinesePunctuation = state.chinesePunctuation,
            )
        }
        cachedPage = page
        return page
    }

    private fun dp(value: Float): Float = value * density

    private fun sp(value: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP,
        value,
        resources.displayMetrics,
    )

    private val isDark: Boolean
        get() = (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    private val backgroundColor: Int get() = if (isDark) 0xFF1B1B1D.toInt() else 0xFFD5D7DD.toInt()
    private val candidateBarColor: Int get() = if (isDark) 0xFF121214.toInt() else 0xFFF3F4F7.toInt()
    private val keyColor: Int get() = if (isDark) 0xFF3A3A3D.toInt() else 0xFFFFFFFF.toInt()
    private val specialKeyColor: Int get() = if (isDark) 0xFF2A2A2D.toInt() else 0xFFB8BCC6.toInt()
    private val pressedKeyColor: Int get() = if (isDark) 0xFF5B5B60.toInt() else 0xFFC4C9D2.toInt()
    private val textColor: Int get() = if (isDark) 0xFFF5F5F7.toInt() else 0xFF101114.toInt()
    private val accentColor: Int get() = if (isDark) 0xFF0A84FF.toInt() else 0xFF2F6FE4.toInt()
    private val onAccentColor: Int get() = Color.WHITE

    override fun onDraw(canvas: Canvas) {
        if (width > 0 && height > 0) buildLayout(width, height)
        backgroundPaint.color = backgroundColor
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backgroundPaint)

        drawCandidates(canvas)
        drawKeys(canvas)
        drawPreview(canvas)
    }

    private fun drawCandidates(canvas: Canvas) {
        backgroundPaint.color = candidateBarColor
        canvas.drawRect(0f, 0f, width.toFloat(), candidateHeight, backgroundPaint)

        statusRect?.let { rect ->
            if (pressedStatus) {
                backgroundPaint.color = pressedKeyColor
                canvas.drawRoundRect(rect, dp(7f), dp(7f), backgroundPaint)
            }
        }

        preeditPaint.textSize = sp(if (compactNow) 12.5f else 14f)
        preeditPaint.color = accentColor
        val left = sidePadding + dp(4f)
        val baseline = candidateHeight / 2f -
            (preeditPaint.ascent() + preeditPaint.descent()) / 2f
        val maxWidth = width * 0.34f - dp(8f)
        val text = state.preedit.ifBlank { state.status }
        if (text.isNotEmpty() && maxWidth > 0) {
            val shown = TextUtils.ellipsize(text, preeditPaint, maxWidth, TextUtils.TruncateAt.END)
            canvas.drawText(shown, 0, shown.length, left, baseline, preeditPaint)
        }

        if (state.candidates.isEmpty()) return

        candidatePaint.textSize = sp(if (compactNow) 16f else 19f)
        candidatePaint.color = textColor
        val viewport = candidateViewport
        if (viewport != null) {
            canvas.save()
            canvas.clipRect(viewport)
        }
        for (item in candidateRects) {
            if (viewport != null &&
                (item.rect.right <= viewport.left || item.rect.left >= viewport.right)
            ) {
                continue
            }
            canvas.drawText(item.label, item.rect.left + dp(if (compactNow) 8f else 11f), item.textTop, candidatePaint)
        }
        if (viewport != null) canvas.restore()

        dividerPaint.color = if (isDark) 0xFF2E2E31.toInt() else 0xFFD9DCE3.toInt()
        dividerPaint.strokeWidth = dp(1f)
        if (candidateRects.isNotEmpty()) {
            canvas.drawLine(sidePadding, candidateHeight - dp(1f), width - sidePadding, candidateHeight - dp(1f), dividerPaint)
        }
    }

    private fun drawKeys(canvas: Canvas) {
        val corner = dp(if (compactNow) 6f else 8f)
        for (row in rowsLayout) {
            for (key in row) {
                val pressed = key.row == pressedRow && key.column == pressedColumn
                val background = when {
                    pressed -> pressedKeyColor
                    key.def.accent -> accentColor
                    key.def.special -> specialKeyColor
                    else -> keyColor
                }
                keyPaint.color = background
                canvas.drawRoundRect(key.rect, corner, corner, keyPaint)

                val textColor = when {
                    key.def.accent -> onAccentColor
                    else -> textColor
                }
                labelPaint.color = textColor
                val label = key.def.label
                labelPaint.textSize = keyTextSize(label, key.def)
                if (key.def.special) {
                    labelPaint.typeface = mediumTypeface
                } else {
                    labelPaint.typeface = regularTypeface
                }
                val baseline = key.rect.centerY() -
                    (labelPaint.ascent() + labelPaint.descent()) / 2f
                canvas.drawText(label, key.rect.centerX(), baseline, labelPaint)
            }
        }
    }

    private fun keyTextSize(label: String, def: KeyDef): Float {
        val base = keyHeight
        val size = when {
            def.action is KeyAction.Space -> base * 0.28f
            def.special -> base * 0.30f
            label.length > 2 -> base * 0.30f
            else -> base * 0.40f
        }
        return size.coerceIn(sp(11f), sp(24f))
    }

    private fun drawPreview(canvas: Canvas) {
        val key = pressedKey() ?: return
        if (key.def.action is KeyAction.Backspace || key.def.action is KeyAction.Shift) return
        val previewWidth = max(key.rect.width(), dp(42f))
        val previewHeight = max(keyHeight * 0.92f, dp(38f))
        val centerX = key.rect.centerX().coerceIn(previewWidth / 2f, width - previewWidth / 2f)
        val top = (key.rect.top - previewHeight - dp(4f)).coerceAtLeast(dp(2f))
        val rect = RectF(
            centerX - previewWidth / 2f,
            top,
            centerX + previewWidth / 2f,
            top + previewHeight,
        )
        previewPaint.color = keyColor
        previewPaint.style = Paint.Style.FILL
        canvas.drawRoundRect(rect, dp(9f), dp(9f), previewPaint)

        previewTextPaint.color = textColor
        previewTextPaint.textSize = keyTextSize(key.def.label, key.def)
        val baseline = rect.centerY() - (previewTextPaint.ascent() + previewTextPaint.descent()) / 2f
        canvas.drawText(key.def.label, rect.centerX(), baseline, previewTextPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                handleDown(event.x, event.y)
                velocityTracker?.addMovement(event)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                handleMove(event.x, event.y)
                return true
            }

            MotionEvent.ACTION_UP -> {
                velocityTracker?.addMovement(event)
                handleUp(event.x, event.y)
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                clearPress()
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                // Keep the first finger's key; ignore additional fingers.
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            candidateScroll = scroller.currX.toFloat().coerceIn(0f, candidateMaxScroll)
            postInvalidateOnAnimation()
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun handleDown(x: Float, y: Float) {
        clearPress()
        scroller.forceFinished(true)
        if (width > 0 && height > 0) buildLayout(width, height)
        if (y < candidateHeight) {
            if (statusRect?.contains(x, y) == true) {
                pressedStatus = true
                haptic()
                invalidate()
                return
            }

            val viewport = candidateViewport
            if (viewport != null && viewport.contains(x, y)) {
                candidateTouch = true
                downX = x
                downY = y
                scrollDown = candidateScroll
                candidateDownIndex = candidateRects.firstOrNull { it.rect.contains(x, y) }?.index ?: -1
                velocityTracker = VelocityTracker.obtain()
                if (candidateDownIndex >= 0) {
                    pressedCandidate = candidateDownIndex
                    haptic()
                }
                invalidate()
                return
            }
            return
        }

        val key = findKey(x, y)
        if (key != null) {
            pressedRow = key.row
            pressedColumn = key.column
            downX = x
            downY = y
            pageSwipeTracking = symbols
            pageSwipeHandled = false
            haptic()
            if (key.def.action == KeyAction.Backspace) {
                repeatHandler.postDelayed(repeatRunnable, 380L)
            }
        }
        invalidate()
    }

    private fun handleMove(x: Float, y: Float) {
        if (candidateTouch) {
            val dx = x - downX
            val dy = y - downY
            if (!candidateDragging && abs(dx) > touchSlop && abs(dx) > abs(dy)) {
                candidateDragging = true
                candidateDownIndex = -1
                pressedCandidate = -1
                invalidate()
            }
            if (candidateDragging) {
                candidateScroll = (scrollDown - dx).coerceIn(0f, candidateMaxScroll)
                postInvalidateOnAnimation()
                return
            }
            if (candidateDownIndex >= 0) {
                val item = candidateRects.firstOrNull { it.index == candidateDownIndex }
                if (item == null || !item.rect.contains(x, y)) {
                    candidateDownIndex = -1
                    pressedCandidate = -1
                    invalidate()
                }
            }
            return
        }
        if (pressedStatus) {
            if (statusRect?.contains(x, y) != true) {
                pressedStatus = false
                invalidate()
            }
            return
        }
        if (symbols && pageSwipeTracking && !pageSwipeHandled) {
            val dx = x - downX
            val dy = y - downY
            val threshold = max(touchSlop * 2f, dp(28f))
            if (abs(dx) > threshold && abs(dx) > abs(dy) * 1.5f) {
                pageSwipeHandled = true
                repeatHandler.removeCallbacks(repeatRunnable)
                pressedRow = -1
                pressedColumn = -1
                val direction = if (dx < 0) 1 else -1
                val next = (symbolPage + direction)
                    .coerceIn(0, KeyboardLayouts.SYMBOL_PAGE_COUNT - 1)
                if (next != symbolPage) {
                    symbolPage = next
                    cachedPage = null
                    haptic()
                }
                invalidate()
                return
            }
        }
        if (pageSwipeHandled) return
        val key = findKey(x, y)
        if (key == null) {
            if (pressedRow >= 0) {
                repeatHandler.removeCallbacks(repeatRunnable)
                pressedRow = -1
                pressedColumn = -1
                invalidate()
            }
            return
        }
        if (key.row != pressedRow || key.column != pressedColumn) {
            repeatHandler.removeCallbacks(repeatRunnable)
            pressedRow = key.row
            pressedColumn = key.column
            if (key.def.action == KeyAction.Backspace) {
                repeatHandler.postDelayed(repeatRunnable, 380L)
            }
            invalidate()
        }
    }

    private fun handleUp(x: Float, y: Float) {
        repeatHandler.removeCallbacks(repeatRunnable)

        if (candidateTouch) {
            if (candidateDragging) {
                val tracker = velocityTracker
                if (tracker != null) {
                    tracker.computeCurrentVelocity(1000, dp(6000f))
                    val velocity = tracker.xVelocity
                    if (abs(velocity) > dp(80f)) {
                        scroller.fling(
                            candidateScroll.toInt(),
                            0,
                            (-velocity).toInt(),
                            0,
                            0,
                            candidateMaxScroll.toInt(),
                            0,
                            0,
                        )
                        postInvalidateOnAnimation()
                    }
                }
                clearPress()
                return
            }
            if (candidateDownIndex >= 0) {
                val item = candidateRects.firstOrNull { it.index == candidateDownIndex }
                if (item != null && item.rect.contains(x, y)) {
                    listener?.onCandidate(state.candidates[item.index])
                }
            }
            clearPress()
            return
        }

        if (pressedStatus) {
            if (statusRect?.contains(x, y) == true) listener?.onStatusClick()
            clearPress()
            return
        }

        val key = pressedKey()
        if (key != null && key.rect.contains(x, y)) {
            performKey(key.def.action)
        }
        clearPress()
    }

    private fun performKey(action: KeyAction) {
        when (action) {
            KeyAction.Symbols -> {
                symbols = true
                symbolPage = 0
                cachedPage = null
                invalidate()
            }

            KeyAction.Letters -> {
                symbols = false
                cachedPage = null
                invalidate()
            }

            KeyAction.SymbolPage -> {
                symbolPage = (symbolPage + 1) % KeyboardLayouts.SYMBOL_PAGE_COUNT
                cachedPage = null
                invalidate()
            }

            else -> listener?.onKey(action)
        }
    }

    private fun clearPress() {
        repeatHandler.removeCallbacks(repeatRunnable)
        pressedRow = -1
        pressedColumn = -1
        pressedCandidate = -1
        pressedStatus = false
        candidateTouch = false
        candidateDragging = false
        candidateDownIndex = -1
        pageSwipeTracking = false
        pageSwipeHandled = false
        velocityTracker?.recycle()
        velocityTracker = null
        invalidate()
    }

    private fun pressedKey(): KeyLayout? {
        if (pressedRow < 0 || pressedColumn < 0) return null
        return rowsLayout.getOrNull(pressedRow)?.getOrNull(pressedColumn)
    }

    private fun findKey(x: Float, y: Float): KeyLayout? {
        for (row in rowsLayout) {
            for (key in row) if (key.rect.contains(x, y)) return key
        }
        return null
    }

    private fun haptic() {
        if (!state.haptics) return
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    override fun onDetachedFromWindow() {
        repeatHandler.removeCallbacks(repeatRunnable)
        scroller.forceFinished(true)
        velocityTracker?.recycle()
        velocityTracker = null
        super.onDetachedFromWindow()
    }

    private data class KeyLayout(
        val def: KeyDef,
        val row: Int,
        val column: Int,
        val rect: RectF,
    )

    private data class CandidateLayout(
        val index: Int,
        val rect: RectF,
        val textTop: Float,
        val label: String,
    )
}
