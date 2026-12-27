import Foundation
import GameKit
import UserNotifications

/// Wipes TailTrack's data from this device. Two scopes:
///
/// * `.account` — **Delete Account**. Everything goes: flights, aircraft,
///   photos, profile, sign-in links, settings, achievements and every cache.
///   The app returns to onboarding. TailTrack Pro isn't part of the account:
///   it belongs to the Apple ID and is restored from the App Store.
/// * `.dataOnly` — **Erase all TailTrack data**. The same wipe, except the
///   pilot profile (and its photo), the sign-in links and the accepted terms
///   stay, so the user remains signed in and Pro stays on.
///
/// TailTrack has no server and uses no iCloud/CloudKit container, so this
/// device is the only place the data lives. (An iCloud *device backup*, if
/// the user has one, is Apple's copy of the phone and is replaced by the
/// next backup.)
@MainActor
enum DataEraser {

    enum Scope { case account, dataOnly }

    /// UserDefaults keys that survive a wipe. `lastKnownPro` is only a cache
    /// of the App Store entitlement (it avoids a colour flash at launch).
    private static let alwaysKept: Set<String> = ["lastKnownPro"]
    private static let keptWhenSignedIn: Set<String> = [
        LegalDocuments.acceptedVersionKey, "hasCompletedAccountSetup",
    ]

    static func erase(_ scope: Scope,
                      airports: AirportStore,
                      fleet: FleetStore,
                      logbook: LogbookStore,
                      tracker: FlightTracker,
                      profile: ProfileStore,
                      radio: RadioPlayer) async {

        // 1. Stop anything live and empty the in-memory stores.
        tracker.reset()                 // ends the Live Activity, clears the saved flight
        radio.eraseAll()
        logbook.eraseAll()
        fleet.eraseAll()
        airports.resetToStarter()
        PastFlightPathFinder.shared.reset()
        await FrequencyDirectory.shared.reset()

        // 2. Account: sign out everywhere, and revoke Sign in with Apple.
        if scope == .account {
            profile.deleteAccount()
            // Never blocks, never fails the deletion: unfinished revocations
            // wait in the Keychain and are retried later.
            Task { await AppleRevocation.revokeForAccountDeletion() }
        }

        // 3. Settings back to defaults.
        let customization = Customization.shared
        customization.accent = .safetyOrange
        customization.clock = .local

        // 4. Notifications, Game Center, URL cache.
        let center = UNUserNotificationCenter.current()
        center.removeAllPendingNotificationRequests()
        center.removeAllDeliveredNotifications()
        if GKLocalPlayer.local.isAuthenticated {
            GKAchievement.resetAchievements { _ in }
        }
        URLCache.shared.removeAllCachedResponses()
        AppLog.shared.clear()

        // 5. Files: Documents (logbook + backups), Application Support
        //    (fleet, profile, images, airport database), Caches, tmp.
        let keptFiles = scope == .dataOnly ? preservedFiles(profile: profile.profile) : []
        for directory in directories() { sweep(directory, keeping: keptFiles) }

        // 6. Preferences.
        var keys = alwaysKept
        if scope == .dataOnly { keys.formUnion(keptWhenSignedIn) }
        let defaults = UserDefaults.standard
        if let domain = Bundle.main.bundleIdentifier,
           let stored = defaults.persistentDomain(forName: domain)?.keys {
            for key in stored where !keys.contains(key) { defaults.removeObject(forKey: key) }
        }
        if scope == .account {
            // Back to the first-run flow: terms, then create an account.
            defaults.set(false, forKey: "hasCompletedAccountSetup")
        }
    }

    // MARK: - Files

    private static func directories() -> [URL] {
        let fm = FileManager.default
        return [
            fm.urls(for: .documentDirectory, in: .userDomainMask).first,
            fm.urls(for: .applicationSupportDirectory, in: .userDomainMask).first,
            fm.urls(for: .cachesDirectory, in: .userDomainMask).first,
            fm.temporaryDirectory,
        ].compactMap { $0 }
    }

    /// The profile file and its photo, kept for `.dataOnly`.
    static func preservedFiles(profile: PilotProfile) -> Set<String> {
        let fm = FileManager.default
        var kept: Set<String> = []
        if let support = fm.urls(for: .applicationSupportDirectory, in: .userDomainMask).first {
            kept.insert(support.appendingPathComponent("profile.json").standardizedFileURL.path)
            if let avatar = profile.avatarFileName, !avatar.isEmpty {
                kept.insert(support.appendingPathComponent("images", isDirectory: true)
                    .appendingPathComponent(avatar).standardizedFileURL.path)
            }
        }
        return kept
    }

    /// Deletes everything inside `directory` except the kept paths (and the
    /// folders that lead to them). The directory itself stays.
    static func sweep(_ directory: URL, keeping kept: Set<String>) {
        let fm = FileManager.default
        guard let items = try? fm.contentsOfDirectory(at: directory, includingPropertiesForKeys: nil) else { return }
        for item in items {
            let path = item.standardizedFileURL.path
            if kept.contains(path) { continue }
            if kept.contains(where: { $0.hasPrefix(path + "/") }) {
                sweep(item, keeping: kept)       // a folder holding something we keep
            } else {
                try? fm.removeItem(at: item)
            }
        }
    }
}
