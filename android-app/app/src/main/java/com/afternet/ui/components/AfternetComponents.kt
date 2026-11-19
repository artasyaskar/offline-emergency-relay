package com.afternet.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apartment
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Emergency
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Support
import androidx.compose.material.icons.outlined.Water
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.afternet.transport.LinkState
import com.afternet.transport.PeerLink
import com.afternet.ui.theme.AfternetPalette
import com.afternet.ui.theme.AfternetTheme
import com.afternet.ui.theme.SemanticTone
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Restrained 3D-inspired layered surface card.
 * Uses a subtle top-edge inner highlight, crisp 1dp structural border, and controlled elevation
 * so information feels tactile and calm rather than flat or neon.
 */
@Composable
fun AfternetSurfaceCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    tone: SemanticTone? = null,
    elevation: Dp = 2.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = AfternetTheme.colors
    val shape = RoundedCornerShape(16.dp)
    val backgroundColor = tone?.container ?: colors.surfaceRaised
    val borderColor = tone?.border ?: colors.surfaceBorder
    val highlightColor = if (colors.isDark) {
        colors.surfaceTopHighlight.copy(alpha = 0.45f)
    } else {
        colors.surfaceTopHighlight.copy(alpha = 0.90f)
    }

    val clickableMod = if (onClick != null) {
        Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = androidx.compose.material3.ripple(),
            role = Role.Button,
            onClick = onClick,
        )
    } else {
        Modifier
    }

    Surface(
        modifier = modifier
            .shadow(
                elevation = if (colors.isDark) elevation * 1.5f else elevation,
                shape = shape,
                ambientColor = AfternetPalette.DeepNavy.copy(alpha = 0.14f),
                spotColor = AfternetPalette.DeepNavy.copy(alpha = 0.16f),
            )
            .clip(shape)
            .then(clickableMod),
        shape = shape,
        color = backgroundColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawLine(
                        color = highlightColor,
                        start = Offset(16.dp.toPx(), 1f),
                        end = Offset(size.width - 16.dp.toPx(), 1f),
                        strokeWidth = 1.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
                .padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

/**
 * Deep Navy command panel used sparingly at top of Home and Onboarding to establish brand anchor
 * and high-contrast readiness clarity.
 */
@Composable
fun AfternetHeroPanel(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = AfternetTheme.colors
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 6.dp,
                shape = shape,
                ambientColor = AfternetPalette.DeepNavy.copy(alpha = 0.25f),
                spotColor = AfternetPalette.DeepNavy.copy(alpha = 0.30f),
            )
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(colors.heroStart, colors.heroEnd),
                ),
            )
            .border(1.dp, AfternetPalette.DeepNavyRim.copy(alpha = 0.6f), shape)
            .drawBehind {
                drawLine(
                    color = AfternetPalette.SoftMint.copy(alpha = 0.35f),
                    start = Offset(20.dp.toPx(), 1.5f),
                    end = Offset(size.width - 20.dp.toPx(), 1.5f),
                    strokeWidth = 1.5.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
            .padding(contentPadding),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

/**
 * Tactile primary SOS action control.
 * Reserves Emergency Red (#D9485F) strictly for genuine emergency report initiation.
 */
@Composable
fun TactileSosButton(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(18.dp)
    val bgBrush = if (enabled) {
        Brush.verticalGradient(
            colors = listOf(
                AfternetPalette.EmergencyRed,
                AfternetPalette.EmergencyRedDeep,
            ),
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                AfternetTheme.colors.disabled.accent,
                AfternetTheme.colors.disabled.accent,
            ),
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .shadow(
                elevation = if (enabled) 6.dp else 0.dp,
                shape = shape,
                ambientColor = AfternetPalette.EmergencyRedDeep.copy(alpha = 0.32f),
                spotColor = AfternetPalette.EmergencyRedDeep.copy(alpha = 0.36f),
            )
            .clip(shape)
            .background(bgBrush)
            .border(1.dp, Color.White.copy(alpha = 0.22f), shape)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .drawBehind {
                if (enabled) {
                    drawLine(
                        color = Color.White.copy(alpha = 0.32f),
                        start = Offset(20.dp.toPx(), 1.5f),
                        end = Offset(size.width - 20.dp.toPx(), 1.5f),
                        strokeWidth = 1.5.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            }
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.18f))
                    .border(1.dp, Color.White.copy(alpha = 0.30f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Emergency,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.90f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun StatusPill(
    label: String,
    tone: SemanticTone,
    modifier: Modifier = Modifier,
    leadingDot: Boolean = true,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(100.dp))
            .background(tone.container)
            .border(1.dp, tone.border, RoundedCornerShape(100.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (leadingDot) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(tone.accent),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tone.onContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = AfternetTheme.colors.textPrimary,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = AfternetTheme.colors.textSecondary,
                )
            }
        }
        if (action != null) {
            Spacer(modifier = Modifier.width(8.dp))
            action()
        }
    }
}

@Composable
fun MetricTile(
    value: String,
    label: String,
    tone: SemanticTone,
    modifier: Modifier = Modifier,
) {
    AfternetSurfaceCard(
        modifier = modifier,
        contentPadding = PaddingValues(12.dp),
        elevation = 1.dp,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(tone.accent),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = AfternetTheme.colors.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = value,
            style = MaterialTheme.typography.headlineMedium,
            color = AfternetTheme.colors.textPrimary,
            maxLines = 1,
        )
    }
}

@Composable
fun EmptyStatePanel(
    title: String,
    body: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    val colors = AfternetTheme.colors
    AfternetSurfaceCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(20.dp),
        elevation = 1.dp,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(colors.info.container)
                .border(1.dp, colors.info.border, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.info.accent,
                modifier = Modifier.size(22.dp),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = colors.textPrimary,
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
        )
        if (action != null) {
            Spacer(modifier = Modifier.height(4.dp))
            action()
        }
    }
}

/**
 * Architectural node visualizer displaying ONLY real observed peer links.
 * Never fabricates dots or simulated coverage rings. Respects OS reduced-motion preferences.
 */
@Composable
fun PeerNodeVisualizer(
    isScanning: Boolean,
    activeLinks: List<PeerLink>,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = AfternetTheme.reducedMotion
    val established = remember(activeLinks) {
        activeLinks.filter { it.state == LinkState.ESTABLISHED }
    }
    val handshaking = remember(activeLinks) {
        activeLinks.filter {
            it.state == LinkState.CONNECTING ||
                it.state == LinkState.CONNECTED ||
                it.state == LinkState.HANDSHAKING
        }
    }

    val pulse = if (isScanning && !reducedMotion) {
        val transition = rememberInfiniteTransition(label = "peer_scan_pulse")
        val progress by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2800, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "ring_expand",
        )
        progress
    } else {
        0f
    }

    val summaryDesc = when {
        established.isNotEmpty() -> "${established.size} nearby AFTERNET peer connected"
        handshaking.isNotEmpty() -> "${handshaking.size} nearby peer connecting"
        isScanning -> "Scanning for nearby AFTERNET devices, none connected yet"
        else -> "Nearby discovery paused"
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(148.dp)
            .semantics { contentDescription = summaryDesc },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(144.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxR = size.minDimension / 2f - 8.dp.toPx()

            // Concentric architectural rings
            listOf(0.45f, 0.72f, 1.0f).forEach { factor ->
                drawCircle(
                    color = AfternetPalette.SoftMint.copy(alpha = if (isScanning) 0.24f else 0.14f),
                    radius = maxR * factor,
                    center = center,
                    style = Stroke(width = 1.dp.toPx()),
                )
            }

            // Subtle scanning pulse (respects reduced motion)
            if (isScanning && !reducedMotion) {
                val pulseR = maxR * (0.28f + 0.72f * pulse)
                drawCircle(
                    color = AfternetPalette.SoftMint.copy(alpha = (1f - pulse) * 0.42f),
                    radius = pulseR,
                    center = center,
                    style = Stroke(width = 2.dp.toPx()),
                )
            }

            // Real established peer nodes on middle orbit
            established.forEachIndexed { idx, _ ->
                val angle = (-PI / 2.0) + (2.0 * PI * idx / established.size.coerceAtLeast(1))
                val r = maxR * 0.72f
                val nodeCenter = Offset(
                    x = center.x + (r * cos(angle)).toFloat(),
                    y = center.y + (r * sin(angle)).toFloat(),
                )
                drawLine(
                    color = AfternetPalette.SoftMint.copy(alpha = 0.65f),
                    start = center,
                    end = nodeCenter,
                    strokeWidth = 1.5.dp.toPx(),
                )
                drawCircle(
                    color = AfternetPalette.SoftMint.copy(alpha = 0.25f),
                    radius = 12.dp.toPx(),
                    center = nodeCenter,
                )
                drawCircle(
                    color = AfternetPalette.SoftMint,
                    radius = 6.dp.toPx(),
                    center = nodeCenter,
                )
            }

            // Real connecting/handshaking nodes on outer orbit
            handshaking.forEachIndexed { idx, _ ->
                val angle = (PI / 4.0) + (2.0 * PI * idx / handshaking.size.coerceAtLeast(1))
                val r = maxR * 0.96f
                val nodeCenter = Offset(
                    x = center.x + (r * cos(angle)).toFloat(),
                    y = center.y + (r * sin(angle)).toFloat(),
                )
                drawCircle(
                    color = AfternetPalette.WarningAmber,
                    radius = 5.dp.toPx(),
                    center = nodeCenter,
                )
            }

            // Local device center medallion
            drawCircle(
                color = if (isScanning) AfternetPalette.DeepTeal else AfternetPalette.DeepNavyHigh,
                radius = 16.dp.toPx(),
                center = center,
            )
            drawCircle(
                color = AfternetPalette.SoftMint,
                radius = 16.dp.toPx(),
                center = center,
                style = Stroke(width = 1.5.dp.toPx()),
            )
            drawCircle(
                color = Color.White,
                radius = 5.dp.toPx(),
                center = center,
            )
        }
    }
}

