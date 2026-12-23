/*
 * The setting names behind these patches come from Forsigh/waze-patches (GPLv3). See CREDITS.md.
 */
package io.github.nikhil914.waze

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.intOption

private val CAMERAS = listOf("SPEED_CAMERAS", "RED_LIGHT_CAMERAS", "SPEED_AND_RED_LIGHT_CAMERAS")

private val OTHER_CAMERAS = listOf(
    "MOBILE_PHONE_CAMERAS",
    "SEATBELT_CAMERAS",
    "SAFE_DISTANCE_CAMERAS",
    "STOP_SIGN_CAMERAS",
    "BUS_LANE_CAMERAS",
    "CARPOOL_LANE_CAMERAS",
    "HOV_LANE_CAMERAS",
    "NOISE_CAMERAS",
)

@Suppress("unused")
val camerasPatch = bytecodePatch(
    name = "Cameras and police",
    description = "Turns on the map pins, warnings and sounds for cameras and police.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(configPatch)

    val police by booleanOption("police", true, title = "Police", description = "Police and mobile camera reports.")
    val otherCameras by booleanOption(
        "otherCameras", true,
        title = "Other cameras",
        description = "Phone, seat belt, safe distance, stop sign, bus lane, carpool lane and noise cameras.",
    )
    val averageSpeed by booleanOption(
        "averageSpeed", true,
        title = "Average speed zones",
        description = "Shows your average speed between two cameras, where Waze knows the zone.",
    )

    execute {
        force("ALERTS_ENABLE_ENFORCEMENT_ALERTS", true)
        (if (otherCameras == true) CAMERAS + OTHER_CAMERAS else CAMERAS).forEach {
            force(if (it == "SPEED_CAMERAS") "MAP_SHOW_SPEED_CAMS" else "MAP_SHOW_$it", true)
            force("NOTIFICATIONS_ON_ROUTE_$it", true)
            force("NOTIFICATIONS_ON_ROUTE_${it}_SOUND_ENABLED", true)
        }
        if (police == true) {
            force("ALERTS_ENABLE_ENFORCEMENT_POLICE", "yes")
            listOf("POLICE", "POLICE_MOBILE_CAMERA").forEach {
                force("MAP_SHOW_$it", true)
                force("NOTIFICATIONS_ON_ROUTE_$it", true)
            }
        }
        if (averageSpeed == true) {
            force("AVERAGE_SPEED_CAMERA_FEATURE_ENABLED", true)
            force("AVERAGE_SPEED_CAMERA_RECOMMENDED_SPEED_ENABLED", true)
        }
    }
}

@Suppress("unused")
val laneGuidancePatch = bytecodePatch(
    name = "Lane guidance",
    description = "Shows which lane to take, also when you go straight on.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(configPatch)

    execute {
        force("LANE_GUIDANCE_ENABLED", true)
        force("LANE_GUIDANCE_USER_ENABLED", true)
        force("LANE_GUIDANCE_CONTINUE_STRAIGHT_ENABLED", true)
    }
}

@Suppress("unused")
val shortDirectionsPatch = bytecodePatch(
    name = "Shorter voice directions",
    description = "Makes the spoken directions shorter.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(configPatch)

    execute {
        force("BRIEF_VOICE_GUIDANCE_MODE_FEATURE_ENABLED", true)
        force("BRIEF_VOICE_GUIDANCE_MODE_ENABLED", true)
    }
}

@Suppress("unused")
val tollPricesPatch = bytecodePatch(
    name = "Toll prices",
    description = "Shows the toll price of a route, where Waze knows it.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(configPatch)

    execute { force("ROUTING_SHOW_TOLL_PRICE", true) }
}

@Suppress("unused")
val backgroundTimePatch = bytecodePatch(
    name = "Background time",
    description = "Changes how long Waze stays open in the background. A longer time keeps more memory in use.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(configPatch)

    val minutes by intOption(
        key = "minutes",
        default = 30,
        title = "Minutes",
        description = "Waze's own time is 10 minutes.",
    )

    execute {
        val time = minutes ?: 30
        if (time !in 1..720) throw PatchException("The time must be 1 to 720 minutes, not $time")
        force("POWER_BACKGROUND_TIMEOUT_MS", time * 60_000L)
    }
}
