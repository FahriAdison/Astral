package com.fahriadison.astral.core.model

import androidx.compose.runtime.Immutable

enum class LibrarySourceMode(val label: String) {
    LOCAL("Local"),
    ONLINE("Online"),
}

enum class ReplayGainMode(val label: String) {
    TRACK("Track"),
    ALBUM("Album"),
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

enum class AudioOutputRouteType(val label: String) {
    SPEAKER("Speaker Internal"),
    WIRED_HEADSET("Headset Kabel"),
    USB_DAC("USB Audio DAC"),
    BLUETOOTH_A2DP("Bluetooth A2DP"),
    BLUETOOTH_LE("Bluetooth LE Audio"),
    HDMI_OR_LINE("HDMI / Line Out"),
    UNKNOWN("Perangkat Audio Sistem"),
}

@Immutable
data class BluetoothCodecRuntimeStatus(
    val isConnected: Boolean = false,
    val deviceName: String? = null,
    val codecName: String = "Tidak terhubung",
    val isHiResCodec: Boolean = false,
    val negotiatedSampleRateHz: Int? = null,
    val negotiatedBitsPerSample: Int? = null,
    val channelMode: String? = null,
    val qualityLabel: String? = null,
    val supportedCodecs: List<String> = emptyList(),
    val needsBluetoothPermission: Boolean = false,
    val fallbackNote: String? = null,
)

@Immutable
data class VocalInstrumentalConfig(
    val instrumentalBalance: Int = 0,
    val voiceFocus: Int = 0,
) {
    val isActive: Boolean
        get() = instrumentalBalance > 0 || voiceFocus > 0
}

@Immutable
data class AudioPipelineStatus(
    val decoderName: String? = null,
    val audioTrackSampleRateHz: Int? = null,
    val audioTrackEncoding: String? = null,
    val audioTrackChannels: Int? = null,
    val bufferSizeBytes: Int? = null,
    val bufferDurationMs: Int? = null,
    val isOffload: Boolean = false,
    val isTunneling: Boolean = false,
    val dspStatus: String = "Off",
    val resamplerStatus: String = "Android Audio Mixer",
    val outputDeviceName: String = "Speaker Internal",
    val outputRouteType: AudioOutputRouteType = AudioOutputRouteType.SPEAKER,
    val outputTransportLabel: String = "Internal Audio",
    val supportedDeviceRates: List<Int> = emptyList(),
    val supportedDeviceEncodings: List<String> = emptyList(),
    val bluetoothStatus: BluetoothCodecRuntimeStatus = BluetoothCodecRuntimeStatus(),
)
