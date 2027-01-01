import AVFoundation
import CoreImage
import Foundation
import HealthKit
import Testing
import Vision
import WearSyncCore
@testable import WearSync

@MainActor @Suite(.serialized) struct StorageTests {
    private func makeStorage(_ name: String = UUID().uuidString) -> (Storage, Keychain) {
        let keychain = Keychain(service: "test.\(name)")
        return (Storage(defaults: UserDefaults(suiteName: "test.\(name)")!, keychain: keychain), keychain)
    }

    @Test func theIdentityIsCreatedOnceAndReused() throws {
        let (storage, keychain) = makeStorage()
        defer { keychain.delete("identity") }
        let first = try #require(storage.identity())
        #expect(storage.identity()?.publicKey == first.publicKey)
    }

    @Test func forgettingRemovesTheWatchButKeepsPreferences() {
        let (storage, keychain) = makeStorage()
        defer { keychain.delete("peer") }
        storage.trustedPeer = Data([1, 2, 3])
        storage.watch = SavedWatch(identifier: UUID(), name: "Watch")
        storage.knownApps = [KnownApp(id: "a", name: "A")]
        var settings = NotificationSettings()
        settings.blockedApps = ["a"]
        storage.notificationSettings = settings
        #expect(storage.trustedPeer == Data([1, 2, 3]))
        #expect(storage.watch?.name == "Watch")

        storage.forgetWatch()
        #expect(storage.trustedPeer == nil && storage.watch == nil && storage.knownApps.isEmpty)
        #expect(storage.notificationSettings == settings)
    }
}

@MainActor @Suite struct HealthReaderTests {
    @Test func onlyTimeAsleepCounts() {
        func sample(_ value: HKCategoryValueSleepAnalysis) -> HKCategorySample {
            HKCategorySample(type: HKCategoryType(.sleepAnalysis), value: value.rawValue, start: Date(timeIntervalSince1970: 0), end: Date(timeIntervalSince1970: 60))
        }
        #expect(HealthReader.segment(sample(.inBed)) == nil && HealthReader.segment(sample(.awake)) == nil)
        #expect(HealthReader.segment(sample(.asleepCore))?.stage == .asleep)
        #expect(HealthReader.segment(sample(.asleepDeep))?.stage == .deep)
        #expect(HealthReader.segment(sample(.asleepREM))?.stage == .rem)
    }
}

@MainActor @Suite struct RingerTests {
    @Test func theSoundIsPlayableAndShortEnoughForNotifications() throws {
        let player = try AVAudioPlayer(data: Ringer.sound)
        #expect(player.duration > 20 && player.duration < 30)
    }
}

@MainActor @Suite struct HealthWriterTests {
    private let device = HKDevice(name: "Watch", manufacturer: nil, model: nil, hardwareVersion: nil, firmwareVersion: nil, softwareVersion: nil, localIdentifier: nil, udiDeviceIdentifier: nil)

    @Test func everyKindHasAnAppleHealthType() {
        #expect(Set(HealthWriter.types.keys) == Set(HealthKind.allCases))
    }

    /// A unit that does not fit its type makes HealthKit raise an exception.
    @Test(arguments: HealthKind.allCases.filter { ![.mindfulness, .sleep, .workout, .recordedWorkout].contains($0) })
    func quantitiesKeepTheirTimesAndAreIdentified(_ kind: HealthKind) throws {
        let items = [Quantity(start: 1_000, end: 2_000, value: 0.97), Quantity(start: 3_000, end: 3_000, value: .nan)]
        let sample = try #require(HealthWriter.samples(kind, items, device: device).first)
        #expect(HealthWriter.samples(kind, items, device: device).count == 1)
        #expect(sample.startDate == Date(timeIntervalSince1970: 1) && sample.endDate == Date(timeIntervalSince1970: 2))
        #expect(sample.metadata?[HKMetadataKeySyncIdentifier] as? String == "wearsync-\(kind.rawValue)-1000-2000")
    }

    @Test func breathingBecomesMindfulMinutes() {
        let samples = HealthWriter.mindfulness([Quantity(start: 1_000, end: 61_000, value: 1), Quantity(start: 5_000, end: 5_000, value: 0)], device: device)
        #expect(samples.count == 1 && samples[0].sampleType == HKCategoryType(.mindfulSession))
        #expect(samples[0].endDate == Date(timeIntervalSince1970: 61))
    }

