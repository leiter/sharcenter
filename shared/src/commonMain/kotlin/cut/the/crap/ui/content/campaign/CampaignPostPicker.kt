package cut.the.crap.ui.content.campaign

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cut.the.crap.data.preferences.CountryUse
import cut.the.crap.data.rest.campaign.Campaign
import cut.the.crap.data.rest.campaign.CampaignCountry
import cut.the.crap.data.rest.campaign.CampaignPost
import cut.the.crap.data.rest.campaign.CampaignRepository
import cut.the.crap.shared.resources.Res
import cut.the.crap.shared.resources.campaign_country_search_empty
import cut.the.crap.shared.resources.campaign_country_search_hint
import cut.the.crap.shared.resources.campaign_picker_back_to_countries
import cut.the.crap.shared.resources.campaign_picker_country_posts
import cut.the.crap.shared.resources.campaign_picker_used_times
import cut.the.crap.shared.resources.share_edit_dialog_campaign_picker_empty
import cut.the.crap.ui.components.SearchField
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Exposed for tests: the picker's search field carries no text of its own to find it by. */
const val CAMPAIGN_PICKER_SEARCH_TAG = "campaign_picker_search"

/**
 * What the user chose in [CampaignPostPickerBody]: the post, plus the country and campaign it came
 * from.
 *
 * The country travels with the post deliberately. The post text alone is what the *caller* needs
 * today, but the country is what makes a choice repeatable — it is the key a "use my country again"
 * default would be stored under, and the post id alone cannot reconstruct it.
 */
data class CampaignPostPick(
    val campaignId: String,
    val campaignTitle: String,
    val country: CampaignCountry,
    val post: CampaignPost,
)

/**
 * Picks one ready-made campaign post, by country.
 *
 * Replaces a flat list of every post of every country of every campaign, labelled
 * `"<campaign> — EN en-1"`, which dropped the country entirely — the one thing that distinguishes
 * these posts, since each is addressed to that country's representatives. With a campaign the size
 * of abu-safiya that was several hundred indistinguishable rows and no way to search them, so
 * finding your country by hand in the Campaigns tab and copying the text out was genuinely faster.
 *
 * Two levels, not a tree: countries, then that country's posts. A country whose posts are all in
 * one language has nothing to choose between, so tapping it picks straight through and the second
 * level never appears — which is the common case, and the whole point.
 *
 * Chrome-free on purpose: no dialog, no scaffold. The caller supplies the container, so the same
 * body serves the Android share dialog and, later, an iOS share extension.
 */
@Composable
fun CampaignPostPickerBody(
    campaigns: List<Campaign>?,
    onPick: (CampaignPostPick) -> Unit,
    modifier: Modifier = Modifier,
    usageByCampaign: Map<String, Map<String, CountryUse>> = emptyMap(),
) {
    // Survives rotation: this sits in a dialog over a transparent activity, and losing a typed
    // query to a rotation would send the user back to scrolling.
    var query by rememberSaveable { mutableStateOf("") }
    var openCountry by rememberSaveable { mutableStateOf<String?>(null) }

    if (campaigns == null) {
        Box(modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    // Flattened across campaigns: the user is looking for a country, and which campaign it belongs
    // to is an answer, not a question they want to navigate. Countries without posts are dropped —
    // there is nothing here to pick from them.
    val entries: List<CountryEntry> = remember(campaigns, usageByCampaign) {
        campaigns.flatMap { campaign ->
            val usage = usageByCampaign[campaign.id].orEmpty()
            campaign.countriesWithPosts.map { country ->
                CountryEntry(campaign, country, use = usage[country.countryCode])
            }
        }
            // Most recently used first, use count deciding within a day, and the campaign's own
            // registry order left intact underneath — see byCountryUsage for why recency is
            // compared in whole days.
            .sortedWith(byCountryUsage { it.use })
    }

    if (entries.isEmpty()) {
        Text(
            stringResource(Res.string.share_edit_dialog_campaign_picker_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier,
        )
        return
    }

    // The same accent- and case-insensitive matching the Campaigns tab uses, so "oster" finds
    // Österreich in both places. One implementation, in CampaignCountryList.
    val matches = remember(entries, query) {
        entries.filterByCountrySearch(query)
    }

    val opened = openCountry?.let { code -> entries.firstOrNull { it.key == code } }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (opened == null) {
            SearchField(
                query = query,
                onQueryChanged = { query = it },
                onClose = { query = "" },
                placeHolder = stringResource(Res.string.campaign_country_search_hint),
                // The caller's dialog owns dismissal; a back press here must not close both
                // the field and the dialog in one go.
                handleBackButton = false,
                modifier = Modifier.fillMaxWidth().testTag(CAMPAIGN_PICKER_SEARCH_TAG),
            )

            if (matches.isEmpty()) {
                Text(
                    stringResource(Res.string.campaign_country_search_empty, query),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(matches, key = { it.key }) { entry ->
                    CountryPickRow(
                        entry = entry,
                        onClick = {
                            val only = entry.country.posts.singleOrNull()
                            if (only != null) {
                                onPick(entry.pick(only))
                            } else {
                                openCountry = entry.key
                            }
                        },
                    )
                }
            }
        } else {
            TextButton(onClick = { openCountry = null }) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = null,
                    modifier = Modifier.padding(end = 8.dp),
                )
                Text(stringResource(Res.string.campaign_picker_back_to_countries))
            }
            Text(
                opened.country.displayName,
                style = MaterialTheme.typography.titleSmall,
            )
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                items(opened.country.posts, key = { it.language + "/" + it.id }) { post ->
                    PostPickRow(post = post, onClick = { onPick(opened.pick(post)) })
                }
            }
        }
    }
}

