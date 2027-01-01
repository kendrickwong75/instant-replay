# Instant Replay Camera for Android

## Context
You want an Android phone/tablet app that keeps recording while you review the last few seconds frame by frame, forwards and backwards, in a split screen. It should use the fastest frame rate the camera supports. The project folder is empty, so this is a new app. Coding and device testing start when you are back at your PC.

**Your decisions**
- First test device: Samsung Galaxy S10e
- Default to 1080p at the fastest frame rate the phone supports at 1080p
- Let the user select higher resolutions (such as 1440p or 4K), but only those that support at least 60 fps
- Save the full recording and also keep a replay buffer
- Replay length defaults to 5 seconds, with - and + buttons that change it 1 second at a time (range 1 to 30 seconds)
- No time limit on recordings (the original 10-minute limit was removed)
- Pause and resume while recording, saved as one continuous video, like the iPhone camera app

## Biggest risk: Samsung may block high frame rates
A camera that does 240 fps in Samsung's own app may not offer 240 fps to other apps. Samsung forum posts report this:
- Samsung staff said rates of 60 fps and above are not officially supported for third-party apps.
- One developer saw 240 fps work on an S9 but get rejected on an S10.
- A Z Flip5 did list 120 and 240 fps modes. A listed mode may still fail when opened.

**This directly affects your S10e.** It belongs to the S10 family in that report, so 240 fps may well be blocked. It is one developer's report, not proof. **Phase 0 tests your phone before we build the rest.** The design works at 30 or 60 fps too; you would just have fewer frames to step through. "Fastest supported" in this plan means the fastest rate that Android exposes to our app *and* that passes a real recording test.

## Phase 0 result (Galaxy S10e, Android 12)
- 1080p at 120 fps works: 119.8 measured, 0 missed frames. This is the default on this phone.
- 240 fps is advertised but delivers 120. Skipped for now; the diagnostics screen can investigate it later.
- 4K is limited to 30 fps, so no higher resolutions are offered.
- Because phones can overstate their speed, the app tests each phone once on first launch and saves the result.

## Design

```
Camera (Camera2) --+--> Live preview (top or left pane)
                   +--> Hardware video encoder (MediaCodec)
                              |
                  +-----------+------------+
                  v                        v
         MP4 file in gallery      Replay buffer in RAM (last N s)
                                           |
                                  Hardware decoder --> Replay pane
```

The video is encoded once and the result is used twice. Replay reads only from RAM, so it never pauses the recording.

| Area | Choice | Why |
|---|---|---|
| Language / UI | Kotlin, Jetpack Compose, `SurfaceView` for both video panes | Current Android standard. `SurfaceView` is efficient for video |
| Camera | Camera2, not CameraX | CameraX 1.5+ can record high-speed video to a file, but we need direct access to encoded frames |
| Minimum version | Android 10 (API 29) | Saves to the gallery without broad storage permission |
| Codec | H.264, HEVC as a later option | Widest hardware support |

