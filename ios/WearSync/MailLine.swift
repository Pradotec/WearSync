import Foundation
import Network
import WearSyncCore
import os

/// An encrypted connection to a mail server, closed after a while whatever happens.
final class MailLine: MailTransport {
    private let connection: NWConnection
    private static let lifetime: TimeInterval = 20

    private init(_ connection: NWConnection) { self.connection = connection }

    /// TLS from the first byte, with the certificate checked by iOS.
    static func open(_ host: String, _ port: UInt16) async throws -> any MailTransport {
        guard let port = NWEndpoint.Port(rawValue: port) else { throw MailFailure.unreachable }
        let options = NWProtocolTCP.Options()
        options.connectionTimeout = 12
        let connection = NWConnection(host: NWEndpoint.Host(host), port: port, using: NWParameters(tls: NWProtocolTLS.Options(), tcp: options))
        let queue = DispatchQueue(label: "mail")
        queue.asyncAfter(deadline: .now() + lifetime) { connection.cancel() }
        try await withCheckedThrowingContinuation { (answer: CheckedContinuation<Void, any Error>) in
            let answered = OSAllocatedUnfairLock(initialState: false)
            @Sendable func finish(_ result: Result<Void, any Error>) {
                let isFirst = answered.withLock { done in
                    defer { done = true }
                    return !done
                }
                if isFirst { answer.resume(with: result) }
            }
            connection.stateUpdateHandler = { state in
                switch state {
                case .ready: finish(.success(()))
                // Waiting: without a network, or refused.
                case .failed, .cancelled, .waiting:
                    finish(.failure(MailFailure.unreachable))
                    connection.cancel()
                default: break
                }
            }
            connection.start(queue: queue)
        }
        return MailLine(connection)
    }

    func write(_ data: Data) async throws {
        try await withCheckedThrowingContinuation { (answer: CheckedContinuation<Void, any Error>) in
            connection.send(content: data, completion: .contentProcessed { error in
                if error == nil { answer.resume() } else { answer.resume(throwing: MailFailure.unreachable) }
            })
        }
    }

    func read() async throws -> Data {
        try await withCheckedThrowingContinuation { answer in
            connection.receive(minimumIncompleteLength: 1, maximumLength: 65_536) { data, _, _, _ in
                if let data, !data.isEmpty { answer.resume(returning: data) } else { answer.resume(throwing: MailFailure.unreachable) }
            }
        }
    }

    func close() { connection.cancel() }
}
