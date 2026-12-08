import Foundation
import Security
import Shared

/// The phone's identity towards the TV: an RSA key that never leaves the Keychain, and the
/// self-signed certificate the shared Kotlin code builds for it. The TV remembers the certificate
/// after pairing, so both are kept on this device only and survive app updates.
final class Keychain: IosKeychain {
    private static let keyTag = Data("app.tvremote.phone.client-key".utf8)
    // v2: the certificate name became unique per install. The old certificate is removed in reset().
    private static let certLabel = "app.tvremote.phone.client-certificate.v2"
    private static let oldCertLabels = ["app.tvremote.phone.client-certificate"]

    private var privateKey: SecKey? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassKey,
            kSecAttrApplicationTag as String: Self.keyTag,
            kSecAttrKeyType as String: kSecAttrKeyTypeRSA,
            kSecReturnRef as String: true,
        ]
        var item: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &item) == errSecSuccess, let item else { return nil }
        return (item as! SecKey)
    }

    /// PKCS#1 RSAPublicKey of the stored key, creating a 2048-bit key first if there is none.
    func publicKey() -> Data? {
        let key = privateKey ?? createKey()
        guard let key, let pub = SecKeyCopyPublicKey(key),
              let der = SecKeyCopyExternalRepresentation(pub, nil) as Data? else { return nil }
        return der
    }

    private func createKey() -> SecKey? {
        let attributes: [String: Any] = [
            kSecAttrKeyType as String: kSecAttrKeyTypeRSA,
            kSecAttrKeySizeInBits as String: 2048,
            kSecPrivateKeyAttrs as String: [
                kSecAttrIsPermanent as String: true,
                kSecAttrApplicationTag as String: Self.keyTag,
                kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
            ],
        ]
        return SecKeyCreateRandomKey(attributes as CFDictionary, nil)
    }

    /// PKCS#1 v1.5 signature with SHA-256 over `data`.
    func sign(data: Data) -> Data? {
        guard let key = privateKey,
              let sig = SecKeyCreateSignature(key, .rsaSignatureMessagePKCS1v15SHA256, data as CFData, nil) else { return nil }
        return sig as Data
    }

    func certificate() -> Data? {
        storedCertificate.map { SecCertificateCopyData($0) as Data }
    }

    private var storedCertificate: SecCertificate? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassCertificate,
            kSecAttrLabel as String: Self.certLabel,
            kSecReturnRef as String: true,
        ]
        var item: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &item) == errSecSuccess, let item else { return nil }
        return (item as! SecCertificate)
    }

    func storeCertificate(der: Data) -> Bool {
        guard let cert = SecCertificateCreateWithData(nil, der as CFData) else { return false }
        SecItemDelete([kSecClass as String: kSecClassCertificate, kSecAttrLabel as String: Self.certLabel] as CFDictionary)
        let add: [String: Any] = [
            kSecClass as String: kSecClassCertificate,
            kSecValueRef as String: cert,
            kSecAttrLabel as String: Self.certLabel,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        return SecItemAdd(add as CFDictionary, nil) == errSecSuccess
    }

    /// Deletes the key and certificate, so a half-finished setup starts again from scratch.
    func reset() {
        SecItemDelete([kSecClass as String: kSecClassKey, kSecAttrApplicationTag as String: Self.keyTag] as CFDictionary)
        for label in [Self.certLabel] + Self.oldCertLabels {
            SecItemDelete([kSecClass as String: kSecClassCertificate, kSecAttrLabel as String: label] as CFDictionary)
        }
    }

    func hasIdentity() -> Bool { identity() != nil }

    /// The Keychain pairs the key and certificate into an identity by itself. As Apple DTS advises,
    /// list every identity and pick the one whose certificate is ours.
    func identity() -> SecIdentity? {
        guard let mine = storedCertificate.map({ SecCertificateCopyData($0) as Data }) else { return nil }
        let query: [String: Any] = [
            kSecClass as String: kSecClassIdentity,
            kSecMatchLimit as String: kSecMatchLimitAll,
            kSecReturnRef as String: true,
        ]
        var items: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &items) == errSecSuccess,
              let identities = items as? [SecIdentity] else { return nil }
        return identities.first { identity in
            var cert: SecCertificate?
            return SecIdentityCopyCertificate(identity, &cert) == errSecSuccess
                && cert.map { SecCertificateCopyData($0) as Data } == mine
        }
    }
}

/// Small secrets as generic passwords, kept on this device only (not in backups or other devices).
/// Holds the TV browser pairing credential, one item per key.
final class Secrets: IosSecrets {
    private static let service = "app.tvremote.browser"

    private func query(_ key: String) -> [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: Self.service,
            kSecAttrAccount as String: key,
        ]
    }

    func get(key: String) -> String? {
        var q = query(key)
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var item: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &item) == errSecSuccess, let data = item as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    func set(key: String, value: String) -> Bool {
        SecItemDelete(query(key) as CFDictionary)
        var add = query(key)
        add[kSecValueData as String] = Data(value.utf8)
        add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        return SecItemAdd(add as CFDictionary, nil) == errSecSuccess
    }

    func delete(key: String) {
        SecItemDelete(query(key) as CFDictionary)
    }
}
