#!/usr/bin/env python3
"""End-to-end check of the ride lifecycle, using only the public HTTP APIs.

    python3 tests/e2e/ride_lifecycle.py http://<ingress-ip>

Services on separate ports (local runs) can be overridden one by one:

    python3 tests/e2e/ride_lifecycle.py --service payment=http://localhost:8086 --service auth=http://localhost:8080 \\
        --service rider=http://localhost:8081 --service driver=http://localhost:8083 \\
        --service locationtracker=http://localhost:8084

Each run registers three new users named e2e-<run id>-*. They are left in the database,
with the drivers offline.
"""
import argparse
import json
import math
import random
import secrets
import sys
import threading
import time
import urllib.error
import urllib.request
from decimal import ROUND_HALF_UP, Decimal

parser = argparse.ArgumentParser()
parser.add_argument("base", nargs="?", default="http://localhost")
parser.add_argument("--service", action="append", default=[], metavar="NAME=URL")
parser.add_argument("--timeout", type=float, default=60, help="seconds to wait for each async step")
parser.add_argument("--check-expiry", action="store_true",
                    help="also wait for a ride with no drivers to be cancelled (set --timeout above the search timeout)")
parser.add_argument("--signal-timeout", type=float, metavar="SECONDS",
                    help="also check that drivers get no rides once they send no location for this long")
args = parser.parse_args()
services = dict(s.split("=", 1) for s in args.service)

RUN = f"e2e-{secrets.token_hex(4)}"
PASSWORD = secrets.token_hex(12)
LON, LAT = round(random.uniform(-140, -130), 4), round(random.uniform(-45, -40), 4)


def call(method, service, path, token=None, body=None):
    url = f"{services.get(service, args.base).rstrip('/')}/api/{service}/{path}"
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    data = None if body is None else json.dumps(body).encode()
    request = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            status, text = response.status, response.read().decode()
    except urllib.error.HTTPError as error:
        status, text = error.code, error.read().decode()
    try:
        return status, json.loads(text)
    except ValueError:
        return status, text


def check(name, actual, expected):
    if actual != expected:
        sys.exit(f"FAIL {name}\n  expected {expected}\n  got      {actual}")
    print(f"PASS {name}")


def wait_for(name, fetch, expected):
    deadline = time.monotonic() + args.timeout
    while (actual := fetch()) != expected and time.monotonic() < deadline:
        time.sleep(0.3)
    check(name, actual, expected)


def sign_up(name, role):
    user = {"username": f"{RUN}-{name}", "password": PASSWORD, "role": role}
    check(f"register {name}", call("POST", "auth", "register", body=user)[0], 200)
    status, body = call("POST", "auth", "login", body=user)
    check(f"log in {name}", status, 200)
    return body["token"]


def request_ride(token, lon=LON, lat=LAT):
    status, ride_id = call("POST", "rider", "request", token,
                           {"pickupLocation": f"{lon},{lat}", "destination": f"{lon + 0.1},{lat + 0.1}"})
    check("request a ride", status, 201)
    return ride_id


def ride_status(ride_id):
    status, body = call("GET", "rider", f"status/{ride_id}", rider)
    return body["status"] if status == 200 else status


def get_payment(ride_id, token):
    status, body = call("GET", "payment", ride_id, token)
    return body if status == 200 else None


def cents(amount):
    return float(Decimal(str(round(amount, 8))).quantize(Decimal("0.01"), ROUND_HALF_UP))


def straight_line_km(lon1, lat1, lon2, lat2):
    north = (lat2 - lat1) * 111.1
    east = (lon2 - lon1) * 111.32 * math.cos(math.radians((lat1 + lat2) / 2))
    return math.hypot(north, east)


positions = {}  # driver token -> last reported location
positions_lock = threading.Lock()


def report_location(token, lon, lat):
    with positions_lock:
        positions[token] = {"currentLocation": f"{lon},{lat}"}
        return call("PATCH", "locationtracker", "update", token, positions[token])[0]


