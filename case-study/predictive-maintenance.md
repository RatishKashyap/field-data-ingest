# System design case study: Predictive maintenance for production plants

*All names and numbers in this case study are made up for the interview.*

## Background

We run **25 production plants** around the world that make ammonia, nitric acid and
fertiliser. Each plant has large rotating equipment — compressors, pumps, fans and
turbines — that must run 24/7. When a critical compressor fails without warning, a
production line can stop for days, and repairs are expensive and sometimes unsafe.

Today, reliability engineers look at sensor trends by hand, and maintenance is done on a
fixed schedule. We want to **predict failures early**, so the plant can plan repairs at a
good time instead of reacting to breakdowns.

Each plant already has:

- a **control system** that runs the plant (operational technology, OT). It must never be
  affected by anything we build;
- a **plant historian** that stores sensor values (tags) from the control system;
- **vibration monitoring systems** on critical rotating equipment;
- a central **maintenance system** (SAP PM) where work orders are created.

A **data science team** builds the prediction models (anomaly detection and remaining
useful life). They deliver them as containers. Your job is the platform around the models.

```
plant control system ─▶ plant historian ─┐
vibration monitoring  ───────────────────┼─▶ [ your system ] ─▶ alerts to reliability engineers
                                         │                    ─▶ work orders in SAP PM
                     data science models ┘                    ─▶ dashboards
```

## What the system must do

1. **Collect data from all plants:** sensor values from the historian and vibration
   measurements from critical equipment.
2. **Run the models** on new data and produce a health score and, where possible, an
   estimated time to failure for each critical asset.
3. **Alert the right people.** When a model detects a problem, the reliability engineer
   responsible for that asset is notified, with enough context to judge it (trends,
   which model, why).
4. **Create work orders.** When the engineer confirms an alert, a work order is created in
   SAP PM. When the work is done, the outcome (real fault or false alarm) is recorded, so
   the data science team can improve the models.
5. **Let data scientists work:** they need access to history (years of data) to train and
   test new model versions, and a safe way to roll out a new version.

## Numbers

| | |
|---|---|
| Plants | 25, in Europe, the Americas and Africa |
| Sensor tags | about 40,000 per plant, 1 million in total |
| Sampling | most tags every 10 seconds, critical tags every second |
| Vibration | 2,000 critical machines in total; each sends a 1-second high-frequency measurement (20 kHz, 3 axes) every 10 minutes |
| History | at least 5 years must be available for model training |
| Alert time | a critical alert should reach the engineer within **5 minutes** of the data being measured |
| Connectivity | some plants have unreliable internet; links can be down for hours |
| Security | no inbound connections into the plant network are allowed |

## What we would like you to cover

You have about 40 minutes. Think aloud, ask questions, and make assumptions where needed.

1. Draw the main components and how data flows from the plant to the engineer.
2. How do you get data out of the plant safely, and what happens when the link is down?
3. How and where do you store the data, for both real-time use and 5 years of history?
4. How do you run the models, and how do you roll out a new model version safely?
5. How do you avoid flooding engineers with false alarms, and how do you handle the
   integration with SAP PM?
6. What would you monitor, and what would you build first?

We use AWS, but you can describe the design in general terms if you prefer.
