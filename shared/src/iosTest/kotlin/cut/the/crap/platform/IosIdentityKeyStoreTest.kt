package cut.the.crap.platform

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import platform.Foundation.NSUserDefaults
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `doc/IDENTITY_IOS_PLAN.md` T7 (key store) and T8 (fresh-install wipe). */
class IosIdentityKeyStoreTest {

    private class FakeItem(var bytes: ByteArray? = null) : SecretItem {
        var deletes = 0
        override fun read() = bytes
        override fun write(bytes: ByteArray) { this.bytes = bytes.copyOf() }
        override fun delete() { deletes++; bytes = null }
    }

    private val suite = "cut.the.crap.test.identity"
    private val defaults = NSUserDefaults(suiteName = suite)

    @AfterTest
    fun cleanUp() {
        defaults.removePersistentDomainForName(suite)
    }

    @Test
    fun storeLoadReplaceAndClear() = runTest {
        val store = IosIdentityKeyStore(FakeItem(), Dispatchers.Default)
        assertNull(store.loadSeed())

        store.storeSeed(ByteArray(32) { 1 })
        assertContentEquals(ByteArray(32) { 1 }, store.loadSeed())

        store.storeSeed(ByteArray(32) { 2 })
        assertContentEquals(ByteArray(32) { 2 }, store.loadSeed())

        store.clear()
        assertNull(store.loadSeed())
    }

    @Test
    fun aWrongSizedSeedIsNeitherStoredNorReturned() = runTest {
        val store = IosIdentityKeyStore(FakeItem(ByteArray(7)), Dispatchers.Default)
        assertNull(store.loadSeed(), "a damaged item reads as no identity")
        assertFailsWith<IllegalArgumentException> { store.storeSeed(ByteArray(31)) }
    }

    @Test
    fun theFirstLaunchOfAnInstallWipesALeftoverItemOnce() {
        val item = FakeItem(ByteArray(32))

        assertTrue(IosIdentityKeyStore.wipeIfFreshInstall(defaults, item))
        assertNull(item.bytes)

        item.bytes = ByteArray(32)
        assertFalse(IosIdentityKeyStore.wipeIfFreshInstall(defaults, item))
        assertContentEquals(ByteArray(32), item.bytes, "later launches leave the identity alone")
        assertEquals(1, item.deletes)
    }

    @Test
    fun aFailedWipeIsRetriedOnTheNextLaunch() {
        val failing = object : SecretItem {
            override fun read(): ByteArray? = null
            override fun write(bytes: ByteArray) = Unit
            override fun delete() = throw IllegalStateException("Keychain delete failed: OSStatus -1")
        }
        assertFailsWith<IllegalStateException> { IosIdentityKeyStore.wipeIfFreshInstall(defaults, failing) }
        assertTrue(IosIdentityKeyStore.wipeIfFreshInstall(defaults, FakeItem()), "marker was not set")
    }

    /**
     * The real Keychain. The bare Kotlin/Native test binary on the simulator gets no keychain
     * (`errSecNotAvailable`, -25291; on some setups `errSecMissingEntitlement`, -34018); then this
     * returns early, and the Xcode test target — which runs inside the signed app — covers it.
     */
    @Test
    fun theKeychainItemRoundTrips() {
        val item = KeychainItem("cut.the.crap.sharecenter.identity.test", "seed")
        try {
            item.delete()
        } catch (e: IllegalStateException) {
            if (NO_KEYCHAIN.any { e.message.orEmpty().endsWith(it) }) return
            throw e
        }
        assertNull(item.read())
        item.write(ByteArray(32) { 3 })
        assertContentEquals(ByteArray(32) { 3 }, item.read())
        item.write(ByteArray(32) { 4 })
        assertContentEquals(ByteArray(32) { 4 }, item.read())
        item.delete()
        assertNull(item.read())
        item.delete() // already gone is fine
    }

    private companion object {
        val NO_KEYCHAIN = listOf("-25291", "-34018")
    }
}
