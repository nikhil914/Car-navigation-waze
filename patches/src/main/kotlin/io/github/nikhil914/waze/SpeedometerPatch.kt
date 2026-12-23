package io.github.nikhil914.waze

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.stringOption
import com.android.tools.smali.dexlib2.Opcode

private const val SPEEDOMETER = "Lcom/waze/main_screen/floating_buttons/speedometer/SpeedometerView;"

/** Height of `layout/speedometer` in dp. */
private const val HEIGHT = 110f

private val SIZES = listOf("1.0", "1.15", "1.3", "1.5", "2.0")
private val SIGNS = mapOf("Stock" to null, "Round" to "world", "Rectangular" to "us")

@Suppress("unused")
val speedometerPatch = bytecodePatch(
    name = "Speedometer and speed limit",
    description = "Keeps the speedometer and the speed limit sign on the map, and makes them bigger.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(configPatch)

    val limitAlways by booleanOption(
        "limitAlways", true,
        title = "Speed limit always shown",
        description = "Waze normally shows the limit only when you drive too fast.",
    )
    val limitDrops by booleanOption(
        "limitDrops", true,
        title = "Speed limit drops",
        description = "Warns before a road with a lower limit.",
    )
    val size by stringOption(
        key = "size",
        default = "1.3",
        values = SIZES.associateWith { it },
        title = "Size",
        description = "How many times bigger than Waze's own size.",
    )
    val sign by stringOption(
        key = "sign",
        default = "Stock",
        values = SIGNS.keys.associateWith { it },
        title = "Sign",
        description = "Stock follows the country.",
    )

    execute {
        force("MAP_SHOW_SPEEDOMETER", true)
        if (limitAlways == true) {
            force("MAP_SPEEDOMETER_SPEED_LIMIT_ENABLED", true)
            force("MAP_SPEEDOMETER_SPEED_LIMIT_USER_ENABLED", "always")
        }
        if (limitDrops == true) force("NOTIFICATIONS_ON_ROUTE_SPEED_LIMIT_DECREASE", true)

        if (sign !in SIGNS) throw PatchException("Unknown sign: $sign")
        SIGNS[sign]?.let { force("MAP_SPEEDOMETER_STYLE", it) }

        val scale = size.takeIf { it in SIZES }?.toFloat() ?: throw PatchException("Unknown size: $size")
        if (scale != 1f) {
            // The newer layout draws its own speedometer.
            force("BUTTON_PACK_FEATURE_ENABLED", false)
            enlarge(scale)
        }
    }
}

/** Scales the view from its bottom left corner, which sits in the corner of the map. */
private fun BytecodePatchContext.enlarge(scale: Float) {
    val inflate = mutableClassDefBy(SPEEDOMETER).methods.singleOrNull {
        it.name == "i" && it.parameterTypes.map(CharSequence::toString) == listOf("Landroid/content/Context;")
    } ?: throw PatchException("Speedometer view not found")
    val instructions = inflate.implementation!!.instructions.toList()
    if (instructions.last().opcode != Opcode.RETURN_VOID || instructions.count { it.opcode == Opcode.RETURN_VOID } != 1) {
        throw PatchException("Unexpected speedometer view")
    }

    inflate.addInstructions(
        instructions.lastIndex,
        """
            invoke-virtual {p0}, Landroid/view/View;->getResources()Landroid/content/res/Resources;
            move-result-object v0
            invoke-virtual {v0}, Landroid/content/res/Resources;->getDisplayMetrics()Landroid/util/DisplayMetrics;
            move-result-object v0
            iget v0, v0, Landroid/util/DisplayMetrics;->density:F
            const v1, ${HEIGHT.toRawBits()}
            mul-float/2addr v0, v1
            invoke-virtual {p0, v0}, Landroid/view/View;->setPivotY(F)V
            const/4 v0, 0x0
            invoke-virtual {p0, v0}, Landroid/view/View;->setPivotX(F)V
            const v0, ${scale.toRawBits()}
            invoke-virtual {p0, v0}, Landroid/view/View;->setScaleX(F)V
            invoke-virtual {p0, v0}, Landroid/view/View;->setScaleY(F)V
        """,
    )
}
