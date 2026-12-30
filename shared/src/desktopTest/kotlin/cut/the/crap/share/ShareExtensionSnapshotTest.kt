package cut.the.crap.share

import com.google.common.truth.Truth.assertThat
import cut.the.crap.data.preferences.CountryUse
import cut.the.crap.data.rest.campaign.Campaign
import cut.the.crap.data.rest.campaign.CampaignCountry
import cut.the.crap.data.rest.campaign.CampaignPost
import cut.the.crap.ui.content.settings.AppSettings
import cut.the.crap.ui.content.settings.ThemePreference
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Test

/**
 * The snapshot the app hands the iOS Share Extension: the setting, the theme, and the campaign
 * countries already in the Android picker's order and with its labels.
 */
class ShareExtensionSnapshotTest {

    private val day = 86_400_000L

    private fun country(code: String, name: String, posts: Int = 1) = CampaignCountry(
        countryCode = code,
        countryName = name,
        flag = "🏳",
        defaultLanguage = "en",
        languages = listOf("en", code),
        url = "https://example.com/$code",
        hasParliamentAction = false,
        posts = (1..posts).map { CampaignPost(id = "$code-$it", language = "en", text = "Post $code $it") },
    )

    private val campaign = Campaign(
        name = "slug",
        version = 1,
        locateUrl = null,
        id = "c1",
        title = "Campaign One",
        countries = listOf(
            country("at", "Österreich"),
            country("de", "Deutschland", posts = 2),
            country("fr", "France"),
            country("xx", "Nowhere", posts = 0),
        ),
    )

    private suspend fun build(
        settings: AppSettings = AppSettings(),
        catalog: SnapshotCatalog? = catalogOf(listOf(campaign), fetchedAt = 42L),
        usage: Map<String, Map<String, CountryUse>> = emptyMap(),
    ) = buildShareExtensionSnapshot(
        settings = settings,
        labels = ShareExtensionLabels(),
        catalog = catalog,
        usageByCampaign = usage,
        usedTimes = { "Used $it" },
        postCount = { "$it posts" },
    )

    @Test
    fun `carries the setting and the theme`() = runBlocking {
        val snapshot = build(AppSettings(editSharedLinkBeforeSave = true, themePreference = ThemePreference.DARK))

        assertThat(snapshot.editBeforeSave).isTrue()
        assertThat(snapshot.theme).isEqualTo("dark")
        assertThat(build().editBeforeSave).isFalse()
        assertThat(build().theme).isEqualTo("system")
    }

    @Test
    fun `countries without posts are left out, labels and search keys are filled in`() = runBlocking {
        val snapshot = build()

        assertThat(snapshot.countries.map { it.countryCode }).containsExactly("at", "de", "fr").inOrder()
        val austria = snapshot.countries.first()
        assertThat(austria.campaignId).isEqualTo("c1")
        assertThat(austria.campaignTitle).isEqualTo("Campaign One")
        assertThat(austria.subtitle).isEqualTo("EN, AT")
        assertThat(austria.used).isFalse()
        assertThat(austria.searchName).isEqualTo("osterreich")
        assertThat(austria.searchCode).isEqualTo("at")
        assertThat(snapshot.countries[1].postsLabel).isEqualTo("2 posts")
        assertThat(snapshot.countries[1].posts.map { it.id }).containsExactly("de-1", "de-2").inOrder()
    }

    @Test
    fun `order is most recently used first, then by count, registry order underneath`() = runBlocking {
        val now = 100 * day
        val snapshot = build(
            usage = mapOf(
                "c1" to mapOf(
                    "fr" to CountryUse(count = 1, lastUsedAtMillis = now),
                    "de" to CountryUse(count = 9, lastUsedAtMillis = now - 3 * day),
                )
            )
        )

        assertThat(snapshot.order.map { snapshot.countries[it].countryCode })
            .containsExactly("fr", "de", "at").inOrder()
        val france = snapshot.countries.first { it.countryCode == "fr" }
        assertThat(france.subtitle).isEqualTo("Used 1 · EN, FR")
        assertThat(france.used).isTrue()
    }

    @Test
    fun `without a catalog the picker is empty, and a rebuild keeps the previous catalog`() = runBlocking {
        val empty = build(catalog = null)
        assertThat(empty.countries).isEmpty()
        assertThat(empty.campaignsFetchedAt).isNull()
        assertThat(empty.catalog()).isNull()

        val first = build()
        val rebuilt = build(catalog = first.catalog())
        assertThat(rebuilt).isEqualTo(first)
    }

    @Test
    fun `the JSON carries every field the Swift side decodes`() = runBlocking {
        val json = Json { encodeDefaults = true }
        val encoded = json.encodeToString(ShareExtensionSnapshot.serializer(), build())
        val root = json.parseToJsonElement(encoded).jsonObject

        assertThat(root.keys).containsAtLeast(
            "editBeforeSave", "theme", "labels", "campaignsFetchedAt", "countries", "order",
        )
        assertThat(root["labels"]!!.jsonObject.keys).containsAtLeast("saved", "searchEmpty", "copyText")
        assertThat(json.decodeFromString(ShareExtensionSnapshot.serializer(), encoded)).isEqualTo(build())
    }
}
