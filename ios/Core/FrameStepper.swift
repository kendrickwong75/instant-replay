/// Finds any single frame of a clip. Compressed video only decodes forwards from a keyframe, so
/// this decodes a whole group at once and keeps it. Most steps, in both directions, are then instant.
final class FrameStepper<Data, Image> {
    struct FrameMissing: Error {}

    private let clip: ReplayClip<Data>
    private let groupsToKeep: Int
    private let decode: ([Data]) throws -> [Image?]
    /// Most recently used last.
    private var decoded: [(range: Range<Int>, images: [Image?])] = []

    /// `decode` gets one group and returns its pictures in the same order.
    init(clip: ReplayClip<Data>, groupsToKeep: Int, decode: @escaping ([Data]) throws -> [Image?]) {
        self.clip = clip
        self.groupsToKeep = groupsToKeep
        self.decode = decode
    }

    func image(at index: Int) throws -> Image {
        let group: (range: Range<Int>, images: [Image?])
        if let known = decoded.firstIndex(where: { $0.range.contains(index) }) {
            group = decoded.remove(at: known)
        } else {
            // Free the old group first: decoded 4K pictures are large.
            while decoded.count >= groupsToKeep { decoded.removeFirst() }
            let range = clip.group(containing: index)
            group = (range, try decode(clip.frames[range].map(\.data)))
        }
        decoded.append(group)
        let position = index - group.range.lowerBound
        guard position < group.images.count, let image = group.images[position] else { throw FrameMissing() }
        return image
    }
}
