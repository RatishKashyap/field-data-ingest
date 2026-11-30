"""EventBridge consumer: maintain daily statistics per field and metric.

Triggered by ReadingIngested events. Because the outbox relay delivers each
event exactly once, the counters can be updated with simple atomic ADDs.
"""

import logging
import os

import boto3

logger = logging.getLogger()
logger.setLevel(logging.INFO)

stats = boto3.resource("dynamodb").Table(os.environ["STATS_TABLE"])


def handler(event, context):
    detail = event["detail"]
    day = detail["ts"][:10]

    stats.update_item(
        Key={"pk": f"{detail['field_id']}#{detail['metric']}", "sk": day},
        UpdateExpression=(
            "ADD reading_count :one, value_sum :value "
            "SET latest_value = :value, latest_ts = :ts"
        ),
        ExpressionAttributeValues={
            ":one": 1,
            ":value": detail["value"],
            ":ts": detail["ts"],
        },
    )
    logger.info("updated daily stats for %s %s %s", detail["field_id"], detail["metric"], day)
