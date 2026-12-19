#!/usr/bin/env python3
"""End-to-end check of the ride lifecycle, using only the public HTTP APIs.

    python3 tests/e2e/ride_lifecycle.py http://<ingress-ip>

Services on separate ports (local runs) can be overridden one by one:

    python3 tests/e2e/ride_lifecycle.py --service auth=http://localhost:8080 \\
        --service rider=http://localhost:8081 --service driver=http://localhost:8083 \\
        --service locationtracker=http://localhost:8084

Each run registers three new users named e2e-<run id>-*. They are left in the database,
with the drivers online at a random spot in the South Pacific.
"""
import argparse
import json
import random
import secrets
import sys
import time
import urllib.error
import urllib.request

parser = argparse.ArgumentParser()
parser.add_argument("base", nargs="?", default="http://localhost")
parser.add_argument("--service", action="append", default=[], metavar="NAME=URL")
parser.add_argument("--timeout", type=float, default=60, help="seconds to wait for each async step")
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


def request_ride(token):
    status, ride_id = call("POST", "rider", "request", token,
                           {"pickupLocation": f"{LON},{LAT}", "destination": f"{LON + 0.1},{LAT + 0.1}"})
    check("request a ride", status, 201)
    return ride_id


def ride_status(ride_id):
    status, body = call("GET", "rider", f"status/{ride_id}", rider)
    return body["status"] if status == 200 else status


def current_ride(token):
    status, body = call("GET", "driver", "ride-request", token)
    return (body["rideId"], body["status"]) if status == 200 else status


rider, near, far = sign_up("rider", "RIDER"), sign_up("near", "DRIVER"), sign_up("far", "DRIVER")
wait_for("near driver is registered", lambda: current_ride(near), 204)
wait_for("far driver is registered", lambda: current_ride(far), 204)
for token, offset in ((near, 0.01), (far, 0.02)):
    check("driver reports location", call("PATCH", "locationtracker", "update", token,
                                          {"currentLocation": f"{LON},{LAT + offset}"})[0], 200)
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

check("near driver accepts the second ride", call("POST", "driver", "accept-ride", near)[0], 200)
check("near driver finishes", call("POST", "driver", "ride-finished", near)[0], 200)
wait_for("second ride is COMPLETED", lambda: ride_status(second), "COMPLETED")
print(f"\nAll checks passed ({RUN})")
