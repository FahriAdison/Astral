package com.fahriadison.astral

import android.Manifest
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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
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
            val lifecycleOwner = LocalLifecycleOwner.current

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
                val audioPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Manifest.permission.READ_MEDIA_AUDIO
                } else {
                    Manifest.permission.READ_EXTERNAL_STORAGE
                }
                val granted = grants[audioPerm] == true || app.container.mediaScanner.hasAudioPermission()
                viewModel.onPermissionResult(granted)
            }

            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        viewModel.refreshPermissionState()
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
                )
            }
        }
    }
}
