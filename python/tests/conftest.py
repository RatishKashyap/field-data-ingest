import os

os.environ.setdefault("AWS_DEFAULT_REGION", "eu-west-1")
os.environ.setdefault("AWS_ACCESS_KEY_ID", "test")
os.environ.setdefault("AWS_SECRET_ACCESS_KEY", "test")
os.environ.setdefault("READINGS_TABLE", "field-readings-test")
os.environ.setdefault("OUTBOX_TABLE", "field-outbox-test")
os.environ.setdefault("EVENT_BUS_NAME", "field-readings-bus-test")
os.environ.setdefault("STATS_TABLE", "field-daily-stats-test")
