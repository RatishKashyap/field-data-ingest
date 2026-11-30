import json
from unittest.mock import patch

from field_ingest import outbox_relay


def _pending(n):
    return [
        {
            "id": f"id-{i}",
            "status": "PENDING",
            "created_at": f"2026-11-28T06:00:{i:02d}+00:00",
            "detail_type": "ReadingIngested",
            "payload": json.dumps({"reading_id": f"id-{i}", "value": i}),
        }
        for i in range(n)
    ]


def test_publishes_pending_records_and_marks_them_published():
    with patch.object(outbox_relay, "outbox") as outbox, patch.object(outbox_relay, "events") as events:
        outbox.scan.return_value = {"Items": _pending(12)}
        events.put_events.return_value = {"FailedEntryCount": 0, "Entries": []}

        result = outbox_relay.handler({}, None)

    assert result == {"published": 12}
    assert events.put_events.call_count == 2  # 10 + 2
    assert outbox.update_item.call_count == 12


def test_publishes_in_creation_order():
    items = _pending(3)
    with patch.object(outbox_relay, "outbox") as outbox, patch.object(outbox_relay, "events") as events:
        outbox.scan.return_value = {"Items": list(reversed(items))}
        events.put_events.return_value = {"FailedEntryCount": 0, "Entries": []}

        outbox_relay.handler({}, None)

    entries = events.put_events.call_args.kwargs["Entries"]
    assert [json.loads(e["Detail"])["reading_id"] for e in entries] == ["id-0", "id-1", "id-2"]
