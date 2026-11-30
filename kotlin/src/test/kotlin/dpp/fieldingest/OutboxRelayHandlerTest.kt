package dpp.fieldingest

import com.amazonaws.services.lambda.runtime.Context
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import software.amazon.awssdk.services.dynamodb.DynamoDbClient
import software.amazon.awssdk.services.dynamodb.model.AttributeValue
import software.amazon.awssdk.services.dynamodb.model.ScanRequest
import software.amazon.awssdk.services.dynamodb.model.ScanResponse
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest
import software.amazon.awssdk.services.dynamodb.model.UpdateItemResponse
import software.amazon.awssdk.services.eventbridge.EventBridgeClient
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequest
import software.amazon.awssdk.services.eventbridge.model.PutEventsResponse
import kotlin.test.Test
import kotlin.test.assertEquals

class OutboxRelayHandlerTest {

    private val dynamo = mockk<DynamoDbClient>()
    private val events = mockk<EventBridgeClient>()
    private val context = mockk<Context>(relaxed = true)
    private val handler = OutboxRelayHandler(dynamo, events, "outbox-test", "bus-test")

    private fun pending(n: Int) = (0 until n).map { i ->
        mapOf(
            "id" to AttributeValue.fromS("id-$i"),
            "status" to AttributeValue.fromS("PENDING"),
            "createdAt" to AttributeValue.fromS("2026-11-28T06:00:%02dZ".format(i)),
            "detailType" to AttributeValue.fromS("ReadingIngested"),
            "payload" to AttributeValue.fromS("""{"readingId":"id-$i","value":$i}"""),
        )
    }

    private fun givenOutbox(items: List<Map<String, AttributeValue>>) {
        every { dynamo.scan(any<ScanRequest>()) } returns ScanResponse.builder().items(items).build()
        every { dynamo.updateItem(any<UpdateItemRequest>()) } returns UpdateItemResponse.builder().build()
        every { events.putEvents(any<PutEventsRequest>()) } returns
            PutEventsResponse.builder().failedEntryCount(0).build()
    }

    @Test
    fun `publishes pending records and marks them published`() {
        givenOutbox(pending(12))

        val published = handler.handleRequest(null, context)

        assertEquals(12, published)
        verify(exactly = 2) { events.putEvents(any<PutEventsRequest>()) } // 10 + 2
        verify(exactly = 12) { dynamo.updateItem(any<UpdateItemRequest>()) }
    }

    @Test
    fun `publishes in creation order`() {
        givenOutbox(pending(3).reversed())
        val requests = mutableListOf<PutEventsRequest>()
        every { events.putEvents(capture(requests)) } returns PutEventsResponse.builder().failedEntryCount(0).build()

        handler.handleRequest(null, context)

        val ids = requests.single().entries().map { Regex("id-\\d").find(it.detail())!!.value }
        assertEquals(listOf("id-0", "id-1", "id-2"), ids)
    }
}