**Key rules**
- **High-speed session limits:** Android allows at most two outputs, both the same size: preview and encoder. The design uses exactly these two, so replay must come from the encoder output.
- **Default mode:** 1080p. Try its frame rates from fastest to slowest (for example 240, 120, 60) until one works. Use 30 fps only if nothing faster works. Show the *measured* fps on screen.
- **Resolution menu:** above 1080p, list only modes that pass a real 60 fps or faster test, each at its fastest working rate. Hide the rest. If none qualify, show only 1080p. Changing resolution is disabled while recording because the camera and encoder must restart.
- **720p is not offered**, even if the phone runs it faster than 1080p. Phase 0 will report if this costs us any speed.
- **Stepping backwards:** compressed video stores a full picture (keyframe) only occasionally, and the frames between store changes. To step back, the app decodes from the previous keyframe. We set a keyframe about every 15 frames, and turn off B-frames, so a step back decodes about 15 frames at most. For steps forward, the decoder works ahead and keeps the next frames ready. This replaced the planned cache of decoded frames, which would need far more memory.
- **Replay stays stable:** pressing Replay takes a snapshot of the buffer. Those frames stay available while new ones keep recording.
- **Changing replay length:** works while recording. The app always keeps up to 30 seconds in memory, whatever the setting, so a longer length works at once, also while paused. (Until version 0.8.2 it kept only the chosen length.) The app remembers the last setting. An open replay does not change.
- **Pause/resume:** the preview stays live, but paused footage is not saved to the file or the replay buffer. The last seconds before the pause stay available for replay. The encoder keeps running and the app discards its output, which avoids a slow camera restart. On resume, the app requests a new keyframe, starts saving from it, and shifts timestamps so the video has no gap. Saving can restart a fraction of a second after the tap.
- **Recording length:** limited only by storage. The app checks free space every few seconds, warns 30 seconds ahead, then stops and saves with about 300 MB left. 1080p at 120 fps uses about 13 GB per hour. Replay of the last seconds still works after the stop.
- **File format:** normal MP4, written with Google's Media3 library. Files over 4 GB work. The file always holds a usable index, so a crash loses about the last second in the first 15 minutes or so, and up to about a sixth of a longer video (at most 1 GB). The next app start publishes the interrupted video.
- **60 fps:** offered next to the fastest rate. The S10e has no 60 fps camera mode for apps, so the camera runs at 120 and Android drops every second frame before the encoder.
- **Sound:** AAC, 48 kHz, one channel. Sound is kept only where there is video, using the same clock, so pauses keep both in sync. Without microphone access the video is saved without sound.
- **Heat:** a warning at Android's "severe" level. At "critical" the app stops and saves.
- **Delete last:** permanently deletes the last saved video after asking, and clears its replay buffer.
- **Memory:** frequent keyframes raise the bitrate, so expect about 6-10 MB/s, or 180-300 MB for the 30 s that are always kept. On the S10e, 1080p at 120 fps measured 3.7 MB/s, so about 110 MB. An open replay can hold more, up to its own length. The app asks Android for a large heap, lets the buffer use up to 35% of it, and shortens the replay if needed. Normal managed memory was chosen over memory outside the Java heap because a mistake there would crash the app.

## Screens
- **Live:** full-screen preview, Record/Stop button, Pause/Resume button (shown only while recording), fps/resolution label, resolution menu, replay length control (`-  5 s  +`).
- **Split:** live and replay side by side or stacked, whichever makes the videos larger. A REC timer is always visible and shows PAUSED when paused. Pause and Stop also work from this screen.
- **Replay controls:** back 1 frame, forward 1 frame, hold to repeat, scrub bar, play/pause at slow speed, Close Replay. Show the frame time, such as `-3.217 s`.

## Version 0.7: replay picture
- **Large replay:** a tap enlarges the replay and puts the live view in its corner. Back or another tap returns to the split screen.
- **Gestures:** one finger sideways steps one frame per 8 dp with a light vibration. Two fingers zoom up to 8x. The zoom stays while stepping.
- **TextureView for the replay (Android):** replaces `SurfaceView`, because it can be zoomed and overlapped. The live view is still a `SurfaceView`.
- **Save a frame:** always the full picture at full resolution, not the zoomed part, in Pictures/InstantReplay (iPhone: Photos).
- **Save the replay:** copies the compressed video with sound, without quality loss, to Movies/InstantReplay (iPhone: Photos). It can start up to 14 frames early, because a video must start on a keyframe. "Delete last" ignores these saved replays.
- **Technical details:** measured frame rate and decoding time are hidden. The menu at the top right can show them. A camera that is too slow always shows a warning.

## Version 0.8: one-handed controls
With the phone sideways, the controls are together in the bottom right corner. Dragging the record button moves them to any other corner; they snap to the nearest one and the app remembers it. In the top right corner they switch places with the resolution menu, which moves to the bottom right. Upright, nothing changed.

Since 0.8.4, holding + or − and swiping on the text also change the replay length.

## Version 0.9: ultrawide lens
- **Android finds the lens in three ways:** a zoom below 1 on the main camera, a separate rear camera (Galaxy S10e), or a lens inside a combined camera. Each way is tested with a real recording. Since 0.9.3, the first one that works is used, starting with the separate camera. No zoom scale appears if none works.
- **Android changes lenses only between recordings,** because the camera usually has to restart (see the zoom scale in version 0.9.1 for an exception). After an update, the app tests every phone once more.
- **Galaxy S10e:** its ultrawide lens advertises 30 fps at 1080p and no high-speed mode, so expect 30 fps there and 120 fps on the main lens.
- **iPhone, usually at 60 fps:** a combined camera of iOS zooms through all lenses without a gap, also while recording.
- **iPhone, faster modes:** combined cameras often lack these, so the app changes the lens itself, and only between recordings. See version 0.9.1 for what happens if the ultrawide lens does not have the mode.
- **Both start with the main lens** after every launch, like the camera app of the iPhone.
- **IPA file:** GitHub builds it after every change in `ios/` and puts it in `download/`. It is not signed; Sideloadly signs it for the user.

