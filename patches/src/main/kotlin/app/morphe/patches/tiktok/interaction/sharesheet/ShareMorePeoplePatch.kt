/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.patches.tiktok.interaction.sharesheet

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.patches.tiktok.misc.extension.sharedExtensionPatch
import app.morphe.patches.tiktok.misc.settings.SettingsStatusLoadFingerprint
import app.morphe.patches.tiktok.misc.settings.configurableBytecodePatch as bytecodePatch
import app.morphe.patches.tiktok.misc.settings.settingsPatch
import app.morphe.util.addInstruction
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.getReference
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val MORE_PEOPLE_PATCH = "Share with more people at once"
internal const val SHARE_MORE_PEOPLE = "Lapp/morphe/extension/tiktok/share/ShareMorePeople;"
private const val MAIN_SETTINGS = "Lcom/ss/android/ugc/aweme/SettingsMainApiImpl;"
private const val PREFERENCES = "Lcom/ss/android/ugc/aweme/app/SharePrefCache;"
private const val KEPT_LIMIT = "getMultiSelectLimit"

private fun Method.readsKeptLimit() = implementation?.instructions?.any {
    it.getReference<MethodReference>()?.let { call -> call.definingClass == PREFERENCES && call.name == KEPT_LIMIT } == true
} == true

/** Makes the messaging settings from what was kept on the phone, before the server has answered. */
internal object KeptShareLimitFingerprint : Fingerprint(
    definingClass = MAIN_SETTINGS,
    returnType = "L",
    parameters = listOf(),
    custom = { method, _ -> method.readsKeptLimit() },
)

/** Makes them again from the server's answer. */
internal object ServerShareLimitFingerprint : Fingerprint(
    definingClass = MAIN_SETTINGS,
    returnType = "L",
    parameters = listOf("Landroid/content/SharedPreferences\$Editor;", "L"),
    custom = { method, _ -> method.readsKeptLimit() },
)

/**
 * Where the limit goes into the messaging settings. The field is the one the kept limit is stored
 * in, so a second number in the same settings is left alone.
 */
internal fun Method.shareLimitWrites(): List<Int> {
    val code = implementation?.instructions?.toList() ?: return emptyList()
    fun put(index: Int) = code[index].takeIf { it.opcode == Opcode.IPUT }?.getReference<FieldReference>()
    val read = code.indexOfFirst { it.getReference<MethodReference>()?.name == KEPT_LIMIT }
    if (read < 0) return emptyList()
    val field = (read + 1 until minOf(read + 4, code.size)).firstNotNullOfOrNull(::put) ?: return emptyList()
    if (field.definingClass != returnType) return emptyList()
    return code.indices.filter { put(it)?.toString() == field.toString() }
}

internal fun MutableMethod.raiseShareLimit() {
    val writes = shareLimitWrites()
    if (writes.isEmpty()) throw PatchException("$MORE_PEOPLE_PATCH: $definingClass->$name doesn't store the limit.")
    writes.asReversed().forEach { index ->
        val limit = (implementation!!.instructions[index] as TwoRegisterInstruction).registerA
        addInstructionsAtControlFlowLabel(
            index,
            """
                invoke-static/range { v$limit .. v$limit }, $SHARE_MORE_PEOPLE->limit(I)I
                move-result v$limit
            """,
        )
    }
}

@Suppress("unused")
val shareMorePeoplePatch = bytecodePatch(
    name = MORE_PEOPLE_PATCH,
    description = "Lets you send a post to up to 50 people in one go, where TikTok stops at about 10. " +
        "Starts on. The switch is in LuxTik settings > Share sheet.",
) {
    category("Interaction")
    dependsOn(settingsPatch, sharedExtensionPatch)
    compatibleWith(*AppCompatibilities.tiktok())

    execute {
        // Both checked before anything is written.
        val methods = listOf(KeptShareLimitFingerprint.method, ServerShareLimitFingerprint.method)
        methods.forEach {
            if (it.shareLimitWrites().isEmpty()) {
                throw PatchException("$MORE_PEOPLE_PATCH: ${it.definingClass}->${it.name} doesn't store the limit.")
            }
        }
        methods.forEach { it.raiseShareLimit() }
        SettingsStatusLoadFingerprint.method.addInstruction(
            0,
            "invoke-static {}, Lapp/morphe/extension/tiktok/settings/SettingsStatus;->enableShareMorePeople()V",
        )
    }
}
