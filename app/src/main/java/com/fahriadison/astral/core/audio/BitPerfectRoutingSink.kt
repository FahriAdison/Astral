package com.fahriadison.astral.core.audio

import android.content.Context
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.media3.common.AudioAttributes as Media3AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import com.fahriadison.astral.core.model.AudioOutputRouteType
import com.fahriadison.astral.core.model.UsbDacDeviceSummary
import com.fahriadison.astral.core.model.UsbDacRuntimeStatus
import com.fahriadison.astral.core.model.UsbDacTransportMode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sqrt

@OptIn(UnstableApi::class)
class BitPerfectRoutingSink(
    context: Context,
    private val normalSink: DefaultAudioSink,
    private val deviceMonitor: UsbAudioDeviceMonitor,
    private val onStatusChanged: (UsbDacRuntimeStatus) -> Unit,
    private val onBitPerfectBypassChanged: (Boolean) -> Unit,
    private val bluetoothMonitor: BluetoothAudioMonitor? = null,
    private val onSinkConfigChanged: ((bufferSizeBytes: Int, sampleRateHz: Int?, bitDepth: Int?, channelCount: Int?, resamplerLabel: String) -> Unit)? = null,
    private val onSilenceStateChanged: ((Boolean) -> Unit)? = null,
) : ForwardingAudioSink(normalSink) {

    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val stateLock = Any()

    @Volatile
    var usbBitPerfectEnabled: Boolean = false
        set(value) {
            var snapshot: StatusSnapshot? = null
            var detachNative = false
            synchronized(stateLock) {
                if (field == value) return
                field = value
                if (!value) {
                    clearMixerPreferenceLocked()
                    if (usingNativeAAudio) {
                        detachNative = true
                        usingNativeAAudio = false
                        nativeStreamStarted = false
                        nativeEnded = false
                        nativeEosRequestedAtMs = 0L
                        nativeInputPcmEncoding = C.ENCODING_INVALID
                        nativeTargetFormatCode = 0
                        basePresentationUs = C.TIME_UNSET
                        activeTransportMode = UsbDacTransportMode.NORMAL_MIXER
                        pendingNativeClose = true
                        pendingNormalSinkFallback = true
                    } else if (activeTransportMode == UsbDacTransportMode.BIT_PERFECT_MIXER ||
                        activeTransportMode == UsbDacTransportMode.USB_LEGACY_FALLBACK
                    ) {
                        activeTransportMode = UsbDacTransportMode.NORMAL_MIXER
                        pendingMixerReset = true
                    }
                }
                snapshot = snapshotIdleStatusLocked()
            }
            if (detachNative) {
                NativeAAudioBridge.markDetached()
            }
            snapshot?.let(::emitStatus)
        }

    private var sinkListener: AudioSink.Listener? = null
    private var lastInputFormat: Format? = null
    private var lastSpecifiedBufferSize: Int = 0
    private var lastOutputChannels: IntArray? = null
    private var lastPreferredDevice: AudioDeviceInfo? = null
    private var currentVolume: Float = 1f

    private var activeTransportMode: UsbDacTransportMode = UsbDacTransportMode.NORMAL_MIXER
    private var activeSampleRateHz: Int? = null
    private var activeBitDepth: Int? = null
    private var activeChannelCount: Int? = null
    private var activeMixerDevice: AudioDeviceInfo? = null
    private var activeMixerPlatformAttrs: PlatformAudioAttributes? = null
    private var internalPreferredDevicePinned: Boolean = false

    @Volatile
    private var usingNativeAAudio: Boolean = false
    private var nativeStreamStarted: Boolean = false
    private var nativeEnded: Boolean = false
    private var nativeEosRequestedAtMs: Long = 0L
    private var nativeInputPcmEncoding: Int = C.ENCODING_INVALID
    private var nativeTargetFormatCode: Int = 0
    private var pcmConvertScratchBuffer: ByteBuffer? = null
    @Volatile
    private var currentOutputRouteType: AudioOutputRouteType? = bluetoothMonitor?.routeSnapshot?.value?.routeType
    private var basePresentationUs: Long = C.TIME_UNSET
    private var lastPositionUs: Long = 0L

    @Volatile
    var skipSilenceMonitorEnabled: Boolean = false
        set(value) {
            field = value
            if (!value) {
                resetSilenceTracker()
            }
        }

    private var silentStartPresentationUs: Long = C.TIME_UNSET
    private var lastMeasuredPresentationUs: Long = C.TIME_UNSET
    @Volatile
    private var isSilenceReported: Boolean = false

    private var pendingNativeClose: Boolean = false
    private var pendingNormalSinkFallback: Boolean = false
    private var pendingMixerReset: Boolean = false

    private data class StatusSnapshot(
        val enabled: Boolean,
        val activeDevice: UsbDacDeviceSummary?,
        val mode: UsbDacTransportMode,
        val bitPerfect: Boolean,
        val sampleRate: Int?,
        val bitDepth: Int?,
        val message: String,
    )

    private val platformMusicAudioAttrs: PlatformAudioAttributes by lazy {
        PlatformAudioAttributes.Builder()
            .setUsage(PlatformAudioAttributes.USAGE_MEDIA)
            .setContentType(PlatformAudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    }

    init {
        deviceMonitor.onUsbDeviceDisconnected = {
            handleUnexpectedDisconnectFromCallback()
        }
        deviceMonitor.onTopologyChanged = {
            var snapshot: StatusSnapshot? = null
            synchronized(stateLock) {
                if (!usingNativeAAudio &&
                    !pendingNativeClose &&
                    !pendingNormalSinkFallback &&
                    !pendingMixerReset
                ) {
                    snapshot = snapshotIdleStatusLocked()
                }
            }
            snapshot?.let(::emitStatus)
        }
        refreshIdleStatus()
    }

    override fun setListener(listener: AudioSink.Listener) {
        synchronized(stateLock) {
            sinkListener = listener
        }
        super.setListener(listener)
    }

    override fun supportsFormat(format: Format): Boolean {
        // Reject float only for Native AAudio USB path; keep float for BT/normal and API 34+ Bit-Perfect Mixer.
        if (shouldPreferIntegerPcmForUsb(format)) {
            return false
        }
        return super.supportsFormat(format)
    }

    override fun getFormatSupport(format: Format): Int {
        if (shouldPreferIntegerPcmForUsb(format)) {
            return AudioSink.SINK_FORMAT_UNSUPPORTED
        }
        return super.getFormatSupport(format)
    }

    private fun shouldPreferIntegerPcmForUsb(format: Format): Boolean {
        if (!usbBitPerfectEnabled || format.pcmEncoding != C.ENCODING_PCM_FLOAT) {
            return false
        }
        val usbDevice = deviceMonitor.currentAudioDeviceInfo() ?: return false
        val activeRoute = currentOutputRouteType ?: bluetoothMonitor?.routeSnapshot?.value?.routeType
        val api34BitPerfect = hasApi34BitPerfectMixerSupport(usbDevice, format)
        return shouldRejectFloatForUsbNativeAAudio(
            usbBitPerfectEnabled = usbBitPerfectEnabled,
            pcmEncoding = format.pcmEncoding,
            hasUsbDevice = true,
            activeRouteType = activeRoute,
            hasApi34BitPerfectMixer = api34BitPerfect,
            nativeAAudioAvailable = NativeAAudioBridge.isAvailable,
        )
    }

    private fun hasApi34BitPerfectMixerSupport(
        device: AudioDeviceInfo,
        format: Format,
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        val targetEncoding = toPlatformAudioFormatEncoding(format.pcmEncoding) ?: return false
        return runCatching {
            audioManager.getSupportedMixerAttributes(device).any { attr ->
                matchesApi34BitPerfectMixerAttributes(
                    mixerBehavior = attr.mixerBehavior,
                    attrSampleRate = attr.format.sampleRate,
                    attrEncoding = attr.format.encoding,
                    targetSampleRate = format.sampleRate,
                    targetPlatformEncoding = targetEncoding,
                )
            }
        }.getOrDefault(false)
    }

    override fun configure(
        inputFormat: Format,
        specifiedBufferSize: Int,
        outputChannels: IntArray?,
    ) {
        val bitPerfectRequested: Boolean
        val volumeToApply: Float
        val fallbackPreferredDevice: AudioDeviceInfo?
        val closeNativeFirst: Boolean
        synchronized(stateLock) {
            lastInputFormat = inputFormat
            lastSpecifiedBufferSize = specifiedBufferSize
            lastOutputChannels = outputChannels
            // Read usingNativeAAudio/pendingNativeClose before clearing pendingNativeClose,
            // otherwise async USB disconnect leaves stale native stream unclosed.
            closeNativeFirst = usingNativeAAudio || pendingNativeClose
            pendingNativeClose = false
            pendingNormalSinkFallback = false
            pendingMixerReset = false
            internalPreferredDevicePinned = false
            clearMixerPreferenceLocked()
            usingNativeAAudio = false
            nativeStreamStarted = false
            nativeEnded = false
            nativeEosRequestedAtMs = 0L
            nativeInputPcmEncoding = C.ENCODING_INVALID
            nativeTargetFormatCode = 0
            basePresentationUs = C.TIME_UNSET
            bitPerfectRequested = usbBitPerfectEnabled
            volumeToApply = currentVolume
            fallbackPreferredDevice = lastPreferredDevice
        }
        if (closeNativeFirst) {
            NativeAAudioBridge.close()
        }

        val usbDevice = deviceMonitor.currentAudioDeviceInfo()
        val deviceSummary = deviceMonitor.connectedDevice.value

        if (bitPerfectRequested &&
            usbDevice != null &&
            inputFormat.sampleMimeType == MimeTypes.AUDIO_RAW &&
            inputFormat.channelCount in 1..2
        ) {
            val targetBitDepth = pcmEncodingToBitDepth(inputFormat.pcmEncoding)

            val channelCount = inputFormat.channelCount.takeIf { it > 0 }

            // Tier 1: Android 14+ official Bit-Perfect mixer attributes on USB DAC
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                tryActivateApi34BitPerfectMixer(usbDevice, inputFormat)
            ) {
                super.configure(inputFormat, specifiedBufferSize, outputChannels)
                super.setPreferredDevice(usbDevice)
                super.setVolume(1f)
                val snapshot = synchronized(stateLock) {
                    internalPreferredDevicePinned = true
                    activeTransportMode = UsbDacTransportMode.BIT_PERFECT_MIXER
                    activeSampleRateHz = inputFormat.sampleRate.takeIf { it > 0 }
                    activeBitDepth = targetBitDepth
                    activeChannelCount = channelCount
                    snapshotStatusLocked(
                        activeDevice = deviceSummary,
                        mode = UsbDacTransportMode.BIT_PERFECT_MIXER,
                        bitPerfect = true,
                        sampleRate = activeSampleRateHz,
                        bitDepth = targetBitDepth,
                        message = "Bit-Perfect aktif (${deviceSummary?.productName ?: "USB DAC"})",
                    )
                }
                emitStatus(snapshot)
                onSinkConfigChanged?.invoke(
                    specifiedBufferSize,
                    inputFormat.sampleRate.takeIf { it > 0 },
                    targetBitDepth,
                    channelCount,
                    "Bypassed · Android 14+ Bit-Perfect USB Mixer",
                )
                return
            }

            // Tier 2: Native NDK AAudio Exclusive (or Shared direct fallback) on minSdk 26+.
            // Negotiate USB-supported integer PCM encodings first so UAC1/UAC2 DACs never fail on PCM_FLOAT.
            val candidates = selectUsbNativeAAudioCandidates(
                inputPcmEncoding = inputFormat.pcmEncoding,
                deviceEncodings = usbDevice.encodings,
                sdkInt = Build.VERSION.SDK_INT,
            )
            val rateMatch = usbDevice.sampleRates.isEmpty() || inputFormat.sampleRate in usbDevice.sampleRates
            if (candidates.isNotEmpty() && rateMatch && NativeAAudioBridge.isAvailable) {
                var openedExclusive: NativeAAudioCandidate? = null
                for (candidate in candidates) {
                    val exRes = NativeAAudioBridge.open(
                        deviceId = usbDevice.id,
                        sampleRate = inputFormat.sampleRate,
                        channelCount = inputFormat.channelCount,
                        formatCode = candidate.formatCode,
                        requireExclusive = true,
                    )
                    if (exRes == NativeAAudioBridge.OPEN_EXCLUSIVE) {
                        openedExclusive = candidate
                        break
                    }
                }
                if (openedExclusive != null) {
                    val nativeBufBytes = NativeAAudioBridge.getBufferSizeBytes().takeIf { it > 0 } ?: specifiedBufferSize
                    val snapshot = synchronized(stateLock) {
                        usingNativeAAudio = true
                        nativeStreamStarted = false
                        nativeEnded = false
                        nativeEosRequestedAtMs = 0L
                        nativeInputPcmEncoding = inputFormat.pcmEncoding
                        nativeTargetFormatCode = openedExclusive.formatCode
                        basePresentationUs = C.TIME_UNSET
                        lastPositionUs = 0L
                        activeTransportMode = UsbDacTransportMode.AAUDIO_EXCLUSIVE
                        activeSampleRateHz = inputFormat.sampleRate
                        activeBitDepth = openedExclusive.bitDepth
                        activeChannelCount = channelCount
                        snapshotStatusLocked(
                            activeDevice = deviceSummary,
                            mode = UsbDacTransportMode.AAUDIO_EXCLUSIVE,
                            bitPerfect = true,
                            sampleRate = activeSampleRateHz,
                            bitDepth = openedExclusive.bitDepth,
                            message = "AAudio Exclusive aktif (${deviceSummary?.productName ?: "USB DAC"})",
                        )
                    }
                    emitStatus(snapshot)
                    onSinkConfigChanged?.invoke(
                        nativeBufBytes,
                        inputFormat.sampleRate.takeIf { it > 0 },
                        openedExclusive.bitDepth,
                        channelCount,
                        "Bypassed · AAudio Exclusive USB",
                    )
                    return
                }

                // Attempt Shared AAudio without resampling if exclusive was rejected by OEM HAL
                var openedShared: NativeAAudioCandidate? = null
                for (candidate in candidates) {
                    val shRes = NativeAAudioBridge.open(
                        deviceId = usbDevice.id,
                        sampleRate = inputFormat.sampleRate,
                        channelCount = inputFormat.channelCount,
                        formatCode = candidate.formatCode,
                        requireExclusive = false,
                    )
                    if (shRes > 0) {
                        openedShared = candidate
                        break
                    }
                }
                if (openedShared != null) {
                    val nativeBufBytes = NativeAAudioBridge.getBufferSizeBytes().takeIf { it > 0 } ?: specifiedBufferSize
                    val snapshot = synchronized(stateLock) {
                        usingNativeAAudio = true
                        nativeStreamStarted = false
                        nativeEnded = false
                        nativeEosRequestedAtMs = 0L
                        nativeInputPcmEncoding = inputFormat.pcmEncoding
                        nativeTargetFormatCode = openedShared.formatCode
                        basePresentationUs = C.TIME_UNSET
                        lastPositionUs = 0L
                        activeTransportMode = UsbDacTransportMode.USB_LEGACY_FALLBACK
                        activeSampleRateHz = inputFormat.sampleRate
                        activeBitDepth = openedShared.bitDepth
                        activeChannelCount = channelCount
                        snapshotStatusLocked(
                            activeDevice = deviceSummary,
                            mode = UsbDacTransportMode.USB_LEGACY_FALLBACK,
                            bitPerfect = false,
                            sampleRate = activeSampleRateHz,
                            bitDepth = openedShared.bitDepth,
                            message = "AAudio Shared USB (${deviceSummary?.productName ?: "USB DAC"})",
                        )
                    }
                    emitStatus(snapshot)
                    onSinkConfigChanged?.invoke(
                        nativeBufBytes,
                        inputFormat.sampleRate.takeIf { it > 0 },
                        openedShared.bitDepth,
                        channelCount,
                        "AAudio Shared Direct (USB)",
                    )
                    return
                }
            }

            // Tier 3: Legacy USB fallback via DefaultAudioSink preferred USB device
            super.configure(inputFormat, specifiedBufferSize, outputChannels)
            super.setPreferredDevice(usbDevice)
            super.setVolume(volumeToApply)
            val snapshot = synchronized(stateLock) {
                internalPreferredDevicePinned = true
                activeTransportMode = UsbDacTransportMode.USB_LEGACY_FALLBACK
                activeSampleRateHz = inputFormat.sampleRate.takeIf { it > 0 }
                activeBitDepth = targetBitDepth
                activeChannelCount = channelCount
                snapshotStatusLocked(
                    activeDevice = deviceSummary,
                    mode = UsbDacTransportMode.USB_LEGACY_FALLBACK,
                    bitPerfect = false,
                    sampleRate = activeSampleRateHz,
                    bitDepth = targetBitDepth,
                    message = "USB Legacy AudioTrack (${deviceSummary?.productName ?: "USB DAC"})",
                )
            }
            emitStatus(snapshot)
            onSinkConfigChanged?.invoke(
                specifiedBufferSize,
                inputFormat.sampleRate.takeIf { it > 0 },
                targetBitDepth,
                channelCount,
                "USB AudioTrack Preferred Device",
            )
            return
        }

        val inputChannelCount = inputFormat.channelCount.takeIf { it > 0 }
        // Bluetooth Hi-Res Direct path (LDAC / aptX HD / aptX Adaptive / LHDC)
        val btRoute = bluetoothMonitor?.routeSnapshot?.value
        bluetoothMonitor?.refreshStateAsync()
        val btAudioDev = btRoute?.audioDeviceInfo?.takeIf {
            btRoute.routeType == AudioOutputRouteType.BLUETOOTH_A2DP &&
                btRoute.bluetoothStatus.isHiResCodec
        }
        val negotiatedBtRate = btRoute?.bluetoothStatus?.negotiatedSampleRateHz
        val desiredRate = inputFormat.sampleRate.takeIf { it > 0 } ?: negotiatedBtRate
        val targetBtDepth = pcmEncodingToBitDepth(inputFormat.pcmEncoding)
            ?: btRoute?.bluetoothStatus?.negotiatedBitsPerSample

        if (btAudioDev != null &&
            inputFormat.sampleMimeType == MimeTypes.AUDIO_RAW &&
            ((desiredRate ?: 0) >= 48_000 || (targetBtDepth ?: 16) >= 24)
        ) {
            val api34Matched = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                tryActivateApi34PreferredBtMixer(btAudioDev, inputFormat, negotiatedBtRate)
            super.configure(inputFormat, specifiedBufferSize, outputChannels)
            super.setPreferredDevice(btAudioDev)
            super.setVolume(volumeToApply)
            val btCodec = btRoute?.bluetoothStatus?.codecName ?: "BT Hi-Res"
            val rateKhz = desiredRate?.let {
                if (it % 1000 == 0) "${it / 1000} kHz" else "$it Hz"
            } ?: "Auto"
            val btResamplerLabel = if (api34Matched) {
                "BT Hi-Res Direct Mixer ($btCodec · $rateKhz)"
            } else {
                "BT Hi-Res Passthrough ($btCodec · $rateKhz)"
            }
            val snapshot = synchronized(stateLock) {
                internalPreferredDevicePinned = true
                activeTransportMode = UsbDacTransportMode.NORMAL_MIXER
                activeSampleRateHz = desiredRate
                activeBitDepth = targetBtDepth
                activeChannelCount = inputChannelCount
                snapshotStatusLocked(
                    activeDevice = deviceSummary,
                    mode = UsbDacTransportMode.NORMAL_MIXER,
                    bitPerfect = false,
                    sampleRate = activeSampleRateHz,
                    bitDepth = activeBitDepth,
                    message = buildIdleMessageLocked(deviceSummary),
                )
            }
            emitStatus(snapshot)
            onSinkConfigChanged?.invoke(
                specifiedBufferSize,
                desiredRate,
                targetBtDepth,
                inputChannelCount,
                btResamplerLabel,
            )
            return
        }

        // Standard Media3 path
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
        super.setPreferredDevice(fallbackPreferredDevice)
        super.setVolume(volumeToApply)
        val stdRate = inputFormat.sampleRate.takeIf { it > 0 }
        val stdDepth = pcmEncodingToBitDepth(inputFormat.pcmEncoding)
        val snapshot = synchronized(stateLock) {
            activeTransportMode = UsbDacTransportMode.NORMAL_MIXER
            activeSampleRateHz = stdRate
            activeBitDepth = stdDepth
            activeChannelCount = inputChannelCount
            snapshotStatusLocked(
                activeDevice = deviceSummary,
                mode = UsbDacTransportMode.NORMAL_MIXER,
                bitPerfect = false,
                sampleRate = activeSampleRateHz,
                bitDepth = activeBitDepth,
                message = buildIdleMessageLocked(deviceSummary),
            )
        }
        emitStatus(snapshot)
        onSinkConfigChanged?.invoke(
            specifiedBufferSize,
            stdRate,
            stdDepth,
            inputChannelCount,
            if (btRoute?.routeType == AudioOutputRouteType.BLUETOOTH_A2DP) {
                "Android Audio Mixer (${btRoute.bluetoothStatus.codecName})"
            } else {
                "Android Audio Mixer"
            },
        )
    }

    override fun play() {
        reconcilePendingDisconnectOnPlaybackThread(fromHandleBuffer = false)
        val useNative = synchronized(stateLock) { usingNativeAAudio }
        if (useNative) {
            val res = NativeAAudioBridge.start()
            if (res < 0) {
                fallbackFromBrokenNativeSink(fromHandleBuffer = false)
            } else {
                synchronized(stateLock) {
                    if (usingNativeAAudio) {
                        nativeStreamStarted = true
                        nativeEnded = false
                        nativeEosRequestedAtMs = 0L
                    }
                }
            }
            return
        }
        super.play()
    }

    override fun handleDiscontinuity() {
        resetSilenceTracker()
        val useNative = synchronized(stateLock) {
            if (usingNativeAAudio) {
                basePresentationUs = C.TIME_UNSET
                true
            } else {
                false
            }
        }
        if (useNative) return
        super.handleDiscontinuity()
    }

    override fun handleBuffer(
        buffer: ByteBuffer,
        presentationTimeUs: Long,
        encodedAccessUnitCount: Int,
    ): Boolean {
        reconcilePendingDisconnectOnPlaybackThread(fromHandleBuffer = true)

        var useNative: Boolean
        var bitPerfectMixerActive = false
        var pcmEncoding = C.ENCODING_INVALID
        var needStart = false
        var needBaseTime = false
        synchronized(stateLock) {
            useNative = usingNativeAAudio
            bitPerfectMixerActive = activeTransportMode == UsbDacTransportMode.BIT_PERFECT_MIXER
            pcmEncoding = lastInputFormat?.pcmEncoding ?: C.ENCODING_INVALID
            if (useNative) {
                needBaseTime = basePresentationUs == C.TIME_UNSET
                needStart = !nativeStreamStarted
            }
        }
        if (!useNative) {
            if (skipSilenceMonitorEnabled && !bitPerfectMixerActive) {
                evaluateSilenceFromPcm(buffer, pcmEncoding, presentationTimeUs)
            } else if (isSilenceReported) {
                resetSilenceTracker()
            }
            return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        }
        if (isSilenceReported) {
            resetSilenceTracker()
        }

        if (needBaseTime) {
            val alreadyPlayedUs = NativeAAudioBridge.getPlaybackPositionUs().coerceAtLeast(0L)
            synchronized(stateLock) {
                if (usingNativeAAudio && basePresentationUs == C.TIME_UNSET) {
                    basePresentationUs = (presentationTimeUs - alreadyPlayedUs).coerceAtLeast(0L)
                    lastPositionUs = presentationTimeUs
                }
            }
        }

        if (needStart) {
            val startRes = NativeAAudioBridge.start()
            if (startRes < 0) {
                fallbackFromBrokenNativeSink(fromHandleBuffer = true)
                return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
            }
            synchronized(stateLock) {
                if (usingNativeAAudio) {
                    nativeStreamStarted = true
                }
            }
        }

        val written = writeNativeAudioBuffer(buffer)
        if (written == NativeAAudioBridge.ERROR_DISCONNECTED || written < 0) {
            fallbackFromBrokenNativeSink(fromHandleBuffer = true)
            return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        }

        var switchedMidWrite = false
        synchronized(stateLock) {
            if (usingNativeAAudio) {
                lastPositionUs = maxOf(lastPositionUs, presentationTimeUs)
            } else {
                switchedMidWrite = pendingNormalSinkFallback || pendingNativeClose
            }
        }
        if (switchedMidWrite) {
            reconcilePendingDisconnectOnPlaybackThread(fromHandleBuffer = true)
        }
        return !buffer.hasRemaining()
    }

    override fun playToEndOfStream() {
        var useNative = false
        var needStart = false
        synchronized(stateLock) {
            if (usingNativeAAudio) {
                useNative = true
                nativeEnded = true
                if (nativeEosRequestedAtMs <= 0L) {
                    nativeEosRequestedAtMs = SystemClock.elapsedRealtime()
                }
                needStart = !nativeStreamStarted
            }
        }
        if (useNative) {
            if (needStart) {
                val startRes = NativeAAudioBridge.start()
                if (startRes >= 0) {
                    synchronized(stateLock) {
                        if (usingNativeAAudio) {
                            nativeStreamStarted = true
                        }
                    }
                } else {
                    fallbackFromBrokenNativeSink(fromHandleBuffer = false)
                    super.playToEndOfStream()
                }
            }
            return
        }
        super.playToEndOfStream()
    }

    override fun isEnded(): Boolean {
        val useNative = synchronized(stateLock) { usingNativeAAudio }
        if (!useNative) return super.isEnded()
        val drainedHw = NativeAAudioBridge.isDrained()
        val nowMs = SystemClock.elapsedRealtime()
        return synchronized(stateLock) {
            usingNativeAAudio &&
                nativeEnded &&
                isNativePlaybackDrained(drainedHw, nativeEosRequestedAtMs, nowMs)
        }
    }

    override fun hasPendingData(): Boolean {
        val useNative = synchronized(stateLock) { usingNativeAAudio }
        if (!useNative) return super.hasPendingData()
        val drainedHw = NativeAAudioBridge.isDrained()
        val nowMs = SystemClock.elapsedRealtime()
        return synchronized(stateLock) {
            if (!usingNativeAAudio) {
                false
            } else if (!nativeEnded) {
                nativeStreamStarted
            } else {
                !isNativePlaybackDrained(drainedHw, nativeEosRequestedAtMs, nowMs)
            }
        }
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val (useNative, baseUs) = synchronized(stateLock) {
            usingNativeAAudio to basePresentationUs
        }
        if (useNative) {
            val nativePos = NativeAAudioBridge.getPlaybackPositionUs()
            if (nativePos < 0L || baseUs == C.TIME_UNSET) {
                return AudioSink.CURRENT_POSITION_NOT_SET
            }
            return (baseUs + nativePos).coerceAtLeast(0L)
        }
        return super.getCurrentPositionUs(sourceEnded)
    }

    override fun setVolume(volume: Float) {
        val bitPerfectMixerActive = synchronized(stateLock) {
            currentVolume = volume
            activeTransportMode == UsbDacTransportMode.BIT_PERFECT_MIXER
        }
        if (bitPerfectMixerActive) {
            super.setVolume(1f)
            return
        }
        super.setVolume(volume)
    }

    override fun setAudioAttributes(audioAttributes: Media3AudioAttributes) {
        super.setAudioAttributes(audioAttributes)
    }

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        super.setPlaybackParameters(playbackParameters)
    }

    override fun setPreferredDevice(audioDeviceInfo: AudioDeviceInfo?) {
        val allowForward = synchronized(stateLock) {
            lastPreferredDevice = audioDeviceInfo
            val mixerDev = activeMixerDevice
            if (mixerDev != null &&
                !usingNativeAAudio &&
                activeTransportMode != UsbDacTransportMode.BIT_PERFECT_MIXER &&
                (audioDeviceInfo == null || audioDeviceInfo.id != mixerDev.id)
            ) {
                clearMixerPreferenceLocked()
            }
            !usingNativeAAudio && activeTransportMode != UsbDacTransportMode.BIT_PERFECT_MIXER
        }
        if (allowForward) {
            super.setPreferredDevice(audioDeviceInfo)
        }
    }

    fun onAudioRouteChanged(snapshot: ActiveAudioRouteSnapshot) {
        currentOutputRouteType = snapshot.routeType
        var clearedMixer = false
        var bufSize = 0
        var sr: Int? = null
        var bits: Int? = null
        var channels: Int? = null
        synchronized(stateLock) {
            val currentMixerDev = activeMixerDevice
            val routedDev = snapshot.audioDeviceInfo
            val mixerStillValid = currentMixerDev != null &&
                routedDev != null &&
                routedDev.id == currentMixerDev.id &&
                when (snapshot.routeType) {
                    AudioOutputRouteType.USB_DAC -> true
                    AudioOutputRouteType.BLUETOOTH_A2DP -> snapshot.bluetoothStatus.isHiResCodec
                    else -> false
                }
            val shouldResetRoute = if (currentMixerDev != null) {
                !mixerStillValid
            } else {
                requiresWiredRouteReset(
                    snapshotRouteType = snapshot.routeType,
                    isBtHiRes = snapshot.bluetoothStatus.isHiResCodec,
                    internalDevicePinned = internalPreferredDevicePinned,
                    activeMode = activeTransportMode,
                )
            }
            // Root cause guard: wired 3.5mm transitions after BT Hi-Res / USB fallback left stale
            // preferredDevice or mixer overrides active on normalSink, causing route glitches/crackle.
            if (shouldResetRoute) {
                clearMixerPreferenceLocked()
                internalPreferredDevicePinned = false
                clearedMixer = true
                if (activeTransportMode == UsbDacTransportMode.BIT_PERFECT_MIXER ||
                    activeTransportMode == UsbDacTransportMode.USB_LEGACY_FALLBACK
                ) {
                    activeTransportMode = UsbDacTransportMode.NORMAL_MIXER
                }
                pendingMixerReset = true
                bufSize = lastSpecifiedBufferSize
                sr = activeSampleRateHz
                bits = activeBitDepth
                channels = activeChannelCount
            }
        }
        if (clearedMixer) {
            val label = if (snapshot.routeType == AudioOutputRouteType.BLUETOOTH_A2DP) {
                "Android Audio Mixer (${snapshot.bluetoothStatus.codecName})"
            } else {
                "Android Audio Mixer"
            }
            onSinkConfigChanged?.invoke(bufSize, sr, bits, channels, label)
        }
    }

    override fun pause() {
        val useNative = synchronized(stateLock) {
            if (usingNativeAAudio) {
                nativeStreamStarted = false
                true
            } else {
                false
            }
        }
        if (useNative) {
            NativeAAudioBridge.pause()
            return
        }
        super.pause()
    }

    override fun flush() {
        resetSilenceTracker()
        val useNative = synchronized(stateLock) {
            if (usingNativeAAudio) {
                nativeStreamStarted = false
                nativeEnded = false
                nativeEosRequestedAtMs = 0L
                basePresentationUs = C.TIME_UNSET
                true
            } else {
                false
            }
        }
        if (useNative) {
            NativeAAudioBridge.flush()
            return
        }
        super.flush()
    }

    override fun reset() {
        resetSilenceTracker()
        releaseExclusiveResourcesOnly()
        super.reset()
        refreshIdleStatus()
    }

    override fun release() {
        resetSilenceTracker()
        releaseExclusiveResourcesOnly()
        deviceMonitor.onUsbDeviceDisconnected = null
        deviceMonitor.onTopologyChanged = null
        super.release()
    }

    private fun handleUnexpectedDisconnectFromCallback() {
        var shouldMarkDetached = false
        var snapshot: StatusSnapshot? = null
        synchronized(stateLock) {
            clearMixerPreferenceLocked()
            if (usingNativeAAudio) {
                shouldMarkDetached = true
                usingNativeAAudio = false
                nativeStreamStarted = false
                nativeEnded = false
                nativeEosRequestedAtMs = 0L
                nativeInputPcmEncoding = C.ENCODING_INVALID
                nativeTargetFormatCode = 0
                basePresentationUs = C.TIME_UNSET
                activeTransportMode = UsbDacTransportMode.NORMAL_MIXER
                pendingNativeClose = true
                pendingNormalSinkFallback = true
                snapshot = snapshotStatusLocked(
                    activeDevice = null,
                    mode = UsbDacTransportMode.NORMAL_MIXER,
                    bitPerfect = false,
                    sampleRate = activeSampleRateHz,
                    bitDepth = activeBitDepth,
                    message = "USB DAC dicabut · dialihkan ke audio normal",
                )
            } else if (activeTransportMode == UsbDacTransportMode.BIT_PERFECT_MIXER ||
                activeTransportMode == UsbDacTransportMode.USB_LEGACY_FALLBACK
            ) {
                activeTransportMode = UsbDacTransportMode.NORMAL_MIXER
                pendingMixerReset = true
                snapshot = snapshotStatusLocked(
                    activeDevice = null,
                    mode = UsbDacTransportMode.NORMAL_MIXER,
                    bitPerfect = false,
                    sampleRate = activeSampleRateHz,
                    bitDepth = activeBitDepth,
                    message = "USB DAC dicabut · dialihkan ke audio normal",
                )
            }
        }
        if (shouldMarkDetached) {
            NativeAAudioBridge.markDetached()
        }
        snapshot?.let(::emitStatus)
    }

    private fun reconcilePendingDisconnectOnPlaybackThread(fromHandleBuffer: Boolean) {
        var closeNative = false
        var fallbackNormal = false
        var resetMixer = false
        var fmt: Format? = null
        var bufSize = 0
        var channels: IntArray? = null
        var vol = 1f
        var fallbackDev: AudioDeviceInfo? = null
        var listenerRef: AudioSink.Listener? = null

        synchronized(stateLock) {
            if (!pendingNativeClose && !pendingNormalSinkFallback && !pendingMixerReset) {
                return
            }
            closeNative = pendingNativeClose
            fallbackNormal = pendingNormalSinkFallback
            resetMixer = pendingMixerReset
            pendingNativeClose = false
            pendingNormalSinkFallback = false
            pendingMixerReset = false
            fmt = lastInputFormat
            bufSize = lastSpecifiedBufferSize
            channels = lastOutputChannels
            vol = currentVolume
            fallbackDev = lastPreferredDevice
            listenerRef = sinkListener
        }

        if (closeNative) {
            NativeAAudioBridge.close()
        }
        val safeFmt = fmt
        if (fallbackNormal && safeFmt != null) {
            reconfigureNormalSinkAfterFallback(
                fmt = safeFmt,
                bufferSize = bufSize,
                outputChannels = channels,
                volume = vol,
                fromHandleBuffer = fromHandleBuffer,
                listenerRef = listenerRef,
            )
        } else if (resetMixer) {
            super.setPreferredDevice(fallbackDev)
            super.setVolume(vol)
        }
    }

    private fun fallbackFromBrokenNativeSink(fromHandleBuffer: Boolean) {
        val fmt: Format?
        val bufSize: Int
        val channels: IntArray?
        val vol: Float
        val listenerRef: AudioSink.Listener?
        val snapshot: StatusSnapshot

        synchronized(stateLock) {
            usingNativeAAudio = false
            nativeStreamStarted = false
            nativeEnded = false
            nativeEosRequestedAtMs = 0L
            nativeInputPcmEncoding = C.ENCODING_INVALID
            nativeTargetFormatCode = 0
            basePresentationUs = C.TIME_UNSET
            activeTransportMode = UsbDacTransportMode.NORMAL_MIXER
            pendingNativeClose = false
            pendingNormalSinkFallback = false
            pendingMixerReset = false
            fmt = lastInputFormat
            bufSize = lastSpecifiedBufferSize
            channels = lastOutputChannels
            vol = currentVolume
            listenerRef = sinkListener
            snapshot = snapshotStatusLocked(
                activeDevice = deviceMonitor.connectedDevice.value,
                mode = UsbDacTransportMode.NORMAL_MIXER,
                bitPerfect = false,
                sampleRate = activeSampleRateHz,
                bitDepth = activeBitDepth,
                message = "USB DAC dicabut · fallback ke Media3 normal",
            )
        }

        NativeAAudioBridge.close()
        emitStatus(snapshot)

        if (fmt != null) {
            reconfigureNormalSinkAfterFallback(
                fmt = fmt,
                bufferSize = bufSize,
                outputChannels = channels,
                volume = vol,
                fromHandleBuffer = fromHandleBuffer,
                listenerRef = listenerRef,
            )
        }
    }

    private fun reconfigureNormalSinkAfterFallback(
        fmt: Format,
        bufferSize: Int,
        outputChannels: IntArray?,
        volume: Float,
        fromHandleBuffer: Boolean,
        listenerRef: AudioSink.Listener?,
    ) {
        try {
            super.configure(fmt, bufferSize, outputChannels)
            super.setPreferredDevice(null)
            super.setVolume(volume)
            super.play()
        } catch (err: Throwable) {
            if (fromHandleBuffer) {
                when (err) {
                    is AudioSink.InitializationException,
                    is AudioSink.WriteException -> throw err
                    else -> throw AudioSink.WriteException(-899, fmt, false)
                }
            } else {
                val sinkEx = (err as? Exception) ?: AudioSink.WriteException(-899, fmt, true)
                listenerRef?.onAudioSinkError(sinkEx)
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun tryActivateApi34PreferredBtMixer(
        device: AudioDeviceInfo,
        format: Format,
        negotiatedBtRate: Int?,
    ): Boolean {
        return runCatching {
            val supported = audioManager.getSupportedMixerAttributes(device)
            if (supported.isEmpty()) return@runCatching false
            val targetRate = format.sampleRate.takeIf { it > 0 } ?: negotiatedBtRate ?: 48_000
            val chosen = supported.firstOrNull { attr ->
                attr.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT &&
                    attr.format.sampleRate == targetRate
            } ?: supported.firstOrNull { attr ->
                attr.format.sampleRate == targetRate &&
                    (attr.format.encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED ||
                        attr.format.encoding == AudioFormat.ENCODING_PCM_32BIT ||
                        attr.format.encoding == AudioFormat.ENCODING_PCM_FLOAT)
            } ?: supported.firstOrNull { attr ->
                attr.format.sampleRate == targetRate
            } ?: return@runCatching false

            val res = audioManager.setPreferredMixerAttributes(platformMusicAudioAttrs, device, chosen)
            if (res) {
                synchronized(stateLock) {
                    activeMixerDevice = device
                    activeMixerPlatformAttrs = platformMusicAudioAttrs
                }
                true
            } else {
                false
            }
        }.getOrDefault(false)
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun tryActivateApi34BitPerfectMixer(
        device: AudioDeviceInfo,
        format: Format,
    ): Boolean {
        return runCatching {
            val desiredEncoding = toPlatformAudioFormatEncoding(format.pcmEncoding) ?: return@runCatching false
            val targetMask = if (format.channelCount == 1) {
                AudioFormat.CHANNEL_OUT_MONO
            } else {
                AudioFormat.CHANNEL_OUT_STEREO
            }
            val supported = audioManager.getSupportedMixerAttributes(device)
            val chosen = supported.firstOrNull { attr ->
                attr.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT &&
                    attr.format.sampleRate == format.sampleRate &&
                    attr.format.encoding == desiredEncoding &&
                    (attr.format.channelMask == targetMask || attr.format.channelCount == format.channelCount)
            } ?: supported.firstOrNull { attr ->
                attr.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT &&
                    attr.format.sampleRate == format.sampleRate
            } ?: return@runCatching false

            val res = audioManager.setPreferredMixerAttributes(platformMusicAudioAttrs, device, chosen)
            if (res) {
                synchronized(stateLock) {
                    activeMixerDevice = device
                    activeMixerPlatformAttrs = platformMusicAudioAttrs
                }
                true
            } else {
                false
            }
        }.getOrDefault(false)
    }

    private fun clearMixerPreferenceLocked() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val dev = activeMixerDevice
            val attrs = activeMixerPlatformAttrs
            if (dev != null && attrs != null) {
                runCatching { audioManager.clearPreferredMixerAttributes(attrs, dev) }
            }
        }
        activeMixerDevice = null
        activeMixerPlatformAttrs = null
    }

    private fun releaseExclusiveResourcesOnly() {
        val shouldCloseNative = synchronized(stateLock) {
            clearMixerPreferenceLocked()
            val wasNative = usingNativeAAudio || pendingNativeClose
            usingNativeAAudio = false
            nativeStreamStarted = false
            nativeEnded = false
            nativeEosRequestedAtMs = 0L
            nativeInputPcmEncoding = C.ENCODING_INVALID
            nativeTargetFormatCode = 0
            basePresentationUs = C.TIME_UNSET
            pendingNativeClose = false
            pendingNormalSinkFallback = false
            pendingMixerReset = false
            wasNative
        }
        if (shouldCloseNative) {
            NativeAAudioBridge.close()
        }
    }

    private fun refreshIdleStatus() {
        val snapshot = synchronized(stateLock) {
            snapshotIdleStatusLocked()
        }
        emitStatus(snapshot)
    }

    private fun snapshotIdleStatusLocked(): StatusSnapshot {
        val device = deviceMonitor.connectedDevice.value
        val bitPerfectActive = activeTransportMode == UsbDacTransportMode.BIT_PERFECT_MIXER ||
            activeTransportMode == UsbDacTransportMode.AAUDIO_EXCLUSIVE
        return snapshotStatusLocked(
            activeDevice = device,
            mode = if (device == null) UsbDacTransportMode.NORMAL_MIXER else activeTransportMode,
            bitPerfect = device != null && bitPerfectActive && usbBitPerfectEnabled,
            sampleRate = activeSampleRateHz,
            bitDepth = activeBitDepth,
            message = buildIdleMessageLocked(device),
        )
    }

    private fun buildIdleMessageLocked(device: UsbDacDeviceSummary?): String {
        return when {
            device == null -> "USB DAC tidak terhubung"
            !usbBitPerfectEnabled -> "${device.productName} terhubung (mode normal)"
            device.needsUsbPermission -> "${device.productName} · butuh izin USB"
            activeTransportMode == UsbDacTransportMode.AAUDIO_EXCLUSIVE ->
                "Bit-Perfect · AAudio Exclusive (${device.productName})"
            activeTransportMode == UsbDacTransportMode.BIT_PERFECT_MIXER ->
                "Bit-Perfect · Android Mixer (${device.productName})"
            activeTransportMode == UsbDacTransportMode.USB_LEGACY_FALLBACK ->
                "USB Fallback (${device.productName})"
            else -> "${device.productName} siap untuk Bit-Perfect"
        }
    }

    private fun snapshotStatusLocked(
        activeDevice: UsbDacDeviceSummary?,
        mode: UsbDacTransportMode,
        bitPerfect: Boolean,
        sampleRate: Int?,
        bitDepth: Int?,
        message: String,
    ): StatusSnapshot {
        return StatusSnapshot(
            enabled = usbBitPerfectEnabled,
            activeDevice = activeDevice,
            mode = mode,
            bitPerfect = bitPerfect,
            sampleRate = sampleRate,
            bitDepth = bitDepth,
            message = message,
        )
    }

    private fun emitStatus(snapshot: StatusSnapshot) {
        onBitPerfectBypassChanged(snapshot.bitPerfect)
        onStatusChanged(
            UsbDacRuntimeStatus(
                enabled = snapshot.enabled,
                activeDevice = snapshot.activeDevice,
                mode = snapshot.mode,
                isBitPerfectActive = snapshot.bitPerfect,
                activeSampleRateHz = snapshot.sampleRate,
                activeBitDepth = snapshot.bitDepth,
                statusMessage = snapshot.message,
            ),
        )
    }

    private fun writeNativeAudioBuffer(buffer: ByteBuffer): Int {
        val (inputEncoding, targetFormatCode) = synchronized(stateLock) {
            nativeInputPcmEncoding to nativeTargetFormatCode
        }
        if (isExactNativePassThrough(inputEncoding, targetFormatCode)) {
            return NativeAAudioBridge.writeBuffer(buffer)
        }
        val inSampleBytes = pcmBytesPerSample(inputEncoding)
        val outSampleBytes = nativeTargetBytesPerSample(targetFormatCode)
        val remaining = buffer.remaining()
        if (remaining <= 0) return 0
        if (inSampleBytes <= 0 || outSampleBytes <= 0) {
            Log.w(TAG, "Refusing mismatched PCM write (in=$inputEncoding, out=$targetFormatCode)")
            return 0
        }
        if (remaining < inSampleBytes) {
            Log.w(TAG, "Dropping partial trailing frame ($remaining < $inSampleBytes bytes)")
            buffer.position(buffer.limit())
            return 0
        }
        val sampleCount = remaining / inSampleBytes
        val neededOutBytes = sampleCount * outSampleBytes
        var scratch = pcmConvertScratchBuffer
        if (scratch == null || scratch.capacity() < neededOutBytes) {
            scratch = ByteBuffer.allocateDirect(maxOf(neededOutBytes, 16_384))
                .order(ByteOrder.LITTLE_ENDIAN)
            pcmConvertScratchBuffer = scratch
        }
        scratch.clear()
        val origPos = buffer.position()
        convertPcmSamplesToNativeTarget(
            source = buffer,
            inputPcmEncoding = inputEncoding,
            targetFormatCode = targetFormatCode,
            dest = scratch,
        )
        scratch.flip()
        val writtenOutBytes = NativeAAudioBridge.writeBuffer(scratch)
        if (writtenOutBytes > 0) {
            val writtenSamples = writtenOutBytes / outSampleBytes
            val consumedInBytes = (writtenSamples * inSampleBytes).coerceAtMost(remaining)
            buffer.position(origPos + consumedInBytes)
        }
        return writtenOutBytes
    }

    private fun toPlatformAudioFormatEncoding(pcmEncoding: Int): Int? {
        return when (pcmEncoding) {
            C.ENCODING_PCM_16BIT -> AudioFormat.ENCODING_PCM_16BIT
            C.ENCODING_PCM_FLOAT -> AudioFormat.ENCODING_PCM_FLOAT
            C.ENCODING_PCM_24BIT -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) AudioFormat.ENCODING_PCM_24BIT_PACKED else null
            C.ENCODING_PCM_32BIT -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) AudioFormat.ENCODING_PCM_32BIT else null
            else -> null
        }
    }

    private fun resetSilenceTracker() {
        silentStartPresentationUs = C.TIME_UNSET
        lastMeasuredPresentationUs = C.TIME_UNSET
        if (isSilenceReported) {
            isSilenceReported = false
            onSilenceStateChanged?.invoke(false)
        }
    }

    private fun evaluateSilenceFromPcm(
        buffer: ByteBuffer,
        pcmEncoding: Int,
        presentationTimeUs: Long,
    ) {
        if (!buffer.hasRemaining()) return
        if (presentationTimeUs != C.TIME_UNSET && presentationTimeUs == lastMeasuredPresentationUs) {
            return
        }
        lastMeasuredPresentationUs = presentationTimeUs
        val levelDb = computeBufferRmsDbfs(buffer, pcmEncoding) ?: return
        if (levelDb < SILENCE_ENTER_THRESHOLD_DBFS) {
            if (silentStartPresentationUs == C.TIME_UNSET || presentationTimeUs < silentStartPresentationUs) {
                silentStartPresentationUs = presentationTimeUs
            } else if (presentationTimeUs - silentStartPresentationUs >= SILENCE_MIN_HOLD_US) {
                if (!isSilenceReported) {
                    isSilenceReported = true
                    onSilenceStateChanged?.invoke(true)
                }
            }
        } else if (levelDb >= SILENCE_EXIT_THRESHOLD_DBFS) {
            silentStartPresentationUs = C.TIME_UNSET
            if (isSilenceReported) {
                isSilenceReported = false
                onSilenceStateChanged?.invoke(false)
            }
        }
    }

    private fun pcmEncodingToBitDepth(pcmEncoding: Int): Int? {
        return when (pcmEncoding) {
            C.ENCODING_PCM_8BIT -> 8
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> 16
            C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 24
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN -> 32
            else -> null
        }
    }

    companion object {
        private const val TAG = "BitPerfectRoutingSink"
        const val SILENCE_ENTER_THRESHOLD_DBFS = -45.0f
        const val SILENCE_EXIT_THRESHOLD_DBFS = -43.5f
        private const val SILENCE_MIN_HOLD_US = 180_000L
        const val NATIVE_EOS_DRAIN_TIMEOUT_MS = 2_000L

        internal fun matchesApi34BitPerfectMixerAttributes(
            mixerBehavior: Int,
            attrSampleRate: Int,
            attrEncoding: Int,
            targetSampleRate: Int,
            targetPlatformEncoding: Int?,
        ): Boolean {
            if (mixerBehavior != AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT) return false
            val rateOk = targetSampleRate <= 0 || attrSampleRate == targetSampleRate
            val encodingOk = targetPlatformEncoding != null && attrEncoding == targetPlatformEncoding
            return rateOk && encodingOk
        }

        internal fun shouldRejectFloatForUsbNativeAAudio(
            usbBitPerfectEnabled: Boolean,
            pcmEncoding: Int,
            hasUsbDevice: Boolean,
            activeRouteType: AudioOutputRouteType?,
            hasApi34BitPerfectMixer: Boolean,
            nativeAAudioAvailable: Boolean,
        ): Boolean {
            if (!usbBitPerfectEnabled) return false
            if (pcmEncoding != C.ENCODING_PCM_FLOAT) return false
            if (!hasUsbDevice || !nativeAAudioAvailable) return false
            if (activeRouteType != null && activeRouteType != AudioOutputRouteType.USB_DAC) return false
            if (hasApi34BitPerfectMixer) return false
            return true
        }

        internal data class NativeAAudioCandidate(
            val formatCode: Int,
            val bitDepth: Int,
        )

        internal fun isNativePlaybackDrained(
            nativeDrained: Boolean,
            eosRequestedAtMs: Long,
            nowElapsedMs: Long,
            maxDrainTimeoutMs: Long = NATIVE_EOS_DRAIN_TIMEOUT_MS,
        ): Boolean {
            if (nativeDrained) return true
            if (eosRequestedAtMs <= 0L) return false
            return (nowElapsedMs - eosRequestedAtMs) >= maxDrainTimeoutMs
        }

        internal fun isExactNativePassThrough(inputPcmEncoding: Int, targetFormatCode: Int): Boolean {
            return when (inputPcmEncoding) {
                C.ENCODING_PCM_16BIT -> targetFormatCode == NativeAAudioBridge.FORMAT_PCM_I16
                C.ENCODING_PCM_24BIT -> targetFormatCode == NativeAAudioBridge.FORMAT_PCM_I24_PACKED
                C.ENCODING_PCM_32BIT -> targetFormatCode == NativeAAudioBridge.FORMAT_PCM_I32
                C.ENCODING_PCM_FLOAT -> targetFormatCode == NativeAAudioBridge.FORMAT_PCM_FLOAT
                else -> false
            }
        }

        internal fun selectUsbNativeAAudioCandidates(
            inputPcmEncoding: Int,
            deviceEncodings: IntArray,
            sdkInt: Int,
        ): List<NativeAAudioCandidate> {
            val i16 = NativeAAudioCandidate(NativeAAudioBridge.FORMAT_PCM_I16, 16)
            val i24 = if (sdkInt >= Build.VERSION_CODES.S) {
                NativeAAudioCandidate(NativeAAudioBridge.FORMAT_PCM_I24_PACKED, 24)
            } else {
                null
            }
            val i32 = if (sdkInt >= Build.VERSION_CODES.S) {
                NativeAAudioCandidate(NativeAAudioBridge.FORMAT_PCM_I32, 32)
            } else {
                null
            }
            val ordered = when (inputPcmEncoding) {
                C.ENCODING_PCM_16BIT -> listOfNotNull(i16, i32, i24)
                C.ENCODING_PCM_24BIT -> listOfNotNull(i24, i32, i16)
                C.ENCODING_PCM_32BIT -> listOfNotNull(i32, i24, i16)
                // Always prefer integer PCM for USB DAC exclusive/AAudio paths when ExoPlayer outputs float.
                C.ENCODING_PCM_FLOAT -> listOfNotNull(i32, i24, i16)
                else -> emptyList()
            }
            if (ordered.isEmpty() || deviceEncodings.isEmpty()) return ordered

            val supportedPlatform = ordered.filter { candidate ->
                when (candidate.formatCode) {
                    NativeAAudioBridge.FORMAT_PCM_I16 -> AudioFormat.ENCODING_PCM_16BIT in deviceEncodings
                    NativeAAudioBridge.FORMAT_PCM_I24_PACKED -> sdkInt >= Build.VERSION_CODES.S &&
                        AudioFormat.ENCODING_PCM_24BIT_PACKED in deviceEncodings
                    NativeAAudioBridge.FORMAT_PCM_I32 -> AudioFormat.ENCODING_PCM_32BIT in deviceEncodings
                    else -> false
                }
            }
            return supportedPlatform.ifEmpty { ordered }
        }

        private fun pcmBytesPerSample(pcmEncoding: Int): Int = when (pcmEncoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
            else -> 0
        }

        private fun nativeTargetBytesPerSample(formatCode: Int): Int = when (formatCode) {
            NativeAAudioBridge.FORMAT_PCM_I16 -> 2
            NativeAAudioBridge.FORMAT_PCM_I24_PACKED -> 3
            NativeAAudioBridge.FORMAT_PCM_I32, NativeAAudioBridge.FORMAT_PCM_FLOAT -> 4
            else -> 0
        }

        internal fun convertPcmSamplesToNativeTarget(
            source: ByteBuffer,
            inputPcmEncoding: Int,
            targetFormatCode: Int,
            dest: ByteBuffer,
        ) {
            val dup = source.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            dest.order(ByteOrder.LITTLE_ENDIAN)
            val inBps = pcmBytesPerSample(inputPcmEncoding)
            if (inBps <= 0) return
            val samples = dup.remaining() / inBps
            var pos = dup.position()
            for (s in 0 until samples) {
                val sampleInt32: Int = when (inputPcmEncoding) {
                    C.ENCODING_PCM_16BIT -> (dup.getShort(pos).toInt()) shl 16
                    C.ENCODING_PCM_24BIT -> {
                        val b0 = dup.get(pos).toInt() and 0xFF
                        val b1 = (dup.get(pos + 1).toInt() and 0xFF) shl 8
                        val b2 = dup.get(pos + 2).toInt() shl 16
                        (b0 or b1 or b2) shl 8
                    }
                    C.ENCODING_PCM_32BIT -> dup.getInt(pos)
                    C.ENCODING_PCM_FLOAT -> {
                        val raw = dup.getFloat(pos)
                        val f = if (raw.isFinite()) raw.coerceIn(-1.0f, 1.0f) else 0f
                        (f * 2147483647.0).roundToInt()
                    }
                    else -> 0
                }
                when (targetFormatCode) {
                    NativeAAudioBridge.FORMAT_PCM_I32 -> dest.putInt(sampleInt32)
                    NativeAAudioBridge.FORMAT_PCM_I24_PACKED -> {
                        val v24 = sampleInt32 shr 8
                        dest.put((v24 and 0xFF).toByte())
                        dest.put(((v24 shr 8) and 0xFF).toByte())
                        dest.put(((v24 shr 16) and 0xFF).toByte())
                    }
                    NativeAAudioBridge.FORMAT_PCM_I16 -> dest.putShort((sampleInt32 shr 16).toShort())
                }
                pos += inBps
            }
        }

        internal fun requiresWiredRouteReset(
            snapshotRouteType: AudioOutputRouteType,
            isBtHiRes: Boolean,
            internalDevicePinned: Boolean,
            activeMode: UsbDacTransportMode,
        ): Boolean {
            val isActiveUsbOrBtHiResRoute =
                snapshotRouteType == AudioOutputRouteType.USB_DAC ||
                    (snapshotRouteType == AudioOutputRouteType.BLUETOOTH_A2DP && isBtHiRes)
            if (isActiveUsbOrBtHiResRoute) return false
            return internalDevicePinned ||
                activeMode == UsbDacTransportMode.BIT_PERFECT_MIXER ||
                activeMode == UsbDacTransportMode.USB_LEGACY_FALLBACK
        }

        internal fun computeBufferRmsDbfs(buffer: ByteBuffer, pcmEncoding: Int): Float? {
            val dup = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            val start = dup.position()
            val remaining = dup.remaining()
            if (remaining <= 0) return null

            val sampleBytes = when (pcmEncoding) {
                C.ENCODING_PCM_16BIT -> 2
                C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_32BIT -> 4
                C.ENCODING_PCM_24BIT -> 3
                else -> return null
            }
            val totalSamples = remaining / sampleBytes
            if (totalSamples <= 0) return null

            val stepSamples = (totalSamples / 192).coerceAtLeast(1)
            var sumSq = 0.0
            var count = 0
            var sampleIndex = 0
            while (sampleIndex < totalSamples) {
                val byteIdx = start + sampleIndex * sampleBytes
                val normalized = when (pcmEncoding) {
                    C.ENCODING_PCM_16BIT -> dup.getShort(byteIdx).toDouble() / 32768.0
                    C.ENCODING_PCM_FLOAT -> {
                        val raw = dup.getFloat(byteIdx)
                        (if (raw.isFinite()) raw else 0f).toDouble().coerceIn(-1.0, 1.0)
                    }
                    C.ENCODING_PCM_32BIT -> dup.getInt(byteIdx).toDouble() / 2147483648.0
                    C.ENCODING_PCM_24BIT -> {
                        val b0 = dup.get(byteIdx).toInt() and 0xFF
                        val b1 = (dup.get(byteIdx + 1).toInt() and 0xFF) shl 8
                        val b2 = dup.get(byteIdx + 2).toInt() shl 16
                        (b0 or b1 or b2).toDouble() / 8388608.0
                    }
                    else -> 0.0
                }
                sumSq += normalized * normalized
                count++
                sampleIndex += stepSamples
            }
            if (count == 0) return null
            val rms = sqrt(sumSq / count)
            return if (rms <= 1e-7) -120f else (20.0 * log10(rms)).toFloat()
        }
    }
}
