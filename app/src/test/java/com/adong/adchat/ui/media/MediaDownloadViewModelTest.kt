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
