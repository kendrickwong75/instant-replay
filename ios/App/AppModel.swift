import AVFoundation
import Photos
import UIKit

/// Everything the screen shows, and everything it can do.
@MainActor
final class AppModel: ObservableObject {
    enum Status { case needsPermission, starting, ready, recording, paused, saving, failed }
    enum Heat { case ok, hot }

    @Published private(set) var status = Status.starting
    /// The lens in use, and its size and frame rate.
    @Published private(set) var source: Source?
    /// What the user picked in the menu. The ultrawide lens can be slower.
    @Published private(set) var chosen: CameraMode?
    /// 1 is the main lens. Starts there after every launch, as in Apple's camera app.
    @Published private(set) var zoom = 1.0
    @Published private(set) var plan = LensPlan(main: [])
    @Published private(set) var menu: [CameraMode] = []
    @Published private(set) var readings = CameraEngine.Readings()
    @Published private(set) var hasSound = true
    @Published private(set) var heat = Heat.ok
    @Published private(set) var lastClip: SavedClip?
    @Published private(set) var message: String?
    @Published private(set) var replaySeconds: Int
    /// A frame or a part of a replay is being saved.
    @Published private(set) var isSavingReplay = false
    /// Result of that. Stays when the replay is closed.
    @Published private(set) var notice: String?
    private var lensNotice: String?
    /// Measured frame rate and decoding time. Only useful for testing.
    @Published private(set) var showDetails: Bool
    /// Where the controls are when the phone is sideways.
    @Published private(set) var corner: Corner
    /// How far the live picture is turned on screen, clockwise.
    @Published var liveTurn = 90.0

    let replay = ReplayModel()
    let engine = CameraEngine()
    let preview = AVCaptureVideoPreviewLayer()

    private let settings = UserDefaults.standard
    private var camera: AVCaptureDevice?
    private var rotation: AVCaptureDevice.RotationCoordinator?
    private var rotationObserver: NSKeyValueObservation?
    private var didRecover = false
    private var isInBackground = false
    /// The camera is closed or broken, and must be opened again.
    private var needsOpening = true
    private var backgroundTask = UIBackgroundTaskIdentifier.invalid

    var mode: CameraMode? { source?.mode }
    var zoomPresets: [Double] { plan.presets }
    /// Changing the lens can restart the camera, so it has to wait until nothing is being recorded or saved.
    private var canChangeLens: Bool { status == .ready || status == .starting }
    var zoomRange: ClosedRange<Double> { plan.zoomRange(on: source?.lens ?? .main, canChangeLens: canChangeLens) }
    var isRecording: Bool { status == .recording || status == .paused }
    var nearLimit: Bool { isRecording && readings.limitUs - readings.recordedUs < 30_000_000 }
    var fpsIsLow: Bool { mode.map { readings.fps > 0 && readings.fps < Double($0.fps) * 0.9 } ?? false }

    init() {
        let saved = settings.integer(forKey: "replay_seconds")
        replaySeconds = saved == 0 ? 5 : min(max(saved, 1), 30)
        showDetails = settings.bool(forKey: "show_details")
        corner = settings.string(forKey: "corner").flatMap(Corner.init) ?? .bottomRight
        preview.session = engine.session
        engine.setReplaySeconds(replaySeconds)
        engine.onEvent = { [weak self] event in
            MainActor.assumeIsolated { self?.handle(event) }
        }
        NotificationCenter.default.addObserver(
            forName: ProcessInfo.thermalStateDidChangeNotification, object: nil, queue: .main
        ) { [weak self] _ in
            MainActor.assumeIsolated { self?.checkHeat() }
        }
        checkHeat()
    }

    // MARK: Opening and closing

