package com.adong.adchat.data

import android.content.Context
import android.util.Base64
import java.io.File
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ArtworkOriginalsTest {
    @Test fun savingMoreThanEightyWorksPreservesOriginalsIncludingConcurrentResults() {
        val context: Context = RuntimeEnvironment.getApplication()
        val store = ArtworkStore(context)
        val source = store.cacheSource("data:image/png;base64,AQID")
        val inFlight = store.cacheSource("data:image/png;base64,BAUG")
        val library = (1L..83L).map {
            GeneratedImage(id = it, prompt = "作品 $it", source = if (it == 83L) source else "https://example.org/$it.png")
        }
        store.save(library)
        assertEquals(library, ArtworkStore(context).load())
        store.save(library.take(2))
        for (path in listOf(source, inFlight)) {
            val file = File(path.removePrefix("file://"))
            file.setLastModified(1L)
            store.pruneCache(emptySet())
            assertTrue(file.exists())
        }
    }

    @Test fun cachedOriginalAndGalleryExportKeepBytesAndActualEncoding() {
        val context: Context = RuntimeEnvironment.getApplication()
        val store = ArtworkStore(context)
        val jpeg = byteArrayOf(-1, -40, -1, 17, 34, 51, 68)
        val encoded = Base64.encodeToString(jpeg, Base64.NO_WRAP)
        val source = store.cacheSource("data:image/png;base64,$encoded")
        assertTrue(source.endsWith(".jpg"))
        assertArrayEquals(jpeg, File(source.removePrefix("file://")).readBytes())
        val saved = store.saveToGallery(GeneratedImage(prompt = "", source = source))
        assertTrue(saved.endsWith(".jpg"))
        assertArrayEquals(jpeg, File(context.getExternalFilesDir(null), "Aster/$saved").readBytes())
        assertEquals("image/webp", artworkFormat("RIFF1234WEBP".toByteArray(), "").second)
    }

    @Test fun remoteOriginalUsesChunkedBytesAndCleansFailedDownloads() {
        val context: Context = RuntimeEnvironment.getApplication()
        val store = ArtworkStore(context)
        MockWebServer().use { server ->
            server.start()
            val body = "RIFF1234WEBP" + "12345678".repeat(5000)
            server.enqueue(MockResponse().setChunkedBody(body, 2048))
            val source = store.cacheSource(server.url("/image").toString())
            assertTrue(source.endsWith(".webp"))
            val original = File(source.removePrefix("file://"))
            assertArrayEquals(body.toByteArray(), original.readBytes())
            repeat(2) { server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setBody("expired")) }
            assertTrue(runCatching { store.cacheSource(server.url("/expired").toString()) }.isFailure)
            assertFalse(original.parentFile!!.listFiles().orEmpty().any { it.name.endsWith(".part") })
            assertArrayEquals(body.toByteArray(), original.readBytes())
        }
    }
}
