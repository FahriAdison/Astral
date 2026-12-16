package com.fahriadison.astral.core.audio

import android.Manifest
import android.annotation.SuppressLint
import android.util.Log
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothCodecConfig
import android.bluetooth.BluetoothCodecStatus
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.fahriadison.astral.core.model.AudioOutputRouteType
import com.fahriadison.astral.core.model.BluetoothCodecRuntimeStatus
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

data class ActiveAudioRouteSnapshot(
    val routeType: AudioOutputRouteType = AudioOutputRouteType.SPEAKER,
    val deviceName: String = "Speaker Internal",
    val transportLabel: String = "Internal Audio",
    val audioDeviceInfo: AudioDeviceInfo? = null,
    val supportedRates: List<Int> = emptyList(),
    val supportedEncodings: List<String> = emptyList(),
    val bluetoothStatus: BluetoothCodecRuntimeStatus = BluetoothCodecRuntimeStatus(),
)

/**
 * Tracks active audio output routing (Speaker, Wired, USB, Bluetooth A2DP/LE)
 * and negotiated Bluetooth Hi-Res codec telemetry safely across API 26-35.
 */
class BluetoothAudioMonitor(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val bluetoothManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter?
        get() = runCatching { bluetoothManager?.adapter }.getOrNull()

    private val _routeSnapshot = MutableStateFlow(ActiveAudioRouteSnapshot())
    val routeSnapshot: StateFlow<ActiveAudioRouteSnapshot> = _routeSnapshot.asStateFlow()

    @Volatile
    private var a2dpProxy: BluetoothA2dp? = null

    @Volatile
    private var lastBroadcastCodecStatus: BluetoothCodecStatus? = null

    @Volatile
    private var routedDeviceOverride: AudioDeviceInfo? = null

    @Volatile
    private var registered = false

    @Volatile
    private var proxyRequested = false

    var onRouteChanged: ((ActiveAudioRouteSnapshot) -> Unit)? = null

    private val audioCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshStateAsync()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            routedDeviceOverride = null
            refreshStateAsync()
        }
    }

    private val btReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_CODEC_CONFIG_CHANGED -> {
                    val status = runCatching {
                        IntentCompat.getParcelableExtra(
                            intent,
                            BluetoothCodecStatus.EXTRA_CODEC_STATUS,
                            BluetoothCodecStatus::class.java,
                        )
                    }.getOrNull()
                    if (status != null) {
                        lastBroadcastCodecStatus = status
                    }
                    refreshStateAsync()
                }
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothA2dp.ACTION_PLAYING_STATE_CHANGED -> {
                    if (intent.action == BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED) {
                        val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                        if (state == BluetoothProfile.STATE_DISCONNECTED) {
                            lastBroadcastCodecStatus = null
                        }
                    }
                    refreshStateAsync()
                }
            }
        }
    }

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile?) {
            if (profile == BluetoothProfile.A2DP && proxy is BluetoothA2dp) {
                a2dpProxy = proxy
                refreshStateAsync()
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.A2DP) {
                a2dpProxy = null
                lastBroadcastCodecStatus = null
                refreshStateAsync()
            }
        }
    }

    fun start() {
        if (!registered) {
            registered = true
            runCatching {
                audioManager?.registerAudioDeviceCallback(audioCallback, Handler(Looper.getMainLooper()))
            }
            val filter = IntentFilter().apply {
                addAction(ACTION_CODEC_CONFIG_CHANGED)
                addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothA2dp.ACTION_PLAYING_STATE_CHANGED)
            }
            runCatching {
                ContextCompat.registerReceiver(
                    appContext,
                    btReceiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
            }
        }
        ensureProfileProxyIfPermitted()
        refreshState()
    }

    private val refreshScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, throwable ->
            Log.e("BluetoothAudioMonitor", "Uncaught coroutine error", throwable)
        },
    )
    @Volatile
    private var refreshJob: Job? = null

    fun refreshStateAsync() {
        if (refreshJob?.isActive == true) return
        refreshJob = refreshScope.launch {
            runCatching { refreshState() }
        }
    }

    fun stop() {
        refreshJob?.cancel()
        refreshJob = null
        if (registered) {
            registered = false
            runCatching { audioManager?.unregisterAudioDeviceCallback(audioCallback) }
            runCatching { appContext.unregisterReceiver(btReceiver) }
        }
        a2dpProxy?.let { proxy ->
            runCatching { bluetoothAdapter?.closeProfileProxy(BluetoothProfile.A2DP, proxy) }
        }
        a2dpProxy = null
        proxyRequested = false
    }

    fun hasBluetoothConnectPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.BLUETOOTH_CONNECT,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun updateRoutedDevice(device: AudioDeviceInfo?) {
        routedDeviceOverride = device
        refreshState()
    }

    fun currentBluetoothA2dpDevice(): AudioDeviceInfo? {
        val devices = runCatching {
            audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()
        }.getOrDefault(emptyArray())
        return devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
    }

    fun refreshState(): ActiveAudioRouteSnapshot {
        ensureProfileProxyIfPermitted()
        val outputs = runCatching {
            audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()
        }.getOrDefault(emptyArray())

        val routed = routedDeviceOverride?.takeIf { candidate ->
            outputs.any { it.id == candidate.id }
        }
        val activeDevice = routed ?: selectPrimaryOutputDevice(outputs)
        val routeType = classifyDeviceType(activeDevice)
        val deviceName = activeDevice?.productName?.toString()?.takeIf { it.isNotBlank() }
            ?: routeType.label
        val transportLabel = when (routeType) {
            AudioOutputRouteType.USB_DAC -> "USB Host Audio"
            AudioOutputRouteType.BLUETOOTH_A2DP -> "Bluetooth A2DP"
            AudioOutputRouteType.BLUETOOTH_LE -> "Bluetooth LE Audio"
            AudioOutputRouteType.WIRED_HEADSET -> "Analog 3.5mm / Jack"
            AudioOutputRouteType.HDMI_OR_LINE -> "Digital / Line Output"
            AudioOutputRouteType.SPEAKER -> "Built-in Speaker"
            AudioOutputRouteType.UNKNOWN -> "Android Audio"
        }

        val rates = activeDevice?.sampleRates?.filter { it > 0 }?.distinct()?.sorted().orEmpty()
        val encodings = activeDevice?.encodings?.map(::encodingToLabel)?.distinct().orEmpty()
        val btStatus = buildBluetoothStatus(outputs, activeDevice, routeType)

        val snapshot = ActiveAudioRouteSnapshot(
            routeType = routeType,
            deviceName = deviceName,
            transportLabel = transportLabel,
            audioDeviceInfo = activeDevice,
            supportedRates = rates,
            supportedEncodings = encodings,
            bluetoothStatus = btStatus,
        )
        _routeSnapshot.value = snapshot
        onRouteChanged?.invoke(snapshot)
        return snapshot
    }

    private fun ensureProfileProxyIfPermitted() {
        if (a2dpProxy != null || proxyRequested) return
        if (!hasBluetoothConnectPermission()) return
        val adapter = bluetoothAdapter ?: return
        if (runCatching { adapter.isEnabled }.getOrDefault(false)) {
            proxyRequested = runCatching {
                adapter.getProfileProxy(appContext, profileListener, BluetoothProfile.A2DP)
            }.getOrDefault(false)
        }
    }

    private fun selectPrimaryOutputDevice(outputs: Array<out AudioDeviceInfo>): AudioDeviceInfo? {
        return outputs.firstOrNull { isUsbDevice(it) }
            ?: outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
            ?: outputs.firstOrNull { isBleAudioDevice(it) }
            ?: outputs.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
            }
            ?: outputs.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_HDMI ||
                    it.type == AudioDeviceInfo.TYPE_HDMI_ARC ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == AudioDeviceInfo.TYPE_HDMI_EARC) ||
                    it.type == AudioDeviceInfo.TYPE_LINE_DIGITAL ||
                    it.type == AudioDeviceInfo.TYPE_LINE_ANALOG
            }
            ?: outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            ?: outputs.firstOrNull()
    }

    @SuppressLint("MissingPermission")
    private fun buildBluetoothStatus(
        outputs: Array<out AudioDeviceInfo>,
        activeDevice: AudioDeviceInfo?,
        routeType: AudioOutputRouteType,
    ): BluetoothCodecRuntimeStatus {
        val a2dpAudioDev = outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
        val bleAudioDev = outputs.firstOrNull { isBleAudioDevice(it) }
        if (a2dpAudioDev == null && bleAudioDev == null &&
            routeType != AudioOutputRouteType.BLUETOOTH_A2DP &&
            routeType != AudioOutputRouteType.BLUETOOTH_LE
        ) {
            return BluetoothCodecRuntimeStatus()
        }

        if (bleAudioDev != null && a2dpAudioDev == null) {
            val name = bleAudioDev.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Bluetooth LE Headset"
            val maxRate = bleAudioDev.sampleRates.maxOrNull()?.takeIf { it > 0 }
            val bits = inferDeviceMaxBitDepth(bleAudioDev)
            return BluetoothCodecRuntimeStatus(
                isConnected = true,
                deviceName = name,
                codecName = "LC3 (LE Audio)",
                isHiResCodec = (maxRate ?: 0) >= 48_000,
                negotiatedSampleRateHz = maxRate,
                negotiatedBitsPerSample = bits,
                channelMode = "Stereo",
                supportedCodecs = listOf("LC3"),
                needsBluetoothPermission = !hasBluetoothConnectPermission(),
            )
        }

        val hasPerm = hasBluetoothConnectPermission()
        val devNameFromAudio = a2dpAudioDev?.productName?.toString()?.takeIf { it.isNotBlank() }
        val devRates = a2dpAudioDev?.sampleRates?.filter { it > 0 }?.sorted().orEmpty()
        val devMaxRate = devRates.maxOrNull()
        val devBits = a2dpAudioDev?.let(::inferDeviceMaxBitDepth)

        if (!hasPerm) {
            return BluetoothCodecRuntimeStatus(
                isConnected = true,
                deviceName = devNameFromAudio ?: "Bluetooth Audio",
                codecName = if ((devMaxRate ?: 0) >= 88_200 || (devBits ?: 16) >= 24) {
                    "A2DP Hi-Res (Izin BT diperlukan)"
                } else {
                    "A2DP (Izin BT diperlukan)"
                },
                isHiResCodec = (devMaxRate ?: 0) >= 88_200 || (devBits ?: 16) >= 24,
                negotiatedSampleRateHz = devMaxRate,
                negotiatedBitsPerSample = devBits,
                needsBluetoothPermission = true,
                fallbackNote = "Berikan izin Perangkat Terdekat untuk membaca codec negosiasi (LDAC/aptX HD/AAC).",
            )
        }

        val proxy = a2dpProxy
        val connectedBtDevices = proxy?.let {
            runCatching { it.connectedDevices }.getOrNull()
        }.orEmpty()
        val activeBtDevice: BluetoothDevice? = connectedBtDevices.firstOrNull { dev ->
            proxy?.isA2dpPlaying(dev) == true
        } ?: connectedBtDevices.firstOrNull()

        val btDeviceName = runCatching { activeBtDevice?.name?.takeIf { it.isNotBlank() } }.getOrNull()
            ?: devNameFromAudio
            ?: "Bluetooth A2DP"

        val codecStatus = queryA2dpCodecStatus(proxy, activeBtDevice) ?: lastBroadcastCodecStatus
        if (codecStatus != null) {
            val currentCfg = runCatching { codecStatus.codecConfig }.getOrNull()
            if (currentCfg != null) {
                val (codecLabel, hiRes) = resolveCodecNameAndHiRes(currentCfg)
                val sampleRate = decodeSampleRate(currentCfg.sampleRate) ?: devMaxRate
                val bits = decodeBitsPerSample(currentCfg.bitsPerSample) ?: devBits
                val channels = decodeChannelMode(currentCfg.channelMode)
                val quality = decodeQualityHint(codecLabel, currentCfg.codecSpecific1)
                val selectable = runCatching {
                    codecStatus.codecsSelectableCapabilities
                        .map { resolveCodecNameAndHiRes(it).first }
                        .distinct()
                }.getOrDefault(emptyList())
                val fallback = if (!hiRes) {
                    val hiResOption = selectable.firstOrNull { isHiResCodecName(it) }
                    if (hiResOption != null) {
                        "Headset mendukung $hiResOption, saat ini berjalan di $codecLabel."
                    } else {
                        "Mode standar ($codecLabel); perangkat atau ROM belum menegosiasikan LDAC/aptX HD."
                    }
                } else {
                    null
                }
                return BluetoothCodecRuntimeStatus(
                    isConnected = true,
                    deviceName = btDeviceName,
                    codecName = codecLabel,
                    isHiResCodec = hiRes,
                    negotiatedSampleRateHz = sampleRate,
                    negotiatedBitsPerSample = bits,
                    channelMode = channels,
                    qualityLabel = quality,
                    supportedCodecs = selectable,
                    needsBluetoothPermission = false,
                    fallbackNote = fallback,
                )
            }
        }

        val supportedNames = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && proxy != null) {
            runCatching {
                proxy.supportedCodecTypes.map { it.codecName.ifBlank { "CODEC_${it.codecId}" } }.distinct()
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val inferredHiRes = (devMaxRate ?: 0) >= 88_200 || (devBits ?: 16) >= 24
        return BluetoothCodecRuntimeStatus(
            isConnected = true,
            deviceName = btDeviceName,
            codecName = if (inferredHiRes) "A2DP Hi-Res (Negotiated)" else "A2DP (SBC/AAC)",
            isHiResCodec = inferredHiRes,
            negotiatedSampleRateHz = devMaxRate,
            negotiatedBitsPerSample = devBits ?: 16,
            channelMode = "Stereo",
            supportedCodecs = supportedNames,
            needsBluetoothPermission = false,
            fallbackNote = "Status codec rinci dibatasi OEM/ROM; menampilkan kapabilitas A2DP dari AudioManager.",
        )
    }

    /**
     * `BluetoothA2dp.getCodecStatus` is SystemApi in compileSdk 35 but accessible on Android 8-15
     * when Bluetooth runtime permission is held; hidden-API failures safely return null.
     */
    private fun queryA2dpCodecStatus(
        proxy: BluetoothA2dp?,
        device: BluetoothDevice?,
    ): BluetoothCodecStatus? {
        if (proxy == null || device == null) return null
        return runCatching {
            val method = BluetoothA2dp::class.java.getMethod("getCodecStatus", BluetoothDevice::class.java)
            method.invoke(proxy, device) as? BluetoothCodecStatus
        }.getOrNull()
    }

    private fun resolveCodecNameAndHiRes(config: BluetoothCodecConfig): Pair<String, Boolean> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val ext = runCatching { config.extendedCodecType }.getOrNull()
            if (ext != null) {
                val id = ext.codecId
                val rawName = ext.codecName.uppercase(Locale.US)
                when {
                    id == android.bluetooth.BluetoothCodecType.CODEC_ID_LDAC || "LDAC" in rawName ->
                        return "LDAC" to true
                    id == android.bluetooth.BluetoothCodecType.CODEC_ID_APTX_HD || "APTX_HD" in rawName || "APTX HD" in rawName ->
                        return "aptX HD" to true
                    "ADAPTIVE" in rawName -> return "aptX Adaptive" to true
                    "LHDC" in rawName -> return "LHDC" to true
                    id == android.bluetooth.BluetoothCodecType.CODEC_ID_APTX || "APTX" in rawName ->
                        return "aptX" to false
                    id == android.bluetooth.BluetoothCodecType.CODEC_ID_OPUS || "OPUS" in rawName ->
                        return "Opus" to true
                    id == android.bluetooth.BluetoothCodecType.CODEC_ID_AAC || "AAC" in rawName ->
                        return "AAC" to false
                    id == android.bluetooth.BluetoothCodecType.CODEC_ID_SBC || "SBC" in rawName ->
                        return "SBC" to false
                    "LC3" in rawName -> return "LC3" to false
                }
            }
        }
        return when (config.codecType) {
            BluetoothCodecConfig.SOURCE_CODEC_TYPE_LDAC -> "LDAC" to true
            BluetoothCodecConfig.SOURCE_CODEC_TYPE_APTX_HD -> "aptX HD" to true
            BluetoothCodecConfig.SOURCE_CODEC_TYPE_APTX -> "aptX" to false
            BluetoothCodecConfig.SOURCE_CODEC_TYPE_AAC -> "AAC" to false
            BluetoothCodecConfig.SOURCE_CODEC_TYPE_SBC -> "SBC" to false
            BluetoothCodecConfig.SOURCE_CODEC_TYPE_LC3 -> "LC3" to false
            BluetoothCodecConfig.SOURCE_CODEC_TYPE_OPUS -> "Opus" to true
            else -> {
                val raw = config.toString().uppercase(Locale.US)
                when {
                    "LDAC" in raw -> "LDAC" to true
                    "APTX_ADAPTIVE" in raw || "ADAPTIVE" in raw -> "aptX Adaptive" to true
                    "APTX_HD" in raw || "APTX HD" in raw -> "aptX HD" to true
                    "LHDC" in raw -> "LHDC" to true
                    "APTX" in raw -> "aptX" to false
                    "LC3" in raw -> "LC3" to false
                    else -> "Vendor (${config.codecType})" to false
                }
            }
        }
    }

    private fun isHiResCodecName(name: String): Boolean {
        return name in setOf("LDAC", "aptX HD", "aptX Adaptive", "LHDC", "Opus")
    }

    private fun decodeSampleRate(flag: Int): Int? {
        return when (flag) {
            BluetoothCodecConfig.SAMPLE_RATE_44100 -> 44_100
            BluetoothCodecConfig.SAMPLE_RATE_48000 -> 48_000
            BluetoothCodecConfig.SAMPLE_RATE_88200 -> 88_200
            BluetoothCodecConfig.SAMPLE_RATE_96000 -> 96_000
            BluetoothCodecConfig.SAMPLE_RATE_176400 -> 176_400
            BluetoothCodecConfig.SAMPLE_RATE_192000 -> 192_000
            else -> null
        }
    }

    private fun decodeBitsPerSample(flag: Int): Int? {
        return when (flag) {
            BluetoothCodecConfig.BITS_PER_SAMPLE_16 -> 16
            BluetoothCodecConfig.BITS_PER_SAMPLE_24 -> 24
            BluetoothCodecConfig.BITS_PER_SAMPLE_32 -> 32
            else -> null
        }
    }

    private fun decodeChannelMode(flag: Int): String? {
        return when (flag) {
            BluetoothCodecConfig.CHANNEL_MODE_MONO -> "Mono"
            BluetoothCodecConfig.CHANNEL_MODE_STEREO -> "Stereo"
            else -> null
        }
    }

    private fun decodeQualityHint(codecName: String, specific1: Long): String? {
        if (codecName != "LDAC") return null
        return when (specific1.toInt()) {
            1000 -> "990 kbps (Quality)"
            1001 -> "660 kbps (Balanced)"
            1002 -> "330 kbps (Connection)"
            1003 -> "Adaptive (ABR)"
            else -> null
        }
    }

    private fun inferDeviceMaxBitDepth(info: AudioDeviceInfo): Int {
        val encs = info.encodings
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                AudioFormat.ENCODING_PCM_24BIT_PACKED in encs -> 24
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                AudioFormat.ENCODING_PCM_32BIT in encs -> 24
            AudioFormat.ENCODING_PCM_FLOAT in encs -> 24
            else -> 16
        }
    }

    private fun classifyDeviceType(info: AudioDeviceInfo?): AudioOutputRouteType {
        if (info == null) return AudioOutputRouteType.SPEAKER
        return when {
            isUsbDevice(info) -> AudioOutputRouteType.USB_DAC
            info.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> AudioOutputRouteType.BLUETOOTH_A2DP
            isBleAudioDevice(info) -> AudioOutputRouteType.BLUETOOTH_LE
            info.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                info.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> AudioOutputRouteType.WIRED_HEADSET
            info.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER ||
                info.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> AudioOutputRouteType.SPEAKER
            info.type == AudioDeviceInfo.TYPE_HDMI ||
                info.type == AudioDeviceInfo.TYPE_HDMI_ARC ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && info.type == AudioDeviceInfo.TYPE_HDMI_EARC) ||
                info.type == AudioDeviceInfo.TYPE_LINE_DIGITAL ||
                info.type == AudioDeviceInfo.TYPE_LINE_ANALOG -> AudioOutputRouteType.HDMI_OR_LINE
            else -> AudioOutputRouteType.UNKNOWN
        }
    }

    private fun isUsbDevice(info: AudioDeviceInfo): Boolean {
        return info.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
            info.type == AudioDeviceInfo.TYPE_USB_HEADSET
    }

    private fun isBleAudioDevice(info: AudioDeviceInfo): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        return info.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
            info.type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                info.type == AudioDeviceInfo.TYPE_BLE_BROADCAST)
    }

    private fun encodingToLabel(enc: Int): String = when {
        enc == AudioFormat.ENCODING_PCM_16BIT -> "PCM 16-bit"
        enc == AudioFormat.ENCODING_PCM_FLOAT -> "PCM Float"
        enc == AudioFormat.ENCODING_PCM_8BIT -> "PCM 8-bit"
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            enc == AudioFormat.ENCODING_PCM_24BIT_PACKED -> "PCM 24-bit"
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            enc == AudioFormat.ENCODING_PCM_32BIT -> "PCM 32-bit"
        else -> "Enc #$enc"
    }

    companion object {
        private const val ACTION_CODEC_CONFIG_CHANGED =
            "android.bluetooth.a2dp.profile.action.CODEC_CONFIG_CHANGED"
    }
}
