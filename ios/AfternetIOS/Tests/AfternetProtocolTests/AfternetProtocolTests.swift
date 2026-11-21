import XCTest
@testable import AfternetProtocol

final class AfternetProtocolTests: XCTestCase {
    private let goldenAckPayload = "{\"type\":\"ACK\",\"messageId\":\"3f2b8c1e-5d7a-4b9e-8c21-0a6f4d9e7b53\",\"status\":\"STORED\"}"
    private let goldenAckSha256 = "31b3d555eafa9d8bbe4bd1c8e9ca53d13097a116ad5d3d06c9f1add7c96730d6"

    func testEnvelopeAndFragmentationMatchCrossPlatformVectors() throws {
        let body = Data(goldenAckPayload.utf8)
        XCTAssertEqual(hex(Envelope.digest(body)), goldenAckSha256)

        let sealed = try Envelope.seal(body)
        XCTAssertEqual(try Envelope.open(sealed), body)

        let mtu23Frames = try Fragmenter.split(kind: .ackNack, transferId: 7, envelope: sealed, attMtu: 23)
        XCTAssertEqual(mtu23Frames.count, 9)
        XCTAssertEqual(hex(mtu23Frames[0].encode()), "03070000000931b3d555eafa9d8bbe4bd1c8e9ca")

        let reassembler = Reassembler(clockMs: { 1_000 })
        var rebuilt: Data?
        for frame in mtu23Frames.reversed() {
            if let out = reassembler.accept(try Frame.decode(frame.encode())) {
                rebuilt = out
            }
        }
        XCTAssertEqual(rebuilt, sealed)
    }

    func testEmergencyDigestSignatureAndRoutingMatchGoldenVectors() throws {
        let msg = EmergencyBody(
            protocolVersion: 1,
            messageId: "3f2b8c1e-5d7a-4b9e-8c21-0a6f4d9e7b53",
            originDeviceId: "aaaaaaaa-0000-4000-8000-000000000001",
            createdAtMs: 1_799_999_990_000,
            expiresAtMs: 1_800_086_400_000,
            category: "MEDICAL",
            priority: 1,
            content: "Two injured near the northern footbridge, road blocked.",
            location: LocationPayload(lat: 31.5497, lon: 74.3436, accuracyM: 12.5, capturedAtMs: 1_799_999_988_000),
            affectedPeople: 2,
            hopsRemaining: 6,
            replicationRemaining: 8,
            senderPublicKey: "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEKocZbomQubIpD2TaGMAjd3RzkWD6vyHRvHwnBTaX7PE9lARLrrq/u4Ip8rSK1/Gw0PO/QYr/ccRPwfn8b6osuA==",
            signature: "MEUCIHBDzTO71s7NyNN1AR+G0ZfspSFbJy/pyXDeBE7VO/BBAiEAkhKNMsQgJVmwa5/EXwU7YlMTXMT0ByDcAfKJFQX6v+I="
        )

        XCTAssertEqual(
            msg.immutableDigestHex(),
            "c6450e53326b2c22dcd18695183a1f8e1d300dde2c48ec5f0dabb6abda9c0f82"
        )
        XCTAssertEqual(
            MessageCrypto.keyFingerprint(publicKeyBase64: msg.senderPublicKey!),
            "7fbb694f7a014c05"
        )
        XCTAssertNil(MessagePolicy.validate(msg, nowMs: 1_800_000_000_000))

        let peerCopy = Routing.planPeerCopy(hops: 8, replication: 16, expiresAtMs: 1_800_086_400_000, nowMs: 1_800_000_000_000)
        XCTAssertEqual(peerCopy, CopyBudget(copyHops: 7, copyReplication: 8, keptReplication: 8))
    }

    private func hex(_ data: Data) -> String {
        data.map { String(format: "%02x", $0) }.joined()
    }
}
