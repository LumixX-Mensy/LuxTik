/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.patches.tiktok.misc.inbox

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.patches.tiktok.misc.extension.sharedExtensionPatch
import app.morphe.patches.tiktok.misc.settings.SettingsStatusLoadFingerprint
import app.morphe.patches.tiktok.misc.settings.configurableBytecodePatch as bytecodePatch
import app.morphe.patches.tiktok.misc.settings.settingsPatch
import app.morphe.util.addInstruction
import app.morphe.util.addInstructions
import app.morphe.util.getReference
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val READ_ALL_PATCH = "Read all chats"
private const val READ_ALL_CHATS = "Lapp/morphe/extension/tiktok/inbox/ReadAllChats;"
private const val READ_ALERTS_PATCH = "Say when your message is read"
private const val READ_ALERTS = "Lapp/morphe/extension/tiktok/inbox/ReadAlerts;"
private const val STATUS = "Lapp/morphe/extension/tiktok/settings/SettingsStatus;"
private const val FUNCTION_0 = "Lkotlin/jvm/functions/Function0;"
private const val STRING = "Ljava/lang/String;"
private const val LIST = "Ljava/util/List;"
private const val CONVERSATION = "Lcom/bytedance/im/core/conversation/core/model/Conversation;"

/** Where TikTok says these chats were read from, its own name for the Inbox. */
private const val INBOX_PAGE = "notification_page"

/**
 * TikTok's batch read of chats: where it was asked from, chat ids or the chats themselves, the page
 * they're on, which batch action it is and what to call when it's over.
 */
internal object BatchReadFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf(STRING, LIST, LIST, "L", "L", FUNCTION_0),
    strings = listOf("start batchMarkRead, conv size: "),
    custom = { method, _ -> AccessFlags.STATIC.isSet(method.accessFlags) },
)

/** The page of the Inbox that's open now, with the filter tab and filters picked on it. */
internal class InboxPageFingerprint(page: String) : Fingerprint(
    returnType = page,
    parameters = listOf(),
    strings = listOf(INBOX_PAGE),
    custom = { method, _ -> AccessFlags.STATIC.isSet(method.accessFlags) },
)

/** In the batch actions' class, the query for every chat on a page. */
internal fun pageQueryIn(actions: ClassDef): Method? = actions.methods.singleOrNull { method ->
    AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == LIST && method.parameterTypes.size == 1 &&
        method.parameterTypes[0].startsWith("L") &&
        method.implementation?.instructions?.any { it.getReference<FieldReference>()?.type?.endsWith("FilterTabType;") == true ||
            it.getReference<MethodReference>()?.returnType?.endsWith("FilterTabType;") == true } == true
}

/** How TikTok gets at its chats: the companion, the accessor on it and the lookup by id. */
internal class ChatLookup(val companion: FieldReference, val model: MethodReference, val byId: MethodReference)

/** The lookup as the batch actions' class makes it, or a message saying which step is missing. */
internal fun chatLookupIn(actions: ClassDef): Result<ChatLookup> {
    fun missing(what: String) = Result.failure<ChatLookup>(IllegalStateException(what))
    val calls = actions.methods.flatMap { method ->
        method.implementation?.instructions?.mapNotNull { it.getReference<MethodReference>() }.orEmpty()
    }
    val byId = calls.filter {
        it.returnType == CONVERSATION && it.parameterTypes.map(CharSequence::toString) == listOf(STRING)
    }.distinctBy { it.toString() }.singleOrNull() ?: return missing("no single chat lookup by id")
    val model = calls.filter {
        it.returnType == byId.definingClass && it.parameterTypes.map(CharSequence::toString) == listOf(it.definingClass)
    }.distinctBy { it.toString() }.singleOrNull() ?: return missing("no single way to TikTok's chats")
    val companion = actions.methods.flatMap { method ->
        method.implementation?.instructions?.mapNotNull { it.getReference<FieldReference>() }.orEmpty()
    }.filter { it.type == model.definingClass }.distinctBy { it.toString() }.singleOrNull()
        ?: return missing("no single companion")
    return Result.success(ChatLookup(companion, model, byId))
}

/** `ReadAllChats.listed`: the chats on the page that's open. Its two parameters are p0 and p1. */
internal fun listedBridge(page: Method, query: Method) = """
    invoke-static {}, ${page.definingClass}->${page.name}()${page.returnType}
    move-result-object p0
    invoke-static { p0 }, ${query.definingClass}->${query.name}(${query.parameterTypes[0]})$LIST
    move-result-object p0
    return-object p0
"""

