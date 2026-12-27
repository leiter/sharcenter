package cut.the.crap.di

import cut.the.crap.data.rest.AppConfig
import cut.the.crap.data.rest.networkModule
import cut.the.crap.data.rest.repositoryModule
import cut.the.crap.identity.IdentityFiles
import cut.the.crap.identity.IdentityGate
import cut.the.crap.identity.IdentityManager
import cut.the.crap.identity.RequestSigner
import cut.the.crap.identity.identityModule
import cut.the.crap.platform.NativeCrypto
import cut.the.crap.ui.content.settings.identity.IdentityViewModel
import io.ktor.client.HttpClient
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import platform.Foundation.NSData
import kotlin.test.Test
import kotlin.test.assertNotNull

/**
 * The iOS graph with identity (`doc/IDENTITY_IOS_PLAN.md` T9): what `setupKoin` loads must resolve
 * everything the identity screens and the signed HTTP client ask for. A missing binding here would
 * otherwise only show up as a crash when the user opens Settings → Identity on a phone.
 */
class IosKoinGraphTest {

    private object NoCrypto : NativeCrypto {
        override fun edPublicKey(seed: NSData) = NSData()
        override fun edSign(seed: NSData, message: NSData) = NSData()
        override fun edVerify(publicKey: NSData, message: NSData, signature: NSData) = false
        override fun gcmSeal(key: NSData, nonce: NSData, plaintext: NSData, aad: NSData) = NSData()
        override fun gcmOpen(key: NSData, nonce: NSData, ciphertext: NSData, aad: NSData): NSData? = null
    }

    @Test
    fun theIdentityPartOfTheGraphResolves() {
        val koin = koinApplication {
            modules(
                module { single { AppConfig(apiBaseUrl = "http://localhost", campaignBaseUrl = "https://example.invalid") } },
                iosPlatformModule,
                iosIdentityModule(NoCrypto),
                networkModule,
                repositoryModule,
                identityModule,
            )
        }.koin
        try {
            assertNotNull(koin.get<IdentityManager>())
            assertNotNull(koin.get<RequestSigner>())
            assertNotNull(koin.get<IdentityGate>())
            assertNotNull(koin.get<IdentityFiles>())
            assertNotNull(koin.get<HttpClient>())
            assertNotNull(koin.get<IdentityViewModel>())
        } finally {
            koin.close()
        }
    }
}
