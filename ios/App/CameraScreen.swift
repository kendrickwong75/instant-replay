import SwiftUI

struct CameraScreen: View {
    private static let sideButtonsWidth = 88.0
    private static let sliderHeight = 44.0
    private static let largePanelHeight = 116.0

    @ObservedObject var model: AppModel
    @ObservedObject var replay: ReplayModel
    @State private var isLarge = false

    var body: some View {
        GeometryReader { space in
            let width = Double(space.size.width)
            let height = Double(space.size.height)
            let isSideways = width > height
            let oneRow = width >= 640 // sideways iPhones and iPads
            let panelHeight = oneRow ? 116.0 : 244.0
            let liveAspect = Int(model.liveTurn) % 180 == 0 ? 16.0 / 9 : 9.0 / 16
            let split = isLarge
                ? SplitLayout.enlarge(
                    width: width - (isSideways ? Self.sideButtonsWidth : 0),
                    height: max(height - (isSideways ? Self.sliderHeight : Self.largePanelHeight), 1),
                    liveAspect: liveAspect, replayAspect: replay.aspect)
                : SplitLayout.arrange(
                    width: width, height: max(height - panelHeight, 1), liveAspect: liveAspect, replayAspect: replay.aspect)
            let live = replay.isOpen ? split.live : Pane(x: 0, y: 0, width: width, height: height).fit(aspect: liveAspect)

            ZStack {
                // On top of a large replay.
                LayerView(layer: model.preview).placed(in: live).zIndex(1)
                if replay.isOpen {
                    ReplayPicture(
                        model: model, replay: replay, isLarge: $isLarge,
                        size: CGSize(width: split.replay.width, height: split.replay.height))
                        .placed(in: split.replay)
                    Tag("LIVE").position(x: live.x + 20, y: live.y + 10).zIndex(2)
                    if !isLarge { Tag("REPLAY").position(x: split.replay.x + 28, y: split.replay.y + 10) }
                    Group {
                        if isLarge {
                            LargeReplayControls(
                                model: model, replay: replay, isSideways: isSideways, sideButtonsWidth: Self.sideButtonsWidth,
                                sliderHeight: Self.sliderHeight, panelHeight: Self.largePanelHeight)
                        } else {
                            ReplayPanel(model: model, replay: replay, oneRow: oneRow)
                                .frame(maxWidth: 900)
                                .frame(height: panelHeight)
                                .frame(maxHeight: .infinity, alignment: .bottom)
                        }
                    }
                    .zIndex(2)
                } else if isSideways {
                    PinchArea(model: model).zIndex(1.5)
                    CornerControls(model: model) { MessageBar(model: model) }.zIndex(2)
                    VStack(alignment: .trailing, spacing: 8) {
                        // The menu stays in the corner itself.
                        if model.corner == .topRight { ZoomScale(model: model) }
                        ModeMenu(model: model)
                        if model.corner != .topRight { ZoomScale(model: model) }
                    }
                    .padding(12)
                    .frame(maxWidth: .infinity, maxHeight: .infinity,
                           alignment: model.corner == .topRight ? .bottomTrailing : .topTrailing)
                    .zIndex(2)
                } else {
                    PinchArea(model: model).zIndex(1.5)
                    VStack {
                        HStack(alignment: .top) {
                            if model.isRecording { RecordingInfo(model: model, compact: false) }
                            Spacer()
                            VStack(alignment: .trailing, spacing: 8) {
                                ModeMenu(model: model)
                                ZoomScale(model: model)
                            }
                        }
                        Spacer()
                        MessageBar(model: model)
                        uprightControls.frame(maxWidth: 480)
                    }
                    .padding(.horizontal, 12)
                    .zIndex(2)
                }
                if let notice = model.notice {
                    // Keeps clear of the menu, whose text may just have changed, and of the controls.
                    let isLow = !replay.isOpen && isSideways && model.corner.isTop
                    Notice(text: notice, onDone: model.dismissNotice)
                        .frame(maxWidth: 340)
                        .padding(.top, replay.isOpen || isSideways ? 0 : 116)
                        .frame(maxHeight: .infinity, alignment: isLow ? .center : .top)
                        .zIndex(3)
                }
            }
        }
        .background(Color.black.ignoresSafeArea())
        .statusBarHidden()
        .persistentSystemOverlays(.hidden)
        .onChange(of: replay.isOpen) { isLarge = false }
    }

    /// Used when the phone is upright. Sideways, see CornerControls.
    private var uprightControls: some View {
        VStack(spacing: 14) {
            ReplayLengthControl(model: model)
            ZStack {
                HStack {
                    PauseOrDeleteButton(model: model)
                    Spacer()
                    OpenReplayButton(model: model)
                }
                RecordButton(model: model, size: 72)
            }
            .padding(.bottom, 8)
        }
    }
}

