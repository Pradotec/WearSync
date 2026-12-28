import Observation
import UIKit
import WearSyncCore

/// Mail for the watch: this iPhone reads it from the servers of the user's accounts, and keeps none of it.
@MainActor @Observable
final class MailModel {
    private(set) var accounts: [MailAccount]
    /// What went wrong the last time, by account.
    private(set) var failures: [String: MailFailure] = [:]

    @ObservationIgnored private let storage: Storage
    @ObservationIgnored private let log: DiagnosticsLog
    @ObservationIgnored private let send: (MessageType, Data) -> Void
    @ObservationIgnored private var latest: (list: Data, at: Date)?
    nonisolated private static let perAccount = 20
    private static let lifetime: TimeInterval = 600
    private static let total = 40

    init(storage: Storage, log: DiagnosticsLog, send: @escaping (MessageType, Data) -> Void) {
        self.storage = storage
        self.log = log
        self.send = send
        accounts = storage.mailAccounts
    }

    /// For a watch that just connected, which may happen many times a day.
    func sync() {
        if accounts.isEmpty { accounts = storage.mailAccounts } // the Keychain was locked when iOS started the app
        if let latest, Date.now.timeIntervalSince(latest.at) < Self.lifetime { send(.mailList, latest.list) } else { list() }
    }

    /// Keeps the account only if its server accepts it. Nil when it does.
    func add(_ account: MailAccount) async -> MailFailure? {
        do { _ = try await client(account).latest(1) } catch { return error as? MailFailure ?? .unreachable }
        accounts.append(account)
        storage.mailAccounts = accounts
        list()
        return nil
    }

    func remove(_ account: MailAccount) {
        accounts.removeAll { $0.id == account.id }
        failures[account.id] = nil
        storage.mailAccounts = accounts
        list()
    }

    func list() {
        guard !accounts.isEmpty else {
            latest = nil
            return send(.mailList, MailMessages.list(.notSetUp, []))
        }
        background { [self] in
            var items: [MailMessages.Item] = []
            var worst = MailMessages.State.complete
            await withTaskGroup(of: (MailAccount, Result<[MailSummary], MailFailure>).self) { group in
                for account in accounts {
                    let client = client(account)
                    group.addTask {
                        do { return (account, .success(try await client.latest(Self.perAccount))) } catch { return (account, .failure(error as? MailFailure ?? .unreachable)) }
                    }
                }
                for await (account, result) in group {
                    switch result {
                    case .success(let mails):
                        failures[account.id] = nil
                        items += mails.map { MailMessages.Item(account: account, mail: $0) }
                    case .failure(let failure):
                        failures[account.id] = failure
                        log.add("mail: \(failure)")
                        worst = failure == .refused ? .refused : .unreachable
                    }
                }
            }
            items.sort { $0.mail.date > $1.mail.date }
            let list = MailMessages.list(worst, Array(items.prefix(Self.total)))
            latest = worst == .complete ? (list, .now) : nil
            send(.mailList, list)
        }
    }

    func open(_ id: String) {
        background { [self] in
            let text = try? await place(id).client.text(place(id).uid)
            latest = nil // it is read now
            send(.mailText, MailMessages.text(id, text))
        }
    }

    func perform(_ action: MailMessages.Action, on id: String, reply: String = "") {
        background { [self] in
            var worked = true
            do {
                let (client, uid) = try place(id)
                switch action {
                case .archive: try await client.move(uid, to: .archive)
                case .delete: try await client.move(uid, to: .trash)
                case .markUnread: try await client.markUnread(uid)
                case .reply: try await client.reply(to: uid, reply)
                }
            } catch {
                log.add("mail: \(action) \(error as? MailFailure ?? .unreachable)")
                worked = false
            }
            latest = nil
            send(.mailDone, MailMessages.done(id, action, worked))
        }
    }

    private func place(_ id: String) throws -> (client: MailClient, uid: UInt32) {
        let (name, uid) = try MailMessages.place(id)
        guard let account = accounts.first(where: { $0.id == name }) else { throw MailFailure.rejected }
        return (client(account), uid)
    }

    private func client(_ account: MailAccount) -> MailClient { MailClient(account) { try await MailLine.open($0, $1) } }

    /// The watch may have woken the app only for this: ask for the time to finish.
    private func background(_ work: @escaping @MainActor () async -> Void) {
        let task = UIApplication.shared.beginBackgroundTask(withName: "mail")
        Task {
            await work()
            UIApplication.shared.endBackgroundTask(task)
        }
    }
}
