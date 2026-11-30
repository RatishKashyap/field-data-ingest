from decimal import Decimal

import pytest

from field_ingest.models import parse_row

ROW = {
    "field_id": "F-1042",
    "sensor_id": "S-7",
    "timestamp": "2026-11-28T07:00:00+01:00",
    "metric": "soil_moisture",
    "value": "31.4",
}


def test_parse_row_normalises_to_utc():
    reading = parse_row(ROW)
    assert reading.ts == "2026-11-28T06:00:00+00:00"
    assert reading.value == Decimal("31.4")
    assert reading.pk == "F-1042#S-7"
    assert reading.sk == "2026-11-28T06:00:00+00:00#soil_moisture"


@pytest.mark.parametrize(
    "change",
    [
        {"timestamp": "2026-11-28T06:00:00"},  # no timezone
        {"metric": "rainfall"},
        {"value": "abc"},
        {"field_id": ""},
    ],
)
def test_parse_row_rejects_invalid(change):
    with pytest.raises(ValueError):
        parse_row({**ROW, **change})
