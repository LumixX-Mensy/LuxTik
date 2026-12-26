/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.patches.tiktok.misc.branding

import app.morphe.Fixtures
import app.morphe.patches.tiktok.misc.update.allowUpdates
import app.morphe.takes
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** LuxTik beside the store's TikTok: every name only one app can own, and the Google push request. */
class OwnAppTest {
    private fun manifest(text: String): Element = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(text.trimIndent().byteInputStream()).documentElement

    private fun Element.all(tag: String, attribute: String): List<String> {
        val found = getElementsByTagName(tag)
        return (0 until found.length).map { (found.item(it) as Element).getAttribute(attribute) }
    }

    @Test
    fun `every name only one app can own moves and class names stay`() {
        val root = manifest(
            """
            <manifest package="com.zhiliaoapp.musically">
              <uses-permission android:name="com.zhiliaoapp.musically.permission.PRF"/>
              <uses-permission android:name="android.permission.CAMERA"/>
              <permission android:name="com.zhiliaoapp.musically.permission.PRF"/>
              <permission android:name="com.other.OWN"/>
              <queries>
                <package android:name="com.zhiliaoapp.musically"/>
                <intent><action android:name="com.zhiliaoapp.musically.ASK"/></intent>
              </queries>
              <application>
                <activity android:name="com.zhiliaoapp.musically.openauthorize.A" android:taskAffinity="com.zhiliaoapp.musically.otl">
                  <intent-filter>
                    <action android:name="android.intent.action.VIEW"/>
                    <action android:name="com.zhiliaoapp.musically.action.PUSH_DIRECT_REPLY"/>
                    <action android:name="com.zhiliaoapp.musically.APP_RESOURCE_UPDATE"/>
                    <category android:name="com.zhiliaoapp.musically"/>
                    <data android:scheme="com.zhiliaoapp.musically.braintree"/>
                    <data android:scheme="fbconnect" android:host="cct.com.zhiliaoapp.musically"/>
                    <data android:scheme="https" android:host="www.tiktok.com"/>
                  </intent-filter>
                </activity>
                <service android:name="com.x.S" android:permission="com.zhiliaoapp.musically.permission.PRF"/>
                <provider android:name="com.x.P" android:writePermission="com.other.OWN"
                    android:authorities="com.zhiliaoapp.musically.push;com.facebook.app.P123"/>
              </application>
            </manifest>
            """,
        )
        renameManifest(root)

        assertEquals("com.zhiliaoapp.musically.luxtik", root.getAttribute("package"))
        val prf = "com.zhiliaoapp.musically.luxtik.permission.PRF"
        val other = "com.zhiliaoapp.musically.luxtik_com.other.OWN"
        assertEquals(listOf(prf, "android.permission.CAMERA"), root.all("uses-permission", "android:name"))
        assertEquals(listOf(prf, other), root.all("permission", "android:name"))
        assertEquals(listOf(prf), root.all("service", "android:permission"))
        assertEquals(listOf(other), root.all("provider", "android:writePermission"))
        assertEquals(
            listOf("com.zhiliaoapp.musically.luxtik.push;com.zhiliaoapp.musically.luxtik_com.facebook.app.P123"),
            root.all("provider", "android:authorities"),
        )
        assertEquals(listOf("com.zhiliaoapp.musically.openauthorize.A"), root.all("activity", "android:name"))
        assertEquals(listOf("com.zhiliaoapp.musically.luxtik.otl"), root.all("activity", "android:taskAffinity"))
        assertEquals(
            listOf(
                "com.zhiliaoapp.musically.ASK",
                "android.intent.action.VIEW",
                "com.zhiliaoapp.musically.luxtik.action.PUSH_DIRECT_REPLY",
                "com.zhiliaoapp.musically.APP_RESOURCE_UPDATE",
            ),
            root.all("action", "android:name"),
        )
        assertEquals(listOf("com.zhiliaoapp.musically.luxtik"), root.all("category", "android:name"))
        assertEquals(
            listOf("com.zhiliaoapp.musically.luxtik.braintree", "fbconnect", "https"),
            root.all("data", "android:scheme"),
        )
        assertEquals(listOf("", "cct.com.zhiliaoapp.musically.luxtik", "www.tiktok.com"), root.all("data", "android:host"))
        assertEquals(listOf("com.zhiliaoapp.musically"), root.all("package", "android:name"))
    }

    @Test
    fun `a manifest another patch already renamed is left alone`() {
        val root = manifest("""<manifest package="com.my.clone"><application/></manifest>""")
        renameManifest(root)
        assertEquals("com.my.clone", root.getAttribute("package"))
    }

    @Test
    fun `updates add their permissions once and a receiver that starts switched off`() {
        val root = manifest(
            """
            <manifest package="a.b">
              <uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES"/>
              <application/>
            </manifest>
            """,
        )
        allowUpdates(root)
        assertEquals(
            setOf("android.permission.REQUEST_INSTALL_PACKAGES", "android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION"),
            root.all("uses-permission", "android:name").toSet(),
        )
        assertEquals(2, root.all("uses-permission", "android:name").size)
        assertEquals(listOf("false"), root.all("receiver", "android:enabled"))
        assertEquals(listOf("false"), root.all("receiver", "android:exported"))
        assertEquals(listOf("android.intent.action.MY_PACKAGE_REPLACED"), root.all("action", "android:name"))
    }

    @Test
    fun `one request asks for Google push and sends both names the patch answers`() {
        Fixtures.forEachDeclared { apk ->
            val version = Fixtures.versionOf(apk)
            val requests = mutableListOf<Pair<ClassDef, Method>>()
            val inFull = mutableSetOf<String>()
            val dex = Fixtures.dexContainer(apk)
            dex.dexEntryNames.flatMap { dex.getEntry(it)!!.dexFile.classes }.forEach { classDef ->
                classDef.methods.forEach { method ->
                    if (GooglePushRequestFingerprint.takes(method, classDef)) requests += classDef to method
                    method.implementation?.instructions?.forEach { instruction ->
                        val text = ((instruction as? ReferenceInstruction)?.reference as? StringReference)?.string
                        if (text != null && text in ACTIONS_NAMED_IN_FULL) inFull += text
                    }
                }
            }
            assertEquals("$version: ${requests.map { it.first.type }}", 1, requests.size)
            val (_, request) = requests.single()
            val name = headerWrite(request, "X-Android-Package")
            val certificate = headerWrite(request, "X-Android-Cert")
            assertNotNull("$version: the package isn't sent", name)
            assertNotNull("$version: the certificate isn't sent", certificate)
            assertTrue("$version: both go out in one call", name!!.first != certificate!!.first)
            assertEquals("$version: TikTok's code no longer names these in full", ACTIONS_NAMED_IN_FULL, inFull)
        }
    }
}
