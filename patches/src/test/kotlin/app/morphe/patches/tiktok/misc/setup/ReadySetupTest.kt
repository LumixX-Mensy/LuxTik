/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under GPL v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.patches.tiktok.misc.setup

import app.morphe.patches.tiktok.misc.settings.defaultSettingsCatalog
import app.morphe.patches.tiktok.misc.settings.validDefault
import app.morphe.patches.tiktok.privacy.ON_FROM_THE_START
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The values LuxTik starts with so nobody has to look for them. */
class ReadySetupTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `every value is one its setting takes and differs from what it starts with elsewhere`() {
        val settings = defaultSettingsCatalog.getAsJsonObject("settings")
        READY_SETUP.forEach { (key, value) ->
            val setting = settings.getAsJsonObject(key)
            assertNotEquals("$key needs no entry", setting["default"], value)
            when (setting["type"].asString) {
                "boolean" -> assertTrue(key, value.isBoolean)
                "string" -> assertTrue(key, validDefault(setting, value.asString))
                else -> throw AssertionError("$key is a ${setting["type"]}")
            }
        }
        // These two are what was asked for, and every build has them on.
        listOf("down_watermark", "show_follow_status", "remove_ads").forEach { key ->
            assertTrue(key, settings.getAsJsonObject(key)["default"].asBoolean)
        }
        assertFalse("nothing is saved from chats", settings.getAsJsonObject("dm_media_save")["default"].asBoolean)
        assertEquals("one patch owns each value", emptySet<String>(), READY_SETUP.keys intersect ON_FROM_THE_START.toSet())
    }

    @Test
    fun `a builder's own choice wins`() {
        val asset = folder.root.resolve("assets/defaults.json")
        asset.parentFile.mkdirs()
        asset.writeText("""{"always_upload_hd":false}""")
        startReady(asset)
        val values = JsonParser.parseString(asset.readText()).asJsonObject
        assertEquals(READY_SETUP.keys, values.keySet())
        assertFalse(values["always_upload_hd"].asBoolean)
        assertEquals("highest", values["download_video_quality"].asString)
        startReady(asset)
        assertEquals("a second run changes nothing", values, JsonParser.parseString(asset.readText()).asJsonObject)
    }
}
