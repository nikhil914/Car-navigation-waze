/*
 * The usage statistics hook and most setting names for it come from Forsigh/waze-patches (GPLv3).
 * See CREDITS.md.
 */
package io.github.nikhil914.waze

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.ResourcePatchContext
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.stringOption
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import org.w3c.dom.Element

private const val STOCK_RATE = "Stock"

/** Milliseconds per frame, normally and in the seconds after a touch. */
private val FRAME_RATES = mapOf(
    STOCK_RATE to null,
    "20" to (50 to 33),
    "15" to (66 to 40),
)

private val ASSISTANT = listOf(
    "GOOGLE_ASSISTANT_WAZE_FEATURE_ENABLED",
    "GOOGLE_ASSISTANT_ANDROID_AUTO_FEATURE_ENABLED",
    "GOOGLE_ASSISTANT_SDK_AVAILABLE_TO_USER",
    "GOOGLE_ASSISTANT_OPT_IN_FLOW_ENABLED",
    "GOOGLE_ASSISTANT_SETTINGS_ENABLED",
    "GOOGLE_ASSISTANT_MIC_ON_MAP",
    "REPORTING_CONVERSATIONAL_REPORTING_ENABLED",
    "REPORTING_CONVERSATIONAL_REPORTING_IN_CAR_ENABLED",
    "REPORTING_CONVERSATIONAL_REPORTING_AAOS_ENABLED",
    "REPORTING_CONVERSATIONAL_IN_CAR_V2_ENABLED",
    "REPORTING_CONVERSATIONAL_REPORTING_ACTIVATION_DIALOG_ENABLED",
    "REPORTING_CONVERSATIONAL_REPORTING_BUTTON_EDUCATION_ENABLED",
    "REPORTING_CONVERSATIONAL_REPORTING_FTE_TOOLTIP_ENABLED",
    "REPORTING_CONVERSATIONAL_REPORTING_NON_FTE_HINT_ENABLED",
    "REPORTING_CONVERSATIONAL_REPORTING_REPORT_BUTTON_FTE_HINT_ENABLED",
    "REPORTING_CONVERSATIONAL_REPORTING_REPORT_MENU_FTE_HINT_ENABLED",
    "START_STATE_PREDICTIONS_ENABLED",
)

private val STATISTICS = listOf(
    "STATS_MODULE_IS_ON",
    "STATS_MOBILE_METRICS_ENABLED",
    "SIGNUP_STATS_UNAUTHENTICATED_MODULE_ON",
    "ANALYTICS_FIREBASE_PERFORMANCE_ENABLED",
    "ANALYTICS_ANDROID_CPP_THREAD_RESPONSIVENESS_MONITORING",
    "RENDERING_ANDROID_RENDER_THREAD_RESPONSIVENESS_MONITORING",
    "MAP_PERFORMANCE_FRAME_RATE_MEASURE_ENABLED",
    "MAP_PERFORMANCE_OBJECT_DENSITY_SAMPLER_ENABLED",
    "ANDROID_AUTO_LOG_ON_GET_TEMPLATE_DELAY_TO_FIREBASE",
    "NETWORK_FIREBASE_REPORTING_ENABLED",
    "GENERAL_ANDROID_CRASHLYTICS_ENABLED",
    "GENERAL_CRASHLYTICS_LOG_ENABLED",
    "GPS_ISSUE_DETECTOR_ENABLED",
)

/** A second map engine that Waze can switch on from its server. The normal map does not need it. */
internal val SECOND_MAP_ENGINE = listOf(
    "WAZE_MAP_ENABLED",
    "WAZE_MAP_AS_PRIMARY_MAP_ENABLED",
    "WAZE_MAP_ENABLED_IN_TRIP_OVERVIEW",
    "WAZE_MAP_ANDROID_ENGINE_INIT_IN_APP_INIT",
)

/** Components that start Waze while it is closed. */
private val WAKE_UPS = listOf(
    "com.waze.push.WazeFirebaseMessagingService",
    "com.google.firebase.messaging.FirebaseMessagingService",
    "com.google.firebase.iid.FirebaseInstanceIdReceiver",
    "com.waze.CalendarChangeReceiver",
    "com.waze.tide.BluetoothConnectionReceiver",
)

