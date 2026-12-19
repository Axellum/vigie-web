import XCTest

@testable import Vigie

/// The recorded answer of `/v1/point` the site's tests replay (`e2e/fixtures/point.json`): the app reads what the API gives.
final class PointDecodingTests: XCTestCase {
  private func fixture() throws -> Data {
    let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "point", withExtension: "json"))
    return try Data(contentsOf: url)
  }

  func testReadsTheCurrentWeather() throws {
    let point = try PointResponse.decode(fixture())
    XCTAssertEqual(point.current?.tempC, 16.6)
    XCTAssertEqual(point.current?.weatherCode, 3)
    XCTAssertEqual(point.current?.windDeg, 114)
    XCTAssertEqual(point.current?.rain1hMm, 0)
    XCTAssertEqual(point.utcOffsetS, 7200)
    XCTAssertEqual(point.coordinates?.lat, 42.3)
  }

  func testReadsTheHoursAndTheDays() throws {
    let point = try PointResponse.decode(fixture())
    XCTAssertEqual(point.hourly?.count, 48)
    XCTAssertEqual(point.hourly?.first?.timeUtc, 1_792_526_400)
    XCTAssertEqual(point.hourly?.first?.isDay, false)
    XCTAssertEqual(point.daily?.count, 5)
    XCTAssertEqual(point.daily?.first?.date, "2026-10-20")
    XCTAssertEqual(point.daily?.first?.tmax, 19.3)
  }

  func testReadsTheRainOfTheHourToCome() throws {
    let point = try PointResponse.decode(fixture())
    XCTAssertEqual(point.rainNowcast?.rainExpected60m, false)
    XCTAssertEqual(point.rainNowcast?.mmPerStep?.count, 4)
  }

  /// A field the API drops or leaves null never fails the read: it stays nil, and the page shows « — ».
  func testAMissingFieldStaysUnknown() throws {
    let point = try PointResponse.decode(Data(#"{"current":{"temp_c":null},"hourly":[]}"#.utf8))
    XCTAssertNil(point.current?.tempC)
    XCTAssertNil(point.daily)
    XCTAssertEqual(Words.degrees(point.current?.tempC), "—")
  }

  func testTheUrlOfAPointHasFourDecimals() {
    let url = PointRepository().url(for: Place(name: "Lorient", lat: 47.7482, lon: -3.3702))
    XCTAssertEqual(url.absoluteString, "https://vigie.auxfilsdesidees.fr/v1/point?lat=47.7482&lon=-3.3702&compact=false")
  }
}
