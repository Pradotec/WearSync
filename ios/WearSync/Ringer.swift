import AVFoundation
import Observation
import UIKit
import UserNotifications

/// Find My Phone. With the app open the sound ignores the silent switch. In the background iOS only
/// allows a notification, which respects the silent switch and Focus. If the user force-quit the app, iOS
/// does not wake it and nothing rings.
@MainActor @Observable
final class Ringer: NSObject {
    private(set) var isRinging = false
    @ObservationIgnored var onSilenced: () -> Void = {}
    @ObservationIgnored private var player: AVAudioPlayer?
    @ObservationIgnored private var end: Task<Void, Never>?

    nonisolated private static let identifier = "find-my-phone"
    private static let soundName = "find-my-phone.wav"

    override init() {
        super.init()
        UNUserNotificationCenter.current().delegate = self
    }

    static func requestPermission() async -> Bool {
        (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])) ?? false
    }

    func start() {
        stop() // asked again, maybe after the first sound was missed
        isRinging = true
        if UIApplication.shared.applicationState == .active { play() } else { notify() }
        // The watch says when to stop, unless it went out of range meanwhile.
        end = Task { [weak self] in
            try? await Task.sleep(for: .seconds(70))
            if !Task.isCancelled { self?.stop() }
        }
    }

    /// Stops locally. Use `silence` when the user found the iPhone, so the watch stops waiting.
    func stop() {
        guard isRinging else { return }
        isRinging = false
        end?.cancel()
        end = nil
        player?.stop()
        player = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        let center = UNUserNotificationCenter.current()
        center.removeDeliveredNotifications(withIdentifiers: [Self.identifier])
        center.removePendingNotificationRequests(withIdentifiers: [Self.identifier])
    }

    func silence() {
        stop()
        onSilenced()
    }

    private func play() {
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback)
        try? session.setActive(true)
        player = try? AVAudioPlayer(data: Self.sound)
        player?.numberOfLoops = -1
        player?.play()
    }

    private func notify() {
        let content = UNMutableNotificationContent()
        content.title = String(localized: "Your watch is looking for this iPhone")
        content.sound = Self.installSound() ? UNNotificationSound(named: .init(Self.soundName)) : .default
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: Self.identifier, content: content, trigger: nil))
    }

    /// iOS looks for notification sounds in Library/Sounds.
    private static func installSound() -> Bool {
        let folder = URL.libraryDirectory.appending(path: "Sounds")
        let file = folder.appending(path: soundName)
        if FileManager.default.fileExists(atPath: file.path) { return true }
        do {
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            try sound.write(to: file)
            return true
        } catch {
            return false
        }
    }

    /// 28 seconds of a two-tone chime as 16-bit mono WAV: notifications accept at most 30 seconds.
    static let sound: Data = {
        let rate = 22_050
        let samples = (0..<rate * 28).map { index -> Int16 in
            let time = Double(index) / Double(rate)
            let beat = time.truncatingRemainder(dividingBy: 1)
            guard beat < 0.6 else { return 0 }
            let tone = beat < 0.3 ? 1_760.0 : 2_217.0
            let fade = min(1, (0.3 - beat.truncatingRemainder(dividingBy: 0.3)) * 20)
            return Int16(sin(2 * .pi * tone * time) * fade * 30_000)
        }
        func little<T: FixedWidthInteger>(_ value: T) -> Data { withUnsafeBytes(of: value.littleEndian) { Data($0) } }
        let bytes = UInt32(samples.count * 2)
        var data = Data("RIFF".utf8) + little(36 + bytes) + Data("WAVEfmt ".utf8) + little(UInt32(16))
        data += little(UInt16(1)) + little(UInt16(1)) + little(UInt32(rate)) + little(UInt32(rate * 2))
        data += little(UInt16(2)) + little(UInt16(16)) + Data("data".utf8) + little(bytes)
        samples.withUnsafeBytes { data.append(contentsOf: $0) } // every Apple platform is little-endian
        return data
    }()
}

extension Ringer: UNUserNotificationCenterDelegate {
    /// UIKit insists on being answered on the main thread, which the `async` form of this method does not do.
    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse, withCompletionHandler completionHandler: @escaping () -> Void
    ) {
        let isRinging = response.notification.request.identifier == Self.identifier
        nonisolated(unsafe) let answer = completionHandler
        DispatchQueue.main.async {
            if isRinging { MainActor.assumeIsolated { self.silence() } }
            answer()
        }
    }

    /// Without this, iOS hides the notifications of the app that is open.
    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter, willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        completionHandler([.banner, .list, .sound])
    }
}
