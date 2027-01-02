import SailCore
import SwiftUI

@MainActor
extension SyncStatus {
    var icon: String {
        switch self {
        case .syncing, .upToDate, .never: "arrows-clockwise-bold"
        case .offline: "cloud-slash-fill"
        case .outdated, .failed: "warning-fill"
        }
    }

    var name: String {
        switch self {
        case .syncing: tr("sync.status.syncing")
        case .upToDate: tr("sync.status.upToDate")
        case .outdated: tr("sync.status.outdated")
        case .offline: tr("sync.status.offline")
        case .failed: tr("sync.status.failed")
        case .never: tr("sync.status.never")
        }
    }

    var color: Color {
        switch self {
        case .syncing: Palette.action
        case .upToDate, .never: Palette.text
        case .outdated, .offline: Palette.warning
        case .failed: Palette.error
        }
    }
}

/// Two ages beside the rain and the waves: the last complete sync and the forecast run. Opens the details.
struct SyncBadge: View {
    @Environment(AppModel.self) private var model
    let action: () -> Void

    var body: some View {
        let status = model.status
        Button(action: action) {
            VStack(alignment: .leading, spacing: 2) {
                pair(status.icon, model.syncState.lastSuccessAt, status.color)
                if let forecast = model.forecast {
                    let isStale = forecast.isStale(at: model.now)
                    pair(isStale ? "warning-fill" : "clock-bold", forecast.run, isStale ? Palette.warning : Palette.text)
                }
            }
            .label()
            .lineLimit(1)
            .minimumScaleFactor(0.6)
            .frame(minWidth: 60, minHeight: 48, alignment: .leading)
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(spoken(status))
        .accessibilityAddTraits(.isButton)
        .accessibilityIdentifier("sync-badge")
    }

    private func pair(_ icon: String, _ date: Date?, _ color: Color) -> some View {
        HStack(spacing: 6) {
            Icon(icon)
            Text(verbatim: date.map { Format.age($0, now: model.now) } ?? Format.missing)
        }
        .foregroundStyle(color)
    }

    private func spoken(_ status: SyncStatus) -> String {
        var parts: [String] = []
        if status != .upToDate { parts.append(status.name) }
        if let date = model.syncState.lastSuccessAt {
            parts.append(model.now.timeIntervalSince(date) < 60
                ? tr("sync.updated.now") : tr("sync.updated \(Format.age(date, now: model.now))"))
        }
        if let forecast = model.forecast {
            parts.append(tr("forecast.computed \(Format.age(forecast.run, now: model.now))"))
        }
        return parts.joined(separator: ". ")
    }
}

struct SyncDetailsView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @AppStorage(Appearance.key) private var appearance = Appearance.automatic
    @AppStorage(TemperatureUnit.key) private var temperatureUnit = TemperatureUnit.ofDevice

