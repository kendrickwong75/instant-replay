import AVFoundation
import QuartzCore
import VideoToolbox

/// Turns groups of compressed frames back into pictures with the video hardware.
final class GroupDecoder {
    private final class Results { var images: [Int64: CVPixelBuffer] = [:] }

    private let session: VTDecompressionSession

    init(format: CMFormatDescription) throws {
        var created: VTDecompressionSession?
        let pictures: [CFString: Any] = [
            kCVPixelBufferPixelFormatTypeKey: kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange,
            kCVPixelBufferIOSurfacePropertiesKey: [:] as [String: Any],
        ]
        try MediaError.check(VTDecompressionSessionCreate(
            allocator: nil, formatDescription: format, decoderSpecification: nil,
            imageBufferAttributes: pictures as CFDictionary, outputCallback: nil,
            decompressionSessionOut: &created), "could not open the video decoder")
        guard let created else { throw MediaError("could not open the video decoder") }
        session = created
        // If the video hardware is busy, the recording must win.
        VTSessionSetProperty(session, key: kVTDecompressionPropertyKey_RealTime, value: kCFBooleanFalse)
    }

    /// Waits until the whole group is decoded. Damaged frames are nil.
    func decode(_ group: [CMSampleBuffer]) throws -> [CVPixelBuffer?] {
        let results = Results()
        for sample in group {
            let status = VTDecompressionSessionDecodeFrame(
                session, sampleBuffer: sample, flags: [], infoFlagsOut: nil
            ) { status, _, image, time, _ in
                if status == noErr, let image { results.images[time.microseconds] = image }
            }
            try MediaError.check(status, "could not decode the video")
        }
        VTDecompressionSessionWaitForAsynchronousFrames(session)
        return group.map { results.images[$0.timeUs] }
    }

    deinit { VTDecompressionSessionInvalidate(session) }
}

/// The open replay: which frame is shown, stepping and playback.
@MainActor
final class ReplayModel: NSObject, ObservableObject {
    static let speeds = [0.125, 0.25, 0.5, 1]

    @Published private(set) var isOpen = false
    /// Position within the visible frames, from 0 to count - 1.
    @Published private(set) var position = 0
    @Published private(set) var count = 0
    @Published private(set) var timeFromEndUs: Int64 = 0
    @Published private(set) var isPlaying = false
    @Published private(set) var speed = ReplayModel.speeds[1]
    @Published private(set) var stepMs = 0
    @Published private(set) var error: String?
    /// How far to turn the picture clockwise, and its shape after that.
    @Published private(set) var turnDegrees = 90.0
    @Published private(set) var aspect = 9.0 / 16

    let screen = AVSampleBufferDisplayLayer()
    /// The picture on screen, and how far it must turn clockwise in a saved file.
    private(set) var shownImage: CVPixelBuffer?
    private(set) var fileTurn = 90.0

    private let queue = DispatchQueue(label: "replay", qos: .userInitiated)
    private(set) var clip: ReplayClip<CMSampleBuffer>?
    private var stepper: FrameStepper<CMSampleBuffer, CVPixelBuffer>?
    /// The frame the user wants. If requests come faster than pictures, the newest one wins.
    private var target = 0
    private var shown = -1
    private var isDecoding = false
    /// Tells late results of a closed replay apart from current ones.
    private var generation = 0
    private var ticker: CADisplayLink?
    private var playStart = (index: 0, time: 0.0)

    /// Opens on the newest frame.
    func open(_ newClip: ReplayClip<CMSampleBuffer>, turnDegrees: Double, fileTurn: Double) {
        close()
        self.fileTurn = fileTurn
        guard let format = CMSampleBufferGetFormatDescription(newClip.frames[0].data) else { return }
        let size = CMVideoFormatDescriptionGetDimensions(format)
        let shape = Double(size.width) / Double(size.height)
        self.turnDegrees = turnDegrees
        aspect = Int(turnDegrees) % 180 == 0 ? shape : 1 / shape
        do {
            let decoder = try GroupDecoder(format: format)
            // A decoded group takes about 47 MB at 1080p and 190 MB at 4K.
            stepper = FrameStepper(clip: newClip, groupsToKeep: size.height > 1080 ? 1 : 3, decode: decoder.decode)
        } catch {
            self.error = "Replay failed: \(error.localizedDescription)"
        }
        clip = newClip
        count = newClip.visibleCount
        isOpen = true
        target = newClip.lastIndex
        showTarget()
    }