private struct ModeMenu: View {
    @ObservedObject var model: AppModel

    var body: some View {
        VStack(alignment: .trailing, spacing: 2) {
            Menu {
                ForEach(model.menu, id: \.self) { mode in
                    Button { model.choose(mode) } label: {
                        let text = mode.label + (model.plan.isMainLensOnly(mode) ? " (1× only)" : "")
                        if mode == model.chosen { Label(text, systemImage: "checkmark") } else { Text(text) }
                    }
                }
                Divider()
                Toggle("Show technical details", isOn: Binding(get: { model.showDetails }, set: { _ in model.toggleDetails() }))
            } label: {
                Text((model.mode?.label ?? "Starting…") + (model.status == .ready ? "  ▾" : ""))
                    .font(.headline)
                    .foregroundStyle(model.isReplaced ? AnyShapeStyle(.orange) : AnyShapeStyle(.tint))
            }
            .disabled(model.status != .ready)
            let fps = Int(model.readings.fps.rounded())
            if model.fpsIsLow {
                Text("Only \(fps) fps").font(.caption).foregroundStyle(.orange)
            } else if model.showDetails {
                Text("measured \(fps)").font(.caption).foregroundStyle(.secondary)
            }
        }
        .padding(8)
        .background(.black.opacity(0.5), in: RoundedRectangle(cornerRadius: 8))
    }
}

private struct MessageBar: View {
    @ObservedObject var model: AppModel

    var body: some View {
        VStack {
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
    }
}

/// Shows the result of saving for a few seconds.
private struct Notice: View {
    let text: String
    let onDone: () -> Void

    var body: some View {
        Text(text)
            .font(.footnote)
            .multilineTextAlignment(.center)
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .background(.black.opacity(0.8), in: RoundedRectangle(cornerRadius: 8))
            .padding(12)
            .task(id: text) {
                try? await Task.sleep(for: .seconds(4))
                if !Task.isCancelled { onDone() }
            }
    }
}

/// Tap or hold − and +, or swipe sideways on the text between them.
struct ReplayLengthControl: View {
    @ObservedObject var model: AppModel
    @State private var stepper: DragStepper?

    var body: some View {
        let range = ReplayBuffer<Any>.secondsRange
        HStack(spacing: 0) {
            button("minus", "Shorter replay", by: -1).disabled(model.replaySeconds == range.lowerBound)
            Text("Replay \(model.replaySeconds) s")
                .monospacedDigit()
                .frame(minWidth: 104, minHeight: 48)
                .contentShape(Rectangle())
                .gesture(
                    DragGesture(minimumDistance: 8)
                        .onChanged { drag in
                            var current = stepper ?? DragStepper(position: model.replaySeconds, in: range)
                            if let seconds = current.drag(to: drag.translation.width) {
                                model.changeReplayLength(by: seconds - model.replaySeconds)
                            }
                            stepper = current
                        }
                        .onEnded { _ in stepper = nil })
            button("plus", "Longer replay", by: 1).disabled(model.replaySeconds == range.upperBound)
        }
        .background(.black.opacity(0.5), in: Capsule())
        .sensoryFeedback(.selection, trigger: model.replaySeconds)
    }

    private func button(_ image: String, _ label: String, by seconds: Int) -> some View {
        HoldButton(every: .milliseconds(100)) { model.changeReplayLength(by: seconds) } label: {
            Image(systemName: image).frame(width: 56, height: 48).contentShape(Rectangle())
        }
        .accessibilityLabel(label)
    }
}

struct OpenReplayButton: View {
    @ObservedObject var model: AppModel

    var body: some View {
        Button("Replay", action: model.openReplay)
            .buttonStyle(.borderedProminent)
            .disabled(model.readings.replayUs == 0)
    }
}

struct PauseOrDeleteButton: View {
    @ObservedObject var model: AppModel
    @State private var isAskingToDelete = false

    var body: some View {
        if model.isRecording {
            PauseButton(model: model)
        } else if let clip = model.lastClip, model.status == .ready {
            Button("Delete last") {
                // For videos in Photos, iOS always asks by itself.
                if clip.place == .files { isAskingToDelete = true } else { model.deleteLastClip() }
            }
            .buttonStyle(.bordered)
            .alert("Delete the last video?", isPresented: $isAskingToDelete) {
                Button("Delete", role: .destructive, action: model.deleteLastClip)
                Button("Keep", role: .cancel) {}
            } message: {
                Text("\(clip.name) will be permanently deleted.")
            }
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
            PositionRow(model: model, replay: replay)
            if oneRow {
                HStack { recording; Spacer(); stepping; Spacer(); CloseButton(replay: replay) }
            } else {
                stepping
                CloseButton(replay: replay)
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
            StepButton(replay: replay, frames: -1)
            PlayButton(replay: replay)
            StepButton(replay: replay, frames: 1)
            Button(replay.speed == 1 ? "1×" : "1/\(Int(1 / replay.speed))×") { replay.nextSpeed() }
                .frame(minWidth: 48, minHeight: 44)
                .accessibilityLabel("Replay speed")
        }
    }
}

/// Only the most important buttons, so the picture gets the space. A tap on the picture shows all of them.
private struct LargeReplayControls: View {
    @ObservedObject var model: AppModel
    @ObservedObject var replay: ReplayModel
    let isSideways: Bool
    let sideButtonsWidth: Double
    let sliderHeight: Double
    let panelHeight: Double

