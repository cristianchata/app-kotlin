package com.example.push

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.R
import com.example.TapLinkApp
import com.example.data.util.DomainValidator
import com.example.ui.components.SpacerH
import com.example.ui.components.SpacerW
import com.example.ui.theme.TapLinkTheme
import kotlinx.coroutines.launch

/**
 * Full-screen incoming-offer alert activity that turns the screen on and displays over the
 * lock screen while [OfferAlertService] loops the ringtone and vibration.
 * Never auto-accepts trips; tapping "Ver oferta en la web" stops the alarm, unlocks if needed,
 * and opens the strictly reconstructed HTTPS offer URL in the browser.
 */
class OfferAlertActivity : ComponentActivity() {

    private var currentViajeId: String = ""
    private var currentTitle: String = ""
    private var currentBody: String = ""
    private var isTest: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureLockScreenBehavior()
        readExtras(intent)

        if (intent?.getBooleanExtra(EXTRA_OPEN_WEB_IMMEDIATELY, false) == true && !isTest) {
            handleOpenOfferInWeb()
            return
        }

        setContent {
            TapLinkTheme(darkTheme = true) {
                val remaining by OfferAlertService.remainingSeconds.collectAsStateWithLifecycle()
                val ringing by OfferAlertService.isRinging.collectAsStateWithLifecycle()

                BackHandler {
                    silenceAndClose()
                }

                OfferAlertFullScreen(
                    viajeId = currentViajeId,
                    title = currentTitle,
                    body = currentBody,
                    isTest = isTest,
                    isRinging = ringing,
                    remainingSeconds = remaining,
                    onOpenWeb = { handleOpenOfferInWeb() },
                    onSilence = { silenceAndClose() },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readExtras(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_WEB_IMMEDIATELY, false) && !isTest) {
            handleOpenOfferInWeb()
        }
    }

    private fun readExtras(intent: Intent?) {
        isTest = intent?.getBooleanExtra(EXTRA_IS_TEST, false) ?: false
        currentViajeId = intent?.getStringExtra(EXTRA_VIAJE_ID).orEmpty()
        currentTitle = intent?.getStringExtra(EXTRA_TITLE)
            ?: getString(if (isTest) R.string.offer_test_title else R.string.offer_default_title)
        currentBody = intent?.getStringExtra(EXTRA_BODY)
            ?: getString(if (isTest) R.string.offer_test_body else R.string.offer_default_body)
    }

    private fun configureLockScreenBehavior() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
    }

    private fun handleOpenOfferInWeb() {
        OfferAlertService.stop(this)
        OfferEventTracker.dismissActiveAlert()
        NotificationHelper.clearOfferNotifications(this)

        if (isTest) {
            finish()
            return
        }

        val launchBrowser = {
            lifecycleScope.launch {
                val app = application as TapLinkApp
                val domain = app.container.repository.getDomain()
                val safeUrl = DomainValidator.buildSafeOfferUrl(
                    domain = domain,
                    type = DomainValidator.OFFER_EVENT_TYPE,
                    viajeId = currentViajeId,
                )
                if (safeUrl != null) {
                    val uri = Uri.parse(safeUrl)
                    val browserIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                        addCategory(Intent.CATEGORY_BROWSABLE)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching { startActivity(browserIntent) }
                }
                finish()
            }
        }

        val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && keyguard.isKeyguardLocked) {
            keyguard.requestDismissKeyguard(
                this,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() {
                        launchBrowser()
                    }

                    override fun onDismissCancelled() {
                        finish()
                    }

                    override fun onDismissError() {
                        launchBrowser()
                    }
                },
            )
        } else {
            launchBrowser()
        }
    }

    private fun silenceAndClose() {
        OfferAlertService.stop(this)
        NotificationHelper.clearOfferNotifications(this)
        finish()
    }

    companion object {
        private const val EXTRA_VIAJE_ID = "extra_viaje_id"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_BODY = "extra_body"
        private const val EXTRA_IS_TEST = "extra_is_test"
        private const val EXTRA_OPEN_WEB_IMMEDIATELY = "extra_open_web_immediately"

        fun createIntent(
            context: Context,
            alert: OfferAlert,
            isTest: Boolean,
            openWebImmediately: Boolean,
        ): Intent {
            return Intent(context, OfferAlertActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP,
                )
                putExtra(EXTRA_VIAJE_ID, alert.viajeId)
                putExtra(EXTRA_TITLE, alert.title)
                putExtra(EXTRA_BODY, alert.body)
                putExtra(EXTRA_IS_TEST, isTest)
                putExtra(EXTRA_OPEN_WEB_IMMEDIATELY, openWebImmediately)
            }
        }
    }
}

