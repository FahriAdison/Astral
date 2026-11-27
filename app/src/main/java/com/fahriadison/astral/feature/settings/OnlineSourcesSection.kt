package com.fahriadison.astral.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralFilterChip
import com.fahriadison.astral.core.designsystem.AstralIconButton
import com.fahriadison.astral.core.designsystem.AstralSecondaryButton
import com.fahriadison.astral.core.designsystem.AstralShapeTokens
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.model.ConnectionHealth
import com.fahriadison.astral.core.model.OnlineServerConfig
import com.fahriadison.astral.core.model.OnlineServerType
import com.fahriadison.astral.core.model.OnlineServerUiItem
import kotlinx.coroutines.launch

@Composable
fun OnlineSourcesSection(
    servers: List<OnlineServerUiItem>,
    isSyncing: Boolean,
    syncError: String?,
    onAddClick: () -> Unit,
    onSyncAll: () -> Unit,
    onTestServer: (String) -> Unit,
    onToggleEnabled: (String, Boolean) -> Unit,
    onEditServer: (OnlineServerConfig) -> Unit,
    onRemoveServer: (String) -> Unit,
) {
    val hasEnabled = servers.any { it.config.enabled }

    Column(verticalArrangement = Arrangement.spacedBy(AstralSpacing.Sm)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
        ) {
            Icon(
                imageVector = Icons.Rounded.Dns,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Server Musik Jarak Jauh",
                    style = AstralTypography.TrackTitleList,
                )
                Text(
                    text = "Navidrome, Subsonic, atau Jellyfin dengan cache offline lokal.",
                    style = AstralTypography.SubtitleMeta,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
        ) {
            AstralSecondaryButton(
                text = "Tambah Server",
                icon = Icons.Rounded.Add,
                onClick = onAddClick,
                modifier = Modifier.weight(1f),
            )
            AstralSecondaryButton(
                text = if (isSyncing) "Sinkron..." else "Sinkronkan",
                icon = Icons.Rounded.Sync,
                enabled = hasEnabled && !isSyncing,
                onClick = onSyncAll,
                modifier = Modifier.weight(1f),
            )
        }

        if (!syncError.isNullOrBlank()) {
            Text(
                text = syncError,
                style = AstralTypography.SubtitleMeta,
                color = AstralColors.Error,
            )
        }

        if (servers.isEmpty()) {
            Text(
                text = "Belum ada server terhubung. Kredensial disimpan terenkripsi dengan Android KeyStore AES-GCM.",
                style = AstralTypography.SubtitleMeta,
            )
        } else {
            servers.forEach { item ->
                HorizontalDivider(
                    thickness = AstralShapeTokens.HairlineStroke,
                    color = AstralColors.BorderSubtle,
                )
                OnlineServerRow(
                    item = item,
                    onTest = { onTestServer(item.config.id) },
                    onToggleEnabled = { enabled -> onToggleEnabled(item.config.id, enabled) },
                    onEdit = { onEditServer(item.config) },
                    onRemove = { onRemoveServer(item.config.id) },
                )
            }
        }
    }
}

