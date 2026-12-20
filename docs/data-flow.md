# Data flow

All services share one Postgres (PostGIS) database. Kafka topics connect them, and live driver locations are in Redis.

| Service | Writes | Publishes | Consumes |
|---|---|---|---|
| auth-service | `users` | `user-created.v1` | |
| rider-service | `rides` | `ride-requests.v1`, `ride-cancelled.v1` | `driver-assigned.v1`, `driver-declined.v1`, `ride-accepted.v1`, `ride-completed.v1`, `ride-expired.v1` |
| dispatch-engine | `ride_dispatch`, `ride_dispatch_declines` | `driver-assigned.v1`, `ride-expired.v1` | `ride-requests.v1`, `driver-declined.v1`, `ride-cancelled.v1` |
| driver-service | `drivers` | `ride-accepted.v1`, `driver-declined.v1`, `ride-completed.v1` | `user-created.v1`, `driver-assigned.v1`, `ride-cancelled.v1` |
| location-tracker | `rider_locations`, and driver locations in Redis | | |
| admin-service | `ride_activity` | | all ride and user topics |
| payment-service | `payments` in MongoDB | `payment-pending.v1` | `ride-completed.v1`, `payment-completed.v1`, `payment-failed.v1` |
| charging-service | `charges` in MongoDB | `payment-completed.v1`, `payment-failed.v1` | `payment-pending.v1` |

Driver locations in Redis expire after 30 seconds without an update. Dispatch-engine only offers rides to drivers whose location is still there, and admin-service shows the others as "No signal".

A ride: rider requests => dispatch-engine finds a driver => driver accepts => driver finishes => payment-service saves a pending payment => charging-service charges it at fake-gateway => payment-service marks it paid or failed.