@Composable
private fun OfferAlertFullScreen(
    viajeId: String,
    title: String,
    body: String,
    isTest: Boolean,
    isRinging: Boolean,
    remainingSeconds: Int,
    onOpenWeb: () -> Unit,
    onSilence: () -> Unit,
) {
    val accentAmber = Color(0xFFF59E0B)
    val deepBgTop = Color(0xFF062C20)
    val deepBgBottom = Color(0xFF040D0A)

    val pulse = rememberInfiniteTransition(label = "offer_alarm_pulse")
    val ring1 by pulse.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ring1",
    )
    val ring1Alpha by pulse.animateFloat(
        initialValue = 0.50f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ring1_alpha",
    )
    val ring2 by pulse.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.55f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, delayMillis = 350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ring2",
    )
    val ring2Alpha by pulse.animateFloat(
        initialValue = 0.45f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, delayMillis = 350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ring2_alpha",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(deepBgTop, deepBgBottom)))
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top badge + live alarm countdown
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = accentAmber.copy(alpha = 0.18f),
                    contentColor = accentAmber,
                    modifier = Modifier.border(1.dp, accentAmber.copy(alpha = 0.55f), CircleShape),
                ) {
                    Text(
                        text = if (isTest) {
                            stringResource(R.string.offer_test_badge)
                        } else {
                            stringResource(R.string.offer_banner_label, viajeId)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                    )
                }

                if (isRinging && remainingSeconds > 0) {
                    Text(
                        text = stringResource(R.string.offer_countdown_label, remainingSeconds),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFF6EE7B7),
                    )
                }
            }

            // Center pulsing bolt beacon & headline
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Box(
                    modifier = Modifier.size(180.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val baseRadius = size.minDimension * 0.25f
                        drawCircle(
                            color = accentAmber.copy(alpha = ring1Alpha),
                            radius = baseRadius * ring1,
                        )
                        drawCircle(
                            color = accentAmber.copy(alpha = ring2Alpha),
                            radius = baseRadius * ring2,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(92.dp)
                            .clip(CircleShape)
                            .background(accentAmber),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Bolt,
                            contentDescription = null,
                            tint = Color(0xFF1A1200),
                            modifier = Modifier.size(52.dp),
                        )
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.displaySmall,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color(0xFFD1E7DE),
                        textAlign = TextAlign.Center,
                    )
                    if (!isTest) {
                        SpacerH(2.dp)
                        Text(
                            text = stringResource(R.string.offer_manual_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF9EB0A6),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            // Oversized touch-friendly action buttons
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!isTest) {
                    Button(
                        onClick = onOpenWeb,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accentAmber,
                            contentColor = Color(0xFF1A1200),
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(60.dp)
                            .testTag("alarm_open_web_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                        SpacerW(10.dp)
                        Text(
                            text = stringResource(R.string.offer_action_open_web),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }

                OutlinedButton(
                    onClick = onSilence,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = Color.White,
                    ),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        Color.White.copy(alpha = 0.35f),
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("alarm_silence_button"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.NotificationsOff,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        SpacerW(8.dp)
                        Text(
                            text = stringResource(R.string.offer_action_dismiss),
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                }
            }
        }
    }
}
