# Motion Anchor

Motion Anchor draws customizable motion markers over Android apps during a car, bus, tram, or train ride to help reduce motion sickness. Start the overlay manually from the app or Quick Settings, or enable optional on-device GPS trip detection.

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1-overlay-active.jpg" alt="Motion Anchor — Active Stars Overlay and Live Preview" width="195" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2-marker-styles.jpg" alt="Motion Anchor — Marker Style Picker" width="195" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3-motion-controls.jpg" alt="Motion Anchor — Travel Motion, Frame Rate and Custom Image" width="195" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4-trip-and-interface.jpg" alt="Motion Anchor — Trip Detection, Background Mode and OLED Theme" width="195" />
  <br />
  <sub><em>OLED black interface with custom theme color (<code>#781473</code>), golden star markers (<code>#F3DC9A</code>), live preview, travel-direction GPS flow, 120 fps pacing, trip detection, and Quick Settings support</em></sub>
</p>

---

## Features

- **6 Marker Styles & Custom Image Support**:
  Choose **Dots**, **Rings**, **Diamonds**, **Stars**, a **Horizon line** (roll-stabilized artificial horizon), or your own **Custom image** (copied into private app storage, EXIF-oriented, scaled to ≤ 512 px, keeping original colors).
- **Live Preview & Full Appearance Customization**:
  - Interactive in-app **Preview** that updates in real time and automatically adapts background contrast for dark markers.
  - **Placement**: **Keep the center clear** (markers taper away toward the middle so content stays unobstructed) or **Across the screen** (uniform grid).
  - **HSV Color Picker & Hex Input**: Pick any marker color from the interactive saturation/brightness/hue palette or enter a `#RRGGBB` hex code.
  - **Sliders & Quick Reset**: Adjust **Size** (`50–300%`), **Opacity** (`15–100%`), **Density** (`40–180%`), and **Motion sensitivity** (`30–200%`), or restore defaults with **Reset appearance**.
- **Travel-Direction Marker Motion (`Forward and backward motion`)**:
  - Optional mode (off by default) with an independent **Forward/backward sensitivity** slider (`30–300%`).
  - Combines on-device **GPS speed & bearing** (with fused, Wi-Fi, and cell fallback across GPS gaps), **phone orientation**, **magnetic declination**, and **inertial self-calibration** (resistant to magnetic interference inside buses, trams, and trains) so markers scroll along your true direction of travel — whether facing forward, backward, or sideways.
  - Lateral acceleration remains responsive so braking smoothly slows the travel flow instead of snapping markers backward.
- **High-Refresh-Rate & Custom Frame Rate Pacing**:
  - Follow your **display maximum**, choose a native display mode or common rate (`24`, `30`, `40`, `45`, `48`, `50`, `60`, `72`, `75`, `90`, `96`, `100`, `120`, `144`, `165`, `180`, `240` fps up to your panel's maximum), or enter a **custom value** (`1–480` fps).
  - Applies refresh-rate hints and drift-free frame pacing while automatically stopping redraws at rest or when the screen turns off.
- **Trip Detection, Background Mode & Quick Settings**:
  - **Manual Control**: Start or stop from the app, the ongoing notification (**Stop session**), or the **Android Quick Settings** tile (Android 7.0+).
  - **Optional GPS Trip Detection**: Uses on-device GPS speed (with fused/Wi-Fi/cell fallback where GPS has no fix). Shows the overlay after sustained travel (`> 18 km/h`), keeps it briefly at stops (`120 s` grace window), and turns it off when stopped. Location never leaves your device.
  - **Battery-Aware GPS**: While waiting for a trip, GPS stays off while the screen is off, and otherwise runs only for a few minutes after the phone's low-power motion sensor reports movement, plus a one-minute check every 15 minutes. During a trip it runs at full rate only when the markers follow your speed, and rarely while the screen is off. If you turn the screen on mid-ride, markers may appear with a short delay while GPS gets a fix. Phones without that sensor keep GPS on whenever the screen is on.
  - **Work in Background**: Keeps trip detection running after closing the app and restarts after a phone reboot or app update (automatically with `Allow all the time` location access, or via a one-tap resume notification; includes a battery-optimization exemption shortcut). Stopping the session turns background mode off.
- **Customizable Interface & Languages**:
  - **Theme brightness**: **System theme**, **Light**, **Dark**, or **OLED black**.
  - **Dynamic Theme Color**: Choose any accent color from the HSV palette or `#RRGGBB` hex input — every surface, border, and control shade adapts harmonically.
  - **Languages**: **System language**, **English**, **Русский**, and **Polski**.
- **Touch-Through & Privacy-First Overlay**:
  - Never intercepts touches and never reads screen content.
  - The optional **Draw over system bars** accessibility service (`full` build only, Android 5.1+) lets markers render over status and navigation bars as well.

---

## Download

Grab the APK from [Releases](https://github.com/Vadson159/Motion-Anchor/releases/latest). There are two flavors with the same application ID (`app.motionanchor`):

- **`motion-anchor.apk` (`standard`, recommended)**: Leaves out the accessibility service. Play Protect and OEM scanners flag sideloaded apps that combine an accessibility service with overlays and location, so this is the build to install.
- **`motion-anchor-full.apk` (`full`)**: Adds the optional accessibility service for drawing over system bars. Expect Play Protect warnings when sideloading it, and on Android 13 and later allow restricted settings in the app info screen before enabling the accessibility service.

If Android shows `"App not installed"`, uninstall any earlier Motion Anchor build first — builds signed with a different key (such as debug-signed APKs) cannot be updated in place.

---

## Android compatibility

Motion Anchor targets Android 16 (API 36) with a minimum of Android 4.1 (API 16). On Android 6 and later, grant display-over-apps permission for the standard overlay. Full-screen accessibility requires the `full` build and Android 5.1 (API 22). Quick Settings requires Android 7.0 (API 24). Trip detection and travel-direction motion need usable GPS. On devices without a gyroscope or software motion sensors, the app falls back to the accelerometer when available. Android and individual apps can limit overlays on protected screens.

---

## Build

Set `ANDROID_HOME` to an Android SDK with platform 36 and use JDK 17 or later. Run:

```sh
./gradlew :app:assembleStandardDebug :app:testStandardDebugUnitTest :app:lintStandardDebug
```

On Windows, use `gradlew.bat`. The debug APK is written to `app/build/outputs/apk/standard/debug/app-standard-debug.apk`.

On Windows, `build-apk.bat` runs the unit tests, builds both release APKs, and writes `signed\motion-anchor.apk` and `signed\motion-anchor-full.apk`. On the first run it creates a release key in `release.jks` and its passwords in `keystore.properties`. Both files are ignored by Git; back them up, because Android installs updates only when they are signed with the same key. To sign with an existing key, write `keystore.properties` with `storeFile`, `storePassword`, `keyAlias`, and `keyPassword` before running the script. Gradle uses the same file for `assembleStandardRelease` and `assembleFullRelease`.

---

## Credits and license

Motion Anchor is a modified fork of [David Ventura’s motion-sickness-app](https://github.com/DavidVentura/motion-sickness-app). The fork adds its own Android settings interface, dynamic theming, custom markers, frame rate pacing, travel-direction GPS flow, compatibility handling, and optional session controls. See [LICENSE](LICENSE) for the `GPL-3.0-only` license.

---

<p align="center">
  If you enjoy using <strong>Motion Anchor</strong>, consider supporting the project:<br /><br />
  <a href="https://ko-fi.com/vadson"><img src="https://storage.ko-fi.com/cdn/brandasset/v2/support_me_on_kofi_blue.png" alt="Support me on Ko-fi" height="54" /></a>
  &nbsp;&nbsp;
  <a href="https://buymeacoffee.com/vadson"><img src="https://cdn.buymeacoffee.com/buttons/v2/default-yellow.png" alt="Buy Me A Coffee" height="54" /></a>
</p>
