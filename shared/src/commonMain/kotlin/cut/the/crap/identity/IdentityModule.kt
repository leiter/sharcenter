package cut.the.crap.identity

import cut.the.crap.data.rest.identity.IdentityRepository
import cut.the.crap.data.rest.identity.IdentityRepositoryImpl
import cut.the.crap.ui.content.settings.identity.IdentityViewModel
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.bind
import org.koin.dsl.module

/**
 * The identity layer: key material, and the two calls that register it with the server.
 *
 * Loaded per platform alongside the module that binds [cut.the.crap.platform.CryptoProvider],
 * [cut.the.crap.platform.SymmetricCrypto] and [cut.the.crap.platform.IdentityKeyStore]:
 * Bouncy Castle and the Android Keystore / a desktop file on the JVM targets, CryptoKit and the
 * Keychain on iOS (`iosIdentityModule`). A target that loads this module without those three
 * bindings fails at startup, which is the point — the `CtcSignature` plugin and
 * `rememberIdentitySupported()` still resolve optionally, so leaving the module out entirely
 * (as iOS did until `doc/IDENTITY_IOS_PLAN.md` T9) means unsigned requests and no identity UI.
 */
val identityModule = module {
    singleOf(::IdentityManager)
    single<RequestSigner> { get<IdentityManager>() }
    singleOf(::IdentityRepositoryImpl) bind IdentityRepository::class
    factoryOf(::IdentityGate)
    factory { IdentityFileCodec(get(), get()) }
    factoryOf(::IdentityFiles)

    // Registered here rather than in the common ViewModelModule: it depends on the two bindings
    // above, so on a platform without them it must not exist at all.
    viewModel { IdentityViewModel(get(), get(), get(), get(), get(), get()) }
}
