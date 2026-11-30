package dpp.fieldingest

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ReadingTest {

    private val row = mapOf(
        "field_id" to "F-1042",
        "sensor_id" to "S-7",
        "timestamp" to "2026-11-28T07:00:00+01:00",
        "metric" to "soil_moisture",
        "value" to "31.4",
    )

    @Test
    fun `normalises timestamp to UTC and builds keys`() {
        val reading = parseRow(row)

        assertEquals("2026-11-28T06:00:00Z", reading.ts)
        assertEquals(BigDecimal("31.4"), reading.value)
        assertEquals("F-1042#S-7", reading.pk)
        assertEquals("2026-11-28T06:00:00Z#soil_moisture", reading.sk)
    }

    @ParameterizedTest
    @MethodSource("invalidChanges")
    fun `rejects invalid rows`(change: Map<String, String>) {
        assertFailsWith<IllegalArgumentException> { parseRow(row + change) }
    }

    companion object {
        @JvmStatic
        fun invalidChanges() = listOf(
            mapOf("timestamp" to "2026-11-28T06:00:00"), // no timezone
            mapOf("metric" to "rainfall"),
            mapOf("value" to "abc"),
            mapOf("field_id" to ""),
        )
    }
}
