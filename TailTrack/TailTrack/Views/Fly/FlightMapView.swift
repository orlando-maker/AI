import SwiftUI
import MapKit

/// Shared map for live tracking and logbook detail: the flown track colored
/// by altitude band, the planned great-circle route, airport pins, the
/// aircraft's current position, and a follow-aircraft mode.
struct FlightMapView: View {
    let track: [TrackPoint]
    let departure: Airport?
    let destination: Airport?
    let currentPosition: CLLocationCoordinate2D?
    let currentTrackDeg: Double?
    let tailNumber: String
    var useHybridStyle = false
    /// Planned stops between departure and destination.
    var via: [Airport] = []
    /// Other aircraft to draw as a display-only traffic layer.
    var nearbyTraffic: [NearbyAircraft] = []

    @State private var camera: MapCameraPosition = .automatic
    @State private var followAircraft = false
    /// The map's current rotation and zoom, so the plane points the right
    /// way when the map is turned, and shrinks a little when zoomed way out.
    @State private var mapHeading: Double = 0
    @State private var mapDistance: Double = 0
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var plannedRoute: [CLLocationCoordinate2D] {
        let stops = ([departure] + via + [destination]).compactMap { $0 }
        guard stops.count >= 2 else { return [] }
        var coords: [CLLocationCoordinate2D] = []
        for i in 1..<stops.count {
            coords += GreatCircle.routePoints(from: stops[i - 1].coordinate,
                                              to: stops[i].coordinate)
        }
        return coords
    }

    // MARK: - Altitude-colored track segments

    private struct TrackSegment: Identifiable {
        let id: Int
        let coordinates: [CLLocationCoordinate2D]
        let color: Color
        /// A stretch with no ADS-B coverage, drawn dashed.
        var isGap = false
    }

    /// Low → high color ramp. Colors are assigned relative to THIS flight's
    /// altitude spread, so pattern work at 1,000 ft shows its climbs and
    /// descents just as vividly as a cross-country at 10,500.
    private static let rampColors: [Color] = [.green, .teal, .blue, .indigo, .purple]

    /// The flight's altitude spread, or nil when it's too small to color
    /// meaningfully (taxi-only, or no altitude data yet).
    private var altitudeRange: ClosedRange<Double>? {
        let altitudes = track.compactMap(\.altitudeFt)
        guard let low = altitudes.min(), let high = altitudes.max(),
              high - low >= 400 else { return nil }
        return low...high
    }

    private func bandIndex(_ altitudeFt: Double?, in range: ClosedRange<Double>?) -> Int {
        guard let altitudeFt, let range else { return 0 }
        let fraction = (altitudeFt - range.lowerBound) / (range.upperBound - range.lowerBound)
        return min(Self.rampColors.count - 1,
                   max(0, Int(fraction * Double(Self.rampColors.count))))
    }

    private var trackSegments: [TrackSegment] {
        guard track.count > 1 else { return [] }
        let range = altitudeRange
        var segments: [TrackSegment] = []
        var coords: [CLLocationCoordinate2D] = [track[0].coordinate]
        var currentBand = bandIndex(track[0].altitudeFt, in: range)
        var previous = track[0]
        for point in track.dropFirst() {
            // Silence this long is a hole in coverage (open ocean): close
            // the trail, draw the hole as a dashed line, and start again.
            if point.time.timeIntervalSince(previous.time) > FlightSegmenter.coverageGap {
                if coords.count > 1 {
                    segments.append(TrackSegment(id: segments.count,
                                                 coordinates: coords,
                                                 color: Self.rampColors[currentBand]))
                }
                segments.append(TrackSegment(id: segments.count,
                                             coordinates: [previous.coordinate, point.coordinate],
                                             color: .secondary,
                                             isGap: true))
                coords = [point.coordinate]
                currentBand = bandIndex(point.altitudeFt, in: range)
                previous = point
                continue
            }
            previous = point
            let pointBand = bandIndex(point.altitudeFt, in: range)
            coords.append(point.coordinate)
            if pointBand != currentBand {
                segments.append(TrackSegment(id: segments.count,
                                             coordinates: coords,
                                             color: Self.rampColors[currentBand]))
                coords = [point.coordinate]
                currentBand = pointBand
            }
        }
        if coords.count > 1 {
            segments.append(TrackSegment(id: segments.count,
                                         coordinates: coords,
                                         color: Self.rampColors[currentBand]))
        }
        return segments
    }

