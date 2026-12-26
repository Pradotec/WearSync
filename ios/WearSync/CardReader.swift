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

    /// The first code of a picture, such as the screenshot of a ticket. Read on the iPhone.
    nonisolated static func read(_ image: Data) async throws -> ScannedCode? {
        try await Task.detached {
            let request = VNDetectBarcodesRequest()
            request.symbologies = Array(formats.keys)
            #if targetEnvironment(simulator)
            // The simulator lacks the processors that Vision prefers.
            let stages = try request.supportedComputeStageDevices
            for (stage, devices) in stages {
                if let cpu = devices.first(where: { if case .cpu = $0 { true } else { false } }) { request.setComputeDevice(cpu, for: stage) }
            }
            #endif
            try VNImageRequestHandler(data: image).perform([request])
            return request.results?.lazy.compactMap(ScannedCode.init).first
        }.value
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
