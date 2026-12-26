package cut.the.crap.identity

import cut.the.crap.data.rest.AppError
import cut.the.crap.data.rest.Result
import cut.the.crap.fake.FakeIdentityKeyStore
import cut.the.crap.fake.FakeIdentityRepository
import cut.the.crap.platform.JvmCryptoProvider
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The step between tapping Create/Join and a request the server accepts (`IDENTITY_IOS_PLAN.md` T2). */
class IdentityGateTest {

    private val keyStore = FakeIdentityKeyStore()
    private val repository = FakeIdentityRepository()
    private val gate = IdentityGate(IdentityManager(keyStore, JvmCryptoProvider()), repository)

    private val unknownKey = Result.Error(AppError.Client(401, "unknown_key"), retryable = false)

    @Test
    fun `a fresh install has no identity`() = runTest {
        assertFalse(gate.hasIdentity())
    }

    @Test
    fun `createAndRegister makes the key and registers it with the trimmed name`() = runTest {
        val result = gate.createAndRegister("  Alice  ")

        assertIs<Result.Success<Unit>>(result)
        assertTrue(gate.hasIdentity())
        assertEquals(listOf("register"), repository.calls)
        assertEquals("Alice", repository.profile?.displayName)
    }

    @Test
    fun `a blank name registers nameless`() = runTest {
        gate.createAndRegister("   ")
        assertEquals(null, repository.profile?.displayName)
    }

    @Test
    fun `a failed registration keeps the key, so the next action can register it`() = runTest {
        repository.failure = Result.Error(AppError.Network("offline"))

        val result = gate.createAndRegister(null)

        assertIs<Result.Error>(result)
        assertTrue(gate.hasIdentity())
    }

    @Test
    fun `a successful action passes straight through`() = runTest {
        var calls = 0
        val result = gate.runSigned { calls++; Result.Success("ok") }

        assertEquals("ok", (result as Result.Success).data)
        assertEquals(1, calls)
        assertTrue(repository.calls.isEmpty())
    }

    @Test
    fun `an unregistered key is registered once and the action retried`() = runTest {
        gate.createAndRegister(null)
        repository.calls.clear()
        val outcomes = ArrayDeque(listOf<Result<String>>(unknownKey, Result.Success("joined")))

        val result = gate.runSigned { outcomes.removeFirst() }

        assertEquals("joined", (result as Result.Success).data)
        assertEquals(listOf("register"), repository.calls)
    }

    @Test
    fun `if registering fails, the original rejection is returned`() = runTest {
        gate.createAndRegister(null)
        repository.failure = Result.Error(AppError.Network("offline"))
        var calls = 0

        val result = gate.runSigned { calls++; unknownKey }

        assertSame(unknownKey, result)
        assertEquals(1, calls, "no retry without a successful registration")
    }

    @Test
    fun `a revoked key is not re-registered`() = runTest {
        gate.createAndRegister(null)
        repository.calls.clear()
        val revoked = Result.Error(AppError.Client(401, "key_revoked"), retryable = false)

        val result = gate.runSigned { revoked }

        assertSame(revoked, result)
        assertTrue(repository.calls.isEmpty())
    }

    @Test
    fun `without a key there is nothing to register`() = runTest {
        val result = gate.runSigned { unknownKey }

        assertSame(unknownKey, result)
        assertTrue(repository.calls.isEmpty())
        assertFalse(gate.hasIdentity(), "runSigned must never create a key on its own")
    }
}
