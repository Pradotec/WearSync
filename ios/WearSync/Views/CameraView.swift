import AVFoundation
import SwiftUI

struct CameraView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.openURL) private var openURL

    var body: some View {
        let camera = model.camera
        ZStack {
            Color.black.ignoresSafeArea()
            if camera.isRunning { CameraPreview(session: camera.engine.session).ignoresSafeArea().accessibilityHidden(true) }
            if let countdown = camera.countdown {
                Text(countdown, format: .number).font(.system(size: 140, weight: .bold, design: .rounded)).shadow(radius: 8)
            }
            VStack(spacing: 16) {
                HStack {
                    Button("Close", systemImage: "xmark") { camera.dismiss() }
                    Spacer()
                    Button("Switch camera", systemImage: "arrow.triangle.2.circlepath.camera") { camera.switchCamera() }
                        .disabled(!camera.isRunning)
                }
                .labelStyle(.iconOnly)
                .buttonStyle(.bordered)
                .buttonBorderShape(.circle)
                .controlSize(.large)
                Spacer()
                if let problem = camera.problem {
                    Text(explanation(problem)).multilineTextAlignment(.center)
                    if problem != .missing {
                        Button("Allow in Settings") {
                            if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
                        }
                        .buttonStyle(.borderedProminent)
                    }
                } else {
                    Text("Take the photo from your watch.").font(.headline).shadow(radius: 4)
                }
            }
            .padding()
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .background { camera.dismiss() }
        }
    }

    private func explanation(_ problem: CameraModel.Problem) -> LocalizedStringKey {
        switch problem {
        case .camera: "WearSync has no access to the camera."
        case .photos: "WearSync may not add photos to your library, so photos cannot be saved."
        case .missing: "This device has no camera that WearSync can use."
        }
    }
}

private struct CameraPreview: UIViewRepresentable {
    let session: AVCaptureSession

    func makeUIView(context: Context) -> PreviewView {
        let view = PreviewView()
        view.preview?.session = session
        view.preview?.videoGravity = .resizeAspectFill
        return view
    }

    func updateUIView(_ view: PreviewView, context: Context) {}

    final class PreviewView: UIView {
        override static var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
        var preview: AVCaptureVideoPreviewLayer? { layer as? AVCaptureVideoPreviewLayer }

        override func layoutSubviews() {
            super.layoutSubviews()
            let angle: CGFloat = switch window?.windowScene?.interfaceOrientation {
            case .landscapeRight: 0
            case .landscapeLeft: 180
            case .portraitUpsideDown: 270
            default: 90
            }
            if let connection = preview?.connection, connection.isVideoRotationAngleSupported(angle) { connection.videoRotationAngle = angle }
        }
    }
}
