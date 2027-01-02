/*
 * Copyright 2026 LuxTik contributors
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.patches.tiktok.interaction.ghostmode

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.tiktok.shared.guardAtEntry
import app.morphe.util.addInstructions
import app.morphe.util.addInstructionsWithLabels
import app.morphe.util.getReference
import app.morphe.util.numberOfParameterRegisters
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val LIVE_GUEST_EXTENSION = "Lapp/morphe/extension/tiktok/ghostmode/LiveGuest;"

/** The lancet that turns TikTok's request into the call it sends, next to [NETWORK_EXECUTE_CALL]. */
internal const val NETWORK_CREATE_CALL =
    "com_bytedance_retrofit2_CallServerInterceptor_com_ss_android_ugc_aweme_feed_lancet_NetworkUtilsLancet_createRawCall"
internal const val NETWORK_REQUEST = "Lcom/bytedance/retrofit2/client/Request;"
private const val LIVE_FORCE_HTTP =
    "Lcom/bytedance/android/livesdk/livesetting/message/LiveMessageForceHttpSetting;"

/**
 * The LIVE chat client's two ways to open its constant connection. The connection signs in below
 * the app's requests, where the account can't be taken off, so a hidden room doesn't open it and
 * its chat comes by requests. Both are the interface's own names, kept by TikTok.
 */
internal object LiveChatReconnectFingerprint : Fingerprint(
    name = "connectToWebSocketReuse",
    returnType = "V",
    parameters = listOf(),
    strings = listOf("wss://", "https://"),
)

internal object LiveChatConnectFingerprint : Fingerprint(
    name = "connectToWebSocket",
    returnType = "V",
    parameters = listOf("Ljava/util/Map;", "Ljava/lang/String;"),
    strings = listOf("live_region", "cursor"),
)

/** The LIVE chat client's request for new messages, which says how it wants the next ones. */
internal object LiveChatFetchFingerprint : Fingerprint(
    name = "apiCall",
    returnType = "V",
    parameters = listOf("Ljava/util/Map;", "I", "Z"),
    strings = listOf("resp_content_type", "internal_ext"),
)

/** Where the chat's request learns TikTok does without the connection, and the register it's in. */
internal class ForcedRequests(val index: Int, val register: Int)

/**
 * Finds the one read of TikTok's "chat by requests only" setting in the chat's request. Throws by
 * name when it's gone or doubled, so a moved one fails Ghost mode with nothing written.
 */
internal fun planChatByRequests(fetch: Method): ForcedRequests {
    val code = fetch.implementation?.instructions?.toList()
        ?: throw PatchException("Ghost mode: the LIVE chat's request has no body.")
    val reads = code.indices.filter {
        code[it].getReference<MethodReference>()?.let { to -> to.definingClass == LIVE_FORCE_HTTP && to.returnType == "Z" } == true
    }
    val read = reads.singleOrNull()
        ?: throw PatchException("Ghost mode: expected one \"LIVE chat by requests\" setting read, found ${reads.size}.")
    val answer = code.getOrNull(read + 1)
    if (answer?.opcode != Opcode.MOVE_RESULT) {
        throw PatchException("Ghost mode: the LIVE chat's request no longer uses its \"by requests\" setting.")
    }
    return ForcedRequests(read + 2, (answer as OneRegisterInstruction).registerA)
}

/** Answers that setting with yes for a hidden room, so TikTok asks for messages and nothing else. */
internal fun MutableMethod.askForHiddenChatByRequests(plan: ForcedRequests) {
    addInstructionsWithLabels(
        plan.index,
        """
            if-nez v${plan.register}, :by_requests
            invoke-static/range {p0 .. p0}, $LIVE_GUEST_EXTENSION->chatByRequests(Ljava/lang/Object;)Z
            move-result v${plan.register}
            :by_requests
            nop
        """,
    )
}

/** Checks the call lancet takes the interceptor and the request, so the request is its p1. */
internal fun planGuestRequests(lancet: Method): Int {
    val takes = lancet.parameterTypes.map { it.toString() }
    if (takes != listOf(CALL_SERVER_INTERCEPTOR, NETWORK_REQUEST)) {
        throw PatchException("Ghost mode: TikTok's network call is made from $takes, not from its request.")
    }
    val registers = lancet.implementation?.registerCount
        ?: throw PatchException("Ghost mode: the method that makes TikTok's network call has no body.")
    val request = registers - lancet.numberOfParameterRegisters + 1
    if (request > 0xff) throw PatchException("Ghost mode: TikTok's request sits in a register out of reach.")
    return request
}

/** Puts [LIVE_GUEST_EXTENSION]'s answer in place of the request before the call is made from it. */
internal fun MutableMethod.sendHiddenLivesAsGuest() {
    planGuestRequests(this)
    addInstructions(
        0,
        """
            invoke-static/range {p1 .. p1}, $LIVE_GUEST_EXTENSION->request(Ljava/lang/Object;)Ljava/lang/Object;
            move-result-object p1
            check-cast p1, $NETWORK_REQUEST
        """,
    )
}

/** Leaves the constant connection closed for a hidden room. */
internal fun MutableMethod.keepHiddenChatOffTheSocket() {
    guardAtEntry(
        "Ghost mode",
        "invoke-static/range {p0 .. p0}, $LIVE_GUEST_EXTENSION->chatByRequests(Ljava/lang/Object;)Z",
        "return-void",
    )
}
