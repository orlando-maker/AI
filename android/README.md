# TailTrack: Flight Logbook — Android

Native Android port of the iOS app in `../TailTrack`: Kotlin + Jetpack Compose, `minSdk 26`, `targetSdk 36`,
application ID `com.orlandonell.tailtrack`, version `1.0` (code 1). The iOS project is untouched.

> **Status:** `assembleDebug`, `bundleRelease` and the unit tests build and pass in CI-style command-line builds.
> The app has **not been run on a device or emulator yet** (the build sandbox has no KVM). Do a smoke test on a real
> phone (section 3) before you upload anything.

---

## 1. Architecture

```
app/src/main/java/com/orlandonell/tailtrack/
  model/      Serializable data classes (Flight, TrackPoint, Aircraft, PilotProfile, RadioLogEntry …) + derived flight stats
  domain/     Pure Kotlin, no Android types, unit-tested: FlightPhaseDetector, FlightSegmenter, NNumber/ICAO hex,
              ForeignRegistration, AtisDecoder, LogbookScanParser, FlightExport (GPX/CSV), GreatCircle, Achievements, Format
  data/       AdsbClient (adsb.lol v2 + tar1090 traces), WeatherService (METAR/TAF), AtisService (datis.clowd.io),
              FrequencyDirectory + AirportStore (OurAirports), OpenImageClient (Openverse), LogbookScanner (ML Kit),
              PastFlightPaths, Room database, DataStore settings, photo storage
  tracking/   FlightTracker (StateFlow engine), ActiveFlightFile (resume after process death)
  service/    TrackingService (foreground, dataSync), RadioPlaybackService (Media3 session), RadioController, Notifier
  billing/    ProStore (Google Play Billing 7)
  ui/         Compose screens, TailMap (MapLibre), theme, navigation, share-card renderer
```

* **State:** one `AppContainer` (hand-rolled service locator created in `TailTrackApp`) owns the Room DB, DataStore,
  stores and the `FlightTracker`. Screens collect `StateFlow`s; no ViewModel framework is needed because all long-lived
  state lives in the container.
* **Persistence (all local):** flights and aircraft are JSON documents in Room (sortable columns + a JSON body, so the
  models can evolve like the iOS JSON files). Profile and settings are in DataStore. The airport database is a bundled
  starter list plus a monthly-refreshed OurAirports download. Photos live in app-private storage.
* **Tracking engine:** a straight port of the iOS `FlightTracker` and `FlightPhaseDetector` rule set (60 s freshness,
  ≥55 kt airborne, 20 s sustained ground over ≥2 reports, 8 min signal loss, 10 min touch-and-go watch, mid-flight
  backfill from the trace archives, catch-up replay after the app was away, crash/process-death resume). The same test
  scenarios as the iOS suite run in `FlightPhaseDetectorTest`.
* **Maps:** MapLibre Native (no Google Maps key). Standard style is OpenFreeMap (keyless). Track = GeoJSON lines coloured by
  altitude band relative to the flight's own spread, dashed grey across coverage gaps, heading-rotated aircraft symbol
  (`icon-rotate`, map-aligned), planned route dotted, nearby traffic layer. Share cards are drawn with `android.graphics.Canvas`.
* **Pro / billing:** `ProStore` wraps Play Billing 7 with the same product IDs as iOS. Entitlement is re-queried on every
  app start and cached so Pro colours don't flash back to orange.
* **Scanning:** CameraX (or gallery pick) → ML Kit on-device text recognition → rows grouped by vertical position → the same
  date/tail/airport/hours row parser as iOS, with a review screen before import.
* **Radio:** Media3 `MediaSessionService` plays the pilot's own receiver streams with a media notification.

### Differences from iOS (all small)

