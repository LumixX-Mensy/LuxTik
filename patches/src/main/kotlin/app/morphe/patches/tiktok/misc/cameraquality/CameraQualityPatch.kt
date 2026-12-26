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
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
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

/** The engine's camera session and its photo kind. Both pick the pictures a second in one place. */
internal const val SESSION = "LX/1R62;"
internal const val PHOTO_SESSION = "Lcom/ss/android/ttvecamera/camera2/TEImage2Mode;"

/** Hands the engine's recorder its settings as a bundle. */
internal const val RECORDER = "LX/1RAG;"

internal val HOOKED_OWNERS =
    listOf(AV_SETTINGS, SIZE_HOLDER, PREVIEW_SIZES, CAMERA, SCENE, SESSION, PHOTO_SESSION, RECORDER)

private const val RANGE = "Landroid/util/Range;"
private const val CHARACTERISTICS = "Landroid/hardware/camera2/CameraCharacteristics;"
private const val REQUEST = "Landroid/hardware/camera2/CaptureRequest\$Builder;"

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

    // The photo session answers from a second place while it films, so all three are asked.
    val ranges = listOf(
        target(SESSION, "LJIIJ($RANGE)$RANGE", static = false),
        target(PHOTO_SESSION, "LJIIJ($RANGE)$RANGE", static = false),
        target(PHOTO_SESSION, "LJJJLZIJ([$RANGE)$RANGE", static = false),
    )
    val keptIn = "$SESSION->LIZIZ:$CHARACTERISTICS"
    if (ranges[0].implementation!!.instructions.none { it.getReference<FieldReference>()?.toString() == keptIn }) {
        throw PatchException("$PATCH: $SESSION no longer knows its camera")
    }
    ranges.forEach { it.checkFrames() }

    // The two requests that hold a film's settings: the one a session begins with and the one it
    // repeats. The engine turns stabilization off in both long before.
    val begins = target(SESSION, "LJIIL(Ljava/util/List;LX/1R6F;Landroid/os/Handler;)V", static = false)
    val repeats = target(
        SESSION,
        "LJJJJL(${REQUEST}Landroid/hardware/camera2/CameraCaptureSession\$CaptureCallback;" +
            "Landroid/os/Handler;)LX/1R6p;",
        static = false,
    )
    val sent = listOf(begins, repeats).map { method ->
        val code = method.implementation!!.instructions
        val build = code.indices.singleOrNull { i ->
            code[i].getReference<MethodReference>()?.let { it.definingClass == REQUEST && it.name == "build" } == true
        }
        if (build == null || method.self() > 15 || method.writes(method.self())) {
            throw PatchException("$PATCH: $SESSION->${method.name} no longer builds one request")
        }
        val request = (code[build] as FiveRegisterInstruction).registerC
        // Written right after, so free until then. If that is the request itself, the number just
        // handed to the new session is free too.
        val result = (code[build + 1] as OneRegisterInstruction).registerA
        val spare = if (result != request) result else (code[build - 2] as? FiveRegisterInstruction)?.takeIf {
            code[build - 2].getReference<MethodReference>()?.definingClass ==
                "Landroid/hardware/camera2/params/SessionConfiguration;" && code[build - 1].opcode == Opcode.IGET_OBJECT
        }?.registerD ?: throw PatchException("$PATCH: no room for the camera in $SESSION->${method.name}")
        Triple(method, build, "v$spare" to "v$request")
    }

    val bundle = target(
        RECORDER,
        "LJFF(Lcom/ss/android/vesdk/VEVideoEncodeSettings;)Lcom/ss/android/ttve/nativePort/TEBundle;",
        static = true,
    )
    val bundleCode = bundle.implementation!!.instructions
    val rate = bundleCode.indices.singleOrNull {
        bundleCode[it].getReference<MethodReference>()?.name == "getFps" &&
            bundleCode[it + 1].opcode == Opcode.MOVE_RESULT
    } ?: throw PatchException("$PATCH: $RECORDER no longer sets the frame rate")
    val rateIn = (bundleCode[rate + 1] as OneRegisterInstruction).registerA

    size.passReturns("size", "[I")
    ranges.forEach { it.passFrames(keptIn) }
    sent.forEach { (method, build, registers) ->
        val (camera, request) = registers
        method.addInstructionsAtControlFlowLabel(
            build,
            """
                iget-object $camera, v${method.self()}, $keptIn
                invoke-static {$camera, $request}, $QUALITY->steady($CHARACTERISTICS$REQUEST)V
            """,
        )
    }
    bundle.addInstructions(
        rate + 2,
        """
            invoke-static/range {v$rateIn .. v$rateIn}, $QUALITY->rate(I)I
            move-result v$rateIn
        """,
    )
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

/** The register the session itself is in. It has to survive to every answer. */
private fun MutableMethod.self() = implementation!!.registerCount - parameterTypes.size - 1

private fun MutableMethod.writes(register: Int) = implementation!!.instructions.any {
    if (!it.opcode.setsRegister()) return@any false
    val written = (it as OneRegisterInstruction).registerA
    written == register || it.opcode.setsWideRegister() && written + 1 == register
}

private fun MutableMethod.checkFrames() {
    val self = self()
    if (self > 15 || writes(self)) throw PatchException("$PATCH: $definingClass->$name loses its session")
}

/** Sends every answer through the choice, with the camera it is for from [keptIn]. */
private fun MutableMethod.passFrames(keptIn: String) {
    val self = self()
    implementation!!.instructions.withIndex().filter { it.value.opcode == Opcode.RETURN_OBJECT }.reversed()
        .forEach { (index, exit) ->
            val answer = (exit as OneRegisterInstruction).registerA
            // At an answer nothing but the answer is still needed.
            val camera = if (answer == 0) 1 else 0
            addInstructionsAtControlFlowLabel(
                index,
                """
                    iget-object v$camera, v$self, $keptIn
                    invoke-static {v$camera, v$answer}, $QUALITY->frames($CHARACTERISTICS$RANGE)$RANGE
                    move-result-object v$answer
                """,
            )
        }
}

@Suppress("unused")
val cameraQualityPatch = bytecodePatch(
    name = "Camera quality",
    description = "Pick what TikTok's camera records in, from 720p to 4K at 30 or 60 FPS, and see about how much " +
        "a minute takes up. A button on the camera has it all, with stabilization, and the front camera can zoom. " +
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
