import XCTest
@testable import TailTrack

final class LogbookScanParserTests: XCTestCase {

    private func reg(_ line: String) -> String? { LogbookScanParser.findRegistration(in: line) }

    private func airport(_ ident: String) -> Airport {
        Airport(ident: ident, name: ident, latitude: 37.5, longitude: -122.2, elevationFt: nil,
                iata: nil, municipality: nil, region: nil, kind: nil)
    }

    func testRealRegistrationsAreFound() {
        XCTAssertEqual(reg("9/2 N12345 KSQL KPAO 1.3"), "N12345")
        XCTAssertEqual(reg("4/7/25 D-EABC EDDF EDDM 2.1"), "D-EABC")
        XCTAssertEqual(reg("g-zbke EGLL 1.0"), "G-ZBKE")
        XCTAssertEqual(reg("12/3 OO-SSX EBBR 0.9"), "OO-SSX")
        XCTAssertEqual(reg("5/5 C-GABC CYVR"), "C-GABC")
        // The pilot left the N off.
        XCTAssertEqual(reg("3/3 152TT KSQL"), "N152TT")
    }

    func testBareNumbersAndWordsAreNotRegistrations() {
        XCTAssertNil(reg("9/9/25 25 KPAO 0.8"))     // the "25" bug
        XCTAssertNil(reg("9-12 25 1.3"))
        XCTAssertNil(reg("TOTAL 12345 2.1"))
        XCTAssertNil(reg("SEP-12 LOCAL FLIGHT"))
        XCTAssertNil(reg("KSQL KPAO"))
        XCTAssertNil(reg("05-25"))
    }

    func testRowWithBareNumberHasNoTail() {
        let ksql = airport("KSQL")
        let entries = LogbookScanParser.parse(rows: ["9/9/25 25 KSQL 0.8"],
                                              lookup: { $0 == "KSQL" ? ksql : nil },
                                              now: Date(timeIntervalSince1970: 1_790_000_000))
        XCTAssertEqual(entries.count, 1)
        XCTAssertEqual(entries.first?.tailNumber, "")
    }

    func testRowsUsePageYearAndRealTails() {
        let ksql = airport("KSQL")
        let kpao = airport("KPAO")
        let lookup: (String) -> Airport? = { ["KSQL": ksql, "KPAO": kpao][$0] }
        let entries = LogbookScanParser.parse(
            rows: ["2025", "9/2  N152TT  KSQL  KPAO  1.3", "9/9/25 D-EABC KPAO KSQL 0.8", "TOTAL 2.1"],
            lookup: lookup, now: Date(timeIntervalSince1970: 1_790_000_000))
        XCTAssertEqual(entries.count, 2)
        XCTAssertEqual(entries[0].tailNumber, "N152TT")
        XCTAssertEqual(entries[0].fromIdent, "KSQL")
        XCTAssertEqual(entries[0].toIdent, "KPAO")
        XCTAssertEqual(entries[0].hours, 1.3, accuracy: 0.001)
        XCTAssertEqual(entries[1].tailNumber, "D-EABC")
    }
}
