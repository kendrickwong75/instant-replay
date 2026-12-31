import CoreMedia
import VideoToolbox

struct MediaError: LocalizedError {
    let errorDescription: String?
    init(_ message: String) { errorDescription = message }

    static func check(_ status: OSStatus, _ step: String) throws {
        if status != noErr { throw MediaError("\(step) (error \(status))") }
    }
}

/// Hardware HEVC encoder. Apple requires HEVC, not H.264, for 1080p at 240 fps.
final class VideoEncoder {
    private let session: VTCompressionSession
    private let onFrame: (CMSampleBuffer) -> Void
    private let onError: (OSStatus) -> Void

    /// Both callbacks run on a thread of the system, in recording order.
    init(mode: CameraMode, onFrame: @escaping (CMSampleBuffer) -> Void, onError: @escaping (OSStatus) -> Void) throws {
        var created: VTCompressionSession?
        try MediaError.check(VTCompressionSessionCreate(
            allocator: nil, width: Int32(mode.width), height: Int32(mode.height), codecType: kCMVideoCodecType_HEVC,
            encoderSpecification: nil, imageBufferAttributes: nil, compressedDataAllocator: nil,
            outputCallback: nil, refcon: nil, compressionSessionOut: &created), "could not open the video encoder")
        guard let created else { throw MediaError("could not open the video encoder") }
        session = created
        self.onFrame = onFrame
        self.onError = onError

        let settings: [CFString: Any] = [
            kVTCompressionPropertyKey_RealTime: true,
            kVTCompressionPropertyKey_ProfileLevel: kVTProfileLevel_HEVC_Main_AutoLevel,
            kVTCompressionPropertyKey_AllowFrameReordering: false, // no frame depends on a later one
            kVTCompressionPropertyKey_MaxKeyFrameInterval: 15, // so any frame can be reached quickly
            kVTCompressionPropertyKey_ExpectedFrameRate: mode.fps,
            kVTCompressionPropertyKey_AverageBitRate: mode.bitRate,
        ]
        for (key, value) in settings {
            try MediaError.check(VTSessionSetProperty(session, key: key, value: value as CFTypeRef), "could not set up the video encoder")
        }
        VTCompressionSessionPrepareToEncodeFrames(session)
    }

    func encode(_ sample: CMSampleBuffer, forceKeyframe: Bool) {
        guard let image = CMSampleBufferGetImageBuffer(sample) else { return }
        let options = forceKeyframe ? [kVTEncodeFrameOptionKey_ForceKeyFrame: true] as CFDictionary : nil
        let status = VTCompressionSessionEncodeFrame(
            session, imageBuffer: image, presentationTimeStamp: CMSampleBufferGetPresentationTimeStamp(sample),
            duration: .invalid, frameProperties: options, infoFlagsOut: nil
        ) { [onFrame, onError] status, _, encoded in
            if status != noErr {
                onError(status)
            } else if let encoded {
                onFrame(encoded)
            }
        }
        if status != noErr { onError(status) }
    }

    deinit { VTCompressionSessionInvalidate(session) }
}

extension CMSampleBuffer {
    var isKeyframe: Bool {
        let attachments = CMSampleBufferGetSampleAttachmentsArray(self, createIfNecessary: false) as? [[CFString: Any]]
        return attachments?.first?[kCMSampleAttachmentKey_NotSync] as? Bool != true
    }

    var timeUs: Int64 { CMSampleBufferGetPresentationTimeStamp(self).microseconds }

    /// The same data at another time.
    func moved(toUs timeUs: Int64, duration: CMTime) throws -> CMSampleBuffer {
        try CMSampleBuffer(copying: self, withNewTiming: [CMSampleTimingInfo(
            duration: duration, presentationTimeStamp: CMTime(microseconds: timeUs), decodeTimeStamp: .invalid)])
    }
}

extension CMSampleBuffer {
    /// Sound at another time. For sound, the duration in the timing is that of a single sample.
    func movedSound(toUs timeUs: Int64) throws -> CMSampleBuffer {
        let samples = Int32(max(CMSampleBufferGetNumSamples(self), 1))
        return try moved(toUs: timeUs, duration: CMTimeMultiplyByRatio(
            CMSampleBufferGetDuration(self), multiplier: 1, divisor: samples))
    }

    /// Sound with its own memory. The microphone needs its buffers back, so they cannot be kept.
    func copiedSound() throws -> CMSampleBuffer {
        guard let format = CMSampleBufferGetFormatDescription(self), let data = CMSampleBufferGetDataBuffer(self) else {
            throw MediaError("the sound is empty")
        }
        var copy: CMBlockBuffer?
        try MediaError.check(CMBlockBufferCreateContiguous(
            allocator: nil, sourceBuffer: data, blockAllocator: nil, customBlockSource: nil, offsetToData: 0,
            dataLength: 0, flags: kCMBlockBufferAlwaysCopyDataFlag, blockBufferOut: &copy), "could not copy the sound")
        guard let copy else { throw MediaError("could not copy the sound") }
        var result: CMSampleBuffer?
        try MediaError.check(CMAudioSampleBufferCreateReadyWithPacketDescriptions(
            allocator: nil, dataBuffer: copy, formatDescription: format,
            sampleCount: CMSampleBufferGetNumSamples(self), presentationTimeStamp: CMSampleBufferGetPresentationTimeStamp(self),
            packetDescriptions: nil, sampleBufferOut: &result), "could not copy the sound")
        guard let result else { throw MediaError("could not copy the sound") }
        return result
    }
}

extension CMTime {
    init(microseconds: Int64) { self.init(value: microseconds, timescale: 1_000_000) }

    var microseconds: Int64 { CMTimeConvertScale(self, timescale: 1_000_000, method: .default).value }
}
