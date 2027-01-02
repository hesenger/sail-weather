import SailCore
import SwiftUI

/// The weather at the boat or at the chosen point: now and hour by hour.
struct NowPanel: View {
    @Environment(AppModel.self) private var model
    let showDetails: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            if let hour = model.hours.first {
                VStack(spacing: 3) {
                    WindFields(hour: hour)
                    Summary(hour: hour, showDetails: showDetails)
                }
                warnings
                HourTable(hours: model.hours, now: model.now)
            } else if model.place == nil {
                NoPosition(showDetails: showDetails)
            } else {
                EmptyForecast(showDetails: showDetails)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// Only shown when the numbers above need care.
    @ViewBuilder private var warnings: some View {
        if let staleText {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Icon("warning-fill").alignmentGuide(.firstTextBaseline) { $0[.bottom] - 3 }
                Text(staleText)
            }
            .label()
            .foregroundStyle(Palette.warning)
            .padding(.horizontal, 16)
            .accessibilityIdentifier("warnings")
        }
    }

    private var staleText: String? {
        guard let forecast = model.forecast, forecast.isStale(at: model.now) else { return nil }
        return tr("forecast.stale \(Format.age(forecast.run, now: model.now))")
    }
}

/// Stays above the numbers of another place while they scroll, so they are never taken for the ones at the boat.
struct ChosenPlaceHeader: View {
    static let height: CGFloat = 56
    @Environment(AppModel.self) private var model
    let close: () -> Void

    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: "mappin.and.ellipse").font(.title3.bold()).foregroundStyle(Palette.action)
            VStack(alignment: .leading, spacing: 0) {
                Text(verbatim: model.chosenPlace?.name(in: Language.shared.mapLanguage) ?? tr("chosen.title"))
                    .modifier(Archivo(size: 19, weight: 700, relativeTo: .title3))
                Text(detail).label().foregroundStyle(Palette.label)
            }
            .lineLimit(1)
            .minimumScaleFactor(0.6)
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("chosen-place")
            Spacer(minLength: 0)
            Button(action: close) {
                Image(systemName: "xmark").font(.title3.bold()).foregroundStyle(Palette.action)
                    .frame(width: 56, height: Self.height).contentShape(.rect)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(model.position == nil ? "action.close" : "map.recenter")
            .accessibilityIdentifier("leave-chosen")
        }
        .padding(.leading, 16)
        .frame(height: Self.height)
    }

    private var detail: String {
        if let miles = model.chosenDistance { return tr("chosen.distance \(Format.miles(miles))") }
        return model.chosenPoint?.degreesAndMinutes ?? ""
    }
}

/// Before the first GPS fix there is no place to show the weather of.
struct NoPosition: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    let showDetails: () -> Void

    var body: some View {
        let isDenied = model.location.isDenied
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .top) {
                Text(isDenied ? "noPosition.denied.title" : "noPosition.waiting.title")
                    .modifier(Archivo(size: 22, weight: 700, relativeTo: .title2))
                    .accessibilityIdentifier("no-position")
                Spacer(minLength: 8)
                SyncBadge(action: showDetails)
            }
            Text(isDenied ? "noPosition.denied.message" : "noPosition.waiting.message").label().foregroundStyle(Palette.label)
            Text("map.hint").label()
            if isDenied {
                Button { openURL(URL(string: UIApplication.openSettingsURLString)!) } label: {
                    Text("noPosition.settings")
                        .modifier(Archivo(size: 20, weight: 700, relativeTo: .title3))
                        .frame(maxWidth: .infinity, minHeight: 60)
                        .foregroundStyle(Palette.panel) // The panel color contrasts with the action color, day and night.
                }
                .buttonStyle(.borderedProminent)
                .accessibilityIdentifier("open-settings")
            }
        }
        .padding([.horizontal, .top], 16)
    }
}