/** `ReadAllChats.markRead`: its six parameters are the batch read's own, in the batch read's order. */
internal fun batchReadBridge(page: Method, read: Method): String {
    val kind = read.parameterTypes[4]
    return """
        const-class p4, $kind
        const-string p0, "READ_ALL"
        invoke-static { p4, p0 }, Ljava/lang/Enum;->valueOf(Ljava/lang/Class;$STRING)Ljava/lang/Enum;
        move-result-object p4
        check-cast p4, $kind
        invoke-static {}, ${page.definingClass}->${page.name}()${page.returnType}
        move-result-object p3
        const-string p0, "$INBOX_PAGE"
        const/4 p1, 0x0
        check-cast p5, $FUNCTION_0
        invoke-static/range { p0 .. p5 }, ${read.definingClass}->${read.name}(${read.parameterTypes.joinToString("")})V
        return-void
    """
}

/** `ReadAlerts.chat`: the chat by the id in p0, or null with TikTok's messaging not up yet. */
internal fun ChatLookup.bridge() = """
    sget-object p1, $companion
    invoke-static { p1 }, $model
    move-result-object p1
    if-eqz p1, :morphe_no_chats
    invoke-interface { p1, p0 }, $byId
    move-result-object p1
    :morphe_no_chats
    return-object p1
"""

@Suppress("unused")
val readAllChatsPatch = bytecodePatch(
    name = READ_ALL_PATCH,
    description = "Press and hold the Inbox tab and tap Mark all chats as read to clear every unread chat at " +
        "once, with TikTok's own batch action. Starts on. The switch is in LuxTik settings > Inbox.",
) {
    category("Inbox")
    dependsOn(settingsPatch, sharedExtensionPatch)
    compatibleWith(*AppCompatibilities.tiktok())

    execute {
        val read = BatchReadFingerprint.method
        val query = pageQueryIn(BatchReadFingerprint.classDef)
            ?: throw PatchException("$READ_ALL_PATCH: TikTok's query for every chat on a page moved.")
        val page = InboxPageFingerprint(query.parameterTypes[0].toString()).method
        val stubs = mutableClassDefBy(READ_ALL_CHATS).methods
        val listed = stubs.singleOrNull { it.name == "listed" && it.parameterTypes.size == 2 }
            ?: throw PatchException("$READ_ALL_PATCH: the extension has no listed to fill in.")
        val markRead = stubs.singleOrNull { it.name == "markRead" && it.parameterTypes.size == 6 }
            ?: throw PatchException("$READ_ALL_PATCH: the extension has no markRead to fill in.")
        listed.addInstructions(0, listedBridge(page, query))
        markRead.addInstructions(0, batchReadBridge(page, read))
        SettingsStatusLoadFingerprint.method.addInstruction(0, "invoke-static {}, $STATUS->enableReadAllChats()V")
    }
}

@Suppress("unused")
val readAlertsPatch = bytecodePatch(
    name = READ_ALERTS_PATCH,
    description = "Tells you when somebody read the last message you sent them, while TikTok is running. " +
        "Starts off. Turn it on in LuxTik settings > Inbox.",
) {
    category("Inbox")
    dependsOn(settingsPatch, sharedExtensionPatch)
    compatibleWith(*AppCompatibilities.tiktok())

    execute {
        val push = ReadPushFingerprint.method
        val lookup = chatLookupIn(BatchReadFingerprint.classDef).getOrElse {
            throw PatchException("$READ_ALERTS_PATCH: ${it.message}.")
        }
        val chat = mutableClassDefBy(READ_ALERTS).methods.singleOrNull { it.name == "chat" && it.parameterTypes.size == 2 }
            ?: throw PatchException("$READ_ALERTS_PATCH: the extension has no chat to fill in.")
        chat.addInstructions(0, lookup.bridge())
        val body = push.implementation!!.registerCount - 1
        push.addInstruction(0, "invoke-static/range { v$body .. v$body }, $READ_ALERTS->pushed(Ljava/lang/Object;)V")
        SettingsStatusLoadFingerprint.method.addInstruction(0, "invoke-static {}, $STATUS->enableReadAlerts()V")
    }
}
