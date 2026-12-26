/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.patches.tiktok.privacy

import app.morphe.patches.tiktok.misc.branding.elements
import app.morphe.patches.tiktok.misc.settings.defaultSettingsCatalog
import com.google.gson.JsonParser
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.w3c.dom.Document
import org.w3c.dom.Element

/** The trackers that leave the manifest and the network, and the switches LuxTik starts with on. */
class NoTrackersTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun xml(text: String): Document =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(text.trimIndent().byteInputStream())

    private fun Element.names(tag: String): List<String> =
        getElementsByTagName(tag).elements().map { it.getAttribute("android:name") }.toList()

    @Test
    fun `ad permissions, tracker parts and their switches leave the manifest and the rest stays`() {
        val manifest = xml(
            """
            <manifest package="com.zhiliaoapp.musically">
              <uses-permission android:name="com.google.android.gms.permission.AD_ID"/>
              <uses-permission android:name="android.permission.CAMERA"/>
              <uses-permission android:name="android.permission.ACCESS_ADSERVICES_ATTRIBUTION"/>
              <application>
                <meta-data android:name="firebase_analytics_collection_enabled" android:value="true"/>
                <receiver android:name="com.appsflyer.SingleInstallBroadcastReceiver"/>
                <service android:name="com.google.android.gms.measurement.AppMeasurementService"/>
                <service android:name="com.fcm.service.SSGcmListenerService"/>
                <receiver android:name="com.google.firebase.iid.FirebaseInstanceIdReceiver"/>
                <property android:name="android.adservices.AD_SERVICES_CONFIG" android:resource="@xml/a"/>
              </application>
            </manifest>
            """,
        ).documentElement
        removeTrackers(manifest)

        assertEquals(listOf("android.permission.CAMERA"), manifest.names("uses-permission"))
        assertEquals("push stays", listOf("com.fcm.service.SSGcmListenerService"), manifest.names("service"))
        assertEquals(listOf("com.google.firebase.iid.FirebaseInstanceIdReceiver"), manifest.names("receiver"))
        assertEquals(emptyList<String>(), manifest.names("property"))
        assertEquals(
            TRACKER_SWITCHES,
            manifest.getElementsByTagName("meta-data").elements()
                .associate { it.getAttribute("android:name") to it.getAttribute("android:value") },
        )
        assertEquals("a second run finds nothing left to do", 0, removeTrackers(manifest))
    }

    @Test
    fun `no certificate is trusted at a tracker and no domain is named twice`() {
        val rules = xml(
            """
            <network-security-config>
              <base-config cleartextTrafficPermitted="true">
                <trust-anchors><certificates overridePins="true" src="system"/></trust-anchors>
              </base-config>
              <domain-config cleartextTrafficPermitted="false">
                <domain includeSubdomains="true">tiktokv.com</domain>
                <domain includeSubdomains="true">bytedapm.com</domain>
              </domain-config>
            </network-security-config>
            """,
        )
        trustNoTrackers(rules)

        val domains = rules.getElementsByTagName("domain").elements().map { it.textContent }.toList()
        assertEquals("Android refuses a file with a domain in it twice", domains.toSet().size, domains.size)
        val blocked = rules.getElementsByTagName("domain-config").elements().last()
        assertEquals(TRACKER_DOMAINS, blocked.getElementsByTagName("domain").elements().map { it.textContent }.toList())
        assertEquals("trusts nobody", 0, blocked.getElementsByTagName("certificates").length)
        assertEquals(1, blocked.getElementsByTagName("trust-anchors").length)
        assertTrue("TikTok's own servers keep the system's certificates", "tiktokv.com" in domains - TRACKER_DOMAINS.toSet())
    }

    @Test
    fun `nothing TikTok needs is on the list`() {
        listOf("tiktok.com", "tiktokv.com", "isnssdk.com", "byteoversea.com", "googleapis.com", "google.com", "facebook.com")
            .forEach { needed -> assertFalse(needed, TRACKER_DOMAINS.any { needed == it || needed.endsWith(".$it") }) }
    }

    @Test
    fun `every switch it turns on is a switch that starts off, and a builder's own choice wins`() {
        val settings = defaultSettingsCatalog.getAsJsonObject("settings")
        ON_FROM_THE_START.forEach { key ->
            val setting = settings.getAsJsonObject(key)
            assertEquals(key, "boolean", setting["type"].asString)
            assertFalse(key, setting["default"].asBoolean)
        }
        val asset = folder.root.resolve("assets/defaults.json")
        startPrivate(asset)
        assertEquals(ON_FROM_THE_START.toSet(), JsonParser.parseString(asset.readText()).asJsonObject.keySet())

        asset.writeText("""{"block_location":false}""")
        startPrivate(asset)
        val values = JsonParser.parseString(asset.readText()).asJsonObject
        assertFalse(values["block_location"].asBoolean)
        assertTrue(values["block_contact_list"].asBoolean)
    }
}
