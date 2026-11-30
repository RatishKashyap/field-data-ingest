package dpp.fieldingest

import com.amazonaws.services.lambda.runtime.Context
import com.amazonaws.services.lambda.runtime.RequestHandler
import software.amazon.awssdk.services.dynamodb.DynamoDbClient
import software.amazon.awssdk.services.dynamodb.model.AttributeValue
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest

/**
 * EventBridge consumer: maintains daily statistics per field and metric.
 *
 * Triggered by ReadingIngested events. Because the outbox relay delivers each
 * event exactly once, the counters can be updated with simple atomic ADDs.
 */
class DailyStatsHandler(
    private val dynamo: DynamoDbClient = DynamoDbClient.create(),
    private val statsTable: String = System.getenv("STATS_TABLE"),
) : RequestHandler<Map<String, Any>, String> {

    override fun handleRequest(event: Map<String, Any>, context: Context): String {
        @Suppress("UNCHECKED_CAST")
        val detail = event["detail"] as Map<String, Any>
        val fieldId = detail["fieldId"] as String
        val metric = detail["metric"] as String
        val ts = detail["ts"] as String
        val value = (detail["value"] as Number).toDouble()
        val day = ts.substring(0, 10)

        dynamo.updateItem(
            UpdateItemRequest.builder()
                .tableName(statsTable)
                .key(mapOf("pk" to AttributeValue.fromS("$fieldId#$metric"), "sk" to AttributeValue.fromS(day)))
                .updateExpression("ADD readingCount :one, valueSum :value SET latestValue = :value, latestTs = :ts")
                .expressionAttributeValues(
                    mapOf(
                        ":one" to AttributeValue.fromN("1"),
                        ":value" to AttributeValue.fromN(value.toString()),
                        ":ts" to AttributeValue.fromS(ts),
                    ),
                )
                .build(),
        )

        context.logger.log("updated daily stats for $fieldId $metric $day")
        return "ok"
    }
}