## Version 0.9.1: when the ultrawide lens does not have the chosen mode
Rule: do what the user tapped last. If something has to change, keep the frame rate first and the size second, and always say so.
- **Tap 0.5×:** uses the closest mode, for example 1080p at 120 fps instead of 4K at 120 fps. A message says what changed, and the label stays orange.
- **Tap 1×:** restores the chosen mode. The app only remembers what was picked in the menu, never the replacement.
- **Pinch (iPhone):** stops at 1× with a light vibration, because a pinch can easily go too far by accident.
- **Pick a mode in the menu:** if the ultrawide lens does not have it, the app returns to the main lens. The menu marks these modes with "1× only".
- **Tap another lens while recording:** if the camera would have to restart, a message explains it and the recording continues.
- **Menu:** also offers 120 fps for sizes that can go faster. Before, it had only the fastest rate and 60 fps.
- **Zoom scale (iPhone, since 0.9.2):** a scale from 0.5× to 1× with a mark for each 0.1× replaces the two lens buttons. Swiping on it counts as a clear choice, like a tap, so it can replace the mode. It sits next to the resolution menu, away from the record button, because the lens and the frame rate depend on each other.
- **Zoom scale (Android, since 0.9.2):** the same scale. Between the two ends, the phone crops the ultrawide picture while the camera keeps running, so this also works while recording. If a phone cannot crop it, the scale has only the two ends. If both lenses belong to one running camera and have the same mode, the lens can also change while recording.
- **Galaxy S22 (fixed in 0.9.3):** the scale moved, but the picture did not get wider. The likely cause is that the phone reports a zoom below 1× in high-speed mode but keeps the main lens. The app now opens the separate ultrawide camera first. It uses zooming out only as a fallback, never in high-speed mode, and rejects it if the phone reports that the main lens is still in use.
- **First test on a real iPhone (17 Pro Max, version 0.9.0):** camera, lenses, menu and saving to Photos work.
- **Devices tested so far:** see the list in the [README](../README.md#tested-devices).

## Build phases
Each phase ends with something you can run on the phone.

| Phase | Build | Done when |
|---|---|---|
| **0. Device probe** | Small app that lists every camera mode, then records 5 s in each and measures real fps | We know your phone's true maximum. **Decision point:** if it is only 30 or 60 fps, choose to accept it or use another device |
| **1. Record** | Camera, encoder, MP4 saved to gallery, pause/resume | A 20-minute recording (over 4 GB) with several pauses plays correctly and fps matches Phase 0 |
| **2. Replay buffer** | RAM buffer, snapshots, unit tests | Memory stays flat during a 10-minute recording |
| **3. Split-screen replay** | Decoder, frame stepping, controls | Every frame steps both ways while recording continues |
| **4. Hardening** | Microphone audio, heat, low storage, rotation, app sent to background, tablet layout | All verification checks below pass |

The saved file has sound. Replay is silent.

## iPhone version
A separate native app in `ios/`, because camera, video encoder and screen code cannot be shared between Android and iOS. `ios/Core` holds the logic without Apple APIs (mode choice, pause clock, replay buffer, frame lookup, zoom, swiping, corners), so it can be tested anywhere. `ios/App` holds the rest.

| | Android | iPhone |
|---|---|---|
| Screens | Jetpack Compose | SwiftUI |
| Camera | Camera2 | AVFoundation |
| Encoder / decoder | MediaCodec, H.264 | VideoToolbox, HEVC (Apple requires it for 1080p at 240 fps) |
| File | MP4 | MOV |
| Crash safety | index refreshed about every second, less often in long videos | a new piece of index every second, however long the video is |
| Stepping | decodes from the last keyframe again | keeps whole decoded groups, so most steps back are instant |
| Saved to | Movies/InstantReplay | Photos, or the Files app if Photos is not allowed |
| Frame rate | tested on first launch | taken from the camera's list, not tested; the measured rate is on screen |
| Microphone | on only while recording | on while the app is open |

Playback at full speed can skip frames on screen, because a screen shows 60 or 120 pictures per second. Stepping always reaches every frame.

## Main files to create
Under `android/app/src/main/java/.../instantreplay/`:
- `camera/CameraModeSelector.kt`: picks the 1080p default and builds the list of higher resolutions at 60+ fps
- `camera/CameraController.kt`: opens the camera and manages normal and high-speed sessions
- `codec/VideoEncoder.kt`: `MediaCodec` encoder, sends output to the file and the buffer
- `codec/RecordingWriter.kt`: `MediaMuxer` and `MediaStore`, writes the MP4 on its own thread
- `replay/ReplayBuffer.kt`: RAM buffer stored in keyframe groups, plus snapshots
- `replay/FrameStepper.kt`: decoder, decoded-frame cache, next/previous frame
- `ui/ReplayScreen.kt`, `ui/MainViewModel.kt`: layout, controls and app state
- `probe/DeviceProbe.kt`: Phase 0 test, kept later as a diagnostics screen

## Setup at your PC
1. Install Android Studio, which includes the SDK and `adb` (the command-line tool that talks to the phone).
2. On the phone, enable Developer options and USB debugging. Confirm that `adb devices` lists it.
3. Create a private GitHub repo so the code outlives this cloud session.
4. On the S10e, check Settings > About phone > Software information. It needs Android 10 or newer. It launched with Android 9, so update it if it was never updated.

An emulator is fine for checking layout. It cannot validate high-speed capture, so camera testing needs the real phone.

## Verification
- **Unit tests:** mode selection (1080p default, modes above 1080p under 60 fps hidden, 30 fps fallback), buffer eviction, pause timestamp shifting, the storage limit, replay length changes (5 s default, 1 s steps, stops at 1 and 30), snapshot safety, and next/previous frame lookup, including keyframe boundaries.
- **Frame accuracy:** film a millisecond timer on a high-refresh screen. Step forward 50 frames, then back 50, and confirm you land on the same frame with none skipped.
- **Recording not affected by replay:** record for 5 minutes while constantly stepping. Check frame timestamps in the MP4 with `ffprobe` for gaps, and compare with a recording made without replay.
- **Resolution menu:** record at every listed resolution and confirm with `ffprobe` that each file has the right size and at least 60 fps.
- **Pause/resume:** film a running timer and pause three times. Confirm one file, no frozen or corrupt frames at the joins, and a length equal to the recorded time only. Step across a join in replay, both ways. In Phase 4, also check that audio stays in sync after each resume.
- **Speed target:** a frame step appears in under 100 ms.
- **Endurance:** record for 20 minutes or more at top fps and confirm the file, which is over 4 GB, plays to the end. Watch memory in Android Studio Profiler and check that heat causes a clear warning, not a crash.

## Known limits
- High fps needs bright light because each frame has very little exposure time.
- Android controls focus and exposure automatically in high-speed mode, so v1 has no manual controls.
- If the battery dies mid-recording, the last seconds that Android had not yet written to storage can be lost as well.

## Sources
- [Android: constrained high-speed capture session](https://developer.android.com/reference/android/hardware/camera2/CameraConstrainedHighSpeedCaptureSession)
- [Android: CameraDevice, session limits](https://developer.android.com/reference/android/hardware/camera2/CameraDevice)
- [Android: CameraX video capture](https://developer.android.com/media/camera/camerax/video-capture)
- [Samsung forum: 120 fps in third-party apps](https://forum.developer.samsung.com/t/recording-video-at-120fps-using-a-third-party-app-seems-not-possible-o/28043/2)
- [Samsung forum: 240 fps slow motion](https://forum.developer.samsung.com/t/slow-motion-camera-240fps-how-to/12114)
- [Samsung forum: Z Flip5 high frame rates](https://forum.developer.samsung.com/t/recording-at-framerates-higher-than-240-fps-with-the-galaxy-z-flip5/27278)
- [Samsung community: S10 Camera2 problem (Korean)](https://r1.community.samsung.com/t5/%EA%B0%A4%EB%9F%AD%EC%8B%9C-s/camera2-api-%ED%98%B8%EC%B6%9C%EB%AC%B8%EC%A0%9C/m-p/26158667/highlight/true)
