/*
 * The levels and the note on the trigger time window come from Forsigh/waze-patches and
 * bearinmindcat/morphe-patches (both GPLv3). See CREDITS.md.
 */
package io.github.nikhil914.waze

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.intOption
import app.morphe.patcher.patch.stringOption

/** @property distances Metres for the levels Standard (Waze's own value), Earlier and Much earlier. */
private class Alert(val config: String, vararg val distances: Long)

private val LEVELS = listOf("Standard", "Earlier", "Much earlier")

private val POLICE = Alert("ALERTS_POLICE_ALERT_DISTANCE_METERS", 600, 900, 1200)
private val HAZARDS = Alert("ALERTS_HAZARD_ALERT_DISTANCE_METERS", 600, 900, 1200)
private val CRASHES = Alert("ALERTS_ACCIDENT_ALERT_DISTANCE_METERS", 600, 1200, 2000)
private val TRAFFIC = Alert("ALERTS_HEAVY_TRAFFIC_ALERT_DISTANCE_METERS", 600, 1200, 3000)
private val CAMERAS_STREET = Alert("ALERTS_ENFORCEMENT_ALERTS_DISTANCE_STREETS", 500, 750, 1000)
private val CAMERAS_HIGHWAY = Alert("ALERTS_ENFORCEMENT_ALERTS_DISTANCE_HIGHWAY", 1000, 1500, 2000)
private val CAMERAS_FREEWAY = Alert("ALERTS_ENFORCEMENT_ALERTS_DISTANCE_FREEWAY", 2000, 3000, 4000)
private val CAMERAS_OTHER = Alert("ALERTS_ALERTER_ALERT_DISTANCE", 400, 600, 1000)
private val ROAD_FEATURES = Alert("ALERTS_PERMANENT_HAZARD_ALERT_DISTANCE", 400, 600, 800)
private val BLOCKED_LANES = Alert("ALERTS_BLOCKED_LANE_ALERT_DISTANCE", 400, 700, 1000)
private val LIMIT_DROPS = Alert("ALERTS_SPEED_LIMIT_DECREASE_ALERT_DISTANCE_METERS", 600, 600, 600)

@Suppress("unused")
val alertDistancesPatch = bytecodePatch(
    name = "Alert distances",
    description = "Changes how far ahead Waze warns about police, cameras, hazards, crashes and traffic.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(configPatch)

    val level by stringOption(
        key = "level",
        default = "Earlier",
        values = LEVELS.associateWith { it },
        title = "How early",
        description = "Earlier is about 1.5 times Waze's distance, Much earlier about 2 times or more. " +
            "A distance set below replaces the level for that alert.",
    )

    fun distance(key: String, title: String, alert: Alert) = intOption(
        key = key,
        default = 0,
        title = "$title (metres)",
        description = "0 follows the level. Waze's own distance is ${alert.distances[0]} m.",
    )

    val police by distance("police", "Police", POLICE)
    val hazards by distance("hazards", "Hazards", HAZARDS)
    val crashes by distance("crashes", "Crashes", CRASHES)
    val traffic by distance("traffic", "Traffic jams", TRAFFIC)
    val camerasStreet by distance("camerasStreet", "Speed cameras on streets", CAMERAS_STREET)
    val camerasHighway by distance("camerasHighway", "Speed cameras on highways", CAMERAS_HIGHWAY)
    val camerasFreeway by distance("camerasFreeway", "Speed cameras on freeways", CAMERAS_FREEWAY)
    val camerasOther by distance("camerasOther", "Other camera alerts", CAMERAS_OTHER)
    val roadFeatures by distance("roadFeatures", "Speed bumps, curves and other road features", ROAD_FEATURES)
    val blockedLanes by distance("blockedLanes", "Blocked lanes", BLOCKED_LANES)
    val limitDrops by distance("limitDrops", "Speed limit drops", LIMIT_DROPS)

    val cameraSoundBelowLimit by booleanOption(
        key = "cameraSoundBelowLimit",
        default = false,
        title = "Camera sound below the limit",
        description = "Plays the speed camera sound even when you are under the limit.",
    )

    execute {
        val levelIndex = LEVELS.indexOf(level)
        if (levelIndex < 0) throw PatchException("Unknown level: $level")

        var changed = false
        listOf(
            POLICE to police,
            HAZARDS to hazards,
            CRASHES to crashes,
            TRAFFIC to traffic,
            CAMERAS_STREET to camerasStreet,
            CAMERAS_HIGHWAY to camerasHighway,
            CAMERAS_FREEWAY to camerasFreeway,
            CAMERAS_OTHER to camerasOther,
            ROAD_FEATURES to roadFeatures,
            BLOCKED_LANES to blockedLanes,
            LIMIT_DROPS to limitDrops,
        ).forEach { (alert, metres) ->
            val custom = metres ?: 0
            if (custom < 0) throw PatchException("A distance cannot be negative: $custom")

            val distance = if (custom > 0) custom.toLong() else alert.distances[levelIndex]
            // Standard distances are left to Waze, whose server can change them.
            if (distance == alert.distances[0] && custom == 0) return@forEach

            force(alert.config, distance)
            changed = true
        }

        // While on, an alert only shows once it is a set number of seconds away, whatever its distance.
        if (changed) force("ALERTS_MAX_TRIGGER_TIME_ENABLED", false)
        if (cameraSoundBelowLimit == true) force("ALERTS_PLAY_SPEED_CAMERA_SOUND_BELOW_SPEED_LIMIT", true)
    }
}
