"""S3-triggered Lambda: load a CSV of field readings into DynamoDB.

Each reading is written together with an outbox record in a single DynamoDB
transaction (transactional outbox pattern). The outbox relay publishes the
records to EventBridge, so downstream consumers receive exactly one
ReadingIngested event per stored reading.
"""

import csv
import io
import json
import logging
import os
import urllib.parse
import uuid
from datetime import datetime, timezone

import boto3
from boto3.dynamodb.types import TypeSerializer

from .models import parse_row

logger = logging.getLogger()
logger.setLevel(logging.INFO)

READINGS_TABLE = os.environ["READINGS_TABLE"]
OUTBOX_TABLE = os.environ["OUTBOX_TABLE"]

# Keep each transaction well under the DynamoDB TransactWriteItems limit.
TRANSACTION_CHUNK_SIZE = 60

s3 = boto3.client("s3")
dynamodb = boto3.client("dynamodb")
_serializer = TypeSerializer()


def handler(event, context):
    for record in event["Records"]:
        bucket = record["s3"]["bucket"]["name"]
        key = urllib.parse.unquote_plus(record["s3"]["object"]["key"])
        source = f"s3://{bucket}/{key}"

        body = s3.get_object(Bucket=bucket, Key=key)["Body"].read().decode("utf-8")
        rows = list(csv.DictReader(io.StringIO(body)))

        readings = []
        for row in rows:
            try:
                readings.append(parse_row(row))
            except ValueError:
                # Don't let one bad row block the whole file.
                logger.warning("skipping invalid row: %s", row)

        written = 0
        for chunk in _chunks(readings, TRANSACTION_CHUNK_SIZE):
            _write_with_outbox(chunk, source)
            written += len(chunk)

        logger.info("ingested %d of %d rows from %s", written, len(rows), source)


def _write_with_outbox(readings, source):
    """Write readings and their outbox records atomically."""
    now = datetime.now(timezone.utc).isoformat()
    items = []
    for reading in readings:
        reading_id = str(uuid.uuid4())
        items.append(
            {
                "Put": {
                    "TableName": READINGS_TABLE,
                    "Item": _serialize(
                        {
                            "pk": reading.pk,
                            "reading_id": reading_id,
                            "field_id": reading.field_id,
                            "sensor_id": reading.sensor_id,
                            "ts": reading.ts,
                            "metric": reading.metric,
                            "value": reading.value,
                            "source": source,
                        }
                    ),
                }
            }
        )
        items.append(
            {
                "Put": {
                    "TableName": OUTBOX_TABLE,
                    "Item": _serialize(
                        {
                            "id": reading_id,
                            "status": "PENDING",
                            "created_at": now,
                            "detail_type": "ReadingIngested",
                            "payload": json.dumps(
                                {
                                    "reading_id": reading_id,
                                    "field_id": reading.field_id,
                                    "sensor_id": reading.sensor_id,
                                    "ts": reading.ts,
                                    "metric": reading.metric,
                                    "value": float(reading.value),
                                }
                            ),
                        }
                    ),
                }
            }
        )
    dynamodb.transact_write_items(TransactItems=items)


def _serialize(item):
    return {k: _serializer.serialize(v) for k, v in item.items()}


def _chunks(items, size):
    for i in range(0, len(items), size):
        yield items[i : i + size]
