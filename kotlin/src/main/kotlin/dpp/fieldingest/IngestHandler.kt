package dpp.fieldingest

import com.amazonaws.services.lambda.runtime.Context
import com.amazonaws.services.lambda.runtime.RequestHandler
import com.amazonaws.services.lambda.runtime.events.S3Event
import software.amazon.awssdk.services.dynamodb.DynamoDbClient
import software.amazon.awssdk.services.dynamodb.model.AttributeValue
import software.amazon.awssdk.services.dynamodb.model.BatchWriteItemRequest
import software.amazon.awssdk.services.dynamodb.model.PutRequest
import software.amazon.awssdk.services.dynamodb.model.WriteRequest
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.GetObjectRequest

/** S3-triggered Lambda: loads a CSV of field readings into DynamoDB. */
class IngestHandler(
    private val s3: S3Client = S3Client.create(),
    private val dynamo: DynamoDbClient = DynamoDbClient.create(),
    private val tableName: String = System.getenv("READINGS_TABLE"),
) : RequestHandler<S3Event, String> {

    override fun handleRequest(event: S3Event, context: Context): String {
        var total = 0
        for (record in event.records) {
            val bucket = record.s3.bucket.name
            val key = record.s3.`object`.urlDecodedKey
            val source = "s3://$bucket/$key"

            val request = GetObjectRequest.builder().bucket(bucket).key(key).build()
            val count = s3.getObject(request).bufferedReader().use { reader ->
                // Keys are derived from the reading, so a retried or duplicated S3 event
                // overwrites the same items instead of creating duplicates.
                readCsv(reader)
                    .map { (lineNo, row) ->
                        try {
                            parseRow(row)
                        } catch (e: IllegalArgumentException) {
                            // Fail the whole file: the uploader must fix and re-upload it.
                            throw IllegalArgumentException("$source line $lineNo: ${e.message}", e)
                        }
                    }
                    .map { it.toItem(source) }
                    .chunked(BATCH_SIZE)
                    .sumOf { batch -> writeBatch(batch); batch.size }
            }
            context.logger.log("ingested $count readings from $source")
            total += count
        }
        return "ingested $total readings"
    }

    private fun writeBatch(items: List<Map<String, AttributeValue>>) {
        var pending: Map<String, List<WriteRequest>> = mapOf(
            tableName to items.map { item ->
                WriteRequest.builder().putRequest(PutRequest.builder().item(item).build()).build()
            },
        )
        var attempt = 0
        while (pending.isNotEmpty()) {
            val response = dynamo.batchWriteItem(BatchWriteItemRequest.builder().requestItems(pending).build())
            pending = response.unprocessedItems()
            if (pending.isNotEmpty()) {
                attempt++
                check(attempt <= MAX_RETRIES) { "unprocessed items remain after $MAX_RETRIES retries" }
                Thread.sleep(BASE_BACKOFF_MS shl attempt)
            }
        }
    }

    private fun Reading.toItem(source: String): Map<String, AttributeValue> = mapOf(
        "pk" to AttributeValue.fromS(pk),
        "sk" to AttributeValue.fromS(sk),
        "fieldId" to AttributeValue.fromS(fieldId),
        "sensorId" to AttributeValue.fromS(sensorId),
        "ts" to AttributeValue.fromS(ts),
        "metric" to AttributeValue.fromS(metric),
        "value" to AttributeValue.fromN(value.toPlainString()),
        "source" to AttributeValue.fromS(source),
    )

    private companion object {
        const val BATCH_SIZE = 25 // BatchWriteItem limit
        const val MAX_RETRIES = 5
        const val BASE_BACKOFF_MS = 50L
    }
}