@Suppress("unused")
val lighterWazePatch = bytecodePatch(
    name = "Lighter Waze",
    description = "Turns off AI features, statistics and background work, for devices with little memory.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_WAZE)

    val assistant by booleanOption(
        "assistant", true,
        title = "Turn off AI features",
        description = "Google Assistant, reporting by talking to Waze, and predicted destinations.",
    )
    val statistics by booleanOption(
        "statistics", true,
        title = "Turn off statistics",
        description = "Usage statistics, crash reports and performance measurements.",
    )
    val wakeUps by booleanOption(
        "wakeUps", true,
        title = "Stay closed",
        description = "Stops messages from Waze, calendar changes and Bluetooth from starting Waze in the background.",
    )
    val otherDrivers by booleanOption(
        "otherDrivers", true,
        title = "Hide other drivers",
        description = "Removes the icons of other Waze users from the map. Reports stay.",
    )
    val frameRate by stringOption(
        key = "frameRate",
        default = "20",
        values = FRAME_RATES.keys.associateWith { it },
        title = "Map frames per second",
        description = "Stock is 30. Fewer frames leave more of the processor to other apps.",
    )

    dependsOn(
        configPatch,
        resourcePatch(default = false) {
            compatibleWith(COMPATIBILITY_WAZE)
            execute { editManifest(statistics == true, wakeUps == true) }
        },
    )

    execute {
        SECOND_MAP_ENGINE.forEach { force(it, false) }
        if (assistant == true) ASSISTANT.forEach { force(it, false) }
        if (otherDrivers == true) force("MAP_SHOW_OTHER_WAZERS", false)
        if (statistics == true) {
            STATISTICS.forEach { force(it, false) }
            dropStatistics()
        }

        if (frameRate !in FRAME_RATES) throw PatchException("Unknown frame rate: $frameRate")
        FRAME_RATES[frameRate]?.let { (normal, touched) -> limitFrameRate(normal, touched) }
    }
}

private fun BytecodePatchContext.dropStatistics() {
    val reporter = mutableClassDefBy("Lcom/waze/stats/N;")
    val report = reporter.methods.singleOrNull {
        it.name == "a" && it.parameterTypes.map(CharSequence::toString) == listOf("Lcom/waze/stats/A;")
    }
    val reportEngine = reporter.methods.singleOrNull {
        it.name == "c" && it.parameterTypes.firstOrNull()?.toString() == "Lcom/waze/stats/ClientEngStatsEventName;"
    }
    val startCrashReports = mutableClassDefBy("Lcom/waze/crash/g;").methods.singleOrNull {
        it.name == "s" && it.parameterTypes.isEmpty() && it.returnType == "V"
    }
    listOf(report, reportEngine, startCrashReports).forEach {
        (it ?: throw PatchException("Statistics not found")).addInstructions(0, "return-void")
    }
}

/** Changes the delay between frames in the draw loop of the map. */
private fun BytecodePatchContext.limitFrameRate(normal: Int, touched: Int) {
    val draw = mutableClassDefBy("Lcom/waze/map/NativeCanvasRenderer\$c;").methods.single { it.name == "run" }
    // In this order, because the new delay after a touch can equal the stock normal one.
    listOf(33L to normal, 17L to touched).forEach { (stock, delay) ->
        val (index, instruction) = draw.implementation!!.instructions.withIndex().singleOrNull { (_, it) ->
            it.opcode == Opcode.CONST_WIDE_16 && (it as WideLiteralInstruction).wideLiteral == stock
        } ?: throw PatchException("Map draw loop not found")
        val register = (instruction as OneRegisterInstruction).registerA
        draw.replaceInstruction(index, "const-wide/16 v$register, $delay")
    }
}

private fun ResourcePatchContext.editManifest(statistics: Boolean, wakeUps: Boolean) {
    document("AndroidManifest.xml").use { document ->
        fun elements(tag: String) = document.getElementsByTagName(tag).let { nodes ->
            (0 until nodes.length).map { nodes.item(it) as Element }
        }

        if (statistics) {
            val application = elements("application").single()
            mapOf(
                "firebase_performance_collection_deactivated" to "true",
                "firebase_analytics_collection_deactivated" to "true",
                "google_analytics_adid_collection_enabled" to "false",
            ).forEach { (name, value) ->
                val flag = elements("meta-data").firstOrNull { it.getAttribute("android:name") == name }
                    ?: document.createElement("meta-data").also {
                        it.setAttribute("android:name", name)
                        application.appendChild(it)
                    }
                flag.setAttribute("android:value", value)
            }
        }

        if (wakeUps) {
            val components = (elements("service") + elements("receiver")).associateBy { it.getAttribute("android:name") }
            WAKE_UPS.forEach {
                val component = components[it] ?: throw PatchException("$it not found")
                component.setAttribute("android:enabled", "false")
            }
        }
    }
}
