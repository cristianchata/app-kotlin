package com.example.push

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.R
import com.example.TapLinkApp
import com.example.data.util.DomainValidator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Manages the optional floating pop-up card displayed over other apps and right after unlocking
 * the device while an offer alert is active. Strictly gated by [Settings.canDrawOverlays] and
 * the user's explicit opt-in preference.
 *
 * Works both alongside [OfferAlertService] and in standalone fallback mode when Android blocks
 * starting a foreground media-playback service from the background.
 */
object OfferOverlayManager {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var overlayView: View? = null
    private var countdownView: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var currentContext: Context? = null
    private var autoDismissRunnable: Runnable? = null

    fun canDrawOverlays(context: Context): Boolean {
        return Settings.canDrawOverlays(context)
    }

    fun show(
        context: Context,
        alert: OfferAlert,
        isTest: Boolean,
        remainingSeconds: Int,
        autoDismissSeconds: Int? = null,
        onOpenWeb: () -> Unit,
        onSilence: () -> Unit,
        onAttachResult: ((attached: Boolean, errorDetail: String?) -> Unit)? = null,
    ) {
        val appContext = context.applicationContext
        if (!canDrawOverlays(appContext)) {
            onAttachResult?.invoke(false, "Sin permiso de superposición")
            return
        }

        val runnable = Runnable {
            dismissInternal()
            val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val params = buildLayoutParams(appContext)
            val view = buildOverlayCard(
                context = appContext,
                alert = alert,
                isTest = isTest,
                remainingSeconds = remainingSeconds,
                windowManager = windowManager,
                params = params,
                onOpenWeb = onOpenWeb,
                onSilence = onSilence,
            )

            val result = runCatching {
                windowManager.addView(view, params)
                overlayView = view
                layoutParams = params
                currentContext = appContext
            }

            if (result.isSuccess) {
                if (autoDismissSeconds != null && autoDismissSeconds > 0) {
                    scheduleAutoDismiss(appContext, autoDismissSeconds)
                }
                onAttachResult?.invoke(true, null)
            } else {
                val err = result.exceptionOrNull()
                val detail = "${err?.javaClass?.simpleName ?: "Error"}: ${err?.message ?: "addView rechazado"}"
                countdownView = null
                onAttachResult?.invoke(false, detail)
            }
        }

        if (Looper.myLooper() == Looper.getMainLooper()) {
            runnable.run()
        } else {
            mainHandler.post(runnable)
        }
    }

    /**
     * Displays a self-contained floating offer pop-up without requiring [OfferAlertService] to
     * be running. Used when Android 12+ restricts launching a foreground service from background.
     */
    fun showStandaloneFallback(
        context: Context,
        alert: OfferAlert,
        durationSeconds: Int = 45,
        onAttachResult: ((attached: Boolean, errorDetail: String?) -> Unit)? = null,
    ) {
        val appContext = context.applicationContext
        show(
            context = appContext,
            alert = alert,
            isTest = false,
            remainingSeconds = durationSeconds,
            autoDismissSeconds = durationSeconds,
            onOpenWeb = {
                dismiss(appContext)
                OfferEventTracker.dismissActiveAlert()
                NotificationHelper.clearOfferNotifications(appContext)
                openSafeOfferUrl(appContext, alert.viajeId)
            },
            onSilence = {
                dismiss(appContext)
                NotificationHelper.clearOfferNotifications(appContext)
            },
            onAttachResult = onAttachResult,
        )
    }

    fun openSafeOfferUrl(context: Context, viajeId: String) {
        val appContext = context.applicationContext
        ioScope.launch {
            val app = appContext as? TapLinkApp ?: return@launch
            val domain = app.container.repository.getDomain()
            val safeUrl = DomainValidator.buildSafeOfferUrl(
                domain = domain,
                type = DomainValidator.OFFER_EVENT_TYPE,
                viajeId = viajeId,
            ) ?: return@launch
            val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { appContext.startActivity(browserIntent) }
        }
    }

