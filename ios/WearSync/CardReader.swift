import AVFoundation
import SwiftUI
import Vision
import VisionKit
import WearSyncCore

/// What was read from a code.
struct ScannedCode: Equatable, Sendable {
    var format: PassCard.Format
    var value: String

    init?(_ code: VNBarcodeObservation) {
        guard let value = code.payloadStringValue, let format = Self.formats[code.symbology] else { return nil }
        (self.format, self.value) = (format, value)
        // Without its check digit, or in lower case: better refused than drawn wrong.
        guard PassCard(name: "", format: format, value: value).isValid else { return nil }
    }

    static let formats: [VNBarcodeSymbology: PassCard.Format] = [
        .qr: .qr, .aztec: .aztec, .pdf417: .pdf417, .dataMatrix: .dataMatrix, .code128: .code128, .ean13: .ean13, .ean8: .ean8,
        .code39: .code39, .itf14: .itf, .i2of5: .itf,
    ]

    private nonisolated static func detect(in image: Data, revision: Int) throws -> ScannedCode? {
        let request = VNDetectBarcodesRequest()
        request.revision = revision
        request.symbologies = try request.supportedSymbologies().filter { formats[$0] != nil }
        try VNImageRequestHandler(data: image).perform([request])
        return request.results?.lazy.compactMap(ScannedCode.init).first
    }

    /// The first code of a picture, such as the screenshot of a ticket. Read on the iPhone.
    nonisolated static func read(_ image: Data) async throws -> ScannedCode? {
        try await Task.detached {
            #if targetEnvironment(simulator)
            // The latest detectors find nothing there: older ones do the job for the tests.
            for revision in VNDetectBarcodesRequest.supportedRevisions.reversed() {
                if let code = try? detect(in: image, revision: revision) { return code }
            }
            #endif
            return try detect(in: image, revision: VNDetectBarcodesRequest.currentRevision)
        }.value
    }
}

/// Opens the scanner once iOS lets the camera be used: before that, it would stay black.
struct ScanButton: View {
    @Binding var isScanning: Bool
    let systemImage: String
    @Environment(\.openURL) private var openURL
    @State private var isRefused = false

    var body: some View {
        Button("Scan with the camera", systemImage: systemImage) {
            Task {
                if await AVCaptureDevice.requestAccess(for: .video) { isScanning = true } else { isRefused = true }
            }
        }
        .alert("WearSync has no access to the camera.", isPresented: $isRefused) {
            Button("Open Settings") { if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) } }
            Button("Cancel", role: .cancel) {}
        }
    }
}

/// The camera, looking for one code.
struct CodeScanner: UIViewControllerRepresentable {
    let onCode: (ScannedCode) -> Void

    @MainActor static var isAvailable: Bool { DataScannerViewController.isSupported }

    func makeCoordinator() -> Coordinator { Coordinator(onCode: onCode) }

    func makeUIViewController(context: Context) -> DataScannerViewController {
        let scanner = DataScannerViewController(
            recognizedDataTypes: [.barcode(symbologies: Array(ScannedCode.formats.keys))], recognizesMultipleItems: false, isHighlightingEnabled: true
        )
        scanner.delegate = context.coordinator
        return scanner
    }

    func updateUIViewController(_ scanner: DataScannerViewController, context: Context) { try? scanner.startScanning() }

    static func dismantleUIViewController(_ scanner: DataScannerViewController, coordinator: Coordinator) { scanner.stopScanning() }

    @MainActor final class Coordinator: NSObject, DataScannerViewControllerDelegate {
        private let onCode: (ScannedCode) -> Void
        private var isDone = false

        init(onCode: @escaping (ScannedCode) -> Void) { self.onCode = onCode }

        func dataScanner(_ dataScanner: DataScannerViewController, didAdd addedItems: [RecognizedItem], allItems: [RecognizedItem]) {
            for case .barcode(let barcode) in addedItems where !isDone {
                guard let code = ScannedCode(barcode.observation) else { continue }
                isDone = true
                onCode(code)
            }
        }
    }
}
