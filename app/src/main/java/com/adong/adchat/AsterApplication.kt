package com.adong.adchat

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.adong.adchat.data.SharedHttp
import java.io.File

/**
 * Application entry point owning the lazily constructed process-wide Coil [ImageLoader].
 * Network requests reuse [SharedHttp.baseClient] without touching OkHttp or TLS during cold start.
 */
class AsterApplication : Application(), ImageLoaderFactory {
    private val imageLoader: ImageLoader by lazy {
        ImageLoader.Builder(this)
            .okHttpClient { SharedHttp.baseClient }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(COIL_MEMORY_CACHE_PERCENT)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, COIL_DISK_CACHE_DIR))
                    .maxSizeBytes(COIL_DISK_CACHE_BYTES)
                    .build()
            }
            .crossfade(false)
            .build()
    }

    override fun newImageLoader(): ImageLoader = imageLoader

    private companion object {
        const val COIL_MEMORY_CACHE_PERCENT = 0.20
        const val COIL_DISK_CACHE_DIR = "coil_image_cache"
        const val COIL_DISK_CACHE_BYTES = 128L * 1024L * 1024L
    }
}
