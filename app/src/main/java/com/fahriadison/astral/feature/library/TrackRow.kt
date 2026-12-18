package com.fahriadison.astral.feature.library

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralIconButton
import com.fahriadison.astral.core.designsystem.AstralPrimaryButton
import com.fahriadison.astral.core.designsystem.AstralSecondaryButton
import com.fahriadison.astral.core.designsystem.AstralShapeTokens
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralSurfaceCard
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.designsystem.AudioTelemetryPill
import com.fahriadison.astral.core.designsystem.LocalAstralGlassCapabilities
import com.fahriadison.astral.core.designsystem.rememberLiquidGlassCapabilities
import com.fahriadison.astral.core.model.Playlist
import com.fahriadison.astral.core.model.Track
import java.util.Locale

@Immutable
data class AstralYtActions(
    val onOpenBrowse: (String) -> Unit,
    val onStartRadio: (Track) -> Unit,
)

val LocalAstralEditTags = staticCompositionLocalOf<((Track) -> Unit)?> { null }
val LocalAstralYtActions = staticCompositionLocalOf<AstralYtActions?> { null }

@Composable
fun TrackSourceBadge(
    track: Track,
    modifier: Modifier = Modifier,
) {
    val label: String
    val containerColor: Color
    val borderColor: Color
    val contentColor: Color
    when {
        track.isYouTubeMusic || track.isOnline -> {
            label = if (track.isYouTubeMusic) "YT ONLINE" else "ONLINE"
            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
            borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            contentColor = MaterialTheme.colorScheme.primary
        }
        else -> {
            label = "LOCAL"
            containerColor = AstralColors.Surface2.copy(alpha = 0.7f)
            borderColor = AstralColors.BorderSubtle
            contentColor = AstralColors.TextSecondary
        }
    }
    SmallTrackBadge(
        label = label,
        containerColor = containerColor,
        borderColor = borderColor,
        contentColor = contentColor,
        modifier = modifier,
    )
}

@Composable
internal fun OnlineStreamingBadge(
    modifier: Modifier = Modifier,
    label: String = "ONLINE",
) {
    SmallTrackBadge(
        label = label,
        containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
        contentColor = MaterialTheme.colorScheme.primary,
        modifier = modifier,
    )
}

@Composable
private fun SmallTrackBadge(
    label: String,
    containerColor: Color,
    borderColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = containerColor,
        shape = RoundedCornerShape(AstralShapeTokens.BadgeCorner),
        border = BorderStroke(AstralShapeTokens.HairlineStroke, borderColor),
    ) {
        Text(
            text = label,
            style = AstralTypography.TechBadgeMono.copy(color = contentColor),
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
        )
    }
}

