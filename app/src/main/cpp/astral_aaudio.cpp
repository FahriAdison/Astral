#include <aaudio/AAudio.h>
#include <android/log.h>
#include <jni.h>
#include <atomic>
#include <cstdint>
#include <mutex>

#define LOG_TAG "AstralAAudio"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

struct StreamHolder {
    std::mutex mutex;
    AAudioStream *stream = nullptr;
    int32_t sampleRate = 0;
    int32_t channelCount = 0;
    int32_t bytesPerFrame = 0;
    int32_t sharingMode = 0;
    int64_t framesWrittenBase = 0;
    std::atomic<bool> detached{false};
};

StreamHolder gHolder;

int32_t bytesPerSampleForFormat(int32_t fmt) {
    switch (fmt) {
        case 1: // AAUDIO_FORMAT_PCM_I16
            return 2;
        case 2: // AAUDIO_FORMAT_PCM_FLOAT
        case 4: // AAUDIO_FORMAT_PCM_I32
            return 4;
        case 3: // AAUDIO_FORMAT_PCM_I24_PACKED
            return 3;
        default:
            return 0;
    }
}

aaudio_format_t toAAudioFormat(int32_t formatCode) {
    switch (formatCode) {
        case 1:
            return AAUDIO_FORMAT_PCM_I16;
        case 2:
            return AAUDIO_FORMAT_PCM_FLOAT;
        case 3:
            return static_cast<aaudio_format_t>(3); // PCM_I24_PACKED (API 31+)
        case 4:
            return static_cast<aaudio_format_t>(4); // PCM_I32 (API 31+)
        default:
            return AAUDIO_FORMAT_INVALID;
    }
}

void closeStreamLocked() {
    if (gHolder.stream != nullptr) {
        AAudioStream_requestStop(gHolder.stream);
        AAudioStream_close(gHolder.stream);
        gHolder.stream = nullptr;
    }
    gHolder.sampleRate = 0;
    gHolder.channelCount = 0;
    gHolder.bytesPerFrame = 0;
    gHolder.sharingMode = 0;
    gHolder.framesWrittenBase = 0;
}

} // namespace

