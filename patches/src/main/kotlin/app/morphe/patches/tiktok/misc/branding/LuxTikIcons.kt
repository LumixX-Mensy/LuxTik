/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under GPL v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.patches.tiktok.misc.branding

import app.morphe.patcher.patch.PatchException
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File

/** Where LuxTik's pictures sit in the patches' own resources. */
internal const val LUXTIK_ICON_RESOURCES = "/luxtik-icons"

/** Each layer is a drawable named this, then the icon's id, then the layer. */
internal const val LUXTIK_ICON_PREFIX = "luxtik_icon_"

/**
 * LuxTik's own home screen icons. Each is two 432 pixel WebP pictures, a foreground and a
 * background, already cut to the 108dp layers of an adaptive icon, so a launcher can give it any
 * shape and nothing has to be resized on the phone that patches.
 */
internal enum class LuxTikIcon(val key: String, val label: String) {
    SIGN("fox-sign", "Fox sign"),
    FLAME("flame", "Flame"),
    DJ("fox-dj", "DJ fox"),
    SPY("fox-spy", "Spy fox"),
    BANDIT("fox-bandit", "Bandit fox"),
    NOTE("fox-note", "Fox tail note"),
    PLAY("fox-play", "Play button fox"),
    RAPPER("fox-rapper", "Rapper fox"),
    NEON("fox-neon", "Neon fox"),
    RECORD("fox-record", "Fox on a record"),
    HUG("fox-hug", "Fox around a record"),
    ;

    val foreground get() = "$LUXTIK_ICON_PREFIX${iconId(key)}_foreground"
    val background get() = "$LUXTIK_ICON_PREFIX${iconId(key)}_background"

    /** The one shape Android colors from the wallpaper, for the icons that have one. */
    val themed get() = when (this) {
        SIGN -> LUXTIK_FOX_PATH
        FLAME -> LUXTIK_FLAME_PATH
        else -> null
    }

    /** The two pictures, by the name of the drawable each one becomes. */
    fun pictures(): Map<String, ByteArray> = listOf("foreground" to foreground, "background" to background)
        .associate { (layer, drawable) ->
            val file = "$LUXTIK_ICON_RESOURCES/${iconId(key)}_$layer.webp"
            drawable to (LuxTikIcon::class.java.getResourceAsStream(file)?.use { it.readBytes() }
                ?: throw PatchException("Custom launcher icon: the patches have no $file. Nothing was changed."))
        }

    companion object {
        /** The icon [raw] names by key or label, or null when it names none of LuxTik's. */
        fun of(raw: String?): LuxTikIcon? {
            val key = raw?.trim().orEmpty()
            return entries.firstOrNull { it.key.equals(key, ignoreCase = true) || it.label.equals(key, ignoreCase = true) }
        }
    }
}

/** The file one of LuxTik's pictures goes to. The launcher scales the layer to its own icon size. */
internal fun luxTikPictureFile(res: File, drawable: String): File = res.resolve("drawable-nodpi/$drawable.webp")

/**
 * Draws [icon] into TikTok's adaptive icon in place. Only the fox sign and the flame have a themed
 * layer: the other foxes are pictures with no shape of one color, and leaving it out keeps the fox
 * that was picked.
 */
internal fun drawLuxTikIcon(document: Document, icon: LuxTikIcon) {
    val root = document.documentElement
    if (root?.tagName != "adaptive-icon") throw PatchException("Custom launcher icon: the icon isn't an adaptive icon.")
    while (root.firstChild != null) root.removeChild(root.firstChild)
    fun layer(tag: String): Element = document.createElement(tag).also { root.appendChild(it) }
    layer("background").setAttribute("android:drawable", "@drawable/${icon.background}")
    layer("foreground").setAttribute("android:drawable", "@drawable/${icon.foreground}")
    icon.themed?.let { layer("monochrome").appendChild(themedShape(document, it)) }
}

/** A status bar [shape], in the middle 72dp a themed icon shows. */
private fun themedShape(document: Document, shape: String): Element {
    val vector = document.createElement("vector")
    for ((name, value) in listOf("width" to "108.0dp", "height" to "108.0dp", "viewportWidth" to "44.0", "viewportHeight" to "44.0")) {
        vector.setAttribute("android:$name", value)
    }
    val group = document.createElement("group")
    group.setAttribute("android:translateX", "10.0")
    group.setAttribute("android:translateY", "10.0")
    val path = document.createElement("path")
    path.setAttribute("android:fillColor", GLYPH_FILL)
    path.setAttribute("android:fillType", "evenOdd")
    path.setAttribute("android:pathData", shape)
    vector.appendChild(group).appendChild(path)
    return vector
}

/** Android 7 has no adaptive icons, so there one of LuxTik's is its two pictures on top of each other. */
internal fun legacyLuxTikIcon(icon: LuxTikIcon): String =
    "<layer-list xmlns:android=\"http://schemas.android.com/apk/res/android\">\n" +
        "    <item android:drawable=\"@drawable/${icon.background}\" />\n" +
        "    <item android:drawable=\"@drawable/${icon.foreground}\" />\n" +
        "</layer-list>\n"
