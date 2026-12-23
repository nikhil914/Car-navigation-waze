/*
 * Forcing Waze config values follows the approach of Forsigh/waze-patches (GPLv3), rewritten for the
 * class layout of 5.9.5.3. See CREDITS.md.
 */
package io.github.nikhil914.waze

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter

private const val VALUES = "Lcom/waze/config/ConfigValues;"
private const val MANAGER = "Lcom/waze/ConfigManager;"

/** Holds the values in shared preferences, which Waze reads until its native layer has started. */
private const val STORED_CONFIG = "Lcom/waze/config/ds;"

private const val BOOL_KEY = "Lcom/waze/config/b\$a;"
private const val LONG_KEY = "Lcom/waze/config/b\$b;"
private const val STRING_KEY = "Lcom/waze/config/b\$c;"

private val forced = LinkedHashMap<String, Any>()

/** Makes Waze read [key], a `CONFIG_VALUE_*` name without the prefix, as [value]. */
internal fun force(key: String, value: Any) {
    require(value is Boolean || value is Long || value is String)
    forced["CONFIG_VALUE_$key"] = value
}

private fun keyType(value: Any) = when (value) {
    is Boolean -> BOOL_KEY
    is Long -> LONG_KEY
    else -> STRING_KEY
}

/**
 * Applies everything passed to [force], after all patches have run.
 *
 * The Java getters return the forced value. It is also written to the native config on every config
 * sync, because the alert engine and the ad requests only read that one.
 */
internal val configPatch = bytecodePatch(default = false) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(refreshAssetsPatch)

    execute { forced.clear() }

    finalize {
        if (forced.isEmpty()) return@finalize

        val declared = mutableClassDefBy(VALUES).staticFields.associate { it.name to it.type }
        forced.forEach { (key, value) ->
            if (declared[key] != keyType(value)) throw PatchException("$key is not a ${keyType(value)} in this version")
        }

        addLookup("forcedBool", BOOL_KEY, "Ljava/lang/Boolean;", forced.filterValues { it is Boolean })
        addLookup("forcedLong", LONG_KEY, "Ljava/lang/Long;", forced.filterValues { it is Long })
        addLookup("forcedString", STRING_KEY, "Ljava/lang/String;", forced.filterValues { it is String })

        hookGetter(MANAGER, "getConfigValueBool", BOOL_KEY, "Z")
        hookGetter(MANAGER, "getConfigValueInt", LONG_KEY, "I")
        hookGetter(MANAGER, "getConfigValueLong", LONG_KEY, "J")
        hookGetter(MANAGER, "getConfigValueString", STRING_KEY, "Ljava/lang/String;")
        hookGetter(STORED_CONFIG, "b", BOOL_KEY, "Z")
        hookGetter(STORED_CONFIG, "a", LONG_KEY, "J")
        hookGetter(STORED_CONFIG, "c", STRING_KEY, "Ljava/lang/String;")

        addNativeSync()
    }
}

private fun load(register: String, value: Any) = when (value) {
    is Boolean -> "const/4 $register, ${if (value) "0x1" else "0x0"}"
    is Long -> "const-wide $register, ${value}L"
    else -> "const-string $register, \"$value\""
}

private fun BytecodePatchContext.addStaticMethod(
    name: String,
    parameter: String?,
    returnType: String,
    registers: Int,
    body: String,
) {
    val method = MutableMethod(
        ImmutableMethod(
            MANAGER,
            name,
            listOfNotNull(parameter?.let { ImmutableMethodParameter(it, null, null) }),
            returnType,
            AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
            null,
            null,
            ImmutableMethodImplementation(registers, emptyList(), null, null),
        ),
    )
    method.addInstructions(0, body)
    mutableClassDefBy(MANAGER).methods.add(method)
}

/** Adds a method that returns the forced value of a key, or null to keep Waze's own value. */
private fun BytecodePatchContext.addLookup(name: String, keyType: String, boxed: String, entries: Map<String, Any>) {
    val body = buildString {
        entries.entries.forEachIndexed { i, (key, value) ->
            appendLine("sget-object v0, $VALUES->$key:$keyType")
            appendLine("if-ne p0, v0, :next_$i")
            appendLine(load("v0", value))
            when (value) {
                is Boolean -> appendLine("invoke-static {v0}, $boxed->valueOf(Z)$boxed\nmove-result-object v0")
                is Long -> appendLine("invoke-static {v0, v1}, $boxed->valueOf(J)$boxed\nmove-result-object v0")
            }
            appendLine("return-object v0")
            appendLine(":next_$i")
            appendLine("nop")
        }
        appendLine("const/4 v0, 0x0")
        appendLine("return-object v0")
    }
    addStaticMethod(name, keyType, boxed, 3, body)
}

private fun BytecodePatchContext.hookGetter(owner: String, name: String, keyType: String, returnType: String) {
    val getter = mutableClassDefBy(owner).methods.singleOrNull {
        it.name == name && it.returnType == returnType && it.parameterTypes.map(CharSequence::toString) == listOf(keyType)
    } ?: throw PatchException("$owner->$name($keyType)$returnType not found")

    val (lookup, unbox) = when (returnType) {
        "Z" -> "forcedBool($keyType)Ljava/lang/Boolean;" to
            "invoke-virtual {v0}, Ljava/lang/Boolean;->booleanValue()Z\nmove-result v0\nreturn v0"
        "I" -> "forcedLong($keyType)Ljava/lang/Long;" to
            "invoke-virtual {v0}, Ljava/lang/Long;->intValue()I\nmove-result v0\nreturn v0"
        "J" -> "forcedLong($keyType)Ljava/lang/Long;" to
            "invoke-virtual {v0}, Ljava/lang/Long;->longValue()J\nmove-result-wide v0\nreturn-wide v0"
        else -> "forcedString($keyType)Ljava/lang/String;" to "return-object v0"
    }
    getter.addInstructions(
        0,
        """
            invoke-static {p1}, $MANAGER->$lookup
            move-result-object v0
            if-eqz v0, :stock
            $unbox
        """,
        ExternalLabel("stock", getter.getInstruction(0)),
    )
}

private fun BytecodePatchContext.addNativeSync() {
    val body = buildString {
        appendLine("invoke-static {}, $MANAGER->getInstance()$MANAGER")
        appendLine("move-result-object v0")
        forced.forEach { (key, value) ->
            appendLine("sget-object v1, $VALUES->$key:${keyType(value)}")
            appendLine(load("v2", value))
            when (value) {
                is Boolean -> appendLine("invoke-virtual {v0, v1, v2}, $MANAGER->setConfigValueBool(${BOOL_KEY}Z)V")
                is Long -> appendLine("invoke-virtual {v0, v1, v2, v3}, $MANAGER->setConfigValueLong(${LONG_KEY}J)V")
                else -> appendLine("invoke-virtual {v0, v1, v2}, $MANAGER->setConfigValueString(${STRING_KEY}Ljava/lang/String;)V")
            }
        }
        appendLine("return-void")
    }
    addStaticMethod("writeForcedConfig", null, "V", 4, body)

    val synced = mutableClassDefBy(MANAGER).methods.singleOrNull { it.name == "onConfigSynced" }
        ?: throw PatchException("ConfigManager.onConfigSynced not found")
    synced.addInstructions(0, "invoke-static {}, $MANAGER->writeForcedConfig()V")
}