struct EmptyForecast: View {
    @Environment(AppModel.self) private var model
    let showDetails: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .top) {
                Text(title).modifier(Archivo(size: 22, weight: 700, relativeTo: .title2))
                Spacer(minLength: 8)
                SyncBadge(action: showDetails)
            }
            Text(message).label().foregroundStyle(Palette.label)
            Button(action: model.syncNow) {
                Text(model.isSyncing ? "sync.status.syncing" : "sync.now")
                    .modifier(Archivo(size: 20, weight: 700, relativeTo: .title3))
                    .frame(maxWidth: .infinity, minHeight: 60)
                    .foregroundStyle(Palette.panel)
            }
            .buttonStyle(.borderedProminent)
            .disabled(model.isSyncing)
            .accessibilityIdentifier("sync-now-empty")
        }
        .padding([.horizontal, .top], 16)
    }

    private var isOutsideCoverage: Bool { model.syncState.lastFailure == .outsideCoverage }

    private var title: LocalizedStringKey {
        if model.isSyncing { return "empty.loading.title" }
        if isOutsideCoverage { return "empty.uncovered.title" }
        if model.forecast == nil { return "empty.title" }
        return model.isOutsideArea ? "empty.outside.title" : "empty.ended.title"
    }

    private var message: LocalizedStringKey {
        if model.isSyncing { return "empty.loading.message" }
        if isOutsideCoverage { return "failure.outsideCoverage" }
        if model.forecast == nil { return "empty.message" }
        return model.isOutsideArea ? "empty.outside.message" : "empty.ended.message"
    }
}

/// Wind and gust now, readable from afar. Each field has the color of its own strength.
struct WindFields: View {
    let hour: HourForecast
    @ScaledMetric(relativeTo: .largeTitle) private var numberHeight = 82

    var body: some View {
        HStack(spacing: 3) {
            field("now.wind", hour.windSpeed, isWind: true)
            field("now.gust", hour.windGust, isWind: false)
        }
        .fixedSize(horizontal: false, vertical: true)
    }

    private func field(_ title: LocalizedStringKey, _ knots: Double?, isWind: Bool) -> some View {
        let color = Palette.wind(knots)
        return VStack(alignment: .leading, spacing: 0) {
            Text(title).label().minimumScaleFactor(0.7)
            HStack(alignment: .center, spacing: 4) {
                // The height is fixed, so a number that shrinks to fit the width never moves the rest.
                Color.clear
                    .frame(height: min(numberHeight, 92))
                    .overlay(alignment: .leading) {
                        Text(verbatim: Format.knots(knots))
                            .heroNumber()
                            .minimumScaleFactor(0.4)
                            .fixedSize(horizontal: false, vertical: true)
                            .accessibilityIdentifier(isWind ? "wind-now" : "gust-now")
                    }
                // Kept invisible beside the gust, so both numbers have the same room and size.
                VStack(spacing: 4) {
                    WindNeedle(degrees: hour.windDirection, size: 38)
                    Text(hour.windDirection.map { CompassPoint(degrees: $0).shortName } ?? Format.missing)
                        .label()
                        .accessibilityLabel(hour.windDirection.map { CompassPoint(degrees: $0).name } ?? tr("value.missing"))
                }
                .fixedSize()
                .opacity(isWind ? 1 : 0)
                .accessibilityHidden(!isWind)
            }
        }
        .lineLimit(1)
        .foregroundStyle(color.text)
        .padding(.horizontal, 12)
        .padding(.top, 10)
        .padding(.bottom, 6)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(color.fill)
    }
}

/// Rain, waves, temperature and the state of the sync, side by side. The rain has the color of its strength, as the wind does.
struct Summary: View {
    let hour: HourForecast
    let showDetails: () -> Void
    @Environment(\.dynamicTypeSize) private var textSize
    @AppStorage(TemperatureUnit.key) private var temperatureUnit = TemperatureUnit.ofDevice

    var body: some View {
        HStack(spacing: 0) {
            item("now.rain", Format.decimal(hour.rain), "unit.millimeters", Palette.rain(hour.rain))
            item("now.waves", Format.decimal(hour.waveHeight), "unit.meters")
            item("now.temperature", Format.temperature(hour.temperature, temperatureUnit), "\(temperatureUnit.symbol)")
                .accessibilityIdentifier("temperature-now")
            SyncBadge(action: showDetails)
                .padding(.horizontal, 12)
                .frame(maxWidth: textSize.isAccessibilitySize ? .infinity : nil, alignment: .leading)
        }
        .fixedSize(horizontal: false, vertical: true)
    }

