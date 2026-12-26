/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.patches.tiktok.misc.branding

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceXml
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.patches.tiktok.misc.extension.sharedExtensionPatch
import app.morphe.patches.tiktok.misc.settings.configurableBytecodePatch as bytecodePatch
import app.morphe.patches.tiktok.misc.settings.registerForBuildDetails
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.getReference
import app.morphe.util.releaseResourceTable
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import org.w3c.dom.Element
import org.w3c.dom.Node

/** The package LuxTik installs as. Android keeps it apart from the store app's, so both fit on one phone. */
internal const val LUXTIK_PACKAGE = "com.zhiliaoapp.musically.luxtik"

private const val EXTENSION = "Lapp/morphe/extension/tiktok/misc/GooglePush;"
private const val STRING = "Ljava/lang/String;"
private const val ADD_HEADER = "Ljava/net/HttpURLConnection;->addRequestProperty($STRING$STRING)V"
private const val ADD_HEADER_BASE = "Ljava/net/URLConnection;->addRequestProperty($STRING$STRING)V"

/**
 * Broadcast actions TikTok's code names in full, where every other action is the running package
 * and an ending. The manifest has to keep these as they are, or the broadcast finds nobody.
 */
internal val ACTIONS_NAMED_IN_FULL = setOf("$STORE_PACKAGE.APP_RESOURCE_UPDATE")

/**
 * The request Firebase Installations makes for the token Google push needs. It names the running
 * package and its certificate, and Google can turn away a pair the key wasn't made for.
 * X.0Don.LIZJ on 48.3.3, the only method with both header names.
 */
internal object GooglePushRequestFingerprint : Fingerprint(
    strings = listOf("X-Android-Package", "X-Android-Cert", "x-goog-api-key"),
)

/** The `addRequestProperty` that sends [header]: its index, and the register of the value it sends. */
internal fun headerWrite(method: Method, header: String): Pair<Int, Int>? {
    val instructions = method.implementation?.instructions?.toList() ?: return null
    val name = instructions.indexOfFirst { it.getReference<StringReference>()?.string == header }
    if (name < 0) return null
    val at = (name + 1 until minOf(instructions.size, name + 12)).firstOrNull { index ->
        val target = instructions[index].takeIf { it.opcode == Opcode.INVOKE_VIRTUAL }
            ?.getReference<MethodReference>()?.toString()
        target == ADD_HEADER || target == ADD_HEADER_BASE
    } ?: return null
    return at to ((instructions[at] as? FiveRegisterInstruction)?.registerE ?: return null)
}

/** [name] as LuxTik declares it: the store package at its start gives way, any other name gets LuxTik's in front. */
internal fun ownName(name: String): String = when {
    name.startsWith("$STORE_PACKAGE.") -> LUXTIK_PACKAGE + name.removePrefix(STORE_PACKAGE)
    else -> "${LUXTIK_PACKAGE}_$name"
}

private fun Element.each(tag: String, action: (Element) -> Unit) {
    val found = getElementsByTagName(tag)
    (0 until found.length).map { found.item(it) as Element }.forEach(action)
}

private fun Node.within(tag: String): Boolean =
    generateSequence(parentNode) { it.parentNode }.any { it.nodeName == tag }

private fun Element.replace(attribute: String, change: (String) -> String) {
    val value = getAttribute(attribute)
    if (value.isEmpty()) return
    val changed = change(value)
    if (changed != value) setAttribute(attribute, changed)
}

/**
 * Gives the manifest LuxTik's package and moves along every name that belongs to one app alone:
 * its permissions, its providers, its task names, and the actions, categories and link addresses
 * TikTok's code puts together from the running package. Morphe's Clone app patch renames the
 * first two the same way, which is what BesideStoreApp reads back at run time. The rest it leaves,
 * and a push notification's reply and dislike buttons then send an action nobody listens for.
 * Answers whether it did: a manifest another patch renamed already is left as it is.
 */
