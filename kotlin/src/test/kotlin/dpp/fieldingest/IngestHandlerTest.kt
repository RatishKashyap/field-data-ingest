package dpp.fieldingest

import com.amazonaws.services.lambda.runtime.Context
import com.amazonaws.services.lambda.runtime.events.S3Event
import com.amazonaws.services.lambda.runtime.events.models.s3.S3EventNotification.S3BucketEntity
import com.amazonaws.services.lambda.runtime.events.models.s3.S3EventNotification.S3Entity
import com.amazonaws.services.lambda.runtime.events.models.s3.S3EventNotification.S3EventNotificationRecord
import com.amazonaws.services.lambda.runtime.events.models.s3.S3EventNotification.S3ObjectEntity
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import software.amazon.awssdk.core.ResponseBytes
import software.amazon.awssdk.services.dynamodb.DynamoDbClient
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsRequest
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsResponse
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.GetObjectRequest
import software.amazon.awssdk.services.s3.model.GetObjectResponse
import kotlin.test.Test
import kotlin.test.assertEquals

class IngestHandlerTest {

    private val csv = """
        field_id,sensor_id,timestamp,metric,value
        F-1042,S-7,2026-11-28T06:00:00Z,soil_moisture,31.4
        F-1042,S-7,2026-11-28T06:00:00Z,soil_temperature,8.2
        F-1042,S-8,2026-11-28T06:00:00Z,nitrogen,12
    """.trimIndent()

    private val s3 = mockk<S3Client>()
    private val dynamo = mockk<DynamoDbClient>()
    private val context = mockk<Context>(relaxed = true)
    private val handler = IngestHandler(s3, dynamo, "readings-test", "outbox-test")

    private fun givenFile(body: String) {
        every { s3.getObjectAsBytes(any<GetObjectRequest>()) } returns
            ResponseBytes.fromByteArray(GetObjectResponse.builder().build(), body.toByteArray())
    }

    private fun s3Event(): S3Event {
        val entity = S3Entity(
            "config",
            S3BucketEntity("uploads", null, "arn:aws:s3:::uploads"),
            S3ObjectEntity("2026/11/28/gw-12.csv", 100L, "etag", null, "seq"),
            "1.0",
        )
        val record = S3EventNotificationRecord(
            "eu-west-1", "ObjectCreated:Put", "aws:s3", "2026-11-28T06:01:00.000Z",
            "2.1", null, null, entity, null,
        )
        return S3Event(listOf(record))
    }

    @Test
    fun `writes each reading with an outbox record in one transaction`() {
        givenFile(csv)
        val request = slot<TransactWriteItemsRequest>()
        every { dynamo.transactWriteItems(capture(request)) } returns TransactWriteItemsResponse.builder().build()

        handler.handleRequest(s3Event(), context)

        verify(exactly = 1) { dynamo.transactWriteItems(any<TransactWriteItemsRequest>()) }
        val puts = request.captured.transactItems().map { it.put() }
        assertEquals(6, puts.size)

        val readings = puts.filter { it.tableName() == "readings-test" }
        val outbox = puts.filter { it.tableName() == "outbox-test" }
        assertEquals(3, readings.size)
        assertEquals(3, outbox.size)

        // Every outbox record points at the reading written in the same transaction.
        assertEquals(
            readings.map { it.item().getValue("readingId").s() }.toSet(),
            outbox.map { it.item().getValue("id").s() }.toSet(),
        )

        val payload = jacksonObjectMapper().readValue<Map<String, Any>>(outbox[0].item().getValue("payload").s())
        assertEquals("soil_moisture", payload["metric"])
        assertEquals(31.4, payload["value"])
    }

    @Test
    fun `skips invalid rows`() {
        givenFile(csv + "\nF-1042,S-9,not-a-date,soil_moisture,30")
        val request = slot<TransactWriteItemsRequest>()
        every { dynamo.transactWriteItems(capture(request)) } returns TransactWriteItemsResponse.builder().build()

        handler.handleRequest(s3Event(), context)

        assertEquals(6, request.captured.transactItems().size)
    }
}
