import Foundation
import GRDB

/// A name on the map: a city, a bay, a strait.
public struct Place: Identifiable, Equatable, Sendable {
    public let id: Int
    public let coordinate: Coordinate
    /// The name used there.
    public let localName: String
    /// By language, only where it differs from the local name.
    let translations: [String: String]

    public func name(in language: String) -> String { translations[language] ?? localName }
}

/// Finds places by any part of their name in the map that comes with the app. Never uses the network.
public final class PlaceFinder: Sendable {
    private let database: DatabaseQueue

    public init(path: String) throws {
        var configuration = Configuration()
        configuration.readonly = true
        database = try DatabaseQueue(path: path, configuration: configuration)
    }

    /// Names that start with the text come first, then the ones with a word that does. Among equals, the nearest to the boat,
    /// or the largest when there is no position.
    public func search(_ text: String, near boat: Coordinate?, limit: Int = 30) async throws -> [Place] {
        let text = Self.fold(text)
        guard !text.isEmpty else { return [] }
        // Good enough to put places in order, and SQLite may not have cosines.
        let shrink = boat.map { cos($0.latitude * .pi / 180) } ?? 1
        return try await database.read { db in
            try Row.fetchAll(db, sql: """
                SELECT * FROM place WHERE instr(search, :text) > 0
                ORDER BY CASE WHEN instr(search, char(10) || :text) > 0 THEN 0 WHEN instr(search, ' ' || :text) > 0 THEN 1 ELSE 2 END,
                    (latitude - :latitude) * (latitude - :latitude)
                        + (longitude - :longitude) * (longitude - :longitude) * :shrink * :shrink,
                    rank DESC, name
                LIMIT :limit
                """, arguments: ["text": text, "latitude": boat?.latitude, "longitude": boat?.longitude,
                                 "shrink": shrink, "limit": limit]).map(Self.place)
        }
    }

    /// The place found before, from its saved point.
    public func place(at point: Coordinate) throws -> Place? {
        try database.read { db in
            try Row.fetchOne(db, sql: """
                SELECT * FROM place WHERE abs(latitude - ?) < 0.00001 AND abs(longitude - ?) < 0.00001
                """, arguments: [point.latitude, point.longitude]).map(Self.place)
        }
    }

    private static func place(_ row: Row) -> Place {
        var translations: [String: String] = [:]
        for language in ["pt", "en", "es"] { translations[language] = row["name_" + language] as String? }
        return Place(id: row["id"], coordinate: Coordinate(latitude: row["latitude"], longitude: row["longitude"]),
                     localName: row["name"], translations: translations)
    }

    private static let special: [Unicode.Scalar: String] = [
        "ø": "o", "ß": "ss", "æ": "ae", "œ": "oe", "ł": "l", "đ": "d", "ð": "d", "þ": "th", "ı": "i", "’": "'",
    ]

    /// Lower case without accents, the same as `fold` in shared/basemap/places.py.
    static func fold(_ text: String) -> String {
        var result = ""
        for scalar in text.lowercased().decomposedStringWithCanonicalMapping.unicodeScalars
        where scalar.properties.canonicalCombiningClass == .notReordered {
            if let plain = special[scalar] { result += plain } else { result.unicodeScalars.append(scalar) }
        }
        return result.split(whereSeparator: \.isWhitespace).joined(separator: " ")
    }
}
