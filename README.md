# TomTom Routepreview

Native dashboard card for Kiosk Satellite 2026.12.18+. The blue line is the route; orange and red show returned traffic segments (red for TomTom magnitude 3 or higher). Blue alone does not mean traffic is clear. The delay label is for the whole route. The background uses the same Home Assistant `/api/map_tiles/raster/{z}/{x}/{y}.png` endpoint as the native Map card (HA 2026.9+). Six tiles load via the kiosk’s existing HA image connection, with OpenStreetMap attribution. No extra TomTom requests. If tiles fail, the route stays visible.

## Install

Import `dist/tomtom-route-probe-0.4.0.zip` in Plugin Manager → Developer Tools → Install from ZIP. The plugin and card IDs are unchanged from 0.1.0, so a local upgrade should retain the existing card and config entry setting. For a fresh install, enable the plugin, pick the route in Plugin Manager → TomTom-route, then add TomTom Routepreview. The picker discovers TomTom routes by their travel-time sensors and displays their integration names; use Refresh next to the picker if the list is stale. The selected route is shared by the plugin's cards on this kiosk, not selected independently per card.

Give the card about seven rows and at least 270 logical pixels of content width. In the card editor set the title, choose people, device trackers and zones, choose pin or dot markers, and toggle names or the delay label. Markers use live HA positions, are clipped to the selected route's map area, and are limited to 16 subscribed entities across cards. Zones are markers, not radius circles. No position history, map gestures or fit-to-entities setting.

The plugin reads the saved route as soon as its card becomes visible, then every two minutes by default (configurable from one to fifteen minutes). It does not poll while hidden, including under the screensaver. A transient HA error keeps the last successful route visible with an error caption. The `Test TomTom-route` plugin action still triggers a manual refresh. Automatic refresh reads the existing TomTom integration result; it does not force a new TomTom poll.

## Build and test

Requires Python 3, JDK 17+ (`JAVA_HOME`), and Android SDK platform 35 plus build-tools (`ANDROID_HOME`). From the repository:

```sh
sh build.sh
```

This clones the upstream plugin SDK into the ignored `.tooling/` directory, uses a pinned revision, builds the Android ZIP, and runs assertion-enabled JVM tests with a simulated host. It checks the package with the upstream validator. Only an on-device test verifies actual rendering.

The plugin calls `tomtom/route` through the existing HA connection. A `too_large` error means the host's 32 KB WebSocket reply cap was exceeded, before processing by the plugin. The schematic uses one Web Mercator tile grid for the route and sections and bounds the published geometry. No tokens or personal route coordinates belong in the repository.