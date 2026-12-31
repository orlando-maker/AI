import Foundation
import UIKit

/// Builds the "Report a Problem" email: where it goes, the subject, the
/// body with device and app details, and the recent-log attachment.
struct ProblemReport {
    static let recipient = "cs@orlandonell.com"

    /// What the user is told is included, and what is sent.
    struct Context {
        var isPro: Bool
        /// The flight being tracked right now, e.g. "N152TT · KSQL → KPAO".
        var trackedFlight: String?
    }

    let context: Context

    // MARK: - Subject and body

    static var appVersion: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "?"
    }

    static var appBuild: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "?"
    }

    var subject: String { "TailTrack bug report – v\(Self.appVersion) (\(Self.appBuild))" }

    /// "iPhone16,2": the hardware identifier, which says more than "iPhone".
    static var deviceModel: String {
        var info = utsname()
        uname(&info)
        let machine = withUnsafePointer(to: &info.machine) {
            $0.withMemoryRebound(to: CChar.self, capacity: 1) { String(cString: $0) }
        }
        return machine.isEmpty ? UIDevice.current.model : machine
    }

    var details: String {
        let language = Locale.preferredLanguages.first ?? Locale.current.identifier
        var lines = [
            "Device: \(Self.deviceModel)",
            "iOS: \(UIDevice.current.systemVersion)",
            "App: \(Self.appVersion) (\(Self.appBuild))",
            "Language: \(language)",
            "TailTrack Pro: \(context.isPro ? "active" : "not active")",
        ]
        if let flight = context.trackedFlight { lines.append("Tracking: \(flight)") }
        return lines.joined(separator: "\n")
    }

    /// The email body: the prompt first, then the details.
    var body: String {
        """
        What went wrong?



        What did you expect to happen?



        ——— Details (added automatically) ———
        \(details)
        """
    }

    // MARK: - Log

    var logText: String { AppLog.shared.recentText() }
    static let logFileName = "tailtrack-log.txt"
    var logData: Data { Data(logText.utf8) }

    /// For the share-sheet and clipboard fallbacks: everything in one block.
    var plainText: String {
        """
        To: \(Self.recipient)
        Subject: \(subject)

        What went wrong?



        \(details)

        ——— Recent log ———
        \(logText)
        """
    }

    /// A temporary file holding the log, for the share sheet.
    func writeLogFile() -> URL? {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(Self.logFileName)
        do {
            try logData.write(to: url, options: .atomic)
            return url
        } catch {
            return nil
        }
    }
}
