import SwiftUI

@main
struct InstantReplayApp: App {
    @StateObject private var model = AppModel()
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            RootView(model: model)
                .preferredColorScheme(.dark)
                .background(GeometryReader { g in Color.clear.onChange(of: g.size, initial: true) { _, s in model.liveTurn = s.width > s.height ? 0 : 90 } })
        }
        .onChange(of: phase, initial: true) { _, phase in
            // .inactive is only a short interruption, such as Control Center. Keep recording.
            if phase == .active { model.simStart() }
            if phase == .background { model.disappear() }
        }
    }
}

struct RootView: View {
    @ObservedObject var model: AppModel

    var body: some View {
        if model.status == .needsPermission {
            VStack(spacing: 20) {
                Text("Instant Replay needs the camera to record video, the microphone to record sound, and Photos to save your videos.")
                    .multilineTextAlignment(.center)
                Button("Continue", action: model.askPermissions).buttonStyle(.borderedProminent)
            }
            .padding(32)
        } else {
            CameraScreen(model: model, replay: model.replay)
        }
    }
}
