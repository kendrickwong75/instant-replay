import SwiftUI

struct CameraScreen: View {
    @ObservedObject var model: AppModel
    @ObservedObject var replay: ReplayModel
    @State private var isAskingToDelete = false

    var body: some View {
        GeometryReader { space in
            let width = Double(space.size.width)
            let height = Double(space.size.height)
            let oneRow = width >= 640 // sideways iPhones and iPads
            let panelHeight = oneRow ? 116.0 : 244.0
            let liveAspect = Int(model.liveTurn) % 180 == 0 ? 16.0 / 9 : 9.0 / 16
            let split = SplitLayout.arrange(
                width: width, height: max(height - panelHeight, 1), liveAspect: liveAspect, replayAspect: replay.aspect)
            let live = replay.isOpen ? split.live : Pane(x: 0, y: 0, width: width, height: height).fit(aspect: liveAspect)

            ZStack {
                LayerView(layer: model.preview).placed(in: live)
                if replay.isOpen {
                    LayerView(layer: replay.screen, turnDegrees: replay.turnDegrees).placed(in: split.replay)
                    Tag("LIVE").position(x: live.x + 28, y: live.y + 16)
                    Tag("REPLAY").position(x: split.replay.x + 36, y: split.replay.y + 16)
                    VStack {
                        Spacer()
                        ReplayPanel(model: model, replay: replay, oneRow: oneRow)
                            .frame(maxWidth: 900)
                            .frame(height: panelHeight)
                    }
                } else {
                    VStack {
                        topBar
                        Spacer()
                        messageBar
                        controls.frame(maxWidth: 480)
                    }
                    .padding(.horizontal, 12)
                }
            }
        }
        .background(Color.black.ignoresSafeArea())
        .statusBarHidden()
        .persistentSystemOverlays(.hidden)
        .alert("Delete the last video?", isPresented: $isAskingToDelete) {
            Button("Delete", role: .destructive, action: model.deleteLastClip)
            Button("Keep", role: .cancel) {}
        } message: {
            Text("\(model.lastClip?.name ?? "It") will be permanently deleted.")
        }
    }

    private var topBar: some View {
        HStack(alignment: .top) {
            if model.isRecording { RecordingInfo(model: model, compact: false) }
            Spacer()
            VStack(alignment: .trailing, spacing: 2) {
                Menu {
                    ForEach(model.menu, id: \.self) { mode in
                        Button(mode.label) { model.choose(mode) }
                    }
                } label: {
                    Text(model.mode?.label ?? "Starting…").font(.headline)
                }
                .disabled(model.status != .ready)
                Text("measured \(Int(model.readings.fps.rounded()))")
                    .font(.caption)
                    .foregroundStyle(model.fpsIsLow ? Color.orange : Color.secondary)
            }
            .padding(8)
            .background(.black.opacity(0.5), in: RoundedRectangle(cornerRadius: 8))
        }
    }

    @ViewBuilder private var messageBar: some View {
        if let message = model.message {
            Text(message)
                .font(.callout)
                .multilineTextAlignment(.center)
                .padding(10)
                .background(.black.opacity(0.6), in: RoundedRectangle(cornerRadius: 8))
                .onTapGesture(perform: model.dismissMessage)
        }
        if model.status == .failed {
            Button("Try again", action: model.appear).buttonStyle(.borderedProminent)
        }
    }

    private var controls: some View {
        VStack(spacing: 14) {
            HStack(spacing: 16) {
                Button { model.changeReplayLength(by: -1) } label: { Image(systemName: "minus").frame(width: 44, height: 44) }
                    .disabled(model.replaySeconds == 1)
                    .accessibilityLabel("Shorter replay")
                Text("Replay \(model.replaySeconds) s").monospacedDigit()
                Button { model.changeReplayLength(by: 1) } label: { Image(systemName: "plus").frame(width: 44, height: 44) }
                    .disabled(model.replaySeconds == 30)
                    .accessibilityLabel("Longer replay")
            }
            .background(.black.opacity(0.5), in: Capsule())

            ZStack {
                HStack {
                    if model.isRecording {
                        PauseButton(model: model)
                    } else if let clip = model.lastClip, model.status == .ready {
                        Button("Delete last") {
                            // For videos in Photos, iOS always asks by itself.
                            if clip.place == .files { isAskingToDelete = true } else { model.deleteLastClip() }
                        }
                        .buttonStyle(.bordered)
                    }
                    Spacer()
                    Button("Replay", action: model.openReplay)
                        .buttonStyle(.borderedProminent)
                        .disabled(model.readings.replayUs == 0)
                }
                RecordButton(model: model, size: 72)
            }
            .padding(.bottom, 8)
        }
    }
}

/// Buttons under the split screen.
private struct ReplayPanel: View {
    @ObservedObject var model: AppModel
    @ObservedObject var replay: ReplayModel
    let oneRow: Bool