| iOS | Android |
|---|---|
| Live Activity / Dynamic Island | Ongoing foreground-service notification (progress bar, alt, speed, ETA, "Updated hh:mm"). On Android 16+ it also requests the Live Updates "promoted ongoing" treatment. |
| `beginBackgroundTask` + 8 h activity limit | `dataSync` foreground service. Android 15+ caps `dataSync` at **6 h per 24 h**; when the system times it out the app saves the flight, posts a "Tracking paused" notification, and the existing catch-up replay fills the gap on return. |
| MapKit (satellite built in) | MapLibre. **Satellite imagery needs a tile provider you license** (see config); without one the satellite toggle is hidden. |
| Sign in with Apple / Google | Optional Google Sign-In via Credential Manager (needs a web client ID; button hidden when blank). Local profile is always the default. |
| Game Center | Local achievements with stable `tailtrack.*` IDs, ready to wire to Play Games Services later (the PGS SDK needs a Play Games project ID and crashes without one, so it is intentionally not linked). |
| StoreKit offer-code redeem | "Redeem Code" opens Google Play's redeem page. The hidden-hangar easter eggs still work and point at Play promo codes. |
| Vision OCR | ML Kit text recognition. A bare number like `25` is no longer mistaken for a tail number when scanning. |
| iMessage compose | Opens the SMS app with the text prefilled (you tap Send). |
| Delete Account | Same: removes the profile and sign-in link. Extra "Erase all TailTrack data" wipes logbook, aircraft, photos and settings too (handy for Play's data-deletion expectations). |
| Debug "Force Pro" | Same, debug builds only. |

No location permission is requested anywhere. Cleartext HTTP is allowed only because pilots' own receivers are often on a LAN
(`http://192.168…`); every built-in service uses HTTPS.

---

## 2. Configuration (nothing secret is committed)

Optional keys go in `android/local.properties`, `~/.gradle/gradle.properties`, or environment variables
(see `local.properties.example`):

| Key | Used for | If blank |
|---|---|---|
| `GOOGLE_WEB_CLIENT_ID` | Google Sign-In (OAuth **Web** client ID from Google Cloud Console; the Android client with your package + SHA-1s must also exist in the same project) | Google buttons hidden |
| `SATELLITE_TILE_URL` / `SATELLITE_ATTRIBUTION` | Pro satellite map, e.g. `https://…/{z}/{x}/{y}?key=…` from a provider whose licence allows your use | Satellite toggle hidden, standard map |

Release signing: copy `keystore.properties.example` → `keystore.properties` (git-ignored). Without it `bundleRelease` produces an
**unsigned** AAB, which is fine for CI; Play App Signing only needs an upload-key-signed bundle.

---

## 3. Run and test

Requirements: Android Studio (Ladybug or newer) or command line with JDK 17+ and the Android SDK (platform 36, build-tools 36).

```bash
cd android
export ANDROID_HOME=/path/to/Android/Sdk      # or put sdk.dir in local.properties
./gradlew :app:testDebugUnitTest              # 29 unit tests
./gradlew :app:assembleDebug                  # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:installDebug                   # with a device/emulator connected
./gradlew :app:bundleRelease                  # app/build/outputs/bundle/release/app-release.aab
```

Smoke-test checklist on a device or emulator (API 26–36; use a *Google Play* system image for billing):

1. First launch → agree to terms → create profile (name only) → five tabs appear.
2. Aircraft → Add My Aircraft (`N152TT`, type C152) → Fly → pick it → Start Tracking. Allow notifications.
   It will say "Not broadcasting yet" unless that plane is transmitting. To see the live UI right now, use **Crew Mode**
   (Settings → debug **Force Pro** in debug builds) and enter any airline flight currently in the air, e.g. `DAL123` or `UAL1`.
3. Press Home while tracking: the foreground notification keeps updating. Reopen: "Caught up…" appears if time passed.
4. Logbook → + → Add Past Flight; open it → "Find the flight path" (Pro) for a day the plane flew.
5. Settings → Customize: accent colours and app icons (Pro); Delete Account on Profile returns to account creation.
6. Billing: upload to **Internal testing**, add yourself as a license tester, install from the Play link; the paywall lists
   all three products with the 7-day trial text.

---

## 4. Google Play Console checklist

**App setup**
- [ ] Create the app: name *TailTrack: Flight Logbook*, default language English (US), App, Free (with in-app purchases).
- [ ] App content: privacy policy URL `https://tailtrackapp.com/privacy`; ads: **No**; target audience **13+** (not for children);
      content rating questionnaire (no violence, user-generated content = none shared with others); news app: No; government app: No.
- [ ] Data safety form (see below).
- [ ] **Foreground service declarations** (Policy → App content): `dataSync` — "keeps polling public ADS-B networks for the aircraft the
      user chose to track and shows an ongoing flight notification"; `mediaPlayback` — "plays the user's own radio receiver stream".
      Play asks for a short demo video of each: record starting a track and pressing Home, and playing a receiver.
- [ ] Permissions declaration: only INTERNET, ACCESS_NETWORK_STATE, POST_NOTIFICATIONS, FOREGROUND_SERVICE(+DATA_SYNC, MEDIA_PLAYBACK),
      POST_PROMOTED_NOTIFICATIONS, CAMERA (optional hardware), BILLING. **No location.**
- [ ] Store listing: reuse `../TailTrack/APP_STORE_LISTING.md` copy; add 512×512 icon, 1024×500 feature graphic, ≥2 phone screenshots.
- [ ] Mention the data disclaimer in the full description: "not for navigation, traffic avoidance, or flight decisions".

**Signing**
- [ ] Generate an upload key: `keytool -genkeypair -v -keystore tailtrack-upload.jks -alias tailtrack-upload -keyalg RSA -keysize 4096 -validity 10000`
      and store it (and passwords) somewhere safe — **never commit it**.
- [ ] Enrol in **Play App Signing** on first upload; put the upload key in `keystore.properties`; run `./gradlew :app:bundleRelease`; upload the AAB.

**Monetization → Products** (IDs must match exactly)
- [ ] Subscription `com.orlandonell.tailtrack.pro.monthly` — base plan auto-renewing every **1 month**, **$2.99**; add an offer
      *New customer acquisition → Free trial → 7 days* (eligibility: new subscribers).
- [ ] Subscription `com.orlandonell.tailtrack.pro.yearly` — base plan **1 year**, **$19.99**; same 7-day free-trial offer.
- [ ] In-app product `com.orlandonell.tailtrack.pro.lifetime` — one-time (non-consumable), **$49.99**. Activate all three.
- [ ] Add license testers (Settings → License testing) and test on the Internal testing track. Restore Purchases on the paywall and in Settings
      re-queries Play for the signed-in Google account.
- [ ] Optional: create promo codes for the "secret hangar" easter egg (FLAPS30 flow).

**Release path**
- [ ] Internal testing → Closed testing. New *personal* developer accounts currently must run a closed test with 12+ testers for 14 days before
      production access; verify the current requirement in Play Console.
- [ ] Keys to obtain (all optional): Google Cloud OAuth Web client ID (Google Sign-In); a satellite tile provider key (Pro satellite maps).

**Data safety form — suggested answers** (confirm against the live form; policy wording changes)
- *Data collected by the developer:* **none**. There is no TailTrack server; profile, logbook, aircraft and photos stay on the device and are excluded
  from cloud backup/device transfer.
- *Data shared:* none by the developer. The app sends lookups straight from the phone to public services: aircraft hex/registration → adsb.lol;
  airport codes → aviationweather.gov and datis.clowd.io; a photo search phrase → Openverse only when the user taps "Find Open Photo"; the user's own
  receiver URL only when they press play. These carry no name, profile or logbook. If you want to be conservative, declare *App activity → Other actions*
  as shared with service providers, required for core functionality, not linked to identity, and processed ephemerally.
- Optional Google Sign-In: account identifier stored only on device. Purchases are handled by Google Play.
- *Security:* data encrypted in transit (HTTPS); users can request deletion — in-app **Delete Account** and **Erase all TailTrack data** (Profile tab);
  for the "account deletion URL" field use `https://tailtrackapp.com/privacy` (the policy explains there is no server-side account).

---

## 5. Known limits / what to verify

- Not yet exercised on a device/emulator; billing can only be validated through Play's testing tracks.
- Foreground tracking is subject to Android's `dataSync` 6-hour limit (handled gracefully) and OEM battery optimisation; users on aggressive
  OEM skins may need to exempt TailTrack from battery optimisation.
- OpenFreeMap and OpenStreetMap attribution is shown by MapLibre's attribution control data; keep the adsb.lol (ODbL) and OurAirports credits in
  Settings → Legal → Acknowledgements (included).
- Play Games Services leaderboards/achievements are not wired (see differences).