fun categoryIcon(protocolCategory: String): ImageVector = when (protocolCategory) {
    "MEDICAL" -> Icons.Outlined.MedicalServices
    "FIRE" -> Icons.Outlined.LocalFireDepartment
    "RESCUE" -> Icons.Outlined.Support
    "FLOOD" -> Icons.Outlined.Water
    "VIOLENCE", "SECURITY" -> Icons.Outlined.Security
    "INFRASTRUCTURE", "STRUCTURAL", "UTILITIES" -> Icons.Outlined.Apartment
    else -> Icons.Outlined.ReportProblem
}

@Composable
fun HonestNoticeBanner(
    title: String,
    body: String,
    tone: SemanticTone,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Outlined.Info,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(tone.container)
            .border(1.dp, tone.border, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tone.accent,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(20.dp),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = tone.onContainer,
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = tone.onContainer.copy(alpha = 0.92f),
            )
        }
    }
}

@Composable
fun SavedConfirmationBanner(
    message: String,
    modifier: Modifier = Modifier,
) {
    HonestNoticeBanner(
        title = message,
        body = "Saved safely in local storage. Emergency services have not been contacted automatically.",
        tone = AfternetTheme.colors.success,
        icon = Icons.Outlined.CheckCircle,
        modifier = modifier,
    )
}
