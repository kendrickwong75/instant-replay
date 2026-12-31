# Instant Replay Camera

Records video while you review the last few seconds frame by frame. For Android and iPhone.

[![Demo: zooming in and stepping through frames of a spinning top battle](docs/media/demo.gif)](docs/media/demo.mp4)

*Click the picture for the full video with sound (46 seconds). The app screens are real with simulated taps and swipes.*

**[Download the Android app (0.8.4)](download/instant-replay-0.8.4.apk)** for Android 10 or newer. Open the
file on the phone and allow installing from this source when Android asks. For the iPhone, see [below](#iphone-app).

- Records 1080p at the phone's fastest working frame rate, or at 60 fps, with sound and no time limit.
- Replays the last 1 to 30 seconds in a split screen while the recording continues.
- Saves a frame as a photo, or the replay as a video.
- Recordings survive an app crash. At most the last second or so is lost.

## Usability tips & tricks
**Recording**
- **Move the controls:** with the phone sideways, drag the record button to any corner. It snaps into place, and the app remembers it.
- **Pause and resume:** tap the pause button while recording. You still get one continuous video.
- **Change the quality:** tap the label at the top, such as "1080p · 120 fps", before you record. You can choose 60 fps there.
- **Remove a bad take:** tap **Delete last** after you stop recording. You are asked to confirm first.

**Replay length**
- **Change it fast:** hold **+** or **−**, or swipe left or right on the "Replay 5 s" text.
- **Change it late:** a longer setting also includes video you have already recorded. If you missed the moment, close the replay, increase the length and open it again.

**Reviewing**
- **Enlarge the replay:** tap it. Tap it again to return to the split screen.
- **Step through frames:** tap a frame button, hold it to keep stepping, or swipe sideways on the picture.
- **Change the playback speed:** in split screen, tap the speed label ("1/4×") to switch between 1/8, 1/4, 1/2 and full speed.
- **Zoom:** pinch. Drag with two fingers to move around; one finger still steps through frames.
- **Reset the zoom:** tap the zoom label ("3.2× ✕") in the bottom left corner of the replay.

**Saving**
- **Keep the proof:** tap **Save** on the replay to save the current frame as a photo, or the whole replay as a video with sound. Recording continues while it saves.

## About the code
The Android app is in `app/`, the iPhone app in `ios/`. They are separate native apps with the same features.
The full design is in [docs/PLAN.md](docs/PLAN.md).

## Run the Android app
1. Open this folder in Android Studio and connect the phone with USB debugging on.
2. Press Run, or use a terminal: `./gradlew :app:installDebug`

On first launch the app tests which camera speeds really work. To repeat that, tap the
resolution label. Requires Android 10 (API 29) or newer.

## Test the Android app
`./gradlew :app:testDebugUnitTest`

The tests that check real video files need `ffmpeg` installed. Without it they are skipped.

## iPhone app
**Status: not yet run on a real iPhone.** It has the same features as Android 0.8.4. GitHub builds it with Xcode, and it was
tested in an iPhone simulator with artificial video, because a simulator has no camera. Needs iOS 17 (iPhone XS / XR or newer).

1. On a Mac with Xcode 16 or newer, open `ios/InstantReplay.xcodeproj`.
2. Select the InstantReplay target > Signing & Capabilities, and choose your team. A free Apple ID works;
   apps signed with one stop opening after 7 days and must be installed again. If Xcode says the bundle
   identifier is taken, change it to something unique.
3. Connect the iPhone, turn on Settings > Privacy & Security > Developer Mode, and press Run. The iOS
   Simulator has no camera.

Test the shared logic, on a Mac or on Linux with Swift installed: `cd ios && swift test`.
`.github/workflows/ios.yml` builds the app on a Mac at GitHub after every push.
