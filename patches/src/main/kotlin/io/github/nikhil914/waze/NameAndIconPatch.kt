package io.github.nikhil914.waze

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.ResourcePatchContext
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.stringOption
import org.w3c.dom.Element
import java.io.File

private const val ICON = "patched_launch_icon"

@Suppress("unused")
val nameAndIconPatch = resourcePatch(
    name = "Name and icon",
    description = "Changes the name and the icon of Waze in the launcher.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(refreshAssetsPatch)

    val appName by stringOption(
        key = "appName",
        default = "Waze",
        title = "Name",
        description = "Up to 40 characters.",
    )
    val iconColour by stringOption(
        key = "iconColour",
        default = "",
        title = "Icon background",
        description = "The colour behind the Waze icon, such as #1ee592. Empty keeps Waze's blue.",
    )
    val iconFile by stringOption(
        key = "iconFile",
        default = "",
        title = "Icon picture",
        description = "Path of a square PNG picture, best at 432 by 432 pixels. It replaces the Waze icon.",
    )

    execute {
        val name = appName?.trim().orEmpty()
        if (name.isEmpty() || name.length > 40 || name.any(Char::isISOControl)) throw PatchException("The name must have 1 to 40 characters")
        if (name != "Waze") {
            document("AndroidManifest.xml").use {
                (it.getElementsByTagName("application").item(0) as Element).setAttribute("android:label", name)
            }
        }

        val picture = iconFile?.trim().orEmpty()
        val colour = iconColour?.trim().orEmpty()
        if (colour.isNotEmpty()) {
            if (!Regex("#[0-9a-fA-F]{6}").matches(colour)) throw PatchException("The icon colour must look like #1ee592, not $colour")
            get("res/drawable/$ICON.xml").writeText(
                """
                    <?xml version="1.0" encoding="utf-8"?>
                    <shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
                        <solid android:color="$colour" />
                    </shape>
                """.trimIndent(),
            )
            setIconLayer("background", "@drawable/$ICON")
        }
        if (picture.isNotEmpty()) {
            val bytes = File(picture).takeIf { it.isFile }?.readBytes() ?: throw PatchException("No file at $picture")
            if (bytes.size < 24 || bytes[0] != 0x89.toByte() || bytes[1] != 'P'.code.toByte()) throw PatchException("The icon must be a PNG picture")
            get("res/mipmap-xxxhdpi/$ICON.png").writeBytes(bytes)
            setIconLayer("foreground", "@mipmap/$ICON")
        }
    }
}

/** Points a layer of the launcher icon, which Android 8 and later draw from these files, at [drawable]. */
private fun ResourcePatchContext.setIconLayer(layer: String, drawable: String) {
    listOf("launch_icon", "launch_icon_round").forEach { icon ->
        document("res/mipmap-anydpi/$icon.xml").use {
            val element = it.getElementsByTagName(layer).item(0) as? Element ?: throw PatchException("$icon has no $layer")
            element.setAttribute("android:drawable", drawable)
        }
    }
}
