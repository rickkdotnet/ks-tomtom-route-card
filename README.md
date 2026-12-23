# TomTom Route Card

A native dashboard card for Kiosk Satellite 2026.12.18 or later. It requires the [TomTom integration for Home Assistant](https://github.com/somansch/tomtom) and Home Assistant 2026.9 or later. It shows your route, traffic, ETA, and optional live markers on the same OpenStreetMap tiles as the built-in Map card. No separate map credentials are needed.

![Original route-line icon](assets/icon.png)

![TomTom Route Card showing a route, ETA, and traffic delay](docs/images/route-card.png)

Unofficial. Not affiliated with, endorsed by, or supported by TomTom. “TomTom” and its logo are trademarks of TomTom International B.V.

## About this project

I vibe-coded this hobby project for my own setup. I’m sharing it mainly for inspiration and so other people don’t have to reinvent the wheel. I’ll consider issues and pull requests, but I’m a chaotic hobbyist, not a professional developer. Please don’t count on quick replies, fixes, or regular releases.

## Installation

[![Install in Kiosk Satellite](https://kiosksatellite.com/img/badges/plugin-add.svg)](https://kiosksatellite.com/redirect/plugin/?repository=rickkdotnet/ks-tomtom-route-card)

The button requires a published release. Review the plugin in Kiosk Satellite before you choose **Trust and install**. If the button does not open the app, use **Settings > Plugin Manager > Add plugin**, paste `https://github.com/rickkdotnet/ks-tomtom-route-card`, and choose **Preview**.

## Configure the card

- In each card's editor, set **Route (TomTom travel time sensor)** to the relevant TomTom travel-time sensor. The editor uses the native sensor picker, which also lists non-TomTom sensors; choose the `*_travel_time` entity from the TomTom integration. The sensor identifies the route; its value is not displayed.
- To switch by time or trip state, add separate outbound and return cards and set their native **Visibility** conditions using Home Assistant helpers or other states. Configure the return trip as a separate routing entry in TomTom, with start and destination reversed. Select a person or device tracker on the return card to show their live position if it falls in the displayed route map.
- Use the native card width and rows to size the map. For undistorted tiles, choose dimensions close to a 3:2 map area. **Map inset (dp)** defaults to 10 dp. The title and travel metrics are optional.
- The plugin warms newly selected routes as soon as the host exposes the card settings. If a preview has not received plugin data, it shows a placeholder; save the card to check live tile rendering. The plugin cannot force the host to expose an unsaved preview to `getCardSettings`.

The plugin caches up to four configured routes per kiosk and refreshes the set while any route card is shown. The SDK reports visibility by card type, not by instance. Default interval: two minutes (adjustable from one to fifteen). Hidden cards do not trigger periodic polling. A transient HA error keeps the previous route with a status caption. `Reload TomTom route` refreshes manually. Under Entities, set the color and optionally the shape (auto, pin, dot) per row; icons are not configurable. In auto mode people are purple dots and other entities follow the card marker style. An entity with GPS is drawn at those coordinates; a person reporting home without GPS is drawn at zone.home and labelled `(thuis)` if names are enabled. People away without any coordinates are not plotted. The host tracks at most 15 selected entities plus the home zone. Zones are markers, not radius circles. No GPS trail, fit-to-entities or automatic direction switching is implemented by the plugin itself.

## Data and privacy

The plugin reads route and traffic data and the states of selected entities from your connected Home Assistant instance. The card requests map tiles through Home Assistant. The plugin does not send entity positions, routes, or credentials to TomTom or another external service directly. Manual refresh calls the Home Assistant TomTom integration, which can contact TomTom and consume your API quota.

## Build and test

Requires Python 3, JDK 17+ (`JAVA_HOME`), and Android SDK platform 35 plus build-tools (`ANDROID_HOME`). Run `sh build.sh` from the repository. It uses a pinned upstream SDK checkout in the ignored `.tooling/` directory, builds the Android ZIP, runs the mocked host integration tests, and checks the package. Actual tile rendering and editor previews need a live kiosk test. Reported issue: the route is visible in the editor but the authenticated network images are not, though live render works. This release does not claim to fix preview images. The Remote Admin editor captures a separate offscreen Flutter render; diagnose it separately from the native editor before changing the tile pipeline.

A large TomTom reply can exceed the host's 32 KB WebSocket reply cap before the plugin receives it. Published geometry is bounded separately. Do not commit credentials or personal route coordinates.

## Release

Set the version in `kiosk-satellite-plugin.json` and publish a stable GitHub release with a matching tag, such as `v0.9.0`. Do not upload assets by hand. The Release workflow builds and tests the plugin, then attaches the ZIP, SHA-256 checksum, and manifest. Wait for the workflow to succeed before running the [Kiosk Satellite submission check](https://github.com/jxlarrea/kiosk-satellite-plugins#submit-your-plugin).

## Optional footer

The card uses the standard themed dashboard background. The title is optional, uses the route name when empty, and has configurable size. Enable ETA to show the kiosk's current time plus the latest travel duration. ETA defaults to a 24-hour clock. Select System setting to use the device format exposed to the native template. The template updates its clock every minute without a Home Assistant request. The SDK places custom appearance settings in the plugin card section; related controls are ordered together there. The relative update time and refresh button sit on the right of that row; optional travel time and included traffic delay share the next row. Only the delay uses the configured status colors. The manual Via line has been removed. The relative timestamp reflects TomTom's computation time. The refresh icon requests `tomtom.refresh` for that card's route, then rereads geometry and metrics with bounded backoff; it is rate-limited per route and may consume TomTom quota. Automatic polling remains read-only. Map corners use the dashboard skin radius.
The editor and plugin settings are in English. Card language is per card and defaults to English; Dutch translates card status text, delay, relative update time, and the home marker suffix. Custom titles and entity names stay as entered.

## Credits

- [Kiosk Satellite](https://github.com/jxlarrea/kiosk-satellite) and its [plugin SDK and examples](https://github.com/jxlarrea/kiosk-satellite-plugins) by [jxlarrea](https://github.com/jxlarrea) and contributors provide the host and build tooling.
- The [TomTom integration for Home Assistant](https://github.com/somansch/tomtom) by [somansch](https://github.com/somansch) and contributors provides route geometry, traffic, and travel times from [TomTom](https://developer.tomtom.com/routing-api).
- [Home Assistant](https://www.home-assistant.io/) provides the map tile proxy and entity data. Map data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright).

## License

The short version: do whatever the fuck you want with my work. Use it, change it, sell it, or share it. The actual terms are [Apache License 2.0](LICENSE): keep the required notices, mark modified files when you redistribute them, and don’t expect a warranty. Third-party projects and data keep their own terms.
