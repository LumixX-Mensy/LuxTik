/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under GPL v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.patches.tiktok.misc.setup

import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceFile
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.patches.tiktok.misc.diagnostics.BUILD_DETAILS_ASSET
import app.morphe.patches.tiktok.misc.diagnostics.BuildDetails
import app.morphe.patches.tiktok.misc.diagnostics.buildDetailsPatch
import app.morphe.patches.tiktok.misc.settings.DEFAULT_SETTINGS_ASSET
import app.morphe.patches.tiktok.misc.settings.mergeDefaultSettings
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import java.io.File

/**
 * What LuxTik starts with, so nobody has to go through several hundred rows first: posts go up in
 * the best quality TikTok takes, saving is a tap away in the best quality, and nothing is saved
 * from chats. Downloads without the watermark and the "follows you" mark on a profile are on in
 * every build already. Each is an ordinary switch, and a value somebody saved stays theirs.
 */
internal val READY_SETUP: Map<String, JsonPrimitive> = mapOf(
    // Posting.
    "always_upload_hd" to JsonPrimitive(true),
    "preserve_upload_fps" to JsonPrimitive(true),
    "upload_full_quality" to JsonPrimitive(true),
    // Filming.
    "camera_quality" to JsonPrimitive("1080"),
    "camera_more_detail" to JsonPrimitive(true),
    "camera_steady" to JsonPrimitive(true),
    "camera_button" to JsonPrimitive(true),
    "front_camera_zoom" to JsonPrimitive(true),
    // Saving.
    "download_video_quality" to JsonPrimitive("highest"),
    "download_original_photos" to JsonPrimitive(true),
    "download_progress" to JsonPrimitive(true),
    "save_story_from_share" to JsonPrimitive(true),
    "save_profile_picture" to JsonPrimitive(true),
    "skip_post_download_share_sheet" to JsonPrimitive(true),
    // A short first page. Every other switch is behind one row.
    "settings_simple" to JsonPrimitive(true),
    // Chats are full of stickers nobody wants to keep.
    "dm_sticker_save_box" to JsonPrimitive(false),
)

/** Adds [READY_SETUP] to the starting values, below any the person building the app chose. */
internal fun startReady(asset: File) {
    val chosen = if (asset.isFile) JsonParser.parseString(asset.readText()).asJsonObject else JsonObject()
    val added = JsonObject()
    READY_SETUP.filterKeys { !chosen.has(it) }.forEach { (key, value) -> added.add(key, value) }
    mergeDefaultSettings(asset, added, "Ready-made setup")
}

@Suppress("unused")
val readySetupPatch = patch(
    name = "Ready-made setup",
    description = "Starts LuxTik with the switches most people want already on: the camera records in Full HD, posts go up in the best quality, " +
        "downloads are saved in the best quality with a progress bar, stories and profile pictures can be saved, and " +
        "nothing is saved from chats. Every one of them is still in LuxTik settings.",
    default = true,
) {
    category("Interface")
    compatibleWith(*AppCompatibilities.tiktok())
    dependsOn(buildDetailsPatch)

    finalize {
        startReady(resourceFile(DEFAULT_SETTINGS_ASSET))
        BuildDetails.applied(resourceFile(BUILD_DETAILS_ASSET), "readySetup")
    }
}
