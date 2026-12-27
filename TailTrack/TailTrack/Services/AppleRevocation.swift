import Foundation
import Security

/// Minimal Keychain wrapper for the two small secrets TailTrack keeps for
/// Sign in with Apple. Items are device-only and never leave the phone
/// except to be sent to the revocation service you configure.
enum Keychain {
    private static let service = "com.orlandonell.tailtrack.signin"

    private static func query(_ account: String) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword,
         kSecAttrService as String: service,
         kSecAttrAccount as String: account]
    }

    static func set(_ value: String, account: String) {
        remove(account: account)
        var item = query(account)
        item[kSecValueData as String] = Data(value.utf8)
        item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(item as CFDictionary, nil)
    }

    static func get(account: String) -> String? {
        var item = query(account)
        item[kSecReturnData as String] = true
        item[kSecMatchLimit as String] = kSecMatchLimitOne
        var out: CFTypeRef?
        guard SecItemCopyMatching(item as CFDictionary, &out) == errSecSuccess,
              let data = out as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    static func remove(account: String) {
        SecItemDelete(query(account) as CFDictionary)
    }
}

/// Revokes a user's Sign in with Apple token when they delete their
/// account, as Apple requires (https://developer.apple.com/documentation/sign_in_with_apple/revoke_tokens).
///
/// Apple's revoke call needs a client secret signed with a private key that
/// must never ship in the app, so TailTrack talks to a tiny serverless
/// function you host (see docs/APPLE_REVOCATION_SETUP.md and
/// Scripts/apple-revocation-worker). The app side is complete and stays
/// dormant until `TTAppleRevocationURL` in project.yml is set:
///
/// * On sign-in the one-time authorization code is sent to `<url>/token`,
///   which exchanges it for a refresh token. The app keeps that token in the
///   Keychain. (The code is only valid for five minutes, so it can't be saved
///   for later.)
/// * On Delete Account the token is moved to a "pending" Keychain slot and
///   `<url>/revoke` is called. Deleting the account never waits for, or fails
///   because of, this call. If it can't finish, the pending token stays in the
///   Keychain and is retried at the next launch and whenever the app returns
///   to the foreground.
@MainActor
enum AppleRevocation {

    enum Outcome {
        /// Apple confirmed the token was revoked.
        case revoked
        /// Nothing to revoke (never signed in with Apple, or the service
        /// isn't configured so no token was ever stored).
        case nothingToRevoke
        /// The call failed; it will be retried automatically.
        case pendingRetry
    }

    private static let activeAccount = "apple.refreshToken"
    private static let pendingAccount = "apple.pendingRevoke"
    private static var lastAttempt: Date?
    private static var isAttempting = false

    /// The revocation service, or nil until configured.
    static var baseURL: URL? {
        let raw = (Bundle.main.object(forInfoDictionaryKey: "TTAppleRevocationURL") as? String) ?? ""
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : URL(string: trimmed)
    }

    static var isConfigured: Bool { baseURL != nil }

    /// True when a revocation is waiting to be retried.
    static var hasPending: Bool { Keychain.get(account: pendingAccount) != nil }

    // MARK: - Sign-in

    /// Call right after Sign in with Apple succeeds, with the credential's
    /// `authorizationCode`. Failures are ignored: signing in must never fail
    /// because the revocation service is down.
    static func registerSignIn(authorizationCode: Data?) async {
        guard let base = baseURL,
              let authorizationCode,
              let code = String(data: authorizationCode, encoding: .utf8), !code.isEmpty else { return }
        guard let data = await post(base.appendingPathComponent("token"), body: ["authorizationCode": code]),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let token = json["refreshToken"] as? String, !token.isEmpty else { return }
        Keychain.set(token, account: activeAccount)
    }

    // MARK: - Account deletion

    /// Queues the revocation and tries once. Safe to call whether or not the
    /// user ever signed in with Apple.
    @discardableResult
    static func revokeForAccountDeletion() async -> Outcome {
        if let token = Keychain.get(account: activeAccount) {
            Keychain.set(token, account: pendingAccount)
            Keychain.remove(account: activeAccount)
        }
        guard hasPending else { return .nothingToRevoke }
        return await attemptPending(force: true)
    }

    /// Retries a revocation that didn't finish. Cheap when nothing is
    /// pending; at most one attempt every 15 minutes.
    @discardableResult
    static func retryPendingIfNeeded() async -> Outcome {
        guard hasPending else { return .nothingToRevoke }
        return await attemptPending(force: false)
    }

    private static func attemptPending(force: Bool) async -> Outcome {
        guard let token = Keychain.get(account: pendingAccount) else { return .nothingToRevoke }
        guard let base = baseURL else { return .pendingRetry }
        if !force, let last = lastAttempt, Date().timeIntervalSince(last) < 15 * 60 { return .pendingRetry }
        guard !isAttempting else { return .pendingRetry }
        isAttempting = true
        defer { isAttempting = false }
        lastAttempt = Date()

        if await post(base.appendingPathComponent("revoke"), body: ["token": token]) != nil {
            Keychain.remove(account: pendingAccount)
            AppLog.log("signin", "Apple token revoked")
            return .revoked
        }
        AppLog.log("signin", "Apple revocation failed; will retry")
        return .pendingRetry
    }

    // MARK: - Networking

    /// POSTs JSON; returns the body only for a 2xx answer.
    private static func post(_ url: URL, body: [String: String]) async -> Data? {
        var request = URLRequest(url: url, timeoutInterval: 15)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try? JSONSerialization.data(withJSONObject: body)
        guard let (data, response) = try? await URLSession.shared.data(for: request),
              let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else { return nil }
        return data
    }
}
