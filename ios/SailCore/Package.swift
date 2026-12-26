// swift-tools-version: 6.1
import PackageDescription

let package = Package(
    name: "SailCore",
    platforms: [.iOS("26.0"), .macOS("26.0")],
    products: [.library(name: "SailCore", targets: ["SailCore"])],
    dependencies: [.package(url: "https://github.com/groue/GRDB.swift.git", exact: "7.12.1")],
    targets: [
        .target(name: "SailCore", dependencies: [.product(name: "GRDB", package: "GRDB.swift")]),
        .testTarget(name: "SailCoreTests", dependencies: ["SailCore"], resources: [.copy("Fixtures")]),
    ],
    swiftLanguageModes: [.v6]
)
