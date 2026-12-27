import SwiftUI

@main
struct TailTrackApp: App {
    @State private var airports = AirportStore()
    @State private var fleet = FleetStore()
    @State private var logbook = LogbookStore()
    @State private var tracker = FlightTracker()
    @State private var profile = ProfileStore()
    @State private var pro = ProStore()
    @State private var radio = RadioPlayer()
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(airports)
                .environment(fleet)
                .environment(logbook)
                .environment(tracker)
                .environment(profile)
                .environment(pro)
                .environment(radio)
                .task {
                    AppLog.log("app", "launch \(ProblemReport.appVersion) (\(ProblemReport.appBuild))")
                    tracker.logbook = logbook
                    tracker.airports = airports
                    tracker.resumeInterruptedFlightIfAny()
                    // A Sign in with Apple revocation that didn't finish
                    // when the account was deleted.
                    await AppleRevocation.retryPendingIfNeeded()
                }
                .onChange(of: scenePhase) { _, phase in
                    switch phase {
                    case .background:
                        AppLog.log("app", "background")
                        AppLog.shared.flush()
                        tracker.appDidEnterBackground()
                    case .active:
                        AppLog.log("app", "active")
                        tracker.appBecameActive()
                        Task { await AppleRevocation.retryPendingIfNeeded() }
                    default: break
                    }
                }
        }
    }
}
