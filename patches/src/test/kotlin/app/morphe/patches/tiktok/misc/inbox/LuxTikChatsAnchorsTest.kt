/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.patches.tiktok.misc.inbox

import app.morphe.BridgeTypeFlow
import app.morphe.Fixtures
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.tiktok.interaction.sharesheet.KeptShareLimitFingerprint
import app.morphe.patches.tiktok.interaction.sharesheet.SHARE_MORE_PEOPLE
import app.morphe.patches.tiktok.interaction.sharesheet.ServerShareLimitFingerprint
import app.morphe.patches.tiktok.interaction.sharesheet.raiseShareLimit
import app.morphe.patches.tiktok.interaction.sharesheet.shareLimitWrites
import app.morphe.takes
import app.morphe.util.addInstructions
import app.morphe.util.getReference
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What LuxTik's own chat and share patches hook, held to each declared build: every lookup finds one
 * method, and the code put in place of the extension's empty bodies passes types TikTok takes.
 */
class LuxTikChatsAnchorsTest {
    private class Found(val method: Method, val owner: ClassDef)

    private fun find(apk: File, vararg wanted: Fingerprint): List<Found> {
        val hits = wanted.map { mutableListOf<Found>() }
        val container = Fixtures.dexContainer(apk, Opcodes.getDefault())
        for (entry in container.dexEntryNames) for (owner in container.getEntry(entry)!!.dexFile.classes) {
            for (method in owner.methods) wanted.forEachIndexed { at, one -> if (one.takes(method, owner)) hits[at] += Found(method, owner) }
        }
        hits.forEachIndexed { at, found -> assertEquals("lookup $at: ${found.map { "${it.owner.type}->${it.method.name}" }}", 1, found.size) }
        return hits.map { it.single() }
    }

    /** One of the extension's empty bodies, with nothing but its parameters for registers and one spare. */
    private fun stub(returns: String, vararg takes: String) = MutableMethod(ImmutableMethod(
        "Lstub;", "stub", takes.map { ImmutableMethodParameter(it, null, null) }, returns,
        AccessFlags.STATIC.value, null, null,
        ImmutableMethodImplementation(takes.size + 1, listOf(ImmutableInstruction10x(Opcode.NOP)), null, null),
    ))

    private fun fits(version: String, method: MutableMethod, smali: String) {
        method.addInstructions(0, smali)
        assertEquals("$version: ${BridgeTypeFlow.check(method)}", emptyList<BridgeTypeFlow.Problem>(), BridgeTypeFlow.check(method))
    }

    @Test
    fun `the batch read, the chats on a page and the lookup by id are there once`() {
        Fixtures.forEachDeclared { apk ->
            val version = Fixtures.versionOf(apk)
            val read = find(apk, BatchReadFingerprint).single()
            val query = checkNotNull(pageQueryIn(read.owner)) { "$version: no page query" }
            val page = find(apk, InboxPageFingerprint(query.parameterTypes[0].toString())).single().method
            val any = "Ljava/lang/Object;"
            fits(version, stub("Ljava/util/List;", any, any), listedBridge(page, query))
            fits(version, stub("V", any, any, "Ljava/util/List;", any, any, any), batchReadBridge(page, read.method))
            val lookup = chatLookupIn(read.owner).getOrThrow()
            fits(version, stub(any, "Ljava/lang/String;", any), lookup.bridge())
        }
    }

    @Test
    fun `both places that make the messaging settings store the raised limit`() {
        Fixtures.forEachDeclared { apk ->
            val version = Fixtures.versionOf(apk)
            for (found in find(apk, KeptShareLimitFingerprint, ServerShareLimitFingerprint)) {
                val writes = found.method.shareLimitWrites()
                assertTrue("$version: ${found.method.name} stores no limit", writes.isNotEmpty())
                val patched = MutableMethod(found.method)
                patched.raiseShareLimit()
                val calls = patched.implementation!!.instructions.count {
                    it.getReference<MethodReference>()?.definingClass == SHARE_MORE_PEOPLE
                }
                assertEquals("$version: ${found.method.name}", writes.size, calls)
                assertEquals(emptyList<BridgeTypeFlow.Problem>(), BridgeTypeFlow.check(patched))
            }
        }
    }
}
