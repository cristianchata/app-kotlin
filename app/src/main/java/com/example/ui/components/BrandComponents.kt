package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.data.util.DomainValidator

/**
 * Custom geometric TapLink Reparto pin-and-bolt mark matching the adaptive launcher icon.
 */
@Composable
fun TapLinkBrandMark(
    size: Dp = 44.dp,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(R.string.cd_brand_logo)
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.28f))
            .background(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFF065F46), Color(0xFF042F2E)),
                ),
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(size * 0.14f)) {
            val w = this.size.width
            val h = this.size.height

            val pinPath = Path().apply {
                moveTo(w * 0.50f, h * 0.04f)
                cubicTo(w * 0.24f, h * 0.04f, w * 0.06f, h * 0.23f, w * 0.06f, h * 0.45f)
                cubicTo(w * 0.06f, h * 0.72f, w * 0.50f, h * 0.98f, w * 0.50f, h * 0.98f)
                cubicTo(w * 0.50f, h * 0.98f, w * 0.94f, h * 0.72f, w * 0.94f, h * 0.45f)
                cubicTo(w * 0.94f, h * 0.23f, w * 0.76f, h * 0.04f, w * 0.50f, h * 0.04f)
                close()
            }
            drawPath(path = pinPath, color = Color.White)

            drawCircle(
                color = Color(0xFF065F46),
                radius = w * 0.24f,
                center = Offset(w * 0.50f, h * 0.43f),
            )

            val boltPath = Path().apply {
                moveTo(w * 0.39f, h * 0.48f)
                lineTo(w * 0.54f, h * 0.29f)
                lineTo(w * 0.51f, h * 0.41f)
                lineTo(w * 0.62f, h * 0.41f)
                lineTo(w * 0.47f, h * 0.59f)
                lineTo(w * 0.50f, h * 0.48f)
                close()
            }
            drawPath(path = boltPath, color = Color(0xFF34D399))
        }
    }
}

@Composable
fun LiveSignalDot(
    color: Color,
    isPulsing: Boolean,
    size: Dp = 10.dp,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "signal_pulse")
    val scale by transition.animateFloat(
        initialValue = 1f,
        targetValue = if (isPulsing) 2.2f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulse_scale",
    )
    val alpha by transition.animateFloat(
        initialValue = if (isPulsing) 0.55f else 0f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulse_alpha",
    )

    Box(
        modifier = modifier.size(size * 2.2f),
        contentAlignment = Alignment.Center,
    ) {
        if (isPulsing) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    color = color.copy(alpha = alpha),
                    radius = (size.toPx() / 2f) * scale,
                )
            }
        }
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(color),
        )
    }
}

@Composable
fun StatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
        )
    }
}

@Composable
fun ServerDomainChip(
    domain: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp)
            .testTag("server_config_chip"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Dns,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = domain,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Icon(
            imageVector = Icons.Outlined.Edit,
            contentDescription = stringResource(R.string.cd_server_settings),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
fun ServerConfigDialog(
    currentDomain: String,
    isLoggedIn: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Boolean,
) {
    var domainInput by remember(currentDomain) { mutableStateOf(currentDomain) }
    var validationError by remember { mutableStateOf<String?>(null) }
    val normalizedPreview = DomainValidator.normalizeAndValidate(domainInput)
    val invalidMsg = stringResource(R.string.error_invalid_domain)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.server_dialog_title),
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.server_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = domainInput,
                    onValueChange = {
                        domainInput = it
                        validationError = null
                    },
                    label = { Text(stringResource(R.string.server_dialog_field_label)) },
                    singleLine = true,
                    isError = validationError != null,
                    supportingText = {
                        val err = validationError
                        if (err != null) {
                            Text(err)
                        } else if (normalizedPreview != null) {
                            Text(
                                text = stringResource(R.string.server_dialog_preview, normalizedPreview),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("server_domain_input"),
                )
                if (isLoggedIn) {
                    Text(
                        text = stringResource(R.string.server_dialog_warning_logout),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                TextButton(
                    onClick = {
                        domainInput = BuildConfig.DEFAULT_COURIER_DOMAIN
                        validationError = null
                    },
                    modifier = Modifier.testTag("server_reset_default_button"),
                ) {
                    Text(stringResource(R.string.server_dialog_reset))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (!onSave(domainInput)) {
                        validationError = invalidMsg
                    }
                },
                modifier = Modifier.testTag("server_save_button"),
            ) {
                Text(stringResource(R.string.server_dialog_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("server_cancel_button"),
            ) {
                Text(stringResource(R.string.dashboard_cancel))
            }
        },
    )
}

@Composable
fun SpacerH(height: Dp) = Spacer(modifier = Modifier.height(height))

@Composable
fun SpacerW(width: Dp) = Spacer(modifier = Modifier.width(width))
