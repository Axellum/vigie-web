import SwiftUI

/// The colours of the home page: the dark palette of the Android app and of the Home Assistant card (`BoardPalette.kt`),
/// reduced to what this first page draws.
enum Palette {
  static let background = Color(red: 0.039, green: 0.067, blue: 0.125)  // #0A1120
  static let card = Color.white.opacity(0.06)
  static let text = Color.white
  static let secondary = Color.white.opacity(0.68)
  static let tertiary = Color.white.opacity(0.45)
  static let rain = Color(red: 0.36, green: 0.62, blue: 0.95)
  static let accent = Color(red: 0.30, green: 0.80, blue: 0.55)
}

struct HomeView: View {
  var model: HomeViewModel

  var body: some View {
    ScrollView {
      VStack(alignment: .leading, spacing: 16) {
        switch model.phase {
        case .loading:
          ProgressView().tint(Palette.text).frame(maxWidth: .infinity, minHeight: 240)
        case .failed(let words):
          Text(words).foregroundStyle(Palette.secondary).frame(maxWidth: .infinity, minHeight: 240)
        case .loaded(let point):
          Header(place: model.place, point: point)
          RainSoon(nowcast: point.rainNowcast)
          HourStrip(hours: nextHours(of: point), offsetS: point.utcOffsetS ?? 0)
          DayList(days: point.daily ?? [])
          Sources(attribution: point.weatherAttribution)
        }
        Disclaimer()
      }
      .padding(16)
    }
    .background(Palette.background.ignoresSafeArea())
    .refreshable { await model.load() }
    .task { await model.load() }
  }

  /// The next 24 hours from the one under way: the hours of `hourly` that end after the server's time.
  private func nextHours(of point: PointResponse) -> [PointResponse.Hour] {
    let now = point.serverUtc ?? 0
    return Array((point.hourly ?? []).filter { $0.timeUtc + 3600 > now }.prefix(24))
  }
}

private struct Header: View {
  var place: Place
  var point: PointResponse

  var body: some View {
    VStack(alignment: .leading, spacing: 4) {
      Text(place.name).font(.title2.weight(.semibold)).foregroundStyle(Palette.text)
      Text(Words.weather(point.current?.weatherCode)).foregroundStyle(Palette.secondary)
      Text(Words.degrees(point.current?.tempC)).font(.system(size: 72, weight: .thin)).foregroundStyle(Palette.text)
      HStack(spacing: 16) {
        Label(Words.degrees(point.current?.feelsLikeC) + " ressenti", systemImage: "thermometer.medium")
        Label(windLine, systemImage: "wind")
      }
      .font(.subheadline)
      .foregroundStyle(Palette.secondary)
    }
  }

  private var windLine: String {
    let wind = Words.kmh(point.current?.windKmh)
    let from = Words.windFrom(point.current?.windDeg)
    return from.isEmpty ? wind : "\(wind) \(from)"
  }
}

private struct RainSoon: View {
  var nowcast: PointResponse.RainNowcast?

  var body: some View {
    if let expected = nowcast?.rainExpected60m {
      Label(
        expected ? "Pluie attendue dans l'heure" : "Pas de pluie dans l'heure",
        systemImage: expected ? "cloud.rain" : "sun.max"
      )
      .font(.subheadline)
      .foregroundStyle(expected ? Palette.rain : Palette.secondary)
      .padding(12)
      .frame(maxWidth: .infinity, alignment: .leading)
      .background(Palette.card, in: RoundedRectangle(cornerRadius: 12))
    }
  }
}

private struct HourStrip: View {
  var hours: [PointResponse.Hour]
  var offsetS: Int

  var body: some View {
    if !hours.isEmpty {
      ScrollView(.horizontal, showsIndicators: false) {
        HStack(spacing: 14) {
          ForEach(hours) { hour in
            VStack(spacing: 6) {
              Text(Words.hour(hour.timeUtc, offsetS: offsetS)).font(.caption).foregroundStyle(Palette.tertiary)
              Text(Words.degrees(hour.tempC)).font(.body.weight(.medium)).foregroundStyle(Palette.text)
              Text(Words.millimetres(hour.precipitationMm))
                .font(.caption2)
                .foregroundStyle((hour.precipitationMm ?? 0) > 0 ? Palette.rain : Palette.tertiary)
            }
            .frame(minWidth: 44)
          }
        }
        .padding(12)
      }
      .background(Palette.card, in: RoundedRectangle(cornerRadius: 12))
    }
  }
}

private struct DayList: View {
  var days: [PointResponse.Day]

  var body: some View {
    if !days.isEmpty {
      VStack(spacing: 0) {
        ForEach(days) { day in
          HStack {
            Text(Words.day(day.date)).foregroundStyle(Palette.text).frame(width: 72, alignment: .leading)
            Text(Words.weather(day.code)).foregroundStyle(Palette.secondary).lineLimit(1)
            Spacer()
            Text(Words.millimetres(day.rainMm)).font(.caption).foregroundStyle(Palette.rain)
            Text("\(Words.degrees(day.tmin)) / \(Words.degrees(day.tmax))").foregroundStyle(Palette.text)
          }
          .font(.subheadline)
          .padding(.vertical, 10)
          if day.id != days.last?.id { Divider().overlay(Color.white.opacity(0.08)) }
        }
      }
      .padding(.horizontal, 12)
      .background(Palette.card, in: RoundedRectangle(cornerRadius: 12))
    }
  }
}

/// The credit of the weather, as the API gave it (rule 3 of AGENTS.md).
private struct Sources: View {
  var attribution: String?

  var body: some View {
    if let attribution, !attribution.isEmpty {
      Text(attribution).font(.caption2).foregroundStyle(Palette.tertiary)
    }
  }
}

/// Stays on every page (rule 3 of AGENTS.md).
private struct Disclaimer: View {
  var body: some View {
    Text("Vigie ne remplace pas les vigilances officielles. Projet personnel, réalisé avec une IA, partagé au cas où il servirait.")
      .font(.caption2)
      .foregroundStyle(Palette.tertiary)
  }
}
