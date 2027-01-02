package cut.the.crap.share

import cut.the.crap.data.preferences.CountryUse
import cut.the.crap.data.rest.campaign.Campaign
import cut.the.crap.ui.content.campaign.byCountryUsage
import cut.the.crap.ui.content.campaign.foldForSearch
import cut.the.crap.ui.content.settings.AppSettings
import cut.the.crap.ui.content.settings.ThemePreference
import kotlinx.serialization.Serializable

/**
 * Everything the iOS Share Extension needs from the app, written by the app into the App Group as
 * one JSON file (`share-extension.json`) and read by the extension on every share.
 *
 * The extension is a separate, small process that cannot open the app's database or settings, so
 * the app hands over a finished picture instead: the "edit before saving" setting, the theme, the
 * form's texts, and the campaign countries **already sorted and labelled** by the same rules the
 * Android picker uses ([byCountryUsage], the plural strings). The Swift side only displays it and
 * filters by the search tiers — no ranking rule exists twice.
 *
 * A **file format shared with Swift** (`iosApp/ShareExtension/ShareModels.swift`, `Snapshot`):
 * field names are the contract; add fields with defaults only.
 */
@Serializable
data class ShareExtensionSnapshot(
    val editBeforeSave: Boolean = false,
    /** "system", "light" or "dark" — the app's own theme setting. */
    val theme: String = "system",
    val labels: ShareExtensionLabels = ShareExtensionLabels(),
    /** When [countries] was last fetched from the server, epoch millis; null before the first fetch. */
    val campaignsFetchedAt: Long? = null,
    /** Every country with posts of every campaign, in campaign then registry order. */
    val countries: List<SnapshotCountry> = emptyList(),
    /** Indices into [countries], most recently / most often used first — the picker's order. */
    val order: List<Int> = emptyList(),
)

/** The extension's texts, resolved from strings.xml by the app so there is one source of them. */
@Serializable
data class ShareExtensionLabels(
    val title: String = "Save link",
    val link: String = "Link",
    val keywords: String = "Keywords (comma-separated)",
    val comment: String = "Comment / quote (optional)",
    val pickCampaignText: String = "Use campaign text…",
    val saveAsPost: String = "Save as Post",
    val saveToLink: String = "Save to link",
    val copyText: String = "Copy text",
    val pickerTitle: String = "Pick a campaign post",
    val pickerEmpty: String = "No campaign posts available",
    val searchHint: String = "Find a country",
    /** Contains `%1$s` for the query. */
    val searchEmpty: String = "No country matches “%1\$s”.",
    val backToCountries: String = "Back to countries",
    val save: String = "Save",
    val cancel: String = "Cancel",
    val saved: String = "Saved to ShareCenter",
    val replyOnX: String = "Reply on X",
    val quoteOnX: String = "Quote on X",
    val replyReady: String = "Reply ready. Open ShareCenter to continue on X.",
    val quoteReady: String = "Quote ready. Open ShareCenter to continue on X.",
)

@Serializable
data class SnapshotCountry(
    val campaignId: String,
    val campaignTitle: String,
    val countryCode: String,
    val countryName: String,
    val flag: String,
    val languages: List<String>,
    val posts: List<SnapshotPost>,
    /** "Used 3 times · DE, EN", or just the languages — the row's second line. */
    val subtitle: String = "",
    /** True when [subtitle] reports usage, which the row highlights. */
    val used: Boolean = false,
    /** "3 posts". */
    val postsLabel: String = "",
    /** [countryName] and [countryCode] folded by `foldForSearch`, for the extension's search. */
    val searchName: String = "",
    val searchCode: String = "",
)

@Serializable
data class SnapshotPost(val id: String, val language: String, val text: String)

/** The campaign part of a snapshot, as it was fetched: what a rebuild starts from. */
data class SnapshotCatalog(val fetchedAt: Long, val countries: List<SnapshotCountry>)

/** Flattens fetched campaigns into the catalog, keeping only countries with posts. */
fun catalogOf(campaigns: List<Campaign>, fetchedAt: Long): SnapshotCatalog = SnapshotCatalog(
    fetchedAt = fetchedAt,
    countries = campaigns.flatMap { campaign ->
        campaign.countriesWithPosts.map { country ->
            SnapshotCountry(
                campaignId = campaign.id,
                campaignTitle = campaign.displayTitle,
                countryCode = country.countryCode,
                countryName = country.countryName,
                flag = country.flag,
                languages = country.languages,
                posts = country.posts.map { SnapshotPost(it.id, it.language, it.text) },
            )
        }
    },
)

/** The catalog a previous snapshot carried, so a rebuild without a fresh fetch keeps the campaigns. */
fun ShareExtensionSnapshot.catalog(): SnapshotCatalog? =
    campaignsFetchedAt?.let { SnapshotCatalog(it, countries) }

/**
 * Builds the snapshot. Suspending only because the plural labels come from compose resources;
 * [usedTimes] and [postCount] are those lookups (`campaign_picker_used_times`,
 * `campaign_picker_country_posts`), passed in so tests need no resources.
 */
suspend fun buildShareExtensionSnapshot(
    settings: AppSettings,
    labels: ShareExtensionLabels,
    catalog: SnapshotCatalog?,
    usageByCampaign: Map<String, Map<String, CountryUse>>,
    usedTimes: suspend (Int) -> String,
    postCount: suspend (Int) -> String,
): ShareExtensionSnapshot {
    val countries = catalog?.countries.orEmpty().map { country ->
        val use = usageByCampaign[country.campaignId]?.get(country.countryCode)
        val languages = country.languages.joinToString(", ") { it.uppercase() }
        country.copy(
            subtitle = if (use != null) usedTimes(use.count) + " · " + languages else languages,
            used = use != null,
            postsLabel = postCount(country.posts.size),
            searchName = country.countryName.foldForSearch(),
            searchCode = country.countryCode.foldForSearch(),
        )
    }
    val uses = countries.map { usageByCampaign[it.campaignId]?.get(it.countryCode) }
    // sortedWith is stable, so the campaign's registry order stays underneath, as on Android.
    val order = countries.indices.sortedWith(byCountryUsage { index -> uses[index] })

    return ShareExtensionSnapshot(
        editBeforeSave = settings.editSharedLinkBeforeSave,
        theme = when (settings.themePreference) {
            ThemePreference.SYSTEM -> "system"
            ThemePreference.LIGHT -> "light"
            ThemePreference.DARK -> "dark"
        },
        labels = labels,
        campaignsFetchedAt = catalog?.fetchedAt,
        countries = countries,
        order = order,
    )
}