    /// Smaller when zoomed far out, full size up close.
    private var markerScale: Double {
        let near = 300_000.0, far = 3_000_000.0
        guard mapDistance > near else { return 1 }
        let t = min(1, (mapDistance - near) / (far - near))
        return 1 - 0.25 * t
    }

    var body: some View {
        let segments = trackSegments
        return Map(position: $camera) {
            if plannedRoute.count > 1 {
                MapPolyline(coordinates: plannedRoute)
                    .stroke(Color.secondary, style: StrokeStyle(lineWidth: 2, dash: [7, 7]))
            }

            // A soft dark casing under the colored trail keeps it crisp
            // over any terrain — city grid, water, or satellite imagery.
            ForEach(segments.filter { !$0.isGap }) { segment in
                MapPolyline(coordinates: segment.coordinates)
                    .stroke(Color.black.opacity(0.28),
                            style: StrokeStyle(lineWidth: 6, lineCap: .round, lineJoin: .round))
            }

            ForEach(segments) { segment in
                if segment.isGap {
                    // No coverage here: the aircraft flew this stretch, we
                    // just couldn't hear it. Follow the great circle.
                    MapPolyline(coordinates: segment.coordinates, contourStyle: .geodesic)
                        .stroke(Color.primary.opacity(0.6),
                                style: StrokeStyle(lineWidth: 2.5, lineCap: .round, dash: [1, 7]))
                } else {
                    MapPolyline(coordinates: segment.coordinates)
                        .stroke(segment.color,
                                style: StrokeStyle(lineWidth: 3.5, lineCap: .round, lineJoin: .round))
                }
            }

            if let departure {
                Annotation(departure.ident, coordinate: departure.coordinate) {
                    Image(systemName: "airplane.departure")
                        .font(.caption)
                        .padding(5)
                        .background(.background, in: Circle())
                        .overlay(Circle().strokeBorder(Color.secondary.opacity(0.4)))
                }
            }

            if let destination {
                Annotation(destination.ident, coordinate: destination.coordinate) {
                    Image(systemName: "airplane.arrival")
                        .font(.caption)
                        .padding(5)
                        .background(.background, in: Circle())
                        .overlay(Circle().strokeBorder(Color.secondary.opacity(0.4)))
                }
            }

            ForEach(via, id: \.ident) { stop in
                Annotation(stop.ident, coordinate: stop.coordinate) {
                    Image(systemName: "mappin")
                        .font(.caption2)
                        .padding(4)
                        .background(.background, in: Circle())
                        .overlay(Circle().strokeBorder(Color.secondary.opacity(0.4)))
                }
            }

            // Display-only traffic: never a substitute for see-and-avoid
            // or ATC — just situational flavor from the same open networks.
            ForEach(nearbyTraffic) { traffic in
                Annotation(traffic.label,
                           coordinate: CLLocationCoordinate2D(latitude: traffic.latitude,
                                                              longitude: traffic.longitude)) {
                    VStack(spacing: 1) {
                        Image(systemName: "airplane")
                            .font(.system(size: 10, weight: .bold))
                            .foregroundStyle(.white)
                            .rotationEffect(.degrees((traffic.trackDeg ?? 0) - 90 - mapHeading))
                            .padding(3.5)
                            .background(Color(white: 0.28).opacity(0.85), in: Circle())
                            .overlay(Circle().strokeBorder(.white.opacity(0.6), lineWidth: 1))
                        if let alt = traffic.altitudeFt {
                            Text(Format.feet(alt))
                                .font(.system(size: 8, weight: .bold))
                                .monospacedDigit()
                                .padding(.horizontal, 4)
                                .padding(.vertical, 1)
                                .background(.thinMaterial, in: Capsule())
                        }
                    }
                }
            }

            if let currentPosition {
                Annotation(tailNumber, coordinate: currentPosition, anchor: .center) {
                    AircraftMarker(headingDeg: currentTrackDeg, mapHeading: mapHeading)
                        .scaleEffect(markerScale)
                }
            }
        }
        .mapStyle(useHybridStyle
                  ? .hybrid(elevation: .realistic)
                  : .standard(elevation: .realistic, emphasis: .muted,
                              pointsOfInterest: .excludingAll))
        .mapControls {
            MapCompass()
            MapScaleView()
        }
        .overlay(alignment: .topLeading) {
            if let range = altitudeRange {
                HStack(spacing: 5) {
                    Text(Format.feet(range.lowerBound))
                    LinearGradient(colors: Self.rampColors,
                                   startPoint: .leading, endPoint: .trailing)
                        .frame(width: 42, height: 5)
                        .clipShape(Capsule())
                    Text(Format.feet(range.upperBound))
                }
                .font(.system(size: 9, weight: .semibold))
                .monospacedDigit()
                .foregroundStyle(.secondary)
                .padding(.horizontal, 8)
                .padding(.vertical, 5)
                .floatingGlass(Capsule())
                .padding(8)
            }
        }
        .overlay(alignment: .bottomTrailing) {
            if currentPosition != nil {
                Button {
                    followAircraft.toggle()
                    if followAircraft {
                        updateFollowCamera(animated: true)
                    } else {
                        withAnimation(reduceMotion ? nil : Motion.camera) { camera = .automatic }
                    }
                } label: {
                    Image(systemName: followAircraft ? "location.fill.viewfinder" : "location.viewfinder")
                        .font(.body.weight(.semibold))
                        .contentTransition(.symbolEffect(.replace))
                        .padding(9)
                        .floatingGlass(Circle())
                        .foregroundStyle(followAircraft ? Theme.accent : Color.primary)
                }
                .buttonStyle(.pressableControl)
                .sensoryFeedback(.selection, trigger: followAircraft)
                .padding(10)
            }
        }
        .onMapCameraChange { context in
            mapHeading = context.camera.heading
            mapDistance = context.camera.distance
        }
        .onChange(of: currentPosition?.latitude) { _, _ in
            updateFollowCamera(animated: true)
        }
    }

    private func updateFollowCamera(animated: Bool) {
        guard followAircraft, let currentPosition else { return }
        let newCamera = MapCameraPosition.camera(
            MapCamera(centerCoordinate: currentPosition, distance: 45_000)
        )
        if animated {
            withAnimation(reduceMotion ? nil : Motion.camera) { camera = newCamera }
        } else {
            camera = newCamera
        }
    }
}

/// The aircraft on the map: a small plane glyph (about the size other
/// flight trackers use) pointing along its track. The heading is relative
/// to the map, so turning the map keeps the nose pointing the right way.
struct AircraftMarker: View {
    /// True track over the ground, in degrees; nil points east.
    let headingDeg: Double?
    let mapHeading: Double

    var body: some View {
        Image(systemName: "airplane")
            .font(.system(size: 14, weight: .bold))
            .foregroundStyle(.white)
            .rotationEffect(.degrees((headingDeg ?? 90) - 90 - mapHeading))
            .padding(4.5)
            .background(Theme.accent, in: Circle())
            .overlay(Circle().strokeBorder(.white, lineWidth: 1.5))
            .shadow(color: .black.opacity(0.3), radius: 2, y: 1)
    }
}
