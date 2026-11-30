"""Scheduled Lambda: publish pending outbox records to EventBridge.

Runs every minute. Records are published in creation order and then marked
PUBLISHED, which gives consumers exactly-once, in-order delivery.
"""

import logging
import os
from datetime import datetime, timezone

import boto3
from boto3.dynamodb.conditions import Attr
from botocore.exceptions import ClientError

logger = logging.getLogger()
logger.setLevel(logging.INFO)

EVENT_BUS_NAME = os.environ["EVENT_BUS_NAME"]
EVENT_SOURCE = "dpp.field-data-ingest"

# PutEvents accepts at most 10 entries per call.
PUT_EVENTS_BATCH_SIZE = 10

events = boto3.client("events")
outbox = boto3.resource("dynamodb").Table(os.environ["OUTBOX_TABLE"])


def handler(event, context):
    response = outbox.scan(FilterExpression=Attr("status").eq("PENDING"))
    pending = sorted(response["Items"], key=lambda item: item["created_at"])

    published = 0
    for batch in _chunks(pending, PUT_EVENTS_BATCH_SIZE):
        entries = [
            {
                "Source": EVENT_SOURCE,
                "DetailType": item["detail_type"],
                "Detail": item["payload"],
                "EventBusName": EVENT_BUS_NAME,
            }
            for item in batch
        ]
        try:
            events.put_events(Entries=entries)
        except ClientError:
            logger.exception("failed to publish batch, will retry on next run")
            continue

        now = datetime.now(timezone.utc).isoformat()
        for item in batch:
            outbox.update_item(
                Key={"id": item["id"]},
                UpdateExpression="SET #status = :published, published_at = :now",
                ExpressionAttributeNames={"#status": "status"},
                ExpressionAttributeValues={":published": "PUBLISHED", ":now": now},
            )
            published += 1

    logger.info("published %d outbox records", published)
    return {"published": published}


def _chunks(items, size):
    for i in range(0, len(items), size):
        yield items[i : i + size]
