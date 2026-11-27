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
import com.fahriadison.astral.core.di.AppContainer

/**
 * Application entry point owning the manual DI container and a memory-bounded Coil 3 loader.
 */
class AstralApp : Application(), SingletonImageLoader.Factory {

    val container: AppContainer by lazy {
        AppContainer(this)
    }

    override fun newImageLoader(context: Context): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(AstralRemoteArtFetcher.Factory(container.onlineSourceRepository))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.15)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("image_cache"))
                    .maxSizeBytes(64L * 1024 * 1024)
                    .build()
            }
            .crossfade(true)
            .build()
    }
}
