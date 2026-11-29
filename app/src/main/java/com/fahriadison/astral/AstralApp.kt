package com.fahriadison.astral

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.request.crossfade
import com.fahriadison.astral.core.audio.AstralRemoteArtFetcher
import com.fahriadison.astral.core.designsystem.AstralDeviceCapabilities
import com.fahriadison.astral.core.di.AppContainer

/**
 * Application entry point owning the manual DI container and a memory-bounded Coil 3 loader.
 */
class AstralApp : Application(), SingletonImageLoader.Factory {

    val container: AppContainer by lazy {
        AppContainer(this)
    }

    override fun newImageLoader(context: Context): ImageLoader {
        val isLowRam = AstralDeviceCapabilities.isLowRamDevice(context)
        return ImageLoader.Builder(context)
            .components {
                add(AstralRemoteArtFetcher.Factory())
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, resolveCoilMemoryPercent(isLowRam))
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("image_cache"))
                    .maxSizeBytes(resolveCoilDiskCacheBytes(isLowRam))
                    .build()
            }
            .crossfade(!isLowRam)
            .build()
    }

    companion object {
        internal fun resolveCoilMemoryPercent(isLowRam: Boolean): Double =
            if (isLowRam) 0.08 else 0.15

        internal fun resolveCoilDiskCacheBytes(isLowRam: Boolean): Long =
            if (isLowRam) 32L * 1024L * 1024L else 64L * 1024L * 1024L
    }
}
