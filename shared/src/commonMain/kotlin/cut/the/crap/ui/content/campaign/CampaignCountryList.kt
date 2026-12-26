package cut.the.crap.ui.content.campaign

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cut.the.crap.data.rest.campaign.CampaignCountry
import cut.the.crap.shared.resources.Res
import cut.the.crap.shared.resources.campaign_country_languages
import cut.the.crap.shared.resources.campaign_country_no_posts
import cut.the.crap.shared.resources.campaign_filter_chip
import cut.the.crap.shared.resources.campaign_filter_none
import cut.the.crap.shared.resources.campaign_filter_parliament
import cut.the.crap.shared.resources.campaign_filter_with_posts
import cut.the.crap.shared.resources.campaign_sort_alpha
import cut.the.crap.shared.resources.campaign_sort_label
import cut.the.crap.shared.resources.campaign_sort_registry
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * The country-list vocabulary both campaign screens share: how the list can be narrowed and
 * ordered, and the chip rows that drive it. The picker and the composer show the same list for
 * different purposes, so only their defaults differ (the composer starts on [WITH_POSTS], since
 * countries without posts can't produce drafts).
 */
internal enum class CountryFilter(val labelRes: StringResource) {
    ALL(Res.string.campaign_filter_none),
    WITH_POSTS(Res.string.campaign_filter_with_posts),
    PARLIAMENT(Res.string.campaign_filter_parliament)
}

internal enum class CountrySort(val labelRes: StringResource) {
    REGISTRY(Res.string.campaign_sort_registry),
    ALPHABETICAL(Res.string.campaign_sort_alpha)
}

internal fun List<CampaignCountry>.applyFilter(filter: CountryFilter) = when (filter) {
    CountryFilter.ALL -> this
    CountryFilter.WITH_POSTS -> filter { it.hasPosts }
    CountryFilter.PARLIAMENT -> filter { it.hasParliamentAction }
}

/**
 * Narrows the list to countries matching [query] — the way out of scrolling 60-odd rows to find
 * one.
 *
 * Matches a country's own name (anywhere in it, so "oster" finds "Österreich") or its code as a
 * prefix ("fr" → France). A blank query matches everything, so this composes with [applyFilter]
 * without a special case at the call site.
 *
 * Deliberately *not* matching languages: a country code and a language code look identical, so
 * "de" would answer Germany with every German-speaking country in tow. Narrowing by language is
 * what the filter chips are for.
 *
 * Case and accents are both ignored, because the names are in each country's own language and
 * nobody types "Κύπρος" or "Österreich" with the right diacritics on a phone keyboard. The folding
 * is a plain character map rather than Unicode normalisation: `java.text.Normalizer` is JVM-only
 * and this is commonMain. Scripts it does not cover (Greek, Cyrillic) still match on lowercase,
 * which is all a reader typing in that script needs.
 */
internal fun List<CampaignCountry>.applySearch(query: String): List<CampaignCountry> {
    val needle = query.foldForSearch()
    if (needle.isEmpty()) return this
    return filter { it.matchesFoldedSearch(needle) }
}

/**
 * Whether this country answers [foldedNeedle] — a query already put through [foldForSearch].
 *
 * The rule itself, for callers holding one country rather than a list (the share picker groups
 * countries with their campaign, so it cannot filter a bare `List<CampaignCountry>`). Takes the
 * needle pre-folded so filtering a list does that work once rather than per country.
 */
internal fun CampaignCountry.matchesFoldedSearch(foldedNeedle: String): Boolean =
    countryName.foldForSearch().contains(foldedNeedle) ||
        countryCode.foldForSearch().startsWith(foldedNeedle)

/** Lowercase, trimmed, and with the Latin accents the campaign's country names actually use. */
internal fun String.foldForSearch(): String = trim().lowercase().map { ACCENTS[it] ?: it }.joinToString("")

private val ACCENTS: Map<Char, Char> = buildMap {
    "àáâãäåā".forEach { put(it, 'a') }
    "çć".forEach { put(it, 'c') }
    "èéêëē".forEach { put(it, 'e') }
    // Turkish dotless i included: "Türkiye" and "Kıbrıs" are both in the payload.
    "ìíîïīı".forEach { put(it, 'i') }
    "ñń".forEach { put(it, 'n') }
    "òóôõöøō".forEach { put(it, 'o') }
    "ùúûüū".forEach { put(it, 'u') }
    "ýÿ".forEach { put(it, 'y') }
    "šśş".forEach { put(it, 's') }
    "žźż".forEach { put(it, 'z') }
    "ğ".forEach { put(it, 'g') }
    "ł".forEach { put(it, 'l') }
    "ř".forEach { put(it, 'r') }
    "ť".forEach { put(it, 't') }
    "ď".forEach { put(it, 'd') }
}

internal fun List<CampaignCountry>.applySort(sort: CountrySort) = when (sort) {
    // The campaign's own registry order puts the primary countries first.
    CountrySort.REGISTRY -> this
    CountrySort.ALPHABETICAL -> sortedBy { it.countryName }
}

@Composable
internal fun ChipRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        content = content
    )
}

/** Filter chips, each labelled with how many countries it would leave. */
@Composable
internal fun CountryFilterChips(
    countries: List<CampaignCountry>,
    selected: CountryFilter,
    onSelect: (CountryFilter) -> Unit
) {
    ChipRow {
        CountryFilter.entries.forEach { filter ->
            val count = countries.applyFilter(filter).count()
            FilterChip(
                selected = selected == filter,
                onClick = { onSelect(filter) },
                label = {
                    Text(
                        stringResource(
                            Res.string.campaign_filter_chip,
                            stringResource(filter.labelRes),
                            count
                        )
                    )
                },
                modifier = Modifier.padding(end = 8.dp)
            )
        }
    }
}

@Composable
internal fun CountrySortChips(selected: CountrySort, onSelect: (CountrySort) -> Unit) {
    ChipRow {
        Text(
            stringResource(Res.string.campaign_sort_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterVertically).padding(end = 8.dp)
        )
        CountrySort.entries.forEach { sort ->
            FilterChip(
                selected = selected == sort,
                onClick = { onSelect(sort) },
                label = { Text(stringResource(sort.labelRes)) },
                modifier = Modifier.padding(end = 8.dp)
            )
        }
    }
}

/** A country's languages and post count — or a note that it has no posts yet. */
@Composable
internal fun CountrySubtitle(country: CampaignCountry, modifier: Modifier = Modifier) {
    Text(
        text = if (country.hasPosts) {
            stringResource(
                Res.string.campaign_country_languages,
                country.languages.joinToString(", ") { it.uppercase() },
                country.posts.size
            )
        } else {
            stringResource(Res.string.campaign_country_no_posts)
        },
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
    )
}