    /// The app became visible.
    func appear() {
        isInBackground = false
        switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .authorized: open()
        default: status = .needsPermission
        }
    }

    /// Asks for everything at once, so no question can interrupt a recording later.
    func askPermissions() {
        let wasAskedBefore = AVCaptureDevice.authorizationStatus(for: .video) != .notDetermined
        Task {
            let camera = await AVCaptureDevice.requestAccess(for: .video)
            _ = await AVCaptureDevice.requestAccess(for: .audio)
            _ = await PHPhotoLibrary.requestAuthorization(for: .readWrite)
            if camera {
                open()
            } else if wasAskedBefore, let url = URL(string: UIApplication.openSettingsURLString) {
                // iOS shows its own question only once. After that, only Settings can change the answer.
                _ = await UIApplication.shared.open(url)
            }
        }
    }

    private func open() {
        guard needsOpening, !isRecording, status != .saving else { return }
        needsOpening = false
        status = .starting
        Task {
            if !didRecover {
                didRecover = true
                message = await ClipLibrary.recoverInterrupted()
            }
            lastClip = ClipLibrary.lastSaved() // it may have been deleted in Photos
            guard !isInBackground else {
                needsOpening = true
                return
            }
            let saved = settings.data(forKey: "mode").flatMap { try? JSONDecoder().decode(CameraMode.self, from: $0) }
            engine.start(preferred: chosen ?? saved, zoom: zoom)
        }
    }

    /// iOS does not let apps use the camera in the background, so save what there is.
    func disappear() {
        isInBackground = true
        needsOpening = true
        replay.close()
        if isRecording || status == .saving, backgroundTask == .invalid {
            // Ask for time to complete the file.
            backgroundTask = UIApplication.shared.beginBackgroundTask { [weak self] in
                MainActor.assumeIsolated { self?.endBackgroundTask() }
            }
        }
        engine.stopRecording(reason: "Stopped: the app was closed or in the background.")
        engine.stop()
    }

    private func endBackgroundTask() {
        guard backgroundTask != .invalid else { return }
        UIApplication.shared.endBackgroundTask(backgroundTask)
        backgroundTask = .invalid
    }

    // MARK: Engine

    private func handle(_ event: CameraEngine.Event) {
        switch event {
        case .ready(let newSource, let newChosen, let newPlan, let newCamera):
            source = newSource
            chosen = newChosen
            plan = newPlan
            menu = newPlan.menu
            if !isRecording && status != .saving { status = .ready }
            followRotation(of: newCamera)
            applyZoom() // the fingers may have moved on
        case .failed(let text):
            message = text
            needsOpening = true
            if !isRecording && status != .saving { status = .failed }
        case .recording(let paused):
            status = paused ? .paused : .recording
            keepScreenOn(true)
        case .readings(let new):
            readings = new
        case .finished(let file, let reason):
            keepScreenOn(false)
            status = .saving
            Task { await save(file, reason: reason) }
        }
    }

    private func save(_ file: URL?, reason: String?) async {
        var texts = [reason]
        if let file {
            do {
                let clip = try await ClipLibrary.save(file)
                lastClip = clip
                texts.append(clip.place == .files ? "Saved in the Files app: \(clip.name)" : "Saved to Photos.")
            } catch {
                texts.append("Could not save the video: \(error.localizedDescription)")
            }
        }
        message = texts.compactMap { $0 }.joined(separator: " ")
        status = .ready
        applyZoom()
        endBackgroundTask()
        // The user may have come back while this was saving.
        if !isInBackground { open() }
    }

    private func keepScreenOn(_ on: Bool) { UIApplication.shared.isIdleTimerDisabled = on }

    private func followRotation(of newCamera: AVCaptureDevice?) {
        guard let device = newCamera, device != camera else { return applyRotation() }
        camera = device
        let coordinator = AVCaptureDevice.RotationCoordinator(device: device, previewLayer: preview)
        rotation = coordinator
        rotationObserver = coordinator.observe(\.videoRotationAngleForHorizonLevelPreview) { [weak self] _, _ in
            guard let self else { return }
            DispatchQueue.main.async { self.applyRotation() }
        }
        applyRotation()
    }

    private func applyRotation() {
        guard let angle = rotation?.videoRotationAngleForHorizonLevelPreview else { return }
        liveTurn = angle
        if let connection = preview.connection, connection.isVideoRotationAngleSupported(angle) {
            connection.videoRotationAngle = angle
        }
    }

    private func checkHeat() {
        let state = ProcessInfo.processInfo.thermalState
        heat = state == .serious || state == .critical ? .hot : .ok
        if state == .critical { engine.stopRecording(reason: "Stopped: the phone is too hot. Let it cool down.") }
    }

    // MARK: Buttons

    func recordOrStop() {
        if isRecording { return engine.stopRecording(reason: nil) }
        guard status == .ready else { return }
        guard ProcessInfo.processInfo.thermalState != .critical else {
            message = "The phone is too hot to record. Let it cool down."
            return
        }
        do {
            message = nil
            hasSound = AVCaptureDevice.authorizationStatus(for: .audio) == .authorized
            engine.startRecording(
                to: try ClipLibrary.newRecordingURL(),
                turnDegrees: Double(rotation?.videoRotationAngleForHorizonLevelCapture ?? 90))
        } catch {
            message = error.localizedDescription
        }
    }

    func pauseOrResume() { engine.setPaused(status == .recording) }

    func choose(_ newMode: CameraMode) {
        guard status == .ready else { return }
        // The menu was tapped last, so it wins over the lens. Also if this mode is already chosen, but replaced.
        if zoom < 1 && plan.isMainLensOnly(newMode) { zoom = 1 }
        settings.set(try? JSONEncoder().encode(newMode), forKey: "mode")
        chosen = newMode
        applyZoom()
    }

    /// For a tap on a lens. It may replace the chosen mode, and says so.
    func jump(to preset: Double) {
        guard zoomRange.contains(preset) else {
            if isRecording { show("Stop recording to change the lens.") }
            return
        }
        zoom = preset
        applyZoom()
        if preset < 1, let source, let chosen {
            let used = plan.source(for: chosen, zoom: preset, current: source.lens).mode
            if let text = LensPlan.notice(chosen: chosen, used: used) { show(text) }
        }
    }

    /// For moving fingers. Never replaces the chosen mode, because that is easy to do by accident.
    /// Returns false if the zoom had to stop at the main lens.
    func pinch(to wanted: Double) -> Bool {
        let range = zoomRange
        let needsTap = zoom >= 1 && source?.lens != .both && chosen.map(plan.isMainLensOnly) == true
        let lowest = needsTap ? max(1, range.lowerBound) : range.lowerBound
        zoom = min(max(wanted, lowest), range.upperBound)
        applyZoom()
        return !(lowest == 1 && wanted < 1 && plan.presets.count > 1)
    }

    /// The ultrawide lens uses another mode than the chosen one.
    var isReplaced: Bool {
        guard let mode, let chosen else { return false }
        return !mode.looksLike(chosen)
    }

    private func show(_ text: String) {
        lensNotice = text
        notice = text
    }

    /// Changes the lens if this zoom needs another one.
    private func applyZoom() {
        // While the camera restarts, `ready` calls this again.
        guard let source, let chosen, !needsOpening, status != .starting else { return }
        let best = canChangeLens ? plan.source(for: chosen, zoom: zoom, current: source.lens) : source
        if best == source {
            engine.setZoom(factor: plan.factor(zoom: zoom, on: source.lens))
        } else {
            if notice == lensNotice { notice = nil } // it is about the lens used until now
            status = .starting
            engine.change(to: best, chosen: chosen, zoom: zoom)
        }
    }

    func changeReplayLength(by seconds: Int) {
        let range = ReplayBuffer<Any>.secondsRange
        replaySeconds = min(max(replaySeconds + seconds, range.lowerBound), range.upperBound)
        settings.set(replaySeconds, forKey: "replay_seconds")
        engine.setReplaySeconds(replaySeconds)
    }

    func openReplay() {
        engine.snapshot { [weak self] clip, turn in
            MainActor.assumeIsolated {
                guard let self, !self.isInBackground else { return }
                self.replay.open(clip, turnDegrees: self.liveTurn, fileTurn: turn)
            }
        }
    }

    /// Also clears the replay, which can still hold the end of that video.
    func deleteLastClip() {
        guard let clip = lastClip, !isRecording else { return }
        Task {
            do {
                try await ClipLibrary.delete(clip)
                replay.close()
                engine.clearReplay()
                message = "Deleted the last video."
            } catch {
                let answeredNo = (error as? PHPhotosError)?.code == .userCancelled
                message = answeredNo ? nil : "Could not delete the last video."
            }
            lastClip = ClipLibrary.lastSaved()
        }
    }

    func simStart() { needsOpening = false; status = .starting; lastClip = nil; engine.simStart() }
    func dismissMessage() { message = nil }
    func dismissNotice() { notice = nil }

    func toggleDetails() {
        showDetails.toggle()
        settings.set(showDetails, forKey: "show_details")
    }

    func moveControls(to newCorner: Corner) {
        corner = newCorner
        settings.set(newCorner.rawValue, forKey: "corner")
    }

    /// Saves the frame on screen at full resolution, also if the replay is zoomed in.
    func saveFrame() {
        guard let image = replay.shownImage else { return }
        let turn = replay.fileTurn
        saveExtra("Frame", type: .photo) { try await ReplayExporter.write(image, turnDegrees: turn, to: $0) }
    }

    func saveReplay() {
        guard let clip = replay.clip else { return }
        let turn = replay.fileTurn
        saveExtra("Clip", type: .video) { try await ReplayExporter.write(clip, turnDegrees: turn, to: $0) }
    }

    private func saveExtra(_ kind: String, type: PHAssetResourceType, write: @escaping (URL) async throws -> Void) {
        guard !isSavingReplay else { return }
        isSavingReplay = true
        notice = nil
        // Ask for time to complete it if the user leaves the app.
        let task = UIApplication.shared.beginBackgroundTask()
        Task {
            do {
                notice = try await ClipLibrary.saveExtra(kind, type: type, write: write)
            } catch {
                notice = "Could not save: \(error.localizedDescription)"
            }
            isSavingReplay = false
            UIApplication.shared.endBackgroundTask(task)
        }
    }
}
