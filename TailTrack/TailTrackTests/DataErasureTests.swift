import XCTest
@testable import TailTrack

@MainActor
final class DataErasureTests: XCTestCase {

    private var root: URL!

    override func setUpWithError() throws {
        root = FileManager.default.temporaryDirectory.appendingPathComponent("erase-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: root.appendingPathComponent("images"),
                                                withIntermediateDirectories: true)
    }

    override func tearDownWithError() throws {
        try? FileManager.default.removeItem(at: root)
    }

    private func touch(_ relative: String) {
        FileManager.default.createFile(atPath: root.appendingPathComponent(relative).path, contents: Data("x".utf8))
    }

    private func exists(_ relative: String) -> Bool {
        FileManager.default.fileExists(atPath: root.appendingPathComponent(relative).path)
    }

    func testSweepRemovesEverythingWhenNothingIsKept() {
        ["fleet.json", "profile.json", "airports-full.json", "images/a.jpg", "images/b.jpg"].forEach(touch)
        DataEraser.sweep(root, keeping: [])
        XCTAssertFalse(exists("fleet.json"))
        XCTAssertFalse(exists("profile.json"))
        XCTAssertFalse(exists("airports-full.json"))
        XCTAssertFalse(exists("images/a.jpg"))
        XCTAssertFalse(exists("images"))
        XCTAssertTrue(FileManager.default.fileExists(atPath: root.path), "the directory itself stays")
    }

    func testSweepKeepsOnlyTheProfileAndItsPhoto() {
        ["fleet.json", "profile.json", "images/avatar.jpg", "images/plane.jpg", "active-flight.json"].forEach(touch)
        let kept: Set<String> = [
            root.appendingPathComponent("profile.json").standardizedFileURL.path,
            root.appendingPathComponent("images/avatar.jpg").standardizedFileURL.path,
        ]
        DataEraser.sweep(root, keeping: kept)
        XCTAssertTrue(exists("profile.json"))
        XCTAssertTrue(exists("images/avatar.jpg"))
        XCTAssertFalse(exists("images/plane.jpg"))
        XCTAssertFalse(exists("fleet.json"))
        XCTAssertFalse(exists("active-flight.json"))
    }

    func testKeychainRoundTrip() {
        let account = "test.\(UUID().uuidString)"
        XCTAssertNil(Keychain.get(account: account))
        Keychain.set("token-1", account: account)
        XCTAssertEqual(Keychain.get(account: account), "token-1")
        Keychain.set("token-2", account: account)
        XCTAssertEqual(Keychain.get(account: account), "token-2")
        Keychain.remove(account: account)
        XCTAssertNil(Keychain.get(account: account))
    }

    func testRevocationIsDormantWithoutAServiceURL() async {
        // project.yml ships TTAppleRevocationURL empty until the function is deployed.
        if AppleRevocation.isConfigured { return }
        let outcome = await AppleRevocation.revokeForAccountDeletion()
        XCTAssertEqual(outcome, .nothingToRevoke)
    }
}

final class ProblemReportTests: XCTestCase {

    private let report = ProblemReport(context: .init(isPro: true, trackedFlight: "N152TT · KSQL → KPAO (En route)"))

    func testSubjectNamesVersionAndBuild() {
        XCTAssertEqual(report.subject, "TailTrack bug report – v\(ProblemReport.appVersion) (\(ProblemReport.appBuild))")
        XCTAssertEqual(ProblemReport.recipient, "cs@orlandonell.com")
    }

    func testBodyHasThePromptAndTheDetails() {
        XCTAssertTrue(report.body.hasPrefix("What went wrong?"))
        for needle in ["Device:", "iOS:", "App:", "Language:", "TailTrack Pro: active",
                       "Tracking: N152TT · KSQL → KPAO (En route)"] {
            XCTAssertTrue(report.body.contains(needle), needle)
        }
        let plain = ProblemReport(context: .init(isPro: false, trackedFlight: nil))
        XCTAssertTrue(plain.details.contains("not active"))
        XCTAssertFalse(plain.details.contains("Tracking:"))
    }

    func testLogKeepsOnlyTheLast200Lines() {
        AppLog.shared.clear()
        for i in 0..<250 { AppLog.log("test", "line \(i)") }
        let lines = AppLog.shared.recentText().split(separator: "\n")
        XCTAssertEqual(lines.count, AppLog.maxLines)
        XCTAssertTrue(lines.first!.hasSuffix("line 50"))
        XCTAssertTrue(lines.last!.hasSuffix("line 249"))
        AppLog.shared.clear()
    }
}
