package com.fahriadison.astral.feature.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralGlassSurface
import com.fahriadison.astral.core.designsystem.AstralGlassTier
import com.fahriadison.astral.core.designsystem.AstralGlassTokens
import com.fahriadison.astral.core.designsystem.AstralPrimaryButton
import com.fahriadison.astral.core.designsystem.AstralSecondaryButton
import com.fahriadison.astral.core.designsystem.AstralShapeTokens
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralSurfaceCard
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.designsystem.LocalAstralVisualStyle
import com.fahriadison.astral.core.model.AstralVisualStyle
import com.fahriadison.astral.core.model.EditableAudioTags
import com.fahriadison.astral.feature.library.TagEditorUiState
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagEditorSheet(
    state: TagEditorUiState,
    onDismiss: () -> Unit,
    onUpdateTags: ((EditableAudioTags) -> EditableAudioTags) -> Unit,
    onSave: () -> Unit,
) {
    if (!state.isOpen) return

    LaunchedEffect(state.savedSuccessfully) {
        if (state.savedSuccessfully) {
            delay(500L)
            onDismiss()
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isLiquid = LocalAstralVisualStyle.current == AstralVisualStyle.LIQUID_GLASS
    val sheetBg = if (isLiquid) AstralGlassTokens.SheetBackdropTint else AstralColors.Surface1
    val accent = MaterialTheme.colorScheme.primary

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = sheetBg,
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
            val headerContent: @Composable () -> Unit = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Edit Audio Tags",
                            style = AstralTypography.TrackTitleLarge,
                        )
                        val sub = state.tags?.codecLabel ?: state.track?.audioSpec?.codec ?: "AUDIO"
                        Text(
                            text = "$sub · TANPA UBAH COVER ART",
                            style = AstralTypography.TechBadgeMono,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (isLiquid) {
                AstralGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(AstralGlassTokens.CapsuleCorner),
                    tier = AstralGlassTier.SheetHeader,
                    contentPadding = PaddingValues(
                        horizontal = AstralSpacing.Md,
                        vertical = AstralSpacing.Sm,
                    ),
                ) {
                    headerContent()
                }
            } else {
                headerContent()
            }

            if (state.isLoading || state.tags == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = accent)
                }
            } else {
                val tags = state.tags
                val fieldsEnabled = !state.isSaving && tags.isWritableFormat

                state.errorMessage?.let { msg ->
                    AstralSurfaceCard(emphasized = false) {
                        Text(
                            text = msg,
                            style = AstralTypography.SubtitleMeta.copy(color = AstralColors.Error),
                        )
                    }
                }

                if (state.savedSuccessfully) {
                    AstralSurfaceCard(emphasized = true) {
                        Text(
                            text = "Tag berhasil disimpan ke file dan pustaka.",
                            style = AstralTypography.SubtitleMeta.copy(color = accent),
                        )
                    }
                }

                OutlinedTextField(
                    value = tags.title,
                    onValueChange = { next -> onUpdateTags { it.copy(title = next) } },
                    label = { Text("Title") },
                    enabled = fieldsEnabled,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = tags.artist,
                    onValueChange = { next -> onUpdateTags { it.copy(artist = next) } },
                    label = { Text("Artist") },
                    enabled = fieldsEnabled,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = tags.album,
                    onValueChange = { next -> onUpdateTags { it.copy(album = next) } },
                    label = { Text("Album") },
                    enabled = fieldsEnabled,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                ) {
                    OutlinedTextField(
                        value = tags.genre,
                        onValueChange = { next -> onUpdateTags { it.copy(genre = next) } },
                        label = { Text("Genre") },
                        enabled = fieldsEnabled,
                        singleLine = true,
                        modifier = Modifier.weight(1.4f),
                    )
                    OutlinedTextField(
                        value = tags.year,
                        onValueChange = { next ->
                            val digits = next.filter { ch -> ch.isDigit() || ch == '-' }.take(10)
                            onUpdateTags { it.copy(year = digits) }
                        },
                        label = { Text("Year") },
                        enabled = fieldsEnabled,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }

                Spacer(modifier = Modifier.height(AstralSpacing.Xs))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                ) {
                    AstralSecondaryButton(
                        text = "Batal",
                        onClick = onDismiss,
                        enabled = !state.isSaving,
                        modifier = Modifier.weight(1f),
                    )
                    AstralPrimaryButton(
                        text = when {
                            state.isSaving -> "Menyimpan..."
                            state.savedSuccessfully -> "Tersimpan"
                            else -> "Simpan"
                        },
                        icon = Icons.Rounded.Check,
                        enabled = fieldsEnabled && tags.title.isNotBlank() && !state.savedSuccessfully,
                        onClick = onSave,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
