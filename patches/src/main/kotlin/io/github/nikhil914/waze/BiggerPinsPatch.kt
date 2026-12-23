package io.github.nikhil914.waze

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.stringOption
import kotlin.math.roundToInt

private const val SKIN = "assets/res/skins/default"
private val PIN_SIZES = listOf("1.25", "1.5", "2.0")

/** Reports, cameras and road features on the map, with the bubbles they sit in. */
private val PIN = Regex("""((?:bigpin|smallpin|tinypin|AlertPinTop|permanent_hazard|rm_)[^@]*)\.png""")

@Suppress("unused")
val biggerPinsPatch = resourcePatch(
    name = "Bigger alert pins",
    description = "Makes the police, camera and hazard pins on the map bigger.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_WAZE)

    val size by stringOption(
        key = "size",
        default = "1.5",
        values = PIN_SIZES.associateWith { it },
        title = "Size",
        description = "How many times bigger than Waze's own size.",
    )

    // The pictures below only appear on Waze's normal map.
    dependsOn(
        bytecodePatch(default = false) {
            compatibleWith(COMPATIBILITY_WAZE)
            dependsOn(configPatch)
            execute { SECOND_MAP_ENGINE.forEach { force(it, false) } }
        },
    )

    execute {
        val scale = size.takeIf { it in PIN_SIZES }?.toDouble() ?: throw PatchException("Unknown size: $size")
        val names = listDecodableFiles("$SKIN/**").map { it.substringAfterLast('/') }
        val pins = names.mapNotNull { PIN.matchEntire(it)?.groupValues?.get(1) }
        if (pins.isEmpty()) throw PatchException("No alert pins found")

        pins.forEach { pin ->
            // Every density starts from the sharpest picture.
            val sharpest = Png.decode(get("$SKIN/$pin@3x.png").readBytes())
            listOf("", "@1.5x", "@2x", "@3x").filter { "$pin$it.png" in names }.forEach { density ->
                val file = get("$SKIN/$pin$density.png")
                val stock = Png.decode(file.readBytes())
                val bigger = sharpest.resize((stock.width * scale).roundToInt(), (stock.height * scale).roundToInt())
                file.writeBytes(bigger.encode())
            }
        }
    }
}
