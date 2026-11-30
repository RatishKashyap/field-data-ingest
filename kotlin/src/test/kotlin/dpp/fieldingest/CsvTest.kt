package dpp.fieldingest

import kotlin.test.Test
import kotlin.test.assertEquals

class CsvTest {

    @Test
    fun `maps rows to header and keeps line numbers`() {
        val csv = """
            field_id,sensor_id,timestamp,metric,value
            F-1042,S-7,2026-11-28T06:00:00Z,soil_moisture,31.4

            F-1042,S-8,2026-11-28T06:00:00Z,nitrogen,12
        """.trimIndent()

        val rows = readCsv(csv.reader().buffered()).toList()

        assertEquals(2, rows.size)
        assertEquals(2, rows[0].first)
        assertEquals("31.4", rows[0].second["value"])
        assertEquals(4, rows[1].first) // blank line 3 is skipped
        assertEquals("nitrogen", rows[1].second["metric"])
    }
}
