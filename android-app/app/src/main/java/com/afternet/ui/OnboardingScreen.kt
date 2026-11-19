package com.afternet.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.material.icons.outlined.OfflinePin
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.afternet.R
import com.afternet.ui.components.AfternetHeroPanel
import com.afternet.ui.components.AfternetSurfaceCard
import com.afternet.ui.components.StatusPill
import com.afternet.ui.theme.AfternetPalette
import com.afternet.ui.theme.AfternetTheme
import com.afternet.ui.theme.SemanticTone

/**
 * Calm, honest first-launch introduction.
 * Does not require an online account and does not request permissions prematurely.
 */
@Composable
fun OnboardingScreen(
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AfternetTheme.colors

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.surfaceCanvas),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AfternetHeroPanel {
                StatusPill(
                    label = stringResource(R.string.onboarding_badge),
                    tone = SemanticTone(
                        accent = AfternetPalette.SoftMint,
                        container = AfternetPalette.SoftMint.copy(alpha = 0.14f),
                        onContainer = AfternetPalette.SoftMint,
                        border = AfternetPalette.SoftMint.copy(alpha = 0.32f),
                    ),
                )
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.displaySmall,
                    color = colors.heroOnSurface,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = stringResource(R.string.onboarding_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.heroAccent,
                )
                Text(
                    text = stringResource(R.string.onboarding_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.heroSecondary,
                )
            }

            OnboardingPointCard(
                icon = Icons.Outlined.OfflinePin,
                title = stringResource(R.string.onboarding_point_local_title),
                body = stringResource(R.string.onboarding_point_local_body),
                tone = colors.success,
            )
            OnboardingPointCard(
                icon = Icons.Outlined.Devices,
                title = stringResource(R.string.onboarding_point_peers_title),
                body = stringResource(R.string.onboarding_point_peers_body),
                tone = colors.info,
            )
            OnboardingPointCard(
                icon = Icons.Outlined.Bluetooth,
                title = stringResource(R.string.onboarding_point_permissions_title),
                body = stringResource(R.string.onboarding_point_permissions_body),
                tone = colors.info,
            )
            OnboardingPointCard(
                icon = Icons.Outlined.GppMaybe,
                title = stringResource(R.string.onboarding_point_limits_title),
                body = stringResource(R.string.onboarding_point_limits_body),
                tone = colors.warning,
            )

            Spacer(modifier = Modifier.height(4.dp))

            Button(
                onClick = onContinue,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 54.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AfternetPalette.DeepTeal,
                    contentColor = Color.White,
                ),
            ) {
                Text(
                    text = stringResource(R.string.onboarding_continue),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun OnboardingPointCard(
    icon: ImageVector,
    title: String,
    body: String,
    tone: SemanticTone,
) {
    val colors = AfternetTheme.colors
    AfternetSurfaceCard(contentPadding = PaddingValues(14.dp), elevation = 1.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(tone.container)
                    .border(1.dp, tone.border, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tone.accent,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
            }
        }
    }
}
