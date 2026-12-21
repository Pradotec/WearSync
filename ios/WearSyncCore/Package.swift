// swift-tools-version: 6.0
import PackageDescription

// CryptoKit does not exist on Linux, where swift-crypto (Apple's own port) lets the tests run too.
// Apple builds have no third-party dependency at all.
#if os(Linux)
let dependencies: [Package.Dependency] = [.package(url: "https://github.com/apple/swift-crypto.git", from: "3.0.0")]
let crypto: [Target.Dependency] = [.product(name: "Crypto", package: "swift-crypto")]
#else
let dependencies: [Package.Dependency] = []
let crypto: [Target.Dependency] = []
#endif

let package = Package(
    name: "WearSyncCore",
    platforms: [.iOS(.v18), .macOS(.v15)],
    products: [.library(name: "WearSyncCore", targets: ["WearSyncCore"])],
    dependencies: dependencies,
    targets: [
        .target(name: "WearSyncCore", dependencies: crypto),
        .testTarget(name: "WearSyncCoreTests", dependencies: ["WearSyncCore"]),
    ]
)
