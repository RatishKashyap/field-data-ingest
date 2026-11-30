# field-data-ingest

Ingests field sensor readings (soil moisture, soil temperature, nitrogen, pH) that
partner gateways upload as CSV files to S3, and stores them in DynamoDB.

```
partner gateway ──CSV──▶ S3 (uploads) ──event──▶ Lambda: ingest ──▶ DynamoDB: readings
```

The service has two equivalent implementations. Both do the same thing, use the
same data model and deploy the same AWS resources:

| Folder | Language | Build | Tests |
|---|---|---|---|
| [`python/`](python) | Python 3.12 | – | `pytest` |
| [`kotlin/`](kotlin) | Kotlin (JVM 17, runs on `java21`) | Gradle | JUnit 5 |

## CSV format

```
field_id,sensor_id,timestamp,metric,value
F-1042,S-7,2026-11-28T06:00:00Z,soil_moisture,31.4
```

- `timestamp` must be ISO 8601 with a timezone.
- `value` is a decimal number.

## Data model (`readings` table)

| Attribute | Example | Notes |
|---|---|---|
| `pk` | `F-1042#S-7` | field + sensor |
| `sk` | `2026-11-28T06:00:00Z#soil_moisture` | timestamp (UTC) + metric |

Keys are derived from the reading itself, so re-processing the same file is idempotent.

## Python

```
cd python
pip install -r requirements-dev.txt
pytest

sam build
sam deploy --guided --stack-name field-data-ingest-dev --parameter-overrides Environment=dev
```

## Kotlin

```
cd kotlin
./gradlew test shadowJar

sam deploy --guided --stack-name field-data-ingest-dev --parameter-overrides Environment=dev
```

`shadowJar` builds `build/libs/field-data-ingest-all.jar`, which the SAM template deploys.
