import Foundation
import Security
import WearSyncCore

/// The watch chosen by the user.
struct SavedWatch: Codable, Equatable {
    /// CoreBluetooth's identifier, only valid on this iPhone.
    var identifier: UUID
    var name: String
    var info: DeviceInfo?
}

/// Everything WearSync keeps: keys in the Keychain, preferences in UserDefaults. No notification content
/// ever reaches the iPhone app, so there is none to store.
@MainActor
final class Storage {
    private let defaults: UserDefaults
    private let keychain: Keychain

    /// Until the first unlock after a restart of the iPhone, once there is something to read.
    static var isLocked: Bool { Keychain(service: "com.pradotec.wearsync").isLocked("identity") }

    init(defaults: UserDefaults = .standard, keychain: Keychain = Keychain(service: "com.pradotec.wearsync")) {
        self.defaults = defaults
        self.keychain = keychain
    }

    /// Nil while the Keychain is locked, between a restart of the iPhone and its first unlock. A new key
    /// must not be created then: it would silently replace the paired one.
    func identity() -> P256KeyPair? {
        switch keychain.read("identity") {
        case .found(let data):
            if let key = try? P256KeyPair(importing: data) { return key }
        case .unavailable:
            return nil
        case .missing:
            break
        }
        let created = P256KeyPair()
        return keychain.write("identity", created.export()) ? created : nil
    }

    var trustedPeer: Data? {
        get { if case .found(let data) = keychain.read("peer") { data } else { nil } }
        set { if let newValue { keychain.write("peer", newValue) } else { keychain.delete("peer") } }
    }

    var watch: SavedWatch? {
        get { decode("watch") }
        set { encode(newValue, "watch") }
    }

    var notificationSettings: NotificationSettings {
        get { decode("notificationSettings") ?? NotificationSettings() }
        set { encode(newValue, "notificationSettings") }
    }

    /// Offered on the watch instead of its own short answers, unless empty.
    var quickReplies: [String] {
        get { decode("quickReplies") ?? [] }
        set { encode(newValue, "quickReplies") }
    }

    var knownApps: [KnownApp] {
        get { decode("knownApps") ?? [] }
        set { encode(newValue, "knownApps") }
    }

    var sharesHealth: Bool {
        get { defaults.bool(forKey: "sharesHealth") }
        set { defaults.set(newValue, forKey: "sharesHealth") }
    }

    var warnsWatchBattery: Bool {
        get { defaults.bool(forKey: "warnsWatchBattery") }
        set { defaults.set(newValue, forKey: "warnsWatchBattery") }
    }

    var sharesAgenda: Bool {
        get { defaults.bool(forKey: "sharesAgenda") }
        set { defaults.set(newValue, forKey: "sharesAgenda") }
    }

    /// In the Keychain, as some cards open doors.
    var cards: [PassCard] {
        get { if case .found(let data) = keychain.read("cards") { (try? JSONDecoder().decode([PassCard].self, from: data)) ?? [] } else { [] } }
        set { if newValue.isEmpty { keychain.delete("cards") } else if let data = try? JSONEncoder().encode(newValue) { keychain.write("cards", data) } }
    }

    var loginCodes: [LoginCode] {
        get { if case .found(let data) = keychain.read("loginCodes") { (try? JSONDecoder().decode([LoginCode].self, from: data)) ?? [] } else { [] } }
        set { if newValue.isEmpty { keychain.delete("loginCodes") } else if let data = try? JSONEncoder().encode(newValue) { keychain.write("loginCodes", data) } }
    }

    var homeAddress: String? {
        get { defaults.string(forKey: "homeAddress") }
        set { defaults.set(newValue, forKey: "homeAddress") }
    }

    /// Opens the user's home: in the Keychain, and never sent to the watch.
    var homeToken: String? {
        get { if case .found(let data) = keychain.read("homeToken") { String(decoding: data, as: UTF8.self) } else { nil } }
        set { if let newValue { keychain.write("homeToken", Data(newValue.utf8)) } else { keychain.delete("homeToken") } }
    }

    var homeItems: [String] {
        get { decode("homeItems") ?? [] }
        set { encode(newValue, "homeItems") }
    }

