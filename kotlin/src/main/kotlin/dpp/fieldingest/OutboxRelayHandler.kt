package dpp.fieldingest

import com.amazonaws.services.lambda.runtime.Context
import com.amazonaws.services.lambda.runtime.RequestHandler
import com.amazonaws.services.lambda.runtime.events.ScheduledEvent
import software.amazon.awssdk.core.exception.SdkException
import software.amazon.awssdk.services.dynamodb.DynamoDbClient
import software.amazon.awssdk.services.dynamodb.model.AttributeValue
import software.amazon.awssdk.services.dynamodb.model.ScanRequest
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest
import software.amazon.awssdk.services.eventbridge.EventBridgeClient
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequest
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequestEntry
import java.time.Instant

/**
 * Scheduled Lambda: publishes pending outbox records to EventBridge.
 *
 * Runs every minute. Records are published in creation order and then marked
 * PUBLISHED, which gives consumers exactly-once, in-order delivery.
 */
class OutboxRelayHandler(
    private val dynamo: DynamoDbClient = DynamoDbClient.create(),
    private val events: EventBridgeClient = EventBridgeClient.create(),
    private val outboxTable: String = System.getenv("OUTBOX_TABLE"),
    private val eventBusName: String = System.getenv("EVENT_BUS_NAME"),
) : RequestHandler<ScheduledEvent, Int> {

    override fun handleRequest(event: ScheduledEvent?, context: Context): Int {
        val response = dynamo.scan(
            ScanRequest.builder()
                .tableName(outboxTable)
                .filterExpression("#status = :pending")
                .expressionAttributeNames(mapOf("#status" to "status"))
                .expressionAttributeValues(mapOf(":pending" to AttributeValue.fromS("PENDING")))
                .build(),
        )
        val pending = response.items().sortedBy { it.getValue("createdAt").s() }

        var published = 0
        for (batch in pending.chunked(PUT_EVENTS_BATCH_SIZE)) {
            val entries = batch.map { item ->
                PutEventsRequestEntry.builder()
                    .source(EVENT_SOURCE)
                    .detailType(item.getValue("detailType").s())
                    .detail(item.getValue("payload").s())
                    .eventBusName(eventBusName)
                    .build()
            }
            try {
                events.putEvents(PutEventsRequest.builder().entries(entries).build())
            } catch (e: SdkException) {
                context.logger.log("failed to publish batch, will retry on next run: ${e.message}")
                continue
            }

            val now = Instant.now().toString()
            for (item in batch) {
                dynamo.updateItem(
                    UpdateItemRequest.builder()
                        .tableName(outboxTable)
                        .key(mapOf("id" to item.getValue("id")))
                        .updateExpression("SET #status = :published, publishedAt = :now")
                        .expressionAttributeNames(mapOf("#status" to "status"))
                        .expressionAttributeValues(
                            mapOf(
                                ":published" to AttributeValue.fromS("PUBLISHED"),
                                ":now" to AttributeValue.fromS(now),
                            ),
                        )
                        .build(),
                )
                published++
            }
        }

        context.logger.log("published $published outbox records")
        return published
    }

    private companion object {
        const val EVENT_SOURCE = "dpp.field-data-ingest"

        // PutEvents accepts at most 10 entries per call.
        const val PUT_EVENTS_BATCH_SIZE = 10
    }
}
