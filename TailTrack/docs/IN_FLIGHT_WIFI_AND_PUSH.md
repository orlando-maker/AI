# Messaging-only Wi-Fi and server push: proposal

Status: research and proposal. Nothing in this document is built. Written for
TailTrack 1.1 planning (December 2026).

## 1. What problem this solves

TailTrack polls adsb.lol from the phone. That needs normal internet. Many
airlines sell or give away "messaging-only" Wi-Fi, which lets iMessage and
WhatsApp through but not ordinary web traffic. On those flights the phone
cannot poll, so the Live Activity and the map freeze. (The ETA countdown
keeps ticking, because the system draws it from a fixed end time.)

## 2. Why Flighty keeps working there

Apple delivers push notifications over the same connection iMessage uses.
Airlines that allow iMessage on their free tier therefore usually let Apple
push messages through too. Flighty's help center says it uses this to keep
Live Activities current on messaging Wi-Fi, and the 2022 launch coverage said
the same: the app cannot load data, but a server can push a small Live
Activity update (4 KB maximum) to the phone.
Sources: [Six Colors](https://sixcolors.com/link/2022/11/live-activities-push-notifications-and-imessage-on-airplanes/),
[9to5Mac](https://9to5mac.com/2022/11/21/flighty-tracking-update-app-airplane-mode/),
[Flighty help](https://flighty.com/help/live-activities-widgets).

Caveats: it depends on the airline's configuration, so it is "often", not
"always". The 2022 airline list is out of date. Test on real flights before
promising anything in the App Store listing.

## 3. Proposed architecture

```
 iPhone (TailTrack)                  TailTrack server                 Apple
 ------------------                  ----------------                 -----
 start tracking  -- HTTPS -------->  register(flight, push token)
 (before takeoff, on normal Wi-Fi)   poll adsb.lol in batches
                                     detect takeoff / landing
                                     build 4 KB state  ------------>  APNs (liveactivity)
 Live Activity + widgets  <-----------------------------------------  push over the
 update with no internet                                              messaging path
```

**On the phone (changes to the app)**
- Request the Live Activity with `pushType: .token` and read
  `pushTokenUpdates`. Send the token to the server with the flight (aircraft
  hex, route, ETA) when tracking starts, which happens on normal internet
  before the plane leaves the gate.
- Support push-to-start tokens (iOS 17.2 and later) so the server can start a
  new Live Activity itself. This also matters because one activity runs for a
  limited time (Apple documents about 8 hours, plus time on the Lock Screen
  afterwards; verify the exact numbers), and long-haul flights are longer.
- Keep the current local updates. Push is added on top. If the server is
  unreachable, the app behaves as it does today.
- Home Screen widgets could use WidgetKit push updates (introduced with
  iOS 26; verify the minimum version before relying on it).

**On the server**
- A small service that holds, for each active flight: the hex, the push token,
  the route, and the last state sent.
- Polls adsb.lol for all active flights in one batched request (the readsb API
  accepts several hex codes at once), every 15 to 30 seconds.
- Reuses the app's takeoff/landing logic (`FlightPhaseDetector`) rewritten for
  the server, so phone and server agree on phases.
- Sends a Live Activity update through APNs HTTP/2 with token authentication
  (the .p8 key from the paid developer account): `apns-push-type:
  liveactivity`, topic `<bundle id>.push-type.liveactivity`, payload =
  `ContentState` JSON plus `timestamp`, `stale-date`, `event`.
- Ends the activity and deletes the flight record at landing.
- Optional alert pushes for takeoff and landing (ordinary notifications).

**Limits that stay**
- Over the ocean nobody receives the aircraft. The server has exactly the same
  coverage holes as the phone, so the track still shows gaps (now drawn
  dashed). Push does not fix coverage.
- Apple limits how often Live Activity pushes are shown (a budget that can be
  exhausted, and Low Power Mode makes it stricter). Plan on a few updates per
  few minutes at most, and use low priority for routine updates, with
  high priority only for takeoff, landing and diversion. Exact limits are not
  published precisely; measure on devices.
- The user must have Live Activities and Background App Refresh enabled.

## 4. What it would cost to run

Estimates, not quotes.

| Scale | Server | Data | Roughly per month |
|---|---|---|---|
| Launch, up to ~100 flights at once | one small VM or a serverless worker | adsb.lol, batched, about 3 requests per second | $5 to $15 |
| Growing, ~1,000 flights at once | small cluster with a queue and a database | batched requests, need adsb.lol's agreement or paid data | $30 to $100 |
| Large | dedicated service | commercial ADS-B data feed | quote needed |

APNs itself is free. The paid developer account is already needed. The real
cost is engineering and on-call time, and the data license: adsb.lol is free
and community-run, so ask them before putting a server behind a paid app, and
keep the ODbL attribution.

## 5. App Review and privacy implications

- **Data collection changes.** Today the policy and the App Store answer say
  "Data Not Collected". A server stores a push token and a tail number or
  aircraft code for each active flight. The App Privacy answers would need to
  declare identifiers (the push token) and the flight information (not linked
  to an identity, not used for tracking, no account). The privacy policy
  sections on what we collect, share and retain must be rewritten before
  release.
- **Minimize it.** Keep only the token, the hex and the route; delete at
  landing plus a short grace period; no accounts; TLS only; protect the
  register endpoint (App Attest or an app-signed token) so strangers cannot
  make the server poll arbitrary aircraft or send pushes.
- **Review.** Server-driven Live Activity updates are a normal, documented
  use. Reviewers will want to know why a server exists, so the review notes
  should say so, and the feature must work (or fail gracefully) without it.
- **No disguising traffic.** Only send small, genuine Live Activity updates
  through APNs, the channel Apple designed for this. Do not tunnel data
  through push, do not mimic messaging apps, and do not try to get other
  connections through the airline's filter. Airline Wi-Fi terms apply, and an
  airline may change its filtering at any time.
- Terms of Service and the in-app text would need a short section on the
  server and on third-party data.

## 6. Recommendation and phases

1. **1.1 (this release, no server).** Fill gaps when the app returns, show the
   whole flight when tracking starts mid-flight, mark stale Live Activities.
2. **Prototype (about 2 weeks).** A server for one flight, push token
   registration, and a test on a real flight with messaging Wi-Fi to see
   whether updates arrive.
3. **MVP (about 4 more weeks).** Batching, takeoff/landing on the server,
   push-to-start, deletion, privacy changes, App Attest.
4. **Widgets, polish, scale** based on what the prototype shows.

Open questions: Will adsb.lol allow a server doing this? Which airlines pass
APNs now? How does the update budget behave on a 6-hour flight? Is it worth
making this a Pro feature?
