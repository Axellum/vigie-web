import XCTest

@testable import Vigie

/// The same cases as the Android app's tests of `Words` (the words must read alike on both).
final class WordsTests: XCTestCase {
  func testWeatherWords() {
    XCTAssertEqual(Words.weather(0), "Ciel clair")
    XCTAssertEqual(Words.weather(3), "Couvert")
    XCTAssertEqual(Words.weather(95), "Orage")
    XCTAssertEqual(Words.weather(nil), "—")
    XCTAssertEqual(Words.weather(0, day: false), "Nuit claire")
    XCTAssertEqual(Words.weather(0, day: true), "Ciel clair")
  }

  func testDegrees() {
    XCTAssertEqual(Words.degrees(13.6), "14°")
    XCTAssertEqual(Words.degrees(-3), "−3°")
    XCTAssertEqual(Words.degrees(-0.2), "0°")
    XCTAssertEqual(Words.degrees(nil), "—")
  }

  func testWindFrom() {
    XCTAssertEqual(Words.windFrom(0), "du nord")
    XCTAssertEqual(Words.windFrom(270), "d'ouest")
    XCTAssertEqual(Words.windFrom(225), "de sud-ouest")
    XCTAssertEqual(Words.windFrom(359), "du nord")
    XCTAssertEqual(Words.windFrom(nil), "")
  }

  func testMillimetres() {
    XCTAssertEqual(Words.millimetres(0), "0\u{00A0}mm")
    XCTAssertEqual(Words.millimetres(0.4), "0,4\u{00A0}mm")
    XCTAssertEqual(Words.millimetres(12.3), "12\u{00A0}mm")
  }

  func testHourAndDay() {
    // 12:00 UTC in a place two hours ahead is 14 h.
    XCTAssertEqual(Words.hour(12 * 3600, offsetS: 7200), "14\u{00A0}h")
    // 2026-10-20 is a Tuesday.
    XCTAssertEqual(Words.day("2026-10-20"), "mar.\u{00A0}20")
    XCTAssertEqual(Words.day("not a date"), "not a date")
  }
}
