package com.jarvis.assistant.service

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import com.jarvis.assistant.data.AvatarId
import com.jarvis.assistant.data.DebugLogger
import com.jarvis.assistant.ui.orb.OrbState
import kotlin.math.abs

/**
 * Manages:
 * 1) Draggable side-docking floating avatar button (Cat/Rooster/Duck/Rural animal) with adjustable opacity.
 * 2) Animated visual mouse pointer + click ripple that visibly glides and clicks when the agent acts.
 */
class FloatingOverlayManager(
    private val context: Context,
    private val onBubbleTap: () -> Unit,
    private val onBubbleLongPress: () -> Unit
) {

    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var bubbleView: FloatingAvatarView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var pointerView: PointerOverlayView? = null
    private var pointerParams: WindowManager.LayoutParams? = null

    private var currentAvatar: AvatarId = AvatarId.GINGER_CAT
    private var currentState: OrbState = OrbState.STANDBY
    private var currentOpacity: Float = 0.88f

    fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(context)

    fun showBubble(avatar: AvatarId, opacity: Float) {
        currentAvatar = avatar
        currentOpacity = opacity.coerceIn(0.20f, 1.0f)
        mainHandler.post {
            if (!canDrawOverlays()) return@post
            if (bubbleView != null) {
                bubbleView?.updateAppearance(currentAvatar, currentState, currentOpacity)
                return@post
            }

            val density = context.resources.displayMetrics.density
            val sizePx = (62 * density).toInt()
            val screenW = context.resources.displayMetrics.widthPixels
            val screenH = context.resources.displayMetrics.heightPixels

            val params = WindowManager.LayoutParams(
                sizePx,
                sizePx,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = screenW - sizePx - (10 * density).toInt()
                y = (screenH * 0.42f).toInt()
            }

            val view = FloatingAvatarView(context).apply {
                updateAppearance(currentAvatar, currentState, currentOpacity)
            }

            attachDragAndTap(view, params, screenW, screenH, sizePx, density)

            runCatching {
                wm.addView(view, params)
                bubbleView = view
                bubbleParams = params
                DebugLogger.i("OVERLAY", "Floating avatar shown")
            }.onFailure {
                DebugLogger.e("OVERLAY", "Add bubble failed: ${it.message}")
            }
        }
    }

    fun hideBubble() {
        mainHandler.post {
            bubbleView?.let { v ->
                runCatching { wm.removeView(v) }
            }
            bubbleView = null
            bubbleParams = null
        }
    }

    fun updateState(state: OrbState) {
        currentState = state
        mainHandler.post {
            bubbleView?.updateAppearance(currentAvatar, currentState, currentOpacity)
        }
    }

    fun updateAvatar(avatar: AvatarId) {
        currentAvatar = avatar
        mainHandler.post {
            bubbleView?.updateAppearance(currentAvatar, currentState, currentOpacity)
        }
    }

    fun updateOpacity(opacity: Float) {
        currentOpacity = opacity.coerceIn(0.20f, 1.0f)
        mainHandler.post {
            bubbleView?.updateAppearance(currentAvatar, currentState, currentOpacity)
        }
    }

    /** Shows an animated cursor gliding to (x, y) and pulsing a click ring. */
    fun showPointerClick(x: Int, y: Int) {
        mainHandler.post {
            if (!canDrawOverlays()) return@post
            val density = context.resources.displayMetrics.density
            val pSize = (56 * density).toInt()
            val half = pSize / 2

            if (pointerView == null) {
                val pParams = WindowManager.LayoutParams(
                    pSize,
                    pSize,
                    overlayWindowType(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    this.x = (x - half).coerceAtLeast(0)
                    this.y = (y - half).coerceAtLeast(0)
                }
                val pView = PointerOverlayView(context)
                runCatching {
                    wm.addView(pView, pParams)
                    pointerView = pView
                    pointerParams = pParams
                }
            } else {
                val pParams = pointerParams ?: return@post
                val pView = pointerView ?: return@post
                val startX = pParams.x
                val startY = pParams.y
                val targetX = (x - half).coerceAtLeast(0)
                val targetY = (y - half).coerceAtLeast(0)

                ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 220L
                    interpolator = DecelerateInterpolator()
                    addUpdateListener { anim ->
                        val f = anim.animatedValue as Float
                        pParams.x = (startX + (targetX - startX) * f).toInt()
                        pParams.y = (startY + (targetY - startY) * f).toInt()
                        runCatching { wm.updateViewLayout(pView, pParams) }
                    }
                    start()
                }
            }

            pointerView?.triggerClickRipple()
            mainHandler.removeCallbacks(hidePointerRunnable)
            mainHandler.postDelayed(hidePointerRunnable, 1300L)
        }
    }

    private val hidePointerRunnable = Runnable {
        pointerView?.let { v -> runCatching { wm.removeView(v) } }
        pointerView = null
        pointerParams = null
    }

    private fun attachDragAndTap(
        view: View,
        params: WindowManager.LayoutParams,
        screenW: Int,
        screenH: Int,
        sizePx: Int,
        density: Float
    ) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var downTime = 0L
        var moved = false
        var longPressFired = false

        val longPressRunnable = Runnable {
            if (!moved) {
                longPressFired = true
                onBubbleLongPress()
            }
        }

        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    downTime = System.currentTimeMillis()
                    moved = false
                    longPressFired = false
                    mainHandler.postDelayed(longPressRunnable, 550L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) {
                        moved = true
                        mainHandler.removeCallbacks(longPressRunnable)
                    }
                    params.x = (initialX + dx).coerceIn(0, screenW - sizePx)
                    params.y = (initialY + dy).coerceIn((24 * density).toInt(), screenH - sizePx - (24 * density).toInt())
                    runCatching { wm.updateViewLayout(view, params) }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    if (!moved && !longPressFired && System.currentTimeMillis() - downTime < 450L) {
                        onBubbleTap()
                    } else if (moved) {
                        // Snap smoothly to nearest screen edge (left or right side dock)
                        val margin = (8 * density).toInt()
                        val targetX = if (params.x + sizePx / 2 < screenW / 2) margin else (screenW - sizePx - margin)
                        val startX = params.x
                        ValueAnimator.ofInt(startX, targetX).apply {
                            duration = 200L
                            interpolator = DecelerateInterpolator()
                            addUpdateListener { anim ->
                                params.x = anim.animatedValue as Int
                                runCatching { wm.updateViewLayout(view, params) }
                            }
                            start()
                        }
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    /** Compact vector-drawn rural animal floating badge with state-reactive neon ring. */
    private class FloatingAvatarView(context: Context) : View(context) {
        private var avatar: AvatarId = AvatarId.GINGER_CAT
        private var state: OrbState = OrbState.STANDBY
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val earPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#111827") }
        private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        fun updateAppearance(av: AvatarId, st: OrbState, opacity: Float) {
            avatar = av
            state = st
            alpha = opacity
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val r = minOf(width, height) * 0.44f

            // Background circle
            bgPaint.color = Color.parseColor("#0D1526")
            canvas.drawCircle(cx, cy, r, bgPaint)

            // State ring
            ringPaint.strokeWidth = r * 0.13f
            ringPaint.color = when (state) {
                OrbState.STANDBY -> Color.parseColor("#38BDF8")
                OrbState.LISTENING -> Color.parseColor("#2DD4BF")
                OrbState.THINKING -> Color.parseColor("#F59E0B")
                OrbState.SPEAKING -> Color.parseColor("#A855F7")
            }
            canvas.drawCircle(cx, cy, r * 0.94f, ringPaint)

            // Draw cute mini avatar head
            val faceColor = when (avatar) {
                AvatarId.GINGER_CAT -> "#F97316"
                AvatarId.WHITE_CAT -> "#F8FAFC"
                AvatarId.TUXEDO_CAT -> "#1E293B"
                AvatarId.CALICO_CAT -> "#FEF3C7"
                AvatarId.ROOSTER -> "#FFFBEB"
                AvatarId.DUCK -> "#FACC15"
                AvatarId.PARROT -> "#22C55E"
                AvatarId.COW -> "#F1F5F9"
                AvatarId.GOAT -> "#E2E8F0"
                AvatarId.RABBIT -> "#FCE7F3"
                AvatarId.DOG -> "#D97706"
                AvatarId.ORB -> "#38BDF8"
            }
            facePaint.color = Color.parseColor(faceColor)

            if (avatar == AvatarId.ORB) {
                canvas.drawCircle(cx, cy, r * 0.45f, facePaint)
                accentPaint.color = Color.WHITE
                canvas.drawCircle(cx - r * 0.12f, cy - r * 0.12f, r * 0.14f, accentPaint)
                return
            }

            // Ears or comb
            earPaint.color = facePaint.color
            if (avatar == AvatarId.ROOSTER) {
                accentPaint.color = Color.parseColor("#EF4444")
                canvas.drawCircle(cx, cy - r * 0.56f, r * 0.18f, accentPaint)
                canvas.drawCircle(cx - r * 0.14f, cy - r * 0.50f, r * 0.14f, accentPaint)
                canvas.drawCircle(cx + r * 0.14f, cy - r * 0.50f, r * 0.14f, accentPaint)
            } else if (avatar.group == "cat" || avatar == AvatarId.RABBIT || avatar == AvatarId.DOG || avatar == AvatarId.GOAT || avatar == AvatarId.COW) {
                val earPath = Path().apply {
                    moveTo(cx - r * 0.48f, cy - r * 0.15f)
                    lineTo(cx - r * 0.38f, cy - r * 0.65f)
                    lineTo(cx - r * 0.10f, cy - r * 0.35f)
                    close()
                    moveTo(cx + r * 0.48f, cy - r * 0.15f)
                    lineTo(cx + r * 0.38f, cy - r * 0.65f)
                    lineTo(cx + r * 0.10f, cy - r * 0.35f)
                    close()
                }
                canvas.drawPath(earPath, earPaint)
            }

            // Head
            canvas.drawCircle(cx, cy + r * 0.04f, r * 0.50f, facePaint)

            // Eyes
            val eyeColor = if (avatar == AvatarId.TUXEDO_CAT) Color.parseColor("#FDE047") else Color.parseColor("#111827")
            eyePaint.color = eyeColor
            canvas.drawCircle(cx - r * 0.18f, cy - r * 0.02f, r * 0.085f, eyePaint)
            canvas.drawCircle(cx + r * 0.18f, cy - r * 0.02f, r * 0.085f, eyePaint)

            // Nose / Beak
            accentPaint.color = if (avatar.group == "bird") Color.parseColor("#F59E0B") else Color.parseColor("#FB7185")
            canvas.drawCircle(cx, cy + r * 0.16f, r * 0.09f, accentPaint)
        }
    }

    /** Sleek glowing mouse cursor + expanding click ripple. */
    private class PointerOverlayView(context: Context) : View(context) {
        private var rippleProgress = 0f
        private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.parseColor("#2DD4BF")
            strokeWidth = 5f
        }
        private val cursorFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFFFFF")
            style = Paint.Style.FILL
        }
        private val cursorStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0EA5E9")
            style = Paint.Style.STROKE
            strokeWidth = 3.5f
        }

        fun triggerClickRipple() {
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 420L
                addUpdateListener { anim ->
                    rippleProgress = anim.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f

            // Expanding click ripple
            if (rippleProgress > 0f && rippleProgress < 1f) {
                ripplePaint.alpha = ((1f - rippleProgress) * 230).toInt()
                canvas.drawCircle(cx, cy, width * 0.15f + rippleProgress * width * 0.34f, ripplePaint)
            }

            // Crisp pointer arrow with tip at exact center (cx, cy)
            val s = width * 0.34f
            val path = Path().apply {
                moveTo(cx, cy)
                lineTo(cx, cy + s)
                lineTo(cx + s * 0.30f, cy + s * 0.72f)
                lineTo(cx + s * 0.68f, cy + s * 0.72f)
                close()
            }
            canvas.drawPath(path, cursorFill)
            canvas.drawPath(path, cursorStroke)
        }
    }

    companion object {
        @Volatile
        var activeInstance: FloatingOverlayManager? = null
    }
}
