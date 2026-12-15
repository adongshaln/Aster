package com.adong.adchat

import org.robolectric.RuntimeEnvironment
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupRulesTest {
    /** An include list makes all other paths opt-out, including stores added after this release. */
    @Test fun onlyMotionAndCompanionPreferencesAreEligibleOnAllThreePaths() {
        val resources = RuntimeEnvironment.getApplication().resources
        val entries = mutableMapOf<String, MutableList<String>>()
        for (id in listOf(R.xml.backup_rules, R.xml.data_extraction_rules)) {
            resources.getXml(id).use { xml ->
                var group = ""
                while (xml.next() != XmlPullParser.END_DOCUMENT) {
                    if (xml.eventType != XmlPullParser.START_TAG) continue
                    when (val tag = xml.name) {
                        "full-backup-content", "cloud-backup", "device-transfer" -> {
                            group = tag
                            entries[group] = mutableListOf()
                        }
                        "data-extraction-rules" -> Unit
                        "include" -> entries.getValue(group).add(
                            xml.getAttributeValue(null, "domain") + "/" + xml.getAttributeValue(null, "path")
                        )
                        else -> error("Unexpected backup rule $tag")
                    }
                }
            }
        }
        assertEquals(setOf("full-backup-content", "cloud-backup", "device-transfer"), entries.keys)
        entries.forEach { (scope, rules) ->
            assertEquals(scope, listOf("sharedpref/aster_motion.xml", "sharedpref/clawd_display.xml"), rules.sorted())
        }
    }
}