    @Test func sleepStagesAreTranslated() throws {
        // One session "n1", light then REM.
        let hex = "000000000000000a08000100026e3100000000000000070100020200000000000003e800000000000007d00400000000000007d00000000000000bb8"
        let digits = Array(hex)
        let data = Data(stride(from: 0, to: digits.count, by: 2).map { UInt8(String(digits[$0...$0 + 1]), radix: 16)! })
        guard case .sleep(let sessions) = try HealthBatch(decoding: data).records else { throw CocoaError(.coderInvalidValue) }
        let samples = HealthWriter.samples(sessions[0], device: device)
        #expect(samples.map(\.value) == [HKCategoryValueSleepAnalysis.asleepCore.rawValue, HKCategoryValueSleepAnalysis.asleepREM.rawValue])
        #expect(samples[1].endDate == Date(timeIntervalSince1970: 3))
    }

    /// The workout of RecordedWorkoutTests.swift.
    @Test func recordedWorkoutsKeepTheirDetails() throws {
        let hex = "0000000000000007"
            + "0a000100027731020000000000000f42400000000000186a000001000186a0000271000001000000000000ea60414800000001000000000000ea60433440"
            + "00000100001388430e00000001000013881d1eecf0fe991530420e000040800000"
        let digits = Array(hex)
        let data = Data(stride(from: 0, to: digits.count, by: 2).map { UInt8(String(digits[$0...$0 + 1]), radix: 16)! })
        guard case .recorded(var workout) = try HealthBatch(decoding: data).records else { throw CocoaError(.coderInvalidValue) }
        func types(_ weight: Double?) -> Set<HKSampleType> { Set(HealthWriter.samples(workout, weight: weight, device: device).map(\.sampleType)) }
        #expect(types(60) == [HKQuantityType(.distanceWalkingRunning), HKQuantityType(.activeEnergyBurned), HKQuantityType(.heartRate)])
        #expect(types(nil) == [HKQuantityType(.distanceWalkingRunning), HKQuantityType(.heartRate)])
        workout.activity = .cycling
        #expect(types(nil).contains(HKQuantityType(.distanceCycling)))
        #expect(HealthWriter.events(workout).map(\.type) == [.pause, .resume])
        #expect(HealthWriter.locations(workout).first?.coordinate.latitude == 48.8566)
    }
}

@MainActor @Suite struct CardReaderTests {
    /// The picture of a ticket, as a screenshot would be.
    @Test(arguments: [("CIQRCodeGenerator", PassCard.Format.qr), ("CIAztecCodeGenerator", .aztec), ("CICode128BarcodeGenerator", .code128)])
    func codesAreReadFromAPicture(_ generator: String, _ format: PassCard.Format) async throws {
        let filter = try #require(CIFilter(name: generator, parameters: ["inputMessage": Data("BILLET-42".utf8)]))
        let code = try #require(filter.outputImage).transformed(by: CGAffineTransform(scaleX: 8, y: 8))
        let page = CIImage(color: .white).cropped(to: code.extent.insetBy(dx: -80, dy: -80))
        let png = try #require(CIContext().pngRepresentation(of: code.composited(over: page), format: .RGBA8, colorSpace: CGColorSpaceCreateDeviceRGB()))
        let found = try await ScannedCode.read(png)
        if found == nil { print("WearSync: \(generator) not read, \(png.count) bytes, revisions \(VNDetectBarcodesRequest.supportedRevisions)") }
        #expect(found?.format == format && found?.value == "BILLET-42")
        await #expect(throws: (any Error).self) { try await ScannedCode.read(Data([1, 2, 3])) }
    }
}

