package com.fahriadison.astral.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class AstralNavDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector = icon,
)

@Composable
fun AstralSurfaceCard(
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(AstralSpacing.Lg),
    content: @Composable ColumnScope.() -> Unit,
) {
    val containerColor = if (emphasized) AstralColors.Surface2 else AstralColors.Surface1
    val shape = RoundedCornerShape(AstralShapeTokens.SurfaceCorner)
    val baseModifier = modifier
        .clip(shape)
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }

    Surface(
        modifier = baseModifier,
        color = containerColor,
        shape = shape,
        border = BorderStroke(AstralShapeTokens.HairlineStroke, AstralColors.BorderSubtle),
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            content = content,
        )
    }
}

@Composable
fun AstralPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
        shape = RoundedCornerShape(AstralShapeTokens.ButtonCorner),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            disabledContainerColor = AstralColors.Surface2,
            disabledContentColor = AstralColors.TextSecondary,
        ),
        contentPadding = PaddingValues(
            horizontal = AstralSpacing.Lg,
            vertical = AstralSpacing.Md,
        ),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(AstralSpacing.Sm))
        }
        Text(
            text = text,
            style = AstralTypography.TrackTitleList.copy(
                color = if (enabled) MaterialTheme.colorScheme.onPrimary else AstralColors.TextSecondary,
                fontWeight = FontWeight.SemiBold,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun AstralSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
        shape = RoundedCornerShape(AstralShapeTokens.ButtonCorner),
        border = BorderStroke(AstralShapeTokens.HairlineStroke, AstralColors.BorderSubtle),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = AstralColors.Surface1,
            contentColor = AstralColors.TextPrimary,
            disabledContentColor = AstralColors.TextSecondary,
        ),
        contentPadding = PaddingValues(
            horizontal = AstralSpacing.Lg,
            vertical = AstralSpacing.Md,
        ),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(AstralSpacing.Sm))
        }
        Text(
            text = text,
            style = AstralTypography.TrackTitleList.copy(
                color = if (enabled) AstralColors.TextPrimary else AstralColors.TextSecondary,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun AstralIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = AstralColors.TextPrimary,
    enabled: Boolean = true,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.defaultMinSize(
            minWidth = AstralSpacing.MinTouchTarget,
            minHeight = AstralSpacing.MinTouchTarget,
        ),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else AstralColors.TextSecondary,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
fun AstralFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(AstralShapeTokens.BadgeCorner)
    val bgColor = if (selected) AstralColors.Surface2 else AstralColors.Surface1
    val textColor = if (selected) MaterialTheme.colorScheme.primary else AstralColors.TextSecondary
    val borderColor = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else AstralColors.BorderSubtle

    // Wrap compact chip inside a 48dp touch target so dense filter strips remain thumb-friendly.
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget)
            .clickable(
                role = Role.Tab,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            color = bgColor,
            shape = shape,
            border = BorderStroke(AstralShapeTokens.HairlineStroke, borderColor),
        ) {
            Text(
                text = label,
                style = AstralTypography.SubtitleMeta.copy(
                    color = textColor,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                ),
                maxLines = 1,
                modifier = Modifier.padding(
                    horizontal = AstralSpacing.Md,
                    vertical = AstralSpacing.Sm,
                ),
            )
        }
    }
}

@Composable
fun AstralBottomNav(
    destinations: List<AstralNavDestination>,
    currentRoute: String?,
    onNavigate: (AstralNavDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = AstralColors.Surface1,
        shadowElevation = 0.dp,
    ) {
        Column {
            HorizontalDivider(
                thickness = AstralShapeTokens.HairlineStroke,
                color = AstralColors.BorderSubtle,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .selectableGroup()
                    .padding(horizontal = AstralSpacing.Sm, vertical = AstralSpacing.Xs),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                destinations.forEach { destination ->
                    val selected = currentRoute == destination.route
                    val tint = if (selected) MaterialTheme.colorScheme.primary else AstralColors.TextSecondary

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 56.dp)
                            .clip(RoundedCornerShape(AstralShapeTokens.ButtonCorner))
                            .selectable(
                                selected = selected,
                                onClick = { onNavigate(destination) },
                                role = Role.Tab,
                            )
                            .padding(vertical = AstralSpacing.Xs),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(AstralShapeTokens.BadgeCorner))
                                .background(if (selected) AstralColors.Surface2 else Color.Transparent)
                                .padding(horizontal = AstralSpacing.Md, vertical = AstralSpacing.Xs),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (selected) destination.selectedIcon else destination.icon,
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = destination.label,
                            color = tint,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
