/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under GPL v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.patches.tiktok.misc.cameraquality

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.patches.tiktok.misc.extension.sharedExtensionPatch
import app.morphe.patches.tiktok.misc.settings.SettingsStatusLoadFingerprint
import app.morphe.patches.tiktok.misc.settings.configurableBytecodePatch as bytecodePatch
import app.morphe.patches.tiktok.misc.settings.settingsPatch
import app.morphe.util.addInstruction
import app.morphe.util.addInstructions
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.getReference
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PATCH = "Camera quality"
internal const val QUALITY = "Lapp/morphe/extension/tiktok/camera/CameraQuality;"
internal const val BUTTON = "Lapp/morphe/extension/tiktok/camera/CameraButton;"

/** TikTok's own record settings. Its names are kept in every build. */
internal const val AV_SETTINGS = "Lcom/ss/android/ugc/aweme/property/AVSettingsWrapper;"
internal const val MODEL = "Lcom/ss/android/ugc/aweme/shortvideo/edit/VideoPublishEditModel;"

/** Keeps the bit rate it read first. TikTok's own answer stays in there, so ours goes on top. */
internal const val CACHED_RATE = "com_ss_android_ugc_aweme_property_AVSettingsWrapper_com_ss_android_ugc_tiktok_tools_" +
    "performance_lancet_SearchPreloadLancet_getRecordBitrate"

/** Holds the recording size for the camera page until it is told to read it again. */
internal const val SIZE_HOLDER = "LX/05y5;"

/** Picks the size of the picture asked of the camera, for one shape of the screen. */
internal const val PREVIEW_SIZES = "LX/0sWU;"
internal const val CAMERA = "Lcom/ss/android/ugc/asve/recorder/camera/VECameraController;"
internal const val SCENE = "Lcom/ss/android/ugc/aweme/shortvideo/ui/VideoRecordContainerScene;"

internal val HOOKED_OWNERS = listOf(AV_SETTINGS, SIZE_HOLDER, PREVIEW_SIZES, CAMERA, SCENE)

