/*
 * Raising the version code so that Waze unpacks its assets again comes from Forsigh/waze-patches and
 * aaayd/waze-custom-patches (both GPLv3). See CREDITS.md.
 */
package io.github.nikhil914.waze

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.resourcePatch

private const val WAZE_VERSION_CODE = 1030628

/** 2026-12-23T00:00:00Z */
private const val EPOCH_MINUTES = 1797984000L / 60

/**
 * Waze unpacks its map skins and pins once per version code, so edits to them would not show after an
 * update of a patched app. Every build gets a higher code. Waze stores it in seven digits, which lasts
 * until 2043.
 */
internal val refreshAssetsPatch = resourcePatch(default = false) {
    compatibleWith(COMPATIBILITY_WAZE)

    execute {
        val versionCode = WAZE_VERSION_CODE + System.currentTimeMillis() / 60_000 - EPOCH_MINUTES
        if (versionCode !in WAZE_VERSION_CODE + 1L..9_999_999L) throw PatchException("Check the date of this device")
        document("AndroidManifest.xml").use {
            it.documentElement.setAttribute("android:versionCode", versionCode.toString())
        }
    }
}
