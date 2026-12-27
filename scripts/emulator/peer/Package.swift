// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "peer",
    platforms: [.macOS(.v15)],
    dependencies: [.package(path: "../../../ios/WearSyncCore")],
    targets: [.executableTarget(name: "peer", dependencies: ["WearSyncCore"])]
)
