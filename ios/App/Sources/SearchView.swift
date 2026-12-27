import SailCore
import SwiftUI

/// Finds a place by name in the map that comes with the app, while typing. Nothing typed leaves the device or is saved.
struct SearchView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var text = ""
    @State private var results: [Place] = []
    /// The text the results are for.
    @State private var searched = ""
    @FocusState private var isTyping: Bool
    let choose: (Place) -> Void

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 4) {
                HStack(spacing: 10) {
                    Image(systemName: "magnifyingglass").foregroundStyle(Palette.label)
                    TextField("search.prompt", text: $text)
                        .focused($isTyping)
                        .autocorrectionDisabled()
                        .submitLabel(.search)
                        .accessibilityIdentifier("search-text")
                }
                .font(.title3)
                .padding(.horizontal, 14)
                .frame(minHeight: 52)
                .background(Palette.tile, in: .rect(cornerRadius: 14))
                Button { dismiss() } label: {
                    Image(systemName: "xmark").font(.title3.bold()).foregroundStyle(Palette.action)
                        .frame(width: 52, height: 52).contentShape(.rect)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("action.close")
                .accessibilityIdentifier("close-search")
            }
            .padding(.leading, 16)
            .padding(.trailing, 4)
            .padding(.vertical, 14)

            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(results) { row($0) }
                    if results.isEmpty, !searched.isEmpty {
                        Text("search.none").font(.body).padding(16).accessibilityIdentifier("search-none")
                    }
                }
            }
            .scrollDismissesKeyboard(.immediately)
        }
        .foregroundStyle(Palette.text)
        .tint(Palette.action)
        .background(Palette.panel, ignoresSafeAreaEdges: .all)
        .onAppear { isTyping = true }
        .task(id: text) {
            let text = text
            let found = await model.findPlaces(text)
            guard !Task.isCancelled else { return }
            results = found
            searched = text.trimmingCharacters(in: .whitespaces)
        }
    }

    private func row(_ place: Place) -> some View {
        Button {
            choose(place)
            dismiss()
        } label: {
            VStack(alignment: .leading, spacing: 2) {
                Text(verbatim: title(place)).font(.title3.weight(.semibold))
                Text(verbatim: detail(place)).label().foregroundStyle(Palette.label)
            }
            .multilineTextAlignment(.leading)
            .frame(maxWidth: .infinity, minHeight: 64, alignment: .leading)
            .padding(.horizontal, 16)
            .padding(.vertical, 6)
            .overlay(alignment: .bottom) { Palette.line.opacity(0.4).frame(height: 1).padding(.leading, 16) }
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("search-result")
    }

    private func title(_ place: Place) -> String {
        let name = place.name(in: Language.shared.mapLanguage)
        return name == place.localName ? name : "\(name) (\(place.localName))"
    }

    private func detail(_ place: Place) -> String {
        guard let boat = model.position?.coordinate else {
            // Latitude and longitude stay whole when the text needs two lines.
            return place.coordinate.degreesAndMinutes.components(separatedBy: "  ")
                .map { $0.replacingOccurrences(of: " ", with: "\u{00A0}") }.joined(separator: "  ")
        }
        return tr("chosen.distance \(Format.miles(boat.distance(to: place.coordinate)))")
    }
}
