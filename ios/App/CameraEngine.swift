import AVFoundation
import os

/// Runs the camera, the encoder, the recording and the replay buffer.
///
///     camera -> encoder -+-> video file
///                        +-> replay buffer
///
/// The encoder runs all the time and its output is used only while recording, so recording and
/// resuming start without delay.
final class CameraEngine: NSObject {
    struct Readings {
        var fps = 0.0
        var recordedUs: Int64 = 0
        var limitUs = Int64.max
        var replayUs: Int64 = 0
    }

    enum Event {
        /// `chosen` is what the user wants. The source can be slower, if its lens is.
        case ready(Source, chosen: CameraMode, LensPlan, AVCaptureDevice?)
        case failed(String)
        case recording(paused: Bool)
        case readings(Readings)
        /// `file` is nil if nothing was saved. `reason` is set if the user did not stop it.
        case finished(file: URL?, reason: String?)
    }

    private final class Recording {
        var clock: RecordingClock
        let url: URL
        let turnDegrees: Double
        let withSound: Bool
        /// Created with the first frame, because it needs the encoder's format.
        var writer: RecordingWriter?
        /// Sound that is ahead of the video.
        var waitingSound: [CMSampleBuffer] = []

        init(clock: RecordingClock, url: URL, turnDegrees: Double, withSound: Bool) {
            self.clock = clock
            self.url = url
            self.turnDegrees = turnDegrees
            self.withSound = withSound
        }
    }

    let session = AVCaptureSession()
    /// Called on the main queue.
    var onEvent: (Event) -> Void = { _ in }

    /// Starts, stops and configures the camera, which can take a second.
    private let sessionQueue = DispatchQueue(label: "camera-setup")
    /// Receives camera pictures and must never wait.
    private let videoQueue = DispatchQueue(label: "camera-video", qos: .userInteractive)
    /// Everything about recording and the replay buffer happens here, so it needs no locks.
    private let mediaQueue = DispatchQueue(label: "media", qos: .userInitiated)

    private let videoOutput = AVCaptureVideoDataOutput()
    private let soundOutput = AVCaptureAudioDataOutput()

    // sessionQueue only
    private var cameras: [Lens: AVCaptureDevice] = [:]
    private var plan = LensPlan(main: [])
    private var input: AVCaptureDeviceInput?
    private var isConfigured = false

    /// Zoom that is not applied yet. Fingers can move faster than the camera follows.
    private let nextZoom = OSAllocatedUnfairLock<Double?>(initialState: nil)

    // videoQueue only
    private var encoder: VideoEncoder?
    private var forceKeyframe = false

    // mediaQueue only
    private var mode: CameraMode?
    private var recording: Recording?
    private var replay = ReplayBuffer<CMSampleBuffer>(maxBytes: 350_000_000, lengthUs: 5_000_000)
    /// How far the video in the replay buffer must turn clockwise to be upright.
    private var replayTurn = 90.0
    private var meter = FpsMeter()
    private var lastReadingsUs: Int64 = 0
    private var lastStorageCheckUs: Int64 = 0
    private var limitUs = Int64.max

    override init() {
        super.init()
        let center = NotificationCenter.default
        center.addObserver(forName: AVCaptureSession.wasInterruptedNotification, object: session, queue: nil) { [weak self] _ in
            self?.stopRecording(reason: "Stopped: iOS paused the camera, for example for a call or another app.")
        }
        center.addObserver(forName: AVCaptureSession.runtimeErrorNotification, object: session, queue: nil) { [weak self] note in
            let error = note.userInfo?[AVCaptureSessionErrorKey] as? Error
            self?.stopRecording(reason: "Stopped: the camera had a problem.")
            self?.send(.failed(error?.localizedDescription ?? "The camera stopped."))
        }
    }

    private func send(_ event: Event) {
        DispatchQueue.main.async { self.onEvent(event) }
    }

    // MARK: Camera

    /// Opens the camera, or reopens it after the app was in the background.
    func start(preferred: CameraMode?, zoom: Double) {
        sessionQueue.async { [self] in
            do {
                if !isConfigured { try configure() }
                let menu = plan.menu
                guard let first = menu.first else { throw MediaError("this camera cannot record 1080p") }
                let chosen = menu.first { $0 == preferred } ?? first
                try use(plan.source(for: chosen, zoom: zoom, current: nil), chosen: chosen, zoom: zoom)
                session.startRunning()
            } catch {
                send(.failed(error.localizedDescription))
            }
        }
    }

