import SwiftUI

/// The zoom from ultrawide to the main lens, as a scale with a mark for each 0.1×.
/// Swipe on it to zoom. The steps are shorter than the marks, because the edge of the screen is close.
/// Tap it to go to 1×, or from there to the ultrawide lens.
struct ZoomScale: View {
    private static let markDistance = 14.0

    @ObservedObject var model: AppModel
    @State private var stepper: DragStepper?

    var body: some View {
        let scale = model.plan.scale
        let mark = min(Int((model.zoom * 10).rounded()), 10)
        if scale.count > 1 || model.zoom != 1 {
            VStack(spacing: 4) {
                Text(LensPlan.label(model.zoom))
                    .font(.subheadline.weight(.semibold))
                    .monospacedDigit()
                    .foregroundStyle(.yellow)
                if scale.count > 1 {
                    HStack(spacing: 0) {
                        ForEach(scale, id: \.self) { each in
                            let isEnd = each == scale.lowerBound || each == scale.upperBound
                            Capsule()
                                .fill(each == mark ? .yellow : .white.opacity(isEnd ? 0.9 : 0.5))
                                .frame(width: each == mark ? 3 : 2, height: each == mark ? 16 : isEnd ? 12 : 8)
                                .frame(width: Self.markDistance, height: 16)
                        }
                    }
                }
            }
            .padding(.horizontal, 14)
            .frame(minWidth: 64, minHeight: 52)
            .background(.black.opacity(0.5), in: RoundedRectangle(cornerRadius: 12))
            .contentShape(Rectangle())
            .onTapGesture { model.setZoom(model.zoom == 1 ? model.plan.zoom(atMark: scale.lowerBound) : 1) }
            .gesture(
                DragGesture(minimumDistance: 6)
                    .onChanged { drag in
                        // Zoomed in further than the scale goes, the first step leads back to 1×.
                        var current = stepper ?? DragStepper(
                            position: model.zoom > 1 ? 11 : mark, in: scale.lowerBound...(model.zoom > 1 ? 11 : 10))
                        if let next = current.drag(to: drag.translation.width), next <= 10 {
                            model.setZoom(model.plan.zoom(atMark: next))
                        }
                        stepper = current
                    }
                    .onEnded { _ in stepper = nil })
            .sensoryFeedback(.selection, trigger: mark)
            .accessibilityElement()
            .accessibilityLabel("Camera zoom")
            .accessibilityValue(LensPlan.label(model.zoom))
            .accessibilityAddTraits(.isButton)
            .accessibilityAdjustableAction { direction in
                let next = mark + (direction == .increment ? 1 : -1)
                if scale.contains(next) { model.setZoom(model.plan.zoom(atMark: next)) }
            }
        }
    }
}

/// Covers the live picture, below the buttons.
struct PinchArea: View {
    @ObservedObject var model: AppModel
    @State private var startZoom: Double?
    @State private var isStopped = false

    var body: some View {
        Color.clear
            .contentShape(Rectangle())
            .gesture(
                MagnifyGesture(minimumScaleDelta: 0.01)
                    .onChanged { pinch in
                        let start = startZoom ?? model.zoom
                        startZoom = start
                        isStopped = !model.pinch(to: start * pinch.magnification)
                    }
                    .onEnded { _ in
                        startZoom = nil
                        isStopped = false
                    })
            .sensoryFeedback(trigger: isStopped) { _, isStopped in isStopped ? .impact(weight: .light) : nil }
            .accessibilityElement()
            .accessibilityLabel("Live picture")
            .accessibilityValue(LensPlan.label(model.zoom))
            .accessibilityAdjustableAction { _ = model.pinch(to: model.zoom * ($0 == .increment ? 1.25 : 0.8)) }
    }
}
