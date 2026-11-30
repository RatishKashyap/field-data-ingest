# field-data-ingest

Ingests field sensor readings (soil moisture, soil temperature, nitrogen, pH) that
partner gateways upload as CSV files to S3, and stores them in DynamoDB.

```
partner gateway ──CSV──▶ S3 (uploads) ──event──▶ Lambda: ingest ──▶ DynamoDB: readings + outbox
                                                                              │
                                     Lambda: outbox relay (every minute) ◀────┘
                                                   │
                                                   ▼
                              EventBridge bus ──▶ Lambda: daily stats ──▶ DynamoDB: daily-stats
```

## Reading events

Every stored reading is published as a `ReadingIngested` event on the service's
EventBridge bus, so other teams can react to new field data.

We use the **transactional outbox pattern**: the ingest Lambda writes each reading and
its outbox record in the same DynamoDB transaction, and the outbox relay publishes
pending records to EventBridge every minute. This guarantees **exactly-once, in-order
delivery** of events, without the dual-write problem.

The first consumer, `daily-stats`, keeps a count, sum and latest value per field,
metric and day.

```json
{
  "source": "dpp.field-data-ingest",
  "detail-type": "ReadingIngested",
  "detail": {
    "readingId": "6f1c2a9e-…",
    "fieldId": "F-1042",
    "sensorId": "S-7",
    "ts": "2026-11-28T06:00:00Z",
    "metric": "soil_moisture",
    "value": 31.4
  }
}
```

The Python version uses snake_case names in the payload (`reading_id`, `field_id`, …).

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
| `readingId` | `6f1c2a9e-…` | unique ID per reading, also used as the event ID |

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
