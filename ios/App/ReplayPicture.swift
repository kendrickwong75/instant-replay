import SwiftUI

/// The replay video. Tap: larger or smaller. One finger sideways: step through frames.
/// Two fingers: zoom and move. The zoom stays while stepping.
struct ReplayPicture: View {
    @ObservedObject var model: AppModel
    @ObservedObject var replay: ReplayModel
    @Binding var isLarge: Bool
    let size: CGSize
    @State private var zoom = Zoom()

    var body: some View {
        LayerView(layer: replay.screen, turnDegrees: replay.turnDegrees)
            .frame(width: size.width, height: size.height)
            .scaleEffect(zoom.scale)
            .offset(x: zoom.x * size.width, y: zoom.y * size.height)
            .frame(width: size.width, height: size.height)
            .clipped()
            .overlay {
                TouchArea(
                    label: "Replay picture", hint: isLarge ? "Shows the split screen" : "Enlarges it",
                    onTap: { isLarge.toggle() },
                    stepper: { DragStepper(position: replay.position, in: 0...max(replay.count - 1, 0)) },
                    onStep: replay.seek, onZoom: { zoom = $0(zoom) })
            }
            .overlay(alignment: .bottomLeading) {
                if zoom.isActive {
                    PictureButton(text: String(format: "%.1f×  ✕", zoom.scale)) { zoom = Zoom() }
                        .accessibilityLabel("Reset zoom")
                }
            }
            .overlay(alignment: .bottomTrailing) {
                Menu {
                    Button("Save this frame as a photo", systemImage: "photo", action: model.saveFrame)
                    Button("Save this replay as a video", systemImage: "video", action: model.saveReplay)
                } label: {
                    PictureLabel(text: model.isSavingReplay ? "Saving…" : "Save")
                }
                .disabled(model.isSavingReplay || replay.error != nil)
                .accessibilityLabel("Save from replay")
            }
    }
}

private struct PictureButton: View {
    let text: String
    let action: () -> Void

    var body: some View { Button(action: action) { PictureLabel(text: text) } }
}

private struct PictureLabel: View {
    let text: String

    var body: some View {
        Text(text)
            .font(.subheadline.weight(.medium))
            .monospacedDigit()
            .foregroundStyle(.white)
            .padding(.horizontal, 10)
            .frame(minHeight: 36)
            .background(.black.opacity(0.55), in: RoundedRectangle(cornerRadius: 8))
            .padding(4)
            .contentShape(Rectangle())
    }
}

/// SwiftUI cannot tell one finger from two, so this uses the older UIKit gestures.
private struct TouchArea: UIViewRepresentable {
    let label: String
    let hint: String
    let onTap: () -> Void
    /// Creates the counter for a new swipe.
    let stepper: () -> DragStepper
    let onStep: (Int) -> Void
    let onZoom: ((Zoom) -> Zoom) -> Void

    func makeUIView(context: Context) -> TouchView { TouchView() }

    func updateUIView(_ view: TouchView, context: Context) {
        view.area = self
        view.accessibilityLabel = label
        view.accessibilityHint = hint
    }

    final class TouchView: UIView, UIGestureRecognizerDelegate {
        var area: TouchArea?
        private var stepper: DragStepper?
        private let clicks = UISelectionFeedbackGenerator()

        init() {
            super.init(frame: .zero)
            isAccessibilityElement = true
            accessibilityTraits = [.image, .button]
            let swipe = UIPanGestureRecognizer(target: self, action: #selector(swiped))
            swipe.maximumNumberOfTouches = 1
            let move = UIPanGestureRecognizer(target: self, action: #selector(moved))
            move.minimumNumberOfTouches = 2
            let gestures = [
                UITapGestureRecognizer(target: self, action: #selector(tapped)), swipe, move,
                UIPinchGestureRecognizer(target: self, action: #selector(pinched)),
            ]
            for gesture in gestures {
                gesture.delegate = self
                addGestureRecognizer(gesture)
            }
        }

        @available(*, unavailable) required init?(coder: NSCoder) { fatalError("not used") }

        override func accessibilityActivate() -> Bool {
            area?.onTap()
            return true
        }

        /// Zooming and moving with two fingers belong together.
        func gestureRecognizer(_ one: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool {
            one.view === other.view && isTwoFingers(one) && isTwoFingers(other)
        }

        private func isTwoFingers(_ gesture: UIGestureRecognizer) -> Bool {
            gesture is UIPinchGestureRecognizer || (gesture as? UIPanGestureRecognizer)?.minimumNumberOfTouches == 2
        }

        @objc private func tapped() { area?.onTap() }

        @objc private func swiped(_ gesture: UIPanGestureRecognizer) {
            if gesture.state == .began { stepper = area?.stepper() }
            guard gesture.state == .changed, let position = stepper?.drag(to: gesture.translation(in: self).x) else { return }
            area?.onStep(position)
            clicks.selectionChanged()
        }

        @objc private func moved(_ gesture: UIPanGestureRecognizer) {
            let move = gesture.translation(in: self)
            gesture.setTranslation(.zero, in: self)
            zoom(by: 1, at: CGPoint(x: bounds.midX, y: bounds.midY), move: move)
        }

        @objc private func pinched(_ gesture: UIPinchGestureRecognizer) {
            // When a finger lifts, the middle jumps to the other one.
            if gesture.state == .changed && gesture.numberOfTouches >= 2 {
                zoom(by: gesture.scale, at: gesture.location(in: self), move: .zero)
            }
            gesture.scale = 1
        }

        private func zoom(by factor: Double, at center: CGPoint, move: CGPoint) {
            guard bounds.width > 0, bounds.height > 0 else { return }
            let size = bounds.size
            area?.onZoom {
                $0.changed(
                    by: factor, centerX: center.x / size.width - 0.5, centerY: center.y / size.height - 0.5,
                    moveX: move.x / size.width, moveY: move.y / size.height)
            }
        }
    }
}
