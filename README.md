# Instant Replay Camera

Android and iPhone app that records video while you review the last few seconds frame by frame.
The Android app is in `app/`, the iPhone app in `ios/`. They are separate native apps with the same features.
The full design is in [docs/PLAN.md](docs/PLAN.md).

**Status: Phase 4.** Records 1080p at the phone's fastest working frame rate, or at 60 fps,
with sound, pause/resume and no time limit. Replays the last 1 to 30 seconds frame by frame in
a split screen while recording continues. Videos are saved to Movies/InstantReplay and survive
an app crash. The last saved video can be deleted with one button.

In the replay: tap the picture to enlarge it, swipe sideways to step through frames, pinch to zoom,
and tap Save to keep the current frame as a photo or the replay as a video.
The iPhone app does not have these four replay features yet.

## Run the Android app
1. Open this folder in Android Studio and connect the phone with USB debugging on.
2. Press Run, or use a terminal: `./gradlew :app:installDebug`

On first launch the app tests which camera speeds really work. To repeat that, tap the
resolution label. Requires Android 10 (API 29) or newer.

## Test the Android app
`./gradlew :app:testDebugUnitTest`

The tests that check real video files need `ffmpeg` installed. Without it they are skipped.

## iPhone app
**Status: first version. GitHub builds it with Xcode 16.4 and its tests pass, but it has not run on an iPhone yet.** Needs iOS 17 (iPhone XS / XR or newer).

1. On a Mac with Xcode 16 or newer, open `ios/InstantReplay.xcodeproj`.
2. Select the InstantReplay target > Signing & Capabilities, and choose your team. A free Apple ID works;
   apps signed with one stop opening after 7 days and must be installed again. If Xcode says the bundle
   identifier is taken, change it to something unique.
3. Connect the iPhone, turn on Settings > Privacy & Security > Developer Mode, and press Run. The iOS
   Simulator has no camera.

Test the shared logic, on a Mac or on Linux with Swift installed: `cd ios && swift test`.
`.github/workflows/ios.yml` builds the app on a Mac at GitHub after every push.