/** Finds every place before the first write: the patcher doesn't take a failed patch's writes back. */
internal fun hookCameraQuality(methods: (String) -> Iterable<MutableMethod>) {
    fun target(owner: String, signature: String, static: Boolean) = methods(owner).singleOrNull {
        "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == signature &&
            AccessFlags.STATIC.isSet(it.accessFlags) == static && it.implementation != null
    } ?: throw PatchException("$PATCH: missing or ambiguous $owner->$signature")

    val size = target(AV_SETTINGS, "getRecordVideoSize(Z)[I", static = true)
    val rates = listOf(
        target(AV_SETTINGS, "$CACHED_RATE()F", static = true),
        target(AV_SETTINGS, "getRecordBitrate($MODEL)F", static = true),
    )
    val chip = target(AV_SETTINGS, "enableHardEncodeForRecord()Z", static = true)

    val holder = target(SIZE_HOLDER, "LIZ()V", static = false)
    val renew = target(SIZE_HOLDER, "invalidate()V", static = false)
    if (holder.calls().none { it.toString() == "$AV_SETTINGS->getRecordVideoSize(Z)[I" } ||
        renew.calls().singleOrNull()?.toString() != "Ljava/util/concurrent/atomic/AtomicBoolean;->set(Z)V"
    ) throw PatchException("$PATCH: $SIZE_HOLDER no longer keeps the recording size")

    val preview = target(PREVIEW_SIZES, "LIZIZ(LX/0sWU;LX/0sWW;)[I", static = true)
    if (preview.calls().none { it.name == "getRatio" }) {
        throw PatchException("$PATCH: $PREVIEW_SIZES no longer picks the camera's picture size")
    }

    // "Can the zoom move": no while the front camera is on its wide picture. The first field it
    // reads says whether a wide picture was asked for at all.
    val zoom = target(CAMERA, "f5()Z", static = false)
    val zoomCode = zoom.implementation!!.instructions
    val wide = zoomCode.indices.singleOrNull {
        zoomCode[it].opcode == Opcode.IGET_BOOLEAN &&
            zoomCode[it].getReference<FieldReference>()?.definingClass == CAMERA
    } ?: throw PatchException("$PATCH: can't tell when TikTok turns front zoom off")
    // The answer it gives at the end is set in between: a read, a constant, the jump.
    val answer = (zoomCode[wide] as OneRegisterInstruction).registerA
    val jump = zoomCode[wide + 2]
    if (zoomCode[wide + 1].opcode != Opcode.CONST_4 || jump.opcode != Opcode.IF_EQZ ||
        (jump as OneRegisterInstruction).registerA != answer || zoom.calls().none { it.name == "getCameraPosition" }) {
        throw PatchException("$PATCH: the front zoom check has changed")
    }

    val page = target(SCENE, "onActivityCreated(Landroid/os/Bundle;)V", static = false)
    val pageCode = page.implementation!!.instructions
    val store = pageCode.indices.singleOrNull { i ->
        i >= 2 && pageCode[i].opcode == Opcode.IPUT_OBJECT &&
            pageCode[i].getReference<FieldReference>().toString() == "$SCENE->LLLLIILL:Landroid/view/View;" &&
            pageCode[i - 2].getReference<MethodReference>()?.name == "getPreviewView"
    } ?: throw PatchException("$PATCH: can't locate the camera's picture")
    val registers = pageCode[store] as TwoRegisterInstruction

    size.passReturns("size", "[I")
    rates.forEach { it.passReturns("bitrate", "F") }
    chip.passReturns("hardware", "Z")
    preview.passReturns("preview", "[I")
    holder.addInstruction(0, "invoke-static/range {p0 .. p0}, $QUALITY->fresh(Ljava/lang/Object;)V")
    zoom.addInstructions(
        wide + 1,
        """
            invoke-static/range {v$answer .. v$answer}, $QUALITY->blocksFrontZoom(Z)Z
            move-result v$answer
        """,
    )
    page.addInstruction(
        store + 1,
        "invoke-static {v${registers.registerB}, v${registers.registerA}}, " +
            "$BUTTON->recorder(Ljava/lang/Object;Landroid/view/View;)V",
    )
}

private fun MutableMethod.calls() =
    implementation!!.instructions.mapNotNull { it.getReference<MethodReference>() }

/** Sends every answer of this method through [hook], including one a jump lands on. */
private fun MutableMethod.passReturns(hook: String, type: String) {
    val exits = implementation!!.instructions.withIndex()
        .filter { it.value.opcode == Opcode.RETURN || it.value.opcode == Opcode.RETURN_OBJECT }
    if (exits.isEmpty()) throw PatchException("$PATCH: $definingClass->$name never answers")
    val move = if (type.startsWith("[")) "move-result-object" else "move-result"
    exits.reversed().forEach { (index, exit) ->
        val answer = (exit as OneRegisterInstruction).registerA
        addInstructionsAtControlFlowLabel(
            index,
            """
                invoke-static/range {v$answer .. v$answer}, $QUALITY->$hook($type)$type
                $move v$answer
            """,
        )
    }
}

@Suppress("unused")
val cameraQualityPatch = bytecodePatch(
    name = "Camera quality",
    description = "Pick what TikTok's camera records in, from 720p to 4K, and see about how much a minute takes " +
        "up. The same button opens your phone's own camera, and the front camera can zoom. " +
        "The switches are in LuxTik settings > App.",
) {
    category("Interaction")
    dependsOn(settingsPatch, sharedExtensionPatch)
    compatibleWith(*AppCompatibilities.tiktok())

    execute {
        hookCameraQuality { mutableClassDefBy(it).methods }
        SettingsStatusLoadFingerprint.method.addInstruction(
            0,
            "invoke-static {}, Lapp/morphe/extension/tiktok/settings/SettingsStatus;->enableCameraQuality()V",
        )
    }
}
