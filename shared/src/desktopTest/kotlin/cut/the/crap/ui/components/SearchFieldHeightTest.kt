package cut.the.crap.ui.components

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * How tall a top app bar is while its search is open.
 *
 * The bug this pins was visible on a Pixel 7a: opening the country search on the Campaigns tab
 * grew the bar from 64dp to 252dp, leaving the field floating in a third of a screen of empty
 * space. The cause is not the field's own height — capping that changes nothing — but *where* it
 * sits: a `TopAppBar` action that asks for all the width it can get (by `weight` or by
 * `fillMaxWidth`) is measured with an unbounded height, and a filled `TextField` answers with its
 * maximum intrinsic height. The same field in the title slot measures 64dp.
 *
 * So [SearchField] is for the title slot, and these say what goes wrong if someone moves it back.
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
    fun `a full-width field in the actions slot is what blew the bar up`() {
        // Not a wish, a warning: this is the layout that shipped to the device at 252dp. If a
        // future Compose makes this behave, this test fails and SearchField's docs can be relaxed.
        val height = barHeight(
            actions = {
                TextField(
                    value = "",
                    onValueChange = {},
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
        )
        assertTrue(height > 64f, "expected the actions-slot layout to still be oversized, was $height")
    }
}
