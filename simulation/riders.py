#!/usr/bin/env python3
"""Simulates riders: they request rides, wait for them to finish, and sometimes cancel.

    python3 simulation/riders.py --count 3

Ctrl-C cancels their open rides.
"""
import random
import time

from common import as_text, parse_args, pause, random_point, run, stopping

CANCEL_CHANCE = 0.15
AREA_KM = 5


def ride(rider):
    while not stopping.is_set():
        pause(2, 15)
        if stopping.is_set():
            return
        status, ride_id = rider.call("POST", "rider/request", {
            "pickupLocation": as_text(random_point(AREA_KM)),
            "destination": as_text(random_point(AREA_KM))})
        if status != 201:
            rider.log(f"could not request a ride (status {status})")
            continue
        rider.log(f"requested ride {ride_id}")

        give_up_at = time.monotonic() + random.uniform(3, 20) if random.random() < CANCEL_CHANCE else None
        last = "PENDING"
        while last not in ("COMPLETED", "CANCELLED"):
            if stopping.is_set() or (give_up_at and time.monotonic() >= give_up_at):
                give_up_at = None
                if rider.call("POST", f"rider/cancel/{ride_id}")[0] == 200:
                    rider.log(f"cancelled ride {ride_id}")
                    break
                if stopping.is_set():
                    return
            pause(1.5, 2.5)
            status, ride_now = rider.call("GET", f"rider/status/{ride_id}")
            if status == 404:
                break  # deleted while we were waiting
            if status == 200 and ride_now["status"] != last:
                last = ride_now["status"]
                reason = f" ({ride_now['cancelReason']})" if ride_now.get("cancelReason") else ""
                rider.log(f"ride {ride_id} is {last}{reason}")


if __name__ == "__main__":
    run(parse_args("Simulate riders", 3), "RIDER", ride)
