package com.fahriadison.astral.core.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fahriadison.astral.core.model.AstralVisualStyle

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
    val isLiquid = LocalAstralVisualStyle.current == AstralVisualStyle.LIQUID_GLASS
    val capabilities = rememberLiquidGlassCapabilities()
    val useLiquidShaders = isLiquid && !capabilities.isLowRam
    val accentTint = MaterialTheme.colorScheme.primary
    val containerColor = when {
        useLiquidShaders -> Color.Transparent
        isLiquid -> AstralGlassTokens.PanelSurface
        emphasized -> AstralColors.Surface2
        else -> AstralColors.Surface1
    }
    val shape = RoundedCornerShape(AstralShapeTokens.SurfaceCorner)
    val baseModifier = modifier
        .clip(shape)
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }
    val border = if (useLiquidShaders) {
        BorderStroke(
            AstralShapeTokens.HairlineStroke,
            astralSpecularRimBrush(emphasized = emphasized, accentTint = accentTint),
        )
    } else {
        BorderStroke(AstralShapeTokens.HairlineStroke, AstralColors.BorderSubtle)
    }

    Surface(
        modifier = baseModifier,
        color = containerColor,
        shape = shape,
        border = border,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .then(
                    if (useLiquidShaders) {
                        Modifier
                            .background(
                                astralFrostedJellyBrush(
                                    tier = if (emphasized) {
                                        AstralGlassTier.SheetHeader
                                    } else {
                                        AstralGlassTier.ElevatedSurface
                                    },
                                    accentTint = accentTint,
                                ),
                            )
                            .background(astralTopSheenBrush(accentTint))
                    } else {
                        Modifier
                    },
                )
                .padding(contentPadding),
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
                fontWeight = FontWeight.Medium,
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
    val capabilities = rememberLiquidGlassCapabilities()
    val interactionSource = remember { MutableInteractionSource() }
    val scale = if (capabilities.isLowRam) {
        1f
    } else {
        val pressed by interactionSource.collectIsPressedAsState()
        val animatedScale by animateFloatAsState(
            targetValue = if (pressed && enabled) 0.88f else 1f,
            animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
            label = "icon_press_scale",
        )
        animatedScale
    }

    IconButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        modifier = modifier
            .defaultMinSize(
                minWidth = AstralSpacing.MinTouchTarget,
                minHeight = AstralSpacing.MinTouchTarget,
            )
            .let { base ->
                if (capabilities.isLowRam) {
                    base
                } else {
                    base.graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                }
            },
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
    val pillShape = RoundedCornerShape(AstralShapeTokens.ChipPillCorner)
    val textColor = if (selected) MaterialTheme.colorScheme.primary else AstralColors.TextSecondary

    // Keep 48dp touch height and 20dp pill ripple bounds without heavy bordered chip boxes.
    Box(
        modifier = modifier
            .defaultMinSize(
                minWidth = AstralSpacing.MinTouchTarget,
                minHeight = AstralSpacing.MinTouchTarget,
            )
            .clip(pillShape)
            .clickable(
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(horizontal = AstralSpacing.Md, vertical = AstralSpacing.Xs),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = label,
                style = AstralTypography.SubtitleMeta.copy(
                    color = textColor,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                ),
                maxLines = 1,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Box(
                modifier = Modifier
                    .width(20.dp)
                    .height(2.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent),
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
    containerColor: Color? = null,
    showTopDivider: Boolean = true,
) {
    val isLiquid = LocalAstralVisualStyle.current == AstralVisualStyle.LIQUID_GLASS
    val resolvedColor = containerColor ?: if (isLiquid) {
        AstralGlassTokens.DockFallbackTint
    } else {
        AstralColors.Surface1
    }
    val dividerColor = if (isLiquid) AstralGlassTokens.SpecularMid else AstralColors.BorderSubtle
    val primaryAccent = MaterialTheme.colorScheme.primary

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = resolvedColor,
        shadowElevation = 0.dp,
    ) {
        Column {
            if (showTopDivider) {
                HorizontalDivider(
                    thickness = AstralShapeTokens.HairlineStroke,
                    color = dividerColor,
                )
            }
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
                    val tint = if (selected) primaryAccent else AstralColors.TextSecondary
                    val pillShape = RoundedCornerShape(
                        if (isLiquid) AstralShapeTokens.ButtonCorner else AstralShapeTokens.BadgeCorner,
                    )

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
                                .clip(pillShape)
                                .then(
                                    when {
                                        selected && isLiquid -> Modifier
                                            .background(primaryAccent.copy(alpha = 0.22f))
                                            .border(
                                                width = AstralShapeTokens.HairlineStroke,
                                                brush = astralSpecularRimBrush(
                                                    emphasized = true,
                                                    accentTint = primaryAccent,
                                                ),
                                                shape = pillShape,
                                            )
                                        selected -> Modifier.background(primaryAccent.copy(alpha = 0.14f))
                                        else -> Modifier
                                    },
                                )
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
                            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
