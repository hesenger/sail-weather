import Foundation
import UIKit

/// Builds the MapLibre style for the offline map: coast, lakes and cities, only to see where the boat is.
/// Everything it points to is inside the app.
enum BasemapStyle {
    static let positionSource = "position"
    static let chosenSource = "chosen"
    static let areaSource = "area"

    static func url(dark: Bool, language: String) -> URL {
        let folder = Bundle.main.url(forResource: "MapData", withExtension: nil)!
        let target = FileManager.default.temporaryDirectory.appending(path: "style-\(dark ? "dark" : "light")-\(language).json")
        let data = try! JSONSerialization.data(withJSONObject: style(folder: folder, dark: dark, language: language))
        try! data.write(to: target)
        return target
    }

    private static func style(folder: URL, dark: Bool, language: String) -> [String: Any] {
        // Trailing slash removed; the path keeps its percent encoding.
        let path = folder.path(percentEncoded: true).trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        let sea = dark ? "#06121b" : "#a8d3ee"
        let land = dark ? "#1d2521" : "#fbf6e6"
        let coast = dark ? "#7f9d8f" : "#2f4a3e"
        let text = dark ? "#d9ded8" : "#101815"
        let seaText = dark ? "#9cc9e6" : "#003a5c"
        let halo = dark ? "#000000" : "#ffffff"
        let regular = ["Noto Sans Regular"], medium = ["Noto Sans Medium"]
        // Names in the language of the interface. English is the fallback, as the fonts have only Latin letters.
        let name: [Any] = ["coalesce", ["get", "name:\(language)"], ["get", "name:en"], ["get", "name"]]

        func label(_ id: String, _ source: String, _ layer: String?, _ filter: [Any], font: [String],
                   field: Any, size: [Any], color: String, minZoom: Double) -> [String: Any] {
            var result: [String: Any] = [
                "id": id, "type": "symbol", "source": source, "filter": filter, "minzoom": minZoom,
                "layout": ["text-field": field, "text-font": font, "text-size": size, "text-max-width": 8, "text-padding": 6],
                "paint": ["text-color": color, "text-halo-color": halo, "text-halo-width": 1.4],
            ]
            if let layer { result["source-layer"] = layer }
            return result
        }

        return [
            "version": 8,
            "glyphs": "file:///\(path)/fonts/{fontstack}/{range}.pbf",
            "sources": [
                "base": ["type": "vector", "url": "mbtiles:///\(path)/basemap.mbtiles"],
            ],
            "layers": [
                ["id": "background", "type": "background", "paint": ["background-color": sea]],
                ["id": "land", "type": "fill", "source": "base", "source-layer": "earth",
                 "paint": ["fill-color": land, "fill-outline-color": coast]],
                ["id": "lakes", "type": "fill", "source": "base", "source-layer": "lakes", "minzoom": 4,
                 "paint": ["fill-color": sea]],
                ["id": "coast", "type": "line", "source": "base", "source-layer": "earth", "minzoom": 5,
                 "paint": ["line-color": coast, "line-width": 1]],
                label("cities", "base", "places", ["==", ["get", "kind"], "locality"], font: regular, field: name,
                      size: ["interpolate", ["linear"], ["zoom"], 6, 11, 12, 15], color: text, minZoom: 5),
                label("seas", "base", "water", ["has", "name"], font: medium, field: name,
                      size: ["interpolate", ["linear"], ["zoom"], 6, 12, 11, 16], color: seaText, minZoom: 5),
            ] as [Any],
        ]
    }
}
