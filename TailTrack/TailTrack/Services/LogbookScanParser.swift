import Foundation

/// One logbook line read from a scanned page, editable before import.
struct ScannedEntry: Identifiable {
    let id = UUID()
    var include = true
    var date: Date
    var tailNumber: String
    var fromIdent: String
    var toIdent: String
    var hours: Double
}

/// Turns OCR'd logbook rows into entries. Pure and deterministic (no
/// camera, no Vision), so it can be unit tested.
enum LogbookScanParser {

    // MARK: - Registrations

    /// A hyphenated foreign registration: a 1–2 character nationality mark,
    /// a hyphen, then 2–5 characters (D-EABC, G-ZBKE, OO-SSX, C-GABC).
    private static let foreignRegistration = try! NSRegularExpression(
        pattern: #"(?<![A-Z0-9])([A-Z0-9]{1,2})-([A-Z0-9]{2,5})(?![A-Z0-9])"#)

    /// The first real aircraft registration in a scanned row, or nil. Only
    /// registrations count: US N-numbers (N12345, or 152TT written without
    /// the N) and hyphenated foreign marks. A bare number such as "25" is a
    /// date fragment or an hours column, never a tail number, and a stray
    /// word is never a registration.
    static func findRegistration(in rawLine: String) -> String? {
        let line = rawLine.uppercased()
        let whole = NSRange(line.startIndex..., in: line)

        for match in foreignRegistration.matches(in: line, range: whole) {
            guard let full = Range(match.range, in: line),
                  let prefix = Range(match.range(at: 1), in: line),
                  let suffix = Range(match.range(at: 2), in: line) else { continue }
            // Both halves need a letter, so dates like 9-12 or 05-25 never match.
            if line[prefix].contains(where: \.isLetter), line[suffix].contains(where: \.isLetter) {
                return String(line[full])
            }
        }

        let tokens = line.split(whereSeparator: { !$0.isLetter && !$0.isNumber }).map(String.init)
        for token in tokens where token.count >= 2 {
            guard token.contains(where: \.isLetter), token.contains(where: \.isNumber) else { continue }
            if NNumber.isValid(token) { return NNumber.normalize(token) }
        }
        return nil
    }

    // MARK: - Rows

    /// Heuristic row parser: a row becomes a candidate entry when it has a
    /// date plus at least one more logbook-shaped field (tail number,
    /// airport idents that exist in the database, or a decimal hours value).
    static func parse(rows: [String],
                      lookup: (String) -> Airport?,
                      now: Date = Date(),
                      calendar: Calendar = .current) -> [ScannedEntry] {
        // Year optional: many logbooks write "9/2" and put the year once at
        // the top of the column ("2025", then "2026" when it changes).
        // Slash or dash only, so an hours value like "1.3" never reads as a date.
        let dateRegex = try! NSRegularExpression(pattern: #"\b(\d{1,2})[/\-](\d{1,2})(?:[/\-](\d{2,4}))?\b"#)
        let yearRegex = try! NSRegularExpression(pattern: #"\b(20\d{2})\b"#)
        let hoursRegex = try! NSRegularExpression(pattern: #"\b(\d{1,2}\.\d)\b"#)
        var pageYear: Int?

        var results: [ScannedEntry] = []
        for row in rows {
            let line = row.uppercased()
            let range = NSRange(line.startIndex..., in: line)

            if let yearMatch = yearRegex.firstMatch(in: line, range: range),
               let r = Range(yearMatch.range(at: 1), in: line),
               dateRegex.firstMatch(in: line, range: range) == nil {
                pageYear = Int(line[r])
                continue
            }
            guard let dateMatch = dateRegex.firstMatch(in: line, range: range),
                  let date = date(from: dateMatch, in: line, fallbackYear: pageYear,
                                  now: now, calendar: calendar) else { continue }

            let tail = findRegistration(in: line) ?? ""

            let tokens = line.split(whereSeparator: { !$0.isLetter && !$0.isNumber }).map(String.init)
            var idents: [String] = []
            for token in tokens where (3...4).contains(token.count) && token != tail {
                if lookup(token) != nil && !idents.contains(token) {
                    idents.append(token)
                }
                if idents.count == 2 { break }
            }

            var hours = 0.0
            if let last = hoursRegex.matches(in: line, range: range).last,
               let r = Range(last.range(at: 1), in: line) {
                hours = Double(line[r]) ?? 0
            }

            let signals = (tail.isEmpty ? 0 : 1) + (idents.isEmpty ? 0 : 1) + (hours > 0 ? 1 : 0)
            guard signals >= 1 else { continue }

            results.append(ScannedEntry(
                date: date,
                tailNumber: tail,
                fromIdent: idents.first ?? "",
                toIdent: idents.count > 1 ? idents[1] : "",
                hours: hours
            ))
        }
        return results
    }

    private static func date(from match: NSTextCheckingResult, in line: String,
                             fallbackYear: Int?, now: Date, calendar: Calendar) -> Date? {
        func component(_ index: Int) -> Int? {
            Range(match.range(at: index), in: line).flatMap { Int(line[$0]) }
        }
        guard let month = component(1), let day = component(2),
              (1...12).contains(month), (1...31).contains(day) else { return nil }
        if var year = component(3) {
            if year < 100 { year += 2000 }
            guard (1990...2100).contains(year) else { return nil }
            return calendar.date(from: DateComponents(year: year, month: month, day: day, hour: 12))
        }
        // No year on the row: the page's year, else the most recent such
        // date that isn't in the future.
        let thisYear = calendar.component(.year, from: now)
        let year = fallbackYear ?? thisYear
        guard let dated = calendar.date(from: DateComponents(year: year, month: month, day: day, hour: 12)) else { return nil }
        if fallbackYear == nil, dated > now {
            return calendar.date(from: DateComponents(year: year - 1, month: month, day: day, hour: 12))
        }
        return dated
    }
}
