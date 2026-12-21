# TomTom Routepreview

Native dashboard card for Kiosk Satellite 2026.12.3+. The blue line is the route; orange and red show returned traffic segments (red for TomTom magnitude 3 or higher). Blue alone does not mean traffic is clear. The delay label is for the whole route. The background uses the same Home Assistant `/api/map_tiles/raster/{z}/{x}/{y}.png` endpoint as the native Map card (HA 2026.9+). Six tiles load via the kiosk’s existing HA image connection, with OpenStreetMap attribution. No extra TomTom requests. If tiles fail, the route stays visible.

## Install

Import `dist/tomtom-route-probe-0.3.0.zip` in Plugin Manager → Developer Tools → Install from ZIP. The plugin and card IDs are unchanged from 0.1.0, so a local upgrade should retain the existing card and config entry setting. For a fresh install, enable the plugin, enter the full TomTom config entry ID, then add TomTom Routepreview. Give the card about seven rows and at least 270 logical pixels of content width. It fetches on start, on config change and via the `Test TomTom-route` plugin action; it does not poll automatically.

## Build and test

Requires Python 3, JDK 17+ (`JAVA_HOME`), and Android SDK platform 35 plus build-tools (`ANDROID_HOME`). From the repository:

```sh
sh build.sh
```

This clones the upstream plugin SDK into the ignored `.tooling/` directory, uses a pinned revision, builds the Android ZIP, and runs assertion-enabled JVM tests with a simulated host. It checks the package with the upstream validator. Only an on-device test verifies actual rendering.

The plugin calls `tomtom/route` through the existing HA connection. A `too_large` error means the host's 32 KB WebSocket reply cap was exceeded, before processing by the plugin. The schematic uses one Web Mercator tile grid for the route and sections and bounds the published geometry. No tokens or personal route coordinates belong in the repository.