def keep_reporting():
    """Locations expire, so drivers have to repeat them."""
    while True:
        time.sleep(5)
        with positions_lock:
            for token, location in positions.items():
                try:
                    call("PATCH", "locationtracker", "update", token, location)
                except OSError:
                    pass  # the next round tries again


threading.Thread(target=keep_reporting, daemon=True).start()


def current_ride(token):
    status, body = call("GET", "driver", "ride-request", token)
    return (body["rideId"], body["status"]) if status == 200 else status


rider, near, far = sign_up("rider", "RIDER"), sign_up("near", "DRIVER"), sign_up("far", "DRIVER")
wait_for("near driver is registered", lambda: current_ride(near), 204)
wait_for("far driver is registered", lambda: current_ride(far), 204)
for token, offset in ((near, 0.01), (far, 0.02)):
    check("driver reports location", report_location(token, LON, LAT + offset), 200)
check("accepting with no ride is refused", call("POST", "driver", "accept-ride", near)[0], 409)

first = request_ride(rider)
wait_for("nearest driver is offered the ride", lambda: current_ride(near), (first, "MATCHED"))
wait_for("rider sees MATCHED", lambda: ride_status(first), "MATCHED")
check("other users cannot see the ride", call("GET", "rider", f"status/{first}", far)[0], 404)
check("finishing before accepting is refused", call("POST", "driver", "ride-finished", near)[0], 409)

check("near driver declines", call("POST", "driver", "decline-ride", near, {"rideId": first})[0], 200)
wait_for("declined ride goes to the next driver", lambda: current_ride(far), (first, "MATCHED"))
check("near driver has no ride", current_ride(near), 204)

check("far driver accepts", call("POST", "driver", "accept-ride", far)[0], 200)
wait_for("rider sees ACCEPTED", lambda: ride_status(first), "ACCEPTED")
check("declining after accepting is refused",
      call("POST", "driver", "decline-ride", far, {"rideId": first})[0], 409)

second = request_ride(rider)
wait_for("driver who declined is offered another ride", lambda: current_ride(near), (second, "MATCHED"))

check("far driver finishes", call("POST", "driver", "ride-finished", far)[0], 200)
wait_for("rider sees COMPLETED", lambda: ride_status(first), "COMPLETED")
check("far driver is free again", current_ride(far), 204)

wait_for("the payment is charged or declined",
         lambda: bool(payment := get_payment(first, rider)) and payment["status"] in ("PAID", "FAILED"), True)
payment = get_payment(first, rider)
fare, rates = payment["breakdown"], payment["rates"]
check("payment has the gateway's answer",
      (bool(payment["gatewayReference"]), bool(payment["settledAt"]), payment["failureReason"]),
      (True, True, None if payment["status"] == "PAID" else "card_declined"))
check("payment names the rider and driver", (payment["rider"]["name"], payment["driver"]["name"]), (f"{RUN}-rider", f"{RUN}-far"))
check("payment has the ride's locations", (payment["pickup"], payment["destination"]),
      ({"longitude": LON, "latitude": LAT}, {"longitude": LON + 0.1, "latitude": LAT + 0.1}))
check("distance is the straight line", abs(payment["distanceKm"] - straight_line_km(LON, LAT, LON + 0.1, LAT + 0.1)) < 0.1, True)
check("fare follows the rates", fare["distanceFare"],
      cents(payment["distanceKm"] * rates["distanceFactor"] * rates["ratePerKm"]))
check("total is the fare plus taxes", payment["total"],
      cents(fare["flatFare"] + fare["distanceFare"] + sum(tax["amount"] for tax in fare["taxes"])))
check("shares add up to the fare before tax", cents(fare["driverShare"] + fare["platformShare"]), fare["subtotal"])
check("other users cannot see the payment", get_payment(first, near), None)

check("near driver accepts the second ride", call("POST", "driver", "accept-ride", near)[0], 200)
check("near driver finishes", call("POST", "driver", "ride-finished", near)[0], 200)
wait_for("second ride is COMPLETED", lambda: ride_status(second), "COMPLETED")
# Nobody is within range of this spot until a driver moves there
AWAY = LAT - 5
if args.check_expiry:
    abandoned = request_ride(rider, lat=AWAY - 5)  # checked at the end
