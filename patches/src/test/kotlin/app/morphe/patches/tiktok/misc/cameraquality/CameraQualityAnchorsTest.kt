/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under GPL v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.patches.tiktok.misc.cameraquality

import app.morphe.Fixtures
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.util.getReference
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CameraQualityAnchorsTest {
    @Test
    fun `every answer of TikTok's goes through the choice, and a missing place stops the patch first`() {
        Fixtures.forEachDeclared { apk ->
            val owners = owners(apk)
            val methods = owners.values.flatten().associateBy { it.toString() }
            val before = methods.mapValues { (_, method) -> method.code().size }
            val answers = mapOf(
                "$AV_SETTINGS->getRecordVideoSize(Z)[I" to "size",
                "$AV_SETTINGS->$CACHED_RATE()F" to "bitrate",
                "$AV_SETTINGS->getRecordBitrate($MODEL)F" to "bitrate",
                "$AV_SETTINGS->enableHardEncodeForRecord()Z" to "hardware",
                "$PREVIEW_SIZES->LIZIZ(LX/0sWU;LX/0sWW;)[I" to "preview",
            )
            val holder = "$SIZE_HOLDER->LIZ()V"
            val zoom = "$CAMERA->f5()Z"
            val page = "$SCENE->onActivityCreated(Landroid/os/Bundle;)V"
            val sessions = listOf(
                "$SESSION->LJIIJ(Landroid/util/Range;)Landroid/util/Range;",
                "$PHOTO_SESSION->LJIIJ(Landroid/util/Range;)Landroid/util/Range;",
                "$PHOTO_SESSION->LJJJLZIJ([Landroid/util/Range;)Landroid/util/Range;",
            )
            val bundle = "$RECORDER->LJFF(Lcom/ss/android/vesdk/VEVideoEncodeSettings;)" +
                "Lcom/ss/android/ttve/nativePort/TEBundle;"
            val sent = listOf(
                "$SESSION->LJIIL(Ljava/util/List;LX/1R6F;Landroid/os/Handler;)V",
                "$SESSION->LJJJJL(Landroid/hardware/camera2/CaptureRequest\$Builder;" +
                    "Landroid/hardware/camera2/CameraCaptureSession\$CaptureCallback;Landroid/os/Handler;)LX/1R6p;",
            )
            val targets = answers.keys + holder + zoom + page + sessions + sent + bundle
            for (missing in targets) {
                assertThrows("Missing $missing", PatchException::class.java) {
                    hookCameraQuality { owner -> owners.getValue(owner).filterNot { it === methods[missing] } }
                }
                for (target in targets) assertEquals(target, before[target], methods.getValue(target).code().size)
            }

            hookCameraQuality { owners.getValue(it) }
            for ((target, hook) in answers) {
                val code = methods.getValue(target).code()
                val exits = code.indices.filter { code[it].opcode == Opcode.RETURN || code[it].opcode == Opcode.RETURN_OBJECT }
                assertEquals(target, before.getValue(target)!! + 2 * exits.size, code.size)
                for (exit in exits) {
                    val answer = (code[exit] as OneRegisterInstruction).registerA
                    assertEquals(target, answer, (code[exit - 1] as OneRegisterInstruction).registerA)
                    val call = code[exit - 2]
                    assertEquals(target, QUALITY, call.getReference<MethodReference>()!!.definingClass)
                    assertEquals(target, hook, call.getReference<MethodReference>()!!.name)
                    assertEquals(target, answer, (call as RegisterRangeInstruction).startRegister)
                }
            }
            for (target in sessions) {
                val method = methods.getValue(target)
                val code = method.code()
                val exits = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }
                assertEquals(target, before.getValue(target) + 3 * exits.size, code.size)
                for (exit in exits) {
                    val answer = (code[exit] as OneRegisterInstruction).registerA
                    assertEquals(target, answer, (code[exit - 1] as OneRegisterInstruction).registerA)
                    val call = code[exit - 2] as FiveRegisterInstruction
                    assertEquals(target, "frames", code[exit - 2].getReference<MethodReference>()!!.name)
                    val camera = code[exit - 3] as TwoRegisterInstruction
                    assertEquals(target, listOf(camera.registerA, answer), listOf(call.registerC, call.registerD))
                    assertEquals(target, method.implementation!!.registerCount - 2, camera.registerB)
                }
            }
            for (target in sent) {
                val code = methods.getValue(target).code()
                assertEquals(target, before.getValue(target) + 2, code.size)
                val build = code.indices.single { code[it].getReference<MethodReference>()?.name == "build" }
                val call = code[build - 1] as FiveRegisterInstruction
                assertEquals(target, "steady", code[build - 1].getReference<MethodReference>()!!.name)
                assertEquals("the request that is built next", (code[build] as FiveRegisterInstruction).registerC, call.registerD)
                assertEquals(target, (code[build - 2] as TwoRegisterInstruction).registerA, call.registerC)
            }
            // The session's check for a missing session jumps past its own answer, onto the hook.
            val repeats = methods.getValue(sent[1]).implementation!!
            val hook = repeats.instructions.first { it.getReference<MethodReference>()?.name == "steady" }.location.index - 1
            assertEquals(
                1,
                repeats.instructions.count { it is BuilderOffsetInstruction && it.target.location.index == hook },
            )

            val recorder = methods.getValue(bundle).code()
            val asks = recorder.indices.single { recorder[it].getReference<MethodReference>()?.definingClass == QUALITY }
            assertEquals("rate", recorder[asks].getReference<MethodReference>()!!.name)
            assertEquals("getFps", recorder[asks - 2].getReference<MethodReference>()!!.name)
            assertEquals("setInt", recorder[asks + 2].getReference<MethodReference>()!!.name)
            assertEquals(
                (recorder[asks + 1] as OneRegisterInstruction).registerA,
                (recorder[asks + 2] as FiveRegisterInstruction).registerE,
            )

            val renewed = methods.getValue(holder)
            assertEquals("fresh", renewed.code().first().getReference<MethodReference>()!!.name)
            assertEquals(renewed.implementation!!.registerCount - 1, (renewed.code().first() as RegisterRangeInstruction).startRegister)

            val front = methods.getValue(zoom).code()
            val asked = front.indices.single { front[it].getReference<MethodReference>()?.name == "blocksFrontZoom" }
            assertEquals(Opcode.IGET_BOOLEAN, front[asked - 1].opcode)
            assertEquals(Opcode.IF_EQZ, front[asked + 3].opcode)
            assertEquals((front[asked + 3] as OneRegisterInstruction).registerA, (front[asked + 1] as OneRegisterInstruction).registerA)

            assertEquals(1, methods.getValue(page).code().count { it.getReference<MethodReference>()?.definingClass == BUTTON })
        }
    }

    private fun MutableMethod.code() = implementation?.instructions?.filter { it.opcode != Opcode.NOP }.orEmpty()

    private fun owners(apk: File): Map<String, List<MutableMethod>> {
        val found = mutableMapOf<String, List<MutableMethod>>()
        val dex = Fixtures.dexContainer(apk)
        for (entry in dex.dexEntryNames) {
            for (host in dex.getEntry(entry)!!.dexFile.classes) {
                if (host.type in HOOKED_OWNERS) found[host.type] = host.methods.map(::MutableMethod)
            }
            if (found.size == HOOKED_OWNERS.size) break
        }
        assertEquals(apk.name, HOOKED_OWNERS.toSet(), found.keys)
        return found
    }
}
