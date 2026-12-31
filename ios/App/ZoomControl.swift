import SwiftUI

/// One button for each lens, as in Apple's camera app. The one in use shows the exact zoom.
struct ZoomControl: View {
    @ObservedObject var model: AppModel

    var body: some View {
        let presets = model.zoomPresets
        let active = presets.last { $0 <= model.zoom + 0.001 } ?? presets.first
        if presets.count > 1 || model.zoom != 1 {
            HStack(spacing: 0) {
                ForEach(presets, id: \.self) { preset in
                    Button { model.jump(to: preset) } label: {
                        Text(LensPlan.label(preset == active ? model.zoom : preset))
                            .font(.subheadline.weight(.semibold))
                            .monospacedDigit()
                            .foregroundStyle(preset == active ? .yellow : .white)
                            .frame(width: 52, height: 48)
                            .contentShape(Rectangle())
                    }
                    // Not disabled, because a tap explains why it cannot be used.
                    .opacity(model.zoomRange.contains(preset) ? 1 : 0.35)
                    .accessibilityLabel(preset < 1 ? "Ultrawide lens" : "Main lens")
                    .accessibilityValue(preset == active ? LensPlan.label(model.zoom) : "")
                    .accessibilityAddTraits(preset == active ? .isSelected : [])
                }
            }
            .background(.black.opacity(0.5), in: Capsule())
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
