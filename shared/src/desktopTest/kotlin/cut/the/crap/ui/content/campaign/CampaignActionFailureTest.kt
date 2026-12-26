package cut.the.crap.ui.content.campaign

import cut.the.crap.data.rest.AppError
import cut.the.crap.data.rest.Result
import cut.the.crap.data.rest.Source
import kotlin.test.Test
import kotlin.test.assertEquals

/** Only [CampaignActionFailure.INVALID_INPUT] may tell the user their JSON or code was wrong. */
class CampaignActionFailureTest {

    private fun classify(error: AppError) = Result.Error(error, retryable = false).toCampaignActionFailure()

    @Test
    fun `every 401 is an identity problem, whatever the code`() {
        assertEquals(CampaignActionFailure.IDENTITY_REJECTED, classify(AppError.Client(401, "unknown_key")))
        assertEquals(CampaignActionFailure.IDENTITY_REJECTED, classify(AppError.Client(401, "Unauthorized")))
    }

    @Test
    fun `rate limiting is its own case`() {
        assertEquals(CampaignActionFailure.RATE_LIMITED, classify(AppError.Client(429, "rate_limited")))
    }

    @Test
    fun `other client errors and not-found are the user's input`() {
        listOf(400, 403, 409, 410, 422).forEach { status ->
            assertEquals(CampaignActionFailure.INVALID_INPUT, classify(AppError.Client(status, "x")), "status $status")
        }
        assertEquals(CampaignActionFailure.INVALID_INPUT, classify(AppError.NotFound(Source.CAMPAIGN)))
    }

    @Test
    fun `no answer is a network problem`() {
        assertEquals(CampaignActionFailure.NETWORK, classify(AppError.Network("offline")))
        assertEquals(CampaignActionFailure.NETWORK, classify(AppError.Timeout))
        assertEquals(CampaignActionFailure.NETWORK, classify(AppError.SourceTimeout(Source.CAMPAIGN)))
    }

    @Test
    fun `server faults are the server's`() {
        assertEquals(CampaignActionFailure.SERVER, classify(AppError.SourceServer(Source.CAMPAIGN, 503)))
        assertEquals(CampaignActionFailure.SERVER, classify(AppError.ParseError))
    }
}
