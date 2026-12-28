import Foundation
import Speech
import os

/// Speech to text on this iPhone only: a language that iOS can only send to Apple's servers is refused.
enum Transcriber {
    enum Problem: Error { case notAllowed, unavailable, nothingHeard }

    // Outside the main actor: iOS answers on threads of its own.
    nonisolated static func text(of file: URL) async throws -> String {
        let allowed = await withCheckedContinuation { answer in
            SFSpeechRecognizer.requestAuthorization { answer.resume(returning: $0 == .authorized) }
        }
        guard allowed else { throw Problem.notAllowed }
        guard let recognizer = SFSpeechRecognizer(), recognizer.isAvailable, recognizer.supportsOnDeviceRecognition else { throw Problem.unavailable }
        let request = SFSpeechURLRecognitionRequest(url: file)
        request.requiresOnDeviceRecognition = true
        request.shouldReportPartialResults = false
        request.addsPunctuation = true
        let text: String = try await withCheckedThrowingContinuation { answer in
            // iOS may report an error after the result.
            let answered = OSAllocatedUnfairLock(initialState: false)
            @Sendable func finish(_ result: Result<String, Error>) {
                let isFirst = answered.withLock { done in
                    defer { done = true }
                    return !done
                }
                if isFirst { answer.resume(with: result) }
            }
            recognizer.recognitionTask(with: request) { result, error in
                if let result, result.isFinal {
                    finish(.success(result.bestTranscription.formattedString))
                } else if error != nil {
                    finish(.failure(Problem.nothingHeard))
                }
            }
        }
        withExtendedLifetime(recognizer) {} // iOS gives up when it is gone
        guard !text.isEmpty else { throw Problem.nothingHeard }
        return text
    }
}
