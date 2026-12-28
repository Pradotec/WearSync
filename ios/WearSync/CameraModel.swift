import AVFoundation
import Observation
import Photos
import UIKit
import WearSyncCore

/// The camera that the watch controls. iOS only lets an app use the camera while it is on screen, so the
/// watch can open it only then.
@MainActor @Observable
final class CameraModel {
    enum Problem { case camera, photos, missing }

    private(set) var isPresented = false
    private(set) var isRunning = false
    private(set) var problem: Problem?
    /// Seconds left before the photo.
    private(set) var countdown: Int?
    private(set) var status = CameraStatus(state: .unavailable)

    @ObservationIgnored private let log: DiagnosticsLog
    @ObservationIgnored private let send: (MessageType, Data) -> Void
    @ObservationIgnored private var openedByWatch = false
    @ObservationIgnored private var closing: Task<Void, Never>?
    @ObservationIgnored private var shooting: Task<Void, Never>?
    @ObservationIgnored private(set) lazy var engine = CameraEngine { [weak self] frame in
        Task { @MainActor in self?.deliver(frame) }
    }

    init(log: DiagnosticsLog, send: @escaping (MessageType, Data) -> Void) {
        self.log = log
        self.send = send
    }

    func handle(_ command: CameraCommand) {
        switch command {
        case .open:
            guard UIApplication.shared.applicationState == .active else { return report(.init(state: .unavailable)) }
            if isPresented { return report(status) }
            openedByWatch = true
            present()
        case .takePhoto(let delay): takePhoto(delaySeconds: delay)
        case .switchCamera: switchCamera()
        // Opened on the iPhone, it stays until it is closed there.
        case .close: if openedByWatch { dismiss() }
        }
    }

    /// Out of range, the watch can no longer close what it opened. Short losses are common, though.
    func watchLost() {
        guard isPresented, openedByWatch else { return }
        closing = Task {
            try? await Task.sleep(for: .seconds(30))
            if !Task.isCancelled { dismiss() }
        }
    }

    func watchBack() {
        closing?.cancel()
        closing = nil
    }

    func present() {
        guard !isPresented else { return }
        isPresented = true
        UIApplication.shared.isIdleTimerDisabled = true
        Task { await start(front: false) }
    }

    func dismiss() {
        guard isPresented else { return }
        watchBack()
        isPresented = false
        isRunning = false
        openedByWatch = false
        problem = nil
        shooting?.cancel()
        shooting = nil
        countdown = nil
        engine.stop()
        UIApplication.shared.isIdleTimerDisabled = false
        report(.init(state: .unavailable))
    }

    func requestFrame() {
        if isRunning { engine.requestFrame() }
    }

    func switchCamera() {
        guard isRunning, shooting == nil else { return }
        let front = !status.front
        Task { await start(front: front) }
    }

    func takePhoto(delaySeconds: Int) {
        guard isRunning, shooting == nil else { return }
        let front = status.front
        report(.init(state: .busy, front: front))
        shooting = Task {
            for left in stride(from: delaySeconds, to: 0, by: -1) {
                countdown = left
                try? await Task.sleep(for: .seconds(1))
                if Task.isCancelled { return }
            }
            countdown = nil
            let photo = await engine.takePhoto()
            let saved = if let photo { await CameraEngine.save(photo) } else { false }
            log.add("photo from the watch: saved=\(saved)")
            if Task.isCancelled { return }
            shooting = nil
            if photo != nil, !saved { problem = .photos }
            report(.init(state: .open, front: front, photo: saved ? .saved : .failed))
        }
    }

    private func start(front: Bool) async {
        guard await AVCaptureDevice.requestAccess(for: .video) else { return fail(.camera) }
        // Asked for now: nobody holds the iPhone when the watch takes the photo.
        let access = await PHPhotoLibrary.requestAuthorization(for: .addOnly)
        problem = access == .authorized || access == .limited ? nil : .photos
        guard isPresented else { return }
        let started = await engine.start(front: front)
        guard isPresented else { return engine.stop() }
        guard started else { return fail(.missing) }
        isRunning = true
        report(.init(state: .open, front: front))
    }

    private func fail(_ reason: Problem) {
        problem = reason
        isRunning = false
        report(.init(state: .unavailable))
    }

    private func report(_ value: CameraStatus) {
        status = value
        send(.cameraStatus, value.encoded())
    }

    private func deliver(_ frame: Data) {
        if isRunning { send(.cameraFrame, frame) }
    }
}
