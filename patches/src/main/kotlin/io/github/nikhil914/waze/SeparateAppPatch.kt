package io.github.nikhil914.waze

import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.stringOption
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import org.w3c.dom.Element

private const val WAZE = "com.waze"
private const val OFFLINE_LOG = "/data/data/$WAZE/"
private const val STOCK_LABEL = "@string/app_name"

private var newPackage = WAZE

/** Moves the names that Android allows only one app to declare. The patcher renames the resource table. */
private val renamePackagePatch = resourcePatch(default = false) {
    compatibleWith(COMPATIBILITY_WAZE)

    execute {
        document("AndroidManifest.xml").use { document ->
            fun elements(tag: String) = document.getElementsByTagName(tag).let { nodes ->
                (0 until nodes.length).map { nodes.item(it) as Element }
            }
            fun Element.move(attribute: String) {
                val value = getAttribute(attribute)
                if (value.startsWith("$WAZE.")) setAttribute(attribute, newPackage + value.removePrefix(WAZE))
            }

            document.documentElement.setAttribute("package", newPackage)
            elements("permission").forEach { it.move("android:name") }
            elements("uses-permission").forEach { it.move("android:name") }
            elements("provider").forEach { it.move("android:authorities") }
        }
    }
}

@Suppress("unused")
val separateAppPatch = bytecodePatch(
    name = "Separate app",
    description = "Installs the patched Waze next to the original one, with its own data and sign-in.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_WAZE)

    val packageName by stringOption(
        key = "packageName",
        default = "io.github.nikhil914.waze",
        title = "Package name",
        description = "Updates only install over an app with the same package name.",
    )
    val label by stringOption(
        key = "label",
        default = "Waze Patched",
        title = "Name",
        description = "The name in the launcher. \"Name and icon\" overrides it.",
    )

    dependsOn(
        resourcePatch(default = false) {
            compatibleWith(COMPATIBILITY_WAZE)
            execute {
                val name = packageName?.trim().orEmpty()
                if (!Regex("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+").matches(name) || name == WAZE) {
                    throw PatchException("Not a usable package name: $name")
                }
                newPackage = name
            }
            finalize {
                document("AndroidManifest.xml").use {
                    val application = it.getElementsByTagName("application").item(0) as Element
                    val name = label?.trim().orEmpty()
                    if (name.isNotEmpty() && application.getAttribute("android:label") == STOCK_LABEL) {
                        application.setAttribute("android:label", name)
                    }
                }
            }
        },
        renamePackagePatch,
    )

    execute {
        var moved = 0
        mutableClassDefBy("Lcom/waze/OfflineNativeManager;").methods.forEach { method ->
            val instructions = method.implementation?.instructions?.toList() ?: return@forEach
            instructions.forEachIndexed { index, instruction ->
                val text = ((instruction as? ReferenceInstruction)?.reference as? StringReference)?.string
                if (text?.startsWith(OFFLINE_LOG) != true) return@forEachIndexed
                val register = method.getInstruction<OneRegisterInstruction>(index).registerA
                val path = "/data/data/$newPackage/" + text.removePrefix(OFFLINE_LOG)
                method.replaceInstruction(index, "const-string v$register, \"$path\"")
                moved++
            }
        }
        if (moved == 0) throw PatchException("Log path not found")
    }
}