/** One country of one campaign — the picker's first level. */
private data class CountryEntry(
    val campaign: Campaign,
    val country: CampaignCountry,
    /** How this country has been used in this campaign, or null if it never has. */
    val use: CountryUse? = null,
) {
    /** Unique across campaigns: two campaigns can both cover "it". */
    val key: String get() = campaign.id + "/" + country.countryCode

    fun pick(post: CampaignPost) = CampaignPostPick(
        campaignId = campaign.id,
        campaignTitle = campaign.displayTitle,
        country = country,
        post = post,
    )
}

/** Flag and name, as one string, for a heading that is read aloud as the country's name. */
private val CampaignCountry.displayName: String get() = "$flag $countryName"

/**
 * Narrows to the countries answering [query] and ranks them: how well the text matches first, how
 * much the country is used second.
 *
 * Both halves matter and neither alone is enough. Tier first, because a typed query is an
 * instruction — "de" must not answer Sweden just because Sweden is used constantly. Usage second,
 * because within one tier the payload order is arbitrary to the person reading it, and the country
 * they keep coming back to is the likeliest answer.
 *
 * Reuses the shared matcher rather than re-stating its rules: name anywhere, code as a prefix,
 * accents and case folded.
 */
private fun List<CountryEntry>.filterByCountrySearch(query: String): List<CountryEntry> {
    val needle = query.foldForSearch()
    if (needle.isEmpty()) return this
    return map { it to it.country.matchTier(needle) }
        .filter { (_, tier) -> tier != CountryMatch.NONE }
        .sortedWith(
            compareBy<Pair<CountryEntry, CountryMatch>> { (_, tier) -> tier.ordinal }
                .then(byCountryUsage { (entry, _) -> entry.use }),
        )
        .map { (entry, _) -> entry }
}

@Composable
private fun CountryPickRow(entry: CountryEntry, onClick: () -> Unit) {
    val country = entry.country
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Split off and silenced: concatenated into the name, TalkBack announces the flag
        // emoji's own name before every country.
        Text(country.flag, modifier = Modifier.clearAndSetSemantics {})
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(
                country.countryName,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
            val languages = country.languages.joinToString(", ") { it.uppercase() }
            Text(
                // Says why this row is where it is; without it the reordering looks arbitrary.
                // The count carries the recency implicitly: the order is already recency-first, so
                // the top-most row bearing a count is the most recent one.
                if (entry.use != null) {
                    pluralStringResource(
                        Res.plurals.campaign_picker_used_times,
                        entry.use.count,
                        entry.use.count,
                    ) + " · " + languages
                } else {
                    languages
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (entry.use != null) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            pluralStringResource(
                Res.plurals.campaign_picker_country_posts,
                country.posts.size,
                country.posts.size,
            ),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Only the countries that open a second level get the affordance that says so.
        if (country.posts.size > 1) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PostPickRow(post: CampaignPost, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
    ) {
        Text(
            "${post.language.uppercase()} · ${post.id}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            post.text,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Every campaign this install can act on, with its items — what [CampaignPostPickerBody] needs.
 *
 * One request for the list plus one per campaign, so it is called when a picker opens rather than
 * on every share. Campaigns that fail to load are skipped: one unreachable campaign must not empty
 * the picker of the others.
 */
suspend fun CampaignRepository.campaignsWithItems(): List<Campaign> =
    list().getOrNull().orEmpty().mapNotNull { summary -> get(summary.id).getOrNull() }
