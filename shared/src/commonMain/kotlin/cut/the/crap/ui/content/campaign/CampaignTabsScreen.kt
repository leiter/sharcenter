package cut.the.crap.ui.content.campaign

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import cut.the.crap.data.preferences.RecoveryReminderStore
import cut.the.crap.data.rest.campaign.CampaignRepositoryImpl
import cut.the.crap.platform.ReminderScheduler
import cut.the.crap.reminder.ACTION_REMINDERS_ROUTE
import cut.the.crap.shared.resources.Res
import cut.the.crap.shared.resources.campaign_create_dialog_cd
import cut.the.crap.shared.resources.campaign_country_search_hint
import cut.the.crap.shared.resources.campaign_create_posts_cd
import cut.the.crap.shared.resources.campaign_join_dialog_cd
import cut.the.crap.shared.resources.campaign_list_empty_body
import cut.the.crap.shared.resources.campaign_list_empty_title
import cut.the.crap.shared.resources.campaign_list_failed
import cut.the.crap.shared.resources.campaign_list_retry
import cut.the.crap.shared.resources.campaign_list_title
import cut.the.crap.shared.resources.reminders_open_cd
import cut.the.crap.shared.resources.search_cd_search
import cut.the.crap.ui.components.BottomNavigationBar
import cut.the.crap.ui.components.SearchField
import cut.the.crap.ui.content.Screen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** The Settings → Identity destination (`NavigationGraph`). */
const val IDENTITY_ROUTE = "identity"

/** What a device without an identity wanted to do when the consent dialog interrupted it. */
internal enum class CampaignAction { CREATE, JOIN }

/** Exposed for `CampaignScreensTest`: the tab row has no text of its own to find it by. */
const val CAMPAIGN_TABS_ROW_TAG = "campaign_tabs_row"

