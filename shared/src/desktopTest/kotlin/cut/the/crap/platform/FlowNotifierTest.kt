package cut.the.crap.platform

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test

class FlowNotifierTest {

    @Test
    fun `a message shown before anything collects is delivered once collection starts`() = runTest {
        // iOS cold start: the Share-Extension inbox is drained before App() collects.
        val notifier = FlowNotifier()
        notifier.show("Link saved")

        notifier.notifications.test {
            assertThat(awaitItem()).isEqualTo(UserNotification("Link saved", NotificationDuration.Short))
            expectNoEvents()
        }
    }

    @Test
    fun `messages arrive in order and each only once`() = runTest {
        val notifier = FlowNotifier()
        notifier.show("one")
        notifier.show("two", NotificationDuration.Long)

        notifier.notifications.test {
            assertThat(awaitItem().message).isEqualTo("one")
            assertThat(awaitItem()).isEqualTo(UserNotification("two", NotificationDuration.Long))
            expectNoEvents()
        }
        notifier.notifications.test { expectNoEvents() }
    }

    @Test
    fun `a full buffer drops the oldest message instead of blocking`() = runTest {
        val notifier = FlowNotifier()
        repeat(17) { notifier.show("m$it") }

        notifier.notifications.test {
            assertThat(awaitItem().message).isEqualTo("m1")
            repeat(15) { awaitItem() }
            expectNoEvents()
        }
    }
}
