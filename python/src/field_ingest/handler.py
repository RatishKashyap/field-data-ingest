"""S3-triggered Lambda: load a CSV of field readings into DynamoDB."""

import csv
import io
import logging
import os
import urllib.parse

import boto3

from .models import parse_row

logger = logging.getLogger()
logger.setLevel(logging.INFO)

s3 = boto3.client("s3")
table = boto3.resource("dynamodb").Table(os.environ["READINGS_TABLE"])


def handler(event, context):
    for record in event["Records"]:
        bucket = record["s3"]["bucket"]["name"]
        key = urllib.parse.unquote_plus(record["s3"]["object"]["key"])
        source = f"s3://{bucket}/{key}"

        body = s3.get_object(Bucket=bucket, Key=key)["Body"]
        reader = csv.DictReader(io.TextIOWrapper(body, encoding="utf-8"))

        count = 0
        # Keys are derived from the reading, so a retried or duplicated S3 event
        # overwrites the same items instead of creating duplicates.
        with table.batch_writer(overwrite_by_pkeys=["pk", "sk"]) as batch:
            for line_no, row in enumerate(reader, start=2):
                try:
                    reading = parse_row(row)
                except ValueError as exc:
                    # Fail the whole file: the uploader must fix and re-upload it.
                    raise ValueError(f"{source} line {line_no}: {exc}") from exc
                batch.put_item(
                    Item={
                        "pk": reading.pk,
                        "sk": reading.sk,
                        "field_id": reading.field_id,
                        "sensor_id": reading.sensor_id,
                        "ts": reading.ts,
                        "metric": reading.metric,
                        "value": reading.value,
                        "source": source,
                    }
                )
                count += 1

        logger.info("ingested %d readings from %s", count, source)