/**
 * The Campaigns bottom-navigation destination ([Screen.Campaigns]): every campaign this install can
 * act on, one tab each.
 *
 * Replaces the click-through that used to start at a `LazyColumn` of campaign cards behind an icon
 * in the Posts top bar. Campaigns are what this app is *for*, so they get a bottom-bar tab of their
 * own, and switching between them is a swipe rather than back-out-and-pick-another.
 *
 * **Lazy** in the way that matters: a campaign's full payload is one request per campaign, and only
 * the page being shown is composed. [HorizontalPager] keeps `beyondViewportPageCount = 0` by
 * default, so a page's [CampaignDetailViewModel] — which loads in its `init` — is not created until
 * that tab is first scrolled into view. The list request (summaries, which carry the tab labels) is
 * the only one made up front. Once visited, a page's view model is retained by the destination's
 * `ViewModelStore` under its campaign id, so swiping back to it is free.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CampaignTabsScreen(
    navController: NavHostController,
    viewModel: CampaignListViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val reminderScheduler: ReminderScheduler = koinInject()
    val scope = rememberCoroutineScope()
    var showCreate by remember { mutableStateOf(false) }
    var showJoin by remember { mutableStateOf(false) }
    // Create and join need a signed request. Where no identity can exist (iOS until it has a key
    // store), both are hidden rather than offered and doomed to a 401.
    val gate = rememberIdentityGate()
    val identityPreferences: RecoveryReminderStore = koinInject()
    // The action waiting for the consent dialog: set when a device without a key taps create/join.
    var awaitingConsent by remember { mutableStateOf<CampaignAction?>(null) }
    var showRecoveryReminder by remember { mutableStateOf(false) }

    val open: (CampaignAction) -> Unit = { action ->
        when (action) {
            CampaignAction.CREATE -> showCreate = true
            CampaignAction.JOIN -> showJoin = true
        }
    }
    val request: (CampaignAction) -> Unit = { action ->
        gate?.let {
            scope.launch { if (it.hasIdentity()) open(action) else awaitingConsent = action }
        }
    }
    // The country search, hoisted to the top bar so it is reachable without scrolling the page it
    // filters — the whole point of it. Shared by every tab: the field stays visible when you swipe
    // to another campaign, so the query it is showing is the query being applied.
    var countryQuery by remember { mutableStateOf("") }
    var searchExpanded by remember { mutableStateOf(false) }

    val campaigns = state.campaigns
    // The pager evaluates pageCount and the key lambda below outside composition, from a derived
    // state. Both must read the *same* list: a plain capture left the key lambda on the old list
    // while the page count already came from the new one, so growing from one campaign to two
    // (create or join) indexed past the end and crashed (iOS build 4). One State, read by both.
    val pagerCampaigns by rememberUpdatedState(campaigns)
    val pagerState = rememberPagerState(pageCount = { pagerCampaigns.size })

    // The list can shrink under the pager (a campaign left or deleted, or a failed refresh served
    // from a shorter cache). Pager keeps its page index, so clamp it rather than let it point past
    // the end — scrollToPage is a no-op when the index is already in range.
    LaunchedEffect(campaigns.size) {
        if (campaigns.isNotEmpty() && pagerState.currentPage > campaigns.lastIndex) {
            pagerState.scrollToPage(campaigns.lastIndex)
        }
    }

    if (gate != null) {
        awaitingConsent?.let { action ->
            IdentityConsentDialog(
                gate = gate,
                onDismiss = { awaitingConsent = null },
                onReady = { awaitingConsent = null; open(action) },
                onUseExisting = { awaitingConsent = null; navController.navigate(IDENTITY_ROUTE) },
            )
        }
        if (showCreate) {
            CreateCampaignDialog(
                gate = gate,
                onDismiss = { showCreate = false },
                onCreated = {
                    showCreate = false
                    viewModel.refresh()
                    // Owning a campaign is what makes the key worth saving (T4).
                    scope.launch {
                        if (!identityPreferences.recoveryReminderDone.first()) showRecoveryReminder = true
                    }
                },
            )
        }
        if (showJoin) {
            JoinCampaignDialog(
                gate = gate,
                onDismiss = { showJoin = false },
                onJoined = { showJoin = false; viewModel.refresh() },
            )
        }
    }
    if (showRecoveryReminder) {
        RecoveryReminderDialog(
            onOpenSettings = { showRecoveryReminder = false; navController.navigate(IDENTITY_ROUTE) },
            onLater = {
                showRecoveryReminder = false
                scope.launch { identityPreferences.markRecoveryReminderDone() }
            },
        )
    }

    val selected = campaigns.getOrNull(pagerState.currentPage)

    Scaffold(
        topBar = {
            Column {
                // Left-aligned, not centred: with up to four actions a centred title has
                // almost no room left, and this one can be a long campaign-agnostic word.
                TopAppBar(
                    // No back arrow: this is a top-level destination now, reached from the bottom
                    // bar, so there is nothing behind it to go back to.
                    // Searching replaces the title rather than squeezing in beside the
                    // actions: a title this wide plus a width-greedy action measures the bar at
                    // 252dp instead of 64dp. See SearchField.
                    title = {
                        if (searchExpanded) {
                            SearchField(
                                query = countryQuery,
                                onQueryChanged = { countryQuery = it },
                                onClose = { searchExpanded = false; countryQuery = "" },
                                placeHolder = stringResource(Res.string.campaign_country_search_hint),
                            )
                        } else {
                            Text(stringResource(Res.string.campaign_list_title))
                        }
                    },
                    actions = {
                        // Expanded, the field needs the whole row: four icons beside it would
                        // leave it too narrow to read what you typed.
                        if (!searchExpanded) {
                            // Reminders are made from the bundled campaign only for now (spec R9), and
                            // not at all where the platform cannot run them.
                            if (reminderScheduler.isSupported &&
                                selected?.id == CampaignRepositoryImpl.BUNDLED_CAMPAIGN_ID
                            ) {
                                IconButton(onClick = { navController.navigate(ACTION_REMINDERS_ROUTE) }) {
                                    Icon(
                                        imageVector = Icons.Filled.NotificationsActive,
                                        contentDescription = stringResource(Res.string.reminders_open_cd),
                                    )
                                }
                            }
                            if (selected != null && selected.postCount > 0) {
                                IconButton(
                                    onClick = { navController.navigate("campaign_composer/${selected.id}") },
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Campaign,
                                        contentDescription = stringResource(Res.string.campaign_create_posts_cd),
                                    )
                                }
                            }
                            if (gate != null) {
                                IconButton(onClick = { request(CampaignAction.JOIN) }) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Login,
                                        contentDescription = stringResource(Res.string.campaign_join_dialog_cd),
                                    )
                                }
                            }
                            IconButton(onClick = viewModel::refresh) {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = stringResource(Res.string.campaign_list_retry),
                                )
                            }
                            IconButton(onClick = { searchExpanded = true }) {
                                Icon(
                                    imageVector = Icons.Filled.Search,
                                    contentDescription = stringResource(Res.string.search_cd_search),
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                )

                // Scrollable, not fixed: campaign titles are sentences ("Freiheit für Abu Safiya"),
                // and there is no upper bound on how many a user has joined.
                if (campaigns.isNotEmpty()) {
                    PrimaryScrollableTabRow(
                        selectedTabIndex = pagerState.currentPage.coerceAtMost(campaigns.lastIndex),
                        edgePadding = 8.dp,
                        modifier = Modifier.testTag(CAMPAIGN_TABS_ROW_TAG),
                    ) {
                        campaigns.forEachIndexed { index, campaign ->
                            Tab(
                                selected = index == pagerState.currentPage,
                                onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                                text = {
                                    Text(
                                        campaign.title,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        },
        bottomBar = { BottomNavigationBar(navController = navController) },
        floatingActionButton = {
            if (gate != null) {
                FloatingActionButton(onClick = { request(CampaignAction.CREATE) }) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = stringResource(Res.string.campaign_create_dialog_cd),
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())

            when {
                // An error with nothing to show. A failed refresh over campaigns already on screen
                // falls through to the pager instead — blanking what the user was reading would be
                // worse than briefly showing something slightly stale.
                state.error != null && campaigns.isEmpty() -> CampaignMessage(
                    title = stringResource(Res.string.campaign_list_failed),
                    body = null,
                    onRetry = viewModel::refresh,
                )

                state.isEmpty -> CampaignMessage(
                    title = stringResource(Res.string.campaign_list_empty_title),
                    body = stringResource(Res.string.campaign_list_empty_body),
                    onRetry = null,
                )

                campaigns.isEmpty() -> Box(Modifier.fillMaxSize())

                else -> HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    // Keyed on the campaign id, not the index: a refresh that reorders or removes
                    // campaigns would otherwise hand one page's state to another campaign.
                    key = { index -> pagerCampaigns.getOrNull(index)?.id ?: index },
                ) { page ->
                    val campaignId = pagerCampaigns.getOrNull(page)?.id ?: return@HorizontalPager
                    CampaignDetailContent(
                        campaignId = campaignId,
                        // Keyed per campaign, so each tab gets its own view model and the host's
                        // own lookup for the selected tab resolves to that same instance rather
                        // than loading the campaign twice.
                        viewModel = koinViewModel(key = campaignId) { parametersOf(campaignId) },
                        navController = navController,
                        modifier = Modifier.fillMaxSize(),
                        // Clear the create FAB floating over the end of the page.
                        bottomContentPadding = 72.dp,
                        countryQuery = countryQuery,
                    )
                }
            }
        }
    }
}
