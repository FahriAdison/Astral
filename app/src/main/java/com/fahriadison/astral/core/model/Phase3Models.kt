package com.fahriadison.astral.core.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

enum class LibrarySourceMode(val label: String) {
    LOCAL("Local"),
    ONLINE("Online"),
}

enum class UsbDacTransportMode(val label: String) {
    NORMAL_MIXER("Normal Mixer"),
    BIT_PERFECT_MIXER("Bit-Perfect"),
    AAUDIO_EXCLUSIVE("Bit-Perfect · AAudio"),
    USB_LEGACY_FALLBACK("USB Direct Fallback"),
}

@Immutable
data class UsbDacDeviceSummary(
    val audioDeviceId: Int,
    val usbDeviceId: Int?,
    val productName: String,
    val supportedRates: List<Int> = emptyList(),
    val supportedEncodings: List<Int> = emptyList(),
    val needsUsbPermission: Boolean = false,
    val usbPermissionGranted: Boolean = false,
)

@Immutable
data class UsbDacRuntimeStatus(
    val enabled: Boolean = false,
    val activeDevice: UsbDacDeviceSummary? = null,
    val mode: UsbDacTransportMode = UsbDacTransportMode.NORMAL_MIXER,
    val isBitPerfectActive: Boolean = false,
    val activeSampleRateHz: Int? = null,
    val activeBitDepth: Int? = null,
    val statusMessage: String = "USB DAC tidak terhubung",
)

enum class OnlineServerType(val label: String) {
    SUBSONIC("Navidrome / Subsonic"),
    JELLYFIN("Jellyfin"),
}

@Serializable
data class OnlineServerConfig(
    val id: String,
    val type: OnlineServerType,
    val name: String,
    val baseUrl: String,
    val username: String,
    val encryptedSecret: String,
    val jellyfinUserId: String = "",
    val enabled: Boolean = true,
)

enum class ConnectionHealth {
    UNKNOWN,
    CHECKING,
    CONNECTED,
    ERROR,
}

@Immutable
data class OnlineServerUiItem(
    val config: OnlineServerConfig,
    val health: ConnectionHealth = ConnectionHealth.UNKNOWN,
    val statusMessage: String = "Belum diuji",
    val cachedTrackCount: Int = 0,
)

data class DecryptedServerCredentials(
    val password: String = "",
    val token: String = "",
    val jellyfinUserId: String = "",
)
