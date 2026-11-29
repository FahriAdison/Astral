package com.fahriadison.astral

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralTheme
import com.fahriadison.astral.feature.library.AstralViewModel
import com.fahriadison.astral.feature.library.AstralViewModelFactory
import com.fahriadison.astral.navigation.AstralAppShell

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )

        val app = application as AstralApp

        setContent {
            val viewModel: AstralViewModel = viewModel(
                factory = remember(app) { AstralViewModelFactory(app.container) },
            )
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
            val tagEditorState by viewModel.tagEditorState.collectAsStateWithLifecycle()
            val lifecycleOwner = LocalLifecycleOwner.current

            val writePermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartIntentSenderForResult(),
            ) { result ->
                viewModel.onWritePermissionResult(result.resultCode == Activity.RESULT_OK)
            }

            LaunchedEffect(tagEditorState.pendingPermission) {
                val pending = tagEditorState.pendingPermission ?: return@LaunchedEffect
                runCatching {
                    writePermissionLauncher.launch(
                        IntentSenderRequest.Builder(pending.intentSender).build(),
                    )
                }.onFailure {
                    viewModel.onWritePermissionResult(false)
                }
            }

            val targetAccent = if (uiState.preferences.dynamicArtworkAccent) {
                playbackState.dynamicAccentArgb?.let { Color(it) } ?: AstralColors.AccentDefault
            } else {
                AstralColors.AccentDefault
            }
            val accentColor by animateColorAsState(
                targetValue = targetAccent,
                animationSpec = tween(durationMillis = 260),
                label = "astral_accent",
            )

            val permissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions(),
            ) { grants ->
                val audioPerm = viewModel.audioPermissionName()
                val granted = grants[audioPerm] == true || app.container.mediaScanner.hasAudioPermission()
                val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    grants[Manifest.permission.POST_NOTIFICATIONS] == true ||
                        app.container.mediaScanner.hasNotificationPermission()
                } else {
                    true
                }
                val canShowRationale = !granted &&
                    ActivityCompat.shouldShowRequestPermissionRationale(this@MainActivity, audioPerm)
                viewModel.onPermissionResult(
                    granted = granted,
                    notificationGranted = notifGranted,
                    canShowAudioRationale = canShowRationale,
                )
            }

            val notificationLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
            ) {
                val audioPerm = viewModel.audioPermissionName()
                viewModel.refreshPermissionState(
                    canShowAudioRationale = ActivityCompat.shouldShowRequestPermissionRationale(
                        this@MainActivity,
                        audioPerm,
                    ),
                )
            }

            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_RESUME -> {
                            val audioPerm = viewModel.audioPermissionName()
                            val rationale = ActivityCompat.shouldShowRequestPermissionRationale(
                                this@MainActivity,
                                audioPerm,
                            )
                            viewModel.refreshPermissionState(canShowAudioRationale = rationale)
                        }
                        Lifecycle.Event.ON_STOP -> {
                            viewModel.flushPlaybackSession()
                        }
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                }
            }

            AstralTheme(
                usePureBlack = uiState.preferences.usePureBlack,
                accentColor = accentColor,
                visualStyle = uiState.preferences.visualStyle,
                fontScale = uiState.preferences.fontScale,
            ) {
                AstralAppShell(
                    uiState = uiState,
                    playbackState = playbackState,
                    viewModel = viewModel,
                    onRequestPermission = {
                        permissionLauncher.launch(viewModel.requiredRuntimePermissions())
                    },
                    onOpenAppSettings = {
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", packageName, null),
                        )
                        startActivity(intent)
                    },
                    onRequestNotificationPermission = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            val canAsk = ActivityCompat.shouldShowRequestPermissionRationale(
                                this@MainActivity,
                                Manifest.permission.POST_NOTIFICATIONS,
                            )
                            if (canAsk) {
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                    putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                                }
                                runCatching { startActivity(intent) }.onFailure {
                                    startActivity(
                                        Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.fromParts("package", packageName, null),
                                        ),
                                    )
                                }
                            }
                        }
                    },
                )
            }
        }
    }
}
