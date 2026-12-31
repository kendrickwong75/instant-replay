import SwiftUI

/// The main controls for a phone held sideways, together in one corner for one-handed use.
/// Dragging the record button moves them all. On release they snap to the nearest corner.
struct CornerControls<Message: View>: View {
    private static var edge: Double { 12 }
    private static var recordSize: Double { 72 }

    @ObservedObject var model: AppModel
    @ViewBuilder let message: Message
    @State private var moved = CGSize.zero
    /// Also becomes false if iOS interrupts the drag.
    @GestureState private var isDragging = false

    var body: some View {
        GeometryReader { space in
            let corner = model.corner
            ZStack {
                if isDragging {
                    ForEach(Corner.allCases, id: \.self) {
                        Circle().stroke(.white.opacity(0.6), lineWidth: 2)
                            .frame(width: Self.recordSize, height: Self.recordSize)
                            .placed(at: $0.alignment)
                    }
                }
                // Shown in the corners that the controls and the menu leave free.
                if model.isRecording {
                    RecordingInfo(model: model, compact: false).placed(at: corner == .topLeft ? .bottomLeading : .topLeading)
                }
                message.frame(maxWidth: 300).placed(at: corner.isLeft ? .bottomTrailing : .bottomLeading)

                VStack(alignment: corner.isLeft ? .leading : .trailing, spacing: 12) {
                    if !corner.isTop { zoomAndLength }
                    HStack(spacing: 12) {
                        if corner.isLeft {
                            record(in: space.size)
                            OpenReplayButton(model: model)
                            PauseOrDeleteButton(model: model)
                        } else {
                            PauseOrDeleteButton(model: model)
                            OpenReplayButton(model: model)
                            record(in: space.size)
                        }
                    }
                    if corner.isTop { zoomAndLength }
                }
                .placed(at: corner.alignment)
                .offset(moved)
            }
            .padding(Self.edge)
        }
    }

    private var zoomAndLength: some View {
        HStack(spacing: 12) {
            if !model.corner.isLeft { ZoomControl(model: model) }
            ReplayLengthControl(model: model)
            if model.corner.isLeft { ZoomControl(model: model) }
        }
    }

    private func record(in size: CGSize) -> some View {
        RecordButton(model: model, size: Self.recordSize)
            .highPriorityGesture(
                DragGesture(minimumDistance: 12, coordinateSpace: .global)
                    .updating($isDragging) { _, isDragging, _ in isDragging = true }
                    .onChanged { moved = $0.translation })
            .onChange(of: isDragging) { _, isDragging in
                if !isDragging { snap(in: size) }
            }
            .accessibilityActions {
                ForEach(Corner.allCases.filter { $0 != model.corner }, id: \.self) { corner in
                    Button("Move to \(corner.rawValue)") { model.moveControls(to: corner) }
                }
            }
    }

    private func snap(in size: CGSize) {
        let inset = Self.edge + Self.recordSize / 2
        let home = model.corner.home(width: size.width, height: size.height, inset: inset)
        let target = Corner.nearest(
            x: home.x + moved.width, y: home.y + moved.height, width: size.width, height: size.height, inset: inset)
        withAnimation(.spring(duration: 0.3)) {
            model.moveControls(to: target)
            moved = .zero
        }
    }
}

private extension Corner {
    var alignment: Alignment {
        switch self {
        case .bottomRight: .bottomTrailing
        case .bottomLeft: .bottomLeading
        case .topLeft: .topLeading
        case .topRight: .topTrailing
        }
    }
}

private extension View {
    func placed(at alignment: Alignment) -> some View {
        frame(maxWidth: .infinity, maxHeight: .infinity, alignment: alignment)
    }
}