@Composable
private fun OnlineServerRow(
    item: OnlineServerUiItem,
    onTest: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    val healthLabel = when (item.health) {
        ConnectionHealth.CONNECTED -> "TERHUBUNG"
        ConnectionHealth.CHECKING -> "MENGUJI..."
        ConnectionHealth.ERROR -> "GAGAL"
        ConnectionHealth.UNKNOWN -> if (item.config.enabled) "SIAP" else "NONAKTIF"
    }
    val healthColor = when (item.health) {
        ConnectionHealth.CONNECTED -> MaterialTheme.colorScheme.primary
        ConnectionHealth.CHECKING -> AstralColors.TextPrimary
        ConnectionHealth.ERROR -> AstralColors.Error
        ConnectionHealth.UNKNOWN -> AstralColors.TextSecondary
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = AstralSpacing.Xs),
        verticalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = AstralSpacing.Sm),
            ) {
                Text(
                    text = item.config.name,
                    style = AstralTypography.TrackTitleList,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${item.config.type.label} · ${item.config.baseUrl}",
                    style = AstralTypography.SubtitleMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Switch(
                checked = item.config.enabled,
                onCheckedChange = onToggleEnabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                    uncheckedThumbColor = AstralColors.TextSecondary,
                    uncheckedTrackColor = AstralColors.Surface2,
                    uncheckedBorderColor = AstralColors.BorderSubtle,
                ),
            )
        }

        Text(
            text = "$healthLabel · ${item.cachedTrackCount} trek · ${item.statusMessage}",
            style = AstralTypography.TechBadgeMono,
            color = healthColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
        ) {
            TextButton(
                onClick = onTest,
                enabled = item.health != ConnectionHealth.CHECKING,
                contentPadding = PaddingValues(horizontal = AstralSpacing.Sm),
                modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
            ) {
                Text("Test", style = AstralTypography.SubtitleMeta, color = MaterialTheme.colorScheme.primary)
            }
            TextButton(
                onClick = onEdit,
                contentPadding = PaddingValues(horizontal = AstralSpacing.Sm),
                modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
            ) {
                Text("Edit", style = AstralTypography.SubtitleMeta, color = AstralColors.TextPrimary)
            }
            TextButton(
                onClick = onRemove,
                contentPadding = PaddingValues(horizontal = AstralSpacing.Sm),
                modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
            ) {
                Text("Hapus", style = AstralTypography.SubtitleMeta, color = AstralColors.Error)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnlineServerEditorDialog(
    existing: OnlineServerConfig?,
    onDismiss: () -> Unit,
    onTestConnection: suspend (OnlineServerType, String, String, String) -> Result<String>,
    onSaveServer: suspend (String?, OnlineServerType, String, String, String, String) -> Result<OnlineServerConfig>,
) {
    val scope = rememberCoroutineScope()
    var typeName by rememberSaveable(existing?.id) {
        mutableStateOf((existing?.type ?: OnlineServerType.SUBSONIC).name)
    }
    var name by rememberSaveable(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var baseUrl by rememberSaveable(existing?.id) { mutableStateOf(existing?.baseUrl.orEmpty()) }
    var username by rememberSaveable(existing?.id) { mutableStateOf(existing?.username.orEmpty()) }
    var password by rememberSaveable(existing?.id) { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }

    var isBusy by rememberSaveable { mutableStateOf(false) }
    var feedbackOk by rememberSaveable { mutableStateOf<String?>(null) }
    var feedbackErr by rememberSaveable { mutableStateOf<String?>(null) }

    val selectedType = OnlineServerType.entries.firstOrNull { it.name == typeName }
        ?: OnlineServerType.SUBSONIC

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        containerColor = AstralColors.Surface1,
        titleContentColor = AstralColors.TextPrimary,
        textContentColor = AstralColors.TextPrimary,
        title = {
            Text(
                text = if (existing == null) "Tambah Server Online" else "Edit Server Online",
                style = AstralTypography.TrackTitleLarge,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                ) {
                    OnlineServerType.entries.forEach { option ->
                        AstralFilterChip(
                            label = option.label,
                            selected = selectedType == option,
                            onClick = { typeName = option.name },
                        )
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nama (opsional)") },
                    placeholder = { Text("Server Rumah") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = {
                        baseUrl = it
                        feedbackOk = null
                        feedbackErr = null
                    },
                    label = { Text("URL Server") },
                    placeholder = {
                        Text(
                            text = if (selectedType == OnlineServerType.SUBSONIC) {
                                "https://navidrome.example.com"
                            } else {
                                "https://jellyfin.example.com atau http://nas.local:8096"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = username,
                    onValueChange = {
                        username = it
                        feedbackOk = null
                        feedbackErr = null
                    },
                    label = { Text("Username") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        feedbackOk = null
                        feedbackErr = null
                    },
                    label = {
                        Text(
                            if (existing != null) "Password (kosongkan jika tidak berubah)" else "Password",
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (showPassword) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        AstralIconButton(
                            icon = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (showPassword) "Sembunyikan password" else "Tampilkan password",
                            onClick = { showPassword = !showPassword },
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                if (isBusy) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                    ) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp),
                        )
                        Text("Menghubungi server...", style = AstralTypography.SubtitleMeta)
                    }
                }
                feedbackOk?.let { msg ->
                    Text(
                        text = msg,
                        style = AstralTypography.SubtitleMeta,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                feedbackErr?.let { err ->
                    Text(
                        text = err,
                        style = AstralTypography.SubtitleMeta,
                        color = AstralColors.Error,
                    )
                }

                Spacer(modifier = Modifier.height(AstralSpacing.Xs))
                AstralSecondaryButton(
                    text = "Uji Koneksi",
                    enabled = !isBusy && baseUrl.isNotBlank() && username.isNotBlank(),
                    onClick = {
                        if (existing != null && password.isBlank()) {
                            feedbackOk = null
                            feedbackErr = "Masukkan password untuk menguji draft ini, atau tekan Test di daftar server."
                            return@AstralSecondaryButton
                        }
                        scope.launch {
                            isBusy = true
                            feedbackOk = null
                            feedbackErr = null
                            onTestConnection(selectedType, baseUrl, username, password)
                                .onSuccess { msg -> feedbackOk = msg }
                                .onFailure { err -> feedbackErr = err.message ?: "Koneksi gagal" }
                            isBusy = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isBusy && baseUrl.isNotBlank() && username.isNotBlank() &&
                    (existing != null || password.isNotBlank()),
                onClick = {
                    scope.launch {
                        isBusy = true
                        feedbackOk = null
                        feedbackErr = null
                        onSaveServer(existing?.id, selectedType, name, baseUrl, username, password)
                            .onSuccess {
                                isBusy = false
                                onDismiss()
                            }
                            .onFailure { err ->
                                isBusy = false
                                feedbackErr = err.message ?: "Gagal menyimpan server"
                            }
                    }
                },
                modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
            ) {
                Text("Simpan")
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isBusy,
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
            ) {
                Text("Batal")
            }
        },
    )
}
