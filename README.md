# TomTom Routepreview

Map-only native dashboard card for Kiosk Satellite 2026.12.18+. It uses the same OpenStreetMap tiles via Home Assistant (`/api/map_tiles/raster/{z}/{x}/{y}.png`, HA 2026.9+) as the built-in Map card. The route is blue; orange and red show returned traffic segments. No separate map credential or extra TomTom requests.

## Install and configure

Install `dist/tomtom-route-probe-0.5.0.zip` in Plugin Manager → Developer Tools → Install from ZIP. Existing cards keep their settings and fall back to the plugin's previously selected default route until overridden.

- In each card's editor, set **Route (TomTom-reistijdensensor)** to the relevant TomTom travel-time sensor. The editor uses the native sensor picker, which also lists non-TomTom sensors; choose the `*_travel_time` entity from the TomTom integration. The sensor identifies the route; its value is not displayed.
- To switch by time or trip state, add separate outbound and return cards and set their native **Visibility** conditions using Home Assistant helpers or other states. Configure the return trip as a separate routing entry in TomTom, with start and destination reversed. Select a person or device tracker on the return card to show their live position if it falls in the displayed route map.
- Use native card width and rows to size the map. The original fixed canvas and card shell are gone; tile grid and overlays stretch together. For undistorted tiles, choose card dimensions close to a 3:2 map area. **Kaartrand (dp)** adds optional inset, default zero. Title is optional; the plugin no longer shows travel-time or delay values, so those can live in native sensor cards next to the map.
- The plugin warms newly selected routes as soon as the host exposes the card settings. If a preview has not received plugin data, it shows a placeholder; save the card to check live tile rendering. The plugin cannot force the host to expose an unsaved preview to `getCardSettings`.

The plugin caches up to four configured routes per kiosk and refreshes the set while any route card is shown. The SDK reports visibility by card type, not by instance. Default interval: two minutes (adjustable from one to fifteen). Hidden cards do not trigger periodic polling. A transient HA error keeps the previous route with a status caption. `Test TomTom-route` refreshes manually. Markers use live HA positions for up to 16 selected people, trackers and zones per kiosk. Zones are markers, not radius circles. No GPS trail, fit-to-entities or automatic direction switching is implemented by the plugin itself.

## Build and test

Requires Python 3, JDK 17+ (`JAVA_HOME`), and Android SDK platform 35 plus build-tools (`ANDROID_HOME`). Run `sh build.sh` from the repository. It uses a pinned upstream SDK checkout in the ignored `.tooling/` directory, builds the Android ZIP, runs the mocked host integration tests, and checks the package. Actual tile rendering and editor previews need a live kiosk test.

A large TomTom reply can exceed the host's 32 KB WebSocket reply cap before the plugin receives it. Published geometry is bounded separately. Do not commit credentials or personal route coordinates.