    var body: some View {
        VStack(spacing: oneRow ? 4 : 8) {
            if let error = replay.error { Text(error).font(.caption).foregroundStyle(.orange) }
            HStack {
                Text(TimeText.offset(replay.timeFromEndUs)).frame(width: 74, alignment: .leading)
                Slider(
                    value: Binding(get: { Double(replay.position) }, set: { replay.seek(Int($0.rounded())) }),
                    in: 0...Double(max(replay.count - 1, 1)))
                    .accessibilityLabel("Replay position")
                VStack(alignment: .trailing) {
                    Text("\(replay.position + 1)/\(replay.count)")
                    Text("\(replay.stepMs) ms").foregroundStyle(.secondary)
                }
                .font(.caption)
                .frame(width: 74, alignment: .trailing)
            }
            .font(.callout)
            .monospacedDigit()
            if oneRow {
                HStack { recording; Spacer(); stepping; Spacer(); closing }
            } else {
                stepping
                closing
                HStack { recording; Spacer() }
            }
        }
        .padding(.horizontal, 12)
    }

    private var recording: some View {
        HStack(spacing: 10) {
            RecordButton(model: model, size: 52)
            if model.isRecording {
                PauseButton(model: model)
                RecordingInfo(model: model, compact: true)
            }
        }
    }

    private var stepping: some View {
        HStack(spacing: 12) {
            stepButton("backward.frame.fill", "Previous frame", by: -1)
            Button { replay.togglePlay() } label: {
                Image(systemName: replay.isPlaying ? "pause.fill" : "play.fill").frame(width: 44, height: 44)
            }
            .accessibilityLabel(replay.isPlaying ? "Pause replay" : "Play replay")
            stepButton("forward.frame.fill", "Next frame", by: 1)
            Button(replay.speed == 1 ? "1×" : "1/\(Int(1 / replay.speed))×") { replay.nextSpeed() }
                .frame(minWidth: 48, minHeight: 44)
                .accessibilityLabel("Replay speed")
        }
    }

    /// Hold it to keep stepping.
    private func stepButton(_ image: String, _ label: String, by frames: Int) -> some View {
        Button { replay.step(frames) } label: { Image(systemName: image).font(.title2).frame(width: 52, height: 36) }
            .buttonStyle(.bordered)
            .buttonRepeatBehavior(.enabled)
            .accessibilityLabel(label)
    }

    private var closing: some View {
        HStack(spacing: 20) {
            Button("Latest", action: model.openReplay).frame(minHeight: 44)
            Button("Close", action: replay.close).frame(minHeight: 44)
        }
    }
}

private struct RecordButton: View {
    @ObservedObject var model: AppModel
    let size: Double

    var body: some View {
        Button(action: model.recordOrStop) {
            ZStack {
                Circle().stroke(.white, lineWidth: 4)
                RoundedRectangle(cornerRadius: model.isRecording ? 5 : size / 2)
                    .fill(.red)
                    .padding(model.isRecording ? size * 0.3 : 6)
            }
            .frame(width: size, height: size)
        }
        .disabled(!model.isRecording && model.status != .ready)
        .accessibilityLabel(model.isRecording ? "Stop recording" : "Start recording")
    }
}

private struct PauseButton: View {
    @ObservedObject var model: AppModel

    var body: some View {
        let isPaused = model.status == .paused
        Button(action: model.pauseOrResume) {
            Image(systemName: isPaused ? "record.circle" : "pause.fill")
                .font(.title2)
                .foregroundStyle(isPaused ? Color.red : Color.white)
                .frame(width: 52, height: 52)
                .background(Circle().stroke(.white, lineWidth: 2))
        }
        .accessibilityLabel(isPaused ? "Resume recording" : "Pause recording")
    }
}

/// `compact` leaves room for one short warning, so it shows only the most urgent.
private struct RecordingInfo: View {
    @ObservedObject var model: AppModel
    let compact: Bool

    private var warnings: [String] {
        var all: [String] = []
        if model.nearLimit { all.append("Stops in \(TimeText.clock(max(0, model.readings.limitUs - model.readings.recordedUs)))") }
        if model.heat == .hot { all.append("Phone is hot") }
        if !model.hasSound { all.append("No sound") }
        return compact ? Array(all.prefix(1)) : all
    }

    var body: some View {
        let isPaused = model.status == .paused
        VStack(alignment: .leading, spacing: 0) {
            Text("\(isPaused ? "PAUSED" : "REC") \(TimeText.clock(model.readings.recordedUs))")
                .font(.headline)
                .monospacedDigit()
                .foregroundStyle(isPaused ? Color.white : Color.red)
            ForEach(warnings, id: \.self) { Text($0).font(.caption).foregroundStyle(.orange) }
        }
        .lineLimit(1)
        .padding(6)
        .background(.black.opacity(0.5), in: RoundedRectangle(cornerRadius: 8))
    }
}

private struct Tag: View {
    let text: String
    init(_ text: String) { self.text = text }

    var body: some View {
        Text(text).font(.caption2).padding(4).background(.black.opacity(0.5))
    }
}

private extension View {
    func placed(in pane: Pane) -> some View {
        frame(width: pane.width, height: pane.height)
            .position(x: pane.x + pane.width / 2, y: pane.y + pane.height / 2)
    }
}
