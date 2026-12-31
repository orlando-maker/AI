import Foundation

/// A small rolling diagnostic log for "Report a Problem". It keeps the last
/// 200 lines in memory and in a file in Caches (so a problem that crashed the
/// app is still there on relaunch). Lines carry a time, a category and a
/// short event: never names, coordinates, tail numbers, photos or anything
/// else personal. The log never leaves the phone unless the user sends a
/// problem report; it is wiped by Delete Account / Erase all data.
final class AppLog: @unchecked Sendable {
    static let shared = AppLog()
    static let maxLines = 200

    private let lock = NSLock()
    private var lines: [String] = []
    private var unsavedCount = 0
    private let fileURL: URL
    private let formatter: ISO8601DateFormatter = {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime]
        return f
    }()

    private init() {
        let caches = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
        fileURL = caches.appendingPathComponent("app-log.txt")
        if let text = try? String(contentsOf: fileURL, encoding: .utf8) {
            lines = Array(text.split(separator: "\n", omittingEmptySubsequences: true)
                .map(String.init).suffix(Self.maxLines))
        }
    }

    /// Records one event, e.g. `AppLog.log("tracker", "phase → enroute")`.
    static func log(_ category: String, _ message: String) {
        shared.append("\(category): \(message)")
    }

    private func append(_ message: String) {
        let flat = message.replacingOccurrences(of: "\n", with: " ")
        lock.lock()
        defer { lock.unlock() }
        lines.append("\(formatter.string(from: Date())) \(flat)")
        if lines.count > Self.maxLines { lines.removeFirst(lines.count - Self.maxLines) }
        unsavedCount += 1
        // Writing every line would be wasteful; batch, and flush on the
        // notable lines (errors) so a crash right after one is still logged.
        if unsavedCount >= 10 || flat.localizedCaseInsensitiveContains("error")
            || flat.localizedCaseInsensitiveContains("failed") {
            flushLocked()
        }
    }

    /// The last ~200 lines, oldest first.
    func recentText() -> String {
        lock.lock()
        defer { lock.unlock() }
        return lines.isEmpty ? "(no log lines yet)" : lines.joined(separator: "\n")
    }

    func flush() {
        lock.lock()
        defer { lock.unlock() }
        flushLocked()
    }

    private func flushLocked() {
        unsavedCount = 0
        try? lines.joined(separator: "\n").write(to: fileURL, atomically: true, encoding: .utf8)
    }

    /// Forgets everything (used when data is erased).
    func clear() {
        lock.lock()
        defer { lock.unlock() }
        lines = []
        unsavedCount = 0
        try? FileManager.default.removeItem(at: fileURL)
    }
}
