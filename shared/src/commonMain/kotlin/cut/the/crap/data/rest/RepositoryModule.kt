package cut.the.crap.data.rest

import cut.the.crap.data.preferences.CAMPAIGN_COUNTRY_HISTORY_STORE
import cut.the.crap.data.preferences.CAMPAIGN_HIDDEN_POSTS_STORE
import cut.the.crap.data.preferences.COLOR_HISTORY_STORE
import cut.the.crap.data.preferences.CampaignCountryHistoryRepository
import cut.the.crap.data.preferences.CampaignHiddenPostsRepository
import cut.the.crap.data.preferences.IDENTITY_PREFERENCES_STORE
import cut.the.crap.data.preferences.IdentityPreferencesRepository
import cut.the.crap.data.preferences.RecoveryReminderStore
import cut.the.crap.data.preferences.ColorHistoryRepository
import cut.the.crap.data.preferences.SETTINGS_STORE
import cut.the.crap.data.preferences.SettingsRepository
import cut.the.crap.data.preferences.createPreferencesStore
import cut.the.crap.data.rest.bluesky.BlueskyRepository
import cut.the.crap.data.rest.bluesky.BlueskyRepositoryImpl
import cut.the.crap.data.rest.campaign.CampaignRepository
import cut.the.crap.data.rest.campaign.CampaignRepositoryImpl
import cut.the.crap.data.rest.eci.EciStatisticsRepository
import cut.the.crap.data.rest.eci.EciStatisticsRepositoryImpl
import cut.the.crap.data.rest.mastodon.MastodonRepository
import cut.the.crap.data.rest.mastodon.MastodonRepositoryImpl
import cut.the.crap.data.rest.reddit.RedditRepository
import cut.the.crap.data.rest.reddit.RedditRepositoryImpl
import cut.the.crap.data.rest.task.JobQueueRepository
import cut.the.crap.data.rest.task.JobQueueRepositoryImpl
import cut.the.crap.data.rest.tiktok.TikTokRepository
import cut.the.crap.data.rest.tiktok.TikTokRepositoryImpl
import cut.the.crap.reminder.ReminderDispatcher
import cut.the.crap.reminder.ReminderScheduleSync
import cut.the.crap.tools.UrlResolver
import kotlinx.coroutines.flow.first
import org.koin.core.module.dsl.factoryOf
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module

/**
 * Remote-repository interface bindings plus the settings collaborators, now in commonMain — every
 * binding here is platform-agnostic. `factory` mirrors the previous unscoped lifetime.
 *
 * `YouTubeMetadataBackfiller` is deliberately *not* bound here: it still lives in :app (it uses the
 * Context-bound DataStore delegate), so Android binds it in its own module. Nothing in common code
 * injects it — only the Android launcher does, at startup.
 */
val repositoryModule = module {
    factoryOf(::MessageRepositoryImpl) bind MessageRepository::class
    factoryOf(::YouTubeRepositoryImpl) bind YouTubeRepository::class
    factoryOf(::BlueskyRepositoryImpl) bind BlueskyRepository::class
    factoryOf(::MastodonRepositoryImpl) bind MastodonRepository::class
    factoryOf(::TikTokRepositoryImpl) bind TikTokRepository::class
    factoryOf(::RedditRepositoryImpl) bind RedditRepository::class
    factoryOf(::JobQueueRepositoryImpl) bind JobQueueRepository::class
    factoryOf(::CampaignRepositoryImpl) bind CampaignRepository::class
    // Dormant since the campaign swap — kept bound so the ECI feature still compiles.
    factoryOf(::EciStatisticsRepositoryImpl) bind EciStatisticsRepository::class

    // The preferences stores. These MUST be singles: DataStore throws if two live instances share
    // a file, and the repositories above are factories. Previously the Android
    // `preferencesDataStore` delegate hid this by caching the store on the Context.
    single(named(SETTINGS_STORE)) { createPreferencesStore(SETTINGS_STORE) }
    single(named(COLOR_HISTORY_STORE)) { createPreferencesStore(COLOR_HISTORY_STORE) }
    single(named(CAMPAIGN_HIDDEN_POSTS_STORE)) { createPreferencesStore(CAMPAIGN_HIDDEN_POSTS_STORE) }
    single(named(CAMPAIGN_COUNTRY_HISTORY_STORE)) { createPreferencesStore(CAMPAIGN_COUNTRY_HISTORY_STORE) }
    single(named(IDENTITY_PREFERENCES_STORE)) { createPreferencesStore(IDENTITY_PREFERENCES_STORE) }

    // Resolves /i/status/ and short links; holds a Ktor client. Was a static object.
    factoryOf(::UrlResolver)

    // Previously provided implicitly by Hilt via constructors (unscoped).
    factory { SettingsRepository(get(named(SETTINGS_STORE))) }
    factory { ColorHistoryRepository(get(named(COLOR_HISTORY_STORE))) }
    factory { CampaignHiddenPostsRepository(get(named(CAMPAIGN_HIDDEN_POSTS_STORE))) }
    factory { CampaignCountryHistoryRepository(get(named(CAMPAIGN_COUNTRY_HISTORY_STORE))) }
    factory<RecoveryReminderStore> { IdentityPreferencesRepository(get(named(IDENTITY_PREFERENCES_STORE))) }

    // Action reminders (doc/ACTION_REMINDER_SPEC.md §4.3). The platform supplies the scheduler and
    // notifier; hidden posts reach the dispatcher as a function so it is testable without DataStore.
    factory {
        val hiddenPosts = get<CampaignHiddenPostsRepository>()
        ReminderDispatcher(get(), get(), { hiddenPosts.hiddenKeys.first() })
    }
    factoryOf(::ReminderScheduleSync)
}
