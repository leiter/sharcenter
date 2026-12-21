package cut.the.crap.ui.components

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * How tall a top app bar is while a search field is open in it.
 *
 * The bug this pins was visible on a Pixel 7a: opening the country search on the Campaigns tab
 * grew the bar from 64dp to 252dp, leaving the field floating in a third of a screen of empty
 * space.
 *
 * It is not the field's own height — capping that changes nothing — and it is not the actions slot
 * by itself. It is a **title and a width-greedy action together**: the title is measured first, an
 * action with `weight` or `fillMaxWidth` gets what width is left, and a filled `TextField` in a
 * narrow width answers with a tall maximum intrinsic height, which the bar adopts. The damage is
 * proportional to how little width the title leaves, which is why `PostsScreen` and `LinksTopBar`
 * are unaffected: both pass an empty title.
 *
 * So [SearchField] goes in the title slot, where the bar stays at 64dp.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalMaterial3Api::class)
class SearchFieldHeightTest {

    private fun barHeight(
        title: @Composable () -> Unit = { Text("Campaigns") },
        actions: @Composable RowScope.() -> Unit = {},
    ): Float {
        var height = 0f
        runComposeUiTest {
            setContent {
                TopAppBar(modifier = Modifier.testTag("bar"), title = title, actions = actions)
            }
            waitForIdle()
            val bounds = onNodeWithTag("bar").getBoundsInRoot()
            height = bounds.bottom.value - bounds.top.value
        }
        return height
    }

    /** One weighted field, the shape [MySearchBar] takes when it is open. */
    private val greedyField: @Composable RowScope.() -> Unit = {
        TextField(value = "", onValueChange = {}, singleLine = true, modifier = Modifier.weight(1f))
    }

    @Test
    fun `an open search field in the title slot leaves the bar at its normal height`() {
        val height = barHeight(
            title = {
                SearchField(
                    query = "",
                    onQueryChanged = {},
                    onClose = {},
                    placeHolder = "Find a country",
                    // A bare composition has no back dispatcher to register against.
                    handleBackButton = false,
                )
            },
        )
        assertEquals(64f, height)
    }

    @Test
    fun `a typed query does not grow it either`() {
        val height = barHeight(
            title = {
                SearchField(
                    query = "österreich",
                    onQueryChanged = {},
                    onClose = {},
                    handleBackButton = false,
                )
            },
        )
        assertEquals(64f, height)
    }

    @Test
    fun `an empty title is what keeps the Posts and Links bars honest`() {
        // Both of those screens put MySearchBar in their actions and are fine, because neither
        // shows a title. If someone gives one of them a title, this is the test that explains the
        // sudden stretch.
        assertEquals(64f, barHeight(title = { Text("") }, actions = greedyField))
        assertEquals(64f, barHeight(title = {}, actions = greedyField))
    }

    @Test
    fun `a real title beside a greedy action is what blew the bar up`() {
        // Not a wish, a warning: this is the layout that shipped to the device. A short title
        // still leaves enough width to measure normally; a long one does not.
        assertEquals(64f, barHeight(title = { Text("Hi") }, actions = greedyField))
        val oversized = barHeight(title = { Text("Campaigns") }, actions = greedyField)
        assertTrue(oversized > 64f, "expected the titled layout to still be oversized, was $oversized")
    }
}
