package dpp.fieldingest

import com.amazonaws.services.lambda.runtime.Context
import com.amazonaws.services.lambda.runtime.RequestHandler
import com.amazonaws.services.lambda.runtime.events.S3Event
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import software.amazon.awssdk.services.dynamodb.DynamoDbClient
import software.amazon.awssdk.services.dynamodb.model.AttributeValue
import software.amazon.awssdk.services.dynamodb.model.Put
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsRequest
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.GetObjectRequest
import java.time.Instant
import java.util.UUID

/**
 * S3-triggered Lambda: loads a CSV of field readings into DynamoDB.
 *
 * Each reading is written together with an outbox record in a single DynamoDB
 * transaction (transactional outbox pattern). The outbox relay publishes the
 * records to EventBridge, so downstream consumers receive exactly one
 * ReadingIngested event per stored reading.
 */
class IngestHandler(
    private val s3: S3Client = S3Client.create(),
    private val dynamo: DynamoDbClient = DynamoDbClient.create(),
    private val readingsTable: String = System.getenv("READINGS_TABLE"),
    private val outboxTable: String = System.getenv("OUTBOX_TABLE"),
) : RequestHandler<S3Event, String> {

    private val mapper = jacksonObjectMapper()

    override fun handleRequest(event: S3Event, context: Context): String {
        var total = 0
        for (record in event.records) {
            val bucket = record.s3.bucket.name
            val key = record.s3.`object`.urlDecodedKey
            val source = "s3://$bucket/$key"

            val request = GetObjectRequest.builder().bucket(bucket).key(key).build()
            val body = s3.getObjectAsBytes(request).asUtf8String()
            val rows = readCsv(body.reader().buffered()).toList()

            val readings = rows.mapNotNull { (lineNo, row) ->
                try {
                    parseRow(row)
                } catch (e: IllegalArgumentException) {
                    // Don't let one bad row block the whole file.
                    context.logger.log("skipping invalid row at line $lineNo: $row")
                    null
                }
            }

            readings.chunked(TRANSACTION_CHUNK_SIZE).forEach { chunk ->
                writeWithOutbox(chunk, source)
            }

            context.logger.log("ingested ${readings.size} of ${rows.size} rows from $source")
            total += readings.size
        }
        return "ingested $total readings"
    }

    /** Writes readings and their outbox records atomically. */
    private fun writeWithOutbox(readings: List<Reading>, source: String) {
        val now = Instant.now().toString()
        val items = readings.flatMap { reading ->
            val readingId = UUID.randomUUID().toString()
            listOf(
                put(
                    readingsTable,
                    mapOf(
                        "pk" to s(reading.pk),
                        "readingId" to s(readingId),
                        "fieldId" to s(reading.fieldId),
                        "sensorId" to s(reading.sensorId),
                        "ts" to s(reading.ts),
                        "metric" to s(reading.metric),
                        "value" to AttributeValue.fromN(reading.value.toPlainString()),
                        "source" to s(source),
                    ),
                ),
                put(
                    outboxTable,
                    mapOf(
                        "id" to s(readingId),
                        "status" to s("PENDING"),
                        "createdAt" to s(now),
                        "detailType" to s("ReadingIngested"),
                        "payload" to s(
                            mapper.writeValueAsString(
                                mapOf(
                                    "readingId" to readingId,
                                    "fieldId" to reading.fieldId,
                                    "sensorId" to reading.sensorId,
                                    "ts" to reading.ts,
                                    "metric" to reading.metric,
                                    "value" to reading.value.toDouble(),
                                ),
                            ),
                        ),
                    ),
                ),
            )
        }
        dynamo.transactWriteItems(TransactWriteItemsRequest.builder().transactItems(items).build())
    }

    private fun put(table: String, item: Map<String, AttributeValue>): TransactWriteItem =
        TransactWriteItem.builder().put(Put.builder().tableName(table).item(item).build()).build()

    private fun s(value: String): AttributeValue = AttributeValue.fromS(value)

    private companion object {
        // Keep each transaction well under the DynamoDB TransactWriteItems limit.
        const val TRANSACTION_CHUNK_SIZE = 60
    }
}
