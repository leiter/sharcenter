@file:OptIn(ExperimentalForeignApi::class)

package cut.the.crap.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFTypeRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanFalse
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSUserDefaults
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecAttrSynchronizable
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

/**
 * The few bytes [IosIdentityKeyStore] keeps, behind a seam so the store's logic is testable with a
 * fake and the Keychain itself is tested separately (`doc/IDENTITY_IOS_PLAN.md` T7).
 */
interface SecretItem {
    /** The stored bytes, or null when there are none. */
    fun read(): ByteArray?

    /** Stores [bytes], replacing what was there. */
    fun write(bytes: ByteArray)

    /** Removes the item; a missing item is not an error. */
    fun delete()
}

/**
 * One generic-password Keychain item, readable after the first unlock, **this device only** and
 * never synchronised to iCloud Keychain: the identity is moved between devices by the recovery
 * phrase or the identity file, deliberately, not by Apple (`IDENTITY_SPEC.md` D3, plan P5).
 *
 * Unexpected `OSStatus` values throw with the code; the bytes are never part of a message.
 */
class KeychainItem(private val service: String, private val account: String) : SecretItem {

    override fun read(): ByteArray? = memScoped {
        val query = query(
            kSecReturnData to kCFBooleanTrue,
            kSecMatchLimit to kSecMatchLimitOne,
        )
        val result = alloc<CFTypeRefVar>()
        val status = try {
            SecItemCopyMatching(query, result.ptr)
        } finally {
            CFRelease(query)
        }
        when (status) {
            errSecSuccess -> (CFBridgingRelease(result.value) as? NSData)?.toByteArray()
            errSecItemNotFound -> null
            else -> throw IllegalStateException("Keychain read failed: OSStatus $status")
        }
    }

    override fun write(bytes: ByteArray) {
        delete()
        val data = CFBridgingRetain(bytes.toNSData())
        val query = query(
            kSecValueData to data,
            kSecAttrAccessible to kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        )
        val status = try {
            SecItemAdd(query, null)
        } finally {
            CFRelease(query)
            CFRelease(data)
        }
        check(status == errSecSuccess) { "Keychain write failed: OSStatus $status" }
    }

    override fun delete() {
        val query = query()
        val status = try {
            SecItemDelete(query)
        } finally {
            CFRelease(query)
        }
        check(status == errSecSuccess || status == errSecItemNotFound) { "Keychain delete failed: OSStatus $status" }
    }

    /** Class, service, account and "not synchronisable", plus [extra]. The caller releases it. */
    private fun query(vararg extra: Pair<CFTypeRef?, CFTypeRef?>): CFMutableDictionaryRef {
        val dict = CFDictionaryCreateMutable(null, 0, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)!!
        val serviceRef = CFBridgingRetain(service)
        val accountRef = CFBridgingRetain(account)
        CFDictionaryAddValue(dict, kSecClass, kSecClassGenericPassword)
        CFDictionaryAddValue(dict, kSecAttrService, serviceRef)
        CFDictionaryAddValue(dict, kSecAttrAccount, accountRef)
        CFDictionaryAddValue(dict, kSecAttrSynchronizable, kCFBooleanFalse)
        extra.forEach { (key, value) -> CFDictionaryAddValue(dict, key, value) }
        // The dictionary retained them; drop our own references.
        CFRelease(serviceRef)
        CFRelease(accountRef)
        return dict
    }
}

/**
 * [IdentityKeyStore] for iOS: the seed in the Keychain ([KeychainItem]).
 *
 * The Keychain survives uninstalling the app, so on the first launch after a fresh install the
 * old item is wiped ([wipeIfFreshInstall]) — otherwise a reinstall would silently bring back an
 * identity the user may have meant to leave behind (plan P5).
 */
class IosIdentityKeyStore(
    private val item: SecretItem = KeychainItem(SERVICE, ACCOUNT),
    private val io: CoroutineDispatcher,
) : IdentityKeyStore {

    private val mutex = Mutex()

    override suspend fun loadSeed(): ByteArray? = locked {
        item.read()?.takeIf { it.size == ED25519_SEED_SIZE }
    }

    override suspend fun storeSeed(seed: ByteArray) = locked {
        require(seed.size == ED25519_SEED_SIZE) { "Seed must be $ED25519_SEED_SIZE bytes, was ${seed.size}" }
        item.write(seed)
    }

    override suspend fun clear() = locked { item.delete() }

    private suspend fun <T> locked(block: () -> T): T = mutex.withLock { withContext(io) { block() } }

    companion object {
        const val SERVICE = "cut.the.crap.sharecenter.identity"
        const val ACCOUNT = "seed"

        /** Set in `NSUserDefaults`, which (unlike the Keychain) is deleted with the app. */
        const val INSTALL_MARKER_KEY = "identity.installMarker"

        /**
         * Deletes a Keychain item left behind by an earlier install of the app. Runs once per
         * install, before anything reads the seed: UserDefaults go with the app, the Keychain does
         * not, so a missing marker means "fresh install".
         *
         * @return true if it wiped (that is, this is the first launch of this install).
         */
        fun wipeIfFreshInstall(defaults: NSUserDefaults, item: SecretItem): Boolean {
            if (defaults.boolForKey(INSTALL_MARKER_KEY)) return false
            item.delete()
            defaults.setBool(true, forKey = INSTALL_MARKER_KEY)
            return true
        }
    }
}
