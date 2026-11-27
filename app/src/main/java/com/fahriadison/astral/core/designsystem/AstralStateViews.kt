package com.fahriadison.astral.core.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
fun AstralLoadingState(
    title: String,
    detail: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                start = AstralSpacing.Xxl,
                end = AstralSpacing.Xxl,
                top = AstralSpacing.Lg,
                bottom = AstralSpacing.Lg + LocalAstralBottomBarPadding.current,
            ),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(
            color = MaterialTheme.colorScheme.primary,
            trackColor = AstralColors.ScrubberInactive,
            strokeWidth = 2.5.dp,
            modifier = Modifier.size(32.dp),
        )
        Spacer(modifier = Modifier.height(AstralSpacing.Lg))
        Text(
            text = title,
            style = AstralTypography.TrackTitleLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(AstralSpacing.Xs))
        Text(
            text = detail,
            style = AstralTypography.SubtitleMeta,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun AstralEmptyState(
    title: String,
    reason: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Rounded.LibraryMusic,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                start = AstralSpacing.Xxl,
                end = AstralSpacing.Xxl,
                top = AstralSpacing.Lg,
                bottom = AstralSpacing.Lg + LocalAstralBottomBarPadding.current,
            ),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = AstralColors.TextSecondary,
            modifier = Modifier.size(40.dp),
        )
        Spacer(modifier = Modifier.height(AstralSpacing.Lg))
        Text(
            text = title,
            style = AstralTypography.TrackTitleLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(AstralSpacing.Sm))
        Text(
            text = reason,
            style = AstralTypography.SubtitleMeta,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(AstralSpacing.Xl))
        AstralPrimaryButton(
            text = actionLabel,
            onClick = onAction,
        )
        if (secondaryActionLabel != null && onSecondaryAction != null) {
            Spacer(modifier = Modifier.height(AstralSpacing.Sm))
            AstralSecondaryButton(
                text = secondaryActionLabel,
                onClick = onSecondaryAction,
            )
        }
    }
}

@Composable
fun AstralErrorState(
    title: String,
    message: String,
    retryLabel: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                start = AstralSpacing.Xxl,
                end = AstralSpacing.Xxl,
                top = AstralSpacing.Lg,
                bottom = AstralSpacing.Lg + LocalAstralBottomBarPadding.current,
            ),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = AstralColors.Error,
            modifier = Modifier.size(40.dp),
        )
        Spacer(modifier = Modifier.height(AstralSpacing.Lg))
        Text(
            text = title,
            style = AstralTypography.TrackTitleLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(AstralSpacing.Sm))
        Text(
            text = message,
            style = AstralTypography.SubtitleMeta,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(AstralSpacing.Xl))
        AstralPrimaryButton(
            text = retryLabel,
            onClick = onRetry,
        )
    }
}

@Composable
fun AstralPermissionState(
    permanentlyDenied: Boolean,
    onGrantPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    AstralEmptyState(
        title = "Akses audio diperlukan",
        reason = if (permanentlyDenied) {
            "Izin baca audio ditolak permanen. Buka pengaturan aplikasi untuk mengizinkan pemindaian koleksi musik lokal."
        } else {
            "Astral membutuhkan izin baca audio lokal untuk memindai file FLAC, MP3, WAV, dan folder musik di perangkat."
        },
        actionLabel = if (permanentlyDenied) "Buka Pengaturan" else "Izinkan Akses Audio",
        onAction = if (permanentlyDenied) onOpenSettings else onGrantPermission,
        icon = Icons.Rounded.FolderOpen,
        modifier = modifier,
        secondaryActionLabel = secondaryActionLabel,
        onSecondaryAction = onSecondaryAction,
    )
}