    func stop() {
        sessionQueue.async { [self] in
            session.stopRunning()
            videoQueue.sync { encoder = nil } // iOS breaks encoders of apps in the background
        }
    }

    /// Must not be called while recording.
    func change(to source: Source, chosen: CameraMode, zoom: Double) {
        sessionQueue.async { [self] in
            do {
                Thread.sleep(forTimeInterval: 0.3)
                simUse(source, chosen: chosen, zoom: zoom)
                if false { throw MediaError("") }
            } catch {
                send(.failed(error.localizedDescription))
            }
        }
    }

    /// `factor` is counted from the widest picture of the camera in use.
    func setZoom(factor: Double) {
        let isWaiting = nextZoom.withLock { next in
            defer { next = factor }
            return next != nil
        }
        if isWaiting { return }
        sessionQueue.async { [self] in
            let newest = nextZoom.withLock { next in
                defer { next = nil }
                return next
            }
            guard let newest, let device = input?.device, (try? device.lockForConfiguration()) != nil else { return }
            Self.zoom(device, newest)
            device.unlockForConfiguration()
        }
    }

    private static func zoom(_ device: AVCaptureDevice, _ factor: Double) {
        let highest = min(device.maxAvailableVideoZoomFactor, device.activeFormat.videoMaxZoomFactor)
        device.videoZoomFactor = min(max(factor, device.minAvailableVideoZoomFactor), highest)
    }

    private func configure() throws {
        guard let camera = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back) else {
            throw MediaError("no camera found")
        }
        session.beginConfiguration()
        defer { session.commitConfiguration() }
        session.sessionPreset = .inputPriority // the format of the camera decides
        videoOutput.videoSettings = [
            kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange
        ]
        videoOutput.alwaysDiscardsLateVideoFrames = false // a short delay is better than a missing frame
        videoOutput.setSampleBufferDelegate(self, queue: videoQueue)
        guard session.canAddOutput(videoOutput) else { throw MediaError("the camera cannot deliver video") }
        session.addOutput(videoOutput)

        // A video without sound is better than no video, so problems here are not errors.
        if AVCaptureDevice.authorizationStatus(for: .audio) == .authorized,
           let microphone = AVCaptureDevice.default(for: .audio),
           let soundInput = try? AVCaptureDeviceInput(device: microphone),
           session.canAddInput(soundInput), session.canAddOutput(soundOutput) {
            session.addInput(soundInput)
            soundOutput.setSampleBufferDelegate(self, queue: mediaQueue)
            session.addOutput(soundOutput)
        }

