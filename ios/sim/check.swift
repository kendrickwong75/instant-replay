import AVFoundation
import CoreImage
func number(_ image: CVPixelBuffer) -> Int {
    CVPixelBufferLockBaseAddress(image, .readOnly); defer { CVPixelBufferUnlockBaseAddress(image, .readOnly) }
    let y = CVPixelBufferGetBaseAddressOfPlane(image, 0)!.assumingMemoryBound(to: UInt8.self), r = CVPixelBufferGetBytesPerRowOfPlane(image, 0)
    return (0..<16).reduce(0) { $0 | (y[60 * r + $1 * 120 + 60] > 125 ? 1 << $1 : 0) }
}
for path in CommandLine.arguments.dropFirst() {
    let name = URL(fileURLWithPath: path).lastPathComponent
    if path.hasSuffix("jpg") {
        let i = CIImage(contentsOf: URL(fileURLWithPath: path))!
        let cg = CIContext().createCGImage(i, from: i.extent)!
        let data = cg.dataProvider!.data! as Data; let w = cg.width, row = cg.bytesPerRow, px = cg.bitsPerPixel / 8
        // Turned clockwise by 90 degrees: the top row of blocks is now at the right, from top to bottom.
        let n = (0..<16).reduce(0) { $0 | (data[(60 + $1 * 120) * row + (w - 60) * px + 1] > 125 ? 1 << $1 : 0) }
        print("RES \(name): \(cg.width)x\(cg.height) shows frame \(n)"); continue
    }
    let a = AVURLAsset(url: URL(fileURLWithPath: path)); let v = a.tracks(withMediaType: .video).first!, s = a.tracks(withMediaType: .audio).first
    let reader = try! AVAssetReader(asset: a)
    let o = AVAssetReaderTrackOutput(track: v, outputSettings: [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange]); reader.add(o); reader.startReading()
    var all: [Int] = [], times: [Double] = []
    while let b = o.copyNextSampleBuffer() { if let i = CMSampleBufferGetImageBuffer(b) { all.append(number(i)); times.append(CMSampleBufferGetPresentationTimeStamp(b).seconds) } }
    let gaps = zip(all, all.dropFirst()).filter { $1 != $0 + 1 }.count
    let maxStep = zip(times, times.dropFirst()).map { $1 - $0 }.max() ?? 0
    print("RES \(name): \(all.count) frames, numbers \(all.first ?? -1)...\(all.last ?? -1), jumps \(gaps), longest step \(maxStep) s, video \(v.timeRange.duration.seconds) s, sound \(s?.timeRange.duration.seconds ?? 0) s, turn \(v.preferredTransform)")
}
