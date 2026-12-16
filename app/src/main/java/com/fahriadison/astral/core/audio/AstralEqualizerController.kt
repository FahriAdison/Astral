package com.fahriadison.astral.core.audio

import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import com.fahriadison.astral.core.datastore.UserPreferencesRepository
import com.fahriadison.astral.core.model.EqConfig
import com.fahriadison.astral.core.model.EqConstants
import com.fahriadison.astral.core.model.EqPresets
import com.fahriadison.astral.core.model.EqualizerRuntimeStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.roundToInt

class AstralEqualizerController(
    private val preferencesRepository: UserPreferencesRepository,
) {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, throwable ->
            Log.e("AstralEqualizerController", "Uncaught coroutine error", throwable)
        },
    )
    private val effectMutex = Mutex()

    private val _eqConfig = MutableStateFlow(EqConfig())
    val eqConfig: StateFlow<EqConfig> = _eqConfig.asStateFlow()

    private val _status = MutableStateFlow(
        EqualizerRuntimeStatus(
            isSupported = true,
            usingDynamicsProcessing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P,
            usingLegacyEqualizer = Build.VERSION.SDK_INT < Build.VERSION_CODES.P,
        ),
    )
    val status: StateFlow<EqualizerRuntimeStatus> = _status.asStateFlow()

    @Volatile
    private var latestRequestedSessionId: Int = 0
    @Volatile
    private var bitPerfectBypass: Boolean = false
    @Volatile
    private var audioBoostPercent: Int = 100
    @Volatile
    private var replayGainEnabled: Boolean = false
    @Volatile
    private var replayGainDb: Float = 0f
    private val _replayGainStatus = MutableStateFlow<Float?>(null)
    val replayGainStatus: StateFlow<Float?> = _replayGainStatus.asStateFlow()
    private var activeSessionId: Int = 0
    private var dynamicsProcessing: DynamicsProcessing? = null
    private var legacyEqualizer: Equalizer? = null

    init {
        scope.launch {
            preferencesRepository.eqConfigFlow
                .catch { e ->
                    if (e is CancellationException) throw e
                }
                .collect { stored ->
                    _eqConfig.value = stored
                    effectMutex.withLock {
                        runCatching { applyConfigToActiveEffect(stored) }
                    }
                }
        }
        scope.launch {
            preferencesRepository.preferences
                .map { it.audioBoostPercent }
                .distinctUntilChanged()
                .catch { e ->
                    if (e is CancellationException) throw e
                }
                .collect { boost ->
                    audioBoostPercent = boost
                    effectMutex.withLock {
                        runCatching { applyConfigToActiveEffect(_eqConfig.value) }
                    }
                }
        }
    }

    fun attachToAudioSession(sessionId: Int) {
        if (sessionId <= 0) return
        latestRequestedSessionId = sessionId
        scope.launch {
            effectMutex.withLock {
                if (latestRequestedSessionId != sessionId) return@withLock
                if (activeSessionId == sessionId && (dynamicsProcessing != null || legacyEqualizer != null)) {
                    applyConfigToActiveEffect(_eqConfig.value)
                    return@withLock
                }
                releaseEffectsOnly()
                activeSessionId = sessionId
                initEffectsForSession(sessionId, _eqConfig.value)
            }
        }
    }

    fun detachSession(sessionId: Int) {
        if (sessionId == 0 || latestRequestedSessionId == sessionId) {
            latestRequestedSessionId = 0
        }
        scope.launch {
            effectMutex.withLock {
                if (sessionId != 0 && activeSessionId != sessionId) return@withLock
                releaseEffectsOnly()
                activeSessionId = 0
                _status.update {
                    it.copy(isAttached = false, sessionId = 0)
                }
            }
        }
    }

    fun setBitPerfectBypass(bypass: Boolean) {
        if (bitPerfectBypass == bypass) return
        bitPerfectBypass = bypass
        val current = _eqConfig.value
        scope.launch {
            effectMutex.withLock {
                applyConfigToActiveEffect(current)
            }
        }
    }


    fun setReplayGain(enabled: Boolean, gainDb: Float) {
        val sanitized = if (enabled && gainDb.isFinite()) gainDb.coerceIn(-18f, 18f) else 0f
        if (replayGainEnabled == enabled && abs(replayGainDb - sanitized) < 0.01f) return
        replayGainEnabled = enabled
        replayGainDb = sanitized
        _replayGainStatus.value = if (enabled) sanitized else null
        val current = _eqConfig.value
        scope.launch {
            effectMutex.withLock {
                applyConfigToActiveEffect(current)
            }
        }
    }

    fun updateLivePreview(config: EqConfig) {
        val normalized = normalizeConfig(config)
        _eqConfig.value = normalized
        scope.launch {
            effectMutex.withLock {
                applyConfigToActiveEffect(normalized)
            }
        }
    }

    fun commitConfig(config: EqConfig) {
        val normalized = normalizeConfig(config)
        _eqConfig.value = normalized
        scope.launch {
            effectMutex.withLock {
                applyConfigToActiveEffect(normalized)
            }
            preferencesRepository.setEqConfig(normalized)
        }
    }

    fun reset(keepEnabled: Boolean = true) {
        val next = EqConfig(
            enabled = if (keepEnabled) _eqConfig.value.enabled else false,
            presetId = EqPresets.Flat.id,
            bandGainsDb = EqConstants.FLAT_BANDS,
            preampDb = 0f,
        )
        commitConfig(next)
    }

    private fun normalizeConfig(config: EqConfig): EqConfig {
        val bands = List(EqConstants.BAND_COUNT) { idx ->
            (config.bandGainsDb.getOrNull(idx) ?: 0f)
                .coerceIn(EqConstants.MIN_BAND_GAIN_DB, EqConstants.MAX_BAND_GAIN_DB)
        }
        val preamp = config.preampDb.coerceIn(EqConstants.MIN_PREAMP_DB, EqConstants.MAX_PREAMP_DB)
        val matchedPreset = EqPresets.matchingPresetId(bands, preamp)
        val resolvedPresetId = if (matchedPreset == "custom" && config.presetId.startsWith("custom_")) {
            config.presetId
        } else {
            matchedPreset
        }
        return config.copy(
            bandGainsDb = bands,
            preampDb = preamp,
            presetId = resolvedPresetId,
        )
    }

    private fun initEffectsForSession(sessionId: Int, config: EqConfig) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            initDynamicsProcessing(sessionId, config)
        } else {
            initLegacyEqualizer(sessionId, config)
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun initDynamicsProcessing(sessionId: Int, config: EqConfig) {
        try {
            val dpConfig = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                2,
                true,
                EqConstants.BAND_COUNT,
                false,
                0,
                false,
                0,
                true,
            ).build()

            val dp = DynamicsProcessing(0, sessionId, dpConfig)
            // Root cause guard: previous 10:1 / 1ms / -0.5 dB limiter let transients and stacked
            // EQ + Gain Boost exceed 0 dBFS, causing hard-clipping crackle on wired headsets.
            val safetyLimiter = DynamicsProcessing.Limiter(
                true,
                true,
                0,
                LIMITER_ATTACK_TIME_MS,
                LIMITER_RELEASE_TIME_MS,
                LIMITER_RATIO,
                LIMITER_THRESHOLD_DB,
                LIMITER_POST_GAIN_DB,
            )
            dp.setLimiterAllChannelsTo(safetyLimiter)
            dynamicsProcessing = dp
            applyToDynamicsProcessing(dp, config)
            _status.value = EqualizerRuntimeStatus(
                isSupported = true,
                usingDynamicsProcessing = true,
                usingLegacyEqualizer = false,
                isAttached = true,
                sessionId = sessionId,
                errorMessage = null,
            )
        } catch (t: Throwable) {
            runCatching { dynamicsProcessing?.release() }
            dynamicsProcessing = null
            _status.value = EqualizerRuntimeStatus(
                isSupported = true,
                usingDynamicsProcessing = true,
                usingLegacyEqualizer = false,
                isAttached = false,
                sessionId = sessionId,
                errorMessage = t.message ?: "Hardware EQ tidak mendukung sesi audio ini.",
            )
        }
    }

    private fun initLegacyEqualizer(sessionId: Int, config: EqConfig) {
        try {
            val eq = Equalizer(0, sessionId)
            legacyEqualizer = eq
            applyToLegacyEqualizer(eq, config)
            _status.value = EqualizerRuntimeStatus(
                isSupported = true,
                usingDynamicsProcessing = false,
                usingLegacyEqualizer = true,
                isAttached = true,
                sessionId = sessionId,
                errorMessage = null,
            )
        } catch (t: Throwable) {
            runCatching { legacyEqualizer?.release() }
            legacyEqualizer = null
            _status.value = EqualizerRuntimeStatus(
                isSupported = false,
                usingDynamicsProcessing = false,
                usingLegacyEqualizer = true,
                isAttached = false,
                sessionId = sessionId,
                errorMessage = t.message ?: "Equalizer sistem tidak tersedia.",
            )
        }
    }

    private fun applyConfigToActiveEffect(config: EqConfig) {
        val effectiveConfig = if (bitPerfectBypass) config.copy(enabled = false) else config
        val effectiveRgDb = if (!bitPerfectBypass && replayGainEnabled) replayGainDb else 0f
        val rgActive = !bitPerfectBypass && replayGainEnabled
        val boostActive = !bitPerfectBypass && audioBoostPercent > 100
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val boostDb = computeBoostGainDb(
                audioBoostPercent = audioBoostPercent,
                bitPerfectBypass = bitPerfectBypass,
                hasLimiter = true,
            )
            dynamicsProcessing?.let { dp ->
                runCatching {
                    applyToDynamicsProcessing(
                        dp = dp,
                        config = effectiveConfig,
                        rgActive = rgActive,
                        rgGainDb = effectiveRgDb,
                        boostActive = boostActive,
                        boostGainDb = boostDb,
                    )
                }
            }
        } else {
            val boostDb = computeBoostGainDb(
                audioBoostPercent = audioBoostPercent,
                bitPerfectBypass = bitPerfectBypass,
                hasLimiter = false,
            )
            legacyEqualizer?.let { eq ->
                runCatching {
                    applyToLegacyEqualizer(
                        eq = eq,
                        config = effectiveConfig,
                        rgActive = rgActive,
                        rgGainDb = effectiveRgDb,
                        boostActive = boostActive,
                        boostGainDb = boostDb,
                    )
                }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun applyToDynamicsProcessing(
        dp: DynamicsProcessing,
        config: EqConfig,
        rgActive: Boolean = !bitPerfectBypass && replayGainEnabled,
        rgGainDb: Float = if (rgActive) replayGainDb else 0f,
        boostActive: Boolean = !bitPerfectBypass && audioBoostPercent > 100,
        boostGainDb: Float = computeBoostGainDb(audioBoostPercent, bitPerfectBypass, hasLimiter = true),
    ) {
        val preamp = if (config.enabled) config.preampDb else 0f
        val totalInputGainDb = computeSafeTotalInputGainDb(
            preampDb = preamp,
            rgGainDb = rgGainDb,
            boostGainDb = boostGainDb,
        )
        dp.setInputGainAllChannelsTo(totalInputGainDb)
        for (bandIndex in 0 until EqConstants.BAND_COUNT) {
            val cutoffHz = EqConstants.CUTOFF_FREQUENCIES_HZ[bandIndex]
            val gainDb = if (config.enabled) config.bandGainsDb[bandIndex] else 0f
            val band = DynamicsProcessing.EqBand(true, cutoffHz, gainDb)
            dp.setPreEqBandAllChannelsTo(bandIndex, band)
        }
        dp.enabled = config.enabled || rgActive || boostActive
    }

    private fun applyToLegacyEqualizer(
        eq: Equalizer,
        config: EqConfig,
        rgActive: Boolean = !bitPerfectBypass && replayGainEnabled,
        rgGainDb: Float = if (rgActive) replayGainDb else 0f,
        boostActive: Boolean = !bitPerfectBypass && audioBoostPercent > 100,
        // Legacy Equalizer has no limiter: cap boost at +3 dB and net gain at +4.5 dB to avoid clipping.
        boostGainDb: Float = computeBoostGainDb(audioBoostPercent, bitPerfectBypass, hasLimiter = false),
    ) {
        val bandCount = eq.numberOfBands.toInt()
        val range = eq.bandLevelRange
        val minMb = range.getOrNull(0)?.toInt() ?: -1500
        val maxMb = range.getOrNull(1)?.toInt() ?: 1500
        val preamp = if (config.enabled) config.preampDb else 0f
        for (b in 0 until bandCount) {
            val centerHz = (eq.getCenterFreq(b.toShort()) / 1000f).coerceAtLeast(20f)
            val bandGain = if (config.enabled) sampleTenBandGainAt(config.bandGainsDb, centerHz) else 0f
            val gainDb = computeLegacyBandGainDb(
                bandGainDb = bandGain,
                preampDb = preamp,
                rgGainDb = rgGainDb,
                boostGainDb = boostGainDb,
            )
            val targetMb = (gainDb * 100f).roundToInt().coerceIn(minMb, maxMb).toShort()
            eq.setBandLevel(b.toShort(), targetMb)
        }
        eq.enabled = config.enabled || rgActive || boostActive
    }

    private fun sampleTenBandGainAt(gainsDb: List<Float>, freqHz: Float): Float {
        val logFreq = ln(freqHz.toDouble())
        var bestIdx = 0
        var bestDist = Double.MAX_VALUE
        EqConstants.CENTER_FREQUENCIES_HZ.forEachIndexed { idx, center ->
            val d = abs(ln(center.toDouble()) - logFreq)
            if (d < bestDist) {
                bestDist = d
                bestIdx = idx
            }
        }
        return gainsDb.getOrElse(bestIdx) { 0f }
    }

    private fun releaseEffectsOnly() {
        runCatching { dynamicsProcessing?.release() }
        dynamicsProcessing = null
        runCatching { legacyEqualizer?.release() }
        legacyEqualizer = null
    }

    companion object {
        internal const val LIMITER_ATTACK_TIME_MS = 0.1f
        internal const val LIMITER_RELEASE_TIME_MS = 80f
        internal const val LIMITER_RATIO = 100f
        internal const val LIMITER_THRESHOLD_DB = -1.0f
        internal const val LIMITER_POST_GAIN_DB = 0f
        internal const val MAX_SAFE_TOTAL_INPUT_GAIN_DB = 12f
        internal const val MAX_LEGACY_NET_GAIN_DB = 4.5f

        internal fun computeBoostGainDb(
            audioBoostPercent: Int,
            bitPerfectBypass: Boolean,
            hasLimiter: Boolean,
        ): Float {
            if (bitPerfectBypass || audioBoostPercent <= 100) return 0f
            val maxBoostDb = if (hasLimiter) 6.02f else 3f
            return (20f * log10(audioBoostPercent / 100f)).coerceIn(0f, maxBoostDb)
        }

        internal fun computeSafeTotalInputGainDb(
            preampDb: Float,
            rgGainDb: Float,
            boostGainDb: Float,
        ): Float {
            return (preampDb + rgGainDb + boostGainDb).coerceIn(-24f, MAX_SAFE_TOTAL_INPUT_GAIN_DB)
        }

        internal fun computeLegacyBandGainDb(
            bandGainDb: Float,
            preampDb: Float,
            rgGainDb: Float,
            boostGainDb: Float,
        ): Float {
            return (bandGainDb + preampDb + rgGainDb + boostGainDb).coerceIn(-15f, MAX_LEGACY_NET_GAIN_DB)
        }
    }
}
