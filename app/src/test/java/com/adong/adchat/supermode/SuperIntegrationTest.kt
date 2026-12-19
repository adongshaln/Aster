package com.adong.adchat.supermode

import android.app.AlarmManager
import com.adong.adchat.data.ApiProfile
import com.adong.adchat.data.AppConfig
import com.adong.adchat.data.ChatImageAttachment
import com.adong.adchat.data.ConfigStore
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SuperIntegrationTest {
    @Test fun defaultsLocalReviewUpdateAndForget() {
        val context = RuntimeEnvironment.getApplication()
        val store = SuperStore(context)
        assertFalse(store.enabled)
        assertFalse(store.chatMemory)
        assertFalse(store.capture)
        assertFalse(store.suggestions)
        assertTrue(store.apps.isEmpty())
        store.enabled = true
        val item = Preference("奶茶去冰")
        store.save(item)
        assertEquals("", store.forChat("奶茶", false, false))
        store.chatMemory = true
        store.save(item.copy(text = "奶茶少冰"))
        val loaded = SuperStore(context)
        assertEquals(1, loaded.notes.size)
        assertTrue(loaded.forChat("奶茶", false, false).contains("少冰"))
        assertEquals("", loaded.forChat("奶茶", true, false))
        loaded.notes = emptyList()
        assertTrue(store.notes.isEmpty())
        assertEquals("", store.forChat("奶茶", false, false))
    }

    @Test fun repeatedChoicesNeedConsentAndAreNeverAutoSaved() {
        val store = SuperStore(RuntimeEnvironment.getApplication())
        store.enabled = true
        val order = ShoppingPlan(MEITUAN, "奶茶", "古茗", listOf("去冰"))
        store.observeChoice(order)
        assertTrue(store.candidates().isEmpty())
        store.learnChoices = true
        store.observeChoice(order)
        assertTrue(store.candidates().isEmpty())
        store.observeChoice(order)
        assertEquals("古茗 奶茶 去冰", store.candidates().single().text)
        assertTrue(store.notes.isEmpty())
        store.learnChoices = false
        store.learnChoices = true
        assertTrue(store.candidates().isEmpty())
        store.observeChoice(order)
        assertTrue(store.candidates().isEmpty())
    }

    @Test fun workbookParsesTextAndNativeDatesWithoutExecutingFormulas() {
        val bytes = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(bytes).use { zip ->
            fun put(name: String, value: String) {
                zip.putNextEntry(java.util.zip.ZipEntry(name))
                zip.write(value.toByteArray())
                zip.closeEntry()
            }
            put("xl/sharedStrings.xml", "<sst><si><t>2027-01-08</t></si></sst>")
            put("xl/styles.xml", """<styleSheet><cellXfs><xf numFmtId="0"/><xf numFmtId="14"/><xf numFmtId="20"/></cellXfs></styleSheet>""")
            put("xl/worksheets/sheet1.xml", """<worksheet><sheetData>
                <row><c t="s"><v>0</v></c><c t="inlineStr"><is><t>09:30</t></is></c></row>
                <row><c s="1"><v>45658</v></c><c s="2"><v>0.375</v></c></row>
                <row><c t="s"><v>0</v></c><c s="2"><f>NOW()</f><v>0.5</v></c></row>
                <row hidden="1"><c t="s"><v>0</v></c><c t="inlineStr"><is><t>17:00</t></is></c></row>
                </sheetData></worksheet>""")
        }
        val rows = parseShifts(ShiftWorkbook.extract(bytes.toByteArray()))
        assertEquals(listOf("2025-01-01 09:00", "2027-01-08 09:30"), rows.map { it.format(shiftFormat) })
    }

    @Test fun visualAndShoppingRequestsAreIsolatedAndNeverAutoSave() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val server = MockWebServer()
        server.start()
        try {
            val profile = ApiProfile(chatModel = "local-test", baseUrl = server.url("/").toString(),
                fileCreationEnabled = true, webSearchEnabled = true)
            val config = AppConfig(listOf(profile), profile.id, profile.id, systemPrompt = "private-general-prompt")
            assertTrue(ConfigStore(context).save(config))
            fun reply(text: String) {
                server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(
                    """{"choices":[{"message":{"content":${JSONObject.quote(text)}},"finish_reason":"stop"}]}"""))
            }
            val reader = SuperReader(context)
            val image = ChatImageAttachment(uri = "", mimeType = "image/jpeg", name = "local.jpg",
                size = 3, width = 1, height = 1, bytes = byteArrayOf(1, 2, 3))
            reply("奶茶少冰")
            assertEquals("奶茶少冰", reader.extract(image, false, ""))
            val vision = server.takeRequest().body.readUtf8()
            val body = JSONObject(vision)
            val messages = body.getJSONArray("messages")
            val parts = messages.getJSONObject(messages.length() - 1).getJSONArray("content")
            val photo = parts.getJSONObject(parts.length() - 1)
            assertEquals("image_url", photo.getString("type"))
            assertEquals("data:image/jpeg;base64,AQID", photo.getJSONObject("image_url").getString("url"))
            assertFalse(vision.contains("private-general-prompt"))
            assertFalse(body.has("tools"))
            assertTrue(SuperStore(context).notes.isEmpty())
            reply("""{"brand":"古茗","product":"奶茶","options":["少冰"]}""")
            val plan = reader.recommend(Topic.Drink, "随便选", listOf(Preference("奶茶少冰"), Preference("穿42码鞋")))
            val request = server.takeRequest().body.readUtf8()
            assertEquals("古茗 奶茶", plan.query)
            assertTrue("奶茶少冰" in request)
            assertFalse("42码" in request || "image/jpeg" in request)
            assertNull(ShoppingSession.active)
            assertEquals(2, server.requestCount)
        } finally { server.shutdown() }
    }

    @Test fun alarmIdentitySurvivesRescheduleAndIsCancelledOnDisable() {
        val context = RuntimeEnvironment.getApplication()
        val store = SuperStore(context)
        store.enabled = true
        val alarms = ShiftAlarms(context)
        val manager = shadowOf(context.getSystemService(AlarmManager::class.java))
        val shift = Shift(LocalDateTime.now().plusDays(1).withSecond(0).withNano(0), 30)
        val previous = manager.scheduledAlarms.size
        alarms.replace(listOf(shift, shift))
        assertEquals(listOf(shift), alarms.items)
        assertEquals(previous + 1, manager.scheduledAlarms.size)
        alarms.replace(listOf(shift.copy(lead = 60), shift))
        assertEquals(previous + 1, manager.scheduledAlarms.size)
        assertEquals(60, alarms.items.single().lead)
        store.enabled = false
        alarms.replace(alarms.items)
        assertEquals(previous, manager.scheduledAlarms.size)
        assertEquals(1, alarms.items.size)
        alarms.replace(emptyList())
        assertTrue(alarms.items.isEmpty())
    }
}
