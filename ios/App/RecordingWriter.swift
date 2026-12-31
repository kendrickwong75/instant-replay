import AVFoundation

/// Writes one video file. While recording, the file gets a new piece of index every second, so it can still be
/// played if the app dies. Use from one queue only.
final class RecordingWriter {
    private static let maxWaitingBytes = 64_000_000

    let url: URL
    private let writer: AVAssetWriter
    private let videoInput: AVAssetWriterInput
    private let soundInput: AVAssetWriterInput?
    /// Compressed frames depend on each other, so none may be dropped when storage is briefly slow.
    private var waitingVideo: [CMSampleBuffer] = []
    private var waitingSound: [CMSampleBuffer] = []
    private var waitingBytes = 0
    private var isVideoDone = false
    private var isSoundDone = false

    /// True once the file is complete, with everything in it.
    var isComplete: Bool { writer.status == .completed && waitingVideo.isEmpty && waitingSound.isEmpty }

    /// `turnDegrees` is how far players must turn the video clockwise to show it upright.
    /// `isLive` is false if all video and sound is already there.
    init(url: URL, format: CMFormatDescription, turnDegrees: Double, withSound: Bool, isLive: Bool = true) throws {
        self.url = url
        writer = try AVAssetWriter(outputURL: url, fileType: .mov)
        if isLive { writer.movieFragmentInterval = CMTime(value: 1, timescale: 1) }

        videoInput = AVAssetWriterInput(mediaType: .video, outputSettings: nil, sourceFormatHint: format)
        videoInput.expectsMediaDataInRealTime = isLive
        videoInput.mediaTimeScale = 1_000_000
        videoInput.transform = Self.turn(CMVideoFormatDescriptionGetDimensions(format), degrees: turnDegrees)
        guard writer.canAdd(videoInput) else { throw MediaError("could not set up the video file") }
        writer.add(videoInput)

        if withSound {
            let input = AVAssetWriterInput(mediaType: .audio, outputSettings: [
                AVFormatIDKey: kAudioFormatMPEG4AAC, AVSampleRateKey: 48_000,
                AVNumberOfChannelsKey: 1, AVEncoderBitRateKey: 128_000,
            ])
            input.expectsMediaDataInRealTime = isLive
            guard writer.canAdd(input) else { throw MediaError("could not set up the sound") }
            writer.add(input)
            soundInput = input
        } else {
            soundInput = nil
        }
        guard writer.startWriting() else { throw writer.error ?? MediaError("could not start the video file") }
        writer.startSession(atSourceTime: .zero)
    }

    private static func turn(_ size: CMVideoDimensions, degrees: Double) -> CGAffineTransform {
        let turned = CGAffineTransform(rotationAngle: degrees * .pi / 180)
        let box = CGRect(x: 0, y: 0, width: Double(size.width), height: Double(size.height)).applying(turned)
        return turned.concatenating(CGAffineTransform(translationX: -box.minX, y: -box.minY))
    }

    func write(video sample: CMSampleBuffer) throws {
        waitingVideo.append(sample)
        waitingBytes += CMSampleBufferGetTotalSampleSize(sample)
        try writeWaiting()
        if waitingBytes > Self.maxWaitingBytes { throw MediaError("storage is too slow for this video quality") }
    }

    func write(sound sample: CMSampleBuffer) throws {
        guard soundInput != nil else { return }
        waitingSound.append(sample)
        try writeWaiting()
    }

    /// Writes a whole video that is already in memory. Check `isComplete` afterwards.
    func write(video: [CMSampleBuffer], sound: [CMSampleBuffer], on queue: DispatchQueue, then done: @escaping () -> Void) {
        waitingVideo = video
        waitingSound = sound
        finish(on: queue, then: done)
    }

    private func writeWaiting() throws {
        var written = 0
        while written < waitingVideo.count, videoInput.isReadyForMoreMediaData {
            guard videoInput.append(waitingVideo[written]) else { throw writeError }
            waitingBytes -= CMSampleBufferGetTotalSampleSize(waitingVideo[written])
            written += 1
        }
        waitingVideo.removeFirst(written)
        guard let soundInput else { return }
        written = 0
        while written < waitingSound.count, soundInput.isReadyForMoreMediaData {
            guard soundInput.append(waitingSound[written]) else { throw writeError }
            written += 1
        }
        waitingSound.removeFirst(written)
    }

    private var writeError: Error { writer.error ?? MediaError("could not write to storage") }

    /// Completes the file. `queue` must be the queue this writer is used on.
    /// Gives up if nothing could be written for 5 seconds.
    func finish(on queue: DispatchQueue, triesLeft: Int = 500, then done: @escaping () -> Void) {
        let before = waitingVideo.count + waitingSound.count
        let failed = (try? writeWaiting()) == nil || writer.status != .writing
        let left = waitingVideo.count + waitingSound.count
        if !failed {
            // The writer keeps video and sound in step, so it must know when one of them has ended.
            if waitingVideo.isEmpty { endVideo() }
            if waitingSound.isEmpty { endSound() }
            if left > 0 && triesLeft > 0 {
                let tries = left < before ? 500 : triesLeft - 1
                queue.asyncAfter(deadline: .now() + 0.01) { self.finish(on: queue, triesLeft: tries, then: done) }
                return
            }
        }
        // After a failure, the file keeps what was indexed until then.
        guard writer.status == .writing else { return done() }
        endVideo()
        endSound()
        writer.finishWriting { queue.async(execute: done) }
    }

    private func endVideo() {
        if !isVideoDone { videoInput.markAsFinished() }
        isVideoDone = true
    }

    private func endSound() {
        if !isSoundDone { soundInput?.markAsFinished() }
        isSoundDone = true
    }
}