internal fun renameManifest(manifest: Element): Boolean {
    if (manifest.getAttribute("package") != STORE_PACKAGE) return false
    manifest.setAttribute("package", LUXTIK_PACKAGE)

    val permissions = mutableMapOf<String, String>()
    manifest.each("permission") {
        val name = it.getAttribute("android:name")
        if (name.isNotEmpty()) permissions[name] = ownName(name)
    }
    fun permission(name: String) = permissions[name] ?: name
    listOf("permission", "uses-permission", "uses-permission-sdk-23").forEach { tag ->
        manifest.each(tag) { it.replace("android:name", ::permission) }
    }

    fun startsWithStore(value: String) =
        if (value.startsWith("$STORE_PACKAGE.")) LUXTIK_PACKAGE + value.removePrefix(STORE_PACKAGE) else value

    manifest.each("application") { application ->
        listOf("application", "activity", "activity-alias", "service", "receiver", "provider").forEach { tag ->
            val elements = if (tag == "application") listOf(application) else {
                val found = application.getElementsByTagName(tag)
                (0 until found.length).map { found.item(it) as Element }
            }
            elements.forEach { component ->
                listOf("android:permission", "android:readPermission", "android:writePermission").forEach {
                    component.replace(it, ::permission)
                }
                component.replace("android:taskAffinity", ::startsWithStore)
            }
        }
        application.each("provider") { provider ->
            provider.replace("android:authorities") { all ->
                all.split(';').joinToString(";") { if (it.startsWith('@')) it else ownName(it) }
            }
        }
        listOf("action", "category").forEach { tag ->
            application.each(tag) { element ->
                if (!element.within("intent-filter")) return@each
                element.replace("android:name") {
                    when (it) {
                        STORE_PACKAGE -> LUXTIK_PACKAGE
                        in ACTIONS_NAMED_IN_FULL -> it
                        else -> startsWithStore(it)
                    }
                }
            }
        }
        application.each("data") { data ->
            if (!data.within("intent-filter")) return@each
            data.replace("android:scheme", ::startsWithStore)
            data.replace("android:host") {
                when (it) {
                    STORE_PACKAGE -> LUXTIK_PACKAGE
                    "cct.$STORE_PACKAGE" -> "cct.$LUXTIK_PACKAGE"
                    else -> it
                }
            }
        }
    }
    return true
}

/** Last of all, when every other patch has added its own entries to the manifest. */
private val ownPackagePatch = patch {
    finalize {
        var renamed = false
        document("AndroidManifest.xml").use { xml -> renamed = renameManifest(xml.documentElement) }
        // The background sync's account type and address, which TikTok reads from a text and its
        // provider's name in the manifest has to match. Shared, Android could wake the wrong app.
        if (renamed) {
            resourceXml("res/values/strings.xml").use { strings ->
                strings.elements("string").filter { it.text.startsWith("$STORE_PACKAGE.") }.toList()
                    .forEach { it.text = ownName(it.text) }
            }
        }
        releaseResourceTable()
    }
}

@Suppress("unused")
val ownAppPatch = bytecodePatch(
    name = "Install beside TikTok",
    description = "Installs LuxTik as an app of its own, so TikTok from the store can stay on the phone. " +
        "Google's push notifications keep working under the new name. Leave it out if you use Clone app.",
    default = true,
) {
    category("Settings")
    dependsOn(sharedExtensionPatch, runBesideStoreAppPatch, ownPackagePatch)
    compatibleWith(*AppCompatibilities.tiktok())

    execute {
        val request = GooglePushRequestFingerprint.method
        val certificate = headerWrite(request, "X-Android-Cert")
        val name = headerWrite(request, "X-Android-Package")
        if (certificate == null || name == null) {
            throw PatchException("Install beside TikTok: the Google push request changed.")
        }
        // The later write first, so the earlier index still holds.
        listOf(certificate to "certificate", name to "packageName").sortedByDescending { it.first.first }
            .forEach { (write, answer) ->
                val (index, register) = write
                request.addInstructionsAtControlFlowLabel(
                    index,
                    """
                        invoke-static/range { v$register .. v$register }, $EXTENSION->$answer($STRING)$STRING
                        move-result-object v$register
                    """,
                )
            }
        registerForBuildDetails("enableInstallBesideTikTok")
    }
}