    /// Frees the memory too.
    func close() {
        pause()
        generation += 1
        clip = nil
        stepper = nil
        shownImage = nil
        shown = -1
        isDecoding = false
        error = nil
        isOpen = false
        screen.sampleBufferRenderer.flush(removingDisplayedImage: true, completionHandler: nil)
    }

    /// Moves by single frames and stops playback.
    func step(_ frames: Int) {
        pause()
        goTo(target + frames)
    }

    func seek(_ position: Int) {
        pause()
        goTo((clip?.firstVisible ?? 0) + position)
    }

    private func goTo(_ index: Int) {
        guard let clip else { return }
        target = min(max(index, clip.firstVisible), clip.lastIndex)
        showTarget()
    }

    func nextSpeed() {
        let index = Self.speeds.firstIndex(of: speed) ?? 0
        speed = Self.speeds[(index + 1) % Self.speeds.count]
        playStart = (target, CACurrentMediaTime())
    }

    /// Playing from the last frame starts again at the beginning.
    func togglePlay() {
        if isPlaying { return pause() }
        guard let clip, error == nil else { return }
        if target == clip.lastIndex { target = clip.firstVisible }
        playStart = (target, CACurrentMediaTime())
        isPlaying = true
        let link = CADisplayLink(target: self, selector: #selector(tick))
        link.add(to: .main, forMode: .common)
        ticker = link
    }

    private func pause() {
        ticker?.invalidate() // also breaks the reference cycle with the display link
        ticker = nil
        isPlaying = false
    }

    /// Shows the frame that is due now. At full speed there can be more frames than the screen can show.
    @objc private func tick() {
        guard let clip else { return }
        let elapsedUs = Int64((CACurrentMediaTime() - playStart.time) * speed * 1_000_000)
        target = clip.index(from: playStart.index, afterUs: elapsedUs)
        if target == clip.lastIndex { pause() }
        showTarget()
    }

    private func showTarget() {
        guard !isDecoding, target != shown, error == nil, let clip, let stepper else { return }
        isDecoding = true
        let index = target
        let current = generation
        let started = CACurrentMediaTime()
        queue.async {
            let result = Result { try stepper.image(at: index) }
            DispatchQueue.main.async { [weak self] in
                guard let self, self.generation == current else { return }
                self.isDecoding = false
                do {
                    let image = try result.get()
                    try self.display(image)
                    self.shownImage = image
                } catch {
                    self.pause()
                    self.error = "Replay failed: \(error.localizedDescription)"
                    return
                }
                self.shown = index
                self.position = index - clip.firstVisible
                self.timeFromEndUs = clip.timeFromEndUs(index)
                self.stepMs = Int((CACurrentMediaTime() - started) * 1000)
                self.showTarget() // the user may have moved on
            }
        }
    }

    private func display(_ image: CVPixelBuffer) throws {
        let sample = try CMSampleBuffer(
            imageBuffer: image, formatDescription: CMVideoFormatDescription(imageBuffer: image),
            sampleTiming: CMSampleTimingInfo(duration: .invalid, presentationTimeStamp: .zero, decodeTimeStamp: .invalid))
        if let attachments = CMSampleBufferGetSampleAttachmentsArray(sample, createIfNecessary: true) as? [NSMutableDictionary] {
            attachments.first?[kCMSampleAttachmentKey_DisplayImmediately] = true
        }
        let renderer = screen.sampleBufferRenderer
        if renderer.status == .failed { renderer.flush() }
        renderer.enqueue(sample)
    }
}
