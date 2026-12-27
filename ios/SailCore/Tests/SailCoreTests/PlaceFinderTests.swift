import Foundation
import Testing
@testable import SailCore

/// Uses the map that goes inside the app.
struct PlaceFinderTests {
    private let finder = try! PlaceFinder(path: URL(filePath: #filePath).deletingLastPathComponent()
        .appending(path: "../../../../shared/MapData/basemap.mbtiles").standardizedFileURL.path)
    private let angra = Coordinate(latitude: -23.1, longitude: -44.25)

    @Test func findsAnyPartOfTheNameWithoutAccents() async throws {
        #expect(try await finder.search("paraty", near: angra).first?.localName == "Paraty")
        #expect(try await finder.search("ANGRA  dos", near: angra).first?.localName == "Angra dos Reis")
        #expect(try await finder.search("dos reis", near: angra).contains { $0.localName == "Angra dos Reis" })
        #expect(try await finder.search("sao sebast", near: angra).first?.localName.hasPrefix("São Sebastião") == true)
        #expect(try await finder.search("arat", near: angra).contains { $0.localName == "Paraty" })
    }

    @Test func findsAPlaceByItsNameInEveryLanguage() async throws {
        for text in ["Lisboa", "Lisbon"] {
            let place = try #require(try await finder.search(text, near: nil).first)
            #expect(place.localName == "Lisboa")
            #expect(place.name(in: "en") == "Lisbon")
            #expect(place.name(in: "pt") == "Lisboa")
        }
    }

    @Test func startOfTheNameComesFirstThenTheNearest() async throws {
        let places = try await finder.search("san", near: angra)
        #expect(places.count == 30)
        let distances = places.map { angra.distance(to: $0.coordinate) }
        #expect(places.allSatisfy { PlaceFinder.fold($0.localName).hasPrefix("san") })
        #expect(distances.first! < distances.last!)
    }

    @Test func unknownOrEmptyTextFindsNothing() async throws {
        for text in ["", "   ", "xqzw", "%", "_", "'; DROP TABLE place"] {
            #expect(try await finder.search(text, near: angra).isEmpty, "\(text)")
        }
    }

    @Test func savedPointGivesThePlaceBack() async throws {
        let place = try #require(try await finder.search("paraty", near: nil).first)
        #expect(try finder.place(at: place.coordinate) == place)
        #expect(try finder.place(at: angra) == nil)
    }
}
