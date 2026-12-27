import CoreMotion
import SwiftUI

/// Реальный 3D-гироскоп на iOS (CoreMotion) для параллакса карточек и голографического блика.
@MainActor
final class IOSGyroscopeEngine: ObservableObject {
    @Published var pitch: Double = 0
    @Published var roll: Double = 0
    private let manager = CMMotionManager()

    func start() {
        guard manager.isDeviceMotionAvailable, !manager.isDeviceMotionActive else { return }
        manager.deviceMotionUpdateInterval = 1.0 / 60.0
        manager.startDeviceMotionUpdates(to: .main) { [weak self] data, _ in
            guard let self, let att = data?.attitude else { return }
            self.pitch = max(-1.0, min(1.0, att.pitch))
            self.roll = max(-1.0, min(1.0, att.roll))
        }
    }

    func stop() {
        if manager.isDeviceMotionActive {
            manager.stopDeviceMotionUpdates()
        }
    }
}

struct GyroParallaxModifier: ViewModifier {
    @ObservedObject var gyro: IOSGyroscopeEngine
    var enabled: Bool = true
    var intensity: Double = 8.0

    func body(content: Content) -> some View {
        content
            .rotation3DEffect(
                .degrees(enabled ? gyro.pitch * intensity : 0),
                axis: (x: 1, y: 0, z: 0)
            )
            .rotation3DEffect(
                .degrees(enabled ? gyro.roll * intensity : 0),
                axis: (x: 0, y: 1, z: 0)
            )
    }
}

extension View {
    func iosGyroParallax(_ gyro: IOSGyroscopeEngine, enabled: Bool = true, intensity: Double = 8.0) -> some View {
        modifier(GyroParallaxModifier(gyro: gyro, enabled: enabled, intensity: intensity))
    }
}
