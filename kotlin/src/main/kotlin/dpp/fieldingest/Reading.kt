package dpp.fieldingest

import java.math.BigDecimal
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

val ALLOWED_METRICS = setOf("soil_moisture", "soil_temperature", "nitrogen", "ph")

data class Reading(
    val fieldId: String,
    val sensorId: String,
    val ts: String, // ISO 8601, normalised to UTC
    val metric: String,
    val value: BigDecimal,
) {
    val pk: String get() = "$fieldId#$sensorId"
    val sk: String get() = "$ts#$metric"
}

/** Parses one CSV row. Throws [IllegalArgumentException] on invalid input. */
fun parseRow(row: Map<String, String>): Reading {
    val rawTs = row["timestamp"]?.trim().orEmpty()
    val ts = try {
        OffsetDateTime.parse(rawTs) // requires an offset, e.g. Z or +01:00
    } catch (e: DateTimeParseException) {
        throw IllegalArgumentException("invalid timestamp (a timezone is required): '$rawTs'", e)
    }

    val metric = row["metric"]?.trim().orEmpty()
    require(metric in ALLOWED_METRICS) { "unknown metric: '$metric'" }

    val rawValue = row["value"]?.trim().orEmpty()
    val value = rawValue.toBigDecimalOrNull()
        ?: throw IllegalArgumentException("invalid value: '$rawValue'")

    val fieldId = row["field_id"]?.trim().orEmpty()
    val sensorId = row["sensor_id"]?.trim().orEmpty()
    require(fieldId.isNotEmpty() && sensorId.isNotEmpty()) { "field_id and sensor_id are required" }

    return Reading(
        fieldId = fieldId,
        sensorId = sensorId,
        ts = ts.withOffsetSameInstant(ZoneOffset.UTC).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
        metric = metric,
        value = value,
    )
}
