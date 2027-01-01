# Instant Replay Camera

Records video while you review the last few seconds frame by frame. For Android, iPhone and iPad.

[![Demo: zooming in and stepping through frames of a spinning top battle](.github/media/demo.gif)](.github/media/demo.mp4)

*Click the picture for the full video with sound (46 seconds). The app screens are real with simulated taps and swipes.*

**[Download the Android app (0.9.3)](download/instant-replay-0.9.3.apk)** for Android 10 or newer. Open the
file on the phone and allow installing from this source when Android asks.

**[Download the iPhone app](download/instant-replay.ipa)** for iOS 17 or newer. It also runs on iPad. It needs a computer to install, see [below](#install-on-an-iphone-with-sideloadly).

- Records 1080p at the phone's fastest working frame rate, or at 60 fps, with sound and no time limit.
- Uses the ultrawide lens, if the phone lets apps use it.
- Replays the last 1 to 30 seconds in a split screen while the recording continues.
- Saves a frame as a photo, or the replay as a video.
- Recordings survive an app crash. At most the last second or so is lost.

## Tested devices
| Android | iPhone and iPad |
|---|---|
| Samsung Galaxy S10 | iPhone 17 Pro Max |
| Samsung Galaxy S22 | iPad Air 5 |
| Samsung Galaxy Z Flip | |

Other devices should work if they meet the requirements above. Frame rates, resolutions and lenses differ between devices.

## Usability tips & tricks
**Recording**
- **Move the controls:** with the phone sideways, drag the record button to any corner. It snaps into place, and the app remembers it.
- **Pause and resume:** tap the pause button while recording. You still get one continuous video.
- **Change the quality:** tap the label at the top, such as "1080p · 120 fps", before you record. Lower rates, such as 60 fps, make smaller files and brighter pictures. "1× only" means the ultrawide lens does not have that mode.
- **See more of the scene:** swipe on the zoom scale next to the quality label, from about 0.5× to 1× in steps of 0.1, or tap it to jump between the two. It only appears if the phone has an ultrawide lens that apps can use. If the ultrawide lens does not have your mode, the app uses the closest one, tells you, and shows it in orange. Going back to 1× brings your mode back. On most Android phones, choose the lens before you record; you can still zoom between 0.5× and 0.9× while recording.
- **Zoom the camera (iPhone):** pinch the live picture, from ultrawide up to 8×. At 60 fps you can usually change lenses while recording. In faster modes, choose the lens first. If pinching stops at 1×, the ultrawide lens does not have your mode: use the zoom scale to get the closest one.
- **Remove a bad take:** tap **Delete last** after you stop recording. You are asked to confirm first.

**Replay length**
- **Change it fast:** hold **+** or **−**, or swipe left or right on the "Replay 5 s" text.
- **Change it late:** a longer setting also includes video you have already recorded. If you missed the moment, close the replay, increase the length and open it again.

**Reviewing**
- **Enlarge the replay:** tap it. Tap it again to return to the split screen.
- **Step through frames:** tap a frame button, hold it to keep stepping, or swipe sideways on the picture.
- **Change the playback speed:** in split screen, tap the speed label ("1/4×") to switch between 1/8, 1/4, 1/2 and full speed.
- **Zoom into the replay:** pinch it. Drag with two fingers to move around; one finger still steps through frames.
- **Reset the zoom:** tap the zoom label ("3.2× ✕") in the bottom left corner of the replay.

**Saving**
- **Keep the proof:** tap **Save** on the replay to save the current frame as a photo, or the replay clip as a video with sound. Recording continues while it saves.

## About the code
The Android app is in `android/`, the iPhone app in `ios/`. They are separate native apps with the same features.
The full design is in [android/PLAN.md](android/PLAN.md).

<!--## Run the Android app
1. Open the `android` folder in Android Studio and connect the phone with USB debugging on.
2. Press Run, or use a terminal in that folder: `./gradlew :app:installDebug`

On first launch the app tests which camera speeds really work. To repeat that, tap the
resolution label. Requires Android 10 (API 29) or newer.

## Test the Android app
In the `android` folder: `./gradlew :app:testDebugUnitTest`

The tests that check real video files need `ffmpeg` installed. Without it they are skipped.-->

## iPhone app
Tested on an iPhone 17 Pro Max and an iPad Air 5. Needs iOS 17 (iPhone XS / XR or newer) or iPadOS 17.

### Install on an iPhone with Sideloadly
[Sideloadly](https://sideloadly.io) is a free program for Windows and Mac that installs apps with your own Apple ID.
It is not made by Apple. You have to give it your Apple ID, so consider making a separate one for this.

1. Download **[instant-replay.ipa](download/instant-replay.ipa)** to your computer.
2. Install Sideloadly from its official website. On Windows, also install iTunes from Apple's website, not from the Microsoft Store.
3. Connect the iPhone with a cable, unlock it, and tap **Trust**.
4. Open Sideloadly, drag the IPA file into it, enter your Apple ID, and click **Start**. Enter your password and the code from Apple if asked.
5. On the iPhone, open Settings > General > VPN & Device Management, tap your Apple ID, and tap **Trust**.
6. Turn on Settings > Privacy & Security > Developer Mode. The iPhone restarts. If the switch is missing, do step 4 first.
7. Open the app and allow the camera, microphone and photos.

With a free Apple ID, the app stops opening after 7 days, and you can have 3 apps installed this way. Repeat step 4
with the same Apple ID to renew it or to update to a newer version. Do not delete the app first, or you lose its settings
and any videos that are only in the app.

### Install with Xcode
1. On a Mac with Xcode 16 or newer, open `ios/InstantReplay.xcodeproj`.
2. Select the InstantReplay target > Signing & Capabilities, and choose your team. A free Apple ID works;
   apps signed with one stop opening after 7 days and must be installed again. If Xcode says the bundle
   identifier is taken, change it to something unique.
3. Connect the iPhone, turn on Settings > Privacy & Security > Developer Mode, and press Run.

If you read this far, congrats on having an attention span. Let me know what devices you've tried this on on discord @henny.kenny
