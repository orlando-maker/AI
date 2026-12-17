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
                    tracker.logbook = logbook
                    tracker.airports = airports
                    tracker.resumeInterruptedFlightIfAny()
                }
                .onChange(of: scenePhase) { _, phase in
                    switch phase {
                    case .background: tracker.appDidEnterBackground()
                    case .active: tracker.appBecameActive()
                    default: break
                    }
                }
        }
    }
}
