# field-data-ingest

Ingests field sensor readings (soil moisture, soil temperature, nitrogen, etc.) that
partner gateways upload as CSV files to S3, and stores them in DynamoDB.

```
partner gateway ──CSV──▶ S3 (field-uploads) ──event──▶ Lambda: ingest ──▶ DynamoDB: field-readings
```

## CSV format

```
field_id,sensor_id,timestamp,metric,value
F-1042,S-7,2026-11-28T06:00:00Z,soil_moisture,31.4
```

- `timestamp` must be ISO 8601 with a timezone.
- `value` is a decimal number.

## Data model (`field-readings`)

| Attribute | Example | Notes |
|---|---|---|
| `pk` | `F-1042#S-7` | field + sensor |
| `sk` | `2026-11-28T06:00:00+00:00#soil_moisture` | timestamp + metric |

Keys are derived from the reading itself, so re-processing the same file is idempotent.

## Layout

```
src/field_ingest/   Lambda code
infra/              Terraform
tests/              pytest
```

## Running tests

```
pip install -r requirements-dev.txt
pytest
```
