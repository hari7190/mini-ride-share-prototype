# Data flow

All services share one Postgres (PostGIS) database. Kafka topics connect them.

| Service | Writes | Publishes | Consumes |
|---|---|---|---|
| auth-service | `users` | `user-created.v1` | |
| rider-service | `rides` | `ride-requests.v1`, `ride-cancelled.v1` | `driver-assigned.v1`, `driver-declined.v1`, `ride-accepted.v1`, `ride-completed.v1`, `ride-expired.v1` |
| dispatch-engine | `ride_dispatch`, `ride_dispatch_declines` | `driver-assigned.v1`, `ride-expired.v1` | `ride-requests.v1`, `driver-declined.v1`, `ride-cancelled.v1` |
| driver-service | `drivers` | `ride-accepted.v1`, `driver-declined.v1`, `ride-completed.v1` | `user-created.v1`, `driver-assigned.v1`, `ride-cancelled.v1` |
| location-tracker | `driver_locations`, `rider_locations` | | |
| admin-service | `ride_activity` | | all of the above |

A ride: rider requests => dispatch-engine finds a driver => driver accepts => driver finishes.
