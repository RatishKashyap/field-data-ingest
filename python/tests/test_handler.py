import io
import json
from unittest.mock import patch

from field_ingest import handler

CSV = (
    "field_id,sensor_id,timestamp,metric,value\n"
    "F-1042,S-7,2026-11-28T06:00:00Z,soil_moisture,31.4\n"
    "F-1042,S-7,2026-11-28T06:00:00Z,soil_temperature,8.2\n"
    "F-1042,S-8,2026-11-28T06:00:00Z,nitrogen,12\n"
)

EVENT = {
    "Records": [
        {"s3": {"bucket": {"name": "uploads"}, "object": {"key": "2026/11/28/gw-12.csv"}}}
    ]
}


def _s3_body(text):
    return {"Body": io.BytesIO(text.encode("utf-8"))}


def test_writes_each_reading_with_an_outbox_record():
    with patch.object(handler, "s3") as s3, patch.object(handler, "dynamodb") as ddb:
        s3.get_object.return_value = _s3_body(CSV)

        handler.handler(EVENT, None)

    ddb.transact_write_items.assert_called_once()
    items = ddb.transact_write_items.call_args.kwargs["TransactItems"]
    assert len(items) == 6

    readings = [i["Put"] for i in items if i["Put"]["TableName"] == "field-readings-test"]
    outbox = [i["Put"] for i in items if i["Put"]["TableName"] == "field-outbox-test"]
    assert len(readings) == 3
    assert len(outbox) == 3

    # Every outbox record points at the reading written in the same transaction.
    reading_ids = {r["Item"]["reading_id"]["S"] for r in readings}
    outbox_ids = {o["Item"]["id"]["S"] for o in outbox}
    assert reading_ids == outbox_ids

    payload = json.loads(outbox[0]["Item"]["payload"]["S"])
    assert payload["metric"] == "soil_moisture"
    assert payload["value"] == 31.4


def test_skips_invalid_rows():
    bad_csv = CSV + "F-1042,S-9,not-a-date,soil_moisture,30\n"
    with patch.object(handler, "s3") as s3, patch.object(handler, "dynamodb") as ddb:
        s3.get_object.return_value = _s3_body(bad_csv)

        handler.handler(EVENT, None)

    items = ddb.transact_write_items.call_args.kwargs["TransactItems"]
    assert len(items) == 6
