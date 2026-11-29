package com.adong.adchat.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class DrawScreenLogicTest {

    @Test fun decodeImageModelHandlesInvalidBase64Safely() {
        assertNull(decodeImageModel("data:image/png;base64,A"))
        assertNull(decodeImageModel("data:image/png;base64,===="))
        assertNull(decodeImageModel("data:image/png;base64,"))
    }

    @Test fun decodeImageModelDecodesValidDataAndFileUris() {
        val decoded = decodeImageModel("data:image/png;base64,AQID")
        assertTrue(decoded is ByteArray)
        assertEquals(3, (decoded as ByteArray).size)

        val fileModel = decodeImageModel("file:///tmp/artwork.png")
        assertTrue(fileModel is File)
        assertEquals("/tmp/artwork.png", (fileModel as File).path)
    }
}