    /// With their app passwords: in the Keychain, and never sent to the watch.
    var mailAccounts: [MailAccount] {
        get { if case .found(let data) = keychain.read("mail") { (try? JSONDecoder().decode([MailAccount].self, from: data)) ?? [] } else { [] } }
        set { if newValue.isEmpty { keychain.delete("mail") } else if let data = try? JSONEncoder().encode(newValue) { keychain.write("mail", data) } }
    }

    /// Of a paid account: in the Keychain, and never sent to the watch.
    func assistantKey(_ assistant: Assistant) -> String? {
        if case .found(let data) = keychain.read("assistant-\(assistant.rawValue)") { String(decoding: data, as: UTF8.self) } else { nil }
    }

    func setAssistantKey(_ key: String?, _ assistant: Assistant) {
        if let key { keychain.write("assistant-\(assistant.rawValue)", Data(key.utf8)) } else { keychain.delete("assistant-\(assistant.rawValue)") }
    }

    /// Known without the Keychain, which may be locked.
    var assistants: [Assistant] {
        get { decode("assistants") ?? [] }
        set { encode(newValue, "assistants") }
    }

    var assistantModels: [Int: String] {
        get { decode("assistantModels") ?? [:] }
        set { encode(newValue, "assistantModels") }
    }

    var assistantsSearchWeb: Bool {
        get { defaults.object(forKey: "assistantsSearchWeb") as? Bool ?? true }
        set { defaults.set(newValue, forKey: "assistantsSearchWeb") }
    }

    var showsAppIcons: Bool {
        get { defaults.bool(forKey: "showsAppIcons") }
        set { defaults.set(newValue, forKey: "showsAppIcons") }
    }

    /// Asked for by hand or by a Focus.
    var isQuiet: Bool {
        get { defaults.bool(forKey: "isQuiet") }
        set { defaults.set(newValue, forKey: "isQuiet") }
    }

    /// What to go back to when the Focus under way ends. Nil without one.
    var quietBeforeFocus: Bool? {
        get { defaults.object(forKey: "quietBeforeFocus") as? Bool }
        set { defaults.set(newValue, forKey: "quietBeforeFocus") }
    }

    /// Lists of the Reminders app that stay off the watch, by identifier.
    var hiddenLists: Set<String> {
        get { decode("hiddenLists") ?? [] }
        set { encode(newValue, "hiddenLists") }
    }

    var sharesWeather: Bool {
        get { defaults.bool(forKey: "sharesWeather") }
        set { defaults.set(newValue, forKey: "sharesWeather") }
    }

    /// Rounded latitude and longitude, never the exact ones.
    var weatherPlace: [Double]? {
        get { decode("weatherPlace") }
        set { encode(newValue, "weatherPlace") }
    }

    func forgetWatch() {
        trustedPeer = nil
        watch = nil
        knownApps = []
    }

    private func decode<T: Decodable>(_ key: String) -> T? {
        defaults.data(forKey: key).flatMap { try? JSONDecoder().decode(T.self, from: $0) }
    }

    private func encode<T: Encodable>(_ value: T?, _ key: String) {
        defaults.set(value.flatMap { try? JSONEncoder().encode($0) }, forKey: key)
    }
}

struct Keychain {
    enum Result: Equatable {
        case found(Data)
        case missing
        case unavailable
    }

    let service: String

    func read(_ account: String) -> Result {
        var query = query(account)
        query[kSecReturnData] = true
        var item: CFTypeRef?
        switch SecItemCopyMatching(query as CFDictionary, &item) {
        case errSecSuccess: return (item as? Data).map(Result.found) ?? .missing
        case errSecItemNotFound: return .missing
        default: return .unavailable
        }
    }

    func isLocked(_ account: String) -> Bool {
        SecItemCopyMatching(query(account).merging([kSecReturnData: true]) { $1 } as CFDictionary, nil) == errSecInteractionNotAllowed
    }

    /// Readable in the background after the first unlock, never synced or restored on another device.
    @discardableResult
    func write(_ account: String, _ data: Data) -> Bool {
        delete(account)
        var item = query(account)
        item[kSecValueData] = data
        item[kSecAttrAccessible] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        return SecItemAdd(item as CFDictionary, nil) == errSecSuccess
    }

    func delete(_ account: String) {
        SecItemDelete(query(account) as CFDictionary)
    }

    private func query(_ account: String) -> [CFString: Any] {
        [kSecClass: kSecClassGenericPassword, kSecAttrService: service, kSecAttrAccount: account]
    }
}