@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
    isActiveTrack: Boolean = false,
    showTelemetryPill: Boolean = false,
    onMoreClick: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onSwipePlayNext: (() -> Unit)? = null,
    onSwipeAddToQueue: (() -> Unit)? = null,
) {
    val swipeEnabled = onSwipePlayNext != null || onSwipeAddToQueue != null
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val swipeOffsetX = remember(track.id) { Animatable(0f) }
    val thresholdPx = with(density) { 56.dp.toPx() }
    val maxDragPx = with(density) { 84.dp.toPx() }

    Column(modifier = modifier.fillMaxWidth()) {
        val rowModifier = if (swipeEnabled) {
            Modifier
                .fillMaxWidth()
                .pointerInput(track.id, onSwipePlayNext, onSwipeAddToQueue) {
                    var triggeredHaptic = false
                    detectHorizontalDragGestures(
                        onDragStart = { triggeredHaptic = false },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val minAllowed = if (onSwipeAddToQueue != null) -maxDragPx else 0f
                            val maxAllowed = if (onSwipePlayNext != null) maxDragPx else 0f
                            val next = (swipeOffsetX.value + dragAmount).coerceIn(minAllowed, maxAllowed)
                            if (!triggeredHaptic && kotlin.math.abs(next) >= thresholdPx) {
                                triggeredHaptic = true
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            scope.launch { swipeOffsetX.snapTo(next) }
                        },
                        onDragEnd = {
                            val finalOffset = swipeOffsetX.value
                            if (finalOffset >= thresholdPx && onSwipePlayNext != null) {
                                onSwipePlayNext()
                            } else if (finalOffset <= -thresholdPx && onSwipeAddToQueue != null) {
                                onSwipeAddToQueue()
                            }
                            scope.launch { swipeOffsetX.animateTo(0f) }
                        },
                        onDragCancel = {
                            scope.launch { swipeOffsetX.animateTo(0f) }
                        },
                    )
                }
        } else {
            Modifier.fillMaxWidth()
        }

        Box(modifier = rowModifier) {
            if (swipeEnabled && swipeOffsetX.value != 0f) {
                val isRight = swipeOffsetX.value > 0f
                Row(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            if (isRight) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f),
                        )
                        .padding(horizontal = AstralSpacing.ScreenHorizontal),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (isRight) Arrangement.Start else Arrangement.End,
                ) {
                    Icon(
                        imageVector = if (isRight) {
                            Icons.AutoMirrored.Rounded.PlaylistPlay
                        } else {
                            Icons.AutoMirrored.Rounded.PlaylistAdd
                        },
                        contentDescription = null,
                        tint = if (isRight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isRight) "Putar Berikutnya" else "Tambah ke Antrean",
                        style = AstralTypography.SubtitleMeta.copy(
                            color = if (isRight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                        ),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(swipeOffsetX.value.roundToInt(), 0) }
                    .defaultMinSize(minHeight = 62.dp)
                    .clickable(onClick = onClick)
                    .padding(
                        start = AstralSpacing.ScreenHorizontal,
                        end = AstralSpacing.Xs,
                        top = 6.dp,
                        bottom = 6.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
            TrackArtworkThumbnail(
                artworkUri = track.artworkUri,
                contentDescription = "${track.album} cover art",
                modifier = Modifier.size(48.dp),
            )
            Spacer(modifier = Modifier.width(AstralSpacing.Md))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = track.title,
                    style = AstralTypography.TrackTitleList.copy(
                        color = if (isActiveTrack) MaterialTheme.colorScheme.primary else AstralColors.TextPrimary,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
                ) {
                    TrackSourceBadge(track = track)
                    if (track.isVideo) {
                        SmallTrackBadge(
                            label = "Video",
                            containerColor = AstralColors.Surface2.copy(alpha = 0.85f),
                            borderColor = AstralColors.BorderSubtle,
                            contentColor = AstralColors.TextSecondary,
                        )
                    }
                    Text(
                        text = "${track.artist} · ${track.album}",
                        style = AstralTypography.SubtitleMeta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (showTelemetryPill) {
                    Spacer(modifier = Modifier.height(2.dp))
                    AudioTelemetryPill(audioSpec = track.audioSpec)
                }
            }
            Spacer(modifier = Modifier.width(AstralSpacing.Sm))
            Text(
                text = track.formattedDuration(),
                style = AstralTypography.TechBadgeMono,
                maxLines = 1,
            )
            AstralIconButton(
                icon = if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = if (track.isFavorite) {
                    "Hapus ${track.title} dari favorit"
                } else {
                    "Tambah ${track.title} ke favorit"
                },
                tint = if (track.isFavorite) MaterialTheme.colorScheme.primary else AstralColors.TextSecondary,
                onClick = onToggleFavorite,
            )
            if (onRemoveFromPlaylist != null) {
                AstralIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Hapus ${track.title} dari playlist",
                    tint = AstralColors.TextSecondary,
                    onClick = onRemoveFromPlaylist,
                )
            } else if (onMoreClick != null) {
                AstralIconButton(
                    icon = Icons.Rounded.MoreVert,
                    contentDescription = "Opsi lagu ${track.title}",
                    tint = AstralColors.TextSecondary,
                    onClick = onMoreClick,
                )
            }
        }
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = 76.dp, end = AstralSpacing.ScreenHorizontal),
            thickness = AstralShapeTokens.HairlineStroke,
            color = AstralColors.BorderSubtle,
        )
    }
}

