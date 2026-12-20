# Changes in December 2026

The project was paused in August with services that started but could not complete a ride. This is what changed on 19 December 2026 and why. [Data flow](data-flow.md) describes the system as it is now.

## Summary

| Area | Before | Now |
|---|---|---|
| Ride lifecycle | Driver endpoints failed, and rides stopped after matching | Request, match, accept or decline, finish, cancel and expire all work |
| Live driver locations | Postgres, kept forever | Redis, with a 30 second timeout |
| Payments | None | payment-service prices each finished ride, and charging-service charges it at a fake gateway |
| Admin | A rider form | admin-service, with a live dashboard and activity history |
| Image tags | One shared `latest` tag per service | The commit SHA, written to Git by the build |
| Tests | Skipped in the image build | Run in every image build |
| MySQL | Running, unused | Turned off, with its files and data kept |

## 1. Making a ride work

Commits `c3a17c6`, `ceea027`

- driver-service created its own `DriverService` instead of using the Spring bean, so any endpoint that needed the database or Kafka failed.
- Dispatch read `longitude,latitude` the wrong way round.
- Tokens are always signed with HS256, the only algorithm the other services accept.
- The charts moved from MySQL to Postgres settings, and got startup, readiness and liveness probes.

## 2. The full ride lifecycle

Commits `9badcbb`, `37a3967`, `a5bb4a3`

- Drivers accept a ride explicitly. A declined ride goes to the next nearest driver who has not turned it down.
- Dispatch looks for a driver every 5 seconds, within 20 km of the pickup. After 5 minutes it gives up and the ride is cancelled with `NO_DRIVER_AVAILABLE`.
- Riders can check and cancel their rides.
- **Events on different Kafka topics can arrive in any order.** Each update locks its row and only applies if it still makes sense for the current state.
- `tests/e2e/ride_lifecycle.py` checks all of this through the public APIs.

## 3. Admin dashboard and simulators

Commits `53e6180`, `5010658`, `dbc1fd8`

- admin-service serves the dashboard at `/admin`. It builds the activity history only from Kafka events, and stores a repeated event once.
- The admin role is checked in the database on every request, so removing it takes effect at once. The public API cannot create admins.
- `simulation/drivers.py` and `simulation/riders.py` generate traffic.

## 4. Deploying by commit

Commits `48e7921`, `82b29f3`

With a shared `latest` tag, Argo CD could not tell that an image had changed, so every deployment needed a manual restart. The build now commits the new tag to the Helm chart. Git shows what is deployed, and reverting the tag commit rolls it back.

Argo CD's GitHub polling stays off on purpose, so press *Refresh* after a build. The steps are in the [README](../README.md#deploying-a-change).

## 5. Driver locations in Redis

Commit `e07721b`

A driver who lost their connection used to look available forever. Now they stop being offered rides after 30 seconds, and the dashboard shows "No signal".

- Redis cannot expire single members of a geo index, so each driver also has a `driver:last-seen:<id>` key that does expire. A position only counts while that key exists.
- Both are written in one transaction, so a fresh time never vouches for an old position.
- Dispatch finds nearby drivers in Redis, then checks in Postgres that they are online.
- While Redis is down, rides keep waiting. Nothing is saved to disk, because drivers report again within seconds.

## 6. Payment service

Commits `d7a10cf`, `fb796e7`

1. It consumes `ride-completed.v1` and reads the ride from Postgres.
2. It calculates the fare and saves one document per ride in MongoDB, with the status `PENDING`.
3. It publishes `payment-pending.v1`, which charging-service consumes (section 8).

The prices, driver share and taxes are [settings with defaults](../README.md#payments). Each payment also stores the rates it used, so old payments still make sense after a price change.

- **No lost payments:** the ride event only counts as handled once Kafka has confirmed the payment event. While a database or Kafka is down, it keeps retrying.
- **No double payments:** a unique index allows one payment per ride. The payment event itself can arrive twice, so charging-service uses `paymentId` as its idempotency key.
- **Distance is a straight line** between pickup and destination, so it is shorter than the real trip. `distanceFactor` can compensate for that.

## 7. Tests in the build

Commit `e1004ef`

The Dockerfiles no longer skip the tests. If one fails, the image is not published and its tag does not change.

## 8. Charging payments

charging-service consumes `payment-pending.v1` and charges each payment at fake-gateway, a small Go service that fails on purpose. Payment-service then marks the payment `PAID` or `FAILED`, and stays the only service that changes payments.

- **The listener only records the charge.** A separate worker calls the gateway, so a slow gateway never holds up the events behind it.
- **An unclear answer is not a failure.** After a timeout or a lost reply, the rider may have been charged. The payment stays `PENDING` and the charge is repeated with the same idempotency key, so the gateway returns the first result instead of charging again.
- **Retries** start after 5 seconds and double up to 5 minutes. A decline is final.
- **No lost results:** a charge stays open until Kafka has confirmed its result event, so a crash in between only means that the event is sent again.

The dashboard shows the fare and payment status of each ride, and the reason for a decline when you hover over it. Admin-service reads the payments from MongoDB with a 2-second timeout. If MongoDB is down, those columns are empty and the rest of the dashboard still works.

## Bugs worth remembering

| Symptom | Cause | Fix |
|---|---|---|
| A driver stayed busy with a cancelled ride | The cancellation was handled just before the assignment, as they are on different topics | driver-service locks and checks the ride before taking it (`7219185`) |
| payment-service retried forever without saying why | Failed attempts were not logged | Every failed attempt is logged with its cause |
| "Remaining connection slots are reserved" in Postgres during testing | Each service keeps 10 connections, and Postgres allows 100 in total | payment-service uses at most 3. Roll services out a few at a time |
| Browsers kept showing the old dashboard after a release | Files in every image have the same date, so the server answered "not changed" | admin-service no longer sends file dates |
| One image build failed in `mvn dependency:go-offline` | Most likely a temporary download problem, as the same step passed elsewhere | Re-run the failed job |

## How it was tested

- 135 unit tests across the seven services.
- The ride check, both locally on temporary data and on the cluster after deploying.
- MongoDB and Redis cut off while simulated rides were running: every completed ride still got exactly one payment, and matching recovered.
- 40 rides cancelled while they were being matched: no driver got stuck.
- The same ride event sent twice: no second payment.

## Known gaps

- There are no refunds, and riders cannot retry a declined payment.
- The fake gateway forgets its idempotency keys when it restarts. A real one would not.
- Most Kafka events are sent without an outbox, so a crash at the wrong moment can lose one.
- Kafka's data does not survive its pod being deleted.
- The services share one database and read some of each other's tables.
- `JAVA_OPTS` is set in the charts, but the images ignore it.
- Fluent Bit is installed but runs no pods, and the Kubernetes operator in Go is not started.
- The Postgres table `driver_locations` is no longer used.
