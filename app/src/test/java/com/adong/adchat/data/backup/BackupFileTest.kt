package com.adong.adchat.data.backup

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BackupFileTest {
    private val password get() = "黄昏的河畔 🦋 2026".toCharArray()
    private fun archive() = BackupFile.seal(password) {
        add("example", JSONObject().put("text", "归来时有花。").put("nested", "{\\\"}中文"))
    }

    @Test fun authenticationPrecedesDecodingAndUsesPerFileRandomness() {
        val one = archive()
        val two = archive()
        assertNotEquals(one.toList(), two.toList())
        val read = mutableListOf<String>()
        fun open(bytes: ByteArray, key: CharArray) {
            BackupFile.open(bytes.inputStream(), key) { kind, obj ->
                assertEquals("example", kind)
                read.add(obj.getString("text"))
            }
        }
        open(one, password)
        assertEquals(listOf("归来时有花。"), read)
        read.clear()
        val flipped = one.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 2).toByte() }
        listOf(flipped, one.dropLast(3).toByteArray(), one + 0).forEach { data ->
            assertThrows(IllegalArgumentException::class.java) { open(data, password) }
        }
        assertThrows(IllegalArgumentException::class.java) { open(two, "different".toCharArray()) }
        assertTrue(read.isEmpty())
    }

    @Test fun invalidInputCannotTurnIntoARecord() {
        assertFalse(BackupFile.wellNested("[".repeat(70) + "]".repeat(70)))
        assertTrue(BackupFile.wellNested(JSONObject().put("x", "[\"}]").toString()))
        assertThrows(IllegalArgumentException::class.java) { BackupFile.seal("abc".toCharArray()) {} }
        assertThrows(IllegalArgumentException::class.java) {
            BackupFile.open(ByteArray(256).inputStream(), password) { _, _ -> fail() }
        }
    }
}
