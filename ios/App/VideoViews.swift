import AVFoundation
import SwiftUI

/// Shows one layer in a SwiftUI screen and turns it clockwise around its center.
struct LayerView: UIViewRepresentable {
    final class Host: UIView {
        var content: CALayer?
        var turnDegrees = 0.0

        override func layoutSubviews() {
            super.layoutSubviews()
            guard let content else { return }
            CATransaction.begin()
            CATransaction.setDisableActions(true) // no sliding animation
            let sideways = Int(turnDegrees) % 180 != 0
            content.setAffineTransform(.identity)
            content.bounds = CGRect(
                x: 0, y: 0, width: sideways ? bounds.height : bounds.width, height: sideways ? bounds.width : bounds.height)
            content.position = CGPoint(x: bounds.midX, y: bounds.midY)
            content.setAffineTransform(CGAffineTransform(rotationAngle: turnDegrees * .pi / 180))
            CATransaction.commit()
        }
    }

    let layer: CALayer
    var turnDegrees = 0.0

    func makeUIView(context: Context) -> Host {
        let host = Host()
        host.backgroundColor = .black
        host.content = layer
        host.layer.addSublayer(layer)
        return host
    }

    func updateUIView(_ host: Host, context: Context) {
        host.turnDegrees = turnDegrees
        host.setNeedsLayout()
    }
}
