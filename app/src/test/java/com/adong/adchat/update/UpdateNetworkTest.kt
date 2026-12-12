package com.adong.adchat.update

import java.io.FileNotFoundException
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdateNetworkTest {
    @get:Rule val temporary = TemporaryFolder()
    private val release = UpdateRelease(94, "5.1.1", 26, 6L, "a".repeat(64), "")
    private val server = MockWebServer()
    private val urls = CopyOnWriteArrayList<String>()
    private lateinit var network: UpdateNetwork
    private val manifest = "https://github.com/adongshaln/Aster/releases/latest/download/aster-update.json"
    private val asset = "https://release-assets.githubusercontent.com/github-production-release-asset/123/abcdef-123?sig=test"

    @Before fun setUp() {
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        // Keep the route numeric. A cancelled request may postpone the previous address,
        // making localhost switch to ::1 even though this server only listens on IPv4.
        val local = server.url("/").newBuilder().host("127.0.0.1").build()
        // Rewrite only after production URL validation. All actual requests stay on loopback.
        network = UpdateNetwork(OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            urls += request.url.toString()
            val target = local.newBuilder().encodedPath(request.url.encodedPath)
                .encodedQuery(request.url.encodedQuery).build()
            chain.proceed(request.newBuilder().url(target).build())
        }.build())
    }

    @After fun tearDown() { server.shutdown() }

    @Test fun localStorageFailuresDoNotRepeatTheNetworkRequest() = runBlocking {
        server.enqueue(MockResponse().setBody("abcdef"))
        val destination = java.io.File(temporary.newFile(), "unwritable.apk")
        val error = runCatching { network.download(release, destination) {} }.exceptionOrNull()
        assertTrue(error is IOException)
        assertEquals(1, server.requestCount)
    }

    @Test fun latestRedirectsToStableTagAndSignedAssetWithoutCookiesOrModelCredentials() = runBlocking {
        val tagged = "https://github.com/ADONGSHALN/aster/releases/download/v5.1.1/aster-update.json"
        server.enqueue(redirect(tagged).addHeader("Set-Cookie", "session=test"))
        server.enqueue(redirect(asset))
        server.enqueue(MockResponse().setBody("""{"versionCode":94}"""))
        assertEquals("""{"versionCode":94}""", network.fetchManifest().decodeToString())
        assertEquals(listOf(manifest, tagged, asset), urls.toList())
        repeat(3) {
            val request = requireNotNull(server.takeRequest(1, TimeUnit.SECONDS))
            assertEquals("identity", request.getHeader("Accept-Encoding"))
            assertNull(request.getHeader("Cookie"))
            assertNull(request.getHeader("Authorization"))
            assertNull(request.getHeader("Proxy-Authorization"))
            assertNull(request.getHeader("Range"))
        }
    }

    @Test fun rejectsUnsafeRedirectsBeforeAnySecondRequest() = runBlocking {
        val invalid = listOf(
            asset.replace("https:", "http:"),
            asset.replace(".com/", ".com.evil.test/"),
            asset.replace(".com/", ".com:444/"),
            asset.replace("https://", "https://user:secret@"),
            "https://raw.githubusercontent.com/adongshaln/Aster/main/aster-update.json",
            "https://127.0.0.1/asset",
            "https://github.com/adongshaln/Another/releases/download/v5.1.2/aster-update.json",
            "https://github.com/adongshaln/Aster/releases/download/v5.1.2-beta/aster-update.json",
            "https://github.com/adongshaln/Aster/releases/download/v5.1/aster-update.json",
            "https://github.com/login",
            "//example.org/download"
        )
        invalid.forEachIndexed { index, location ->
            server.enqueue(redirect(location))
            val error = runCatching { network.fetchManifest() }.exceptionOrNull()
            assertTrue("Rejected redirect #$index", error is IOException)
            assertFalse(error?.message.orEmpty().contains("secret"))
            assertEquals(index + 1, server.requestCount)
        }
        assertTrue(urls.all { it == manifest })
    }

    @Test fun missingManifestIsDistinctAndRedirectLoopsAreBounded() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404))
        assertTrue(runCatching { network.fetchManifest() }.exceptionOrNull() is FileNotFoundException)
        repeat(6) { server.enqueue(redirect(manifest)) }
        assertTrue(runCatching { network.fetchManifest() }.exceptionOrNull() is IOException)
        assertEquals(7, server.requestCount)
    }

    @Test fun checksBothDeclaredAndChunkedManifestSize() = runBlocking {
        val exact = "x".repeat(64 * 1024)
        server.enqueue(MockResponse().setChunkedBody(exact, 2048))
        assertEquals(64 * 1024, network.fetchManifest().size)
        server.enqueue(MockResponse().setBody(exact + "x"))
        server.enqueue(MockResponse().setChunkedBody(exact + "x", 2048))
        repeat(2) { assertTrue(runCatching { network.fetchManifest() }.exceptionOrNull() is IOException) }
        assertEquals(3, server.requestCount)
    }

    @Test fun validRangeContinuesAcrossRedirectsAndReportsCumulativeBytes() = runBlocking {
        val partial = temporary.newFile().apply { writeText("abc") }
        val reports = mutableListOf<Long>()
        server.enqueue(redirect(asset))
        server.enqueue(range("bytes 3-5/6", "def"))
        network.download(release, partial) { reports += it }
        assertEquals(listOf("https://github.com/adongshaln/Aster/releases/download/v5.1.1/Aster-v5.1.1.apk", asset), urls.toList())
        repeat(2) { assertEquals("bytes=3-", server.takeRequest(1, TimeUnit.SECONDS)!!.getHeader("Range")) }
        assertEquals("abcdef", partial.readText())
        assertEquals(3L, reports.first())
        assertEquals(6L, reports.last())
        network.download(release, partial) { assertEquals(6L, it) }
        assertEquals(2, server.requestCount)
    }

    @Test fun badRangeOrEncodingCannotOverwriteAnExistingPrefix() = runBlocking {
        val partial = temporary.newFile().apply { writeText("abc") }
        val invalid = listOf(
            range("bytes 2-5/6", "cdef"),
            range("bytes 3-5/7", "def"),
            range("bytes 3-4/6", "de"),
            range("bytes 3-5/6", "defg"),
            range("bytes 3-5/6", "def").setHeader("Content-Encoding", "gzip"),
            MockResponse().setResponseCode(206).setBody("def"),
            MockResponse().setBody("short"),
            MockResponse().setBody("abcdefg"),
            MockResponse().setBody("abcdef").setHeader("Content-Range", "bytes 0-5/6")
        )
        invalid.forEachIndexed { index, response ->
            server.enqueue(response)
            assertTrue(runCatching { network.download(release, partial) {} }.exceptionOrNull() is IOException)
            assertEquals("abc", partial.readText())
            assertEquals(index + 1, server.requestCount)
        }
    }

    @Test fun ignoredRangeRestartsInsteadOfAppendingAndOversizedPartialIsReplaced() = runBlocking {
        val partial = temporary.newFile().apply { writeText("old") }
        val reports = mutableListOf<Long>()
        server.enqueue(MockResponse().setBody("abcdef"))
        network.download(release, partial) { reports += it }
        assertEquals("bytes=3-", server.takeRequest(1, TimeUnit.SECONDS)!!.getHeader("Range"))
        assertEquals("abcdef", partial.readText())
        assertTrue(reports.contains(0L))
        partial.writeText("too many")
        server.enqueue(MockResponse().setBody("uvwxyz"))
        network.download(release, partial) {}
        assertNull(server.takeRequest(1, TimeUnit.SECONDS)!!.getHeader("Range"))
        assertEquals("uvwxyz", partial.readText())
    }

    @Test fun unknownLengthOverrunDoesNotPublishACompleteFile() = runBlocking {
        val partial = temporary.newFile().apply { writeText("abc") }
        server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 3-5/6")
            .setChunkedBody("def!", 3))
        assertTrue(runCatching { network.download(release, partial) {} }.exceptionOrNull() is IOException)
        assertEquals("abc", partial.readText())
        assertEquals(1, server.requestCount)
    }

    @Test fun retryStartsAtThePinnedVersionAndResumesOnlyTheReceivedPrefix() = runBlocking {
        val partial = temporary.newFile()
        server.enqueue(redirect(asset))
        server.enqueue(MockResponse().setChunkedBody("abc", 2))
        server.enqueue(redirect(asset.replace("test", "refreshed")))
        server.enqueue(range("bytes 3-5/6", "def"))
        network.download(release, partial) {}
        assertEquals("abcdef", partial.readText())
        assertEquals(release.apkUrl, urls[0])
        assertEquals(release.apkUrl, urls[2])
        repeat(2) { assertNull(server.takeRequest(1, TimeUnit.SECONDS)!!.getHeader("Range")) }
        repeat(2) { assertEquals("bytes=3-", server.takeRequest(1, TimeUnit.SECONDS)!!.getHeader("Range")) }
    }

    @Test fun invalidRangeResponseRequestsAFreshCopyOnce() = runBlocking {
        val partial = temporary.newFile().apply { writeText("old") }
        server.enqueue(MockResponse().setResponseCode(416))
        server.enqueue(MockResponse().setBody("abcdef"))
        network.download(release, partial) {}
        assertEquals("bytes=3-", server.takeRequest(1, TimeUnit.SECONDS)!!.getHeader("Range"))
        assertNull(server.takeRequest(1, TimeUnit.SECONDS)!!.getHeader("Range"))
        assertEquals("abcdef", partial.readText())
    }

    @Test fun apkRedirectCannotChangeVersionOrSwitchToAnUnsignedBuild() = runBlocking {
        val partial = temporary.newFile()
        for (other in listOf(release.apkUrl.replace("5.1.1", "5.1.0"), release.apkUrl.replace(".apk", "-unsigned.apk"))) {
            server.enqueue(redirect(other))
            assertTrue(runCatching { network.download(release, partial) {} }.exceptionOrNull() is IOException)
        }
        assertTrue(runCatching { network.download(release.copy(versionName = "5.1.1-beta"), partial) {} }.isFailure)
        assertEquals(2, server.requestCount)
    }

    @Test fun temporaryServerErrorsAreRetriedButStopAfterThreeAttempts() = runBlocking {
        repeat(3) { server.enqueue(MockResponse().setResponseCode(503)) }
        assertTrue(runCatching { network.fetchManifest() }.exceptionOrNull() is IOException)
        assertEquals(3, server.requestCount)
    }

    @Test fun cancellationClosesBlockedHeadersWithoutRetrying() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val waiting = launch(Dispatchers.IO) { network.fetchManifest() }
        try {
            assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
            withTimeout(2_000) { waiting.cancelAndJoin() }
            assertTrue(waiting.isCancelled)
            assertEquals(1, server.requestCount)
        } finally { waiting.cancelAndJoin() }
    }

    @Test fun cancellationClosesBlockedBodyAndResumesFromTheWrittenPrefix() = runBlocking {
        val received = CompletableDeferred<Unit>()
        val partial = temporary.newFile()
        // A genuinely slow, well-formed response. A mismatched Content-Length may instead
        // cause EOF and a legitimate retry before a cancellation can reach the reader.
        server.enqueue(MockResponse().setBody("abcdef").throttleBody(3, 3, TimeUnit.SECONDS))
        val downloading = launch(Dispatchers.IO) {
            network.download(release, partial) { if (it == 3L) received.complete(Unit) }
        }
        try {
            withTimeout(3_000) { received.await() }
            withTimeout(1_500) { downloading.cancelAndJoin() }
            assertTrue(downloading.isCancelled)
            assertEquals("abc", partial.readText())
            assertEquals(1, server.requestCount)
        } finally { downloading.cancelAndJoin() }
        assertNull(server.takeRequest(1, TimeUnit.SECONDS)!!.getHeader("Range"))
        server.enqueue(range("bytes 3-5/6", "def"))
        network.download(release, partial) {}
        assertEquals("bytes=3-", server.takeRequest(1, TimeUnit.SECONDS)!!.getHeader("Range"))
        assertEquals("abcdef", partial.readText())
        assertEquals(2, server.requestCount)
    }

    private fun redirect(url: String) = MockResponse().setResponseCode(302).setHeader("Location", url)
    private fun range(value: String, bytes: String) = MockResponse().setResponseCode(206)
        .setHeader("Content-Range", value).setBody(bytes)
}
