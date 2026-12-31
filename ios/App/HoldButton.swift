import SwiftUI

/// Acts once when tapped, and again and again while held. SwiftUI's own repeating button is too slow for this.
struct HoldButton<Label: View>: View {
    let every: Duration
    let action: () -> Void
    @ViewBuilder let label: Label
    @State private var repeating: Task<Void, Never>?
    @State private var didRepeat = false

    var body: some View {
        Button {
            if !didRepeat { action() } // letting go after holding is not another tap
            didRepeat = false
        } label: { label }
        .buttonStyle(Style { isPressed in
            repeating?.cancel()
            repeating = nil
            guard isPressed else { return }
            didRepeat = false
            repeating = Task { @MainActor in
                try? await Task.sleep(for: .milliseconds(400))
                while !Task.isCancelled {
                    didRepeat = true
                    action()
                    try? await Task.sleep(for: every)
                }
            }
        })
        .onDisappear { repeating?.cancel() }
    }

    private struct Style: ButtonStyle {
        @Environment(\.isEnabled) private var isEnabled
        let onPress: (Bool) -> Void

        func makeBody(configuration: Configuration) -> some View {
            configuration.label
                .foregroundStyle(.tint)
                .opacity(!isEnabled ? 0.35 : configuration.isPressed ? 0.6 : 1)
                .onChange(of: configuration.isPressed) { _, isPressed in onPress(isPressed) }
        }
    }
}
