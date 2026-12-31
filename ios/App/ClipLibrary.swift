import AVFoundation
import Photos

struct SavedClip: Codable, Equatable {
    enum Place: Codable, Equatable {
        /// In the Photos app, with this identifier.
        case photos(String)
        /// In the app's folder in the Files app, because access to Photos was not allowed.
        case files
    }

    let name: String
    let place: Place
}

/// Finished videos. While recording, a video is in a private folder; then it moves to Photos.
enum ClipLibrary {
    private final class NewAsset: @unchecked Sendable { var id: String? }

    private static let lastClipKey = "last_clip"
    private static var files: FileManager { .default }
    private static let recordingFolder = URL.applicationSupportDirectory.appending(path: "Recording", directoryHint: .isDirectory)

    static func newRecordingURL() throws -> URL {
        try files.createDirectory(at: recordingFolder, withIntermediateDirectories: true)
        return recordingFolder.appending(path: "Replay_\(time("yyyyMMdd_HHmmss")).mov")
    }

    private static func time(_ pattern: String) -> String {
        let format = DateFormatter()
        format.locale = Locale(identifier: "en_US_POSIX")
        format.dateFormat = pattern
        return format.string(from: Date())
    }

    /// Moves a finished recording to Photos, or to the Files app if Photos is not allowed.
    static func save(_ url: URL) async throws -> SavedClip {
        let clip = SavedClip(name: url.lastPathComponent, place: try await move(url, .video))
        UserDefaults.standard.set(try? JSONEncoder().encode(clip), forKey: lastClipKey)
        return clip
    }

    /// Saves a part of a replay. `write` gets the place to put it. "Delete last" ignores these.
    /// Returns what to tell the user.
    static func saveExtra(_ kind: String, type: PHAssetResourceType, write: (URL) async throws -> Void) async throws -> String {
        let name = "\(kind)_\(time("yyyyMMdd_HHmmss_SSS")).\(type == .photo ? "jpg" : "mov")"
        let url = files.temporaryDirectory.appending(path: name)
        defer { try? files.removeItem(at: url) } // already moved if all went well
        try await write(url)
        return try await move(url, type) == .files ? "Saved in the Files app: \(name)" : "Saved to Photos."
    }

    private static func move(_ url: URL, _ type: PHAssetResourceType) async throws -> SavedClip.Place {
        var log = "status \(PHPhotoLibrary.authorizationStatus(for: .readWrite).rawValue) \(url.lastPathComponent)"
        do { if canUsePhotos { return .photos(try await addToPhotos(url, type)) } } catch { log += " error \(error)" }
        try? (((try? String(contentsOf: fileURL("log.txt"), encoding: .utf8)) ?? "") + log + "\n").write(to: fileURL("log.txt"), atomically: true, encoding: .utf8)
        try files.moveItem(at: url, to: fileURL(url.lastPathComponent))
        return .files
    }

    private static func addToPhotos(_ url: URL, _ type: PHAssetResourceType) async throws -> String {
        let asset = NewAsset()
        try await PHPhotoLibrary.shared().performChanges {
            let options = PHAssetResourceCreationOptions()
            options.shouldMoveFile = true // no second copy, even for a moment
            options.originalFilename = url.lastPathComponent
            let request = PHAssetCreationRequest.forAsset()
            request.addResource(with: type, fileURL: url, options: options)
            asset.id = request.placeholderForCreatedAsset?.localIdentifier
        }
        return asset.id ?? ""
    }

    private static var canUsePhotos: Bool {
        let status = PHPhotoLibrary.authorizationStatus(for: .readWrite)
        return status == .authorized || status == .limited
    }

    private static func fileURL(_ name: String) -> URL { URL.documentsDirectory.appending(path: name) }

    /// The clip saved most recently, or nil if it was deleted, here or in another app.
    static func lastSaved() -> SavedClip? {
        guard let data = UserDefaults.standard.data(forKey: lastClipKey),
              let clip = try? JSONDecoder().decode(SavedClip.self, from: data) else { return nil }
        switch clip.place {
        case .photos(let id): return canUsePhotos && asset(id).count > 0 ? clip : nil
        case .files: return files.fileExists(atPath: fileURL(clip.name).path) ? clip : nil
        }
    }

    private static func asset(_ id: String) -> PHFetchResult<PHAsset> {
        PHAsset.fetchAssets(withLocalIdentifiers: [id], options: nil)
    }

    /// Deletes exactly this clip. For Photos, iOS asks the user first; saying no is an error here.
    static func delete(_ clip: SavedClip) async throws {
        switch clip.place {
        case .photos(let id):
            try await PHPhotoLibrary.shared().performChanges {
                PHAssetChangeRequest.deleteAssets(asset(id))
            }
        case .files:
            try files.removeItem(at: fileURL(clip.name))
        }
        UserDefaults.standard.removeObject(forKey: lastClipKey)
    }

    /// Saves videos left behind because the app died. Never call this while recording.
    /// Returns a message for the user, or nil if there were none.
    static func recoverInterrupted() async -> String? {
        let found = (try? files.contentsOfDirectory(at: recordingFolder, includingPropertiesForKeys: nil)) ?? []
        var recovered = 0
        var damaged = 0
        for url in found where url.pathExtension == "mov" {
            if (try? await AVURLAsset(url: url).load(.isPlayable)) == true {
                if (try? await save(url)) != nil { recovered += 1 }
            } else if (try? files.moveItem(at: url, to: fileURL("Damaged_" + url.lastPathComponent))) != nil {
                damaged += 1
            }
        }
        if recovered > 0 { return "Recovered an interrupted recording." }
        return damaged > 0 ? "An interrupted recording is damaged. It is in the Files app." : nil
    }
}
