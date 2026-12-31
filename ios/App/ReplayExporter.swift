import AVFoundation
import CoreImage
import ImageIO

/// Writes parts of a replay to a file.
enum ReplayExporter {
    /// Copies the compressed video, so this is fast and loses no quality. The file can start up to
    /// 14 frames early, because a video must start at a keyframe.
    static func write(_ clip: ReplayClip<CMSampleBuffer>, turnDegrees: Double, to url: URL) async throws {
        let queue = DispatchQueue(label: "export", qos: .userInitiated)
        try await withCheckedThrowingContinuation { (result: CheckedContinuation<Void, Error>) in
            queue.async {
                do {
                    let startUs = clip.frames[0].timeUs
                    guard let format = CMSampleBufferGetFormatDescription(clip.frames[0].data) else {
                        throw MediaError("the replay is empty")
                    }
                    let writer = try RecordingWriter(
                        url: url, format: format, turnDegrees: turnDegrees, withSound: !clip.sound.isEmpty, isLive: false)
                    let video = try clip.frames.map {
                        try $0.data.moved(toUs: $0.timeUs - startUs, duration: CMSampleBufferGetDuration($0.data))
                    }
                    let sound = try clip.sound.map { try $0.data.movedSound(toUs: $0.timeUs - startUs) }
                    writer.write(video: video, sound: sound, on: queue) {
                        if writer.isComplete {
                            result.resume()
                        } else {
                            result.resume(throwing: MediaError("the video file could not be completed"))
                        }
                    }
                } catch {
                    result.resume(throwing: error)
                }
            }
        }
    }

    /// Saves one picture as a JPEG file.
    static func write(_ image: CVPixelBuffer, turnDegrees: Double, to url: URL) async throws {
        let orientation: CGImagePropertyOrientation = switch Int(turnDegrees.rounded()) {
        case 90: .right
        case 180: .down
        case 270: .left
        default: .up
        }
        guard let colors = CGColorSpace(name: CGColorSpace.sRGB) else { throw MediaError("no color space") }
        try CIContext().writeJPEGRepresentation(
            of: CIImage(cvPixelBuffer: image).oriented(orientation), to: url, colorSpace: colors,
            options: [kCGImageDestinationLossyCompressionQuality as CIImageRepresentationOption: 0.95])
    }
}
