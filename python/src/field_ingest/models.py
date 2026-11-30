from dataclasses import dataclass
from datetime import datetime, timezone
from decimal import Decimal, InvalidOperation

ALLOWED_METRICS = {"soil_moisture", "soil_temperature", "nitrogen", "ph"}


@dataclass(frozen=True)
class Reading:
    field_id: str
    sensor_id: str
    ts: str  # ISO 8601, normalised to UTC
    metric: str
    value: Decimal

    @property
    def pk(self) -> str:
        return f"{self.field_id}#{self.sensor_id}"

    @property
    def sk(self) -> str:
        return f"{self.ts}#{self.metric}"


def parse_row(row: dict) -> Reading:
    """Parse one CSV row. Raises ValueError on invalid input."""
    try:
        ts = datetime.fromisoformat(row["timestamp"].strip().replace("Z", "+00:00"))
    except (KeyError, ValueError) as exc:
        raise ValueError(f"invalid timestamp: {row.get('timestamp')!r}") from exc
    if ts.tzinfo is None:
        raise ValueError("timestamp must include a timezone")

    metric = (row.get("metric") or "").strip()
    if metric not in ALLOWED_METRICS:
        raise ValueError(f"unknown metric: {metric!r}")

    try:
        value = Decimal(row["value"].strip())
    except (KeyError, InvalidOperation) as exc:
        raise ValueError(f"invalid value: {row.get('value')!r}") from exc

    field_id = (row.get("field_id") or "").strip()
    sensor_id = (row.get("sensor_id") or "").strip()
    if not field_id or not sensor_id:
        raise ValueError("field_id and sensor_id are required")

    return Reading(
        field_id=field_id,
        sensor_id=sensor_id,
        ts=ts.astimezone(timezone.utc).isoformat(),
        metric=metric,
        value=value,
    )