    private func item(_ title: LocalizedStringKey, _ value: String, _ unit: LocalizedStringKey,
                      _ field: (fill: Color, text: Color)? = nil) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(title).label().foregroundStyle(field?.text ?? Palette.label)
            HStack(alignment: .firstTextBaseline, spacing: 4) {
                Text(value).value()
                Text(value == Format.missing ? "value.missing" : unit).label()
            }
        }
        .lineLimit(1)
        .minimumScaleFactor(0.6)
        .foregroundStyle(field?.text ?? Palette.text)
        .padding(.leading, 12)
        .padding(.trailing, 4)
        .padding(.vertical, 10)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(field?.fill ?? .clear)
        .accessibilityElement(children: .combine)
    }
}

/// Points where the wind blows to, like the arrows on a weather map.
struct WindNeedle: View {
    let degrees: Double?
    let size: CGFloat

    var body: some View {
        if let degrees {
            Icon("wind-needle", size: size).rotationEffect(.degrees(degrees + 180))
        } else {
            Text(verbatim: Format.missing).label()
        }
    }
}

/// Hour by hour. The labels stay in place while the hours scroll.
struct HourTable: View {
    let hours: [HourForecast]
    let now: Date
    @AppStorage(TemperatureUnit.key) private var temperatureUnit = TemperatureUnit.ofDevice
    @ScaledMetric private var column = 56
    @ScaledMetric private var row = 34
    @ScaledMetric private var windRow = 46

    private let gap: CGFloat = 3

    var body: some View {
        HStack(alignment: .top, spacing: 0) {
            VStack(alignment: .leading, spacing: gap) {
                Text(verbatim: "").frame(height: row)
                Text("table.wind").frame(height: windRow)
                Text("table.gust").frame(height: windRow)
                Text("table.direction").frame(height: row)
                Text("table.rain").frame(height: row)
                Text("table.waves").frame(height: row)
                Text("table.period").frame(height: row)
                Text("table.temperature \(temperatureUnit.symbol)").frame(height: row)
            }
            .label()
            .foregroundStyle(Palette.label)
            .fixedSize(horizontal: true, vertical: false)
            .padding(.leading, 16)
            .padding(.trailing, 8)
            ScrollView(.horizontal) {
                LazyHStack(spacing: gap) {
                    ForEach(hours) { hour in cell(hour) }
                }
            }
            .scrollIndicators(.hidden)
            .accessibilityIdentifier("hour-table")
        }
        .frame(height: row * 6 + windRow * 2 + gap * 7)
    }

    private func cell(_ hour: HourForecast) -> some View {
        let isNow = hour.start == hours.first?.start
        let rain = Palette.rain(hour.rain)
        let startsDay = Format.calendar.component(.hour, from: hour.start) == 0
        return VStack(spacing: gap) {
            Group {
                if isNow { Text("table.now") }
                else if startsDay { Text(verbatim: Format.weekday(hour.start)) }
                else { Text(verbatim: Format.hour(hour.start)) }
            }
            .modifier(Archivo(size: 17, weight: isNow || startsDay ? 800 : 600))
            .frame(height: row)
            wind(hour.windSpeed)
            wind(hour.windGust)
            WindNeedle(degrees: hour.windDirection, size: 24).frame(height: row)
            Text(verbatim: Format.decimal(hour.rain))
                .modifier(Archivo(size: 17, weight: rain == nil ? 500 : 800))
                .foregroundStyle(rain?.text ?? Palette.label)
                .frame(width: column, height: row)
                .background(rain?.fill ?? .clear)
            Text(verbatim: Format.decimal(hour.waveHeight)).label().frame(height: row)
            Text(verbatim: Format.seconds(hour.wavePeriod)).label().foregroundStyle(Palette.label).frame(height: row)
            Text(verbatim: Format.temperature(hour.temperature, temperatureUnit)).label().frame(height: row)
        }
        .lineLimit(1)
        .minimumScaleFactor(0.6)
        .frame(width: column)
        .overlay(alignment: .leading) {
            if startsDay && !isNow { Rectangle().fill(Palette.line).frame(width: 1).offset(x: -2) }
        }
    }

    private func wind(_ knots: Double?) -> some View {
        let color = Palette.wind(knots)
        return Text(verbatim: Format.knots(knots))
            .cellNumber()
            .foregroundStyle(color.text)
            .frame(width: column, height: windRow)
            .background(color.fill)
    }
}