    var body: some View {
        @Bindable var model = model
        @Bindable var language = Language.shared
        NavigationStack {
            Form {
                Section {
                    Button(action: model.syncNow) {
                        Label { Text(model.isSyncing ? "sync.status.syncing" : "sync.now") } icon: { Icon("arrows-clockwise-bold") }
                            .font(.title3.bold())
                            .frame(maxWidth: .infinity, minHeight: 48)
                    }
                    .disabled(model.isSyncing)
                    .accessibilityIdentifier("sync-now")
                }
                Section("details.sync") {
                    row("details.status", Text(model.status.name))
                    row("details.lastSuccess", time(model.syncState.lastSuccessAt))
                    row("details.lastAttempt", time(model.syncState.lastAttemptAt))
                    row("details.next", time(model.nextSyncAt))
                    if let failure = model.syncState.lastFailure {
                        row("details.error", Text(failure.message)).accessibilityIdentifier("sync-error")
                    }
                    Picker("details.interval", selection: $model.syncIntervalMinutes) {
                        ForEach(AppModel.intervalChoices, id: \.self) { Text("details.minutes \($0)").tag($0) }
                    }
                }
                if let forecast = model.forecast {
                    Section("details.forecast") {
                        row("details.model", Text(verbatim: "ECMWF IFS + WAM, 9 km"))
                        row("details.runTime", time(forecast.run))
                        row("details.runAge", Text(verbatim: Format.age(forecast.run, now: model.now)))
                        row("details.downloaded", time(forecast.downloadedAt))
                        row("details.rainNow", rainSource).accessibilityIdentifier("rain-source")
                    }
                }
                Section("details.place") {
                    row("details.coordinates", Text(verbatim: model.position?.coordinate.degreesAndMinutes ?? Format.missing))
                    // A boat that stays still gets no new position, so the time is not a problem by itself.
                    row("details.positionTime", time(model.position?.recordedAt))
                    if let point = model.chosenPoint { row("chosen.title", Text(verbatim: point.degreesAndMinutes)) }
                    Text("map.hint").font(.callout)
                    Text("waves.warning").font(.callout)
                }
                Section("details.display") {
                    Picker("details.appearance", selection: $appearance) {
                        ForEach(Appearance.allCases, id: \.self) { Text($0.name).tag($0) }
                    }
                    .pickerStyle(.segmented)
                    LabeledContent("details.temperature") {
                        Picker("details.temperature", selection: $temperatureUnit) {
                            ForEach(TemperatureUnit.allCases, id: \.self) { Text(verbatim: $0.symbol).tag($0) }
                        }
                        .pickerStyle(.segmented)
                        .labelsHidden()
                        .fixedSize()
                        .accessibilityIdentifier("temperature-unit")
                    }
                    Picker("details.language", selection: $language.choice) {
                        ForEach(Language.Choice.allCases, id: \.self) { choice in
                            Group {
                                if let name = choice.ownName { Text(verbatim: name) } else { Text("language.automatic") }
                            }.tag(choice)
                        }
                    }
                    .accessibilityIdentifier("language")
                }
                if model.location.isDenied {
                    Section { Label("location.denied", systemImage: "location.slash.fill") }
                }
                Section("details.credits") {
                    Text("details.creditsText").font(.callout)
                    NavigationLink("details.licenses") { LicensesView() }.accessibilityIdentifier("licenses")
                    Link("details.sourceCode", destination: URL(string: "https://github.com/hesenger/sail-weather")!).frame(minHeight: 44)
                }
                Section("details.privacy") {
                    Text("details.privacyText").font(.callout)
                    Link("details.privacyLink", destination: language.privacyPolicy).accessibilityIdentifier("privacy-policy")
                        .frame(minHeight: 44)
                }
            }
            .tint(Palette.action)
            .navigationTitle("details.title")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("action.close") { dismiss() }.accessibilityIdentifier("close-details")
                }
            }
        }
    }

    private var rainSource: Text {
        guard let gauge = model.gauge, let place = model.place else { return Text("details.rainForecast") }
        let time = Format.dateTime(gauge.measuredAt, now: model.now)
        if RainSource(for: gauge.coordinate)?.isRadar == true { return Text("details.rainRadar \(time)") }
        return Text("details.rainMeasured \(Format.miles(gauge.coordinate.distance(to: place))) \(time)")
    }

    private func row(_ title: LocalizedStringKey, _ value: Text) -> some View {
        LabeledContent { value.foregroundStyle(Palette.label).multilineTextAlignment(.trailing) } label: { Text(title) }
    }

    private func time(_ date: Date?) -> Text {
        Text(verbatim: date.map { Format.dateTime($0, now: model.now) } ?? Format.missing)
    }
}

extension SyncFailure {
    var message: LocalizedStringKey {
        switch self {
        case .offline: "failure.offline"
        case .lowDataMode: "failure.lowDataMode"
        case .timeout: "failure.timeout"
        case .rateLimited: "failure.rateLimited"
        case .server: "failure.server"
        case .invalidData: "failure.invalidData"
        case .storage: "failure.storage"
        case .outsideCoverage: "failure.outsideCoverage"
        }
    }
}
