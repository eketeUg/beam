import CryptoKit
import Foundation

/// Beam wire protocol v2, receiver side. Mirrors android/core (Crypto.kt, Handshake.kt).
enum Proto {
    static let version: UInt8 = 2
    static let tHello: UInt8 = 0x20
    static let tServerHello: UInt8 = 0x21
    static let tAuth: UInt8 = 0x22
    static let tAccept: UInt8 = 0x23
    static let tReject: UInt8 = 0x24
    static let rBadCode: UInt8 = 1
    static let rUnknown: UInt8 = 2
    static let rVersion: UInt8 = 4
    // Phone as Mac display. See Proto in android/core/Crypto.kt.
    static let tDisplayReq: UInt8 = 0x30
    static let tTouch: UInt8 = 0x31
    static let tKeyframe: UInt8 = 0x32
    static let tDisplayErr: UInt8 = 0x34
    static let alphabet = Array("23456789ABCDEFGHJKMNPQRSTVWXYZ")
    static let codeLength = 8
}

func randomData(_ n: Int) -> Data {
    var b = [UInt8](repeating: 0, count: n)
    _ = SecRandomCopyBytes(kSecRandomDefault, n, &b)
    return Data(b)
}

func sha256(_ parts: [Data]) -> Data {
    var h = SHA256()
    parts.forEach { h.update(data: $0) }
    return Data(h.finalize())
}

func hkdf32(_ ikm: Data, salt: Data, info: String) -> Data {
    let k = HKDF<SHA256>.deriveKey(inputKeyMaterial: SymmetricKey(data: ikm), salt: salt,
                                   info: Data(info.utf8), outputByteCount: 32)
    return k.withUnsafeBytes { Data($0) }
}

func hmac32(_ key: Data, _ parts: [Data]) -> Data {
    var h = HMAC<SHA256>(key: SymmetricKey(data: key))
    parts.forEach { h.update(data: $0) }
    return Data(h.finalize())
}

func constantTimeEqual(_ a: Data, _ b: Data) -> Bool {
    guard a.count == b.count else { return false }
    var diff: UInt8 = 0
    for (x, y) in zip(a, b) { diff |= x ^ y }
    return diff == 0
}

func hexString(_ d: Data) -> String { d.map { String(format: "%02x", $0) }.joined() }

/// Receiver identity, the current pairing code, and the keys of phones that paired before.
final class PairingStore {
    private let defaults = UserDefaults.standard
    let receiverId: Data
    private(set) var code: String
    private var failures = 0

    init() {
        if let d = defaults.data(forKey: "beam.receiverId"), d.count == 16 {
            receiverId = d
        } else {
            receiverId = randomData(16)
            defaults.set(receiverId, forKey: "beam.receiverId")
        }
        code = PairingStore.makeCode()
    }

    static func makeCode() -> String {
        var s = ""
        var b = [UInt8](repeating: 0, count: 64)
        _ = SecRandomCopyBytes(kSecRandomDefault, b.count, &b)
        // Rejection sampling: no bias towards the first symbols.
        let limit = 256 - (256 % Proto.alphabet.count)
        for x in b where Int(x) < limit && s.count < Proto.codeLength {
            s.append(Proto.alphabet[Int(x) % Proto.alphabet.count])
        }
        return s.count == Proto.codeLength ? s : makeCode()
    }

    var prettyCode: String { String(code.prefix(4)) + "-" + String(code.suffix(4)) }
    func savedKey(for phoneHex: String) -> Data? { defaults.data(forKey: "beam.phone." + phoneHex) }
    func save(_ key: Data, for phoneHex: String) { defaults.set(key, forKey: "beam.phone." + phoneHex) }
    func rotateCode() { code = PairingStore.makeCode(); failures = 0 }

    /// Counts a wrong code. After 3 the code changes. Returns true when it changed.
    func badTry() -> Bool {
        failures += 1
        if failures >= 3 { rotateCode(); return true }
        return false
    }
}

/// AES-256-GCM, counter nonce, packet type as authenticated data. Same as SecureChannel.kt.
final class SecureChannel {
    private let key: SymmetricKey
    private var counter: UInt64 = 0
    init(_ k: Data) { key = SymmetricKey(data: k) }

    /// Returns nil when the packet fails authentication. The caller must then drop the connection.
    func open(type: UInt8, _ data: Data) -> Data? {
        guard data.count >= 16 else { return nil }
        var nonce = Data(count: 4)
        var c = counter.bigEndian
        nonce.append(Data(bytes: &c, count: 8))
        counter += 1
        guard let n = try? AES.GCM.Nonce(data: nonce),
              let box = try? AES.GCM.SealedBox(nonce: n,
                                               ciphertext: Data(data.prefix(data.count - 16)),
                                               tag: Data(data.suffix(16))),
              let plain = try? AES.GCM.open(box, using: key, authenticating: Data([type]))
        else { return nil }
        return plain
    }
}

