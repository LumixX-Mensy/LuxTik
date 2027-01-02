/*
 * Copyright 2026 Hushfeed contributors
 * https://github.com/SysAdminDoc/hushfeed
 */
package app.morphe.patches.tiktok.interaction.hdupload

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.util.addInstructions
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.addInstructionsWithLabels
import app.morphe.util.getReference
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val ENCODE_SETTINGS = "Lcom/ss/android/vesdk/VEVideoEncodeSettings;"
internal const val MODEL = "Lcom/ss/android/ugc/aweme/shortvideo/edit/VideoPublishEditModel;"
internal const val CUT = "Lcom/ss/android/ugc/aweme/shortvideo/cut/CutVideoCompileSettings;"

internal const val PREVIEW = "Ldmt/av/video/VEPreviewParams;"

internal object ImportRateFingerprint : Fingerprint(
    returnType = ENCODE_SETTINGS,
    parameters = listOf(CUT),
)

internal object PublishRateFingerprint : Fingerprint(
    returnType = ENCODE_SETTINGS,
    strings = listOf("smart_compile_result", "reset smart external settings"),
    custom = { method, _ -> method.parameterTypes.firstOrNull()?.toString() == MODEL },
)

/**
 * Makes the settings of the page that plays a video before it is posted. Every way onto that page
 * comes through here, and for a video TikTok's camera filmed the caller hands it a fixed 30.
 */
internal object PreviewSettingsFingerprint : Fingerprint(
    returnType = PREVIEW,
    parameters = listOf(MODEL, "I", "I", "I"),
    strings = listOf("EditPageModelExt -> toPreviewParams: "),
)

/** The step that encodes a story again at a low bit rate when the connection is slow. Stories only. */
internal object StoryRateFingerprint : Fingerprint(
    returnType = "V",
    strings = listOf("StoryWeakNet override HwBps: "),
)

/** Leaves the step out while posts keep their quality. */
internal fun MutableMethod.prepareStoryHook(): () -> Unit {
    val body = implementation ?: throw PatchException("The story bit rate step has no code")
    if (AccessFlags.STATIC.isSet(accessFlags) || parameterTypes.size != 1 || body.registerCount < 3) {
        throw PatchException("Unexpected story bit rate layout in $definingClass->$name")
    }
    return {
        addInstructionsWithLabels(
            0,
            """
                invoke-static {}, $EXTENSION->keepStory()Z
                move-result v0
                if-eqz v0, :tiktok
                return-void
            """,
            ExternalLabel("tiktok", getInstruction(0)),
        )
    }
}

/** TikTok's check whether an upload must be encoded again, which logs every reason it looked at. */
internal object RecodeCheckFingerprint : Fingerprint(
    returnType = "V",
    strings = listOf("UploadNeedRecode isFastImportNotAllow:"),
)

/**
 * Where [this] multiplies the file's bit rate before comparing it with TikTok's limit: the register
 * that holds the rate, right after the call that measured the file. The other reasons in the check
 * (stickers, effects, filters, HDR) stay as they are.
 */
internal fun MutableMethod.prepareRecodeHook(): () -> Unit {
    val code = implementation?.instructions ?: throw PatchException("The recode check has no code")
    val at = code.indices.singleOrNull { i ->
        i >= 2 && code[i].opcode == Opcode.MUL_INT_LIT16 && (code[i] as NarrowLiteralInstruction).narrowLiteral == 1000 &&
            code[i - 1].opcode == Opcode.MOVE_RESULT && code[i - 2].opcode == Opcode.INVOKE_STATIC &&
            code[i - 2].getReference<MethodReference>()?.let {
                it.returnType == "I" && it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/String;")
            } == true &&
            (code[i - 1] as OneRegisterInstruction).registerA == (code[i] as TwoRegisterInstruction).registerB
    } ?: throw PatchException("Can't find where $definingClass->$name compares the file's bit rate")
    val rate = (code[at - 1] as OneRegisterInstruction).registerA
    return {
        addInstructions(
            at,
            """
                invoke-static/range {v$rate .. v$rate}, $EXTENSION->measuredRate(I)I
                move-result v$rate
            """,
        )
    }
}

/** Hands the post and the finished settings over right before they are returned. */
internal fun MutableMethod.preparePreviewHook(): () -> Unit {
    fun changed(): Nothing = throw PatchException("Unexpected video preview layout in $definingClass->$name")
    val body = implementation ?: changed()
    val code = body.instructions
    if (!AccessFlags.STATIC.isSet(accessFlags)) changed()
    val post = body.registerCount - parameterTypes.size
    val exit = code.indices.singleOrNull { code[it].opcode == Opcode.RETURN_OBJECT } ?: changed()
    val output = (code[exit] as OneRegisterInstruction).registerA
    if (post !in 0..15 || output !in 0..15 || post == output) changed()
    for (op in code) {
        if (!op.opcode.setsRegister()) continue
        val register = (op as? OneRegisterInstruction)?.registerA ?: changed()
        if (register == post || (op.opcode.setsWideRegister() && register + 1 == post)) changed()
    }
    return {
        addInstructionsAtControlFlowLabel(
            exit,
            "invoke-static {v$post, v$output}, $EXTENSION->previewAsPosted(Ljava/lang/Object;Ljava/lang/Object;)V",
        )
    }
}

/** Validate both sites before the patch makes any writes. Neither needs a scratch register. */
internal fun MutableMethod.prepareRateHook(importing: Boolean): () -> Unit {
    fun changed(): Nothing = throw PatchException("Unexpected video encoder layout in $definingClass->$name")
    val body = implementation ?: changed()
    val code = body.instructions
    if (!AccessFlags.STATIC.isSet(accessFlags) || parameterTypes.any { it == "J" || it == "D" }) changed()
    val firstArg = body.registerCount - parameterTypes.size
    val exit = code.indices.singleOrNull { code[it].opcode == Opcode.RETURN_OBJECT } ?: changed()
    val output = (code[exit] as OneRegisterInstruction).registerA

    // The publish builder reuses p0, but keeps its initial low-register copy of the edit model.
    val source = if (importing) firstArg else {
        val copy = code.first() as? TwoRegisterInstruction ?: changed()
        if (copy.opcode != Opcode.MOVE_OBJECT_FROM16 || copy.registerB != firstArg) changed()
        copy.registerA
    }
    if (source == output || source !in 0..15 || output !in 0..15) changed()
    for (op in code.drop(if (importing) 0 else 1)) {
        if (!op.opcode.setsRegister()) continue
        val register = (op as? OneRegisterInstruction)?.registerA ?: changed()
        if (register == source || (op.opcode.setsWideRegister() && register + 1 == source)) changed()
    }
    val hook = if (importing) "preserveImportRate" else "preservePublishRate"
    return {
        addInstructionsAtControlFlowLabel(
            exit,
            "invoke-static {v$source, v$output}, $EXTENSION->$hook(Ljava/lang/Object;Ljava/lang/Object;)V",
        )
    }
}