waiting = request_ride(rider, lat=AWAY)
nearby = request_ride(rider)  # requested later, so once it is offered the waiting ride was considered too
wait_for("drivers are only offered the ride in range", lambda: (current_ride(near), current_ride(far)),
         ((nearby, "MATCHED"), 204))
check("ride with no driver in range keeps waiting", ride_status(waiting), "PENDING")
check("rider cancels before the driver accepts", call("POST", "rider", f"cancel/{nearby}", rider)[0], 200)
wait_for("near driver is free again", lambda: current_ride(near), 204)
check("near driver moves into range", report_location(near, LON, AWAY), 200)
wait_for("waiting ride is offered to them", lambda: current_ride(near), (waiting, "MATCHED"))
check("near driver accepts", call("POST", "driver", "accept-ride", near)[0], 200)
wait_for("rider sees ACCEPTED", lambda: ride_status(waiting), "ACCEPTED")

check("other users cannot cancel the ride", call("POST", "rider", f"cancel/{waiting}", far)[0], 404)
check("rider cancels", call("POST", "rider", f"cancel/{waiting}", rider)[0], 200)
check("ride is CANCELLED by the rider", call("GET", "rider", f"status/{waiting}", rider)[1]["cancelReason"], "RIDER_CANCELLED")
wait_for("cancelling frees the driver", lambda: current_ride(near), 204)
check("cancelling twice is refused", call("POST", "rider", f"cancel/{waiting}", rider)[0], 409)
check("cancelling a completed ride is refused", call("POST", "rider", f"cancel/{first}", rider)[0], 409)

quick = request_ride(rider, lat=AWAY)
check("rider cancels straight after requesting", call("POST", "rider", f"cancel/{quick}", rider)[0], 200)
pair = {request_ride(rider, lat=AWAY), request_ride(rider, lat=AWAY)}
for count in ("first", "second"):
    # Also proves the driver was not left holding the cancelled ride
    wait_for(f"one driver serves two waiting rides: {count} offered",
             lambda: current_ride(near) in [(ride, "MATCHED") for ride in pair], True)
    served = current_ride(near)[0]
    pair.remove(served)
    check("near driver accepts", call("POST", "driver", "accept-ride", near)[0], 200)
    check("near driver finishes", call("POST", "driver", "ride-finished", near)[0], 200)
    wait_for("rider sees COMPLETED", lambda: ride_status(served), "COMPLETED")
check("cancelled ride has no payment", get_payment(quick, rider), None)
check("cancelled ride stays CANCELLED", ride_status(quick), "CANCELLED")

if args.check_expiry:
    wait_for("ride is cancelled when no driver turns up", lambda: ride_status(abandoned), "CANCELLED")
    check("the reason is given", call("GET", "rider", f"status/{abandoned}", rider)[1]["cancelReason"], "NO_DRIVER_AVAILABLE")

if args.signal_timeout:
    with positions_lock:
        positions.clear()
    time.sleep(args.signal_timeout + 1)
    unseen = request_ride(rider, lat=AWAY)
    time.sleep(8)  # longer than dispatch-engine waits between searches
    check("online driver without a signal is not offered the ride", (current_ride(near), ride_status(unseen)), (204, "PENDING"))
    check("near driver reports again", report_location(near, LON, AWAY), 200)
    wait_for("the ride is offered to them", lambda: current_ride(near), (unseen, "MATCHED"))
    check("rider cancels", call("POST", "rider", f"cancel/{unseen}", rider)[0], 200)
    wait_for("near driver is free again", lambda: current_ride(near), 204)

check("near driver goes offline", call("POST", "driver", "go-offline", near)[0], 200)
check("far driver goes offline", call("POST", "driver", "go-offline", far)[0], 200)
check("nobody can register as an admin", call("POST", "auth", "register", body={
    "username": f"{RUN}-admin", "password": PASSWORD, "role": "ADMIN"})[0] == 200, False)
check("riders cannot see admin data", call("GET", "admin", "overview", rider)[0], 403)
print(f"\nAll checks passed ({RUN})")
