/*
 * Copyright 2026 LuxTik contributors
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.patches.tiktok.interaction.ghostmode

import app.morphe.Fixtures
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.takes
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A hidden LIVE watched as a guest: on each declared build the request TikTok makes a call from
 * goes through LuxTik first, and the LIVE chat asks for its messages without opening the constant
 * connection, which signs in where the account can't be taken off.
 */
class LiveGuestViewTest {
    private fun reference(instruction: Any) = (instruction as? ReferenceInstruction)?.reference?.toString()

    @Test
    fun `each declared build makes its network call from the request LuxTik answers with`() {
        Fixtures.forEachDeclared { apk ->
            val container = Fixtures.dexContainer(apk, Opcodes.getDefault())
            val lancets = container.dexEntryNames
                .flatMap { container.getEntry(it)!!.dexFile.classes }
                .filter { it.type == CALL_SERVER_INTERCEPTOR }.flatMap { it.methods }
                .filter { it.name == NETWORK_CREATE_CALL && it.implementation != null }
                .distinctBy { it.toString() }
            assertEquals("${apk.name}: createRawCall lancets", 1, lancets.size)
            val method = MutableMethod(lancets.single())
            val stock = method.implementation!!.instructions.map { it.opcode }
            method.sendHiddenLivesAsGuest()
            val code = method.implementation!!.instructions.toList()
            val request = method.implementation!!.registerCount - 1
            assertEquals("$LIVE_GUEST_EXTENSION->request(Ljava/lang/Object;)Ljava/lang/Object;", reference(code[0]))
            assertEquals(request, (code[0] as RegisterRangeInstruction).startRegister)
            assertEquals(listOf(Opcode.MOVE_RESULT_OBJECT, Opcode.CHECK_CAST), code.subList(1, 3).map { it.opcode })
            assertEquals(listOf(request, request), code.subList(1, 3).map { (it as OneRegisterInstruction).registerA })
            assertEquals(NETWORK_REQUEST, reference(code[2]))
            assertEquals("${apk.name}: TikTok's own code changed", stock, code.drop(3).map { it.opcode })
        }
    }

    @Test
    fun `each declared build's LIVE chat asks for a hidden room's messages by requests`() {
        Fixtures.forEachDeclared { apk ->
            val container = Fixtures.dexContainer(apk, Opcodes.getDefault())
            val classes = container.dexEntryNames.flatMap { container.getEntry(it)!!.dexFile.classes }
            fun only(what: String, fingerprint: Fingerprint) = classes.flatMap { cls ->
                cls.methods.filter { it.implementation != null && fingerprint.takes(it, cls) }
            }.distinctBy { it.toString() }.also { assertEquals("${apk.name}: $what $it", 1, it.size) }.single()

            val fetch = only("chat requests", LiveChatFetchFingerprint)
            val connects = listOf(
                only("chat reconnects", LiveChatReconnectFingerprint), only("chat connects", LiveChatConnectFingerprint),
            )
            assertEquals("one chat client", 1, (connects + fetch).map { it.definingClass }.distinct().size)
            val client = classes.first { it.type == fetch.definingClass }
            assertTrue("${apk.name}: it says which room it's for", client.methods.any {
                it.name == "getRoomId" && it.returnType == "J" && it.parameterTypes.isEmpty()
            })

            val asked = "$LIVE_GUEST_EXTENSION->chatByRequests(Ljava/lang/Object;)Z"
            val mutable = MutableMethod(fetch)
            val plan = planChatByRequests(mutable)
            mutable.askForHiddenChatByRequests(plan)
            val code = mutable.implementation!!.instructions.toList()
            assertEquals(Opcode.IF_NEZ, code[plan.index].opcode)
            assertEquals(asked, reference(code[plan.index + 1]))
            assertEquals(plan.register, (code[plan.index + 2] as OneRegisterInstruction).registerA)
            // The setting's own question follows, now about either answer.
            val question = code.drop(plan.index + 3).first { it.opcode == Opcode.IF_EQZ || it.opcode == Opcode.IF_NEZ }
            assertEquals(plan.register, (question as OneRegisterInstruction).registerA)

            connects.forEach { connect ->
                val closed = MutableMethod(connect)
                closed.keepHiddenChatOffTheSocket()
                val guarded = closed.implementation!!.instructions.toList()
                assertEquals(asked, reference(guarded[0]))
                assertEquals(Opcode.RETURN_VOID, guarded[3].opcode)
            }
        }
    }

    @Test
    fun `a network call made from something else, or a chat without the setting, stops the patch`() {
        Fixtures.forEachDeclared { apk ->
            val container = Fixtures.dexContainer(apk, Opcodes.getDefault())
            val other = container.dexEntryNames
                .flatMap { container.getEntry(it)!!.dexFile.classes }
                .first { it.type == CALL_SERVER_INTERCEPTOR }.methods
                .first { it.name == NETWORK_EXECUTE_CALL && it.implementation != null }
            assertThrows(PatchException::class.java) { planGuestRequests(other) }
            assertThrows(PatchException::class.java) { planChatByRequests(other) }
        }
    }
}
