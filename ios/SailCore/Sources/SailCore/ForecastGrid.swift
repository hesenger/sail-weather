import Foundation

/// Square grid of forecast points around a centre, on the same 0.1 degree points as the published tiles.
public struct ForecastGrid: Hashable, Sendable {
    public static let standardSide = 21
    /// The area is downloaded again once the boat is this far from its centre, in nautical miles.
    public static let recenterDistance = 15.0

    /// Centre in tenths of a degree, so points match the tiles exactly.
    let latitudeTenths: Int
    let longitudeTenths: Int
    /// Points per side. Always odd, so the centre is a point.
    public let side: Int

    /// Uses the grid point closest to `center`.
    public init(center: Coordinate, side: Int = standardSide) {
        precondition(side >= 3 && side % 2 == 1)
        latitudeTenths = Int((center.latitude * 10).rounded())
        longitudeTenths = Int((center.longitude * 10).rounded())
        self.side = side
    }

    public var center: Coordinate { point(row: side / 2, column: side / 2) }

    /// Rows run south to north, columns west to east.
    public var points: [Coordinate] {
        (0..<side * side).map { point(row: $0 / side, column: $0 % side) }
    }

    func tenths(row: Int, column: Int) -> (latitude: Int, longitude: Int) {
        (latitudeTenths + row - side / 2, longitudeTenths + column - side / 2)
    }

    public func point(row: Int, column: Int) -> Coordinate {
        let (latitude, longitude) = tenths(row: row, column: column)
        return Coordinate(latitude: Double(latitude) / 10, longitude: Double(longitude) / 10)
    }

    public struct Neighbor: Hashable, Sendable {
        public let index: Int
        public let weight: Double
    }

    /// The four surrounding points with bilinear weights. Nil outside the grid.
    public func neighbors(of coordinate: Coordinate) -> [Neighbor]? {
        let half = Double(side / 2)
        let limit = Double(side - 1)
        // A point on the border must not fall outside because of rounding.
        func position(_ value: Double) -> Double? {
            (-1e-6...limit + 1e-6).contains(value) ? min(max(value, 0), limit) : nil
        }
        guard let row = position(coordinate.latitude * 10 - Double(latitudeTenths) + half),
              let column = position(coordinate.longitude * 10 - Double(longitudeTenths) + half)
        else { return nil }
        let r0 = min(Int(row), side - 2), c0 = min(Int(column), side - 2)
        let fr = row - Double(r0), fc = column - Double(c0)
        return [
            Neighbor(index: r0 * side + c0, weight: (1 - fr) * (1 - fc)),
            Neighbor(index: r0 * side + c0 + 1, weight: (1 - fr) * fc),
            Neighbor(index: (r0 + 1) * side + c0, weight: fr * (1 - fc)),
            Neighbor(index: (r0 + 1) * side + c0 + 1, weight: fr * fc),
        ]
    }

    public func contains(_ coordinate: Coordinate) -> Bool { neighbors(of: coordinate) != nil }
}