/// Handshake state for one connection.
final class ServerSession {
    enum Step {
        case reply(UInt8, Data)
        case accepted(Data, phoneHex: String, newKey: Data?)
        case reject(UInt8)
        case drop
    }

    let store: PairingStore
    private(set) var ready = false
    /// Set when too many wrong codes made the receiver pick a new one.
    private(set) var codeRotated = false
    private(set) var channel: SecureChannel?
    /// Key for Mac -> phone frames (phone-as-display). Same as Crypto.displayKey in Kotlin.
    private(set) var displayKey: Data?
    private var stage = 0
    private var phoneId = Data(), phonePub = Data(), nonce = Data(), saved: Data?
    private let eph = P256.KeyAgreement.PrivateKey()

    init(store: PairingStore) { self.store = store }

    func handle(type: UInt8, payload: Data) -> Step {
        switch (stage, type) {
        case (0, Proto.tHello):
            guard payload.count == 1 + 16 + 65 else { return .drop }
            guard payload[payload.startIndex] == Proto.version else { return .reject(Proto.rVersion) }
            phoneId = payload.subdata(in: (payload.startIndex + 1)..<(payload.startIndex + 17))
            phonePub = payload.subdata(in: (payload.startIndex + 17)..<(payload.startIndex + 82))
            saved = store.savedKey(for: hexString(phoneId))
            nonce = randomData(16)
            stage = 1
            var body = store.receiverId
            body.append(eph.publicKey.x963Representation)
            body.append(nonce)
            body.append(saved != nil ? 1 : 0)
            return .reply(Proto.tServerHello, body)

        case (1, Proto.tAuth):
            guard payload.count == 33 else { return .drop }
            let mode = payload[payload.startIndex]
            let mac = payload.subdata(in: (payload.startIndex + 1)..<(payload.startIndex + 33))
            let secret: Data
            switch mode {
            case 1:
                guard let s = saved else { return .reject(Proto.rUnknown) }
                secret = s
            case 0:
                secret = Data(store.code.utf8)
            default:
                return .drop
            }
            guard let peer = try? P256.KeyAgreement.PublicKey(x963Representation: phonePub),
                  let ss = try? eph.sharedSecretFromKeyAgreement(with: peer) else { return .drop }
            let shared = ss.withUnsafeBytes { Data($0) }
            let t = sha256([Data("beam2".utf8), phoneId, store.receiverId, phonePub,
                            eph.publicKey.x963Representation, nonce])
            let authKey = hkdf32(secret + shared, salt: t, info: "beam auth v2")
            guard constantTimeEqual(mac, hmac32(authKey, [Data("C".utf8), t])) else {
                if mode == 0 { codeRotated = store.badTry() }
                return .reject(mode == 1 ? Proto.rUnknown : Proto.rBadCode)
            }
            let sessionKey = hkdf32(authKey, salt: t, info: "beam session v2")
            channel = SecureChannel(sessionKey)
            displayKey = hkdf32(sessionKey, salt: Data("beam-display".utf8), info: "beam display v2")
            ready = true
            stage = 2
            let newKey = mode == 0 ? hkdf32(authKey, salt: t, info: "beam ltk v2") : nil
            return .accepted(hmac32(authKey, [Data("S".utf8), t]), phoneHex: hexString(phoneId), newKey: newKey)

        default:
            return .drop
        }
    }
}

/// AES-256-GCM for frames the Mac sends (phone-as-display). Counter nonce, packet type as
/// authenticated data, output = ciphertext || 16-byte tag. Mirrors SecureChannel.seal in Kotlin.
final class SealChannel {
    private let key: SymmetricKey
    private var counter: UInt64 = 0
    init(_ k: Data) { key = SymmetricKey(data: k) }

    /// Call from one queue only: the counter order must match the send order.
    func seal(type: UInt8, _ plain: Data) -> Data? {
        var nonce = Data(count: 4)
        var c = counter.bigEndian
        nonce.append(Data(bytes: &c, count: 8))
        counter += 1
        guard let n = try? AES.GCM.Nonce(data: nonce),
              let box = try? AES.GCM.seal(plain, using: key, nonce: n, authenticating: Data([type])) else { return nil }
        return box.ciphertext + box.tag
    }
}
