@preconcurrency import AVFoundation
import CoreImage
import ImageIO
import Photos

/// Runs the capture session on its own queue, which alone touches the mutable state.
final class CameraEngine: NSObject, @unchecked Sendable {
    let session = AVCaptureSession()

    private let queue = DispatchQueue(label: "com.pradotec.wearsync.camera")
    private let photos = AVCapturePhotoOutput()
    private let video = AVCaptureVideoDataOutput()
    private let images = CIContext()
    private let onFrame: @Sendable (Data) -> Void
    private var rotation: AVCaptureDevice.RotationCoordinator?
    private var wantsFrame = false
    private var pending: CheckedContinuation<Data?, Never>?

    /// Small and rough, so that several fit in a second of Bluetooth.
    private static let frameSide: CGFloat = 200
    private static let frameQuality = 0.35

    /// `onFrame` gets one JPEG after each `requestFrame`, on any thread.
    init(onFrame: @escaping @Sendable (Data) -> Void) {
        self.onFrame = onFrame
        super.init()
    }

    /// False when there is no such camera, as in the simulator.
    func start(front: Bool) async -> Bool {
        await withCheckedContinuation { done in
            queue.async {
                let ready = self.configure(front: front)
                if ready, !self.session.isRunning { self.session.startRunning() }
                done.resume(returning: ready && self.session.isRunning)
            }
        }
    }

    func stop() {
        queue.async {
            self.wantsFrame = false
            self.finishPhoto(nil)
            if self.session.isRunning { self.session.stopRunning() }
        }
    }

    func requestFrame() {
        queue.async { self.wantsFrame = true }
    }

    /// Nil when the photo could not be taken.
    func takePhoto() async -> Data? {
        await withCheckedContinuation { done in
            queue.async {
                guard self.session.isRunning, self.pending == nil, let connection = self.photos.connection(with: .video) else {
                    return done.resume(returning: nil)
                }
                self.pending = done
                self.level(connection)
                self.photos.capturePhoto(with: AVCapturePhotoSettings(), delegate: self)
            }
        }
    }

    /// Adds to the photo library, which WearSync cannot read.
    static func save(_ photo: Data) async -> Bool {
        do {
            try await PHPhotoLibrary.shared().performChanges {
                PHAssetCreationRequest.forAsset().addResource(with: .photo, data: photo, options: nil)
            }
            return true
        } catch {
            return false
        }
    }

    private func configure(front: Bool) -> Bool {
        let position: AVCaptureDevice.Position = front ? .front : .back
        if let current = session.inputs.first as? AVCaptureDeviceInput, current.device.position == position { return true }
        guard let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: position),
              let input = try? AVCaptureDeviceInput(device: device)
        else { return false }
        session.beginConfiguration()
        defer { session.commitConfiguration() }
        session.sessionPreset = .photo
        session.inputs.forEach(session.removeInput)
        guard session.canAddInput(input) else { return false }
        session.addInput(input)
        if session.outputs.isEmpty {
            guard session.canAddOutput(photos), session.canAddOutput(video) else { return false }
            session.addOutput(photos)
            session.addOutput(video)
            video.alwaysDiscardsLateVideoFrames = true
            video.setSampleBufferDelegate(self, queue: queue)
        }
        rotation = AVCaptureDevice.RotationCoordinator(device: device, previewLayer: nil)
        return true
    }

    /// Turns pictures the way the iPhone is held.
    private func level(_ connection: AVCaptureConnection) {
        guard let angle = rotation?.videoRotationAngleForHorizonLevelCapture else { return }
        if connection.videoRotationAngle != angle, connection.isVideoRotationAngleSupported(angle) { connection.videoRotationAngle = angle }
    }

    private func finishPhoto(_ data: Data?) {
        pending?.resume(returning: data)
        pending = nil
    }
}

extension CameraEngine: AVCaptureVideoDataOutputSampleBufferDelegate {
    func captureOutput(_ output: AVCaptureOutput, didOutput sampleBuffer: CMSampleBuffer, from connection: AVCaptureConnection) {
        guard wantsFrame, let pixels = sampleBuffer.imageBuffer else { return }
        level(connection)
        let image = CIImage(cvPixelBuffer: pixels)
        let scale = Self.frameSide / max(image.extent.width, image.extent.height)
        let small = image.transformed(by: CGAffineTransform(scaleX: scale, y: scale))
        let quality = CIImageRepresentationOption(rawValue: kCGImageDestinationLossyCompressionQuality as String)
        guard let jpeg = images.jpegRepresentation(of: small, colorSpace: CGColorSpaceCreateDeviceRGB(), options: [quality: Self.frameQuality])
        else { return }
        wantsFrame = false
        onFrame(jpeg)
    }
}

extension CameraEngine: AVCapturePhotoCaptureDelegate {
    func photoOutput(_ output: AVCapturePhotoOutput, didFinishProcessingPhoto photo: AVCapturePhoto, error: Error?) {
        let data = error == nil ? photo.fileDataRepresentation() : nil
        queue.async { self.finishPhoto(data) }
    }
}
