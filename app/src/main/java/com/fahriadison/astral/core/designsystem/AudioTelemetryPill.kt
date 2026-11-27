package com.fahriadison.astral.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.fahriadison.astral.core.model.AudioSpec

@Composable
fun AudioTelemetryPill(
    audioSpec: AudioSpec?,
    modifier: Modifier = Modifier,
    fallbackLabel: String? = null,
    isBitPerfect: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val baseLabel = audioSpec?.formatTelemetryLabel()?.ifBlank { null }
        ?: fallbackLabel?.takeIf { it.isNotBlank() }
        ?: return
    val label = if (isBitPerfect) "Bit-Perfect · $baseLabel" else baseLabel

    val accentTint = androidx.compose.material3.MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(AstralShapeTokens.BadgeCorner)
    val content: @Composable () -> Unit = {
        Surface(
            color = if (isBitPerfect) accentTint.copy(alpha = 0.14f) else AstralColors.Surface2,
            shape = shape,
            border = BorderStroke(
                AstralShapeTokens.HairlineStroke,
                if (isBitPerfect) accentTint.copy(alpha = 0.55f) else AstralColors.BorderSubtle,
            ),
        ) {
            Text(
                text = label,
                style = if (isBitPerfect) {
                    AstralTypography.TechBadgeMono.copy(color = accentTint)
                } else {
                    AstralTypography.TechBadgeMono
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(
                    horizontal = AstralSpacing.Sm,
                    vertical = AstralSpacing.Xs,
                ),
            )
        }
    }

    if (onClick != null) {
        Box(
            modifier = modifier
                .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget)
                .clickable(role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    } else {
        Box(modifier = modifier) {
            content()
        }
    }
}
