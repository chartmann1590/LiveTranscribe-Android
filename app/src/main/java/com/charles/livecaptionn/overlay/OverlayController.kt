package com.charles.livecaptionn.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.charles.livecaptionn.data.SettingsRepository
import com.charles.livecaptionn.settings.CaptionSettings
import com.charles.livecaptionn.speech.RecognitionStatus
import com.charles.livecaptionn.ui.l10n.UiStrings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Returns true when a failure during WindowManager.addView() is a
 * recoverable overlay denial (Crashlytics issue #293: "permission
 * denied for window type 2038") rather than a programming error.
 *
 * [isBadToken] is whether the caught throwable is a
 * WindowManager.BadTokenException; [windowType] is the type of the
 * LayoutParams that was being attached. Only a BadTokenException on
 * TYPE_APPLICATION_OVERLAY (2038) is treated as a denial: the system
 * refusing an overlay window (permission revoked, OEM restriction) is
 * a user-facing condition the service can report, while any other
 * failure indicates a real bug and must be rethrown.
 */
fun isOverlayWindowDenial(
    isBadToken: Boolean,
    windowType: Int?
): Boolean =
    isBadToken && windowType == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

class OverlayController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settingsRepository: SettingsRepository,
    private val onPauseResume: () -> Unit,
    private val onClose: () -> Unit,
    private val onToggleMinimize: () -> Unit,
    private val uiStrings: () -> UiStrings = { UiStrings.EMPTY },
    private val onOverlayAttachFailed: (Throwable) -> Unit = {}
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = context.resources.displayMetrics.density

    private var root: FrameLayout? = null
    private var statusText: TextView? = null
    private var originalContainer: LinearLayout? = null
    private var originalText: TextView? = null
    private var dividerView: View? = null
    private var translatedText: TextView? = null
    private var transcriptText: TextView? = null
    private var body: ScrollView? = null
    private var liveText: TextView? = null
    private var pauseButton: ImageButton? = null
    private var minButton: ImageButton? = null
    private var closeButton: ImageButton? = null
    private var params: WindowManager.LayoutParams? = null

    /** Last committed body we rendered; a change means a sentence landed. */
    private var lastCommittedText: String? = null

    /**
     * A scroll-to-tail is owed but the scroll content hasn't been laid out
     * at its new height yet. The layout-change listener on the content
     * pays this off — posting fullScroll() right after setText() was the
     * old approach, and it regularly ran before the layout pass, scrolling
     * to the *previous* bottom and leaving the newest line clipped.
     */
    private var scrollToTailPending = false
    private var wasMinimized = false
    private var lastBodyTextSizeSp: Float? = null

    fun show(
        initialX: Int,
        initialY: Int,
        widthDp: Int,
        heightDp: Int,
        sizeCustomized: Boolean = false
    ) {
        if (root != null) return
        showInternal(initialX, initialY, widthDp, heightDp, sizeCustomized)
    }

    private fun showInternal(
        initialX: Int,
        initialY: Int,
        savedWidthDp: Int,
        savedHeightDp: Int,
        sizeCustomized: Boolean
    ) {
        // A hand-dragged size wins; the legacy 320x180dp sentinel becomes a
        // screen-relative default instead of clipping its own translation.
        val (screenWidthPx, screenHeightPx) = screenSizePx()
        val size = resolveOverlaySizeDp(
            screenWidthDp = (screenWidthPx / density).roundToInt(),
            screenHeightDp = (screenHeightPx / density).roundToInt(),
            savedWidthDp = savedWidthDp,
            savedHeightDp = savedHeightDp,
            sizeCustomized = sizeCustomized
        )
        val widthPx = (size.widthDp * density).roundToInt()
        val heightPx = (size.heightDp * density).roundToInt()
        val (xPx, yPx) = clampOverlayPositionPx(
            xPx = initialX,
            yPx = initialY,
            overlayWidthPx = widthPx,
            overlayHeightPx = heightPx,
            screenWidthPx = screenWidthPx,
            screenHeightPx = screenHeightPx
        )
        Log.i(
            TAG,
            "show screen=${(screenWidthPx / density).roundToInt()}x" +
                "${(screenHeightPx / density).roundToInt()}dp " +
                "size=${size.widthDp}x${size.heightDp}dp " +
                "saved=${savedWidthDp}x${savedHeightDp}dp customized=$sizeCustomized " +
                "pos=($xPx,$yPx)px"
        )

        val p = WindowManager.LayoutParams(
            widthPx,
            heightPx,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = xPx
            y = yPx
        }
        params = p

        // Root is a FrameLayout so we can place resize handle on top
        val frame = FrameLayout(context)

        // Inner container (vertical layout)
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val bg = GradientDrawable().apply {
                cornerRadius = 28f
                setColor(Color.parseColor("#AA111111"))
            }
            background = bg
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        // Header: status + buttons (also the drag-to-move zone)
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setOnTouchListener(DragTouchListener())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        statusText = TextView(context).apply {
            text = "Status: Idle"
            setTextColor(Color.WHITE)
            textSize = 11f
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        pauseButton = makeButton(android.R.drawable.ic_media_pause, uiStrings()["Pause captioning"]) { onPauseResume() }
        minButton = makeButton(android.R.drawable.arrow_down_float, uiStrings()["Minimize overlay"]) { onToggleMinimize() }
        closeButton = makeButton(android.R.drawable.ic_menu_close_clear_cancel, uiStrings()["Close overlay"]) { onClose() }

        header.addView(statusText)
        header.addView(pauseButton)
        header.addView(minButton)
        header.addView(closeButton)

        // Original speech section (shown when transcribing + translating with showOriginal)
        val origContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, dp(4), 0, dp(2))
            }
        }

        originalText = TextView(context).apply {
            setTextColor(Color.WHITE)
            text = ""
            setLineSpacing(dp(2).toFloat(), 1.05f)
            applyCaptionInsets(topDp = 1, bottomDp = 2)
            textSize = 14f
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        dividerView = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(1)
            ).apply {
                setMargins(0, dp(3), 0, dp(3))
            }
        }

        origContainer.addView(originalText)
        origContainer.addView(dividerView)
        originalContainer = origContainer

        // Translated text / scrolling history (primary caption body)
        translatedText = TextView(context).apply {
            setTextColor(Color.WHITE)
            text = "…"
            setLineSpacing(dp(3).toFloat(), 1.1f)
            // The generous bottom inset keeps the last line clear of the
            // resize handle in the corner when scrolled to the tail —
            // for RTL captions that corner is where the line *starts*.
            applyCaptionInsets(topDp = 2, bottomDp = 18)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        transcriptText = translatedText // alias for update() compatibility

        val scrollContent = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
            addView(translatedText)
        }

        body = ScrollView(context).apply {
            addView(scrollContent)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
            isFillViewport = false
            isVerticalScrollBarEnabled = true
            isScrollbarFadingEnabled = true
        }

        // Pay off an owed scroll-to-tail once the content actually has its
        // new height. This is the reliable moment: setText() only schedules
        // a layout, so anything posted straight after it can still see the
        // old height and stop a line short.
        scrollContent.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (scrollToTailPending && bottom - top != oldBottom - oldTop) {
                scrollContent.post { scrollBodyToTail(consumePending = true) }
            }
        }

        // The viewport can shrink without the captions changing at all: a
        // downloading or error line grows the header and takes the space
        // from the body. If the reader was on the newest caption, keep
        // them there instead of leaving it clipped until the next sentence
        // commits. If they were reading history, leave them alone.
        body?.addOnLayoutChangeListener { view, _, top, _, bottom, _, oldTop, _, oldBottom ->
            val oldHeight = oldBottom - oldTop
            if (bottom - top != oldHeight && oldHeight > 0) {
                val wasAtTail = scrollToTailPending || isOverlayAtTail(
                    scrollYPx = view.scrollY,
                    contentHeightPx = scrollContent.height,
                    viewportHeightPx = oldHeight,
                    tolerancePx = dp(TAIL_TOLERANCE_DP),
                    lastLineTopPx = lastCaptionLineTopPx()
                )
                if (wasAtTail) view.post { scrollBodyToTail(consumePending = true) }
            }
        }

        // Live (in-progress) line: a FIXED-HEIGHT slot under the scrolling
        // body. Its height is reserved whether or not it currently shows
        // text, so the committed body above it never shifts when the live
        // line appears, grows, or clears — the "jumping text" fix.
        liveText = TextView(context).apply {
            setTextColor(Color.WHITE)
            text = ""
            setLineSpacing(dp(3).toFloat(), 1.1f)
            applyCaptionInsets(topDp = 2, bottomDp = 2)
            maxLines = LIVE_LINE_LINES
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.INVISIBLE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        container.addView(header)
        container.addView(origContainer)
        container.addView(body)
        container.addView(liveText)

        frame.addView(container)

        // Resize handle at bottom-right corner
        val handleSize = dp(22)
        val resizeHandle = View(context).apply {
            val bg = GradientDrawable().apply {
                cornerRadius = dp(4).toFloat()
                setColor(Color.parseColor("#88FFFFFF"))
            }
            background = bg
            layoutParams = FrameLayout.LayoutParams(handleSize, handleSize).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                setMargins(0, 0, dp(4), dp(4))
            }
            setOnTouchListener(ResizeTouchListener())
        }
        frame.addView(resizeHandle)

        root = frame
        try {
            wm.addView(frame, p)
        } catch (t: Throwable) {
            root = null
            params = null
            // Only treat an overlay-window denial as a recoverable
            // condition. Any other BadTokenException (or other
            // Throwable) is a real bug and must not be swallowed.
            if (isOverlayWindowDenial(t is WindowManager.BadTokenException, p?.type)) {
                onOverlayAttachFailed(t)
            } else {
                throw t
            }
        }
    }

    fun update(ui: OverlayUiState) {
        val frame = root ?: return
        val container = frame.getChildAt(0) as? LinearLayout ?: return
        val theme = OverlayThemeCatalog.find(ui.themeId)
        val font = OverlayFontCatalog.find(ui.fontId)
        val s = uiStrings()
        // Enforce minimum 0.5 opacity for WCAG AA contrast (text on dark bg)
        val effectiveOpacity = ui.opacity.coerceIn(0.5f, 1.0f)
        (container.background as? GradientDrawable)?.setColor(
            Color.argb((effectiveOpacity * 255).roundToInt(), Color.red(theme.backgroundRgb), Color.green(theme.backgroundRgb), Color.blue(theme.backgroundRgb))
        )
        statusText?.setTextColor(theme.textRgb)
        statusText?.typeface = font.typeface
        statusText?.text = buildString {
            append(s["Status"])
            append(": ")
            append(s[ui.status.displayName])
            val detail = ui.statusDetail?.trim().orEmpty()
            if (detail.isNotEmpty()) {
                append("\n")
                append(detail)
            }
        }
        pauseButton?.contentDescription = if (ui.status == RecognitionStatus.PAUSED) s["Resume captioning"] else s["Pause captioning"]
        minButton?.contentDescription = s["Minimize overlay"]
        closeButton?.contentDescription = s["Close overlay"]

        val textR = Color.red(theme.textRgb)
        val textG = Color.green(theme.textRgb)
        val textB = Color.blue(theme.textRgb)

        val display = computeOverlayTextDisplay(ui)

        // Exactly ONE fixed-height live slot is reserved, chosen by the
        // show-original *setting* rather than by whether text happens to
        // be present this update:
        //   - showOriginal on: the original section is the live line (the
        //     service sets originalText and the live split from the same
        //     partial, so nothing is lost), and it stays reserved while
        //     blank so the first spoken words don't shove the body down.
        //   - showOriginal off: the live slot under the body takes over.
        // Reserving both at once — original visible above, live INVISIBLE
        // but still holding two lines below — is what starved the body
        // down to a sliver at the old default size. Either way the slot's
        // height never changes mid-session, which keeps the PR #258
        // no-jumping-text guarantee intact.
        if (ui.showOriginal) {
            originalText?.typeface = Typeface.create(font.typeface, Typeface.ITALIC)
            originalText?.textSize = display.originalTextSizeSp
            // Stabilized rendering: stable prefix solid, unstable tail
            // dimmed — and a fixed height so the original line growing or
            // shrinking never pushes the caption body around.
            originalText?.text = if (display.showOriginal) {
                spannedStableUnstable(
                    stable = display.originalStableText,
                    unstable = display.originalUnstableText,
                    red = textR, green = textG, blue = textB,
                    stableAlpha = 190, unstableAlpha = 85
                )
            } else {
                ""
            }
            originalText?.let { setFixedLineHeight(it, display.originalTextSizeSp, LIVE_LINE_LINES) }
            dividerView?.setBackgroundColor(Color.argb(45, textR, textG, textB))
            originalContainer?.visibility = if (ui.minimized) View.GONE else View.VISIBLE
            liveText?.visibility = View.GONE
        } else {
            originalContainer?.visibility = View.GONE
            // Live slot: fixed height is ALWAYS reserved (even while
            // INVISIBLE) so nothing reflows when it appears or clears.
            liveText?.typeface = font.typeface
            liveText?.textSize = display.translatedTextSizeSp
            liveText?.let { setFixedLineHeight(it, display.translatedTextSizeSp, LIVE_LINE_LINES) }
            if (display.showLiveLine && !ui.minimized) {
                liveText?.text = spannedStableUnstable(
                    stable = display.liveStableText,
                    unstable = display.liveUnstableText,
                    red = textR, green = textG, blue = textB,
                    stableAlpha = 255, unstableAlpha = 110
                )
                liveText?.visibility = View.VISIBLE
            } else {
                liveText?.visibility = if (ui.minimized) View.GONE else View.INVISIBLE
            }
        }

        translatedText?.setTextColor(theme.textRgb)
        translatedText?.typeface = font.typeface
        // Only touch the body when a sentence actually committed. Partials
        // update several times a second, and re-setting identical text
        // still schedules layout work for nothing.
        val committedChanged = shouldScrollOverlayToTail(lastCommittedText, display.translatedText)
        if (committedChanged) {
            lastCommittedText = display.translatedText
            translatedText?.text = display.translatedText
            scrollToTailPending = true
        }
        // A bigger caption font reflows the whole body, so re-land on the
        // newest line once that layout settles.
        val textSizeChanged = lastBodyTextSizeSp != display.translatedTextSizeSp
        if (textSizeChanged) {
            lastBodyTextSizeSp = display.translatedTextSizeSp
            scrollToTailPending = true
        }
        translatedText?.textSize = display.translatedTextSizeSp
        translatedText?.visibility = View.VISIBLE
        body?.visibility = if (ui.minimized) View.GONE else View.VISIBLE
        // Coming back from minimized, land on the newest caption rather
        // than wherever the scroll view happened to be left.
        val restoredFromMinimized = wasMinimized && !ui.minimized
        if (restoredFromMinimized) scrollToTailPending = true
        wasMinimized = ui.minimized

        pauseButton?.setImageResource(
            if (ui.status == RecognitionStatus.PAUSED) android.R.drawable.ic_media_play
            else android.R.drawable.ic_media_pause
        )
        // New committed line: the newest translation must be visible.
        // Scroll now for the case where the content height doesn't change
        // (the sentence fit on the existing last line), and leave the
        // pending flag set so the content's layout-change listener scrolls
        // again once the new height is real.
        // Deliberately gated on this update's events, not on the pending
        // flag alone: a flag left over from a same-height commit must not
        // yank the body back on every partial while the user reads history.
        if ((committedChanged || restoredFromMinimized || textSizeChanged) && !ui.minimized) {
            body?.post { scrollBodyToTail(consumePending = false) }
        }
    }

    fun hide() {
        root?.let { view ->
            try { wm.removeViewImmediate(view) } catch (_: Throwable) { }
        }
        root = null
        // Must be cleared together with root: DragTouchListener/ResizeTouchListener
        // guard on `params` being non-null before calling wm.updateViewLayout(root, ...),
        // and a touch event queued just before hide() runs would otherwise pass that
        // guard with a stale non-null params while root is already null, crashing
        // with "view must not be null" inside WindowManager.
        params = null
        statusText = null
        originalContainer = null
        originalText = null
        dividerView = null
        translatedText = null
        transcriptText = null
        body = null
        liveText = null
        pauseButton = null
        minButton = null
        closeButton = null
        lastCommittedText = null
        scrollToTailPending = false
        wasMinimized = false
        lastBodyTextSizeSp = null
    }

    // ── Helpers ──

    private fun dp(value: Int): Int = (value * density).roundToInt()

    /**
     * Symmetric start/end insets for caption text, plus first-strong text
     * direction so an Arabic or Hebrew caption aligns to its own start
     * edge instead of inheriting the (left-to-right) layout direction.
     *
     * The caption views used to carry no horizontal padding of their own,
     * which left RTL glyphs sitting against the rounded border under the
     * scroll bar while LTR text looked comfortably inset. Both edges now
     * get the same inset on top of the container's padding.
     */
    private fun TextView.applyCaptionInsets(topDp: Int, bottomDp: Int) {
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        setPaddingRelative(dp(CAPTION_INSET_DP), dp(topDp), dp(CAPTION_INSET_DP), dp(bottomDp))
    }

    /** Current display size in px, rotation included. */
    private fun screenSizePx(): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            if (bounds.width() > 0 && bounds.height() > 0) {
                return bounds.width() to bounds.height()
            }
        }
        val metrics = context.resources.displayMetrics
        return metrics.widthPixels to metrics.heightPixels
    }

    /**
     * Top of the newest caption line in scroll-content coordinates, or
     * null before the caption view has a layout. The tail scroll uses it
     * as a ceiling so a small hand-dragged overlay can't spend its whole
     * viewport on the caption view's bottom inset and clip the line the
     * scroll exists to reveal.
     */
    private fun lastCaptionLineTopPx(): Int? {
        val text = translatedText ?: return null
        val layout = text.layout ?: return null
        if (layout.lineCount == 0) return null
        return text.top + text.paddingTop + layout.getLineTop(layout.lineCount - 1)
    }

    private fun scrollBodyToTail(consumePending: Boolean) {
        val scroll = body ?: return
        val content = scroll.getChildAt(0) ?: return
        if (scroll.height == 0 || content.height == 0) return
        try {
            scroll.scrollTo(
                0,
                overlayTailScrollYPx(content.height, scroll.height, lastCaptionLineTopPx())
            )
        } catch (_: Throwable) {
            // The window can go away between the layout and this post.
        }
        if (consumePending) scrollToTailPending = false
    }

    /**
     * Build text with the stable prefix at [stableAlpha] and the unstable
     * tail at [unstableAlpha] (dimmed), so the reader's eye rests on the part
     * that is no longer changing.
     */
    private fun spannedStableUnstable(
        stable: String,
        unstable: String,
        red: Int, green: Int, blue: Int,
        stableAlpha: Int, unstableAlpha: Int
    ): CharSequence {
        val full = listOf(stable, unstable).filter { it.isNotEmpty() }.joinToString(" ")
        if (full.isEmpty()) return ""
        val builder = SpannableStringBuilder(full)
        val stableLen = stable.length
        if (stableLen > 0) {
            builder.setSpan(
                ForegroundColorSpan(Color.argb(stableAlpha, red, green, blue)),
                0, stableLen, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        if (unstable.isNotEmpty()) {
            val start = if (stableLen > 0) stableLen + 1 else 0
            builder.setSpan(
                ForegroundColorSpan(Color.argb(unstableAlpha, red, green, blue)),
                start, full.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        return builder
    }

    /** Pin [view] to exactly [lines] lines of its current text size. */
    private fun setFixedLineHeight(view: TextView, textSizeSp: Float, lines: Int) {
        val target = (textSizeSp * density * LINE_HEIGHT_FACTOR * lines).roundToInt()
        val lp = view.layoutParams ?: return
        if (lp.height != target) {
            lp.height = target
            view.layoutParams = lp
        }
        view.maxLines = lines
    }

    private fun makeButton(resId: Int, contentDesc: String, onClick: () -> Unit) = ImageButton(context).apply {
        setImageResource(resId)
        contentDescription = contentDesc
        setBackgroundColor(Color.TRANSPARENT)
        setColorFilter(Color.WHITE)
        val size = dp(32)
        layoutParams = LinearLayout.LayoutParams(size, size).apply {
            setMargins(dp(2), 0, dp(2), 0)
        }
        setOnClickListener { onClick() }
    }

    companion object {
        private const val TAG = "OverlayController"

        /** Start/end inset for caption text, on top of the container padding. */
        private const val CAPTION_INSET_DP = 6

        /** How close to the bottom still counts as reading the newest caption. */
        private const val TAIL_TOLERANCE_DP = 12

        /** Lines reserved in the fixed-height live/original slot. */
        private const val LIVE_LINE_LINES = 2

        /** Approx line height as a multiple of text size (matches the 1.1 line spacing + padding). */
        private const val LINE_HEIGHT_FACTOR = 1.35f
    }

    // ── Drag-to-move (touch on header) ──

    private inner class DragTouchListener : View.OnTouchListener {
        private var startX = 0; private var startY = 0
        private var touchX = 0f; private var touchY = 0f

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            val lp = params ?: return false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = lp.x; startY = lp.y
                    touchX = event.rawX; touchY = event.rawY
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val view = root ?: return false
                    lp.x = startX + (event.rawX - touchX).roundToInt()
                    lp.y = startY + (event.rawY - touchY).roundToInt()
                    try { wm.updateViewLayout(view, lp) } catch (_: IllegalArgumentException) { return false }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    scope.launch {
                        settingsRepository.update { it.copy(overlayX = lp.x, overlayY = lp.y) }
                    }
                    return true
                }
            }
            return false
        }
    }

    // ── Resize (touch on bottom-right handle) ──

    private inner class ResizeTouchListener : View.OnTouchListener {
        private var startW = 0; private var startH = 0
        private var touchX = 0f; private var touchY = 0f

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            val lp = params ?: return false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startW = lp.width; startH = lp.height
                    touchX = event.rawX; touchY = event.rawY
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val view = root ?: return false
                    val minW = (CaptionSettings.MIN_OVERLAY_WIDTH_DP * density).roundToInt()
                    val minH = (CaptionSettings.MIN_OVERLAY_HEIGHT_DP * density).roundToInt()
                    lp.width = (startW + (event.rawX - touchX).roundToInt()).coerceAtLeast(minW)
                    lp.height = (startH + (event.rawY - touchY).roundToInt()).coerceAtLeast(minH)
                    try { wm.updateViewLayout(view, lp) } catch (_: IllegalArgumentException) { return false }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val wDp = (lp.width / density).roundToInt()
                    val hDp = (lp.height / density).roundToInt()
                    // From here on this size is the user's choice: it
                    // persists across sessions and process death, and the
                    // screen-relative default never overrides it.
                    scope.launch {
                        settingsRepository.update {
                            it.copy(
                                overlayWidthDp = wDp,
                                overlayHeightDp = hDp,
                                overlaySizeCustomized = true
                            )
                        }
                    }
                    scrollToTailPending = true
                    body?.post { scrollBodyToTail(consumePending = false) }
                    return true
                }
            }
            return false
        }
    }
}
