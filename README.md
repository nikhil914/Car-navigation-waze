# Waze 5.9.5.3 patches

Morphe patches for Waze 5.9.5.3, which still runs on Android 8 and 9. Other versions are not supported.

| Patch | On by default | Options |
|---|---|---|
| Remove ads | Yes | None |
| Alert distances | Yes, "Earlier" | Level, metres per alert type, camera sound below the limit |
| Cameras and police | Yes | Police, other camera types, average speed zones |
| Speedometer and speed limit | Yes, 1.3 times | Size, limit always shown, limit drops, sign shape |
| Bigger alert pins | Yes, 1.5 times | 1.25, 1.5 or 2 times |
| Lane guidance | Yes | None |
| Shorter voice directions | Yes | None |
| Toll prices | Yes | None |
| Lighter Waze | Yes | AI features, statistics, background starts, other drivers, map frame rate |
| Hide map buttons | Yes: music, Assistant, partner app | Also compass, zoom, street name, report, menu |
| Night colours | Yes, black | Background, accent colour |
| Night map colours | No | Black, or black with bright roads |
| Background time | No | Minutes |
| Name and icon | No | Name, icon background, own picture |
| Separate app | No | Package name, name. Installs next to the original Waze |

Lane guidance, tolls, average speed zones and cameras only show where Waze has the data.

## Use

1. Get the Waze 5.9.5.3 bundle (`.apkm`).
2. Add the `.mpp` file as a local source in Morphe Manager 2.11.0 or newer, or use Morphe Desktop:

   `java -jar morphe-desktop.jar patch -p patches-0.3.0.mpp --striplibs=armeabi-v7a waze.apkm`

3. Uninstall the original Waze, then install the patched one. The signature is different, so it cannot update over it.

## Build

`./gradlew buildAndroid` with JDK 21. Set `GITHUB_ACTOR` and `GITHUB_TOKEN` (needs `read:packages`).

## Emulator test

**Actions > Emulator test > Run workflow** builds the patches, patches Waze and compares it with the original on an
Android 9 or 11 emulator. Waze is built for ARM, and those are the x86 images that can run it.
`emulator/route.txt` is a road in Dubai from [OpenStreetMap](https://www.openstreetmap.org/copyright) (ODbL).
The Waze bundle is encrypted in the `test-input` branch, and the key is the `WAZE_FILE_KEY` secret.

Licensed under GPLv3. Not affiliated with Waze. See [CREDITS.md](CREDITS.md).
