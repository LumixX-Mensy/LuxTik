/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.patches.tiktok.misc.update

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.patch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.patches.tiktok.misc.extension.sharedExtensionPatch
import app.morphe.patches.tiktok.misc.settings.SettingsStatusLoadFingerprint
import app.morphe.patches.tiktok.misc.settings.configurableBytecodePatch as bytecodePatch
import app.morphe.patches.tiktok.misc.settings.settingsPatch
import app.morphe.util.addInstruction
import app.morphe.util.releaseResourceTable
import org.w3c.dom.Element

internal const val UPDATE_RECEIVER = "app.morphe.extension.tiktok.settings.UpdateReceiver"

/** Asking Android to install, and from Android 12 on without its question once it was allowed. */
internal val UPDATE_PERMISSIONS = listOf(
    "android.permission.REQUEST_INSTALL_PACKAGES",
    "android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION",
)

/** The permissions, and the receiver that says the new version is in. It's off until an update goes in. */
internal fun allowUpdates(manifest: Element) {
    val xml = manifest.ownerDocument
    val asked = xml.getElementsByTagName("uses-permission").let { all ->
        (0 until all.length).map { (all.item(it) as Element).getAttribute("android:name") }.toSet()
    }
    UPDATE_PERMISSIONS.filter { it !in asked }.forEach { permission ->
        val element = xml.createElement("uses-permission")
        element.setAttribute("android:name", permission)
        manifest.insertBefore(element, manifest.firstChild)
    }
    val application = xml.getElementsByTagName("application").item(0) as? Element
        ?: throw PatchException("Update inside the app: the manifest has no application")
    val receiver = xml.createElement("receiver")
    receiver.setAttribute("android:name", UPDATE_RECEIVER)
    receiver.setAttribute("android:enabled", "false")
    receiver.setAttribute("android:exported", "false")
    val filter = xml.createElement("intent-filter")
    val action = xml.createElement("action")
    action.setAttribute("android:name", "android.intent.action.MY_PACKAGE_REPLACED")
    filter.appendChild(action)
    receiver.appendChild(filter)
    application.appendChild(receiver)
}

private val updateManifestPatch = patch {
    execute {
        document("AndroidManifest.xml").use { xml -> allowUpdates(xml.documentElement) }
        releaseResourceTable()
    }
}

@Suppress("unused")
val updateInsidePatch = bytecodePatch(
    name = "Update inside the app",
    description = "Shows an Update button at the top right of the feed when a newer LuxTik is out. It " +
        "downloads only what changed since your version and goes straight to the newest one. Turn it " +
        "off in LuxTik settings > App.",
    default = true,
) {
    category("Settings")
    dependsOn(settingsPatch, sharedExtensionPatch, updateManifestPatch)
    compatibleWith(*AppCompatibilities.tiktok())

    execute {
        SettingsStatusLoadFingerprint.method.addInstruction(
            0,
            "invoke-static {}, Lapp/morphe/extension/tiktok/settings/SettingsStatus;->enableUpdateInside()V",
        )
    }
}
