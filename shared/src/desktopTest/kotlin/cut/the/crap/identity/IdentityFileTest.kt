package cut.the.crap.identity

import cut.the.crap.fake.FakeIdentityKeyStore
import cut.the.crap.platform.JvmCryptoProvider
import cut.the.crap.platform.JvmSymmetricCrypto
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The password-encrypted identity file (`doc/IDENTITY_SPEC.md` §6.4, plan E1–E3). */
class IdentityFileTest {

    private val symmetric = JvmSymmetricCrypto()

    /** Low iterations keep the suite fast; the default is covered once, below. */
    private fun codec(iterations: Int = 1000) =
        IdentityFileCodec(symmetric, randomBytes = { JvmCryptoProvider().randomBytes(it) }, iterations = iterations)

    private val seed = ByteArray(32) { it.toByte() }
    private val password = "correct horse battery"

    // --- the fixed vector, shared with the iOS suite ------------------------------------------

    @Test
    fun `the file is byte-compatible with CryptoKit`() {
        val text = codec().write(
            seed, "user-1", "Alice", password, createdAt = 1_767_000_000,
            salt = ByteArray(16) { (it + 0x40).toByte() },
            nonce = ByteArray(12) { (it + 0x80).toByte() },
        )
        val file = Json.parseToJsonElement(text).jsonObject

        assertEquals("ctc-identity", file.string("format"))
        assertEquals(1, file["v"]!!.jsonPrimitive.int)
        assertEquals("QEFCQ0RFRkdISUpLTE1OTw", file.obj("kdf").string("salt"))
        assertEquals(1000, file.obj("kdf")["iter"]!!.jsonPrimitive.int)
        assertEquals("gIGCg4SFhoeIiYqL", file.obj("cipher").string("nonce"))
        // Computed with CommonCrypto PBKDF2 + CryptoKit AES.GCM over the same payload and AAD.
        assertEquals(
            "MhCCdBelugft6XqVocMBBcLpZrtCu-65I7llzLT0xlh8UThVAN8qC1wx_CO6e1g-RAEEMN6Ihb5YILnXgieR-PaOIF4bJuC_" +
                "hy0rshZs6y2vcg_pAjNIL_4D7mOEoY2gsjB_sy8Zb0a-aAtvaZkI7g",
            file.string("ciphertext"),
        )
    }

    // --- round trip and failures --------------------------------------------------------------

    @Test
    fun `what is written opens again with the same password`() {
        val read = codec().read(codec().write(seed, "user-1", null, password, 1), password)

        val valid = assertIs<IdentityFileReadResult.Valid>(read)
        assertContentEquals(seed, valid.seed)
        assertEquals("user-1", valid.userId)
        assertNull(valid.displayName)
    }

    @Test
    fun `the default iteration count round-trips too`() {
        val strong = codec(IdentityFileCodec.DEFAULT_ITERATIONS)
        assertIs<IdentityFileReadResult.Valid>(strong.read(strong.write(seed, null, null, password, 1), password))
    }

    @Test
    fun `a wrong password is reported as such`() {
        val text = codec().write(seed, null, null, password, 1)
        assertEquals(IdentityFileReadResult.WrongPassword, codec().read(text, "correct horse batterY"))
    }

    @Test
    fun `changing any header field breaks the file`() {
        val text = codec().write(seed, null, null, password, 1)
        val tamperedIter = text.replace("\"iter\": 1000", "\"iter\": 1001")
        assertTrue(tamperedIter != text)
        assertEquals(IdentityFileReadResult.WrongPassword, codec().read(tamperedIter, password))
    }

    @Test
    fun `other files are told apart`() {
        assertEquals(IdentityFileReadResult.NotAnIdentityFile, codec().read("not json", password))
        assertEquals(IdentityFileReadResult.NotAnIdentityFile, codec().read("""{"title":"campaign"}""", password))
        val other = codec().write(seed, null, null, password, 1).replace("ctc-identity", "something-else")
        assertEquals(IdentityFileReadResult.NotAnIdentityFile, codec().read(other, password))
    }

    @Test
    fun `a newer version is refused as newer, not as broken`() {
        val newer = codec().write(seed, null, null, password, 1).replace("\"v\": 1", "\"v\": 2")
        assertEquals(IdentityFileReadResult.UnsupportedVersion, codec().read(newer, password))
    }

    @Test
    fun `absurd iteration counts are refused before any work is done`() {
        val text = codec().write(seed, null, null, password, 1)
        assertEquals(IdentityFileReadResult.Corrupt, codec().read(text.replace("\"iter\": 1000", "\"iter\": 0"), password))
        assertEquals(
            IdentityFileReadResult.Corrupt,
            codec().read(text.replace("\"iter\": 1000", "\"iter\": 2000000000"), password),
        )
    }

    // --- IdentityFiles: the key store side ----------------------------------------------------

    @Test
    fun `export then import on another device yields the same identity`() = runTest {
        val crypto = JvmCryptoProvider()
        val source = IdentityManager(FakeIdentityKeyStore(), crypto).also { it.getOrCreate() }
        val text = IdentityFiles(source, codec()).export(password, "user-1", "Alice", 1)!!

        val targetStore = FakeIdentityKeyStore()
        val target = IdentityManager(targetStore, crypto)
        val result = IdentityFiles(target, codec()).import(text, password)

        assertEquals(IdentityImportResult.Imported("user-1", "Alice"), result)
        assertEquals(source.current(), target.current())
    }

    @Test
    fun `a failed import leaves the current identity untouched`() = runTest {
        val store = FakeIdentityKeyStore()
        val manager = IdentityManager(store, JvmCryptoProvider()).also { it.getOrCreate() }
        val before = manager.current()
        val text = IdentityFiles(manager, codec()).export(password, null, null, 1)!!
        val writes = store.stores

        val result = IdentityFiles(manager, codec()).import(text, "wrong password!!")

        assertEquals(IdentityImportResult.WrongPassword, result)
        assertEquals(before, manager.current())
        assertEquals(writes, store.stores)
    }

    @Test
    fun `nothing to export without an identity, and short passwords are refused`() = runTest {
        val files = IdentityFiles(IdentityManager(FakeIdentityKeyStore(), JvmCryptoProvider()), codec())
        assertNull(files.export(password, null, null, 1))
        assertFailsWith<IllegalArgumentException> { files.export("short", null, null, 1) }
    }
}

private fun JsonObject.string(key: String) = (this[key] as JsonPrimitive).content
private fun JsonObject.obj(key: String) = this[key]!!.jsonObject