    fun updateCountdown(context: Context, remainingSeconds: Int) {
        val appContext = context.applicationContext
        mainHandler.post {
            val tv = countdownView ?: return@post
            if (remainingSeconds > 0) {
                tv.visibility = View.VISIBLE
                tv.text = appContext.getString(R.string.offer_countdown_label, remainingSeconds)
            } else {
                tv.visibility = View.GONE
            }
        }
    }

    fun dismiss(context: Context? = null) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            dismissInternal()
        } else {
            mainHandler.post { dismissInternal() }
        }
    }

    private fun scheduleAutoDismiss(appContext: Context, durationSeconds: Int) {
        autoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        var remaining = durationSeconds
        val tick = object : Runnable {
            override fun run() {
                if (overlayView == null) return
                remaining--
                if (remaining <= 0) {
                    dismissInternal()
                    return
                }
                countdownView?.let { tv ->
                    tv.visibility = View.VISIBLE
                    tv.text = appContext.getString(R.string.offer_countdown_label, remaining)
                }
                mainHandler.postDelayed(this, 1_000L)
            }
        }
        autoDismissRunnable = tick
        mainHandler.postDelayed(tick, 1_000L)
    }

    private fun dismissInternal() {
        autoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        autoDismissRunnable = null

        val view = overlayView ?: return
        val ctx = currentContext
        if (ctx != null) {
            runCatching {
                val windowManager = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                windowManager.removeViewImmediate(view)
            }
        }
        overlayView = null
        countdownView = null
        layoutParams = null
        currentContext = null
    }

    private fun buildLayoutParams(context: Context): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val horizontalPaddingPx = dp(context, 16)
        val screenWidth = context.resources.displayMetrics.widthPixels
        val maxCardWidth = dp(context, 440)
        val targetWidth = (screenWidth - horizontalPaddingPx * 2).coerceAtMost(maxCardWidth)

        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON

        return WindowManager.LayoutParams(
            targetWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            flags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(context, 76)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildOverlayCard(
        context: Context,
        alert: OfferAlert,
        isTest: Boolean,
        remainingSeconds: Int,
        windowManager: WindowManager,
        params: WindowManager.LayoutParams,
        onOpenWeb: () -> Unit,
        onSilence: () -> Unit,
    ): View {
        val amber = Color.parseColor("#F59E0B")
        val darkCard = Color.parseColor("#081C15")
        val darkBadgeBg = Color.parseColor("#33F59E0B")
        val mint = Color.parseColor("#6EE7B7")
        val bodyColor = Color.parseColor("#D1E7DE")
        val handleColor = Color.parseColor("#4DFFFFFF")
        val darkText = Color.parseColor("#1A1200")
        val outlineStroke = Color.parseColor("#59FFFFFF")

        val root = FrameLayout(context)

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(context, 20).toFloat()
                setColor(darkCard)
                setStroke(dp(context, 2), amber)
            }
            elevation = dp(context, 14).toFloat()
            setPadding(dp(context, 18), dp(context, 10), dp(context, 18), dp(context, 16))
        }

        // Subtle drag handle so the courier can move the floating card vertically
        val dragHandleContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(context, 4), 0, dp(context, 8))
        }
        val dragPill = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(context, 3).toFloat()
                setColor(handleColor)
            }
        }
        dragHandleContainer.addView(
            dragPill,
            LinearLayout.LayoutParams(dp(context, 42), dp(context, 4)),
        )
        card.addView(
            dragHandleContainer,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )

        // Header row: Amber badge + Close button (48dp touch target)
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val badgeColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        val badge = TextView(context).apply {
            text = if (isTest) {
                context.getString(R.string.offer_overlay_test_badge)
            } else {
                context.getString(R.string.offer_banner_label, alert.viajeId)
            }
            setTextColor(amber)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(context, 10), dp(context, 4), dp(context, 10), dp(context, 4))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(context, 99).toFloat()
                setColor(darkBadgeBg)
                setStroke(dp(context, 1), Color.parseColor("#8CF59E0B"))
            }
        }
        badgeColumn.addView(
            badge,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )

        val countdown = TextView(context).apply {
            text = context.getString(R.string.offer_countdown_label, remainingSeconds)
            setTextColor(mint)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(context, 2), dp(context, 6), 0, 0)
            visibility = if (remainingSeconds > 0) View.VISIBLE else View.GONE
        }
        countdownView = countdown
        badgeColumn.addView(countdown)

        headerRow.addView(
            badgeColumn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )

        val closeButton = TextView(context).apply {
            text = "✕"
            contentDescription = context.getString(R.string.offer_overlay_close_cd)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.CENTER
            minWidth = dp(context, 48)
            minHeight = dp(context, 48)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#1FFFFFFF"))
            }
            setOnClickListener { onSilence() }
        }
        headerRow.addView(
            closeButton,
            LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)),
        )
        card.addView(headerRow)

        // Allow vertical dragging from the top handle area
        var initialY = 0
        var initialTouchY = 0f
        val dragListener = View.OnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialY = params.y
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val maxY = (context.resources.displayMetrics.heightPixels - dp(context, 220)).coerceAtLeast(0)
                    params.y = (initialY + (event.rawY - initialTouchY).toInt()).coerceIn(dp(context, 24), maxY)
                    runCatching { windowManager.updateViewLayout(root, params) }
                    true
                }
                else -> false
            }
        }
        dragHandleContainer.setOnTouchListener(dragListener)

        // Hero content row: vivid lightning badge + title & body
        val contentRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(context, 10), 0, dp(context, 12))
        }

        val badgeIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_offer_alert_badge)
            contentDescription = context.getString(R.string.offer_default_title)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        val iconLp = LinearLayout.LayoutParams(dp(context, 54), dp(context, 54)).apply {
            marginEnd = dp(context, 14)
        }
        contentRow.addView(badgeIcon, iconLp)

        val textColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        val titleText = TextView(context).apply {
            text = alert.title.ifBlank { context.getString(R.string.offer_default_title) }
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        textColumn.addView(titleText)

        val bodyText = TextView(context).apply {
            text = alert.body.ifBlank { context.getString(R.string.offer_default_body) }
            setTextColor(bodyColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(context, 3), 0, 0)
        }
        textColumn.addView(bodyText)

        if (!isTest) {
            val manualHint = TextView(context).apply {
                text = context.getString(R.string.offer_manual_note)
                setTextColor(Color.parseColor("#9EB0A6"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setPadding(0, dp(context, 4), 0, 0)
            }
            textColumn.addView(manualHint)
        }

        contentRow.addView(
            textColumn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        card.addView(contentRow)

        // Action buttons row (48dp+ min height)
        val actionsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        if (!isTest) {
            val openButton = Button(context).apply {
                text = context.getString(R.string.offer_action_open_web)
                isAllCaps = false
                setTextColor(darkText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.DEFAULT_BOLD
                minHeight = dp(context, 48)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(context, 14).toFloat()
                    setColor(amber)
                }
                ContextCompat.getDrawable(context, R.drawable.ic_action_accept_web)?.mutate()?.let { icon ->
                    icon.setTint(darkText)
                    val iconSize = dp(context, 18)
                    icon.setBounds(0, 0, iconSize, iconSize)
                    setCompoundDrawablesRelative(icon, null, null, null)
                    compoundDrawablePadding = dp(context, 6)
                }
                setPadding(dp(context, 14), 0, dp(context, 14), 0)
                setOnClickListener { onOpenWeb() }
            }
            val openLp = LinearLayout.LayoutParams(0, dp(context, 48), 1.45f).apply {
                marginEnd = dp(context, 8)
            }
            actionsRow.addView(openButton, openLp)
        }

        val silenceButton = Button(context).apply {
            text = context.getString(
                if (isTest) R.string.offer_overlay_close_test else R.string.offer_action_silence,
            )
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            minHeight = dp(context, 48)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(context, 12).toFloat()
                setColor(Color.TRANSPARENT)
                setStroke(dp(context, 1), outlineStroke)
            }
            setPadding(dp(context, 12), 0, dp(context, 12), 0)
            setOnClickListener { onSilence() }
        }
        actionsRow.addView(
            silenceButton,
            LinearLayout.LayoutParams(0, dp(context, 48), 1f),
        )
        card.addView(actionsRow)

        root.addView(
            card,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        return root
    }

    private fun dp(context: Context, value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics,
        ).toInt()
    }
}
