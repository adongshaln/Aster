package com.adong.adchat.ui.media

import android.os.Looper
import androidx.lifecycle.ViewModelStore
import com.adong.adchat.media.MediaDownloadRecord
import com.adong.adchat.media.MediaDownloadStore
import com.adong.adchat.media.ResolvedMedia
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@LooperMode(LooperMode.Mode.PAUSED)
class MediaDownloadViewModelTest {
    private lateinit var vm: MediaDownloadViewModel
    private val owner = ViewModelStore()

    @Before fun create() {
        vm = MediaDownloadViewModel(RuntimeEnvironment.getApplication())
        owner.put("media", vm)
    }

    @After fun clear() = owner.clear()

    @Test fun batchInspectionDoesNotResolveAndRemembersOnlyAfterOptIn() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = app.getSharedPreferences("aster_media_queue", 0)
        val first = "https://example.org/one.mp4?token=one"
        val second = "https://example.org/two.mp4"
        val source = "参考 $first，$second。 $first https://unsupported.example/path"
        vm.updateInput(source)
        vm.queueLinks(source, clearInput = true)
        assertEquals("", vm.state.value.input)
        assertEquals(MediaWorkspacePhase.Idle, vm.state.value.phase)
        assertEquals(listOf(first, second), vm.state.value.queuedLinks)
        assertFalse(prefs.contains("links"))
        vm.prioritize(second)
        vm.rememberQueue(true)
        vm.resolveNext(true)
        assertTrue(prefs.contains("links"))
        val restored = MediaDownloadViewModel(app)
        owner.put("restored", restored)
        restored.ensureLoaded()
        assertEquals(listOf(second, first), restored.state.value.queuedLinks)
        assertFalse(restored.state.value.resolveNext)
        restored.rememberQueue(false)
        assertFalse(prefs.contains("links"))
        assertEquals(2, restored.state.value.queuedLinks.size)
        restored.clearQueue()
        assertTrue(restored.state.value.queuedLinks.isEmpty())
    }

    @Test fun overfullBatchLeavesUnprocessedTextAndKeepsExistingWork() {
        val source = (1..29).joinToString("\n") { "https://example.org/$it.mp4" }
        vm.updateInput(source)
        vm.queueLinks(source, clearInput = true)
        assertEquals(source, vm.state.value.input)
        assertEquals(24, vm.state.value.queuedLinks.size)
        assertTrue(vm.state.value.notice!!.contains("5 条未添加"))
        vm.setStateForTesting { copy(phase = MediaWorkspacePhase.Downloading) }
        vm.clearQueue()
        assertEquals(MediaWorkspacePhase.Downloading, vm.state.value.phase)
        assertTrue(vm.state.value.queuedLinks.isEmpty())
    }

    @Test fun batchParserOmitsCredentialsAndHidesQueryTextInQueueLabels() {
        val parser = com.adong.adchat.media.MediaInputParser
        val good = "https://example.org/item.mp4?key=not-for-display"
        val result = parser.inspect("https://sample:password@example.org/no.mp4 $good，$good")
        assertEquals(listOf(good), result.links)
        assertEquals(1, result.duplicates)
        assertEquals(1, result.unsupported)
        assertFalse(parser.queueLabel(good).contains("not-for-display"))
        assertTrue(parser.inspect("abc".repeat(45_000)).tooMany)
    }

    @Test fun invalidNewInputInvalidatesThePreviousResolver() {
        val oldToken = start("1234567890123456789")
        vm.updateInput("这不是链接")
        vm.resolve()
        val rejected = vm.state.value

        vm.onResolved(result, oldToken)
        vm.onResolverProgress("旧页面进度", oldToken)
        vm.onResolveFailed("旧页面失败", oldToken)

        assertEquals(MediaWorkspacePhase.Error, vm.state.value.phase)
        assertEquals(rejected, vm.state.value)
    }

    @Test fun cancelledWebViewCannotReopenTheResultOrVerification() {
        val token = start("1234567890123456789")
        vm.cancelResolve()
        val cancelled = vm.state.value

        vm.onVerificationRequired("完成验证", token)
        vm.onResolved(result, token)

        assertEquals(cancelled, vm.state.value)
        assertNull(vm.state.value.resolvedMedia)
    }

    @Test fun callbacksFromPreviousPageDoNotChangeTheNewRequest() {
        val first = start("1234567890123456789")
        val second = start("2234567890123456789")
        vm.onResolved(result, first)
        assertEquals(MediaWorkspacePhase.Resolving, vm.state.value.phase)
        assertEquals(second, vm.state.value.resolveRequest?.token)

        vm.onVerificationRequired("完成验证", second)
        assertEquals(MediaWorkspacePhase.Verification, vm.state.value.phase)
        vm.onResolved(result, second)
        assertEquals(result, vm.state.value.resolvedMedia)
        assertEquals(MediaWorkspacePhase.Ready, vm.state.value.phase)
    }

    @Test fun lateCallbacksCannotReplaceACompletedResult() {
        val token = start("1234567890123456789")
        vm.onResolved(result, token)
        val completed = vm.state.value

        vm.onResolveFailed("导航失败", token)
        vm.onResolved(result.copy(title = "重复结果"), token)

        assertEquals(completed, vm.state.value)
    }

    @Test fun acceptSharedTextDuringActiveDownloadQueuesLinkAndShowsNotice() {
        vm.setStateForTesting { copy(phase = MediaWorkspacePhase.Downloading, resolvedMedia = result) }

        val incoming = "https://www.douyin.com/video/9876543210987654321"
        vm.acceptSharedText(incoming)

        assertEquals(MediaWorkspacePhase.Downloading, vm.state.value.phase)
        assertEquals(incoming, vm.queuedSharedTextForTesting)
        assertTrue(vm.state.value.notice.orEmpty().contains("正在下载"))
    }

    @Test fun ensureLoadedLoadsLazilyAndIsIdempotent() {
        val app = RuntimeEnvironment.getApplication()
        val mediaDir = File(app.filesDir, "media_downloads").apply { mkdirs() }
        val file1 = File(mediaDir, "one.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val file2 = File(mediaDir, "two.mp4").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val store = MediaDownloadStore(app)
        store.add(
            MediaDownloadRecord(
                id = "rec-1",
                videoId = "v1",
                title = "第一条",
                sourceUrl = "https://example.com/1",
                filePath = file1.absolutePath,
                fileSize = file1.length()
            )
        )

        val lazyVm = MediaDownloadViewModel(app)
        drainAsync()
        // Constructor must not eagerly scan disk before ensureLoaded().
        assertTrue(lazyVm.state.value.downloads.isEmpty())

        lazyVm.ensureLoaded()
        waitUntil { lazyVm.state.value.downloads.size == 1 }
        assertEquals(listOf("rec-1"), lazyVm.state.value.downloads.map { it.id })

        // Add another record directly on disk and call ensureLoaded() again: must be a no-op.
        store.add(
            MediaDownloadRecord(
                id = "rec-2",
                videoId = "v2",
                title = "第二条",
                sourceUrl = "https://example.com/2",
                filePath = file2.absolutePath,
                fileSize = file2.length()
            )
        )
        lazyVm.ensureLoaded()
        drainAsync()
        assertEquals(1, lazyVm.state.value.downloads.size)
    }

    @Test fun shareDownloadCatchesFileProviderExceptionsAndShowsNotice() {
        val app = RuntimeEnvironment.getApplication()
        // File outside media_downloads/ triggers FileProvider IllegalArgumentException.
        val outsideFile = File(app.cacheDir, "outside_unexposed.mp4").apply {
            writeBytes(byteArrayOf(9, 8, 7))
        }
        val record = MediaDownloadRecord(
            id = "outside-1",
            videoId = "v-out",
            title = "外部路径视频",
            sourceUrl = "https://example.com/out",
            filePath = outsideFile.absolutePath,
            fileSize = outsideFile.length()
        )

        vm.shareDownload(record)

        assertNotNull(vm.state.value.notice)
        assertTrue(vm.state.value.notice!!.isNotBlank())
    }

    @Test fun shareDownloadHandlesMissingFileSafely() {
        val record = MediaDownloadRecord(
            id = "missing-1",
            videoId = "v-miss",
            title = "缺失视频",
            sourceUrl = "https://example.com/miss",
            filePath = "/nonexistent/path/video.mp4",
            fileSize = 100L
        )

        vm.shareDownload(record)

        assertEquals("本地文件不存在", vm.state.value.notice)
    }

    @Test fun cancelDownloadIsIgnoredWhileSavingToGallery() {
        vm.setStateForTesting {
            copy(
                phase = MediaWorkspacePhase.Downloading,
                savingToGallery = true,
                resolvedMedia = result
            )
        }

        vm.cancelDownload()

        assertTrue(vm.state.value.savingToGallery)
        assertEquals(MediaWorkspacePhase.Downloading, vm.state.value.phase)
        assertTrue(vm.state.value.notice.orEmpty().contains("相册"))
    }

    @Test fun newLinkInvalidatesResolvedMediaWithoutSubmittingAnotherDownload() {
        val token = start("1234567890123456789")
        vm.onResolved(result, token)
        vm.updateInput("https://www.douyin.com/video/2234567890123456789")
        assertEquals(MediaWorkspacePhase.Idle, vm.state.value.phase)
        assertNull(vm.state.value.resolvedMedia)
        assertNull(vm.state.value.resolveRequest)
        vm.onResolved(result, token)
        assertNull(vm.state.value.resolvedMedia)
    }

    @Test fun successiveSharesQueueInOrderAndCanBeOpenedAfterCancellation() {
        vm.setStateForTesting { copy(phase = MediaWorkspacePhase.Downloading, resolvedMedia = result) }
        val first = "https://www.douyin.com/video/2234567890123456789"
        val second = "https://www.douyin.com/video/3234567890123456789"
        vm.acceptSharedText(first)
        vm.acceptSharedText("分享文字 $second")
        vm.acceptSharedText(first)
        assertEquals(listOf(first, second), vm.state.value.queuedLinks)
        vm.removeQueuedLink(first)
        assertEquals(listOf(second), vm.state.value.queuedLinks)
        vm.setStateForTesting { copy(phase = MediaWorkspacePhase.Ready) }
        vm.acceptSharedText(second)
        assertEquals(MediaWorkspacePhase.Resolving, vm.state.value.phase)
        assertTrue(vm.state.value.queuedLinks.isEmpty())
        assertEquals(second, vm.state.value.input)
    }

    @Test fun retryAfterFailedResolutionStartsFreshAndIgnoresOldCallbacks() {
        val oldToken = start("1234567890123456789")
        vm.onResolveFailed("旧页面失效", oldToken)
        assertFalse(vm.state.value.canRetryDownload)
        vm.retry()
        val retryToken = requireNotNull(vm.state.value.resolveRequest).token
        assertNotEquals(oldToken, retryToken)
        vm.onResolved(result, oldToken)
        assertNull(vm.state.value.resolvedMedia)
        vm.onResolved(result, retryToken)
        assertEquals(result, vm.state.value.resolvedMedia)
    }

    @Test fun mediaHistoryKeepsOlderEntriesAndBatchRemovalOnlyTouchesSelectedLibraryFiles() {
        val app = RuntimeEnvironment.getApplication()
        val store = MediaDownloadStore(app)
        val dir = File(app.filesDir, "media_downloads").apply { mkdirs() }
        val outside = File(app.cacheDir, "keep.bin").apply { writeText("original") }
        val indexed = org.json.JSONArray()
        for (index in 1..101) {
            val file = if (index == 3) outside else File(dir, "$index.mp4").apply { writeText("data") }
            indexed.put(org.json.JSONObject().put("id", "$index").put("filePath", file.absolutePath)
                .put("createdAt", index.toLong()))
        }
        File(app.filesDir, "media_download_history.json").writeText(indexed.toString())
        store.add(MediaDownloadRecord("102", "v", "latest", sourceUrl = "https://example.com/video.mp4",
            filePath = File(dir, "102.mp4").absolutePath, fileSize = 20L))
        assertEquals(102, store.load().size)
        val retained = store.removeAll(setOf("1", "2", "3"), true)
        assertEquals(100, retained.size)
        assertTrue(retained.any { it.id == "3" })
        assertFalse(File(dir, "1.mp4").exists())
        assertFalse(File(dir, "2.mp4").exists())
        assertTrue(outside.exists())
        assertTrue(File(dir, "4.mp4").exists())
    }

    private fun drainAsync() {
        Thread.sleep(60)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun waitUntil(timeoutMs: Long = 2000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            Thread.sleep(25)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
        assertTrue("Condition was not satisfied within ${timeoutMs}ms", predicate())
    }

    private fun start(id: String): Long {
        vm.updateInput("https://www.douyin.com/video/$id")
        vm.resolve()
        return requireNotNull(vm.state.value.resolveRequest).token
    }

    private val result = ResolvedMedia(
        videoId = "1234567890123456789",
        title = "视频",
        mediaUrl = "https://media.example/video.mp4",
        sourceUrl = "https://www.douyin.com/video/1234567890123456789",
        referer = "https://www.douyin.com/",
        userAgent = "test"
    )
}
