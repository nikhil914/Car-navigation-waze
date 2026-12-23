/*
 * Rewriting the arguments of the dark palette's constructor, instead of the colour constants both
 * palettes share, comes from Forsigh/waze-patches (GPLv3). See CREDITS.md.
 */
package io.github.nikhil914.waze

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.ResourcePatchContext
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.stringOption
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import org.w3c.dom.Element

private const val STOCK = "Stock"

private class DarkTheme(val background: String, val surface: String, val separator: String)

private val DARK_THEMES = mapOf(
    "Black" to DarkTheme("#000000", "#121212", "#1f1f1f"),
    "Graphite" to DarkTheme("#15171a", "#242830", "#30353d"),
    "Navy" to DarkTheme("#0f1622", "#1d2839", "#2a3850"),
)

private val ACCENTS = mapOf(
    "Green" to "#1ee592",
    "Orange" to "#ff9752",
    "Purple" to "#b388ff",
    "Red" to "#ff6b6b",
)

/** Colours of Waze's night palette by role. The same roles exist as resources and in Compose code. */
private fun nightColours(darkTheme: String?, accent: String?): Map<String, String> = buildMap {
    if (darkTheme != null && darkTheme != STOCK) {
        val theme = DARK_THEMES[darkTheme] ?: throw PatchException("Unknown dark theme: $darkTheme")
        put("background_default", theme.background)
        put("surface_default", theme.surface)
        put("surface_variant", theme.surface)
        put("separator_default", theme.separator)
    }
    if (accent != null && accent != STOCK) {
        val colour = ACCENTS[accent] ?: accent.takeIf { Regex("#[0-9a-fA-F]{6}").matches(it) }
            ?: throw PatchException("The accent colour must look like #1ee592, not $accent")
        put("primary", colour)
        put("primary_variant", colour)
        put("selected_route_label", colour)
    }
}

@Suppress("unused")
val coloursPatch = resourcePatch(
    name = "Night colours",
    description = "Changes the colours of Waze's menus, panels and buttons in night mode.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_WAZE)

    val darkTheme by stringOption(
        key = "darkTheme",
        default = "Black",
        values = (listOf(STOCK) + DARK_THEMES.keys).associateWith { it },
        title = "Background",
        description = "The background of menus and panels.",
    )
    val accent by stringOption(
        key = "accent",
        default = STOCK,
        values = (listOf(STOCK) + ACCENTS.keys).associateWith { it },
        title = "Accent",
        description = "The colour of buttons and links. You can also enter your own, such as #1ee592.",
    )

    dependsOn(
        bytecodePatch(default = false) {
            compatibleWith(COMPATIBILITY_WAZE)
            execute { nightColours(darkTheme, accent).takeIf { it.isNotEmpty() }?.let { recolourCompose(it) } }
        },
    )

    execute {
        val colours = nightColours(darkTheme, accent)
        document("res/values-night/colors.xml").use { document ->
            val nodes = document.getElementsByTagName("color")
            val elements = (0 until nodes.length).map { nodes.item(it) as Element }.associateBy { it.getAttribute("name") }
            colours.forEach { (role, colour) ->
                val element = elements[role] ?: throw PatchException("Night colour $role not found")
                element.textContent = colour
            }
        }
    }
}

/**
 * Replaces [colours] in the dark `WazeColors`.
 *
 * Its `toString` still names every constructor parameter in order, which gives the position of a role.
 */
private fun BytecodePatchContext.recolourCompose(colours: Map<String, String>) {
    val roles = mutableClassDefBy("LKa/a;").methods.single { it.name == "toString" }.implementation!!.instructions
        .mapNotNull { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string }
        .filter { it.endsWith("=") }
        .map { it.removePrefix(", ").removeSuffix("=") }
    if (roles.firstOrNull() != "WazeColors(isDarkMode") throw PatchException("WazeColors not found")

    val initializer = mutableClassDefBy("LKa/b;").methods.single { it.name == "<clinit>" }
    val constructorCalls = initializer.implementation!!.instructions.withIndex().filter { (_, instruction) ->
        instruction.opcode == Opcode.INVOKE_DIRECT_RANGE &&
            ((instruction as ReferenceInstruction).reference as MethodReference).definingClass == "LKa/a;"
    }
    if (constructorCalls.size != 2) throw PatchException("Expected a light and a dark palette, found ${constructorCalls.size}")

    val (index, call) = constructorCalls.last()
    val firstRegister = (call as RegisterRangeInstruction).startRegister
    val replacements = colours.map { (role, colour) ->
        val position = roles.indexOf(role.split('_').joinToString("") { it.replaceFirstChar(Char::uppercase) }.replaceFirstChar(Char::lowercase))
        if (position < 1) throw PatchException("$role not found in WazeColors")

        // The object and isDarkMode take one register each, every colour takes two.
        val register = firstRegister + 2 + (position - 1) * 2
        // Compose keeps an sRGB colour as ARGB in the upper half of a long.
        val packed = (0xFF000000L or colour.removePrefix("#").toLong(16)) shl 32
        "const-wide v$register, ${packed}L"
    }
    initializer.addInstructions(index, replacements.joinToString("\n"))
}

private val MAP_THEMES = mapOf(
    "Black" to mapOf(
        "map_background" to "000000",
        "map_missing" to "1a1a1a",
        "cities" to "0a0a0a",
        "stations" to "141414",
        "parking_lots" to "101010",
        "parks" to "0c2418",
        "sea" to "0a1a30",
        "lakes" to "0a1a30",
        "rivers" to "0a1a30",
    ),
    "Black with bright roads" to mapOf(
        "map_background" to "000000",
        "map_missing" to "1a1a1a",
        "cities" to "0a0a0a",
        "stations" to "141414",
        "parking_lots" to "101010",
        "parks" to "0c2418",
        "sea" to "0a1a30",
        "lakes" to "0a1a30",
        "rivers" to "0a1a30",
        "freeways" to "9fc3e6",
        "primary" to "7d9fbe",
        "secondary" to "5f7f9e",
        "highways" to "5f7f9e",
        "street" to "566f87",
        "ramps" to "7d9fbe",
        "labels" to "ffffff",
        "labels_strong" to "ffffff",
    ),
)

@Suppress("unused")
val mapColoursPatch = resourcePatch(
    name = "Night map colours",
    description = "Changes the colours of the map in night mode.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(refreshAssetsPatch)

    val theme by stringOption(
        key = "theme",
        default = "Black",
        values = MAP_THEMES.keys.associateWith { it },
        title = "Map",
        description = "Black suits a dark cabin. Bright roads stand out more on a dim screen.",
    )

    execute {
        val colours = MAP_THEMES[theme] ?: throw PatchException("Unknown map theme: $theme")
        recolourMap("assets/res/skins/default/skin_values.night.lua", colours)
    }
}

private fun ResourcePatchContext.recolourMap(path: String, colours: Map<String, String>) {
    val file = get(path)
    var skin = file.readText()
    colours.forEach { (name, colour) ->
        val entry = Regex("""(?m)^(\s*$name\s*=\s*rgb\(0x)[0-9a-fA-F]{6}\)""")
        if (entry.findAll(skin).count() != 1) throw PatchException("$name is not a single colour in $path")
        skin = entry.replace(skin) { "${it.groupValues[1]}${colour.uppercase()})" }
    }
    file.writeText(skin)
}
