package app.morphe.patches.tiktok.interaction.hdupload

import app.morphe.Fixtures
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.takes
import app.morphe.util.getReference
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadFrameRateAnchorsTest {
    @Test fun bothEncodersPassTheSourceAndFinalSettingsBeforeReturning() {
        Fixtures.forEachDeclared { apk ->
            val container = Fixtures.dexContainer(apk, Opcodes.getDefault())
            val imports = mutableListOf<Method>()
            val posts = mutableListOf<Method>()
            val checks = mutableListOf<Method>()
            val setters = mutableListOf<Method>()
            val previews = mutableListOf<Method>()
            val stories = mutableListOf<Method>()
            for (entry in container.dexEntryNames) {
                for (type in container.getEntry(entry)!!.dexFile.classes) {
                    for (method in type.methods) {
                        if (type.type == ENCODE_SETTINGS && method.name == "setFps" &&
                            method.parameterTypes.joinToString("") == "I"
                        ) setters += method
                        if (method.implementation != null && RecodeCheckFingerprint.takes(method, type)) checks += method
                        if (method.implementation != null && StoryRateFingerprint.takes(method, type)) stories += method
                        if (method.returnType == PREVIEW && method.implementation != null &&
                            PreviewSettingsFingerprint.takes(method, type)
                        ) previews += method
                        if (method.returnType != ENCODE_SETTINGS || method.implementation == null) continue
                        if (ImportRateFingerprint.takes(method, type)) imports += method
                        if (PublishRateFingerprint.takes(method, type)) posts += method
                    }
                }
            }

            // VE's one-argument setter updates the target and clears the separate publish cap.
            val writes = setters.single().implementation!!.instructions
                .filter { it.opcode == Opcode.IPUT }
                .map { it.getReference<FieldReference>()!!.name }
            assertEquals(listOf("fps", "publishFps"), writes)
            checkHook(imports.single(), true, "preserveImportRate")
            checkHook(posts.single(), false, "preservePublishRate")
            checkRecode(checks.single())
            checkPreview(previews.single())
            checkStory(stories.single())
        }
    }

    /** Only the file's bit rate is answered for. Every other reason to encode again stays TikTok's. */
    private fun checkRecode(original: Method) {
        val method = MutableMethod(original)
        val size = original.implementation!!.instructions.count()
        method.prepareRecodeHook().invoke()
        val code = method.implementation!!.instructions.toList()
        assertEquals(size + 2, code.size)
        val at = code.indices.single { code[it].getReference<MethodReference>()?.name == "measuredRate" }
        val rate = (code[at - 1] as OneRegisterInstruction).registerA
        assertEquals(Opcode.MOVE_RESULT, code[at - 1].opcode)
        assertEquals(rate, (code[at + 1] as OneRegisterInstruction).registerA)
        assertEquals(Opcode.MUL_INT_LIT16, code[at + 2].opcode)
        assertEquals(Opcode.IF_LE, code[at + 3].opcode)
    }

    /** One question in front, and TikTok's step untouched behind it. */
    private fun checkStory(original: Method) {
        val method = MutableMethod(original)
        val size = original.implementation!!.instructions.count()
        method.prepareStoryHook().invoke()
        val code = method.implementation!!.instructions.toList()
        assertEquals(size + 4, code.size)
        assertEquals("keepStory", code[0].getReference<MethodReference>()!!.name)
        assertEquals(listOf(Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.RETURN_VOID), code.subList(1, 4).map { it.opcode })
    }

    /** The post and the finished settings, right before every return of the page's settings. */
    private fun checkPreview(original: Method) {
        val method = MutableMethod(original)
        val size = original.implementation!!.instructions.count()
        method.preparePreviewHook().invoke()
        val code = method.implementation!!.instructions.toList()
        assertEquals(size + 1, code.size)
        val exit = code.indices.single { code[it].opcode == Opcode.RETURN_OBJECT }
        val invoke = code[exit - 1]
        assertEquals("previewAsPosted", invoke.getReference<MethodReference>()!!.name)
        val args = invoke as FiveRegisterInstruction
        assertEquals(original.implementation!!.registerCount - 4, args.registerC)
        assertEquals((code[exit] as OneRegisterInstruction).registerA, args.registerD)
    }

    private fun checkHook(original: Method, importing: Boolean, name: String) {
        val method = MutableMethod(original)
        val size = original.implementation!!.instructions.count()
        method.prepareRateHook(importing).invoke()
        val code = method.implementation!!.instructions.toList()
        assertEquals(size + 1, code.size)
        val exit = code.indices.single { code[it].opcode == Opcode.RETURN_OBJECT }
        val invoke = code[exit - 1]
        assertEquals(Opcode.INVOKE_STATIC, invoke.opcode)
        assertEquals(name, invoke.getReference<MethodReference>()!!.name)
        val args = invoke as FiveRegisterInstruction
        assertEquals(2, args.registerCount)
        assertEquals((code[exit] as OneRegisterInstruction).registerA, args.registerD)
        assertTrue(args.registerC != args.registerD)
        assertEquals(
            if (importing) original.implementation!!.registerCount - 1 else
                (code.first() as OneRegisterInstruction).registerA,
            args.registerC,
        )
    }
}
