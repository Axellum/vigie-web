# Vigie for iPhone

A foundation, not an app to install yet: the home page and the map of the Android app (`android/`), written again in
SwiftUI and MapLibre Native. Personal project, made with AI, shared in case it helps.

## What is there

- **Home**: the weather of a place from `/v1/point` (now, the next 24 hours, the days), the rain of the hour to come, the
  credit of the weather and the reminder that Vigie does not replace the official warnings.
- **Map**: OpenFreeMap's light style with MapLibre Native, a dot on the place and the credit of the base map.
- **Tests** (`VigieTests/`): the app reads the recorded answer the site's tests replay (`e2e/fixtures/point.json`), and the
  French words match the Android app's. No test touches the network.

What is not there: the place search and « Ici », the warnings, the activities and spots, the map's layers (wind, radar,
towns, route), the widgets, the alerts, the account. They come one page after the other, as the Android app's are done.

## Building

The Xcode project is generated from [`project.yml`](project.yml) with [XcodeGen](https://github.com/yonaskolb/XcodeGen), so
that nothing but text is kept in git. On a Mac:

```
brew install xcodegen
cd ios
xcodegen generate
xcodebuild test -project Vigie.xcodeproj -scheme Vigie -destination 'platform=iOS Simulator,name=iPhone 17'
```

Nothing here builds on Windows or Linux: Apple's compiler runs on a Mac only. The workflow
[`ios.yml`](../.github/workflows/ios.yml) does the same on a macOS runner of GitHub, runs the tests and keeps two
screenshots of the app on the simulator (the `ios-screenshots` artifact of the run).

In a debug build, `-vigieFixturePoint <file>` shows a recorded answer instead of reading the API, and `-vigieTab map`
starts on the map. A release build reads neither.

## Not done yet, to decide

- The Apple Developer Program (a yearly fee) is needed to put the app on a real iPhone, on TestFlight or on the App Store;
  the simulator needs none.
- Notifications on iOS go through Apple's service (APNs), which Firebase relays: a key from the developer account.
- The place shown first is a town's centre (`Config.defaultPlace`), until the place search exists.
