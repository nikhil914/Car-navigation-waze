package io.github.nikhil914.waze

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter

private const val BUTTONS = "Lcom/waze/main_screen/floating_buttons"

@Suppress("unused")
val hideButtonsPatch = bytecodePatch(
    name = "Hide map buttons",
    description = "Hides the buttons you choose from the map screen.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(configPatch)

    val music by booleanOption("music", true, title = "Music button", description = "The music app button at the top right.")
    val assistant by booleanOption("assistant", true, title = "Google Assistant button", description = "The microphone at the top right.")
    val partner by booleanOption("partner", true, title = "Partner app button", description = "The button of a linked transport app.")
    val compass by booleanOption("compass", false, title = "Compass", description = "The compass at the top right.")
    val leftControls by booleanOption(
        "leftControls", false,
        title = "Map display and zoom buttons",
        description = "The buttons on the left that show when you tap the map.",
    )
    val street by booleanOption("street", false, title = "Street name", description = "The current street name at the bottom.")
    val report by booleanOption("report", false, title = "Report button", description = "You cannot report police or hazards without it.")
    val menu by booleanOption(
        "menu", false,
        title = "Menu button",
        description = "The menu at the top left. It opens Waze's settings, so set everything up before you hide it.",
    )

    execute {
        val views = buildList {
            if (music == true) add("$BUTTONS/AudioButton;")
            if (partner == true) add("$BUTTONS/TransportationButtonView;")
            if (compass == true) add("$BUTTONS/CompassButton;")
            if (leftControls == true) add("$BUTTONS/LeftControlsView;")
            if (street == true) add("$BUTTONS/CurrentStreetView;")
            if (report == true) add("Lcom/waze/reports_v2/presentation/MapReportButtonView;")
            if (menu == true) add("Lcom/waze/HamburgerButtonCompat;")
        }
        views.forEach { keepHidden(it) }

        if (assistant == true) force("GOOGLE_ASSISTANT_MIC_ON_MAP", false)
        // The newer layout, which Waze can switch on from its server, draws its own buttons.
        if (views.isNotEmpty() || assistant == true) force("BUTTON_PACK_FEATURE_ENABLED", false)
    }
}

/** Makes the view [type] gone from its constructor on, and ignores attempts to show it. */
private fun BytecodePatchContext.keepHidden(type: String) {
    val view = mutableClassDefBy(type)
    if (view.methods.any { it.name == "setVisibility" }) throw PatchException("$type already overrides setVisibility")

    val constructors = view.methods.filter { it.name == "<init>" }
    view.methods.add(
        MutableMethod(
            ImmutableMethod(
                type,
                "setVisibility",
                listOf(ImmutableMethodParameter("I", null, null)),
                "V",
                AccessFlags.PUBLIC.value,
                null,
                null,
                ImmutableMethodImplementation(2, emptyList(), null, null),
            ),
        ).apply {
            addInstructions(
                0,
                """
                    const/16 p1, 0x8
                    invoke-super {p0, p1}, ${view.superclass}->setVisibility(I)V
                    return-void
                """,
            )
        },
    )
    view.methods.add(
        MutableMethod(
            ImmutableMethod(
                type,
                "hide",
                emptyList(),
                "V",
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
                null,
                null,
                ImmutableMethodImplementation(2, emptyList(), null, null),
            ),
        ).apply {
            addInstructions(
                0,
                """
                    const/16 v0, 0x8
                    invoke-virtual {p0, v0}, $type->setVisibility(I)V
                    return-void
                """,
            )
        },
    )

    constructors.forEach { constructor ->
        constructor.implementation!!.instructions.withIndex()
            .filter { it.value.opcode == Opcode.RETURN_VOID }
            .map { it.index }
            .reversed()
            .forEach { constructor.addInstructions(it, "invoke-virtual/range {p0 .. p0}, $type->hide()V") }
    }
}