@Composable
fun TrackArtworkThumbnail(
    artworkUri: String?,
    contentDescription: String,
    modifier: Modifier = Modifier,
    decodeSizePx: Int = 192,
) {
    val context = LocalContext.current
    val capabilities = LocalAstralGlassCapabilities.current ?: rememberLiquidGlassCapabilities()
    val targetSizePx = if (capabilities.compactMediaDecode) minOf(decodeSizePx, 128) else decodeSizePx
    val imageRequest = remember(context, artworkUri, targetSizePx, capabilities.compactMediaDecode) {
        if (artworkUri.isNullOrBlank()) {
            null
        } else {
            ImageRequest.Builder(context)
                .data(artworkUri)
                .size(targetSizePx)
                .precision(Precision.INEXACT)
                .crossfade(!capabilities.compactMediaDecode)
                .build()
        }
    }
    val shape = RoundedCornerShape(AstralShapeTokens.ArtworkCorner)
    Surface(
        modifier = modifier.clip(shape),
        color = AstralColors.Surface2,
        shape = shape,
        border = BorderStroke(AstralShapeTokens.HairlineStroke, Color(0x26FFFFFF)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AstralColors.Surface2),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = AstralColors.TextSecondary,
                modifier = Modifier.size(20.dp),
            )
            if (imageRequest != null) {
                AsyncImage(
                    model = imageRequest,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackDetailSheet(
    track: Track,
    playlists: List<Playlist>,
    onDismiss: () -> Unit,
    onPlayNow: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: (Long) -> Unit,
    onCreatePlaylistAndAdd: (String) -> Unit,
) {
    var showCreatePlaylist by rememberSaveable { mutableStateOf(false) }
    var newPlaylistName by rememberSaveable { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = AstralColors.Surface1,
        contentColor = AstralColors.TextPrimary,
        shape = RoundedCornerShape(
            topStart = AstralShapeTokens.SheetCorner,
            topEnd = AstralShapeTokens.SheetCorner,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = AstralSpacing.ScreenHorizontal)
                .padding(bottom = AstralSpacing.Xl),
            verticalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
            ) {
                TrackArtworkThumbnail(
                    artworkUri = track.artworkUri,
                    contentDescription = "${track.album} cover art",
                    modifier = Modifier.size(64.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = AstralTypography.TrackTitleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
                    ) {
                        TrackSourceBadge(track = track)
                        Text(
                            text = "${track.artist} · ${track.album}",
                            style = AstralTypography.SubtitleMeta,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            AudioTelemetryPill(audioSpec = track.audioSpec)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
            ) {
                AstralPrimaryButton(
                    text = "Putar",
                    icon = Icons.Rounded.PlayArrow,
                    onClick = {
                        onPlayNow()
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                )
                AstralSecondaryButton(
                    text = "Play Next",
                    icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                    onClick = {
                        onPlayNext()
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
            ) {
                AstralSecondaryButton(
                    text = "Add to Queue",
                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                    onClick = {
                        onAddToQueue()
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                )
                AstralSecondaryButton(
                    text = if (track.isFavorite) "Favorit" else "Tambah Favorit",
                    icon = if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    onClick = onToggleFavorite,
                    modifier = Modifier.weight(1f),
                )
            }

            AstralSurfaceCard(emphasized = true) {
                DetailLine(label = "Duration", value = track.formattedDuration())
                Spacer(modifier = Modifier.height(AstralSpacing.Xs))
                DetailLine(
                    label = "Size",
                    value = if (track.isOnline && track.sizeBytes <= 0L) "Streaming" else formatFileSize(track.sizeBytes),
                )
                if (track.mimeType.isNotBlank()) {
                    Spacer(modifier = Modifier.height(AstralSpacing.Xs))
                    DetailLine(label = "MIME", value = track.mimeType)
                }
                Spacer(modifier = Modifier.height(AstralSpacing.Xs))
                DetailLine(
                    label = if (track.uri.startsWith("astral://")) "Sumber Online" else "Folder",
                    value = track.folderPath,
                )
            }

            val onEditTags = LocalAstralEditTags.current
            if (onEditTags != null && !track.uri.startsWith("astral://")) {
                AstralSecondaryButton(
                    text = "Edit Audio Tags",
                    icon = Icons.Rounded.Edit,
                    onClick = {
                        onDismiss()
                        onEditTags(track)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            val ytActions = LocalAstralYtActions.current
            if (track.isYouTubeMusic && ytActions != null) {
                AstralSecondaryButton(
                    text = "Putar Radio Serupa",
                    icon = Icons.Rounded.Radio,
                    onClick = {
                        onDismiss()
                        ytActions.onStartRadio(track)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                track.artistBrowseId?.takeIf { it.isNotBlank() }?.let { artistId ->
                    AstralSecondaryButton(
                        text = "Halaman Artis",
                        icon = Icons.Rounded.Person,
                        onClick = {
                            onDismiss()
                            ytActions.onOpenBrowse(artistId)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                track.albumBrowseId?.takeIf { it.isNotBlank() }?.let { albumId ->
                    AstralSecondaryButton(
                        text = "Buka Album",
                        icon = Icons.Rounded.Album,
                        onClick = {
                            onDismiss()
                            ytActions.onOpenBrowse(albumId)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (!track.isOnline) {
                AstralSecondaryButton(
                    text = "Playlist Baru",
                    icon = Icons.Rounded.Add,
                    onClick = { showCreatePlaylist = !showCreatePlaylist },
                    modifier = Modifier.fillMaxWidth(),
                )

                if (showCreatePlaylist) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                    ) {
                        OutlinedTextField(
                            value = newPlaylistName,
                            onValueChange = { newPlaylistName = it },
                            label = { Text("Nama playlist") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        AstralPrimaryButton(
                            text = "Simpan",
                            enabled = newPlaylistName.isNotBlank(),
                            onClick = {
                                onCreatePlaylistAndAdd(newPlaylistName)
                                newPlaylistName = ""
                                showCreatePlaylist = false
                                onDismiss()
                            },
                        )
                    }
                }

                if (playlists.isNotEmpty()) {
                    Text(
                        text = "Tambahkan ke playlist",
                        style = AstralTypography.SubtitleMeta,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(AstralSpacing.Xs)) {
                        playlists.forEach { playlist ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget)
                                    .clip(RoundedCornerShape(AstralShapeTokens.ButtonCorner))
                                    .clickable {
                                        onAddToPlaylist(playlist.id)
                                        onDismiss()
                                    }
                                    .padding(horizontal = AstralSpacing.Md),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                        contentDescription = null,
                                        tint = AstralColors.TextSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = playlist.name,
                                        style = AstralTypography.TrackTitleList,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = "${playlist.trackCount} lagu",
                                    style = AstralTypography.TechBadgeMono,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label.uppercase(Locale.US),
            style = AstralTypography.TechBadgeMono,
            modifier = Modifier.width(84.dp),
        )
        Text(
            text = value,
            style = AstralTypography.SubtitleMeta.copy(color = AstralColors.TextPrimary),
            modifier = Modifier.weight(1f),
        )
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.2f MB", mb)
    } else {
        "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    }
}
