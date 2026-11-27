package com.fahriadison.astral.core.audio

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.fahriadison.astral.core.model.UsbDacDeviceSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class UsbAudioDeviceMonitor(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val usbManager = appContext.getSystemService(Context.USB_SERVICE) as? UsbManager

    private val _connectedDevice = MutableStateFlow<UsbDacDeviceSummary?>(null)
    val connectedDevice: StateFlow<UsbDacDeviceSummary?> = _connectedDevice.asStateFlow()

    @Volatile
    var onUsbDeviceDisconnected: (() -> Unit)? = null

    @Volatile
    var onTopologyChanged: ((UsbDacDeviceSummary?) -> Unit)? = null

    private var activeAudioDeviceInfo: AudioDeviceInfo? = null

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            refreshState()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            val hadUsb = removedDevices.any { isUsbAudioDevice(it) }
            if (hadUsb) {
                NativeAAudioBridge.markDetached()
                onUsbDeviceDisconnected?.invoke()
            }
            refreshState()
        }
    }

    private val usbBroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_USB_PERMISSION -> refreshState()
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> refreshState()
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    NativeAAudioBridge.markDetached()
                    onUsbDeviceDisconnected?.invoke()
                    refreshState()
                }
            }
        }
    }

    private var registered = false

    fun start() {
        if (registered) return
        registered = true
        runCatching {
            audioManager?.registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
        }
        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        runCatching {
            ContextCompat.registerReceiver(
                appContext,
                usbBroadcastReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
        runCatching { refreshState() }
    }

    fun stop() {
        if (!registered) return
        registered = false
        runCatching { audioManager?.unregisterAudioDeviceCallback(deviceCallback) }
        runCatching { appContext.unregisterReceiver(usbBroadcastReceiver) }
    }

    fun currentAudioDeviceInfo(): AudioDeviceInfo? = activeAudioDeviceInfo

    fun requestUsbPermission(): Boolean {
        val mgr = usbManager ?: return false
        val target = findUsbAudioDevice() ?: return false
        if (mgr.hasPermission(target)) {
            refreshState()
            return true
        }
        val permIntent = Intent(ACTION_USB_PERMISSION).apply {
            setPackage(appContext.packageName)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pi = PendingIntent.getBroadcast(appContext, 4092, permIntent, flags)
        runCatching { mgr.requestPermission(target, pi) }
        return true
    }

    fun refreshState() {
        val outputDevices = runCatching {
            audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()
        }.getOrDefault(emptyArray())
        val audioDev = outputDevices.firstOrNull { isUsbAudioDevice(it) }
        activeAudioDeviceInfo = audioDev

        val rawUsb = findUsbAudioDevice()
        val mgr = usbManager
        val hasPerm = if (rawUsb != null && mgr != null) {
            runCatching { mgr.hasPermission(rawUsb) }.getOrDefault(false)
        } else {
            audioDev != null
        }

        val summary = if (audioDev != null) {
            UsbDacDeviceSummary(
                audioDeviceId = audioDev.id,
                usbDeviceId = rawUsb?.deviceId,
                productName = audioDev.productName?.toString()?.takeIf { it.isNotBlank() }
                    ?: rawUsb?.productName?.takeIf { it.isNotBlank() }
                    ?: "USB Audio DAC",
                supportedRates = audioDev.sampleRates.filter { it > 0 }.distinct().sorted(),
                supportedEncodings = audioDev.encodings.distinct(),
                needsUsbPermission = rawUsb != null && !hasPerm,
                usbPermissionGranted = hasPerm,
            )
        } else if (rawUsb != null) {
            UsbDacDeviceSummary(
                audioDeviceId = 0,
                usbDeviceId = rawUsb.deviceId,
                productName = rawUsb.productName?.takeIf { it.isNotBlank() } ?: "USB Audio DAC",
                needsUsbPermission = !hasPerm,
                usbPermissionGranted = hasPerm,
            )
        } else {
            null
        }

        _connectedDevice.value = summary
        onTopologyChanged?.invoke(summary)
    }

    private fun isUsbAudioDevice(info: AudioDeviceInfo): Boolean {
        return info.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
            info.type == AudioDeviceInfo.TYPE_USB_HEADSET
    }

    private fun findUsbAudioDevice(): UsbDevice? {
        val mgr = usbManager ?: return null
        val devices = runCatching { mgr.deviceList.values }.getOrNull() ?: return null
        return devices.firstOrNull { dev ->
            (0 until dev.interfaceCount).any { idx ->
                val intf = dev.getInterface(idx)
                intf.interfaceClass == UsbConstants.USB_CLASS_AUDIO
            }
        }
    }

    companion object {
        private const val ACTION_USB_PERMISSION = "com.fahriadison.astral.action.USB_AUDIO_PERMISSION"
    }
}