extern "C" {

JNIEXPORT jint JNICALL
Java_com_fahriadison_astral_core_audio_NativeAAudioBridge_nativeOpen(
        JNIEnv *,
        jobject,
        jint deviceId,
        jint sampleRate,
        jint channelCount,
        jint formatCode,
        jboolean requireExclusive) {
    std::lock_guard<std::mutex> lock(gHolder.mutex);
    closeStreamLocked();
    gHolder.detached.store(false);

    aaudio_format_t targetFormat = toAAudioFormat(formatCode);
    int32_t sampleBytes = bytesPerSampleForFormat(formatCode);
    if (targetFormat == AAUDIO_FORMAT_INVALID || sampleBytes <= 0 || sampleRate <= 0 || channelCount <= 0) {
        return -1000;
    }

    AAudioStreamBuilder *builder = nullptr;
    aaudio_result_t res = AAudio_createStreamBuilder(&builder);
    if (res != AAUDIO_OK || builder == nullptr) {
        return res;
    }

    if (deviceId > 0) {
        AAudioStreamBuilder_setDeviceId(builder, deviceId);
    }
    AAudioStreamBuilder_setDirection(builder, AAUDIO_DIRECTION_OUTPUT);
    AAudioStreamBuilder_setSampleRate(builder, sampleRate);
    AAudioStreamBuilder_setChannelCount(builder, channelCount);
    AAudioStreamBuilder_setFormat(builder, targetFormat);
    AAudioStreamBuilder_setPerformanceMode(builder, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
    AAudioStreamBuilder_setSharingMode(
            builder,
            requireExclusive ? AAUDIO_SHARING_MODE_EXCLUSIVE : AAUDIO_SHARING_MODE_SHARED);

    int32_t targetCap = sampleRate / 10;
    if (targetCap < 2048) targetCap = 2048;
    AAudioStreamBuilder_setBufferCapacityInFrames(builder, targetCap);

    AAudioStream *stream = nullptr;
    res = AAudioStreamBuilder_openStream(builder, &stream);
    AAudioStreamBuilder_delete(builder);

    if (res != AAUDIO_OK || stream == nullptr) {
        return res != AAUDIO_OK ? res : -1001;
    }

    int32_t actualRate = AAudioStream_getSampleRate(stream);
    int32_t actualCh = AAudioStream_getChannelCount(stream);
    aaudio_format_t actualFmt = AAudioStream_getFormat(stream);
    aaudio_sharing_mode_t actualShare = AAudioStream_getSharingMode(stream);

    if (actualRate != sampleRate || actualCh != channelCount || actualFmt != targetFormat) {
        AAudioStream_close(stream);
        return -1002;
    }
    if (requireExclusive && actualShare != AAUDIO_SHARING_MODE_EXCLUSIVE) {
        AAudioStream_close(stream);
        return -1003;
    }

    // Root cause guard: LOW_LATENCY defaults active buffer size to ~2 bursts (2-4ms),
    // which causes underrun crackle on USB-C wired earphones/dongles during UI/decoder load.
    int32_t framesPerBurst = AAudioStream_getFramesPerBurst(stream);
    int32_t capacityFrames = AAudioStream_getBufferCapacityInFrames(stream);
    int32_t targetBufferFrames = sampleRate / 25;
    if (framesPerBurst > 0 && framesPerBurst * 4 > targetBufferFrames) {
        targetBufferFrames = framesPerBurst * 4;
    }
    if (capacityFrames > 0 && targetBufferFrames > capacityFrames) {
        targetBufferFrames = capacityFrames;
    }
    if (targetBufferFrames > 0) {
        AAudioStream_setBufferSizeInFrames(stream, targetBufferFrames);
    }

    gHolder.stream = stream;
    gHolder.sampleRate = actualRate;
    gHolder.channelCount = actualCh;
    gHolder.bytesPerFrame = sampleBytes * actualCh;
    gHolder.sharingMode = static_cast<int32_t>(actualShare);
    gHolder.framesWrittenBase = 0;

    return actualShare == AAUDIO_SHARING_MODE_EXCLUSIVE ? 1 : 2;
}

JNIEXPORT jint JNICALL
Java_com_fahriadison_astral_core_audio_NativeAAudioBridge_nativeStart(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(gHolder.mutex);
    if (gHolder.stream == nullptr || gHolder.detached.load()) {
        return AAUDIO_ERROR_DISCONNECTED;
    }
    aaudio_stream_state_t state = AAudioStream_getState(gHolder.stream);
    if (state == AAUDIO_STREAM_STATE_STARTED || state == AAUDIO_STREAM_STATE_STARTING) {
        return AAUDIO_OK;
    }
    return AAudioStream_requestStart(gHolder.stream);
}

JNIEXPORT jint JNICALL
Java_com_fahriadison_astral_core_audio_NativeAAudioBridge_nativeWriteDirect(
        JNIEnv *env,
        jobject,
        jobject directBuffer,
        jint offsetBytes,
        jint sizeBytes,
        jlong timeoutNanos) {
    if (gHolder.detached.load()) {
        return AAUDIO_ERROR_DISCONNECTED;
    }
    std::lock_guard<std::mutex> lock(gHolder.mutex);
    if (gHolder.stream == nullptr || gHolder.detached.load()) {
        return AAUDIO_ERROR_DISCONNECTED;
    }
    if (directBuffer == nullptr) {
        return -1004;
    }
    if (offsetBytes < 0 || sizeBytes < 0) {
        return -1005;
    }
    if (sizeBytes == 0 || gHolder.bytesPerFrame <= 0) {
        return 0;
    }
    jlong capacity = env->GetDirectBufferCapacity(directBuffer);
    jlong endOffset = static_cast<jlong>(offsetBytes) + static_cast<jlong>(sizeBytes);
    if (capacity < 0 || endOffset > capacity) {
        return -1005;
    }
    auto *basePtr = static_cast<uint8_t *>(env->GetDirectBufferAddress(directBuffer));
    if (basePtr == nullptr) {
        return -1004;
    }

    int32_t frames = sizeBytes / gHolder.bytesPerFrame;
    if (frames <= 0) {
        return 0;
    }

    aaudio_result_t res = AAudioStream_write(
            gHolder.stream,
            basePtr + offsetBytes,
            frames,
            timeoutNanos);
    if (res < 0) {
        return res;
    }
    return res * gHolder.bytesPerFrame;
}

JNIEXPORT jint JNICALL
Java_com_fahriadison_astral_core_audio_NativeAAudioBridge_nativePause(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(gHolder.mutex);
    if (gHolder.stream == nullptr) return AAUDIO_OK;
    return AAudioStream_requestPause(gHolder.stream);
}

JNIEXPORT jint JNICALL
Java_com_fahriadison_astral_core_audio_NativeAAudioBridge_nativeFlush(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(gHolder.mutex);
    if (gHolder.stream == nullptr) return AAUDIO_OK;
    aaudio_stream_state_t state = AAudioStream_getState(gHolder.stream);
    if (state == AAUDIO_STREAM_STATE_STARTED || state == AAUDIO_STREAM_STATE_STARTING) {
        AAudioStream_requestPause(gHolder.stream);
        aaudio_stream_state_t nextState = state;
        AAudioStream_waitForStateChange(gHolder.stream, state, &nextState, 150000000LL);
    }
    aaudio_result_t res = AAudioStream_requestFlush(gHolder.stream);
    if (res == AAUDIO_OK) {
        aaudio_stream_state_t flushState = AAudioStream_getState(gHolder.stream);
        if (flushState != AAUDIO_STREAM_STATE_FLUSHED &&
            flushState != AAUDIO_STREAM_STATE_CLOSED &&
            flushState != AAUDIO_STREAM_STATE_DISCONNECTED) {
            aaudio_stream_state_t afterFlush = flushState;
            AAudioStream_waitForStateChange(gHolder.stream, flushState, &afterFlush, 100000000LL);
        }
    }
    // Sample framesWrittenBase after FLUSHED state settles so post-seek position doesn't stick at 0.
    gHolder.framesWrittenBase = AAudioStream_getFramesWritten(gHolder.stream);
    return res;
}

JNIEXPORT jboolean JNICALL
Java_com_fahriadison_astral_core_audio_NativeAAudioBridge_nativeIsDrained(JNIEnv *, jobject) {
    if (gHolder.detached.load()) {
        return JNI_TRUE;
    }
    std::lock_guard<std::mutex> lock(gHolder.mutex);
    if (gHolder.stream == nullptr || gHolder.detached.load()) {
        return JNI_TRUE;
    }
    int64_t written = AAudioStream_getFramesWritten(gHolder.stream);
    int64_t read = AAudioStream_getFramesRead(gHolder.stream);
    return read >= written ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_com_fahriadison_astral_core_audio_NativeAAudioBridge_nativeGetPlaybackPositionUs(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(gHolder.mutex);
    if (gHolder.stream == nullptr || gHolder.sampleRate <= 0) {
        return -1L;
    }
    int64_t written = AAudioStream_getFramesWritten(gHolder.stream);
    int64_t read = AAudioStream_getFramesRead(gHolder.stream);
    int64_t activeRead = read >= gHolder.framesWrittenBase ? (read - gHolder.framesWrittenBase) : 0L;
    if (written < gHolder.framesWrittenBase) activeRead = 0L;
    return (activeRead * 1000000LL) / gHolder.sampleRate;
}

JNIEXPORT jint JNICALL
Java_com_fahriadison_astral_core_audio_NativeAAudioBridge_nativeGetBufferSizeBytes(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(gHolder.mutex);
    if (gHolder.stream == nullptr || gHolder.bytesPerFrame <= 0) {
        return 0;
    }
    int32_t frames = AAudioStream_getBufferSizeInFrames(gHolder.stream);
    if (frames <= 0) {
        return 0;
    }
    return frames * gHolder.bytesPerFrame;
}

JNIEXPORT void JNICALL
Java_com_fahriadison_astral_core_audio_NativeAAudioBridge_nativeMarkDetached(JNIEnv *, jobject) {
    gHolder.detached.store(true);
}

JNIEXPORT void JNICALL
Java_com_fahriadison_astral_core_audio_NativeAAudioBridge_nativeClose(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(gHolder.mutex);
    closeStreamLocked();
}

} // extern "C"
