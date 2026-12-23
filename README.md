# LuxTube

A small Android WebView client for m.youtube.com. No account, no third-party backend.

## Features
- Ad blocking: request blocking, ad data removal and an ad-skipper fallback
- Background and screen-off playback with lock-screen and notification controls
- Fullscreen swipes: left side for brightness, right side for volume
- Fold and unfold without reloading the page
- OLED black with Catppuccin Mocha accents and JetBrains Mono; Shorts, account features and app promos hidden
- Home and search cards with the title over the thumbnail
- Two columns on the unfolded screen, for the feed and the watch page
- Bottom bar with Home, on-device watch history and settings (switches, data clearing, layout report)

## Build
Needs JDK 17+ and the Android SDK (`compileSdk 36`).

    ./gradlew testDebugUnitTest assembleRelease

The APK lands in `app/build/outputs/apk/release/`.

To keep one signing key across machines (so updates install over the old app), add an
untracked `keystore.properties` with `storeFile`, `storePassword`, `keyAlias`, `keyPassword`.

## When YouTube changes
- Clutter reappears or colours look off: `app/src/main/assets/css/`
- Ads or lock-screen controls break: `app/src/main/assets/inject.js`

## Font
JetBrains Mono is bundled under the SIL Open Font License (`app/src/main/assets/font/OFL.txt`).

## Notes
Ad blocking and background playback are against YouTube's terms of service. This is for
personal sideloading.
