import Foundation
import Testing
@testable import SailCore

struct GeoTests {
    @Test func oneMinuteOfLatitudeIsOneNauticalMile() {
        let north = Coordinate(latitude: ilhaGrande.latitude + 1.0 / 60, longitude: ilhaGrande.longitude)
        #expect(abs(ilhaGrande.distance(to: north) - 1) < 0.002)
        #expect(ilhaGrande.distance(to: ilhaGrande) == 0)
    }

    @Test func coordinatesUseDegreesAndDecimalMinutes() {
        #expect(ilhaGrande.degreesAndMinutes == "23° 06.000' S  044° 15.000' W")
        let rounding = Coordinate(latitude: -22.9999999, longitude: 9.5)
        #expect(rounding.degreesAndMinutes == "23° 00.000' S  009° 30.000' E")
    }

    @Test func directionsCrossNorth() throws {
        #expect(Angle.difference(350, 10) == 20)
        #expect(Angle.difference(10, 350) == 20)
        #expect(Angle.difference(0, 360) == 0)
        let mean = try #require(Angle.mean([(350, 1), (10, 1)]))
        #expect(Angle.difference(mean, 0) < 1e-9)
        #expect(Angle.mean([(0, 1), (180, 1)]) == nil)
    }

    @Test(arguments: [(0.0, CompassPoint.north), (359, .north), (22, .north), (23, .northeast), (90, .east),
                      (225, .southwest), (360, .north), (-45, .northwest)])
    func compassPoints(degrees: Double, expected: CompassPoint) {
        #expect(CompassPoint(degrees: degrees) == expected)
    }

    @Test func gridCoversOneDegreeAroundTheCentre() {
        let grid = ForecastGrid(center: Coordinate(latitude: -23.12, longitude: -44.28))
        #expect(grid.points.count == 441)
        #expect(grid.points[220] == Coordinate(latitude: -23.1, longitude: -44.3))
        #expect(grid.points[0] == Coordinate(latitude: -24.1, longitude: -45.3))
        #expect(!grid.contains(Coordinate(latitude: -24.2, longitude: -44.25)))
        #expect(ForecastGrid(center: grid.center) == grid)
    }

    @Test func gridNeighborsBlendLinearly() throws {
        let grid = ForecastGrid(center: ilhaGrande)
        let place = Coordinate(latitude: -23.0412, longitude: -44.4873)
        let neighbors = try #require(grid.neighbors(of: place))
        #expect(abs(neighbors.map(\.weight).reduce(0, +) - 1) < 1e-9)
        let latitude = neighbors.map { grid.points[$0.index].latitude * $0.weight }.reduce(0, +)
        let longitude = neighbors.map { grid.points[$0.index].longitude * $0.weight }.reduce(0, +)
        #expect(abs(latitude - place.latitude) < 1e-9)
        #expect(abs(longitude - place.longitude) < 1e-9)
        #expect(grid.neighbors(of: grid.points[0])?.count == 4)
        #expect(grid.neighbors(of: grid.points[440])?.count == 4)
    }
}
