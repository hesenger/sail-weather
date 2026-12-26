import SwiftUI

/// The license of everything that is not ours and goes inside the app.
struct LicensesView: View {
    private static let items = [
        ("MapLibre Native", "License-MapLibre"), ("GRDB.swift", "License-GRDB"),
        ("Open-Meteo, ECMWF (CC BY 4.0)", "License-Forecast-CC-BY"), ("OpenStreetMap (ODbL)", "License-OpenStreetMap-ODbL"),
        ("Protomaps", "License-Protomaps"), ("Archivo", "License-Archivo"), ("Noto Sans", "License-NotoSans"),
        ("Phosphor Icons", "License-Phosphor"),
    ]

    var body: some View {
        List(Self.items, id: \.1) { name, file in
            NavigationLink(name) { LicenseText(file: file).navigationTitle(Text(verbatim: name)) }
        }
        .navigationTitle("details.licenses")
    }
}

private struct LicenseText: View {
    let file: String
    @State private var paragraphs: [String] = []

    var body: some View {
        ScrollView {
            // One text per paragraph: the longest license has thousands of lines.
            LazyVStack(alignment: .leading, spacing: 10) {
                ForEach(paragraphs.indices, id: \.self) { Text(verbatim: paragraphs[$0]).font(.footnote) }
            }
            .padding()
            .textSelection(.enabled)
        }
        .navigationBarTitleDisplayMode(.inline)
        .task {
            guard let url = Bundle.main.url(forResource: file, withExtension: "txt"),
                  let text = try? String(contentsOf: url, encoding: .utf8) else { return }
            paragraphs = text.replacing("\r\n", with: "\n").components(separatedBy: "\n\n").filter { !$0.isEmpty }
        }
    }
}