    var body: some View {
        ZStack {
            if model.isRecording {
                RecordingInfo(model: model, compact: true)
                    .padding(4)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            }
            if isSideways {
                PositionRow(model: model, replay: replay)
                    .padding(.horizontal, 12)
                    .frame(height: sliderHeight)
                    .padding(.trailing, sideButtonsWidth)
                    .frame(maxHeight: .infinity, alignment: .bottom)
                VStack(spacing: 0) { buttons }
                    .frame(width: sideButtonsWidth)
                    .frame(maxWidth: .infinity, alignment: .trailing)
            } else {
                VStack(spacing: 4) {
                    PositionRow(model: model, replay: replay)
                    HStack(spacing: 0) { buttons }
                }
                .padding(.horizontal, 12)
                .frame(maxWidth: 600)
                .frame(height: panelHeight)
                .frame(maxHeight: .infinity, alignment: .bottom)
            }
        }
    }

    @ViewBuilder private var buttons: some View {
        Group {
            RecordButton(model: model, size: 52)
            StepButton(replay: replay, frames: -1)
            PlayButton(replay: replay)
            StepButton(replay: replay, frames: 1)
            CloseButton(replay: replay, isNarrow: true)
        }
        .frame(maxWidth: isSideways ? nil : .infinity, maxHeight: isSideways ? .infinity : nil)
    }
}

/// Frame position. Drag the slider for large jumps.
private struct PositionRow: View {
    @ObservedObject var model: AppModel
    @ObservedObject var replay: ReplayModel

    var body: some View {
        if let error = replay.error {
            Text(error).font(.caption).foregroundStyle(.orange)
        } else {
            HStack {
                Text(TimeText.offset(replay.timeFromEndUs)).frame(width: 74, alignment: .leading)
                Slider(
                    value: Binding(get: { Double(replay.position) }, set: { replay.seek(Int($0.rounded())) }),
                    in: 0...Double(max(replay.count - 1, 1)))
                    .accessibilityLabel("Replay position")
                VStack(alignment: .trailing) {
                    Text("\(replay.position + 1)/\(replay.count)")
                    if model.showDetails { Text("\(replay.stepMs) ms").foregroundStyle(.secondary) }
                }
                .font(.caption)
                .frame(width: 74, alignment: .trailing)
            }
            .font(.callout)
            .monospacedDigit()
        }
    }
}

/// Hold it to keep stepping.
private struct StepButton: View {
    @ObservedObject var replay: ReplayModel
    let frames: Int

    var body: some View {
        HoldButton(every: .milliseconds(70)) { replay.step(frames) } label: {
            Image(systemName: frames < 0 ? "backward.frame.fill" : "forward.frame.fill")
                .font(.title2)
                .frame(width: 68, height: 50)
                .background(.white.opacity(0.18), in: RoundedRectangle(cornerRadius: 12))
        }
        .accessibilityLabel(frames < 0 ? "Previous frame" : "Next frame")
    }
}

private struct PlayButton: View {
    @ObservedObject var replay: ReplayModel

    var body: some View {
        Button { replay.togglePlay() } label: {
            Image(systemName: replay.isPlaying ? "pause.fill" : "play.fill")
                .font(.title2)
                .frame(width: 48, height: 48)
                .contentShape(Rectangle())
        }
        .accessibilityLabel(replay.isPlaying ? "Pause replay" : "Play replay")
    }
}

private struct CloseButton: View {
    @ObservedObject var replay: ReplayModel
    /// Puts the text on two lines.
    var isNarrow = false

    var body: some View {
        Button(action: replay.close) {
            Text(isNarrow ? "Close\nReplay" : "Close Replay")
                .font(isNarrow ? .subheadline : .body)
                .multilineTextAlignment(.center)
                .fixedSize()
                .frame(minHeight: 44)
                .contentShape(Rectangle())
        }
        .accessibilityLabel("Close replay")
    }
}

struct RecordButton: View {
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
struct RecordingInfo: View {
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