        cameras = [.main: camera]
        plan = LensPlan(main: Self.formats(of: camera))
        if let ultraWide = AVCaptureDevice.default(.builtInUltraWideCamera, for: .video, position: .back) {
            cameras[.ultraWide] = ultraWide
            plan.ultraWide = Self.formats(of: ultraWide)
        }
        // Both start with the ultrawide lens. The first one also has a telephoto lens.
        if let both = AVCaptureDevice.default(.builtInTripleCamera, for: .video, position: .back)
            ?? AVCaptureDevice.default(.builtInDualWideCamera, for: .video, position: .back),
           let toMain = both.virtualDeviceSwitchOverVideoZoomFactors.first?.doubleValue, toMain > 1 {
            cameras[.both] = both
            plan.both = Self.formats(of: both)
            plan.widest = 1 / toMain
        }
        isConfigured = true
    }

    /// Unusable formats keep their place in the list, so positions still match the camera's.
    private static func formats(of camera: AVCaptureDevice) -> [FormatInfo] {
        camera.formats.map { format in
            let size = CMVideoFormatDescriptionGetDimensions(format.formatDescription)
            let usable = CMFormatDescriptionGetMediaSubType(format.formatDescription)
                == kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange
            return FormatInfo(
                width: usable ? Int(size.width) : 0, height: usable ? Int(size.height) : 0,
                maxFps: Int((format.videoSupportedFrameRateRanges.map(\.maxFrameRate).max() ?? 0).rounded()),
                isBinned: format.isVideoBinned)
        }
    }

    private func use(_ source: Source, chosen: CameraMode, zoom: Double) throws {
        guard let device = cameras[source.lens] else { throw MediaError("no camera found") }
        let mode = source.mode
        try connect(device, mode, zoomFactor: plan.factor(zoom: zoom, on: source.lens))

        let newEncoder = try VideoEncoder(mode: mode, onFrame: { [weak self] sample in
            guard let self else { return }
            self.mediaQueue.async { self.handle(video: sample) }
        }, onError: { [weak self] status in
            self?.stopRecording(reason: "Stopped: the video encoder failed (error \(status)).")
        })
        videoQueue.sync { encoder = newEncoder }
        mediaQueue.async { [self] in
            self.mode = mode
            meter = FpsMeter()
        }
        send(.ready(source, chosen: chosen, plan, device))
    }

    /// All changes take effect together when this returns.
    private func connect(_ device: AVCaptureDevice, _ mode: CameraMode, zoomFactor: Double) throws {
        session.beginConfiguration()
        defer { session.commitConfiguration() }
        if input?.device != device {
            if let input { session.removeInput(input) }
            input = nil
            let new = try AVCaptureDeviceInput(device: device)
            guard session.canAddInput(new) else { throw MediaError("the camera is not available") }
            session.addInput(new)
            input = new
        }
        try device.lockForConfiguration()
        device.activeFormat = device.formats[mode.formatIndex]
        let frameTime = CMTime(value: 1, timescale: CMTimeScale(mode.fps))
        device.activeVideoMinFrameDuration = frameTime
        device.activeVideoMaxFrameDuration = frameTime // no slower in the dark either
        nextZoom.withLock { $0 = nil }
        Self.zoom(device, zoomFactor)
        device.unlockForConfiguration()
    }

    // MARK: Recording

    /// `turnDegrees` is how far the camera picture must turn clockwise to be upright.
    func startRecording(to url: URL, turnDegrees: Double) {
        let withSound = true
        mediaQueue.async { [self] in
            guard recording == nil, let mode else { return }
            limitUs = RecordingLimit.remainingUs(freeBytes: Self.freeBytes(), bitRate: mode.bitRate)
            guard limitUs >= RecordingLimit.minStartUs else {
                return send(.finished(file: nil, reason: "Could not start: storage is almost full."))
            }
            replay.clear()
            replayTurn = turnDegrees
            recording = Recording(
                clock: RecordingClock(fps: mode.fps, maxUs: limitUs), url: url,
                turnDegrees: turnDegrees, withSound: withSound)
            requestKeyframe()
            send(.recording(paused: false))
        }
    }

    func setPaused(_ paused: Bool) {
        mediaQueue.async { [self] in
            guard let recording else { return }
            if paused {
                recording.clock.pause()
            } else {
                recording.clock.resume()
                requestKeyframe()
            }
            send(.recording(paused: paused))
        }
    }

    /// `reason` is nil if the user stopped it. Safe to call when nothing is being recorded.
    func stopRecording(reason: String?) {
        mediaQueue.async { [self] in
            guard let ended = recording else { return }
            recording = nil
            guard let writer = ended.writer else { return send(.finished(file: nil, reason: reason)) }
            writer.finish(on: mediaQueue) { self.send(.finished(file: ended.url, reason: reason)) }
        }
    }

    private func requestKeyframe() {
        videoQueue.async { self.forceKeyframe = true }
    }

    private func handle(video sample: CMSampleBuffer) {
        let timeUs = sample.timeUs
        meter.add(timeUs)
        if abs(timeUs - lastReadingsUs) > 250_000 {
            lastReadingsUs = timeUs
            checkStorage(timeUs)
            send(.readings(Readings(
                fps: meter.fps, recordedUs: recording?.clock.recordedUs ?? 0,
                limitUs: limitUs, replayUs: replay.availableUs)))
        }

        guard let active = recording, let mode else { return }
        let isKeyframe = sample.isKeyframe
        if let fileUs = active.clock.accept(timeUs, isKeyframe: isKeyframe) {
            do {
                let moved = try sample.moved(toUs: fileUs, duration: CMTime(value: 1, timescale: CMTimeScale(mode.fps)))
                if active.writer == nil, let format = CMSampleBufferGetFormatDescription(sample) {
                    active.writer = try RecordingWriter(
                        url: active.url, format: format, turnDegrees: active.turnDegrees, withSound: active.withSound)
                }
                try active.writer?.write(video: moved)
                replay.add(EncodedFrame(
                    data: moved, bytes: CMSampleBufferGetTotalSampleSize(moved), timeUs: fileUs, isKeyframe: isKeyframe))
            } catch {
                return stopRecording(reason: "Stopped: \(error.localizedDescription)")
            }
        }
        writeDecidedSound(active)
        if active.clock.limitReached { stopRecording(reason: "Stopped: storage is almost full.") }
    }

    /// Holds sound back until the video shows whether that moment is saved or paused.
    private func writeDecidedSound(_ active: Recording) {
        while let sound = active.waitingSound.first, active.clock.isDecided(soundUs: sound.timeUs) {
            active.waitingSound.removeFirst()
            let duration = CMSampleBufferGetDuration(sound)
            guard let fileUs = active.clock.soundFileTime(sound.timeUs, durationUs: duration.microseconds) else { continue }
            do {
                let moved = try sound.movedSound(toUs: fileUs)
                try active.writer?.write(sound: moved)
                replay.add(sound: SoundPiece(data: try moved.copiedSound(), timeUs: fileUs))
            } catch {
                return stopRecording(reason: "Stopped: \(error.localizedDescription)")
            }
        }
    }

    private func checkStorage(_ timeUs: Int64) {
        guard let active = recording, let mode, abs(timeUs - lastStorageCheckUs) > 3_000_000 else { return }
        lastStorageCheckUs = timeUs
        limitUs = active.clock.recordedUs + RecordingLimit.remainingUs(freeBytes: Self.freeBytes(), bitRate: mode.bitRate)
        active.clock.maxUs = limitUs
    }

    private static func freeBytes() -> Int64 {
        let values = try? URL.homeDirectory.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey])
        return values?.volumeAvailableCapacityForImportantUsage ?? 0
    }

    // MARK: Simulator test
    private static var timer: DispatchSourceTimer?
    private static var index: Int64 = 0

    private func simUse(_ source: Source, chosen: CameraMode, zoom: Double) {
        let new = try! VideoEncoder(mode: source.mode, onFrame: { sample in self.mediaQueue.async { self.handle(video: sample) } },
                               onError: { status in NSLog("SIM encoder error \(status)") })
        videoQueue.sync { encoder = new }
        mediaQueue.async { self.mode = source.mode }
        try? "\(source.lens) \(source.mode.fps) \(plan.factor(zoom: zoom, on: source.lens))\n".data(using: .utf8)!.append(to: "/tmp/simlens.txt")
        send(.ready(source, chosen: chosen, plan, nil))
    }

    func simStart() {
        guard Self.timer == nil else { return }
        func f(_ fps: Int, _ h: Int = 1080) -> FormatInfo { FormatInfo(width: h * 16 / 9, height: h, maxFps: fps, isBinned: false) }
        plan = ProcessInfo.processInfo.environment["LENSES"] == nil
            ? LensPlan(main: [f(60)]) : LensPlan(main: [f(60), f(240), f(120, 2160)], ultraWide: [f(60), f(120)], both: [f(60)])
        let first = plan.menu[0]
        simUse(Source(lens: .main, mode: first), chosen: first, zoom: 1)
        let timer = DispatchSource.makeTimerSource(queue: videoQueue)
        timer.schedule(deadline: .now(), repeating: 1.0 / 60)
        timer.setEventHandler { [self] in
            let i = Self.index; Self.index += 1
            encoder?.encode(Self.picture(i), forceKeyframe: forceKeyframe)
            forceKeyframe = false
            if i % 2 == 0 { let s = Self.tone(i); mediaQueue.async { self.recording?.waitingSound.append(s) } }
        }
        timer.resume()
        Self.timer = timer
    }

    /// The number of the frame as 16 light or dark blocks at the top, and a moving bar.
    private static func picture(_ i: Int64) -> CMSampleBuffer {
        var made: CVPixelBuffer?
        CVPixelBufferCreate(nil, 1920, 1080, kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange,
                            [kCVPixelBufferIOSurfacePropertiesKey: [:] as [String: Any]] as CFDictionary, &made)
        let image = made!
        CVPixelBufferLockBaseAddress(image, [])
        let y = CVPixelBufferGetBaseAddressOfPlane(image, 0)!, rowBytes = CVPixelBufferGetBytesPerRowOfPlane(image, 0)
        let bar = Int(i * 8 % 1800)
        for row in 0..<1080 {
            let line = y + row * rowBytes
            memset(line, 70 + Int32(row / 12), 1920)
            if row < 120 { for bit in 0..<16 { memset(line + bit * 120, i >> Int64(bit) & 1 == 1 ? 220 : 30, 120) } } else { memset(line + bar, 200, 60) }
        }
        let c = CVPixelBufferGetBaseAddressOfPlane(image, 1)!
        memset(c, 128, CVPixelBufferGetBytesPerRowOfPlane(image, 1) * 540)
        for row in 0..<540 { let line = (c + row * CVPixelBufferGetBytesPerRowOfPlane(image, 1)).assumingMemoryBound(to: UInt8.self); for x in 0..<960 { line[x * 2] = 150 } }
        CVPixelBufferUnlockBaseAddress(image, [])
        return try! CMSampleBuffer(imageBuffer: image, formatDescription: CMVideoFormatDescription(imageBuffer: image),
            sampleTiming: CMSampleTimingInfo(duration: .invalid, presentationTimeStamp: CMTime(value: i, timescale: 60), decodeTimeStamp: .invalid))
    }

    private static func tone(_ i: Int64) -> CMSampleBuffer {
        var d = AudioStreamBasicDescription(mSampleRate: 48_000, mFormatID: kAudioFormatLinearPCM,
            mFormatFlags: kAudioFormatFlagIsSignedInteger | kAudioFormatFlagIsPacked, mBytesPerPacket: 2, mFramesPerPacket: 1,
            mBytesPerFrame: 2, mChannelsPerFrame: 1, mBitsPerChannel: 16, mReserved: 0)
        var format: CMFormatDescription?
        CMAudioFormatDescriptionCreate(allocator: nil, asbd: &d, layoutSize: 0, layout: nil, magicCookieSize: 0, magicCookie: nil, extensions: nil, formatDescriptionOut: &format)
        var pcm = (0..<1600).map { Int16(8000 * sin(Double(i * 800 + Int64($0)) * 440 * 2 * .pi / 48_000)) }
        var block: CMBlockBuffer?
        CMBlockBufferCreateWithMemoryBlock(allocator: nil, memoryBlock: nil, blockLength: 3200, blockAllocator: nil, customBlockSource: nil, offsetToData: 0, dataLength: 3200, flags: kCMBlockBufferAssureMemoryNowFlag, blockBufferOut: &block)
        CMBlockBufferReplaceDataBytes(with: &pcm, blockBuffer: block!, offsetIntoDestination: 0, dataLength: 3200)
        var out: CMSampleBuffer?
        CMAudioSampleBufferCreateReadyWithPacketDescriptions(allocator: nil, dataBuffer: block!, formatDescription: format!, sampleCount: 1600, presentationTimeStamp: CMTime(value: i, timescale: 60), packetDescriptions: nil, sampleBufferOut: &out)
        return out!
    }

    // MARK: Replay

    func setReplaySeconds(_ seconds: Int) {
        mediaQueue.async { self.replay.lengthUs = Int64(seconds) * 1_000_000 }
    }

    func clearReplay() {
        mediaQueue.async { self.replay.clear() }
    }

    /// Also tells how far the video must turn clockwise to be upright. Not called if there is
    /// nothing to replay. `then` runs on the main queue.
    func snapshot(then: @escaping (ReplayClip<CMSampleBuffer>, Double) -> Void) {
        mediaQueue.async {
            guard let clip = self.replay.snapshot() else { return }
            let turn = self.replayTurn
            DispatchQueue.main.async { then(clip, turn) }
        }
    }
}

extension CameraEngine: AVCaptureVideoDataOutputSampleBufferDelegate, AVCaptureAudioDataOutputSampleBufferDelegate {
    /// Video arrives on videoQueue, sound on mediaQueue.
    func captureOutput(_ output: AVCaptureOutput, didOutput sample: CMSampleBuffer, from connection: AVCaptureConnection) {
        if output === videoOutput {
            encoder?.encode(sample, forceKeyframe: forceKeyframe)
            forceKeyframe = false
        } else if let active = recording, active.withSound {
            active.waitingSound.append(sample)
        }
    }
}

extension Data {
    func append(to path: String) throws {
        if let file = FileHandle(forWritingAtPath: path) { file.seekToEndOfFile(); file.write(self); try file.close() }
        else { try write(to: URL(fileURLWithPath: path)) }
    }
}