@MainActor @Suite struct InfoPlistTests {
    @Test func bluetoothIsDeclared() {
        let info = Bundle.main.infoDictionary ?? [:]
        #expect((info["UIBackgroundModes"] as? [String]) == ["bluetooth-central"])
        #expect((info["NSBluetoothAlwaysUsageDescription"] as? String)?.isEmpty == false)
        #expect((info["NSHealthUpdateUsageDescription"] as? String)?.isEmpty == false)
        // Asking for access without these makes iOS close the app.
        #expect((info["NSCalendarsFullAccessUsageDescription"] as? String)?.isEmpty == false)
        #expect((info["NSRemindersFullAccessUsageDescription"] as? String)?.isEmpty == false)
        #expect((info["NSLocationWhenInUseUsageDescription"] as? String)?.isEmpty == false)
        #expect(info["NSLocationDefaultAccuracyReduced"] as? Bool == true)
    }
}

@MainActor @Suite struct SettingsBackupTests {
    @Test func aBackupIsReadBackAndHoldsNoSecret() throws {
        let backup = SettingsBackup(notifications: NotificationSettings(), quickReplies: ["J'arrive"], cards: [PassCard(name: "Pain", format: .qr, value: "42")], routes: [], homeItems: ["light.salon"])
        let file = FileManager.default.temporaryDirectory.appending(path: "\(UUID().uuidString).json")
        defer { try? FileManager.default.removeItem(at: file) }
        try JSONEncoder().encode(backup).write(to: file)
        #expect(SettingsBackupFile.read(file) == backup)
        let keys = try #require(JSONSerialization.jsonObject(with: Data(contentsOf: file)) as? [String: Any]).keys.sorted()
        #expect(keys == ["cards", "homeItems", "notifications", "quickReplies", "routes", "version"])
        try Data("{}".utf8).write(to: file)
        #expect(SettingsBackupFile.read(file) == nil)
    }

    /// What the button "Replace" does, up to what is kept for the next start of the app.
    @Test func aBackupReplacesTheSettings() throws {
        let name = "backup-\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: name))
        let storage = Storage(defaults: defaults, keychain: Keychain(service: name))
        defer {
            defaults.removePersistentDomain(forName: name)
            storage.cards = []
        }
        let model = AppModel(storage: storage)
        let routes = model.routes
        defer { model.routes = routes }
        model.quickReplies = ["Ancienne"]
        var notifications = NotificationSettings()
        notifications.hideContent = true
        notifications.blockedApps = ["com.example.app"]
        let backup = SettingsBackup(
            notifications: notifications, quickReplies: ["J'arrive", "Oui"], cards: [PassCard(name: "Pain", format: .qr, value: "42")],
            routes: [], homeItems: ["light.salon"]
        )
        model.restore(backup)
        #expect(model.backup == backup)
        let again = AppModel(storage: storage)
        #expect(again.quickReplies == ["J'arrive", "Oui"] && again.settings == notifications && again.cards == backup.cards && again.home.chosen == ["light.salon"])
    }
}

/// With the real App Store, which needs the network of the machine.
@MainActor @Suite struct AppIconModelTests {
    @Test func iconsAreFetchedOnceThenKept() async throws {
        let name = "icons-\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: name))
        let folder = FileManager.default.temporaryDirectory.appending(path: name)
        defer {
            defaults.removePersistentDomain(forName: name)
            try? FileManager.default.removeItem(at: folder)
        }
        var sent: [Data] = []
        let storage = Storage(defaults: defaults, keychain: Keychain(service: name))
        let model = AppIconModel(storage: storage, log: DiagnosticsLog(), folder: folder) { if $0 == .appIcon { sent.append($1) } }
        model.answer("net.whatsapp.WhatsApp", known: [])
        try await Task.sleep(for: .milliseconds(200))
        #expect(sent.isEmpty, "nothing may be asked for before the user turns it on")
        model.setEnabled(true, known: ["net.whatsapp.WhatsApp", "example.absent.app"])
        for _ in 0..<100 where sent.count < 2 { try await Task.sleep(for: .milliseconds(200)) }
        #expect(sent.count == 2 && sent[0].count > 1_000 && sent[1].count == 2 + "example.absent.app".utf8.count)
        #expect(model.images["net.whatsapp.WhatsApp"] != nil)
        #expect(try FileManager.default.contentsOfDirectory(atPath: folder.path()).count == 1)
        model.setEnabled(false, known: [])
        #expect(sent.last == AppIcons.none && model.images.isEmpty && !FileManager.default.fileExists(atPath: folder.path()))
    }
}
