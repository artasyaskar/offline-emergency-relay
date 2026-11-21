// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "AfternetIOS",
    platforms: [
        .iOS(.v16),
        .macOS(.v13),
    ],
    products: [
        .library(
            name: "AfternetProtocol",
            targets: ["AfternetProtocol"]
        ),
    ],
    targets: [
        .target(
            name: "AfternetProtocol"
        ),
        .testTarget(
            name: "AfternetProtocolTests",
            dependencies: ["AfternetProtocol"]
        ),
    ]
)
