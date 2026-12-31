# Revoking Sign in with Apple when an account is deleted

Apple's rule (App Store Review Guideline 5.1.1(v) and the Sign in with Apple
guidelines): an app that lets people sign in with Apple and lets them delete
their account must also **revoke the Apple token** when the account is deleted.

## The problem

Revoking is one HTTPS call to `https://appleid.apple.com/auth/revoke`. It needs a
**client secret**: a short-lived JWT signed (ES256) with your Sign in with Apple
private key (a `.p8` file). Anything inside the app can be extracted from the
app, so that key must not be in it. Something you control has to do the signing.

## What is already built (app side)

Everything on the phone is done and stays dormant until you set a URL:

| Piece | Where |
|---|---|
| Sends the one-time sign-in code to your function, stores the returned refresh token in the Keychain | `Services/AppleRevocation.swift` → `registerSignIn` (called from the sign-in buttons in `ProfileView` and `CreateAccountView`) |
| On **Delete Account**, moves the token to a "pending" Keychain slot and calls `/revoke` | `AppleRevocation.revokeForAccountDeletion()`, called by `DataEraser` |
| Never blocks deletion; retries later | pending token stays in the Keychain (it survives the data wipe), retried at launch and whenever the app comes to the foreground, at most every 15 min |
| Config | `TTAppleRevocationURL` in `project.yml` (empty = off) |

Why the app sends the sign-in code at sign-in time: Apple's authorization code is
valid for **5 minutes**, and you can only revoke after exchanging it for a refresh
token. So the exchange has to happen right when the user signs in.

## What you need to host

Two tiny endpoints (reference implementation in
`Scripts/apple-revocation-worker/worker.js`, about 100 lines, stores and logs
nothing):

* `POST /token   {"authorizationCode": "…"}` → `{"refreshToken": "…"}`
* `POST /revoke  {"token": "…"}` → `{"revoked": true}`

## Options

| Option | Cost (at TailTrack scale) | Effort | Notes |
|---|---|---|---|
| **Cloudflare Workers** (recommended, code provided) | Free plan: 100,000 requests/day. $0. | ~20 min | Secrets stored encrypted; no server to maintain; free `*.workers.dev` URL. |
| AWS Lambda + Function URL | Free tier: 1M requests/month. $0. | ~45 min | Needs an AWS account; port `worker.js` to Node (`crypto.sign` with `dsaEncoding: 'ieee-p1363'`). |
| Google Cloud Functions / Firebase Functions | Needs a billing account (Blaze); generous free quota, usually $0. | ~45 min | Same port as Lambda. |
| Vercel / Netlify functions | Free hobby tier. $0. | ~30 min | Same port; check their terms for non-commercial limits (the app is commercial). |
| Your own server | Whatever it costs you | most | Not worth it for two endpoints. |

Prices and free tiers change; confirm on each provider's pricing page before you
rely on them. Your Apple Developer Program fee ($99/year) is already required.

## Setup (Cloudflare Workers)

1. **Create the key.** developer.apple.com → Certificates, Identifiers & Profiles
   → *Keys* → **+** → name it "TailTrack Sign in with Apple", tick **Sign in with
   Apple**, *Configure* → choose the TailTrack App ID → Save → Continue → Register →
   **Download** the `.p8` (you can only download it once; back it up like your
   other keys, never commit it). Note the **Key ID** (10 characters).
2. **Know your IDs.** Team ID `QS536ZUHC4`; client ID = the app's bundle ID
   `com.orlandonell.tailtrack` (already in `wrangler.toml`).
3. **Install Wrangler** (Cloudflare's CLI) and sign in:
   `npm install -g wrangler && wrangler login` (free Cloudflare account).
4. **Configure.** In `Scripts/apple-revocation-worker/wrangler.toml` replace
   `APPLE_KEY_ID`.
5. **Store the private key as a secret** (not in the file):
   ```
   cd Scripts/apple-revocation-worker
   wrangler secret put APPLE_PRIVATE_KEY < /path/to/AuthKey_XXXXXXXXXX.p8
   ```
6. **Deploy:** `wrangler deploy`. It prints a URL like
   `https://tailtrack-apple.<your-subdomain>.workers.dev`.
7. **Check the signing code offline** (does not contact Apple): `node selftest.mjs`.
8. **Point the app at it:** set `TTAppleRevocationURL: "https://tailtrack-apple.<…>.workers.dev"`
   in `project.yml`, run `xcodegen generate`, build, and ship the build.
9. **Test on a real device** (needs a paid team and a real Apple ID): sign in with
   Apple in the app, then Profile → Delete Account. In iOS Settings → \[your
   name\] → Sign-In & Security → *Sign in with Apple*, TailTrack should no
   longer be listed. If you're offline during deletion, reconnect and reopen the
   app; the pending revocation is retried.

## Things to know

* **Existing users.** Anyone who signed in with Apple before this version has no
  stored refresh token, so the app can't revoke for them. They can remove TailTrack
  themselves in iOS Settings → \[name\] → Sign-In & Security → Sign in with Apple →
  TailTrack → Stop Using Apple ID. (Users who sign in again after updating are covered.)
* **Privacy policy.** Once the URL is set, your function briefly receives the
  sign-in code or token (it stores nothing). Add a line to the privacy policy's
  third-party list (`Utilities/LegalDocuments.swift` and the website) before you
  ship, and bump `LegalDocuments.version` if you want users to re-accept it. I did
  not change the legal text.
* **Abuse.** Revoking needs a valid token for a real user, so the endpoints can't
  be used to harm anyone else's account. You can still add Cloudflare rate-limiting
  rules to the Worker for tidiness.
* **App Review.** In the review notes mention that Delete Account revokes the Apple
  token through your own service and that the account data is erased on-device.
* **Not configured?** The app still deletes everything locally and signs out; it
  just can't revoke the Apple token, which the user can do in iOS Settings as above.
