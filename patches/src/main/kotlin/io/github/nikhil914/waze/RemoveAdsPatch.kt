package io.github.nikhil914.waze

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch

@Suppress("unused")
val removeAdsPatch = bytecodePatch(
    name = "Remove ads",
    description = "Removes ad pins from the map, the full-screen ads shown when you stop, and Waze's own promotions.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(configPatch)

    execute {
        force("GOOGLE_ADS_FEATURE_ENABLED", false)
        force("GOOGLE_ADS_IN_CAR_ENABLED", false)
        force("GOOGLE_ADS_MAX_CONCURRENT_PINS", 0L)
        force("EXTERNALPOI_MAX_POIS_DISPLAY", 0L)
        force("AAOS_ADS_ENABLED", false)
        force("AD_EVENTS_FEATURE_ENABLED", false)
        force("ADS_INVENTORY_PREDICTION_ENABLED", false)
        force("ADS_ALLOW_PROFILE_TARGETING", false)
        force("ZSPEED_MIN_TAKEOVER_REQUEST_INTERVAL_SEC", 2_000_000_000L)
        force("APP_LAUNCH_DYNAMIC_SPLASH_SCREEN_SHOW_FREQUENCY", "OFF")
        force("REWIRE_MAIN_MENU_PROMOTIONAL_CHIP_ENABLED", false)
        force("REWIRE_MAIN_MENU_BANNERS_MAX_COUNT", 0L)

        // The request interval stops new ads. This drops one that was already on its way.
        val showTakeover = mutableClassDefBy("Lcom/waze/ads/AdsNativeManager;").methods
            .singleOrNull { it.name == "showAdvertisementTakeover\$waze_release" }
            ?: throw PatchException("Ad takeover method not found")
        showTakeover.addInstructions(0, "return-void")
    }
}
